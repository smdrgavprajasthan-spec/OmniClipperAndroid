package com.omniclipper.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.omniclipper.app.model.ClipStatus
import com.omniclipper.app.ui.screens.ClipHomeScreen
import com.omniclipper.app.ui.screens.LiveWatchScreen
import com.omniclipper.app.ui.screens.ReviewQueueScreen
import com.omniclipper.app.ui.screens.SettingsScreen

private data class NavTab(
    val label: String,
    val icon: ImageVector
)

@Composable
fun OmniClipperRoot(viewModel: MainViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val toastMsg by viewModel.toastMessage.collectAsState()
    val clips by viewModel.clips.collectAsState()
    val pendingCount = clips.count { it.status == ClipStatus.PENDING_REVIEW }

    LaunchedEffect(toastMsg) {
        val msg = toastMsg
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val tabs = listOf(
        NavTab("Clip", Icons.Default.ContentCut),
        NavTab("Live", Icons.Default.LiveTv),
        NavTab("Queue", Icons.Default.VideoLibrary),
        NavTab("Setup", Icons.Default.Settings)
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = {
                            if (index == 2 && pendingCount > 0) {
                                BadgedBox(badge = { Badge { Text("$pendingCount") } }) {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            } else {
                                Icon(tab.icon, contentDescription = tab.label)
                            }
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        val mod = Modifier.padding(innerPadding)
        when (selectedTab) {
            0 -> ClipHomeScreen(
                modifier = mod,
                viewModel = viewModel,
                onOpenSetup = { selectedTab = 3 },
                onOpenQueue = { selectedTab = 2 }
            )
            1 -> LiveWatchScreen(
                modifier = mod,
                viewModel = viewModel
            )
            2 -> ReviewQueueScreen(
                modifier = mod,
                viewModel = viewModel
            )
            3 -> SettingsScreen(
                modifier = mod,
                viewModel = viewModel
            )
        }
    }
}
