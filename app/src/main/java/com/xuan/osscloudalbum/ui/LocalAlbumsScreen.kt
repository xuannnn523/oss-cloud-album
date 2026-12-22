package com.xuan.osscloudalbum.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.xuan.osscloudalbum.data.local.LocalAlbumFolder
import com.xuan.osscloudalbum.data.local.LocalMediaItem
import com.xuan.osscloudalbum.ui.theme.GlassActionButton
import com.xuan.osscloudalbum.ui.theme.GlassBarSurface
import com.xuan.osscloudalbum.ui.theme.GlassCard
import com.xuan.osscloudalbum.ui.theme.GlassIconCircleButton
import com.xuan.osscloudalbum.ui.theme.GlassPillChip
import com.xuan.osscloudalbum.ui.theme.GlassSectionLabel
import com.xuan.osscloudalbum.ui.theme.LocalMacGlass
import com.xuan.osscloudalbum.ui.theme.MacSettingIconBadge
import com.xuan.osscloudalbum.ui.theme.horizontalSafeCutoutPadding
import com.xuan.osscloudalbum.ui.theme.rememberAdaptiveLayoutInfo
import com.xuan.osscloudalbum.util.FormatUtils
import com.xuan.osscloudalbum.util.MediaAccessState

@Composable
fun LocalAlbumsScreen(
    viewModel: AlbumViewModel,
    onDockVisibilityChanged: (Boolean) -> Unit = {},
    bottomDockClearance: Dp = 96.dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val glass = LocalMacGlass.current
    val adaptive = rememberAdaptiveLayoutInfo()
    val density = LocalDensity.current
    var topHeaderHeightPx by remember { mutableIntStateOf(0) }

    val config by viewModel.ossConfig.collectAsState()
    val folders by viewModel.localFolders.collectAsState()
    val isScanning by viewModel.isScanningLocal.collectAsState()
    val syncedKeys by viewModel.syncedKeySet.collectAsState()
    val syncProgress by viewModel.syncProgress.collectAsState()

    var mediaAccess by remember { mutableStateOf(FormatUtils.checkMediaAccess(context)) }
    var openedFolderPath by remember { mutableStateOf<String?>(null) }

    val activeFolder = remember(folders, openedFolderPath) {
        folders.firstOrNull { it.relativePath == openedFolderPath }
    }

    LaunchedEffect(openedFolderPath, activeFolder) {
        if (openedFolderPath != null && activeFolder == null) {
            openedFolderPath = null
        }
    }

    LaunchedEffect(activeFolder != null) {
        onDockVisibilityChanged(activeFolder == null)
    }

    DisposableEffect(Unit) {
        onDispose { onDockVisibilityChanged(true) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        mediaAccess = FormatUtils.checkMediaAccess(context)
        if (mediaAccess != MediaAccessState.DENIED) {
            viewModel.scanLocalAlbums()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mediaAccess = FormatUtils.checkMediaAccess(context)
                if (mediaAccess != MediaAccessState.DENIED && folders.isEmpty()) {
                    viewModel.scanLocalAlbums()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(mediaAccess) {
        if (mediaAccess != MediaAccessState.DENIED) {
            viewModel.scanLocalAlbums()
        }
    }

    if (activeFolder != null) {
        FolderPhotoPickerScreen(
            folder = activeFolder,
            syncedKeys = syncedKeys,
            viewModel = viewModel,
            onBack = { openedFolderPath = null },
        )
        return
    }

    val topListPad = with(density) {
        if (topHeaderHeightPx > 0) topHeaderHeightPx.toDp() + 10.dp else 104.dp
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (mediaAccess == MediaAccessState.DENIED) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalSafeCutoutPadding()
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        top = topListPad,
                        bottom = bottomDockClearance,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                GlassCard(
                    cornerRadius = 26.dp,
                    contentPadding = PaddingValues(28.dp),
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = glass.accent,
                            modifier = Modifier.size(46.dp),
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "授权读取本机相册",
                            color = glass.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "请在系统弹窗中选择「全部允许」",
                            color = glass.textSecondary,
                            fontSize = 13.sp,
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        GlassActionButton(
                            text = "授予权限",
                            onClick = {
                                permissionLauncher.launch(FormatUtils.buildRequiredMediaPermissions())
                            },
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalSafeCutoutPadding(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = topListPad,
                    bottom = bottomDockClearance,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (mediaAccess == MediaAccessState.PARTIAL) {
                    item {
                        GlassCard(
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(14.dp),
                            modifier = Modifier
                                .widthIn(max = adaptive.maxContentWidth)
                                .fillMaxWidth(),
                            onClick = {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = glass.warning,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "当前为「部分照片」权限，点此改为全部允许",
                                    color = glass.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                // Minimalist macOS Control Center Sync Status Card
                item {
                    GlassCard(
                        cornerRadius = 22.dp,
                        contentPadding = PaddingValues(16.dp),
                        modifier = Modifier
                            .widthIn(max = adaptive.maxContentWidth)
                            .fillMaxWidth(),
                    ) {
                        val targetLabel = config.bucketAlias.ifBlank { config.bucketName }.ifBlank { "未选空间" }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MacSettingIconBadge(
                                icon = Icons.Default.CloudSync,
                                tintColor = glass.accent,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = targetLabel,
                                    color = glass.textPrimary,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (syncProgress.isRunning) {
                                        "${syncProgress.processedCount} / ${syncProgress.totalCount} · 新增 ${syncProgress.uploadedCount}"
                                    } else {
                                        "已开启 ${config.selectedAutoFolders.size} 个相册自动同步"
                                    },
                                    color = glass.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                )
                            }

                            if (syncProgress.isRunning) {
                                GlassActionButton(
                                    text = "暂停",
                                    icon = Icons.Default.Stop,
                                    isDestructive = true,
                                    onClick = { viewModel.cancelRunningSync() },
                                )
                            } else {
                                GlassActionButton(
                                    text = "同步",
                                    icon = Icons.Default.CloudUpload,
                                    onClick = { viewModel.triggerImmediateAutoSync() },
                                )
                            }
                        }

                        if (syncProgress.isRunning) {
                            val pct = if (syncProgress.totalCount > 0) {
                                syncProgress.processedCount.toFloat() / syncProgress.totalCount.toFloat()
                            } else 0f
                            Spacer(modifier = Modifier.height(12.dp))
                            if (syncProgress.currentFileName.isNotBlank()) {
                                Text(
                                    text = "${syncProgress.currentFileName.substringAfterLast('/')} (${syncProgress.currentFilePercent}%)",
                                    color = glass.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(5.dp))
                            }
                            LinearProgressIndicator(
                                progress = { pct },
                                color = glass.accent,
                                trackColor = glass.divider,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                            )
                        }
                    }
                }

                // Clean Section Header
                item {
                    val allSelected = folders.isNotEmpty() &&
                        config.selectedAutoFolders.size == folders.size
                    Spacer(modifier = Modifier.height(4.dp))
                    GlassSectionLabel(
                        text = "相册目录 (${folders.size})",
                        modifier = Modifier.widthIn(max = adaptive.maxContentWidth),
                        trailing = {
                            Text(
                                text = if (allSelected) "全部关闭" else "全部开启",
                                color = glass.accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable {
                                    viewModel.enableAllFoldersAutoBackup(!allSelected)
                                },
                            )
                        },
                    )
                }

                // Minimalist Frosted Album Folder Rows
                items(folders, key = { it.relativePath }) { folder ->
                    val isAutoEnabled = folder.relativePath in config.selectedAutoFolders
                    val backedCount = remember(folder.items, syncedKeys, config.rootPrefix) {
                        folder.items.count { viewModel.isLocalItemFullySynced(it, syncedKeys) }
                    }
                    val totalCount = folder.items.size
                    val ratio = if (totalCount > 0) backedCount.toFloat() / totalCount.toFloat() else 0f

                    GlassCard(
                        cornerRadius = 20.dp,
                        contentPadding = PaddingValues(12.dp),
                        modifier = Modifier
                            .widthIn(max = adaptive.maxContentWidth)
                            .fillMaxWidth(),
                        onClick = { openedFolderPath = folder.relativePath },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val coverItem = folder.items.firstOrNull()
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                if (coverItem != null) {
                                    AsyncImage(
                                        model = coverItem.contentUri,
                                        contentDescription = folder.friendlyName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(13.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = folder.friendlyName,
                                        color = glass.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = folder.relativePath.trimEnd('/'),
                                        color = glass.textTertiary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "$backedCount / $totalCount 已备份 · ${FormatUtils.formatBytes(folder.totalSizeBytes)}",
                                    color = if (backedCount == totalCount && totalCount > 0) glass.success else glass.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    color = if (backedCount == totalCount && totalCount > 0) glass.success else glass.accent,
                                    trackColor = glass.divider,
                                    modifier = Modifier
                                        .fillMaxWidth(0.92f)
                                        .height(3.dp)
                                        .clip(CircleShape),
                                )
                            }

                            Switch(
                                checked = isAutoEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.toggleFolderAutoBackup(folder.relativePath, enabled)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = glass.success,
                                ),
                                modifier = Modifier.scale(0.88f),
                            )
                        }
                    }
                }
            }
        }

        // Top Floating Frosted macOS Header Bar (dynamically measured height)
        GlassBarSurface(
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            shadowElevation = 10.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { topHeaderHeightPx = it.height },
        ) {
            val totalItems = folders.sumOf { it.items.size }
            val totalBytes = folders.sumOf { it.totalSizeBytes }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .horizontalSafeCutoutPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxHeaderContentWidth)
                        .fillMaxWidth()
                        .padding(horizontal = if (adaptive.isNarrowPhone) 12.dp else 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "本机相册",
                            color = glass.textPrimary,
                            fontSize = if (adaptive.isNarrowPhone) 18.5.sp else 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (totalItems > 0) {
                            Text(
                                text = "$totalItems 项 · ${FormatUtils.formatBytes(totalBytes)}",
                                color = glass.textSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (config.hasCredentials) {
                        Spacer(modifier = Modifier.width(6.dp))
                        BucketSwitcherPill(viewModel = viewModel)
                        Spacer(modifier = Modifier.width(if (adaptive.isNarrowPhone) 6.dp else 8.dp))
                    }

                    GlassIconCircleButton(
                        icon = Icons.Default.Refresh,
                        contentDescription = "扫描",
                        enabled = !isScanning && mediaAccess != MediaAccessState.DENIED,
                        onClick = { viewModel.scanLocalAlbums() },
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderPhotoPickerScreen(
    folder: LocalAlbumFolder,
    syncedKeys: Set<String>,
    viewModel: AlbumViewModel,
    onBack: () -> Unit,
) {
    val glass = LocalMacGlass.current
    val adaptive = rememberAdaptiveLayoutInfo()
    val density = LocalDensity.current
    val config by viewModel.ossConfig.collectAsState()
    var selectedIds by remember(folder.relativePath) { mutableStateOf(emptySet<Long>()) }
    var previewLocalIndex by remember(folder.relativePath) { mutableStateOf<Int?>(null) }
    var pickerHeaderHeightPx by remember { mutableIntStateOf(0) }
    var uploadBarHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(folder.items.isEmpty()) {
        if (folder.items.isEmpty()) {
            previewLocalIndex = null
            selectedIds = emptySet()
            onBack()
        }
    }

    BackHandler {
        when {
            previewLocalIndex != null -> previewLocalIndex = null
            selectedIds.isNotEmpty() -> selectedIds = emptySet()
            else -> onBack()
        }
    }

    val topPickerPad = with(density) {
        if (pickerHeaderHeightPx > 0) pickerHeaderHeightPx.toDp() + 8.dp else 98.dp
    }
    val bottomPickerPad = with(density) {
        if (selectedIds.isNotEmpty() && uploadBarHeightPx > 0) uploadBarHeightPx.toDp() + 12.dp
        else if (selectedIds.isNotEmpty()) 100.dp
        else 32.dp
    }
    val pickerGridState = rememberLazyGridState()
    val estimatedCols = remember(adaptive.screenWidthDp, adaptive.gridMinCellSize) {
        ((adaptive.screenWidthDp - 16) / adaptive.gridMinCellSize.value.toInt()).coerceAtLeast(3)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = pickerGridState,
            columns = GridCells.Adaptive(minSize = adaptive.gridMinCellSize),
            modifier = Modifier
                .fillMaxSize()
                .horizontalSafeCutoutPadding()
                .photoGridDragSelect(
                    gridState = pickerGridState,
                    totalItemsCount = folder.items.size,
                    selectedKeys = selectedIds,
                    isSelectionMode = selectedIds.isNotEmpty(),
                    startContentPadding = 8.dp,
                    topSafeInset = topPickerPad,
                    bottomSafeInset = bottomPickerPad,
                    keyForIndex = { idx -> folder.items.getOrNull(idx)?.id },
                    onSelectionChanged = { updated -> selectedIds = updated },
                ),
            contentPadding = PaddingValues(
                start = 8.dp,
                end = 8.dp,
                top = topPickerPad,
                bottom = bottomPickerPad,
            ),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(
                count = folder.items.size,
                key = { idx -> folder.items.getOrNull(idx)?.id ?: "empty_local_$idx" },
            ) { idx ->
                val item = folder.items.getOrNull(idx) ?: return@items
                val isSelected = item.id in selectedIds
                val isSynced = viewModel.isLocalItemFullySynced(item, syncedKeys)

                LocalMediaPickerTile(
                    item = item,
                    isSelected = isSelected,
                    isSynced = isSynced,
                    onTapPhoto = {
                        if (selectedIds.isNotEmpty()) {
                            selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                        } else {
                            previewLocalIndex = idx
                        }
                    },
                    onToggleSelect = {
                        selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                    },
                )
            }
        }

        // Right-edge Native-Gallery Fast-Scroll Date Bar for 10,000+ local folder photos
        TimelineFastScroller(
            gridState = pickerGridState,
            totalItems = folder.items.size,
            estimatedColumns = estimatedCols,
            topPadding = topPickerPad,
            bottomPadding = bottomPickerPad,
            contentKey = folder.items,
            dateMillisForItem = { idx ->
                folder.items.getOrNull(idx)?.dateTakenMillis
            },
        )

        // Frosted Top Picker Header (dynamically measured height)
        GlassBarSurface(
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            shadowElevation = 10.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { pickerHeaderHeightPx = it.height },
        ) {
            val allSelected = folder.items.isNotEmpty() && selectedIds.size == folder.items.size
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .horizontalSafeCutoutPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = adaptive.maxHeaderContentWidth)
                        .fillMaxWidth()
                        .padding(horizontal = if (adaptive.isNarrowPhone) 10.dp else 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassIconCircleButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        onClick = onBack,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.friendlyName,
                            color = glass.textPrimary,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (selectedIds.isEmpty()) {
                                "${folder.items.size} 项 · 长按拖动可滑动连选"
                            } else {
                                "已选 ${selectedIds.size} 项 · 横向划过可连选"
                            },
                            color = glass.textSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))
                    GlassPillChip(
                        text = "未备份",
                        selected = false,
                        onClick = {
                            selectedIds = folder.items
                                .filter { !viewModel.isLocalItemFullySynced(it, syncedKeys) }
                                .mapTo(HashSet()) { it.id }
                        },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    GlassPillChip(
                        text = if (allSelected) "全不选" else "全选",
                        selected = allSelected,
                        onClick = {
                            selectedIds = if (allSelected) {
                                emptySet()
                            } else {
                                folder.items.mapTo(HashSet()) { it.id }
                            }
                        },
                    )
                }
            }
        }

        // Floating Glass Upload Capsule (centered on tablets/landscape)
        if (selectedIds.isNotEmpty()) {
            val targetName = config.bucketAlias.ifBlank { config.bucketName }.ifBlank { "OSS" }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { uploadBarHeightPx = it.height }
                    .navigationBarsPadding()
                    .horizontalSafeCutoutPadding()
                    .padding(horizontal = if (adaptive.isNarrowPhone) 16.dp else 28.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                GlassBarSurface(
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .widthIn(max = 440.dp)
                        .fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassActionButton(
                            text = "分享",
                            icon = Icons.Default.Share,
                            isSecondary = true,
                            onClick = {
                                val chosen = folder.items.filter { it.id in selectedIds }
                                viewModel.shareLocalItems(chosen)
                            },
                        )
                        GlassActionButton(
                            text = "上传 ${selectedIds.size} 项至「$targetName」",
                            icon = Icons.Default.CloudUpload,
                            onClick = {
                                viewModel.uploadSelectedItems(selectedIds)
                                selectedIds = emptySet()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Full-Screen Native Local Photo / Live Photo / Video Viewer
        previewLocalIndex?.let { startIdx ->
            LocalMediaViewerOverlay(
                items = folder.items,
                initialIndex = startIdx,
                onShare = { item -> viewModel.shareLocalItems(listOf(item)) },
                onUploadSingle = { item -> viewModel.uploadSelectedItems(setOf(item.id)) },
                onDismiss = { previewLocalIndex = null },
            )
        }
    }
}

@Composable
private fun LocalMediaPickerTile(
    item: LocalMediaItem,
    isSelected: Boolean,
    isSynced: Boolean,
    onTapPhoto: () -> Unit,
    onToggleSelect: () -> Unit,
) {
    val glass = LocalMacGlass.current
    val tileShape = RoundedCornerShape(8.dp)

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(tileShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .then(
                if (isSelected) Modifier.border(2.5.dp, glass.accent, tileShape) else Modifier
            )
            .clickable(onClick = onTapPhoto),
    ) {
        AsyncImage(
            model = item.contentUri,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(glass.accent.copy(alpha = 0.22f)),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .clickable(onClick = onToggleSelect)
                .padding(5.dp),
        ) {
            Icon(
                imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = "选择",
                tint = if (isSelected) glass.accent else Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.30f)),
            )
        }

        if (isSynced) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(glass.success.copy(alpha = 0.88f))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CloudDone,
                    contentDescription = "已备份",
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        if (item.isPairedLivePhoto) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.MotionPhotosOn,
                    contentDescription = "实况",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        } else if (item.isVideo) {
            Text(
                text = FormatUtils.formatDuration(item.durationMillis),
                color = Color.White,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun LocalMediaViewerOverlay(
    items: List<LocalMediaItem>,
    initialIndex: Int,
    onShare: (LocalMediaItem) -> Unit,
    onUploadSingle: (LocalMediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val latestItemsState = rememberUpdatedState(items)
    val safeMaxIdx = (items.size - 1).coerceAtLeast(0)
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, safeMaxIdx),
        pageCount = { latestItemsState.value.size.coerceAtLeast(1) },
    )
    val currentIdx = pagerState.currentPage.coerceIn(0, safeMaxIdx)
    val currentItem = items.getOrNull(currentIdx)
    if (currentItem == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var isPlayingLive by remember(currentItem.id) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A10)),
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            pageSpacing = 14.dp,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            val isCurrent = page == currentIdx
            val liveClip = item.companionLiveVideo
            if (item.isVideo) {
                LocalVideoSurface(uri = item.contentUri, isActive = isCurrent, showController = true, onEnded = {})
            } else if (isCurrent && isPlayingLive && liveClip != null) {
                LocalVideoSurface(
                    uri = liveClip.contentUri,
                    isActive = true,
                    showController = false,
                    onEnded = { isPlayingLive = false },
                )
            } else {
                AsyncImage(
                    model = item.contentUri,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Top Bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .horizontalSafeCutoutPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xCC1C2433))
                .border(0.8.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(22.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentItem.displayName,
                    color = Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${currentIdx + 1}/${items.size} · ${FormatUtils.formatBytes(currentItem.totalPairSizeBytes)} · ${FormatUtils.formatFullDateTime(currentItem.dateTakenMillis)}",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (currentItem.isPairedLivePhoto) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isPlayingLive) Color(0x4430D158) else Color.White.copy(alpha = 0.14f))
                        .clickable { isPlayingLive = !isPlayingLive }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (isPlayingLive) Icons.Default.StopCircle else Icons.Default.MotionPhotosOn,
                        contentDescription = null,
                        tint = Color(0xFF30D158),
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isPlayingLive) "实况中" else "实况",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }
        }

        // Bottom Capsule
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xCC1C2433))
                .border(0.8.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(24.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassActionButton(
                text = "分享",
                icon = Icons.Default.Share,
                isSecondary = true,
                onClick = { onShare(currentItem) },
            )
            GlassActionButton(
                text = "上传至云端",
                icon = Icons.Default.CloudUpload,
                onClick = { onUploadSingle(currentItem) },
            )
        }
    }
}

@Composable
private fun LocalVideoSurface(
    uri: Uri,
    isActive: Boolean,
    showController: Boolean,
    onEnded: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = isActive
        }
    }
    DisposableEffect(player, onEnded) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) onEnded()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(isActive) {
        if (isActive) player.play() else player.pause()
    }
    DisposableEffect(uri) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = showController
            }
        },
        update = { view ->
            view.player = player
            view.useController = showController
        },
        modifier = Modifier.fillMaxSize(),
    )
}
