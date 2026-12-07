package com.omniclipper.app.media

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.omniclipper.app.model.AspectRatioSpec
import com.omniclipper.app.model.ClipVariant
import com.omniclipper.app.model.FramingMode
import com.omniclipper.app.model.SubtitleSegment
import com.omniclipper.app.model.TargetPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class ClipRenderer {

    suspend fun createAnalysisProxy(
        sourceFile: File,
        workDir: File,
        onProgress: (String) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        if (sourceFile.length() <= 24L * 1024L * 1024L) {
            return@withContext sourceFile
        }
        onProgress("Compressing video for fast Gemini AI scan...")
        val proxyFile = File(workDir, "proxy_${System.currentTimeMillis()}.mp4")
        val cmd = "-y -i \"${sourceFile.absolutePath}\" " +
            "-vf \"scale='min(480,iw)':-2,fps=2\" -c:v libx264 -preset ultrafast -crf 32 " +
            "-c:a aac -b:a 48k -ac 1 -movflags +faststart \"${proxyFile.absolutePath}\""
        val session = FFmpegKit.execute(cmd)
        if (ReturnCode.isSuccess(session.returnCode) && proxyFile.exists() && proxyFile.length() > 1024L) {
            proxyFile
        } else {
            sourceFile
        }
    }

    suspend fun renderVariants(
        sourceFile: File,
        clipsDir: File,
        workDir: File,
        clipId: String,
        startSec: Double,
        endSec: Double,
        subtitles: List<SubtitleSegment>,
        platforms: List<TargetPlatform>,
        framingMode: FramingMode,
        burnSubtitles: Boolean,
        watermarkText: String,
        onProgress: (String) -> Unit
    ): List<ClipVariant> = withContext(Dispatchers.IO) {
        clipsDir.mkdirs()
        workDir.mkdirs()

        val groupedByAspect = platforms.groupBy { it.aspectRatio }
        val durationSec = (endSec - startSec).coerceAtLeast(3.0)

        val rendered = mutableListOf<ClipVariant>()
        for ((aspect, targetPlatforms) in groupedByAspect) {
            onProgress("Rendering ${aspect.id} (${aspect.width}x${aspect.height})...")
            val outFile = File(clipsDir, "${clipId}_${aspect.id.replace(":", "x")}.mp4")
            val assFile = if (burnSubtitles && subtitles.isNotEmpty()) {
                writeAssSubtitles(
                    file = File(workDir, "subs_${clipId}_${aspect.width}x${aspect.height}.ass"),
                    aspect = aspect,
                    clipStartSec = startSec,
                    clipDurationSec = durationSec,
                    subtitles = subtitles
                )
            } else null

            val success = renderSingle(
                sourceFile = sourceFile,
                outFile = outFile,
                startSec = startSec,
                durationSec = durationSec,
                aspect = aspect,
                framingMode = framingMode,
                assFile = assFile,
                watermarkText = watermarkText
            )
            runCatching { assFile?.delete() }

            if (success && outFile.exists() && outFile.length() > 0L) {
                rendered += ClipVariant(
                    aspectRatio = aspect,
                    filePath = outFile.absolutePath,
                    platforms = targetPlatforms
                )
            }
        }
        rendered
    }

    private fun renderSingle(
        sourceFile: File,
        outFile: File,
        startSec: Double,
        durationSec: Double,
        aspect: AspectRatioSpec,
        framingMode: FramingMode,
        assFile: File?,
        watermarkText: String
    ): Boolean {
        val baseGraph = buildScaleGraph(aspect, framingMode)
        val escapedAss = assFile?.absolutePath
            ?.replace("\\", "/")
            ?.replace(":", "\\:")

        val watermarkFilter = if (watermarkText.isNotBlank() && File("/system/fonts/Roboto-Bold.ttf").exists()) {
            val safeText = watermarkText
                .replace("\\", "\\\\")
                .replace(":", "\\:")
                .replace("'", "\\'")
            ",drawtext=fontfile=/system/fonts/Roboto-Bold.ttf:text='$safeText':fontcolor=white@0.72:fontsize=30:x=(w-text_w)/2:y=70:shadowcolor=black@0.7:shadowx=2:shadowy=2"
        } else ""

        // Attempt 1: Full filter graph with burned-in ASS captions + watermark
        if (escapedAss != null) {
            val fullGraph = "$baseGraph,subtitles='$escapedAss':fontsdir=/system/fonts$watermarkFilter[vout]"
            val cmd = buildFfmpegCmd(sourceFile, outFile, startSec, durationSec, fullGraph)
            val session = FFmpegKit.execute(cmd)
            if (ReturnCode.isSuccess(session.returnCode) && outFile.exists() && outFile.length() > 0L) {
                return true
            }
        }

        // Attempt 2: Framing + optional watermark without ASS subtitles (safe fallback)
        val fallbackGraph = "$baseGraph$watermarkFilter[vout]"
        val fallbackCmd = buildFfmpegCmd(sourceFile, outFile, startSec, durationSec, fallbackGraph)
        val fallbackSession = FFmpegKit.execute(fallbackCmd)
        if (ReturnCode.isSuccess(fallbackSession.returnCode) && outFile.exists() && outFile.length() > 0L) {
            return true
        }

        // Attempt 3: Basic scale/pad fallback
        val basicGraph = "[0:v]scale=${aspect.width}:${aspect.height}:force_original_aspect_ratio=decrease," +
            "pad=${aspect.width}:${aspect.height}:(ow-iw)/2:(oh-ih)/2:black[vout]"
        val basicCmd = buildFfmpegCmd(sourceFile, outFile, startSec, durationSec, basicGraph)
        val basicSession = FFmpegKit.execute(basicCmd)
        return ReturnCode.isSuccess(basicSession.returnCode) && outFile.exists() && outFile.length() > 0L
    }

    private fun buildScaleGraph(aspect: AspectRatioSpec, framingMode: FramingMode): String {
        val w = aspect.width
        val h = aspect.height
        return when (framingMode) {
            FramingMode.CENTER_CROP -> {
                "[0:v]scale=$w:$h:force_original_aspect_ratio=increase,crop=$w:$h,setsar=1"
            }
            FramingMode.BLUR_FILL -> {
                "[0:v]split=2[bgsrc][fgsrc];" +
                    "[bgsrc]scale=$w:$h:force_original_aspect_ratio=increase,crop=$w:$h,boxblur=24:4,eq=brightness=-0.12[bg];" +
                    "[fgsrc]scale=$w:$h:force_original_aspect_ratio=decrease[fg];" +
                    "[bg][fg]overlay=(W-w)/2:(H-h)/2,setsar=1"
            }
        }
    }

    private fun buildFfmpegCmd(
        sourceFile: File,
        outFile: File,
        startSec: Double,
        durationSec: Double,
        filterComplex: String
    ): String {
        val startStr = String.format(Locale.US, "%.2f", startSec)
        val durStr = String.format(Locale.US, "%.2f", durationSec)
        return "-y -ss $startStr -t $durStr -i \"${sourceFile.absolutePath}\" " +
            "-filter_complex \"$filterComplex\" " +
            "-map \"[vout]\" -map 0:a? " +
            "-c:v libx264 -preset veryfast -crf 21 -pix_fmt yuv420p " +
            "-c:a aac -b:a 128k -movflags +faststart \"${outFile.absolutePath}\""
    }

    private fun writeAssSubtitles(
        file: File,
        aspect: AspectRatioSpec,
        clipStartSec: Double,
        clipDurationSec: Double,
        subtitles: List<SubtitleSegment>
    ): File {
        val fontSize = (aspect.height * 0.036).toInt().coerceIn(36, 68)
        val marginV = (aspect.height * 0.14).toInt().coerceIn(80, 290)
        val sb = StringBuilder()
        sb.appendLine("[Script Info]")
        sb.appendLine("ScriptType: v4.00+")
        sb.appendLine("PlayResX: ${aspect.width}")
        sb.appendLine("PlayResY: ${aspect.height}")
        sb.appendLine()
        sb.appendLine("[V4+ Styles]")
        sb.appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
        sb.appendLine("Style: Default,Roboto,$fontSize,&H00FFFFFF,&H0000FFFF,&H00000000,&H80000000,-1,0,0,0,100,100,0,0,1,4,2,2,60,60,$marginV,1")
        sb.appendLine()
        sb.appendLine("[Events]")
        sb.appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")

        for (seg in subtitles) {
            val relStart = (seg.startSec - clipStartSec).coerceIn(0.0, clipDurationSec)
            val relEnd = (seg.endSec - clipStartSec).coerceIn(0.0, clipDurationSec)
            if (relEnd <= relStart + 0.1) continue
            val cleanText = seg.text.replace("\n", " ").replace("{", "").replace("}", "").trim()
            if (cleanText.isBlank()) continue
            sb.appendLine("Dialogue: 0,${formatAssTime(relStart)},${formatAssTime(relEnd)},Default,,0,0,0,,$cleanText")
        }

        file.writeText(sb.toString())
        return file
    }

    private fun formatAssTime(sec: Double): String {
        val totalCs = (sec * 100.0).toLong().coerceAtLeast(0L)
        val cs = totalCs % 100
        val totalSec = totalCs / 100
        val s = totalSec % 60
        val m = (totalSec / 60) % 60
        val h = totalSec / 3600
        return String.format(Locale.US, "%d:%02d:%02d.%02d", h, m, s, cs)
    }
}
