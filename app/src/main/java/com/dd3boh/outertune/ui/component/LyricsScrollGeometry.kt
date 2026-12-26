package com.dd3boh.outertune.ui.component

import kotlin.math.roundToInt

internal data class LyricsScrollTarget(val item: Int, val offsetPx: Int = 0)

internal data class LyricsScrollGeometry(
    val itemCount: Int,
    val singleItemExtentPx: Int,
    val progress: Float,
    val viewportFraction: Float,
) {
    fun target(fraction: Float): LyricsScrollTarget? {
        if (!fraction.isFinite()) return null
        val bounded = fraction.coerceIn(0f, 1f).toDouble()
        return if (itemCount == 1) LyricsScrollTarget(0, (bounded * singleItemExtentPx).roundToInt())
        else LyricsScrollTarget((bounded * (itemCount - 1)).roundToInt())
    }
}

/**
 * The extra top/bottom space centers a timed line but isn't text. First establish
 * that actual content overflows, and only then use padding to map its scroll extent.
 */
internal fun lyricsScrollGeometry(
    itemCount: Int,
    seenItems: Int,
    seenPixels: Long,
    viewportPx: Int,
    beforePaddingPx: Int,
    afterPaddingPx: Int,
    firstIndex: Int,
    firstOffsetPx: Int,
    firstSizePx: Int,
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
): LyricsScrollGeometry? {
    if (itemCount <= 0 || seenItems !in 1..itemCount || viewportPx <= 0 || seenPixels <= 0L ||
        (!canScrollBackward && !canScrollForward)
    ) return null

    val totalTextPx = seenPixels.toDouble() * itemCount / seenItems
    if (totalTextPx <= viewportPx) return null

    // A long untimed transcript is deliberately one text item. Move within it, not to index zero forever.
    val singleItemExtent = if (itemCount == 1) {
        (seenPixels + beforePaddingPx + afterPaddingPx - viewportPx)
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    } else 0
    val progress = when {
        !canScrollBackward -> 0.0
        !canScrollForward -> 1.0
        itemCount == 1 -> firstOffsetPx.toDouble() / singleItemExtent.coerceAtLeast(1)
        else -> {
            val partial = (firstOffsetPx.toDouble() / firstSizePx.coerceAtLeast(1)).coerceIn(0.0, 1.0)
            (firstIndex.coerceIn(0, itemCount - 1) + partial) / (itemCount - 1)
        }
    }
    return LyricsScrollGeometry(
        itemCount,
        singleItemExtent,
        progress.coerceIn(0.0, 1.0).toFloat(),
        (viewportPx / totalTextPx).toFloat(),
    )
}

internal enum class LyricsFollowMode { HOLD, SNAP, ANIMATE }

internal fun lyricsFollowMode(thumbHeld: Boolean, manualPreviewTime: Long, audioSeeking: Boolean): LyricsFollowMode =
    when {
        thumbHeld || manualPreviewTime != 0L -> LyricsFollowMode.HOLD
        audioSeeking -> LyricsFollowMode.SNAP
        else -> LyricsFollowMode.ANIMATE
    }
