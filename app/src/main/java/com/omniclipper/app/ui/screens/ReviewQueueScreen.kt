package com.omniclipper.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.omniclipper.app.model.ClipItem
import com.omniclipper.app.model.ClipStatus
import com.omniclipper.app.ui.MainViewModel
import java.io.File

@Composable
fun ReviewQueueScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel
) {
    val clips by viewModel.clips.collectAsState()
    var filterStatus by remember { mutableStateOf<ClipStatus?>(null) }

    val filtered = remember(clips, filterStatus) {
        if (filterStatus == null) clips else clips.filter { it.status == filterStatus }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Review & Post Queue",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = filterStatus == null,
                onClick = { filterStatus = null },
                label = { Text("All (${clips.size})") }
            )
            FilterChip(
                selected = filterStatus == ClipStatus.PENDING_REVIEW,
                onClick = { filterStatus = ClipStatus.PENDING_REVIEW },
                label = { Text("Pending") }
            )
            FilterChip(
                selected = filterStatus == ClipStatus.POSTED,
                onClick = { filterStatus = ClipStatus.POSTED },
                label = { Text("Posted") }
            )
            FilterChip(
                selected = filterStatus == ClipStatus.REJECTED,
                onClick = { filterStatus = ClipStatus.REJECTED },
                label = { Text("Rejected") }
            )
        }

        if (filtered.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("No clips yet", fontWeight = FontWeight.Bold)
                    Text(
                        "Paste a YouTube video or YouTube Live link on the Clip tab, or start Live Watch.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { clip ->
                    ClipCard(clip = clip, viewModel = viewModel)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClipCard(
    clip: ClipItem,
    viewModel: MainViewModel
) {
    var selectedVariantIdx by remember(clip.id) { mutableIntStateOf(0) }
    var showPlayer by remember(clip.id) { mutableStateOf(false) }
    var editing by remember(clip.id) { mutableStateOf(false) }

    var titleText by remember(clip.id, clip.title) { mutableStateOf(clip.title) }
    var captionText by remember(clip.id, clip.caption) { mutableStateOf(clip.caption) }
    var creditsText by remember(clip.id, clip.credits) { mutableStateOf(clip.credits) }
    var hashtagsText by remember(clip.id, clip.hashtags) {
        mutableStateOf(clip.hashtags.joinToString(" "))
    }
    var tagsText by remember(clip.id, clip.tags) {
        mutableStateOf(clip.tags.joinToString(", "))
    }

    val activeVariant = clip.variants.getOrNull(selectedVariantIdx) ?: clip.variants.firstOrNull()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text("Score ${clip.score}/100 • ${clip.status.name}") }
                )
                Row {
                    IconButton(onClick = { viewModel.copyCaption(clip) }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Caption")
                    }
                    IconButton(onClick = { viewModel.rejectClip(clip.id) }) {
                        Icon(Icons.Default.Close, contentDescription = "Reject")
                    }
                    IconButton(onClick = { viewModel.deleteClip(clip.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
            }

            Text(clip.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = "From: ${clip.sourceChannel} • ${clip.category.displayName} • " +
                    "Hook ${clip.hookScore} | Clarity ${clip.clarityScore} | Share ${clip.shareScore}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (clip.variants.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    clip.variants.forEachIndexed { idx, variant ->
                        FilterChip(
                            selected = selectedVariantIdx == idx,
                            onClick = { selectedVariantIdx = idx },
                            label = { Text(variant.aspectRatio.label) }
                        )
                    }
                }
            }

            if (activeVariant != null) {
                if (showPlayer) {
                    InlineVideoPlayer(filePath = activeVariant.filePath)
                } else {
                    OutlinedButton(
                        onClick = { showPlayer = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PlayCircle, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Preview ${activeVariant.aspectRatio.id} Video")
                    }
                }
            }

            if (editing) {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = captionText,
                    onValueChange = { captionText = it },
                    label = { Text("Caption / Description") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                OutlinedTextField(
                    value = creditsText,
                    onValueChange = { creditsText = it },
                    label = { Text("Credits") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = hashtagsText,
                    onValueChange = { hashtagsText = it },
                    label = { Text("Hashtags") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it },
                    label = { Text("YouTube SEO Tags (comma separated)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        viewModel.updateClipMetadata(
                            clipId = clip.id,
                            title = titleText,
                            caption = captionText,
                            credits = creditsText,
                            hashtagsCsv = hashtagsText,
                            tagsCsv = tagsText
                        )
                        editing = false
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Save Changes")
                }
            } else {
                Text(
                    text = clip.fullSocialCaption(),
                    style = MaterialTheme.typography.bodySmall
                )
                if (clip.tags.isNotEmpty()) {
                    Text(
                        text = "Tags: ${clip.tags.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { editing = true }) {
                    Text("Edit Title, Caption, Credits, Hashtags & Tags")
                }
            }

            if (clip.postedPlatforms.isNotEmpty()) {
                clip.postedPlatforms.forEach { (platform, url) ->
                    Text(
                        text = "Posted ($platform): $url",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            clip.lastError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.postClipToConnected(clip) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Auto-Post")
                }
                if (activeVariant != null) {
                    OutlinedButton(
                        onClick = { viewModel.shareClip(clip, activeVariant.filePath) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Share IG/FB")
                    }
                }
            }

            val allTargets = clip.variants.flatMap { it.platforms }.distinct()
            if (allTargets.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    allTargets.forEach { platform ->
                        AssistChip(
                            onClick = { viewModel.postClipToSinglePlatform(clip, platform) },
                            label = { Text("Post -> ${platform.displayName}") }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineVideoPlayer(filePath: String) {
    val context = LocalContext.current
    val player = remember(filePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(filePath))))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
    )
}
