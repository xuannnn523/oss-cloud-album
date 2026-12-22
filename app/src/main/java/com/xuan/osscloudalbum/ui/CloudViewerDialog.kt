package com.xuan.osscloudalbum.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import coil.size.Size
import com.xuan.osscloudalbum.OssCloudAlbumApp
import com.xuan.osscloudalbum.data.db.CloudObjectEntity
import com.xuan.osscloudalbum.ui.theme.horizontalSafeCutoutPadding
import com.xuan.osscloudalbum.ui.theme.rememberAdaptiveLayoutInfo
import com.xuan.osscloudalbum.util.CacheKeyUtils
import com.xuan.osscloudalbum.util.FormatUtils
import com.xuan.osscloudalbum.util.MediaDetailedInfo
import com.xuan.osscloudalbum.util.MotionPhotoProbeResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private val QuickLookGlassFill = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF232B3A).copy(alpha = 0.80f),
        Color(0xFF141923).copy(alpha = 0.72f),
    )
)
private val SheetGlassFill = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF1F2736).copy(alpha = 0.94f),
        Color(0xFF121722).copy(alpha = 0.96f),
    )
)
private val QuickLookGlassBorder = Color.White.copy(alpha = 0.22f)

@Composable
fun CloudViewerOverlay(
    items: List<CloudDisplayItem>,
    initialIndex: Int,
    viewModel: AlbumViewModel,
    onDismiss: () -> Unit,
) {
    var showDetailsSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        if (showDetailsSheet) {
            showDetailsSheet = false
        } else {
            onDismiss()
        }
    }

    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val folders by viewModel.cloudFolders.collectAsState()
    val localMediaIndex by viewModel.localMediaIndex.collectAsState()
    val invalidLocalKeys by viewModel.invalidLocalKeys.collectAsState()
    var currentScale by remember { mutableFloatStateOf(1f) }
    var rotationQuarterTurns by remember { mutableIntStateOf(0) }
    var externalZoomCommand by remember { mutableStateOf<Pair<Long, Float>?>(null) }
    var showChromeBars by remember { mutableStateOf(true) }
    var loadRawOriginal by remember { mutableStateOf(false) }
    var isSlideshowPlaying by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var moveOrCopyTargetMode by remember { mutableStateOf<Boolean?>(null) } // true = move, false = copy
    var showRenameDialog by remember { mutableStateOf(false) }
    var confirmDeleteTarget by remember { mutableStateOf<CloudDisplayItem?>(null) }

    val latestItemsState = rememberUpdatedState(items)
    val safeMaxIndex = (items.size - 1).coerceAtLeast(0)
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, safeMaxIndex),
        pageCount = { latestItemsState.value.size.coerceAtLeast(1) },
    )

    val currentPageIdx = pagerState.currentPage.coerceIn(0, safeMaxIndex)
    LaunchedEffect(items.size) {
        if (items.isNotEmpty() && pagerState.currentPage >= items.size) {
            pagerState.scrollToPage((items.size - 1).coerceAtLeast(0))
        }
    }
    val currentItem = items.getOrNull(currentPageIdx)
    if (currentItem == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    // Live Photo video source: either paired dual-file `.mp4` (preferring local URI, else streaming URL)
    // OR single-file embedded Motion Photo probed via 256KB Range header & extracted on-demand on play!
    val pairedLiveLocalUri = remember(
        currentItem.bucketName,
        currentItem.companionLiveVideo?.objectKey,
        localMediaIndex,
        invalidLocalKeys,
    ) {
        currentItem.companionLiveVideo?.let {
            viewModel.resolveLocalMediaUri(it, localMediaIndex, invalidLocalKeys)
        }
    }
    val pairedLiveVideoUrl = remember(currentItem.bucketName, currentItem.objectKey, currentItem.companionLiveVideo?.objectKey) {
        currentItem.companionLiveVideo?.let { viewModel.getOriginalUrl(it) }
    }
    var motionProbeResult by remember(currentItem.bucketName, currentItem.objectKey) {
        mutableStateOf(MotionPhotoProbeResult(isMotionPhoto = false))
    }
    var embeddedLiveVideoFile by remember(currentItem.bucketName, currentItem.objectKey) {
        mutableStateOf<File?>(null)
    }
    var isLoadingLiveVideo by remember(currentItem.bucketName, currentItem.objectKey) {
        mutableStateOf(false)
    }
    var isPlayingLive by remember(currentItem.bucketName, currentItem.objectKey) {
        mutableStateOf(false)
    }

    val hasLiveCapability = !currentItem.isVideo &&
        (pairedLiveLocalUri != null || !pairedLiveVideoUrl.isNullOrBlank() || motionProbeResult.isMotionPhoto)

    val activeLivePrimaryUri: Uri? = remember(pairedLiveLocalUri, pairedLiveVideoUrl, embeddedLiveVideoFile) {
        when {
            pairedLiveLocalUri != null -> pairedLiveLocalUri
            !pairedLiveVideoUrl.isNullOrBlank() -> Uri.parse(pairedLiveVideoUrl)
            embeddedLiveVideoFile != null -> Uri.fromFile(embeddedLiveVideoFile)
            else -> null
        }
    }
    val activeLiveFallbackUri: Uri? = remember(pairedLiveLocalUri, pairedLiveVideoUrl) {
        if (pairedLiveLocalUri != null && !pairedLiveVideoUrl.isNullOrBlank()) {
            Uri.parse(pairedLiveVideoUrl)
        } else {
            null
        }
    }
    val activeLiveCacheKey: String = remember(currentItem.bucketName, currentItem.objectKey, currentItem.companionLiveVideo?.objectKey) {
        val target = currentItem.companionLiveVideo ?: currentItem.primary
        CacheKeyUtils.videoCacheKey(target.bucketName, target.objectKey, target.eTag)
    }

    fun triggerLivePlayback() {
        if (isPlayingLive) {
            isPlayingLive = false
            return
        }
        if (activeLivePrimaryUri != null) {
            isPlayingLive = true
            return
        }
        if (motionProbeResult.isMotionPhoto && !isLoadingLiveVideo) {
            val targetItem = currentItem.primary
            val probeSnapshot = motionProbeResult
            isLoadingLiveVideo = true
            coroutineScope.launch {
                val extracted = viewModel.resolveSingleFileMotionVideo(targetItem, probeSnapshot)
                isLoadingLiveVideo = false
                if (extracted != null) {
                    embeddedLiveVideoFile = extracted
                    isPlayingLive = true
                }
            }
        }
    }

    // Media EXIF / Device / GPS Info state
    var detailsInfo by remember(currentItem.bucketName, currentItem.objectKey) {
        mutableStateOf<MediaDetailedInfo?>(null)
    }
    var isLoadingDetails by remember(currentItem.bucketName, currentItem.objectKey) {
        mutableStateOf(false)
    }

    LaunchedEffect(currentItem.bucketName, currentItem.objectKey) {
        currentScale = 1f
        rotationQuarterTurns = 0
        externalZoomCommand = null
        loadRawOriginal = false
        isPlayingLive = false
        isLoadingLiveVideo = false
        embeddedLiveVideoFile = null
        motionProbeResult = MotionPhotoProbeResult(isMotionPhoto = false)
        detailsInfo = null
        if (!currentItem.isVideo && currentItem.companionLiveVideo == null) {
            motionProbeResult = viewModel.probeSingleFileMotionPhoto(currentItem.primary)
        }
    }

    // Native Gallery Auto-Slideshow (3.5s interval)
    LaunchedEffect(isSlideshowPlaying, currentPageIdx, items.size) {
        if (isSlideshowPlaying && items.size > 1) {
            delay(3500L)
            val nextPage = (currentPageIdx + 1) % items.size
            pagerState.animateScrollToPage(nextPage)
        } else if (items.size <= 1) {
            isSlideshowPlaying = false
        }
    }

    LaunchedEffect(showDetailsSheet, currentItem.bucketName, currentItem.objectKey) {
        if (showDetailsSheet && detailsInfo == null && !isLoadingDetails) {
            isLoadingDetails = true
            detailsInfo = viewModel.loadMediaDetails(
                item = currentItem,
                hasEmbeddedLive = motionProbeResult.isMotionPhoto || embeddedLiveVideoFile != null,
            )
            isLoadingDetails = false
        }
    }

    val currentItemLocalUri = remember(
        currentItem.bucketName,
        currentItem.objectKey,
        currentItem.primary.sizeBytes,
        localMediaIndex,
        invalidLocalKeys,
    ) {
        viewModel.resolveLocalMediaUri(currentItem.primary, localMediaIndex, invalidLocalKeys)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A10)),
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            pageSpacing = 14.dp,
            userScrollEnabled = currentScale <= 1.02f && !isPlayingLive,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            val isCurrentPage = pagerState.currentPage == page
            val pageLocalUri = remember(
                item.bucketName,
                item.objectKey,
                item.primary.sizeBytes,
                localMediaIndex,
                invalidLocalKeys,
            ) {
                viewModel.resolveLocalMediaUri(item.primary, localMediaIndex, invalidLocalKeys)
            }

            if (item.isVideo) {
                val videoUrl = remember(item.bucketName, item.objectKey) {
                    viewModel.getOriginalUrl(item.primary)
                }
                val thumbUrl = remember(item.bucketName, item.objectKey) {
                    viewModel.getThumbnailUrl(item.primary)
                }
                val primaryVideoUri = pageLocalUri ?: videoUrl?.let { Uri.parse(it) }
                val fallbackVideoUri = if (pageLocalUri != null) videoUrl?.let { Uri.parse(it) } else null
                val videoCacheKey = remember(item.bucketName, item.objectKey, item.primary.eTag) {
                    CacheKeyUtils.videoCacheKey(item.bucketName, item.objectKey, item.primary.eTag)
                }
                val posterCacheKey = remember(item.bucketName, item.objectKey, item.primary.eTag, pageLocalUri != null) {
                    CacheKeyUtils.coilCacheKey(
                        if (pageLocalUri != null) "lthumb" else "thumb",
                        item.bucketName,
                        item.objectKey,
                        item.primary.eTag,
                    )
                }
                if (primaryVideoUri != null) {
                    VideoPlayerSurface(
                        uri = primaryVideoUri,
                        fallbackUri = fallbackVideoUri,
                        cacheKey = videoCacheKey,
                        posterModel = pageLocalUri ?: thumbUrl,
                        posterCacheKey = posterCacheKey,
                        isActive = isCurrentPage,
                        loop = false,
                        showControls = showChromeBars,
                        onLocalFallback = { viewModel.markLocalUriFailed(item.objectKey) },
                        onPlaybackEnded = {},
                        onSingleTap = { showChromeBars = !showChromeBars },
                    )
                }
            } else if (isCurrentPage && isPlayingLive && activeLivePrimaryUri != null) {
                // Plays the Live Photo clip with audio once, then smoothly returns to the crisp HD still photo!
                VideoPlayerSurface(
                    uri = activeLivePrimaryUri,
                    fallbackUri = activeLiveFallbackUri,
                    cacheKey = activeLiveCacheKey,
                    posterModel = null,
                    posterCacheKey = "",
                    isActive = true,
                    loop = false,
                    showControls = false,
                    onLocalFallback = {
                        currentItem.companionLiveVideo?.let { viewModel.markLocalUriFailed(it.objectKey) }
                    },
                    onPlaybackEnded = { isPlayingLive = false },
                    onSingleTap = { isPlayingLive = false },
                )
            } else {
                val previewUrl = remember(item.bucketName, item.objectKey) {
                    viewModel.getPreviewUrl(item.primary)
                }
                val originalUrl = remember(item.bucketName, item.objectKey) {
                    viewModel.getOriginalUrl(item.primary)
                }
                val thumbUrl = remember(item.bucketName, item.objectKey) {
                    viewModel.getThumbnailUrl(item.primary)
                }
                val cachedOriginalFile = remember(item.bucketName, item.objectKey, isCurrentPage, loadRawOriginal) {
                    if (isCurrentPage && loadRawOriginal) viewModel.getCachedOriginalFile(item.primary) else null
                }
                val useRaw = isCurrentPage && loadRawOriginal
                ZoomableCloudImage(
                    item = item.primary,
                    localUri = pageLocalUri,
                    cachedOriginalFile = cachedOriginalFile,
                    displayUrl = if (useRaw) (originalUrl ?: previewUrl) else (previewUrl ?: originalUrl),
                    fallbackOriginalUrl = originalUrl,
                    cachePrefix = if (useRaw) "raw" else "prev",
                    thumbUrl = thumbUrl,
                    rotationDegrees = if (isCurrentPage) (rotationQuarterTurns * 90f) else 0f,
                    externalZoomCommand = if (isCurrentPage) externalZoomCommand else null,
                    onLocalUriFailed = { viewModel.markLocalUriFailed(item.objectKey) },
                    onToggleBars = {
                        if (isSlideshowPlaying) {
                            isSlideshowPlaying = false
                        } else {
                            showChromeBars = !showChromeBars
                        }
                    },
                    onLongPressLive = if (isCurrentPage && hasLiveCapability) {
                        {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            triggerLivePlayback()
                        }
                    } else null,
                    onScaleChanged = { scale ->
                        if (isCurrentPage) currentScale = scale
                    },
                )
            }
        }

        // Top Floating macOS QuickLook Frosted Pill with Live Badge + Top-Right `ⓘ` Info Button
        AnimatedVisibility(
            visible = showChromeBars,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            val adaptive = rememberAdaptiveLayoutInfo()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .horizontalSafeCutoutPadding()
                    .padding(horizontal = if (adaptive.isNarrowPhone) 10.dp else 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(QuickLookGlassFill)
                        .border(0.8.dp, QuickLookGlassBorder, RoundedCornerShape(22.dp))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentItem.fileName,
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${currentPageIdx + 1}/${items.size} · ${FormatUtils.formatBytes(currentItem.totalSizeBytes)}",
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (hasLiveCapability) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isPlayingLive) Color(0xFF30D158).copy(alpha = 0.28f)
                                    else Color.White.copy(alpha = 0.14f)
                                )
                                .border(0.6.dp, QuickLookGlassBorder, RoundedCornerShape(14.dp))
                                .clickable { triggerLivePlayback() }
                                .padding(horizontal = if (adaptive.isNarrowPhone) 8.dp else 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isLoadingLiveVideo) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 1.6.dp,
                                    color = Color(0xFF30D158),
                                )
                            } else {
                                Icon(
                                    imageVector = if (isPlayingLive) Icons.Default.StopCircle else Icons.Default.MotionPhotosOn,
                                    contentDescription = null,
                                    tint = Color(0xFF30D158),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when {
                                    isLoadingLiveVideo -> "加载中"
                                    isPlayingLive -> "实况中"
                                    else -> "实况"
                                },
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    if (!currentItem.isVideo && !loadRawOriginal && currentItemLocalUri == null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(0.6.dp, QuickLookGlassBorder, RoundedCornerShape(14.dp))
                                .clickable { loadRawOriginal = true }
                                .padding(horizontal = if (adaptive.isNarrowPhone) 7.dp else 9.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "原图",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                    }

                    // ★ Favorite / Star Button — syncs directly to OSS `收藏/` folder!
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.toggleFavorite(currentItem)
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (currentItem.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (currentItem.isFavorite) "取消收藏" else "收藏",
                            tint = if (currentItem.isFavorite) Color(0xFFFFD60A) else Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }

                    // Top-Right `ⓘ` Details Button (just like native Phone Gallery!)
                    IconButton(
                        onClick = { showDetailsSheet = !showDetailsSheet },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "照片详情",
                            tint = if (showDetailsSheet) Color(0xFF0A84FF) else Color.White,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            }
        }

        // Slideshow active indicator pill
        if (isSlideshowPlaying) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 68.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(QuickLookGlassFill)
                    .border(0.75.dp, QuickLookGlassBorder, RoundedCornerShape(16.dp))
                    .clickable { isSlideshowPlaying = false }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "幻灯片播放中 · 点击暂停",
                    color = Color(0xFF64D2FF),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Unified Bottom Floating macOS Glass Control Capsule
        AnimatedVisibility(
            visible = showChromeBars && !showDetailsSheet,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .horizontalSafeCutoutPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(26.dp))
                        .background(QuickLookGlassFill)
                        .border(0.8.dp, QuickLookGlassBorder, RoundedCornerShape(26.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!currentItem.isVideo && !isPlayingLive) {
                        IconButton(
                            onClick = {
                                val next = when {
                                    currentScale > 3.2f -> 2.5f
                                    currentScale > 1.8f -> 1.5f
                                    else -> 1f
                                }
                                externalZoomCommand = System.nanoTime() to next
                            },
                            enabled = currentScale > 1.02f,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Remove,
                                contentDescription = "缩小",
                                tint = if (currentScale > 1.02f) Color.White else Color.White.copy(alpha = 0.32f),
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        Text(
                            text = String.format(Locale.US, "%.1fx", currentScale),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val next = if (currentScale > 1.05f) 1f else 2.5f
                                    externalZoomCommand = System.nanoTime() to next
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        )

                        IconButton(
                            onClick = {
                                val next = when {
                                    currentScale < 1.8f -> 2.0f
                                    currentScale < 2.8f -> 3.0f
                                    currentScale < 3.8f -> 4.0f
                                    else -> 5.0f
                                }
                                externalZoomCommand = System.nanoTime() to next
                            },
                            enabled = currentScale < 4.95f,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "放大",
                                tint = if (currentScale < 4.95f) Color.White else Color.White.copy(alpha = 0.32f),
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        Spacer(
                            modifier = Modifier
                                .width(1.dp)
                                .height(18.dp)
                                .background(Color.White.copy(alpha = 0.18f)),
                        )
                    }

                    // Native System Share Button (WeChat / Moments / QQ / AirDrop)
                    IconButton(
                        onClick = { viewModel.shareCloudItems(listOf(currentItem)) },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "分享",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF0A84FF))
                            .clickable { viewModel.downloadCloudItemToPhone(currentItem) }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "下载",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    // More Gallery Actions (`⋯`: Move, Copy, Rotate, Slideshow, Rename, Wallpaper, Delete)
                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f)),
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreHoriz,
                                contentDescription = "更多操作",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp),
                            )
                        }

                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            DropdownMenuItem(
                                text = { Text("移动到文件夹…") },
                                leadingIcon = { Icon(Icons.Default.DriveFileMove, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    moveOrCopyTargetMode = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("复制到文件夹…") },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    moveOrCopyTargetMode = false
                                },
                            )
                            if (!currentItem.isVideo) {
                                DropdownMenuItem(
                                    text = { Text("顺时针旋转 90°") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        rotationQuarterTurns = (rotationQuarterTurns + 1) % 4
                                    },
                                )
                            }
                            if (items.size > 1) {
                                DropdownMenuItem(
                                    text = { Text(if (isSlideshowPlaying) "停止幻灯片" else "幻灯片自动播放") },
                                    leadingIcon = {
                                        Icon(
                                            if (isSlideshowPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        isSlideshowPlaying = !isSlideshowPlaying
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("重命名…") },
                                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    showRenameDialog = true
                                },
                            )
                            if (!currentItem.isVideo) {
                                DropdownMenuItem(
                                    text = { Text("设为手机壁纸") },
                                    leadingIcon = { Icon(Icons.Default.Wallpaper, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.setCloudItemAsWallpaper(currentItem)
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("删除云端文件", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    confirmDeleteTarget = currentItem
                                },
                            )
                        }
                    }
                }
            }
        }

        // Scrim & macOS Frosted Glass Details Sheet (Device, Camera EXIF, GPS Location & Map)
        if (showDetailsSheet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showDetailsSheet = false },
                    ),
            )
        }

        AnimatedVisibility(
            visible = showDetailsSheet,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            MediaDetailsGlassSheet(
                info = detailsInfo,
                isLoading = isLoadingDetails,
                fallbackItem = currentItem,
                onClose = { showDetailsSheet = false },
            )
        }
    }

    moveOrCopyTargetMode?.let { isMove ->
        MoveOrCopyFolderDialog(
            itemCount = 1,
            isMove = isMove,
            existingFolders = folders,
            currentFolderHint = currentItem.folderPath,
            onSelectTargetFolder = { targetFolder ->
                moveOrCopyTargetMode = null
                viewModel.moveOrCopyCloudItems(
                    items = listOf(currentItem),
                    rawTargetFolder = targetFolder,
                    isMove = isMove,
                )
            },
            onDismiss = { moveOrCopyTargetMode = null },
        )
    }

    if (showRenameDialog) {
        RenameCloudItemDialog(
            item = currentItem,
            onConfirm = { newStem ->
                showRenameDialog = false
                viewModel.renameCloudItem(currentItem, newStem)
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    confirmDeleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeleteTarget = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text("删除此云端文件？", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    if (target.isPairedLivePhoto) {
                        "${target.objectKey}（含配对实况视频）\n仅移除云端副本，保留本机原图。"
                    } else {
                        "${target.objectKey}\n仅移除云端副本，保留本机原图。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteTarget = null
                        val shouldExitAfter = latestItemsState.value.size <= 1
                        viewModel.deleteCloudItem(target) {
                            if (shouldExitAfter || latestItemsState.value.isEmpty()) {
                                onDismiss()
                            }
                        }
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteTarget = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaDetailsGlassSheet(
    info: MediaDetailedInfo?,
    isLoading: Boolean,
    fallbackItem: CloudDisplayItem,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val adaptive = rememberAdaptiveLayoutInfo()
    val maxSheetHeight = (adaptive.screenHeightDp * if (adaptive.isLandscape) 0.80f else 0.72f).dp
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalSafeCutoutPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
    Column(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .heightIn(max = maxSheetHeight)
            .clip(sheetShape)
            .background(SheetGlassFill)
            .border(0.85.dp, QuickLookGlassBorder, sheetShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        // Sheet Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = info?.dateTimeText ?: FormatUtils.formatFullDateTime(fallbackItem.takenAtMillis),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = info?.mediaTypeLabel
                        ?: if (fallbackItem.isPairedLivePhoto) "实况照片 (Live)" else "云端媒体",
                    color = Color(0xFF64D2FF),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f)),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "关闭",
                    tint = Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (isLoading && info == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 18.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFF0A84FF),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "正在读取相机 EXIF 与位置信息…",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                )
            }
        } else if (info != null) {
            // 1. Shooting Device & Camera Parameters Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .border(0.7.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = Color(0xFF0A84FF),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = info.deviceModel ?: "未记录拍摄设备型号",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (!info.lensModel.isNullOrBlank() || !info.dimensionsText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = listOfNotNull(info.lensModel, info.dimensionsText, info.videoDurationText)
                            .joinToString(" · "),
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 12.sp,
                    )
                }

                val badges = listOfNotNull(
                    info.focalLengthText,
                    info.apertureText,
                    info.shutterSpeedText,
                    info.isoText,
                )
                if (badges.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .padding(vertical = 8.dp, horizontal = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        badges.forEach { param ->
                            Text(
                                text = param,
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }

                if (!info.flashAndWhiteBalance.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = info.flashAndWhiteBalance,
                        color = Color.White.copy(alpha = 0.52f),
                        fontSize = 11.5.sp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 2. Shooting Location & GPS Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .border(0.7.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = if (info.hasGps) Color(0xFF30D158) else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                !info.locationAddress.isNullOrBlank() -> info.locationAddress
                                info.hasGps -> "已记录拍摄经纬度"
                                else -> "未包含拍摄位置信息"
                            },
                            color = if (info.hasGps) Color.White else Color.White.copy(alpha = 0.55f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (info.hasGps) {
                            val altPart = info.altitudeMeters?.let {
                                String.format(Locale.CHINA, " · 海拔 %.0fm", it)
                            } ?: ""
                            Text(
                                text = (info.formattedCoordinates ?: "") + altPart,
                                color = Color.White.copy(alpha = 0.62f),
                                fontSize = 11.5.sp,
                            )
                        }
                    }

                    if (info.hasGps) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF0A84FF))
                                .clickable {
                                    val lat = info.latitude ?: return@clickable
                                    val lng = info.longitude ?: return@clickable
                                    val label = Uri.encode(info.locationAddress ?: info.fileName)
                                    val mapIntent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("geo:$lat,$lng?q=$lat,$lng($label)"),
                                    )
                                    try {
                                        context.startActivity(mapIntent)
                                    } catch (_: Exception) {
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Map,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "地图",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 3. File & OSS Storage Path Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .border(0.7.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = Color(0xFFFF9F0A),
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = info.fileName,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val sizeDetail = if (info.companionVideoName != null && info.companionSizeBytes > 0L) {
                    "总大小 ${FormatUtils.formatBytes(info.primarySizeBytes + info.companionSizeBytes)}（主图 ${FormatUtils.formatBytes(info.primarySizeBytes)} + 实况视频 ${FormatUtils.formatBytes(info.companionSizeBytes)}）"
                } else {
                    "大小 ${FormatUtils.formatBytes(info.primarySizeBytes)}"
                }
                Text(
                    text = "$sizeDetail\n空间：${info.bucketName} / ${info.objectKey}",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 11.5.sp,
                )
            }
        }
    }
    }
}

@Composable
private fun ZoomableCloudImage(
    item: CloudObjectEntity,
    localUri: Uri?,
    cachedOriginalFile: File?,
    displayUrl: String?,
    fallbackOriginalUrl: String?,
    cachePrefix: String,
    thumbUrl: String?,
    rotationDegrees: Float = 0f,
    externalZoomCommand: Pair<Long, Float>?,
    onLocalUriFailed: () -> Unit,
    onToggleBars: () -> Unit,
    onLongPressLive: (() -> Unit)?,
    onScaleChanged: (Float) -> Unit,
) {
    val context = LocalContext.current
    var targetScale by remember(item.bucketName, item.objectKey) { mutableFloatStateOf(1f) }
    var targetOffset by remember(item.bucketName, item.objectKey) { mutableStateOf(Offset.Zero) }
    var isPinchingOrDragging by remember(item.bucketName, item.objectKey) { mutableStateOf(false) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    var localFailed by remember(item.bucketName, item.objectKey, localUri) { mutableStateOf(false) }
    var useFallbackRaw by remember(item.bucketName, item.objectKey, cachePrefix) { mutableStateOf(false) }
    var hdLoaded by remember(item.bucketName, item.objectKey, cachePrefix, localUri) { mutableStateOf(false) }
    var hdLoading by remember(item.bucketName, item.objectKey, cachePrefix, localUri) { mutableStateOf(true) }

    LaunchedEffect(externalZoomCommand?.first) {
        val cmd = externalZoomCommand ?: return@LaunchedEffect
        isPinchingOrDragging = false
        val newScale = cmd.second.coerceIn(1f, 5f)
        targetScale = newScale
        if (newScale <= 1.01f) {
            targetOffset = Offset.Zero
        } else {
            val maxX = (boxSize.width * (newScale - 1f)) / 2f
            val maxY = (boxSize.height * (newScale - 1f)) / 2f
            targetOffset = Offset(
                x = targetOffset.x.coerceIn(-maxX, maxX),
                y = targetOffset.y.coerceIn(-maxY, maxY),
            )
        }
        onScaleChanged(newScale)
    }

    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(durationMillis = if (isPinchingOrDragging) 0 else 220),
        label = "zoom_scale",
    )
    val animatedOffset by animateOffsetAsState(
        targetValue = targetOffset,
        animationSpec = tween(durationMillis = if (isPinchingOrDragging) 0 else 220),
        label = "zoom_offset",
    )
    val animatedRotation by animateFloatAsState(
        targetValue = rotationDegrees,
        animationSpec = tween(durationMillis = 220),
        label = "zoom_rotation",
    )

    val usingLocal = localUri != null && !localFailed
    val usingCachedOriginal = !usingLocal && cachedOriginalFile != null && cachedOriginalFile.exists()
    val effectiveData: Any? = when {
        usingLocal -> localUri
        usingCachedOriginal -> cachedOriginalFile
        useFallbackRaw && fallbackOriginalUrl != null -> fallbackOriginalUrl
        else -> displayUrl ?: fallbackOriginalUrl ?: thumbUrl
    }
    val effectiveCacheKey = when {
        usingLocal -> CacheKeyUtils.coilCacheKey("local", item.bucketName, item.objectKey, item.eTag)
        usingCachedOriginal -> CacheKeyUtils.coilCacheKey("rawcache", item.bucketName, item.objectKey, item.eTag)
        useFallbackRaw -> CacheKeyUtils.coilCacheKey("rawfb", item.bucketName, item.objectKey, item.eTag)
        else -> CacheKeyUtils.coilCacheKey(cachePrefix, item.bucketName, item.objectKey, item.eTag)
    }
    val thumbCacheKey = remember(item.bucketName, item.objectKey, item.eTag) {
        CacheKeyUtils.coilCacheKey("thumb", item.bucketName, item.objectKey, item.eTag)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { boxSize = it }
            .pointerInput(item.bucketName, item.objectKey, onLongPressLive != null) {
                detectTapGestures(
                    onTap = { onToggleBars() },
                    onLongPress = if (onLongPressLive != null) {
                        { onLongPressLive() }
                    } else null,
                    onDoubleTap = { tapPos ->
                        isPinchingOrDragging = false
                        if (targetScale > 1.05f) {
                            targetScale = 1f
                            targetOffset = Offset.Zero
                            onScaleChanged(1f)
                        } else {
                            val nextScale = 2.5f
                            val dx = tapPos.x - size.width / 2f
                            val dy = tapPos.y - size.height / 2f
                            val maxX = (size.width * (nextScale - 1f)) / 2f
                            val maxY = (size.height * (nextScale - 1f)) / 2f
                            targetScale = nextScale
                            targetOffset = Offset(
                                x = (-dx * (nextScale - 1f)).coerceIn(-maxX, maxX),
                                y = (-dy * (nextScale - 1f)).coerceIn(-maxY, maxY),
                            )
                            onScaleChanged(nextScale)
                        }
                    },
                )
            }
            .pointerInput(item.bucketName, item.objectKey) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }

                        if (pressedCount >= 2) {
                            isPinchingOrDragging = true
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val newScale = (targetScale * zoomChange).coerceIn(1f, 5f)
                                val maxX = (size.width * (newScale - 1f)) / 2f
                                val maxY = (size.height * (newScale - 1f)) / 2f
                                targetScale = newScale
                                targetOffset = if (newScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        x = (targetOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                        y = (targetOffset.y + panChange.y).coerceIn(-maxY, maxY),
                                    )
                                }
                                onScaleChanged(newScale)
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } else if (pressedCount == 1 && targetScale > 1.02f) {
                            isPinchingOrDragging = true
                            val panChange = event.calculatePan()
                            if (panChange != Offset.Zero) {
                                val maxX = (size.width * (targetScale - 1f)) / 2f
                                val maxY = (size.height * (targetScale - 1f)) / 2f
                                targetOffset = Offset(
                                    x = (targetOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (targetOffset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    isPinchingOrDragging = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val zoomModifier = Modifier
            .fillMaxSize()
            .graphicsLayer(
                scaleX = animatedScale,
                scaleY = animatedScale,
                translationX = animatedOffset.x,
                translationY = animatedOffset.y,
                rotationZ = animatedRotation,
            )

        if (!hdLoaded && !usingLocal && thumbUrl != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(thumbUrl)
                    .diskCacheKey(thumbCacheKey)
                    .memoryCacheKey(thumbCacheKey)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = zoomModifier,
            )
        }

        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(effectiveData)
                .size(Size(4096, 4096))
                .diskCacheKey(effectiveCacheKey)
                .memoryCacheKey(effectiveCacheKey)
                .crossfade(true)
                .build(),
            contentDescription = item.fileName,
            contentScale = ContentScale.Fit,
            onState = { state ->
                when (state) {
                    is AsyncImagePainter.State.Loading -> hdLoading = true
                    is AsyncImagePainter.State.Success -> {
                        hdLoaded = true
                        hdLoading = false
                    }
                    is AsyncImagePainter.State.Error -> {
                        if (usingLocal) {
                            localFailed = true
                            onLocalUriFailed()
                        } else if (!useFallbackRaw && fallbackOriginalUrl != null && fallbackOriginalUrl != displayUrl) {
                            useFallbackRaw = true
                        } else {
                            hdLoading = false
                        }
                    }
                    else -> Unit
                }
            },
            modifier = zoomModifier,
        )

        if (hdLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(2.dp),
                color = Color(0xFF0A84FF),
                trackColor = Color.Transparent,
            )
        }
    }
}

@Composable
private fun VideoPlayerSurface(
    uri: Uri,
    fallbackUri: Uri?,
    cacheKey: String,
    posterModel: Any?,
    posterCacheKey: String,
    isActive: Boolean,
    loop: Boolean,
    showControls: Boolean,
    onLocalFallback: () -> Unit,
    onPlaybackEnded: () -> Unit,
    onSingleTap: () -> Unit,
) {
    // When not the active page (e.g. Pager offscreen neighbor), never instantiate or prepare ExoPlayer.
    // Display the Coil-cached first-frame poster instead to eliminate background video buffering.
    if (!isActive) {
        val context = LocalContext.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onSingleTap,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (posterModel != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(posterModel)
                        .apply {
                            if (posterCacheKey.isNotBlank()) {
                                diskCacheKey(posterCacheKey)
                                memoryCacheKey(posterCacheKey)
                            }
                        }
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.48f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayCircle,
                    contentDescription = "播放视频",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        return
    }

    ActiveExoPlayerSurface(
        uri = uri,
        fallbackUri = fallbackUri,
        cacheKey = cacheKey,
        loop = loop,
        showControls = showControls,
        onLocalFallback = onLocalFallback,
        onPlaybackEnded = onPlaybackEnded,
        onSingleTap = onSingleTap,
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ActiveExoPlayerSurface(
    uri: Uri,
    fallbackUri: Uri?,
    cacheKey: String,
    loop: Boolean,
    showControls: Boolean,
    onLocalFallback: () -> Unit,
    onPlaybackEnded: () -> Unit,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    var useFallback by remember(uri, fallbackUri) { mutableStateOf(false) }
    val effectiveUri = if (useFallback && fallbackUri != null) fallbackUri else uri
    val isRemoteHttp = effectiveUri.scheme.equals("http", ignoreCase = true) ||
        effectiveUri.scheme.equals("https", ignoreCase = true)

    val exoPlayer = remember(effectiveUri, cacheKey) {
        val container = (context.applicationContext as OssCloudAlbumApp).container
        val mediaSourceFactory = if (isRemoteHttp) {
            container.createCachedVideoMediaSourceFactory(context)
        } else {
            container.createLocalVideoMediaSourceFactory(context)
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                3_000, // minBufferMs
                15_000, // maxBufferMs
                1_500, // bufferForPlaybackMs
                3_000, // bufferForPlaybackAfterRebufferMs
            )
            .build()
        val mediaItem = if (isRemoteHttp && cacheKey.isNotBlank()) {
            MediaItem.Builder()
                .setUri(effectiveUri)
                .setCustomCacheKey(cacheKey)
                .build()
        } else {
            MediaItem.fromUri(effectiveUri)
        }
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                setMediaItem(mediaItem)
                repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                prepare()
                playWhenReady = true
            }
    }

    DisposableEffect(exoPlayer, onPlaybackEnded, fallbackUri, useFallback) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    onPlaybackEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!useFallback && fallbackUri != null && !isRemoteHttp) {
                    onLocalFallback()
                    useFallback = true
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!showControls) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onSingleTap,
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = !loop && showControls
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.useController = !loop && showControls
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
