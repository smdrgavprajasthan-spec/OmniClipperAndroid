package com.omniclipper.app.data

import android.content.Context
import com.omniclipper.app.model.ClipItem
import com.omniclipper.app.model.ClipStatus
import com.omniclipper.app.model.LiveWatchTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class RepoState(
    val clips: List<ClipItem> = emptyList(),
    val liveTargets: List<LiveWatchTarget> = emptyList(),
    val postTimestampsMs: List<Long> = emptyList()
)

class ClipRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val stateFile = File(context.filesDir, "omniclipper_state.json")
    private val lock = Any()

    private val _clips = MutableStateFlow<List<ClipItem>>(emptyList())
    val clips: StateFlow<List<ClipItem>> = _clips.asStateFlow()

    private val _liveTargets = MutableStateFlow<List<LiveWatchTarget>>(emptyList())
    val liveTargets: StateFlow<List<LiveWatchTarget>> = _liveTargets.asStateFlow()

    private val _statusLog = MutableStateFlow("Idle")
    val statusLog: StateFlow<String> = _statusLog.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private var postTimestampsMs: List<Long> = emptyList()

    init {
        loadFromDisk()
    }

    fun clipsDir(): File = File(context.filesDir, "clips").apply { mkdirs() }
    fun workDir(): File = File(context.cacheDir, "work").apply { mkdirs() }

    fun setStatus(message: String, busy: Boolean? = null) {
        _statusLog.value = message
        if (busy != null) _isBusy.value = busy
    }

    fun addClip(clip: ClipItem) {
        synchronized(lock) {
            _clips.value = listOf(clip) + _clips.value
            saveToDiskLocked()
        }
    }

    fun updateClip(id: String, transform: (ClipItem) -> ClipItem) {
        synchronized(lock) {
            _clips.value = _clips.value.map { if (it.id == id) transform(it) else it }
            saveToDiskLocked()
        }
    }

    fun deleteClip(id: String) {
        synchronized(lock) {
            val target = _clips.value.firstOrNull { it.id == id }
            target?.variants?.forEach { variant ->
                runCatching { File(variant.filePath).delete() }
            }
            _clips.value = _clips.value.filterNot { it.id == id }
            saveToDiskLocked()
        }
    }

    fun addLiveTarget(target: LiveWatchTarget) {
        synchronized(lock) {
            _liveTargets.value = listOf(target) + _liveTargets.value
            saveToDiskLocked()
        }
    }

    fun updateLiveTarget(id: String, transform: (LiveWatchTarget) -> LiveWatchTarget) {
        synchronized(lock) {
            _liveTargets.value = _liveTargets.value.map { if (it.id == id) transform(it) else it }
            saveToDiskLocked()
        }
    }

    fun removeLiveTarget(id: String) {
        synchronized(lock) {
            _liveTargets.value = _liveTargets.value.filterNot { it.id == id }
            saveToDiskLocked()
        }
    }

    fun recordPostNow() {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val cutoff = now - 24L * 60L * 60L * 1000L
            postTimestampsMs = (postTimestampsMs + now).filter { it >= cutoff }
            saveToDiskLocked()
        }
    }

    fun postsInLast24Hours(): Int {
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        return postTimestampsMs.count { it >= cutoff }
    }

    fun lastPostTimestampMs(): Long = postTimestampsMs.maxOrNull() ?: 0L

    fun pendingAutoPostClips(minScore: Int): List<ClipItem> {
        return _clips.value
            .filter { it.status == ClipStatus.PENDING_REVIEW && it.score >= minScore }
            .sortedByDescending { it.score }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!stateFile.exists()) return
            runCatching {
                val decoded = json.decodeFromString<RepoState>(stateFile.readText())
                _clips.value = decoded.clips
                _liveTargets.value = decoded.liveTargets
                postTimestampsMs = decoded.postTimestampsMs
            }
        }
    }

    private fun saveToDiskLocked() {
        runCatching {
            val state = RepoState(
                clips = _clips.value,
                liveTargets = _liveTargets.value,
                postTimestampsMs = postTimestampsMs
            )
            stateFile.writeText(json.encodeToString(state))
        }
    }

    companion object {
        @Volatile
        private var instance: ClipRepository? = null

        fun get(context: Context): ClipRepository {
            return instance ?: synchronized(this) {
                instance ?: ClipRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
