package com.omniclipper.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.omniclipper.app.ai.GeminiAnalyzer
import com.omniclipper.app.data.ClipRepository
import com.omniclipper.app.data.SettingsStore
import com.omniclipper.app.media.VideoDownloader
import com.omniclipper.app.model.AccountSettings
import com.omniclipper.app.model.ClipItem
import com.omniclipper.app.model.ClipStatus
import com.omniclipper.app.model.ContentCategory
import com.omniclipper.app.model.FramingMode
import com.omniclipper.app.model.LiveWatchTarget
import com.omniclipper.app.model.TargetPlatform
import com.omniclipper.app.social.MetaUploader
import com.omniclipper.app.social.PostCoordinator
import com.omniclipper.app.social.ShareHelper
import com.omniclipper.app.social.YouTubeUploader
import com.omniclipper.app.worker.ClipProcessingService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val settingsStore = SettingsStore.get(ctx)
    private val repo = ClipRepository.get(ctx)
    private val gemini = GeminiAnalyzer()
    private val ytUploader = YouTubeUploader(ctx)
    private val metaUploader = MetaUploader()
    private val postCoordinator = PostCoordinator(ctx)
    private val downloader = VideoDownloader()

    val settings: StateFlow<AccountSettings> = settingsStore.settings
    val clips: StateFlow<List<ClipItem>> = repo.clips
    val liveTargets: StateFlow<List<LiveWatchTarget>> = repo.liveTargets
    val statusLog: StateFlow<String> = repo.statusLog
    val isBusy: StateFlow<Boolean> = repo.isBusy

    private val _sharedUrlInput = MutableStateFlow("")
    val sharedUrlInput: StateFlow<String> = _sharedUrlInput.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    fun setSharedUrl(url: String) {
        _sharedUrlInput.value = url
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun updateSettings(transform: (AccountSettings) -> AccountSettings) {
        settingsStore.update(transform)
    }

    fun startUrlClip(
        url: String,
        category: ContentCategory,
        customPrompt: String,
        platforms: List<TargetPlatform>,
        framing: FramingMode,
        startRange: String,
        endRange: String
    ) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            showToast("Paste a YouTube video or YouTube Live URL first.")
            return
        }
        if (settings.value.geminiApiKey.isBlank()) {
            showToast("Add your Google AI Studio API key in Settings first.")
            return
        }
        if (platforms.isEmpty()) {
            showToast("Select at least one target platform/resolution.")
            return
        }
        ClipProcessingService.startUrlClip(
            context = ctx,
            url = cleanUrl,
            category = category,
            customPrompt = customPrompt,
            platforms = platforms,
            framing = framing,
            startRange = startRange,
            endRange = endRange
        )
        showToast("Clipping started in background...")
    }

    fun startLocalClip(
        uri: Uri,
        category: ContentCategory,
        customPrompt: String,
        platforms: List<TargetPlatform>,
        framing: FramingMode
    ) {
        if (settings.value.geminiApiKey.isBlank()) {
            showToast("Add your Google AI Studio API key in Settings first.")
            return
        }
        if (platforms.isEmpty()) {
            showToast("Select at least one target platform/resolution.")
            return
        }
        ClipProcessingService.startLocalClip(
            context = ctx,
            uri = uri,
            category = category,
            customPrompt = customPrompt,
            platforms = platforms,
            framing = framing
        )
        showToast("Analyzing local video...")
    }

    fun addLiveTarget(
        url: String,
        label: String,
        category: ContentCategory,
        customPrompt: String,
        platforms: List<TargetPlatform>,
        framing: FramingMode,
        pollMinutes: Int,
        segmentSeconds: Int
    ) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            showToast("Enter a YouTube Live URL.")
            return
        }
        repo.addLiveTarget(
            LiveWatchTarget(
                id = UUID.randomUUID().toString().take(8),
                url = cleanUrl,
                label = label.trim().ifBlank { cleanUrl.take(36) },
                category = category,
                customPrompt = customPrompt,
                platforms = platforms,
                framingMode = framing,
                pollIntervalMinutes = pollMinutes,
                segmentSeconds = segmentSeconds
            )
        )
        showToast("Added to Live Watch list")
    }

    fun toggleLiveTarget(id: String, enabled: Boolean) {
        repo.updateLiveTarget(id) { it.copy(enabled = enabled) }
    }

    fun removeLiveTarget(id: String) {
        repo.removeLiveTarget(id)
    }

    fun startLiveWatchService() {
        if (settings.value.geminiApiKey.isBlank()) {
            showToast("Add your Google AI Studio API key in Settings first.")
            return
        }
        if (liveTargets.value.none { it.enabled }) {
            showToast("Enable at least one Live Watch URL first.")
            return
        }
        ClipProcessingService.startLiveWatch(ctx)
        showToast("Live Watch started!")
    }

    fun stopLiveWatchService() {
        ClipProcessingService.stopLiveWatch(ctx)
        showToast("Stopping Live Watch...")
    }

    fun cancelAllProcessing() {
        ClipProcessingService.cancelAll(ctx)
        repo.setStatus("Cancelled", busy = false)
        showToast("Cancelled active task")
    }

    fun disconnectYouTube() {
        settingsStore.update {
            it.copy(
                ytAccessToken = "",
                ytRefreshToken = "",
                ytTokenExpiryMs = 0L,
                ytChannelName = ""
            )
        }
        showToast("YouTube disconnected")
    }

    fun updateClipMetadata(
        clipId: String,
        title: String,
        caption: String,
        credits: String,
        hashtagsCsv: String,
        tagsCsv: String
    ) {
        val hashtags = hashtagsCsv.split(",", " ")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { if (it.startsWith("#")) it else "#$it" }
        val tags = tagsCsv.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        repo.updateClip(clipId) {
            it.copy(
                title = title.trim(),
                caption = caption.trim(),
                credits = credits.trim(),
                hashtags = hashtags,
                tags = tags
            )
        }
        showToast("Clip details saved")
    }

    fun rejectClip(clipId: String) {
        repo.updateClip(clipId) { it.copy(status = ClipStatus.REJECTED) }
    }

    fun deleteClip(clipId: String) {
        repo.deleteClip(clipId)
    }

    fun postClipToConnected(clip: ClipItem) {
        viewModelScope.launch {
            val results = postCoordinator.postClipToAllConnectedTargets(clip)
            if (results.isEmpty()) {
                showToast("Connect YouTube, IG, or FB in Settings — or use Share.")
                return@launch
            }
            val ok = results.count { it.second.isSuccess }
            val fail = results.size - ok
            if (fail == 0) {
                showToast("Posted to $ok platform(s)!")
            } else {
                val firstErr = results.firstOrNull { it.second.isFailure }?.second?.exceptionOrNull()?.message
                showToast("Posted: $ok, Failed: $fail ($firstErr)")
            }
        }
    }

    fun postClipToSinglePlatform(clip: ClipItem, platform: TargetPlatform) {
        viewModelScope.launch {
            repo.updateClip(clip.id) { it.copy(status = ClipStatus.POSTING, lastError = null) }
            val res = postCoordinator.postClipToPlatform(clip, platform)
            res.onSuccess {
                showToast("Posted to ${platform.displayName}!")
            }.onFailure { err ->
                showToast("${platform.displayName} failed: ${err.message}")
            }
        }
    }

    fun shareClip(clip: ClipItem, filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            showToast("Video file not found on disk.")
            return
        }
        ShareHelper.shareVideoWithCaption(ctx, clip, file)
        showToast("Caption copied! Pick an app to post.")
    }

    fun copyCaption(clip: ClipItem) {
        ShareHelper.copyMetadataToClipboard(ctx, clip)
        showToast("Title, caption, credits & hashtags copied!")
    }

    fun testGeminiKey(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val s = settings.value
            val res = gemini.testApiKey(s.geminiApiKey, s.geminiModel)
            onResult(res.getOrElse { "Error: ${it.message}" })
        }
    }

    fun signInYouTube(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val s = settings.value
            val res = ytUploader.signInWithGoogle(s.ytClientId, s.ytClientSecret)
            onResult(
                res.fold(
                    onSuccess = { ch -> "Connected YouTube: $ch" },
                    onFailure = { e -> "YouTube login failed: ${e.message}" }
                )
            )
        }
    }

    fun testInstagram(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val s = settings.value
            val res = metaUploader.testInstagram(s.igUserId, s.igAccessToken)
            res.onSuccess { username ->
                settingsStore.update { it.copy(igUsername = username) }
                onResult("Connected Instagram: $username")
            }.onFailure { e ->
                onResult("Error: ${e.message}")
            }
        }
    }

    fun testFacebook(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val s = settings.value
            val res = metaUploader.testFacebookPage(s.fbPageId, s.fbPageAccessToken)
            res.onSuccess { pageName ->
                settingsStore.update { it.copy(fbPageName = pageName) }
                onResult("Connected Facebook Page: $pageName")
            }.onFailure { e ->
                onResult("Error: ${e.message}")
            }
        }
    }

    fun updateDownloaderEngine(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val res = downloader.updateEngine(ctx)
            onResult(res.getOrElse { "Update failed: ${it.message}" })
        }
    }
}
