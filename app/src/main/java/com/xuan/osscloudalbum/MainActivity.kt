package com.xuan.osscloudalbum

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xuan.osscloudalbum.ui.AlbumViewModel
import com.xuan.osscloudalbum.ui.AppUpdateDialog
import com.xuan.osscloudalbum.ui.CloudTimelineScreen
import com.xuan.osscloudalbum.ui.CloudViewerOverlay
import com.xuan.osscloudalbum.ui.LocalAlbumsScreen
import com.xuan.osscloudalbum.ui.SyncSettingsScreen
import com.xuan.osscloudalbum.ui.theme.MacAmbientBackground
import com.xuan.osscloudalbum.ui.theme.MacDockItem
import com.xuan.osscloudalbum.ui.theme.MacFloatingDock
import com.xuan.osscloudalbum.ui.theme.MacGlassTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MacGlassTheme {
                OssAlbumMainApp()
            }
        }
    }
}

@Composable
private fun OssAlbumMainApp(
    viewModel: AlbumViewModel = viewModel(),
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var dockVisible by remember { mutableStateOf(true) }
    var dockHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val dockClearanceDp = with(density) {
        if (!dockVisible) 20.dp
        else if (dockHeightPx > 0) (dockHeightPx.toDp() + 10.dp)
        else 96.dp
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val ossConfig by viewModel.ossConfig.collectAsState()
    val updateUiState by viewModel.updateUiState.collectAsState()
    val viewerInitialIndex by viewModel.viewerInitialIndex.collectAsState()
    val filteredCloudObjects by viewModel.filteredCloudObjects.collectAsState()

    val dockItems = remember {
        listOf(
            MacDockItem("云端", Icons.Outlined.Cloud),
            MacDockItem("本机", Icons.Outlined.PhotoLibrary),
            MacDockItem("设置", Icons.Outlined.Tune),
        )
    }

    LaunchedEffect(selectedTab) {
        dockVisible = true
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(ossConfig.isConfigured) {
        if (ossConfig.isConfigured) {
            viewModel.checkForAppUpdate(manualTrigger = false)
        }
    }

    MacAmbientBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            when (selectedTab) {
                0 -> CloudTimelineScreen(
                    viewModel = viewModel,
                    onNavigateToSettings = { selectedTab = 2 },
                    onDockVisibilityChanged = { dockVisible = it },
                    bottomDockClearance = dockClearanceDp,
                )

                1 -> LocalAlbumsScreen(
                    viewModel = viewModel,
                    onDockVisibilityChanged = { dockVisible = it },
                    bottomDockClearance = dockClearanceDp,
                )

                2 -> SyncSettingsScreen(
                    viewModel = viewModel,
                    bottomDockClearance = dockClearanceDp,
                )
            }

            AnimatedVisibility(
                visible = dockVisible,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { dockHeightPx = it.height },
            ) {
                MacFloatingDock(
                    items = dockItems,
                    selectedIndex = selectedTab,
                    onSelect = { selectedTab = it },
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 460.dp)
                    .then(
                        if (dockVisible && dockHeightPx > 0) {
                            Modifier.padding(
                                bottom = with(density) { dockHeightPx.toDp() + 6.dp },
                                start = 16.dp,
                                end = 16.dp,
                            )
                        } else {
                            Modifier
                                .navigationBarsPadding()
                                .padding(bottom = 76.dp, start = 16.dp, end = 16.dp)
                        }
                    ),
            )
        }

        val openIdx = viewerInitialIndex
        if (openIdx != null && filteredCloudObjects.isNotEmpty()) {
            CloudViewerOverlay(
                items = filteredCloudObjects,
                initialIndex = openIdx,
                viewModel = viewModel,
                onDismiss = { viewModel.closeCloudViewer() },
            )
        }
    }

    if (updateUiState.availableUpdate != null) {
        AppUpdateDialog(
            state = updateUiState,
            onStartDownload = { viewModel.startAppUpdateDownload() },
            onDismiss = { viewModel.dismissUpdateDialog() },
        )
    }
}
