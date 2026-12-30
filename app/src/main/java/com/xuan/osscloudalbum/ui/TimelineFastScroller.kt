package com.xuan.osscloudalbum.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xuan.osscloudalbum.ui.theme.LocalMacGlass
import com.xuan.osscloudalbum.ui.theme.horizontalSafeCutoutPadding
import com.xuan.osscloudalbum.util.FormatUtils
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

private class TimelineRowMapping(
    val totalRows: Int,
    val itemToRow: IntArray,
    val rowToFirstItem: IntArray,
)

/**
 * Native phone gallery style right-edge fast-scroll scrubber with floating frosted-glass date bubble.
 * Smoothly scrubs across thousands of photos from Today (top) down to the oldest date (bottom).
 */
@Composable
fun BoxScope.TimelineFastScroller(
    gridState: LazyGridState,
    totalItems: Int,
    estimatedColumns: Int,
    topPadding: Dp,
    bottomPadding: Dp,
    contentKey: Any? = totalItems,
    isFullSpanItem: (index: Int) -> Boolean = { false },
    dateMillisForItem: (index: Int) -> Long?,
) {
    if (totalItems < 16) return

    val glass = LocalMacGlass.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val latestDateMillisForItem by rememberUpdatedState(dateMillisForItem)

    // Detect actual rendered column count from LazyVerticalGrid layoutInfo when available
    val actualColumns by remember(gridState, estimatedColumns) {
        derivedStateOf {
            val maxCol = gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column + 1 } ?: 0
            if (maxCol >= 2) maxCol else estimatedColumns.coerceAtLeast(3)
        }
    }

    val rowMapping = remember(totalItems, actualColumns, contentKey) {
        val cols = actualColumns.coerceAtLeast(1)
        val itemToRow = IntArray(totalItems)
        val rowStarts = ArrayList<Int>(totalItems / cols + 32)
        var currentRow = 0
        var colInRow = 0

        for (i in 0 until totalItems) {
            if (isFullSpanItem(i)) {
                if (colInRow > 0) {
                    currentRow++
                    colInRow = 0
                }
                itemToRow[i] = currentRow
                rowStarts.add(i)
                currentRow++
            } else {
                if (colInRow == 0) {
                    rowStarts.add(i)
                }
                itemToRow[i] = currentRow
                colInRow++
                if (colInRow >= cols) {
                    currentRow++
                    colInRow = 0
                }
            }
        }
        val finalRowCount = if (colInRow > 0) currentRow + 1 else currentRow
        TimelineRowMapping(
            totalRows = finalRowCount.coerceAtLeast(1),
            itemToRow = itemToRow,
            rowToFirstItem = rowStarts.toIntArray(),
        )
    }

    val visibleRowEstimate by remember(gridState, rowMapping) {
        derivedStateOf {
            val arr = rowMapping.itemToRow
            val visible = gridState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty() || arr.isEmpty()) 6
            else {
                val maxIdx = arr.size - 1
                val firstIdx = visible.first().index.coerceIn(0, maxIdx)
                val lastIdx = visible.last().index.coerceIn(0, maxIdx)
                (arr[lastIdx] - arr[firstIdx] + 1).coerceAtLeast(1)
            }
        }
    }

    // Hide scrollbar if entire album fits within ~1.5 screens
    if (rowMapping.totalRows <= visibleRowEstimate + 3 || rowMapping.rowToFirstItem.isEmpty()) return

    val passiveFraction by remember(gridState, rowMapping, visibleRowEstimate) {
        derivedStateOf {
            val arr = rowMapping.itemToRow
            if (arr.isEmpty()) return@derivedStateOf 0f
            if (!gridState.canScrollBackward) return@derivedStateOf 0f
            if (!gridState.canScrollForward) return@derivedStateOf 1f

            val firstIdx = gridState.firstVisibleItemIndex.coerceIn(0, arr.size - 1)
            val firstRow = arr[firstIdx]
            val firstVisibleInfo = gridState.layoutInfo.visibleItemsInfo.firstOrNull()
            val itemHeight = firstVisibleInfo?.size?.height ?: 0
            val subRowOffset = if (itemHeight > 0) {
                (gridState.firstVisibleItemScrollOffset.toFloat() / itemHeight.toFloat()).coerceIn(0f, 1f)
            } else 0f

            val scrollableRows = (rowMapping.totalRows - visibleRowEstimate).coerceAtLeast(1)
            ((firstRow + subRowOffset) / scrollableRows.toFloat()).coerceIn(0f, 1f)
        }
    }

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var recentlyScrolled by remember { mutableStateOf(false) }
    var lastHapticYearMonth by remember { mutableIntStateOf(-1) }

    val thumbHeightDp = 44.dp
    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }

    val scrollTargetChannel = remember { Channel<Pair<Int, Int>>(Channel.CONFLATED) }
    LaunchedEffect(scrollTargetChannel, gridState) {
        for ((targetIndex, targetOffsetPx) in scrollTargetChannel) {
            gridState.scrollToItem(targetIndex, targetOffsetPx)
        }
    }

    val isGridScrolling = gridState.isScrollInProgress
    LaunchedEffect(isGridScrolling, isDragging) {
        if (isGridScrolling || isDragging) {
            recentlyScrolled = true
        } else {
            delay(1800L)
            recentlyScrolled = false
        }
    }

    val activeFraction = if (isDragging) dragFraction else passiveFraction

    val activeItemIndex by remember(activeFraction, rowMapping, totalItems, isDragging, gridState) {
        derivedStateOf {
            val maxItemIdx = (totalItems - 1).coerceAtLeast(0)
            val rowStarts = rowMapping.rowToFirstItem
            if (isDragging && rowStarts.isNotEmpty()) {
                val scrollableRows = (rowStarts.size - visibleRowEstimate).coerceAtLeast(1)
                val targetRow = (activeFraction * scrollableRows)
                    .roundToInt()
                    .coerceIn(0, rowStarts.size - 1)
                rowStarts[targetRow].coerceIn(0, maxItemIdx)
            } else {
                gridState.firstVisibleItemIndex.coerceIn(0, maxItemIdx)
            }
        }
    }

    val latestPassiveFraction by rememberUpdatedState(passiveFraction)
    val latestRowMapping by rememberUpdatedState(rowMapping)
    val latestTotalItems by rememberUpdatedState(totalItems)
    val latestVisibleRows by rememberUpdatedState(visibleRowEstimate)

    val currentDateText by remember(activeItemIndex, totalItems, contentKey) {
        derivedStateOf {
            if (totalItems <= 0) return@derivedStateOf ""
            val maxIdx = (totalItems - 1).coerceAtLeast(0)
            val millis = latestDateMillisForItem(activeItemIndex.coerceIn(0, maxIdx))
                ?: latestDateMillisForItem((activeItemIndex + 1).coerceIn(0, maxIdx))
            millis?.let { FormatUtils.formatFastScrollBubbleDate(it) } ?: ""
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = when {
            isDragging -> 1f
            recentlyScrolled -> 0.96f
            else -> 0.50f
        },
        animationSpec = tween(durationMillis = if (isDragging) 60 else 280),
        label = "fast_scroll_alpha",
    )

    val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbOffsetY = (activeFraction * usableTrackPx).roundToInt()

    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .horizontalSafeCutoutPadding()
            .padding(
                top = topPadding + 6.dp,
                bottom = bottomPadding + 6.dp,
                end = 2.dp,
            ),
        contentAlignment = Alignment.TopEnd,
    ) {
        // Floating Frosted Date Bubble (pops out to the left of the thumb while scrubbing)
        AnimatedVisibility(
            visible = isDragging && currentDateText.isNotEmpty(),
            enter = fadeIn(tween(120)) + scaleIn(tween(120), initialScale = 0.9f),
            exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.9f),
            modifier = Modifier
                .padding(end = 44.dp)
                .offset { IntOffset(x = 0, y = thumbOffsetY) },
        ) {
            val bubbleShape = RoundedCornerShape(20.dp)
            Box(
                modifier = Modifier
                    .shadow(
                        elevation = 14.dp,
                        shape = bubbleShape,
                        ambientColor = glass.shadowAmbient,
                        spotColor = glass.shadowAmbient,
                    )
                    .clip(bubbleShape)
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                glass.barFillTop.copy(alpha = 0.96f),
                                glass.barFillBottom.copy(alpha = 0.92f),
                            )
                        )
                    )
                    .border(0.9.dp, glass.borderHighlight, bubbleShape)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = currentDateText,
                    color = glass.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Right-edge Interactive Track & Draggable Capsule Thumb
        Box(
            modifier = Modifier
                .width(38.dp)
                .fillMaxHeight()
                .onSizeChanged { trackHeightPx = it.height }
                .pointerInput(gridState) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val trackSpan = (size.height - thumbHeightPx).coerceAtLeast(1f)
                        val currentThumbCenterY = latestPassiveFraction * trackSpan + thumbHeightPx / 2f
                        // Generous hit area around the thumb handle while letting 4th-column photo taps pass through
                        val nearThumb = kotlin.math.abs(down.position.y - currentThumbCenterY) <= thumbHeightPx * 1.15f
                        if (!nearThumb) return@awaitEachGesture

                        down.consume()
                        isDragging = true
                        lastHapticYearMonth = -1

                        fun updateScrubPosition(pointerY: Float) {
                            val rowStarts = latestRowMapping.rowToFirstItem
                            val curTotal = latestTotalItems
                            if (rowStarts.isEmpty() || curTotal <= 0) return

                            val newFrac = ((pointerY - thumbHeightPx / 2f) / trackSpan).coerceIn(0f, 1f)
                            dragFraction = newFrac

                            if (newFrac >= 0.995f) {
                                // Snap cleanly all the way to the absolute bottom of the grid
                                val lastIdx = (curTotal - 1).coerceAtLeast(0)
                                scrollTargetChannel.trySend(lastIdx to 10_000)
                                val millis = latestDateMillisForItem(lastIdx)
                                if (millis != null) {
                                    val zdt = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
                                    val ym = zdt.year * 12 + zdt.monthValue
                                    if (lastHapticYearMonth != -1 && ym != lastHapticYearMonth) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    lastHapticYearMonth = ym
                                }
                                return
                            }

                            val scrollableRows = (rowStarts.size - latestVisibleRows).coerceAtLeast(1)
                            val exactRow = newFrac * scrollableRows
                            val targetRow = exactRow.toInt().coerceIn(0, rowStarts.size - 1)
                            val subRowFrac = (exactRow - targetRow).coerceIn(0f, 0.99f)
                            val targetIdx = rowStarts[targetRow].coerceIn(0, (curTotal - 1).coerceAtLeast(0))

                            // Estimate typical row height in px for silky sub-row pixel-level scrolling
                            val visibleInfos = gridState.layoutInfo.visibleItemsInfo
                            val cellHeightPx = visibleInfos
                                .firstOrNull { !isFullSpanItem(it.index) && it.size.height > 0 }
                                ?.size?.height ?: 240
                            val subRowOffsetPx = (subRowFrac * cellHeightPx).roundToInt()
                            scrollTargetChannel.trySend(targetIdx to subRowOffsetPx)

                            val millis = latestDateMillisForItem(targetIdx)
                                ?: latestDateMillisForItem((targetIdx + 1).coerceAtMost((curTotal - 1).coerceAtLeast(0)))
                            if (millis != null) {
                                val zdt = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
                                val ym = zdt.year * 12 + zdt.monthValue
                                if (lastHapticYearMonth != -1 && ym != lastHapticYearMonth) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                lastHapticYearMonth = ym
                            }
                        }

                        updateScrubPosition(down.position.y)

                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (change.pressed) {
                                updateScrubPosition(change.position.y)
                                change.consume()
                            }
                        } while (event.changes.any { it.pressed })

                        isDragging = false
                    }
                },
            contentAlignment = Alignment.TopEnd,
        ) {
            // Subtle vertical track line visible while actively dragging
            if (isDragging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 13.dp)
                        .width(3.dp)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(glass.divider),
                )
            }

            // Frosted Glass Pill Handle (`⇅`)
            val pillShape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .padding(end = 3.dp)
                    .offset { IntOffset(x = 0, y = thumbOffsetY) }
                    .alpha(thumbAlpha)
                    .size(width = 24.dp, height = thumbHeightDp)
                    .shadow(
                        elevation = if (isDragging) 10.dp else 5.dp,
                        shape = pillShape,
                        ambientColor = glass.shadowAmbient,
                        spotColor = glass.shadowAmbient,
                    )
                    .clip(pillShape)
                    .background(
                        if (isDragging) {
                            Brush.verticalGradient(
                                colors = listOf(glass.accent, glass.accent.copy(alpha = 0.88f))
                            )
                        } else {
                            Brush.verticalGradient(
                                colors = listOf(
                                    glass.barFillTop.copy(alpha = 0.95f),
                                    glass.barFillBottom.copy(alpha = 0.88f),
                                )
                            )
                        }
                    )
                    .border(
                        width = 0.85.dp,
                        color = if (isDragging) Color.White.copy(alpha = 0.55f) else glass.borderHighlight,
                        shape = pillShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.UnfoldMore,
                    contentDescription = "拖动快速跳转日期",
                    tint = if (isDragging) Color.White else glass.textPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
