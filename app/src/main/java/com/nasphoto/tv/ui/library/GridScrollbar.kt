/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nasphoto.tv.ui.theme.TvColor
import com.nasphoto.tv.ui.theme.TvDimen
import com.nasphoto.tv.ui.theme.TvType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 右侧可拖动滚动条（电视端仅作位置指示，不进入焦点链）。
 *
 * - 滚轮 / 触摸滚动由 LazyVerticalGrid 自身处理，拇指随 gridState 同步；
 * - 拖拇指 / 点轨道：消费指针事件，按「行」吸附到目标行首项，并短暂显示位置提示；
 * - 总高只用「行高 × 行数」估算，不逐项测量，过万张也保持轻量；
 * - 进入页面 / 切换排序后的 scrollToItem(0) 会改变 gridState，拇指自动归零。
 */
@Composable
internal fun GridScrollbar(
    gridState: LazyGridState,
    totalRows: Int,
    rowHeight: Dp,
    totalItemCount: Int,
    rowFirstGridIndex: (Int) -> Int,
    gridIndexToRow: (Int) -> Int,
    itemIndexAtRow: (Int) -> Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val rowHeightPx = with(density) { rowHeight.toPx() }.coerceAtLeast(1f)
    val insetPx = with(density) { 14.dp.toPx() }
    val minThumbPx = with(density) { 42.dp.toPx() }
    val touchWidth = 28.dp
    val trackWidth = 4.dp
    val thumbWidth = 6.dp

    var boxHeightPx by remember { mutableFloatStateOf(0f) }
    val trackHeightPx = (boxHeightPx - insetPx * 2f).coerceAtLeast(0f)
    val visibleRows = if (trackHeightPx > 0f) {
        (trackHeightPx / rowHeightPx).coerceAtLeast(1f)
    } else {
        1f
    }
    val scrollableRows = (totalRows - visibleRows).coerceAtLeast(0f)
    val canScroll = trackHeightPx > 0f && totalRows > 0 && scrollableRows > 0.01f
    val visibleFraction = if (totalRows <= 0) 1f else (visibleRows / totalRows).coerceIn(0f, 1f)

    val firstRow = if (totalRows <= 0) 0 else {
        gridIndexToRow(gridState.firstVisibleItemIndex).coerceIn(0, totalRows - 1)
    }
    val currentProgress = if (!canScroll) {
        0f
    } else {
        val rowFraction = (gridState.firstVisibleItemScrollOffset / rowHeightPx).coerceIn(0f, 1f)
        ((firstRow + rowFraction) / scrollableRows).coerceIn(0f, 1f)
    }

    var dragProgress by remember { mutableStateOf<Float?>(null) }
    var hintVisible by remember { mutableStateOf(false) }
    var hintText by remember { mutableStateOf("") }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    var hideHintJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    val latestTrackHeight by rememberUpdatedState(trackHeightPx)
    val latestVisibleFraction by rememberUpdatedState(visibleFraction)
    val latestScrollableRows by rememberUpdatedState(scrollableRows)
    val latestTotalRows by rememberUpdatedState(totalRows)
    val latestItemCount by rememberUpdatedState(totalItemCount)
    val latestProgress by rememberUpdatedState(currentProgress)
    val latestRowFirst by rememberUpdatedState(rowFirstGridIndex)
    val latestItemAtRow by rememberUpdatedState(itemIndexAtRow)
    val latestGridState by rememberUpdatedState(gridState)
    val latestInset by rememberUpdatedState(insetPx)
    val latestMinThumb by rememberUpdatedState(minThumbPx)

    Box(modifier) {
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(touchWidth)
                .fillMaxHeight()
                .onSizeChanged { boxHeightPx = it.height.toFloat() }
                .pointerInput(Unit) {
                        awaitEachGesture {
                        // 必须先挂起等待按下再判断是否可滚动；在 awaitFirstDown 之前 return 会无挂起点空转。
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (latestScrollableRows <= 0.01f) return@awaitEachGesture
                        val trackHeight = latestTrackHeight
                        if (trackHeight <= 0f) return@awaitEachGesture
                        down.consume()

                        val inset = latestInset
                        val minThumb = latestMinThumb
                        val thumbHeight = maxOf(minThumb, trackHeight * latestVisibleFraction)
                            .coerceAtMost(trackHeight)
                        val travel = (trackHeight - thumbHeight).coerceAtLeast(0f)
                        val localDownY = (down.position.y - inset).coerceIn(0f, trackHeight)
                        val progressNow = dragProgress ?: latestProgress
                        val thumbTopNow = travel * progressNow
                        val onThumb = localDownY in thumbTopNow..(thumbTopNow + thumbHeight)
                        val grabOffset = if (onThumb) localDownY - thumbTopNow else thumbHeight / 2f
                        var lastTargetRow = -1

                        fun applyProgress(progress: Float, moveGrid: Boolean) {
                            val clamped = progress.coerceIn(0f, 1f)
                            dragProgress = clamped
                            val rows = latestTotalRows
                            if (rows <= 0) return
                            val targetRow = (clamped * latestScrollableRows)
                                .roundToInt()
                                .coerceIn(0, rows - 1)
                            val approxCount = latestItemAtRow(targetRow).coerceIn(0, latestItemCount)
                            hintText = "约 $approxCount / ${latestItemCount} 张"
                            hintVisible = true
                            hideHintJob?.cancel()
                            if (moveGrid && targetRow != lastTargetRow) {
                                lastTargetRow = targetRow
                                val gridIndex = latestRowFirst(targetRow)
                                scrollJob?.cancel()
                                scrollJob = scope.launch {
                                    runCatching { latestGridState.scrollToItem(gridIndex) }
                                }
                            }
                        }

                        if (onThumb) {
                            dragProgress = progressNow
                            val approxRow = (progressNow * latestScrollableRows)
                                .roundToInt()
                                .coerceIn(0, (latestTotalRows - 1).coerceAtLeast(0))
                            val approxCount = latestItemAtRow(approxRow).coerceIn(0, latestItemCount)
                            hintText = "约 $approxCount / ${latestItemCount} 张"
                            hintVisible = true
                            hideHintJob?.cancel()
                        } else {
                            val targetTop = (localDownY - thumbHeight / 2f).coerceIn(0f, travel)
                            val progress = if (travel > 0f) targetTop / travel else 0f
                            applyProgress(progress, moveGrid = true)
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            val localY = (change.position.y - inset).coerceIn(0f, trackHeight)
                            val targetTop = (localY - grabOffset).coerceIn(0f, travel)
                            val progress = if (travel > 0f) targetTop / travel else 0f
                            applyProgress(progress, moveGrid = true)
                        }

                        dragProgress = null
                        hintVisible = true
                        hideHintJob?.cancel()
                        hideHintJob = scope.launch {
                            delay(900)
                            hintVisible = false
                        }
                    }
                },
        ) {
            if (canScroll) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .height(with(density) { trackHeightPx.toDp() })
                        .width(trackWidth)
                        .background(TvColor.Divider, RoundedCornerShape(trackWidth / 2)),
                )
                val displayProgress = dragProgress ?: currentProgress
                val thumbHeightPx = maxOf(minThumbPx, trackHeightPx * visibleFraction)
                    .coerceAtMost(trackHeightPx)
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .width(thumbWidth)
                        .height(with(density) { thumbHeightPx.toDp() })
                        .graphicsLayer {
                            translationY = insetPx + (trackHeightPx - thumbHeightPx) * displayProgress
                        }
                        .background(TvColor.TextTertiary, RoundedCornerShape(thumbWidth / 2)),
                )
            }
        }

        if (hintVisible && hintText.isNotBlank()) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = touchWidth + TvDimen.SpaceS)
                    .background(TvColor.BgElevated, RoundedCornerShape(TvDimen.RadiusS))
                    .padding(horizontal = TvDimen.SpaceM, vertical = TvDimen.SpaceXs),
            ) {
                Text(
                    text = hintText,
                    color = TvColor.TextPrimary,
                    fontSize = TvType.Caption,
                    maxLines = 1,
                )
            }
        }
    }
}
