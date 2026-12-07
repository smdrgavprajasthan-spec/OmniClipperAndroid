package com.omniclipper.app.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omniclipper.app.model.ContentCategory
import com.omniclipper.app.model.FramingMode
import com.omniclipper.app.model.TargetPlatform
import com.omniclipper.app.ui.MainViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveWatchScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel
) {
    val liveTargets by viewModel.liveTargets.collectAsState()
    val statusLog by viewModel.statusLog.collectAsState()

    var liveUrl by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(ContentCategory.PODCAST_INTERVIEW) }
    var customPrompt by remember { mutableStateOf("") }
    var framing by remember { mutableStateOf(FramingMode.BLUR_FILL) }
    var pollMinutes by remember { mutableIntStateOf(3) }
    var segmentSeconds by remember { mutableIntStateOf(150) }
    var platforms by remember {
        mutableStateOf(
            setOf(
                TargetPlatform.YOUTUBE_SHORTS,
                TargetPlatform.INSTAGRAM_REELS,
                TargetPlatform.FACEBOOK_REELS
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "YouTube Live Watch",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Watch active YouTube Live streams in the background, capture rolling segments, auto-clip highlights with Gemini, and delete raw chunks automatically.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { viewModel.startLiveWatchService() },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Start Watching")
            }
            OutlinedButton(
                onClick = { viewModel.stopLiveWatchService() },
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Stop")
            }
        }

        Text(
            text = "Engine Status: $statusLog",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )

        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Add YouTube Live Channel or Stream", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = liveUrl,
                    onValueChange = { liveUrl = it },
                    label = { Text("YouTube Live URL (e.g. youtube.com/@channel/live)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label / Show Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContentCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.displayName) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TargetPlatform.entries.forEach { p ->
                        val selected = p in platforms
                        FilterChip(
                            selected = selected,
                            onClick = {
                                platforms = if (selected) platforms - p else platforms + p
                            },
                            label = { Text("${p.displayName} (${p.aspectRatio.id})") }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 5, 10).forEach { min ->
                        FilterChip(
                            selected = pollMinutes == min,
                            onClick = { pollMinutes = min },
                            label = { Text("Every ${min}m") }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(90, 150, 240).forEach { sec ->
                        FilterChip(
                            selected = segmentSeconds == sec,
                            onClick = { segmentSeconds = sec },
                            label = { Text("Capture ${sec}s") }
                        )
                    }
                }
                OutlinedTextField(
                    value = customPrompt,
                    onValueChange = { customPrompt = it },
                    label = { Text("Optional focus instructions") },
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        viewModel.addLiveTarget(
                            url = liveUrl,
                            label = label,
                            category = category,
                            customPrompt = customPrompt,
                            platforms = platforms.toList(),
                            framing = framing,
                            pollMinutes = pollMinutes,
                            segmentSeconds = segmentSeconds
                        )
                        liveUrl = ""
                        label = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add Live Stream")
                }
            }
        }

        if (liveTargets.isNotEmpty()) {
            Text("Saved Live Streams", fontWeight = FontWeight.Bold)
            liveTargets.forEach { target ->
                Card {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(target.label, fontWeight = FontWeight.Bold)
                            Text(
                                target.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${target.category.displayName} • ${target.lastStatus}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Switch(
                            checked = target.enabled,
                            onCheckedChange = { viewModel.toggleLiveTarget(target.id, it) }
                        )
                        IconButton(onClick = { viewModel.removeLiveTarget(target.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
