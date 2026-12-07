package com.omniclipper.app.social

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.omniclipper.app.model.ClipItem
import java.io.File

object ShareHelper {

    fun copyMetadataToClipboard(context: Context, clip: ClipItem) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val fullText = buildString {
            appendLine(clip.title)
            appendLine()
            append(clip.fullSocialCaption())
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("OmniClipper Caption", fullText))
    }

    fun shareVideoWithCaption(context: Context, clip: ClipItem, videoFile: File) {
        copyMetadataToClipboard(context, clip)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            videoFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, clip.title)
            putExtra(Intent.EXTRA_TEXT, clip.fullSocialCaption())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share Clip (Caption copied to clipboard!)")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
