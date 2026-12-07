package com.omniclipper.app.worker

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.omniclipper.app.MainActivity
import com.omniclipper.app.OmniClipperApp
import com.omniclipper.app.ai.GeminiAnalyzer
import com.omniclipper.app.data.ClipRepository
import com.omniclipper.app.data.SettingsStore
import com.omniclipper.app.media.ClipRenderer
import com.omniclipper.app.media.VideoDownloader
import com.omniclipper.app.model.ClipItem
import com.omniclipper.app.model.ContentCategory
import com.omniclipper.app.model.FramingMode
import com.omniclipper.app.model.TargetPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class ClipProcessingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var liveWatchJob: Job? = null
    private var activeTasks = 0

    private val downloader = VideoDownloader()
    private val gemini = GeminiAnalyzer()
    private val renderer = ClipRenderer()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification("OmniClipper engine ready"))

        when (intent?.action) {
            ACTION_PROCESS_URL -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val categoryName = intent.getStringExtra(EXTRA_CATEGORY) ?: ContentCategory.PODCAST_INTERVIEW.name
                val customPrompt = intent.getStringExtra(EXTRA_CUSTOM_PROMPT).orEmpty()
                val framingName = intent.getStringExtra(EXTRA_FRAMING) ?: FramingMode.BLUR_FILL.name
                val startRange = intent.getStringExtra(EXTRA_START_RANGE).orEmpty()
                val endRange = intent.getStringExtra(EXTRA_END_RANGE).orEmpty()
                val platformsRaw = intent.getStringExtra(EXTRA_PLATFORMS).orEmpty()

                val category = runCatching { ContentCategory.valueOf(categoryName) }
                    .getOrDefault(ContentCategory.PODCAST_INTERVIEW)
                val framing = runCatching { FramingMode.valueOf(framingName) }
                    .getOrDefault(FramingMode.BLUR_FILL)
                val platforms = decodePlatforms(platformsRaw)

                launchTrackedTask {
                    processRemoteVideo(url, category, customPrompt, platforms, framing, startRange, endRange)
                }
            }

            ACTION_PROCESS_LOCAL_URI -> {
                val uriStr = intent.getStringExtra(EXTRA_LOCAL_URI).orEmpty()
                val categoryName = intent.getStringExtra(EXTRA_CATEGORY) ?: ContentCategory.PODCAST_INTERVIEW.name
                val customPrompt = intent.getStringExtra(EXTRA_CUSTOM_PROMPT).orEmpty()
                val framingName = intent.getStringExtra(EXTRA_FRAMING) ?: FramingMode.BLUR_FILL.name
                val platformsRaw = intent.getStringExtra(EXTRA_PLATFORMS).orEmpty()

                val category = runCatching { ContentCategory.valueOf(categoryName) }
                    .getOrDefault(ContentCategory.PODCAST_INTERVIEW)
                val framing = runCatching { FramingMode.valueOf(framingName) }
                    .getOrDefault(FramingMode.BLUR_FILL)
                val platforms = decodePlatforms(platformsRaw)

                launchTrackedTask {
                    processLocalVideo(Uri.parse(uriStr), category, customPrompt, platforms, framing)
                }
            }

            ACTION_START_LIVE_WATCH -> {
                startLiveWatchLoop()
            }

            ACTION_STOP_LIVE_WATCH -> {
                liveWatchJob?.cancel()
                liveWatchJob = null
                ClipRepository.get(this).setStatus("Live Watch stopped", busy = activeTasks > 0)
                maybeStopSelf()
            }

            ACTION_CANCEL_ALL -> {
                liveWatchJob?.cancel()
                liveWatchJob = null
                serviceScope.coroutineContext.cancelChildren()
                activeTasks = 0
                ClipRepository.get(this).setStatus("Cancelled by user", busy = false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }

        return START_NOT_STICKY
    }

    private fun launchTrackedTask(block: suspend () -> Unit) {
        activeTasks++
        serviceScope.launch {
            try {
                block()
            } catch (t: Throwable) {
                ClipRepository.get(this@ClipProcessingService)
                    .setStatus("Error: ${t.message ?: t.javaClass.simpleName}", busy = false)
            } finally {
                activeTasks = (activeTasks - 1).coerceAtLeast(0)
                if (activeTasks == 0 && liveWatchJob?.isActive != true) {
                    val repo = ClipRepository.get(this@ClipProcessingService)
                    if (repo.isBusy.value) {
                        repo.setStatus(repo.statusLog.value, busy = false)
                    }
                }
                maybeStopSelf()
            }
        }
    }

    private fun maybeStopSelf() {
        if (activeTasks == 0 && liveWatchJob?.isActive != true) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun processRemoteVideo(
        url: String,
        category: ContentCategory,
        customPrompt: String,
        platforms: List<TargetPlatform>,
        framing: FramingMode,
        startRange: String,
        endRange: String
    ) {
        val repo = ClipRepository.get(this)
        val settings = SettingsStore.get(this).current()
        val workDir = repo.workDir()
        var downloadedFile: File? = null
        var proxyFile: File? = null

        try {
            updateStatus("Starting download...")
            val downloaded = downloader.downloadVodOrSlice(
                context = applicationContext,
                url = url,
                outputDir = workDir,
                startTimeRange = startRange.ifBlank { null },
                endTimeRange = endRange.ifBlank { null },
                onProgress = { msg -> updateStatus(msg) }
            )
            downloadedFile = downloaded.file

            proxyFile = createProxyAndAnalyzeAndRender(
                sourceFile = downloaded.file,
                sourceTitle = downloaded.title,
                sourceChannel = downloaded.channel,
                sourceUrl = url,
                category = category,
                customPrompt = customPrompt,
                platforms = platforms,
                framing = framing
            )

            if (settings.autoPostEnabled) {
                AutoPostWorker.enqueueNow(this)
            }
        } catch (e: Throwable) {
            repo.setStatus("Error: ${e.message ?: e.javaClass.simpleName}", busy = false)
            notifyAlert("Clip Error", e.message ?: "Failed to process video")
        } finally {
            runCatching { if (proxyFile != null && proxyFile != downloadedFile) proxyFile.delete() }
            runCatching { downloadedFile?.delete() }
        }
    }

    private suspend fun processLocalVideo(
        uri: Uri,
        category: ContentCategory,
        customPrompt: String,
        platforms: List<TargetPlatform>,
        framing: FramingMode
    ) {
        val repo = ClipRepository.get(this)
        val settings = SettingsStore.get(this).current()
        val workDir = repo.workDir()
        val copiedFile = File(workDir, "local_${System.currentTimeMillis()}.mp4")
        var proxyFile: File? = null

        try {
            updateStatus("Copying selected video...")
            contentResolver.openInputStream(uri)?.use { input ->
                copiedFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Unable to open selected video file.")

            proxyFile = createProxyAndAnalyzeAndRender(
                sourceFile = copiedFile,
                sourceTitle = "Local Video",
                sourceChannel = "Local Upload",
                sourceUrl = uri.toString(),
                category = category,
                customPrompt = customPrompt,
                platforms = platforms,
                framing = framing
            )

            if (settings.autoPostEnabled) {
                AutoPostWorker.enqueueNow(this)
            }
        } catch (e: Throwable) {
            repo.setStatus("Error: ${e.message ?: e.javaClass.simpleName}", busy = false)
            notifyAlert("Clip Error", e.message ?: "Failed to process local video")
        } finally {
            runCatching { if (proxyFile != null && proxyFile != copiedFile) proxyFile.delete() }
            runCatching { copiedFile.delete() }
        }
    }

    private suspend fun createProxyAndAnalyzeAndRender(
        sourceFile: File,
        sourceTitle: String,
        sourceChannel: String,
        sourceUrl: String,
        category: ContentCategory,
        customPrompt: String,
        platforms: List<TargetPlatform>,
        framing: FramingMode
    ): File {
        val repo = ClipRepository.get(this)
        val settings = SettingsStore.get(this).current()
        val workDir = repo.workDir()
        val clipsDir = repo.clipsDir()

        updateStatus("Preparing video for Gemini AI...")
        val proxyFile = renderer.createAnalysisProxy(sourceFile, workDir) { msg ->
            updateStatus(msg)
        }

        val moments = gemini.analyzeVideo(
            apiKey = settings.geminiApiKey,
            model = settings.geminiModel,
            videoFile = proxyFile,
            sourceTitle = sourceTitle,
            sourceChannel = sourceChannel,
            category = category,
            customPrompt = customPrompt,
            maxClips = settings.maxClipsPerVideo,
            minClipSec = settings.clipMinSeconds,
            maxClipSec = settings.clipMaxSeconds,
            includeCredits = settings.includeCredits,
            onProgress = { msg -> updateStatus(msg) }
        )

        if (moments.isEmpty()) {
            updateStatus("Done: Gemini found no strong clips in this segment.", busy = false)
            return proxyFile
        }

        var createdCount = 0
        for ((index, moment) in moments.withIndex()) {
            val clipId = UUID.randomUUID().toString().take(8)
            updateStatus("Rendering clip ${index + 1}/${moments.size}: ${moment.title}")

            val variants = renderer.renderVariants(
                sourceFile = sourceFile,
                clipsDir = clipsDir,
                workDir = workDir,
                clipId = clipId,
                startSec = moment.startSec,
                endSec = moment.endSec,
                subtitles = moment.subtitles,
                platforms = platforms,
                framingMode = framing,
                burnSubtitles = settings.burnSubtitles,
                watermarkText = settings.watermarkText,
                onProgress = { msg -> updateStatus("Clip ${index + 1}/${moments.size}: $msg") }
            )

            if (variants.isNotEmpty()) {
                createdCount++
                repo.addClip(
                    ClipItem(
                        id = clipId,
                        sourceTitle = sourceTitle,
                        sourceChannel = sourceChannel,
                        sourceUrl = sourceUrl,
                        category = category,
                        score = moment.score,
                        hookScore = moment.hookScore,
                        clarityScore = moment.clarityScore,
                        emotionScore = moment.emotionScore,
                        shareScore = moment.shareScore,
                        title = moment.title,
                        caption = moment.caption,
                        credits = moment.credits,
                        hashtags = moment.hashtags,
                        tags = moment.tags,
                        startSec = moment.startSec,
                        endSec = moment.endSec,
                        subtitles = moment.subtitles,
                        variants = variants
                    )
                )
            }
        }

        updateStatus("Ready! Created $createdCount clip(s) in Queue.", busy = false)
        notifyAlert("Clips Ready", "Created $createdCount new clip(s) from \"$sourceTitle\"")
        return proxyFile
    }

    private fun startLiveWatchLoop() {
        if (liveWatchJob?.isActive == true) return
        val repo = ClipRepository.get(this)

        liveWatchJob = serviceScope.launch {
            updateStatus("Live Watch active...", busy = true)
            while (isActive) {
                val targets = repo.liveTargets.value.filter { it.enabled }
                if (targets.isEmpty()) {
                    updateStatus("No active Live Watch URLs.", busy = false)
                    break
                }

                for (target in targets) {
                    if (!isActive) break
                    val now = System.currentTimeMillis()
                    val dueMs = target.pollIntervalMinutes * 60_000L
                    if (target.lastCheckedMs > 0L && (now - target.lastCheckedMs) < dueMs) {
                        continue
                    }

                    var liveFile: File? = null
                    var proxyFile: File? = null
                    try {
                        updateStatus("Checking YouTube Live: ${target.label}")
                        val meta = downloader.fetchMetadata(applicationContext, target.url)
                        if (!meta.isLive) {
                            repo.updateLiveTarget(target.id) {
                                it.copy(lastCheckedMs = System.currentTimeMillis(), lastStatus = "Offline (not live)")
                            }
                            continue
                        }

                        repo.updateLiveTarget(target.id) {
                            it.copy(lastCheckedMs = System.currentTimeMillis(), lastStatus = "LIVE - Capturing segment")
                        }
                        updateStatus("Capturing ${target.segmentSeconds}s from ${target.label}...")
                        liveFile = File(repo.workDir(), "live_${target.id}_${System.currentTimeMillis()}.mp4")
                        downloader.captureLiveWindow(
                            context = applicationContext,
                            liveUrl = target.url,
                            outputFile = liveFile,
                            durationSec = target.segmentSeconds,
                            onProgress = { msg -> updateStatus(msg) }
                        )

                        proxyFile = createProxyAndAnalyzeAndRender(
                            sourceFile = liveFile,
                            sourceTitle = meta.title,
                            sourceChannel = meta.channel,
                            sourceUrl = target.url,
                            category = target.category,
                            customPrompt = target.customPrompt,
                            platforms = target.platforms,
                            framing = target.framingMode
                        )

                        repo.updateLiveTarget(target.id) {
                            it.copy(lastCheckedMs = System.currentTimeMillis(), lastStatus = "Clipped live segment")
                        }
                        if (SettingsStore.get(this@ClipProcessingService).current().autoPostEnabled) {
                            AutoPostWorker.enqueueNow(this@ClipProcessingService)
                        }
                    } catch (e: Exception) {
                        repo.updateLiveTarget(target.id) {
                            it.copy(
                                lastCheckedMs = System.currentTimeMillis(),
                                lastStatus = "Error: ${e.message?.take(60)}"
                            )
                        }
                    } finally {
                        runCatching { if (proxyFile != null && proxyFile != liveFile) proxyFile.delete() }
                        runCatching { liveFile?.delete() }
                    }
                }
                delay(20_000L)
            }
            maybeStopSelf()
        }
    }

    private fun updateStatus(message: String, busy: Boolean = true) {
        ClipRepository.get(this).setStatus(message, busy = busy)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(message))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, OmniClipperApp.CHANNEL_PROCESSING)
            .setSmallIcon(android.R.drawable.ic_menu_crop)
            .setContentTitle("OmniClipper")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun notifyAlert(title: String, message: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, OmniClipperApp.CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_menu_crop)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % 10000).toInt() + 100, notif)
    }

    private fun decodePlatforms(raw: String): List<TargetPlatform> {
        return runCatching {
            Json.decodeFromString<List<TargetPlatform>>(raw)
        }.getOrDefault(
            listOf(
                TargetPlatform.YOUTUBE_SHORTS,
                TargetPlatform.INSTAGRAM_REELS,
                TargetPlatform.FACEBOOK_REELS
            )
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 4001
        const val ACTION_PROCESS_URL = "com.omniclipper.action.PROCESS_URL"
        const val ACTION_PROCESS_LOCAL_URI = "com.omniclipper.action.PROCESS_LOCAL_URI"
        const val ACTION_START_LIVE_WATCH = "com.omniclipper.action.START_LIVE_WATCH"
        const val ACTION_STOP_LIVE_WATCH = "com.omniclipper.action.STOP_LIVE_WATCH"
        const val ACTION_CANCEL_ALL = "com.omniclipper.action.CANCEL_ALL"

        const val EXTRA_URL = "extra_url"
        const val EXTRA_LOCAL_URI = "extra_local_uri"
        const val EXTRA_CATEGORY = "extra_category"
        const val EXTRA_CUSTOM_PROMPT = "extra_custom_prompt"
        const val EXTRA_PLATFORMS = "extra_platforms"
        const val EXTRA_FRAMING = "extra_framing"
        const val EXTRA_START_RANGE = "extra_start_range"
        const val EXTRA_END_RANGE = "extra_end_range"

        fun startUrlClip(
            context: Context,
            url: String,
            category: ContentCategory,
            customPrompt: String,
            platforms: List<TargetPlatform>,
            framing: FramingMode,
            startRange: String,
            endRange: String
        ) {
            val intent = Intent(context, ClipProcessingService::class.java).apply {
                action = ACTION_PROCESS_URL
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_CATEGORY, category.name)
                putExtra(EXTRA_CUSTOM_PROMPT, customPrompt)
                putExtra(EXTRA_PLATFORMS, Json.encodeToString(platforms))
                putExtra(EXTRA_FRAMING, framing.name)
                putExtra(EXTRA_START_RANGE, startRange)
                putExtra(EXTRA_END_RANGE, endRange)
            }
            context.startForegroundService(intent)
        }

        fun startLocalClip(
            context: Context,
            uri: Uri,
            category: ContentCategory,
            customPrompt: String,
            platforms: List<TargetPlatform>,
            framing: FramingMode
        ) {
            val intent = Intent(context, ClipProcessingService::class.java).apply {
                action = ACTION_PROCESS_LOCAL_URI
                putExtra(EXTRA_LOCAL_URI, uri.toString())
                putExtra(EXTRA_CATEGORY, category.name)
                putExtra(EXTRA_CUSTOM_PROMPT, customPrompt)
                putExtra(EXTRA_PLATFORMS, Json.encodeToString(platforms))
                putExtra(EXTRA_FRAMING, framing.name)
            }
            context.startForegroundService(intent)
        }

        fun startLiveWatch(context: Context) {
            val intent = Intent(context, ClipProcessingService::class.java).apply {
                action = ACTION_START_LIVE_WATCH
            }
            context.startForegroundService(intent)
        }

        fun stopLiveWatch(context: Context) {
            val intent = Intent(context, ClipProcessingService::class.java).apply {
                action = ACTION_STOP_LIVE_WATCH
            }
            context.startService(intent)
        }

        fun cancelAll(context: Context) {
            val intent = Intent(context, ClipProcessingService::class.java).apply {
                action = ACTION_CANCEL_ALL
            }
            context.startService(intent)
        }
    }
}
