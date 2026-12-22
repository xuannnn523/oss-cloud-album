package com.xuan.osscloudalbum.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Native phone gallery slide-to-select (拖拽滑动连选) gesture modifier for `LazyVerticalGrid`:
 * 1. In ANY mode: Long-press a photo and slide across rows/columns to range-select (or range-deselect).
 * 2. When `isSelectionMode == true`: Immediately slide horizontally across thumbnails without even
 *    waiting for long-press, then continue dragging in any direction (up/down/left/right).
 * 3. Smoothly auto-scrolls the grid when the finger nears the top or bottom safe edge during a drag.
 */
@Composable
fun <K : Any> Modifier.photoGridDragSelect(
    gridState: LazyGridState,
    totalItemsCount: Int,
    selectedKeys: Set<K>,
    isSelectionMode: Boolean,
    startContentPadding: Dp = 8.dp,
    topSafeInset: Dp = 96.dp,
    bottomSafeInset: Dp = 96.dp,
    keyForIndex: (Int) -> K?,
    onEnterSelectionMode: () -> Unit = {},
    onSelectionChanged: (Set<K>) -> Unit,
): Modifier {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val startPadPx = with(density) { startContentPadding.toPx() }
    val hitSlopInflatePx = with(density) { 4.dp.toPx() }
    val topEdgeZonePx = with(density) { (topSafeInset + 58.dp).toPx() }
    val bottomInsetPx = with(density) { (bottomSafeInset + 58.dp).toPx() }
    val maxAutoScrollStepPx = with(density) { 22.dp.toPx() }

    val latestSelectedKeys by rememberUpdatedState(selectedKeys)
    val latestIsSelectionMode by rememberUpdatedState(isSelectionMode)
    val latestTotalCount by rememberUpdatedState(totalItemsCount)
    val latestKeyForIndex by rememberUpdatedState(keyForIndex)
    val latestOnEnterSelectionMode by rememberUpdatedState(onEnterSelectionMode)
    val latestOnSelectionChanged by rememberUpdatedState(onSelectionChanged)
    val latestTopEdgePx by rememberUpdatedState(topEdgeZonePx)
    val latestBottomInsetPx by rememberUpdatedState(bottomInsetPx)

    val autoScrollSpeedState = remember { mutableFloatStateOf(0f) }

    return this.pointerInput(gridState) {
        val touchSlop = viewConfiguration.touchSlop
        val longPressTimeoutMs = 260L
        val holdJitterTolerancePx = touchSlop * 1.5f
        val fastSlideSlopPx = touchSlop * 0.7f

        fun findSelectableItemIndexAt(pos: Offset, allowNearestFallback: Boolean): Int? {
            val layout = gridState.layoutInfo
            val visible = layout.visibleItemsInfo
            if (visible.isEmpty()) return null
            val beforePad = layout.beforeContentPadding

            // 1. Exact (or gap-inflated) bounding box hit test on selectable photo tiles
            for (info in visible) {
                if (latestKeyForIndex(info.index) == null) continue
                val left = info.offset.x + startPadPx - hitSlopInflatePx
                val top = info.offset.y + beforePad - hitSlopInflatePx
                val right = info.offset.x + startPadPx + info.size.width + hitSlopInflatePx
                val bottom = info.offset.y + beforePad + info.size.height + hitSlopInflatePx
                if (pos.x in left..right && pos.y in top..bottom) {
                    return info.index
                }
            }

            if (!allowNearestFallback) return null

            // 2. While actively dragging across date headers or side margins, snap to closest visible photo tile
            var bestInfo: LazyGridItemInfo? = null
            var bestDistSq = Float.MAX_VALUE
            for (info in visible) {
                if (latestKeyForIndex(info.index) == null) continue
                val cx = info.offset.x + startPadPx + info.size.width * 0.5f
                val cy = info.offset.y + beforePad + info.size.height * 0.5f
                val dx = pos.x - cx
                val dy = pos.y - cy
                // Weight Y distance stronger so row transitions feel crisp and predictable
                val distSq = dx * dx + (dy * dy * 1.6f)
                if (distSq < bestDistSq) {
                    bestDistSq = distSq
                    bestInfo = info
                }
            }
            return bestInfo?.index
        }

        fun applyRangeSelection(
            baseSet: Set<K>,
            anchorIndex: Int,
            currentIndex: Int,
            selectTarget: Boolean,
        ) {
            val count = latestTotalCount
            if (count <= 0) return
            val lo = minOf(anchorIndex, currentIndex).coerceIn(0, count - 1)
            val hi = maxOf(anchorIndex, currentIndex).coerceIn(0, count - 1)

            val updated = HashSet<K>(baseSet.size + (hi - lo + 1))
            updated.addAll(baseSet)
            for (i in lo..hi) {
                val k = latestKeyForIndex(i) ?: continue
                if (selectTarget) {
                    updated.add(k)
                } else {
                    updated.remove(k)
                }
            }
            if (updated != latestSelectedKeys) {
                latestOnSelectionChanged(updated)
            }
        }

        awaitEachGesture {
            // Listen on Initial pass so we ALWAYS intercept slide-select before LazyVerticalGrid scroll steals it
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.isConsumed) return@awaitEachGesture

            val anchorIndex = findSelectableItemIndexAt(down.position, allowNearestFallback = false)
                ?: return@awaitEachGesture
            val anchorKey = latestKeyForIndex(anchorIndex) ?: return@awaitEachGesture

            val pointerId: PointerId = down.id
            val downPos = down.position
            var currentPos = downPos
            var dragLocked = false
            var abortedToNormalGesture = false

            // Phase 1: Wait up to `longPressTimeoutMs` for either:
            // - Horizontal / diagonal slide when already in selection mode -> immediate lock!
            // - Clear vertical scroll or 2nd finger pinch -> abort cleanly so grid scrolls!
            // - Stationary hold reaching timeout -> long-press lock!
            val preLockResult = withTimeoutOrNull(longPressTimeoutMs) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } > 1) {
                        abortedToNormalGesture = true
                        break
                    }
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null || !change.pressed || change.isConsumed) {
                        abortedToNormalGesture = true
                        break
                    }
                    currentPos = change.position
                    val dx = currentPos.x - downPos.x
                    val dy = currentPos.y - downPos.y
                    val dist = Offset(dx, dy).getDistance()
                    val activeSlop = if (latestIsSelectionMode) fastSlideSlopPx else holdJitterTolerancePx
                    if (dist > activeSlop) {
                        if (latestIsSelectionMode && abs(dx) > abs(dy) * 0.65f) {
                            // Instant horizontal / diagonal slide-to-select in selection mode!
                            change.consume()
                            dragLocked = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            break
                        } else {
                            // Normal vertical grid scroll
                            abortedToNormalGesture = true
                            break
                        }
                    }
                }
            }

            if (abortedToNormalGesture) return@awaitEachGesture

            // Timeout elapsed while finger is still held steady on `anchorIndex` -> Long-Press Lock!
            if (preLockResult == null && !dragLocked) {
                dragLocked = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }

            if (!dragLocked) return@awaitEachGesture

            if (!latestIsSelectionMode) {
                latestOnEnterSelectionMode()
            }

            val baseSelectionSnapshot = latestSelectedKeys
            val targetSelectState = anchorKey !in baseSelectionSnapshot
            var lastHoveredIndex = findSelectableItemIndexAt(currentPos, allowNearestFallback = true)
                ?: anchorIndex

            applyRangeSelection(
                baseSet = baseSelectionSnapshot,
                anchorIndex = anchorIndex,
                currentIndex = lastHoveredIndex,
                selectTarget = targetSelectState,
            )

            autoScrollSpeedState.floatValue = 0f
            var latestFingerPos = currentPos

            // Background 60fps auto-scroller when dragging near top or bottom edge
            val autoScrollJob: Job = scope.launch {
                while (isActive) {
                    val speed = autoScrollSpeedState.floatValue
                    if (abs(speed) > 0.5f) {
                        val consumed = gridState.scrollBy(speed)
                        if (abs(consumed) > 0.5f) {
                            val newIdx = findSelectableItemIndexAt(
                                latestFingerPos,
                                allowNearestFallback = true,
                            )
                            if (newIdx != null && newIdx != lastHoveredIndex) {
                                lastHoveredIndex = newIdx
                                applyRangeSelection(
                                    baseSet = baseSelectionSnapshot,
                                    anchorIndex = anchorIndex,
                                    currentIndex = newIdx,
                                    selectTarget = targetSelectState,
                                )
                            }
                        }
                    }
                    delay(16L)
                }
            }

            try {
                // Phase 2: Active continuous slide-selection until finger lifts
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                    // Consume on Initial pass (including the final UP) so child clickable doesn't re-toggle
                    change.consume()
                    if (!change.pressed) break

                    latestFingerPos = change.position
                    val hitIdx = findSelectableItemIndexAt(latestFingerPos, allowNearestFallback = true)
                    if (hitIdx != null && hitIdx != lastHoveredIndex) {
                        lastHoveredIndex = hitIdx
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        applyRangeSelection(
                            baseSet = baseSelectionSnapshot,
                            anchorIndex = anchorIndex,
                            currentIndex = hitIdx,
                            selectTarget = targetSelectState,
                        )
                    }

                    val viewportHeight = size.height.toFloat()
                    val bottomEdgeZoneStart = (viewportHeight - latestBottomInsetPx).coerceAtLeast(latestTopEdgePx + 1f)
                    autoScrollSpeedState.floatValue = when {
                        latestFingerPos.y < latestTopEdgePx -> {
                            val ratio = ((latestTopEdgePx - latestFingerPos.y) / (latestTopEdgePx * 0.6f))
                                .coerceIn(0.15f, 1f)
                            -maxAutoScrollStepPx * ratio
                        }
                        latestFingerPos.y > bottomEdgeZoneStart -> {
                            val zoneSpan = (viewportHeight - bottomEdgeZoneStart).coerceAtLeast(1f)
                            val ratio = ((latestFingerPos.y - bottomEdgeZoneStart) / (zoneSpan * 0.6f))
                                .coerceIn(0.15f, 1f)
                            maxAutoScrollStepPx * ratio
                        }
                        else -> 0f
                    }
                }
            } finally {
                autoScrollSpeedState.floatValue = 0f
                autoScrollJob.cancel()
            }
        }
    }
}
