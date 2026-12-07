package com.omniclipper.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
fun ClipHomeScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel,
    onOpenSetup: () -> Unit,
    onOpenQueue: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val statusLog by viewModel.statusLog.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val sharedUrl by viewModel.sharedUrlInput.collectAsState()

    var urlText by remember { mutableStateOf("") }
    var startRange by remember { mutableStateOf("") }
    var endRange by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(ContentCategory.PODCAST_INTERVIEW) }
    var customPrompt by remember { mutableStateOf("") }
    var framingMode by remember { mutableStateOf(FramingMode.BLUR_FILL) }
    var selectedPlatforms by remember {
        mutableStateOf(
            setOf(
                TargetPlatform.YOUTUBE_SHORTS,
                TargetPlatform.INSTAGRAM_REELS,
                TargetPlatform.FACEBOOK_REELS
            )
        )
    }

    LaunchedEffect(sharedUrl) {
        if (sharedUrl.isNotBlank()) {
            urlText = sharedUrl
            viewModel.setSharedUrl("")
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.startLocalClip(
                uri = uri,
                category = selectedCategory,
                customPrompt = customPrompt,
                platforms = selectedPlatforms.toList(),
                framing = framingMode
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "OmniClipper AI",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Turn any YouTube video, YouTube Live, or phone video into multi-platform clips with AI captions, credits & hashtags.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (settings.geminiApiKey.isBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Setup Needed", fontWeight = FontWeight.Bold)
                        Text(
                            "Paste your free Google AI Studio API Key in Setup to enable AI clipping.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    TextButton(onClick = onOpenSetup) {
                        Text("Setup")
                    }
                }
            }
        }

        if (isBusy || statusLog != "Idle") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isBusy) "Working locally..." else "Last Status",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row {
                            if (isBusy) {
                                TextButton(onClick = { viewModel.cancelAllProcessing() }) {
                                    Text("Cancel", color = MaterialTheme.colorScheme.error)
                                }
                            }
                            TextButton(onClick = onOpenQueue) {
                                Text("View Queue")
                            }
                        }
                    }
                    if (isBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(statusLog, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("1. Video Source", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("YouTube Video or YouTube Live URL") },
                    placeholder = { Text("https://youtube.com/watch?v=... or /live/...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startRange,
                        onValueChange = { startRange = it },
                        label = { Text("Start (optional)") },
                        placeholder = { Text("00:10:00") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endRange,
                        onValueChange = { endRange = it },
                        label = { Text("End (optional)") },
                        placeholder = { Text("00:25:00") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "Tip: For a 3-hour YouTube Live replay, enter a slice like 00:15:00 to 00:40:00 for faster mobile processing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = { videoPicker.launch("video/*") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Or Pick Video from Phone Storage")
                }
            }
        }

        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("2. Content Style (All Non-Gaming Niches)", fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ContentCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.displayName) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customPrompt,
                    onValueChange = { customPrompt = it },
                    label = { Text("Custom AI Instructions (optional)") },
                    placeholder = { Text("e.g. Find moments about AI startups or actionable health tips") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
            }
        }

        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("3. Target Platforms & Resolutions", fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TargetPlatform.entries.forEach { platform ->
                        val isSelected = platform in selectedPlatforms
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedPlatforms = if (isSelected) {
                                    selectedPlatforms - platform
                                } else {
                                    selectedPlatforms + platform
                                }
                            },
                            label = { Text("${platform.displayName} (${platform.aspectRatio.id})") }
                        )
                    }
                }

                Text("Framing Style", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FramingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = framingMode == mode,
                            onClick = { framingMode = mode },
                            label = { Text(mode.displayName) }
                        )
                    }
                }
                Text(
                    text = framingMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Button(
            onClick = {
                viewModel.startUrlClip(
                    url = urlText,
                    category = selectedCategory,
                    customPrompt = customPrompt,
                    platforms = selectedPlatforms.toList(),
                    framing = framingMode,
                    startRange = startRange,
                    endRange = endRange
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Start Auto-Clipping", fontWeight = FontWeight.Bold)
        }
    }
}
