package com.xuan.osscloudalbum.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.xuan.osscloudalbum.data.local.LocalMediaScanner
import com.xuan.osscloudalbum.ui.theme.GlassActionButton
import com.xuan.osscloudalbum.ui.theme.GlassBarSurface
import com.xuan.osscloudalbum.ui.theme.GlassCard
import com.xuan.osscloudalbum.ui.theme.GlassIconCircleButton
import com.xuan.osscloudalbum.ui.theme.GlassPillChip
import com.xuan.osscloudalbum.ui.theme.LocalMacGlass
import com.xuan.osscloudalbum.ui.theme.horizontalSafeCutoutPadding
import com.xuan.osscloudalbum.ui.theme.rememberAdaptiveLayoutInfo
import com.xuan.osscloudalbum.util.CacheKeyUtils
import com.xuan.osscloudalbum.util.FormatUtils

private sealed interface TimelineGridEntry {
    val anchorMillis: Long

    data class DateHeader(
        val dayKey: Long,
        val title: String,
        val count: Int,
        val dayKeys: Set<String>,
        override val anchorMillis: Long,
    ) : TimelineGridEntry

    data class MediaCell(
        val item: CloudDisplayItem,
        val flatIndex: Int,
    ) : TimelineGridEntry {
        override val anchorMillis: Long get() = item.takenAtMillis
    }
}

@Composable
fun CloudTimelineScreen(
    viewModel: AlbumViewModel,
    onNavigateToSettings: () -> Unit,
    onDockVisibilityChanged: (Boolean) -> Unit = {},
    bottomDockClearance: Dp = 96.dp,
) {
    val glass = LocalMacGlass.current
    val adaptive = rememberAdaptiveLayoutInfo()
    val density = LocalDensity.current
    val config by viewModel.ossConfig.collectAsState()
    val cloudObjects by viewModel.filteredCloudObjects.collectAsState()
    val folders by viewModel.cloudFolders.collectAsState()
    val filterStats by viewModel.cloudFilterStats.collectAsState()
    val selectedFolder by viewModel.selectedCloudFolder.collectAsState()
    val searchQuery by viewModel.cloudSearchQuery.collectAsState()
    val isRefreshing by viewModel.isRefreshingCloud.collectAsState()
    val cloudError by viewModel.cloudError.collectAsState()
    val totalStats by viewModel.totalCloudStats.collectAsState()
    val syncProgress by viewModel.syncProgress.collectAsState()
    val batchOpState by viewModel.batchCloudOpState.collectAsState()
    val localMediaIndex by viewModel.localMediaIndex.collectAsState()
    val invalidLocalKeys by viewModel.invalidLocalKeys.collectAsState()

    val haptic = LocalHapticFeedback.current

    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var batchMoveOrCopyMode by remember { mutableStateOf<Boolean?>(null) } // true = move, false = copy
    var showSearchBar by remember { mutableStateOf(false) }
    var topHeaderHeightPx by remember { mutableIntStateOf(0) }
    var batchBarHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(isSelectionMode) {
        onDockVisibilityChanged(!isSelectionMode)
    }

    DisposableEffect(Unit) {
        onDispose { onDockVisibilityChanged(true) }
    }

    LaunchedEffect(config.bucketName) {
        isSelectionMode = false
        selectedKeys = emptySet()
    }

    LaunchedEffect(cloudObjects.isEmpty()) {
        if (cloudObjects.isEmpty()) {
            isSelectionMode = false
            selectedKeys = emptySet()
            showBatchDeleteConfirm = false
        }
    }

    BackHandler(enabled = isSelectionMode || showSearchBar) {
        if (isSelectionMode) {
            isSelectionMode = false
            selectedKeys = emptySet()
        } else if (showSearchBar) {
            showSearchBar = false
            viewModel.setCloudSearchQuery("")
        }
    }

    LaunchedEffect(config.isConfigured, config.bucketName) {
        if (config.isConfigured && totalStats.first == 0 && !isRefreshing) {
            viewModel.refreshCloudAlbum()
        }
    }

    val selectedEntities = remember(cloudObjects, selectedKeys) {
        if (selectedKeys.isEmpty()) emptyList()
        else cloudObjects.filter { it.objectKey in selectedKeys }
    }

    // Strictly newest-first (closest to Today at the very top, descending by epochDay & takenAtMillis)
    val timelineEntries = remember(cloudObjects) {
        val list = ArrayList<TimelineGridEntry>(cloudObjects.size + 64)
        val byEpochDay = java.util.TreeMap<Long, MutableList<Pair<CloudDisplayItem, Int>>>(Comparator.reverseOrder())
        cloudObjects.forEachIndexed { idx, item ->
            val dayKey = FormatUtils.epochDayKey(item.takenAtMillis)
            byEpochDay.getOrPut(dayKey) { mutableListOf() }.add(item to idx)
        }
        for ((dayKey, itemsWithIdx) in byEpochDay) {
            itemsWithIdx.sortByDescending { it.first.takenAtMillis }
            val newestInDayMillis = itemsWithIdx.first().first.takenAtMillis
            val dateTitle = FormatUtils.formatTimelineDateHeader(newestInDayMillis)
            val dayKeySet = itemsWithIdx.mapTo(HashSet(itemsWithIdx.size)) { it.first.objectKey }
            list.add(
                TimelineGridEntry.DateHeader(
                    dayKey = dayKey,
                    title = dateTitle,
                    count = itemsWithIdx.size,
                    dayKeys = dayKeySet,
                    anchorMillis = newestInDayMillis,
                )
            )
            for ((displayItem, flatIdx) in itemsWithIdx) {
                list.add(TimelineGridEntry.MediaCell(displayItem, flatIdx))
            }
        }
        list
    }

    val gridState = rememberLazyGridState()
    val estimatedCols = remember(adaptive.screenWidthDp, adaptive.gridMinCellSize) {
        ((adaptive.screenWidthDp - 16) / adaptive.gridMinCellSize.value.toInt()).coerceAtLeast(3)
    }

    val hasFilterRow = config.isConfigured
    val hasStatusBanner = batchOpState.isRunning || syncProgress.isRunning
    val fallbackTopPad = when {
        hasFilterRow && hasStatusBanner -> 182.dp
        hasFilterRow -> 136.dp
        hasStatusBanner -> 144.dp
        else -> 98.dp
    }
    val topGridPad = with(density) {
        if (topHeaderHeightPx > 0) topHeaderHeightPx.toDp() + 8.dp else fallbackTopPad
    }
    val bottomGridPad = with(density) {
        if (isSelectionMode && batchBarHeightPx > 0) batchBarHeightPx.toDp() + 12.dp
        else if (isSelectionMode) 96.dp
        else bottomDockClearance
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!config.isConfigured) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalSafeCutoutPadding()
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        top = topGridPad,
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
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = null,
                            tint = glass.accent,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "尚未连接存储空间",
                            color = glass.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "直连阿里云 OSS，原画实况备份与浏览",
                            color = glass.textSecondary,
                            fontSize = 13.sp,
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        GlassActionButton(
                            text = "配置 OSS",
                            onClick = onNavigateToSettings,
                        )
                    }
                }
            }
        } else if (cloudObjects.isEmpty() && !isRefreshing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalSafeCutoutPadding()
                    .padding(
                        start = 32.dp,
                        end = 32.dp,
                        top = topGridPad,
                        bottom = bottomDockClearance,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val emptyText = when {
                    cloudError != null -> cloudError!!
                    searchQuery.isNotBlank() -> "未找到匹配「$searchQuery」的照片"
                    selectedFolder == AlbumViewModel.FAVORITES_FOLDER -> "「收藏」文件夹暂为空\n预览照片时点击右上角 ★ 即可自动同步到此处"
                    selectedFolder != null -> "文件夹「${selectedFolder!!.trimEnd('/')}」暂无照片\n可在其他相册多选照片后「移动 / 复制」到此处"
                    else -> "暂无云端照片"
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (selectedFolder == AlbumViewModel.FAVORITES_FOLDER) Icons.Default.StarBorder else Icons.Outlined.Cloud,
                        contentDescription = null,
                        tint = if (selectedFolder == AlbumViewModel.FAVORITES_FOLDER) Color(0xFFFFB800) else glass.textTertiary,
                        modifier = Modifier.size(50.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = emptyText,
                        color = if (cloudError != null) glass.danger else glass.textSecondary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = adaptive.gridMinCellSize),
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalSafeCutoutPadding()
                    .photoGridDragSelect(
                        gridState = gridState,
                        totalItemsCount = timelineEntries.size,
                        selectedKeys = selectedKeys,
                        isSelectionMode = isSelectionMode,
                        startContentPadding = 8.dp,
                        topSafeInset = topGridPad,
                        bottomSafeInset = bottomGridPad,
                        keyForIndex = { idx ->
                            (timelineEntries.getOrNull(idx) as? TimelineGridEntry.MediaCell)?.item?.objectKey
                        },
                        onEnterSelectionMode = { isSelectionMode = true },
                        onSelectionChanged = { updated -> selectedKeys = updated },
                    ),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = topGridPad,
                    bottom = bottomGridPad,
                ),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(
                    count = timelineEntries.size,
                    key = { idx ->
                        when (val e = timelineEntries.getOrNull(idx)) {
                            is TimelineGridEntry.DateHeader -> "hdr_day_${e.dayKey}"
                            is TimelineGridEntry.MediaCell -> "${e.item.bucketName}|${e.item.objectKey}"
                            null -> "empty_$idx"
                        }
                    },
                    span = { idx ->
                        when (timelineEntries.getOrNull(idx)) {
                            is TimelineGridEntry.DateHeader -> GridItemSpan(maxLineSpan)
                            else -> GridItemSpan(1)
                        }
                    },
                ) { idx ->
                    val entry = timelineEntries.getOrNull(idx) ?: return@items
                    when (entry) {
                        is TimelineGridEntry.DateHeader -> {
                            val allDaySelected = isSelectionMode &&
                                entry.dayKeys.isNotEmpty() &&
                                entry.dayKeys.all { it in selectedKeys }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = entry.title,
                                        color = glass.textPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${entry.count}",
                                        color = glass.textTertiary,
                                        fontSize = 12.sp,
                                    )
                                }

                                if (isSelectionMode) {
                                    GlassPillChip(
                                        text = if (allDaySelected) "取消" else "全选当天",
                                        selected = allDaySelected,
                                        onClick = {
                                            selectedKeys = if (allDaySelected) {
                                                selectedKeys - entry.dayKeys
                                            } else {
                                                selectedKeys + entry.dayKeys
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        is TimelineGridEntry.MediaCell -> {
                            val key = entry.item.objectKey
                            val isSelected = isSelectionMode && key in selectedKeys
                            val localUri = remember(key, entry.item.primary.sizeBytes, localMediaIndex, invalidLocalKeys) {
                                viewModel.resolveLocalMediaUri(entry.item.primary, localMediaIndex, invalidLocalKeys)
                            }
                            CloudThumbnailTile(
                                item = entry.item,
                                localUri = localUri,
                                viewModel = viewModel,
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (isSelectionMode) {
                                        selectedKeys = if (key in selectedKeys) {
                                            selectedKeys - key
                                        } else {
                                            selectedKeys + key
                                        }
                                    } else {
                                        viewModel.openCloudViewer(entry.flatIndex)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // Right-edge Native-Gallery Fast-Scroll Date Bar
            TimelineFastScroller(
                gridState = gridState,
                totalItems = timelineEntries.size,
                estimatedColumns = estimatedCols,
                topPadding = topGridPad,
                bottomPadding = bottomGridPad,
                contentKey = timelineEntries,
                isFullSpanItem = { idx ->
                    timelineEntries.getOrNull(idx) is TimelineGridEntry.DateHeader
                },
                dateMillisForItem = { idx ->
                    timelineEntries.getOrNull(idx)?.anchorMillis
                },
            )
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .horizontalSafeCutoutPadding()
                    .padding(bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isSelectionMode) {
                    val selectedBytes = selectedEntities.sumOf { it.totalSizeBytes }
                    val allSelected = cloudObjects.isNotEmpty() && selectedEntities.size == cloudObjects.size
                    Row(
                        modifier = Modifier
                            .widthIn(max = adaptive.maxHeaderContentWidth)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassIconCircleButton(
                            icon = Icons.Default.Close,
                            contentDescription = "取消",
                            onClick = {
                                isSelectionMode = false
                                selectedKeys = emptySet()
                            },
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已选 ${selectedEntities.size} 项",
                                color = glass.textPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (selectedBytes > 0L) {
                                Text(
                                    text = FormatUtils.formatBytes(selectedBytes) + " · 支持滑动连选",
                                    color = glass.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Text(
                                    text = "横向划过或长按拖动即可连续多选",
                                    color = glass.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        GlassPillChip(
                            text = if (allSelected) "全不选" else "全选",
                            selected = allSelected,
                            onClick = {
                                selectedKeys = if (allSelected) {
                                    emptySet()
                                } else {
                                    cloudObjects.mapTo(HashSet(cloudObjects.size)) { it.objectKey }
                                }
                            },
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .widthIn(max = adaptive.maxHeaderContentWidth)
                            .fillMaxWidth()
                            .padding(horizontal = if (adaptive.isNarrowPhone) 12.dp else 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "云相册",
                                color = glass.textPrimary,
                                fontSize = if (adaptive.isNarrowPhone) 18.5.sp else 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (config.isConfigured && totalStats.first > 0) {
                                Text(
                                    text = "${totalStats.first} 项 · ${FormatUtils.formatBytes(totalStats.second)}",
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

                        if (config.isConfigured) {
                            GlassIconCircleButton(
                                icon = if (showSearchBar) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "搜索",
                                onClick = {
                                    showSearchBar = !showSearchBar
                                    if (!showSearchBar) viewModel.setCloudSearchQuery("")
                                },
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }

                        if (config.isConfigured && cloudObjects.isNotEmpty()) {
                            GlassIconCircleButton(
                                icon = Icons.Default.Checklist,
                                contentDescription = "多选",
                                onClick = {
                                    isSelectionMode = true
                                    selectedKeys = emptySet()
                                },
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }

                        if (config.isConfigured) {
                            if (isRefreshing) {
                                Box(
                                    modifier = Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = glass.accent,
                                    )
                                }
                            } else {
                                GlassIconCircleButton(
                                    icon = Icons.Default.Refresh,
                                    contentDescription = "刷新",
                                    onClick = { viewModel.refreshCloudAlbum() },
                                )
                            }
                        }
                    }
                }

                if (showSearchBar && config.isConfigured) {
                    val searchShape = RoundedCornerShape(16.dp)
                    Row(
                        modifier = Modifier
                            .widthIn(max = adaptive.maxHeaderContentWidth)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(searchShape)
                            .background(glass.pillFill)
                            .border(0.8.dp, glass.borderHighlight.copy(alpha = 0.65f), searchShape)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = glass.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "搜索日期(如 2025-10)、文件名、相机、实况…",
                                    color = glass.textTertiary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.setCloudSearchQuery(it) },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = glass.textPrimary,
                                    fontSize = 13.5.sp,
                                ),
                                cursorBrush = SolidColor(glass.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "清空",
                                tint = glass.textSecondary,
                                modifier = Modifier
                                    .size(17.dp)
                                    .clickable { viewModel.setCloudSearchQuery("") },
                            )
                        }
                    }
                }

                if (hasFilterRow) {
                    LazyRow(
                        modifier = Modifier
                            .widthIn(max = adaptive.maxHeaderContentWidth)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        item {
                            GlassPillChip(
                                text = "全部",
                                selected = selectedFolder == null,
                                onClick = { viewModel.selectCloudFolder(null) },
                            )
                        }
                        item {
                            val favTitle = if (filterStats.favoriteCount > 0) {
                                "收藏 (${filterStats.favoriteCount})"
                            } else {
                                "收藏"
                            }
                            GlassPillChip(
                                text = favTitle,
                                leadingIcon = Icons.Default.Star,
                                selected = selectedFolder == AlbumViewModel.FAVORITES_FOLDER,
                                onClick = { viewModel.selectCloudFolder(AlbumViewModel.FAVORITES_FOLDER) },
                            )
                        }
                        if (filterStats.liveCount > 0) {
                            item {
                                GlassPillChip(
                                    text = "实况 (${filterStats.liveCount})",
                                    leadingIcon = Icons.Default.MotionPhotosOn,
                                    selected = selectedFolder == AlbumViewModel.FILTER_LIVE_PHOTOS,
                                    onClick = { viewModel.selectCloudFolder(AlbumViewModel.FILTER_LIVE_PHOTOS) },
                                )
                            }
                        }
                        if (filterStats.videoCount > 0) {
                            item {
                                GlassPillChip(
                                    text = "视频 (${filterStats.videoCount})",
                                    leadingIcon = Icons.Default.PlayArrow,
                                    selected = selectedFolder == AlbumViewModel.FILTER_VIDEOS,
                                    onClick = { viewModel.selectCloudFolder(AlbumViewModel.FILTER_VIDEOS) },
                                )
                            }
                        }
                        items(folders) { folder ->
                            val shortName = LocalMediaScanner.friendlyFolderLabel(folder)
                            GlassPillChip(
                                text = shortName,
                                selected = selectedFolder == folder,
                                onClick = { viewModel.selectCloudFolder(folder) },
                            )
                        }
                        item {
                            GlassPillChip(
                                text = "新建文件夹",
                                leadingIcon = Icons.Default.Add,
                                selected = false,
                                onClick = { showCreateFolderDialog = true },
                            )
                        }
                    }
                }

                if (batchOpState.isRunning) {
                    val pct = if (batchOpState.totalCount > 0) {
                        batchOpState.processedCount.toFloat() / batchOpState.totalCount.toFloat()
                    } else 0f
                    Column(
                        modifier = Modifier
                            .widthIn(max = adaptive.maxHeaderContentWidth)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${batchOpState.actionLabel} ${batchOpState.processedCount}/${batchOpState.totalCount}",
                                color = glass.textSecondary,
                                fontSize = 11.5.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "取消",
                                color = glass.danger,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { viewModel.cancelBatchCloudOp() },
                            )
                        }
                        LinearProgressIndicator(
                            progress = { pct },
                            color = glass.accent,
                            trackColor = glass.divider,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape),
                        )
                    }
                } else if (syncProgress.isRunning) {
                    val pct = if (syncProgress.totalCount > 0) {
                        syncProgress.processedCount.toFloat() / syncProgress.totalCount.toFloat()
                    } else 0f
                    Column(
                        modifier = Modifier
                            .widthIn(max = adaptive.maxHeaderContentWidth)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        Text(
                            text = "同步中 ${syncProgress.processedCount}/${syncProgress.totalCount}",
                            color = glass.textSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                        LinearProgressIndicator(
                            progress = { pct },
                            color = glass.accent,
                            trackColor = glass.divider,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape),
                        )
                    }
                }
            }
        }

        // Floating Glass Multi-Select Native Gallery Action Dock (Star, Move, Copy, Share, Download, Delete)
        if (isSelectionMode) {
            val allSelectedAreFav = selectedEntities.isNotEmpty() && selectedEntities.all { it.isFavorite }
            val canAct = selectedEntities.isNotEmpty() && !batchOpState.isRunning
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { batchBarHeightPx = it.height }
                    .navigationBarsPadding()
                    .horizontalSafeCutoutPadding()
                    .padding(horizontal = if (adaptive.isNarrowPhone) 12.dp else 20.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                GlassBarSurface(
                    shape = RoundedCornerShape(26.dp),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BatchDockActionItem(
                            icon = if (allSelectedAreFav) Icons.Default.StarBorder else Icons.Default.Star,
                            label = if (allSelectedAreFav) "取消收藏" else "收藏",
                            tint = Color(0xFFFFB800),
                            enabled = canAct,
                            onClick = {
                                val targets = selectedEntities
                                viewModel.batchSetFavorite(targets, makeFavorite = !allSelectedAreFav) {
                                    isSelectionMode = false
                                    selectedKeys = emptySet()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        BatchDockActionItem(
                            icon = Icons.Default.DriveFileMove,
                            label = "移动",
                            tint = glass.textPrimary,
                            enabled = canAct,
                            onClick = { batchMoveOrCopyMode = true },
                            modifier = Modifier.weight(1f),
                        )
                        BatchDockActionItem(
                            icon = Icons.Default.ContentCopy,
                            label = "复制",
                            tint = glass.textPrimary,
                            enabled = canAct,
                            onClick = { batchMoveOrCopyMode = false },
                            modifier = Modifier.weight(1f),
                        )
                        BatchDockActionItem(
                            icon = Icons.Default.Share,
                            label = "分享",
                            tint = glass.textPrimary,
                            enabled = canAct,
                            onClick = {
                                val targets = selectedEntities
                                viewModel.shareCloudItems(targets)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        BatchDockActionItem(
                            icon = Icons.Default.Download,
                            label = "下载",
                            tint = glass.accent,
                            enabled = canAct,
                            onClick = {
                                val targets = selectedEntities
                                viewModel.batchDownloadCloudItems(targets) {
                                    isSelectionMode = false
                                    selectedKeys = emptySet()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        BatchDockActionItem(
                            icon = Icons.Default.DeleteOutline,
                            label = "删除",
                            tint = glass.danger,
                            enabled = canAct,
                            onClick = { showBatchDeleteConfirm = true },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        CreateCloudFolderDialog(
            onConfirm = { name ->
                showCreateFolderDialog = false
                viewModel.createNewCloudFolder(name, selectAfterCreate = true)
            },
            onDismiss = { showCreateFolderDialog = false },
        )
    }

    batchMoveOrCopyMode?.let { isMove ->
        MoveOrCopyFolderDialog(
            itemCount = selectedEntities.size,
            isMove = isMove,
            existingFolders = folders,
            currentFolderHint = selectedFolder,
            onSelectTargetFolder = { targetFolder ->
                batchMoveOrCopyMode = null
                val targets = selectedEntities
                viewModel.moveOrCopyCloudItems(
                    items = targets,
                    rawTargetFolder = targetFolder,
                    isMove = isMove,
                ) {
                    isSelectionMode = false
                    selectedKeys = emptySet()
                }
            },
            onDismiss = { batchMoveOrCopyMode = null },
        )
    }

    if (showBatchDeleteConfirm && selectedEntities.isNotEmpty()) {
        val totalBytes = selectedEntities.sumOf { it.totalSizeBytes }
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("删除 ${selectedEntities.size} 项云端文件？", fontWeight = FontWeight.SemiBold) },
            text = {
                Text("共 ${FormatUtils.formatBytes(totalBytes)}，仅从 OSS「${config.bucketName}」移除，不影响本机照片。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBatchDeleteConfirm = false
                        val targets = selectedEntities
                        viewModel.batchDeleteCloudItems(targets) {
                            isSelectionMode = false
                            selectedKeys = emptySet()
                        }
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun CloudThumbnailTile(
    item: CloudDisplayItem,
    localUri: Uri?,
    viewModel: AlbumViewModel,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val glass = LocalMacGlass.current
    var localLoadFailed by remember(item.bucketName, item.objectKey, localUri) {
        mutableStateOf(false)
    }
    val useLocal = localUri != null && !localLoadFailed
    val thumbUrl = remember(item.bucketName, item.objectKey, useLocal) {
        if (useLocal) null else viewModel.getThumbnailUrl(item.primary)
    }
    val cacheKey = remember(item.bucketName, item.objectKey, item.primary.eTag, useLocal) {
        val prefix = if (useLocal) "lthumb" else "thumb"
        CacheKeyUtils.coilCacheKey(prefix, item.bucketName, item.objectKey, item.primary.eTag)
    }
    val tileShape = RoundedCornerShape(8.dp)

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(tileShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .then(
                if (isSelected) Modifier.border(2.5.dp, glass.accent, tileShape) else Modifier
            )
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(if (useLocal) localUri else thumbUrl)
                .diskCacheKey(cacheKey)
                .memoryCacheKey(cacheKey)
                .crossfade(true)
                .build(),
            contentDescription = item.fileName,
            contentScale = ContentScale.Crop,
            onError = {
                if (useLocal) {
                    localLoadFailed = true
                    viewModel.markLocalUriFailed(item.objectKey)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(glass.accent.copy(alpha = 0.22f)),
            )
        }

        if (isSelectionMode) {
            Icon(
                imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) glass.accent else Color.White.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(21.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f)),
            )
        }

        // Golden Favorite Star (`★`) badge at bottom-left
        if (item.isFavorite) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "已收藏",
                    tint = Color(0xFFFFD60A),
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        // Live Photo badge (`◎`) vs Standalone Video play badge (`▶`)
        if (item.isPairedLivePhoto) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .padding(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.MotionPhotosOn,
                    contentDescription = "实况照片",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        } else if (item.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "视频",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun BatchDockActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectiveTint = if (enabled) tint else tint.copy(alpha = 0.35f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = effectiveTint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = effectiveTint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
