package com.omniclipper.app.media

import android.content.Context
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

data class VideoMetadata(
    val title: String,
    val channel: String,
    val isLive: Boolean,
    val durationSec: Long,
    val directStreamUrl: String? = null
)

data class DownloadedVideo(
    val file: File,
    val title: String,
    val channel: String,
    val wasLive: Boolean
)

class VideoDownloader {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var updatedThisSession = false

    suspend fun ensureUpdated(
        context: Context,
        force: Boolean = false,
        onProgress: ((String) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        if (updatedThisSession && !force) return@withContext
        onProgress?.invoke("Updating YouTube extractor (yt-dlp)...")
        runCatching {
            YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._NIGHTLY)
        }.onFailure {
            runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
            }
        }
        updatedThisSession = true
    }

    suspend fun fetchMetadata(context: Context, url: String): VideoMetadata = withContext(Dispatchers.IO) {
        ensureUpdated(context)
        val req = YoutubeDLRequest(url.trim()).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            addOption("--skip-download")
            addOption("-f", "best[height<=1080][ext=mp4]/best[height<=1080]/best")
        }
        val response = YoutubeDL.getInstance().execute(req, null)
        val out = response.out.orEmpty().trim()
        val obj = json.parseToJsonElement(out).jsonObject

        val title = obj["title"]?.jsonPrimitive?.content ?: "Video Clip"
        val channel = obj["uploader"]?.jsonPrimitive?.content
            ?: obj["channel"]?.jsonPrimitive?.content
            ?: "Creator"
        val isLive = obj["is_live"]?.jsonPrimitive?.booleanOrNull ?: false
        val duration = obj["duration"]?.jsonPrimitive?.content?.toDoubleOrNull()?.toLong() ?: 0L
        val streamUrl = obj["url"]?.jsonPrimitive?.content

        VideoMetadata(
            title = title,
            channel = channel,
            isLive = isLive,
            durationSec = duration,
            directStreamUrl = streamUrl
        )
    }

    suspend fun downloadVodOrSlice(
        context: Context,
        url: String,
        outputDir: File,
        startTimeRange: String? = null,
        endTimeRange: String? = null,
        onProgress: (String) -> Unit
    ): DownloadedVideo = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        ensureUpdated(context, onProgress = onProgress)

        onProgress("Reading video details...")
        val meta = runCatching { fetchMetadata(context, url) }.getOrNull()
        val outFile = File(outputDir, "source_${System.currentTimeMillis()}.mp4")

        val looksLikeLive = meta?.isLive == true ||
            url.contains("/live/", ignoreCase = true) ||
            url.endsWith("/live", ignoreCase = true)

        if (looksLikeLive && startTimeRange.isNullOrBlank() && meta?.isLive == true) {
            onProgress("Stream is currently LIVE! Capturing 150s live window...")
            val liveFile = captureLiveWindow(context, url, outFile, durationSec = 150, onProgress = onProgress)
            return@withContext DownloadedVideo(
                file = liveFile,
                title = meta.title,
                channel = meta.channel,
                wasLive = true
            )
        }

        try {
            executeVodDownload(url, outFile, startTimeRange, endTimeRange, onProgress)
        } catch (firstErr: Exception) {
            val msg = firstErr.message.orEmpty()
            if (msg.contains("403", ignoreCase = true) || msg.contains("SABR", ignoreCase = true)) {
                onProgress("Refreshing yt-dlp after YouTube 403...")
                ensureUpdated(context, force = true, onProgress = onProgress)
                executeVodDownload(url, outFile, startTimeRange, endTimeRange, onProgress)
            } else {
                throw firstErr
            }
        }

        onProgress("Download complete! Locating video file...")
        val finalFile = resolveDownloadedFile(outputDir, outFile)
        DownloadedVideo(
            file = finalFile,
            title = meta?.title ?: finalFile.nameWithoutExtension,
            channel = meta?.channel ?: "Creator",
            wasLive = meta?.isLive ?: false
        )
    }

    private fun executeVodDownload(
        url: String,
        outFile: File,
        startTimeRange: String?,
        endTimeRange: String?,
        onProgress: (String) -> Unit
    ) {
        val req = YoutubeDLRequest(url.trim()).apply {
            addOption("--no-playlist")
            addOption("--no-part")
            addOption("-f", "bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/best[height<=1080][ext=mp4]/best")
            addOption("--merge-output-format", "mp4")
            if (!startTimeRange.isNullOrBlank() || !endTimeRange.isNullOrBlank()) {
                val start = startTimeRange?.trim().orEmpty().ifBlank { "00:00:00" }
                val end = endTimeRange?.trim().orEmpty().ifBlank { "inf" }
                addOption("--download-sections", "*$start-$end")
            }
            addOption("-o", outFile.absolutePath)
        }

        YoutubeDL.getInstance().execute(req) { progress, _, _ ->
            if (progress in 0f..99.9f) {
                onProgress("Downloading video... ${progress.toInt()}%")
            } else if (progress >= 99.9f) {
                onProgress("Merging video & audio...")
            }
        }
    }

    suspend fun captureLiveWindow(
        context: Context,
        liveUrl: String,
        outputFile: File,
        durationSec: Int = 150,
        onProgress: ((String) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        ensureUpdated(context, onProgress = onProgress)

        // Primary: let yt-dlp hand off to its own bundled ffmpeg with full headers/cookies
        onProgress?.invoke("Recording ${durationSec}s live stream segment...")
        val ytLiveReq = YoutubeDLRequest(liveUrl.trim()).apply {
            addOption("--no-playlist")
            addOption("--no-part")
            addOption("-f", "best[height<=720][ext=mp4]/best[height<=720]/best")
            addOption("--downloader", "ffmpeg")
            addOption("--downloader-args", "ffmpeg:-t $durationSec")
            addOption("-o", outputFile.absolutePath)
        }

        val ytAttempt = runCatching {
            YoutubeDL.getInstance().execute(ytLiveReq, null)
            resolveDownloadedFile(outputFile.parentFile!!, outputFile)
        }
        if (ytAttempt.isSuccess) {
            return@withContext ytAttempt.getOrThrow()
        }

        // Fallback: resolve stream URLs and capture via FFmpegKit with User-Agent
        val streamUrlReq = YoutubeDLRequest(liveUrl.trim()).apply {
            addOption("-g")
            addOption("--no-playlist")
            addOption("-f", "best[height<=720][ext=mp4]/best[height<=720]/best")
        }
        val streamResp = YoutubeDL.getInstance().execute(streamUrlReq, null)
        val directUrls = streamResp.out.orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.startsWith("http") }

        require(directUrls.isNotEmpty()) {
            "Could not resolve live stream URL (${ytAttempt.exceptionOrNull()?.message ?: "stream offline"})."
        }

        val uaFlag = "-user_agent \"Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36\""
        val inputFlags = if (directUrls.size >= 2) {
            "$uaFlag -i \"${directUrls[0]}\" $uaFlag -i \"${directUrls[1]}\""
        } else {
            "$uaFlag -i \"${directUrls[0]}\""
        }

        val transcodeCmd =
            "-y $inputFlags -t $durationSec -c:v libx264 -preset ultrafast -crf 24 -c:a aac -movflags +faststart \"${outputFile.absolutePath}\""
        val session = FFmpegKit.execute(transcodeCmd)
        if (!ReturnCode.isSuccess(session.returnCode) || !outputFile.exists() || outputFile.length() <= 1024L) {
            val detail = session.allLogsAsString?.takeLast(280) ?: session.failStackTrace ?: "unknown FFmpeg error"
            error("Failed to capture live stream segment: $detail")
        }
        outputFile
    }

    suspend fun updateEngine(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._NIGHTLY)
            updatedThisSession = true
            "Downloader engine updated ($status)"
        }
    }

    private fun resolveDownloadedFile(dir: File, expected: File): File {
        if (expected.exists() && expected.length() > 1024L) return expected
        val match = dir.listFiles()
            ?.filter {
                it.isFile &&
                    it.name.startsWith(expected.nameWithoutExtension) &&
                    !it.name.endsWith(".part") &&
                    !it.name.endsWith(".ytdl") &&
                    it.length() > 1024L
            }
            ?.maxByOrNull { it.lastModified() }
        return match ?: error("Downloaded video file was not found on disk.")
    }
}
