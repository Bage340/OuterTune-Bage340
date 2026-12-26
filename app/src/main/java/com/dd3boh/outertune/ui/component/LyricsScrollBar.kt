package com.dd3boh.outertune.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.R
import kotlin.math.min

/**
 * Unlike a list's generic indicator, this control owns manual reading while it is
 * held and can move inside a single long untimed text item. It never seeks audio.
 */
@Composable
internal fun LyricsScrollBar(
    state: LazyListState,
    itemCount: Int,
    onDragChanged: (Boolean) -> Unit,
    onManualMove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics by remember(state, itemCount) {
        derivedStateOf {
            val layout = state.layoutInfo
            if (layout.totalItemsCount != itemCount) return@derivedStateOf null
            val visible = layout.visibleItemsInfo
            val first = visible.firstOrNull { it.index == state.firstVisibleItemIndex }
            lyricsScrollGeometry(
                itemCount = itemCount,
                seenItems = visible.size,
                seenPixels = visible.sumOf { it.size.toLong() },
                viewportPx = layout.viewportSize.height,
                beforePaddingPx = layout.beforeContentPadding,
                afterPaddingPx = layout.afterContentPadding,
                firstIndex = state.firstVisibleItemIndex,
                firstOffsetPx = state.firstVisibleItemScrollOffset,
                firstSizePx = first?.size ?: visible.firstOrNull()?.size ?: 0,
                canScrollBackward = state.canScrollBackward,
                canScrollForward = state.canScrollForward,
            )
        }
    }
    val geometry = metrics ?: return
    val currentGeometry by rememberUpdatedState(geometry)
    val currentDragChanged by rememberUpdatedState(onDragChanged)
    val currentManualMove by rememberUpdatedState(onManualMove)
    var fingerProgress by remember(state) { mutableFloatStateOf(Float.NaN) }
    val description = stringResource(R.string.lyrics_settings_title)
    val style = DefaultScrollbar
    val dragColor = style.thumbSelectedColor
    val restingColor = style.thumbUnselectedColor

    fun move(fraction: Float, beginReadingHold: Boolean = true): Boolean {
        val target = currentGeometry.target(fraction) ?: return false
        if (state.layoutInfo.totalItemsCount != itemCount) return false
        if (beginReadingHold) currentManualMove()
        // Schedule only the newest target for remeasure, not a coroutine per pointer update.
        state.requestScrollToItem(target.item, target.offsetPx)
        return true
    }

    Canvas(
        modifier
            .width(48.dp)
            .fillMaxHeight()
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(geometry.progress, 0f..1f)
                setProgress { move(it) }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val delta = when (event.key) {
                    Key.DirectionUp -> -0.10f
                    Key.DirectionDown -> 0.10f
                    else -> return@onKeyEvent false
                }
                move(currentGeometry.progress + delta)
            }
            .focusable()
            .pointerInput(state, itemCount) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val railHeight = size.height.toFloat()
                    val thumb = lyricsThumbSize(railHeight, currentGeometry.viewportFraction, 36.dp.toPx())
                    val travel = railHeight - thumb
                    if (travel <= 0f) return@awaitEachGesture
                    val top = currentGeometry.progress * travel
                    val offset = if (down.position.y in top..(top + thumb)) down.position.y - top else thumb / 2f
                    fun moveTo(y: Float) {
                        val fraction = ((y - offset) / travel).coerceIn(0f, 1f)
                        if (move(fraction, beginReadingHold = false)) fingerProgress = fraction
                    }
                    val dragChanged = currentDragChanged
                    down.consume()
                    dragChanged(true)
                    try {
                        moveTo(down.position.y)
                        drag(down.id) { change ->
                            change.consume()
                            moveTo(change.position.y)
                        }
                    } finally {
                        fingerProgress = Float.NaN
                        dragChanged(false)
                    }
                }
            },
    ) {
        val bar = style.thumbThickness.toPx()
        val left = (size.width - bar) / 2f
        val thumb = lyricsThumbSize(size.height, geometry.viewportFraction, 36.dp.toPx())
        val progress = if (fingerProgress.isFinite()) fingerProgress else geometry.progress
        val selected = fingerProgress.isFinite()
        drawRoundRect(
            color = restingColor.copy(alpha = 0.18f),
            topLeft = Offset(left + bar * 0.325f, 0f),
            size = Size(bar * 0.35f, size.height),
            cornerRadius = CornerRadius(bar / 2f),
        )
        drawRoundRect(
            color = if (selected) dragColor else restingColor,
            topLeft = Offset(left, (size.height - thumb) * progress),
            size = Size(bar, thumb),
            cornerRadius = CornerRadius(bar / 2f),
        )
    }
}

private fun lyricsThumbSize(height: Float, viewportFraction: Float, minimumPx: Float): Float =
    min((height * viewportFraction.coerceIn(0.08f, 0.55f)).coerceAtLeast(minimumPx), height * 0.70f)
