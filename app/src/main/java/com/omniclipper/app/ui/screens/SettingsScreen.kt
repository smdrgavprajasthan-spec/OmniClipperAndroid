package com.omniclipper.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.omniclipper.app.ui.MainViewModel
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel
) {
    val settings by viewModel.settings.collectAsState()
    var geminiStatus by remember { mutableStateOf("") }
    var ytStatus by remember { mutableStateOf("") }
    var igStatus by remember { mutableStateOf("") }
    var fbStatus by remember { mutableStateOf("") }
    var engineStatus by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Setup & Connections",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "All keys & logins stay encrypted on your phone. Set this up once, then just paste links and tap Clip.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 1. Google AI Studio API Key
        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Step 1: Google AI Studio (Gemini Key)", fontWeight = FontWeight.Bold)
                Text(
                    "Get a free key from aistudio.google.com -> Get API key -> Create API key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = settings.geminiApiKey,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(geminiApiKey = v) } },
                    label = { Text("Google AI Studio API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.geminiModel,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(geminiModel = v) } },
                    label = { Text("Gemini Model ID (default: gemini-2.5-flash)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.testGeminiKey { geminiStatus = it } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test Gemini Connection")
                }
                if (geminiStatus.isNotBlank()) {
                    Text(geminiStatus, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // 2. YouTube OAuth Setup
        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Step 2: YouTube Auto-Post Login", fontWeight = FontWeight.Bold)
                Text(
                    "In Google Cloud Console -> Enable YouTube Data API v3 -> Create OAuth Client ID (Desktop app) -> paste below and tap Sign in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (settings.ytChannelName.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Connected Channel: ${settings.ytChannelName}",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = {
                            viewModel.disconnectYouTube()
                            ytStatus = ""
                        }) {
                            Text("Disconnect")
                        }
                    }
                }
                OutlinedTextField(
                    value = settings.ytClientId,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(ytClientId = v) } },
                    label = { Text("Google OAuth Client ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.ytClientSecret,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(ytClientSecret = v) } },
                    label = { Text("Google OAuth Client Secret (if Desktop client)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.signInYouTube { ytStatus = it } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sign in with Google (YouTube)")
                }
                if (ytStatus.isNotBlank()) {
                    Text(ytStatus, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // 3. Instagram & Facebook Setup
        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Step 3: Instagram & Facebook Auto-Post", fontWeight = FontWeight.Bold)
                Text(
                    "Requires an Instagram Professional account linked to a Facebook Page + Meta Graph API token. (Or skip this and use 1-Tap Share on any clip!)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (settings.igUsername.isNotBlank()) {
                    Text("Instagram: ${settings.igUsername}", color = MaterialTheme.colorScheme.primary)
                }
                OutlinedTextField(
                    value = settings.igUserId,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(igUserId = v) } },
                    label = { Text("Instagram Business User ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.igAccessToken,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(igAccessToken = v) } },
                    label = { Text("Instagram Long-Lived Access Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { viewModel.testInstagram { igStatus = it } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test Instagram Connection")
                }
                if (igStatus.isNotBlank()) Text(igStatus, style = MaterialTheme.typography.bodySmall)

                Spacer(Modifier.height(6.dp))
                if (settings.fbPageName.isNotBlank()) {
                    Text("Facebook Page: ${settings.fbPageName}", color = MaterialTheme.colorScheme.primary)
                }
                OutlinedTextField(
                    value = settings.fbPageId,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(fbPageId = v) } },
                    label = { Text("Facebook Page ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.fbPageAccessToken,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(fbPageAccessToken = v) } },
                    label = { Text("Facebook Page Access Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { viewModel.testFacebook { fbStatus = it } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test Facebook Page Connection")
                }
                if (fbStatus.isNotBlank()) Text(fbStatus, style = MaterialTheme.typography.bodySmall)
            }
        }

        // 4. Captions, Watermarks & Auto-Post Rules
        Card {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Step 4: Clipping & Automation Rules", fontWeight = FontWeight.Bold)

                SettingSwitchRow(
                    title = "Burn-in Subtitles on Video",
                    checked = settings.burnSubtitles,
                    onCheckedChange = { c -> viewModel.updateSettings { it.copy(burnSubtitles = c) } }
                )
                SettingSwitchRow(
                    title = "Auto-Add Creator Credits in Caption",
                    checked = settings.includeCredits,
                    onCheckedChange = { c -> viewModel.updateSettings { it.copy(includeCredits = c) } }
                )
                SettingSwitchRow(
                    title = "Enable Hands-Free Auto-Post",
                    checked = settings.autoPostEnabled,
                    onCheckedChange = { c -> viewModel.updateSettings { it.copy(autoPostEnabled = c) } }
                )

                OutlinedTextField(
                    value = settings.watermarkText,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(watermarkText = v) } },
                    label = { Text("Optional Video Watermark Text (e.g. @YourHandle)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Max Clips per Video: ${settings.maxClipsPerVideo}")
                Slider(
                    value = settings.maxClipsPerVideo.toFloat(),
                    onValueChange = { v ->
                        viewModel.updateSettings { it.copy(maxClipsPerVideo = v.roundToInt()) }
                    },
                    valueRange = 1f..8f,
                    steps = 6
                )

                Text("Min AI Score for Auto-Post: ${settings.minAutoPostScore}/100")
                Slider(
                    value = settings.minAutoPostScore.toFloat(),
                    onValueChange = { v ->
                        viewModel.updateSettings { it.copy(minAutoPostScore = v.roundToInt()) }
                    },
                    valueRange = 50f..95f,
                    steps = 8
                )

                Text("Daily Auto-Post Limit: ${settings.dailyPostLimit} posts/day")
                Slider(
                    value = settings.dailyPostLimit.toFloat(),
                    onValueChange = { v ->
                        viewModel.updateSettings { it.copy(dailyPostLimit = v.roundToInt()) }
                    },
                    valueRange = 1f..20f,
                    steps = 18
                )

                OutlinedButton(
                    onClick = { viewModel.updateDownloaderEngine { engineStatus = it } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Update YouTube Downloader Engine (yt-dlp)")
                }
                if (engineStatus.isNotBlank()) {
                    Text(engineStatus, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
