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

    suspend fun fetchMetadata(url: String): VideoMetadata = withContext(Dispatchers.IO) {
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
        url: String,
        outputDir: File,
        startTimeRange: String? = null,
        endTimeRange: String? = null,
        onProgress: (String) -> Unit
    ): DownloadedVideo = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        onProgress("Reading video details...")
        val meta = runCatching { fetchMetadata(url) }.getOrNull()
        val outFile = File(outputDir, "source_${System.currentTimeMillis()}.mp4")

        if (meta?.isLive == true && startTimeRange.isNullOrBlank()) {
            onProgress("Stream is currently LIVE! Capturing live window...")
            val liveFile = captureLiveWindow(url, outFile, durationSec = 150)
            return@withContext DownloadedVideo(
                file = liveFile,
                title = meta.title,
                channel = meta.channel,
                wasLive = true
            )
        }

        val req = YoutubeDLRequest(url.trim()).apply {
            addOption("--no-playlist")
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
            if (progress >= 0f) {
                onProgress("Downloading video... ${progress.toInt()}%")
            }
        }

        val finalFile = resolveDownloadedFile(outputDir, outFile)
        DownloadedVideo(
            file = finalFile,
            title = meta?.title ?: finalFile.nameWithoutExtension,
            channel = meta?.channel ?: "Creator",
            wasLive = meta?.isLive ?: false
        )
    }

    suspend fun captureLiveWindow(
        liveUrl: String,
        outputFile: File,
        durationSec: Int = 150
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()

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

        require(directUrls.isNotEmpty()) { "Could not resolve active live stream URL." }

        val inputFlags = if (directUrls.size >= 2) {
            "-i \"${directUrls[0]}\" -i \"${directUrls[1]}\""
        } else {
            "-i \"${directUrls[0]}\""
        }

        val copyCmd = "-y $inputFlags -t $durationSec -c copy -movflags +faststart \"${outputFile.absolutePath}\""
        val copySession = FFmpegKit.execute(copyCmd)
        if (ReturnCode.isSuccess(copySession.returnCode) && outputFile.exists() && outputFile.length() > 1024L) {
            return@withContext outputFile
        }

        val transcodeCmd =
            "-y $inputFlags -t $durationSec -c:v libx264 -preset ultrafast -crf 24 -c:a aac -movflags +faststart \"${outputFile.absolutePath}\""
        val transcodeSession = FFmpegKit.execute(transcodeCmd)
        if (!ReturnCode.isSuccess(transcodeSession.returnCode) || !outputFile.exists()) {
            error("Failed to capture live stream segment: ${transcodeSession.failStackTrace ?: "FFmpeg error"}")
        }
        outputFile
    }

    suspend fun updateEngine(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
            "Downloader engine status: $status"
        }
    }

    private fun resolveDownloadedFile(dir: File, expected: File): File {
        if (expected.exists() && expected.length() > 0L) return expected
        val match = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(expected.nameWithoutExtension) }
            ?.maxByOrNull { it.lastModified() }
        return match ?: error("Downloaded video file was not found on disk.")
    }
}
