package com.dd3boh.outertune.playback

/** Same media ID can occur twice or repeat in the same slot. A seek belongs to one occurrence. */
internal data class PlaybackSeekWindow(
    val generation: Long,
    val mediaId: String,
    val index: Int,
    val timelineUid: Any,
)

internal data class PlaybackSeekSnapshot(
    val window: PlaybackSeekWindow?,
    val positionMs: Long,
    val durationMs: Long,
    val playing: Boolean,
    val canSeek: Boolean,
    val idleWithoutPlayIntent: Boolean = false,
    val retainedLocal: RetainedLocalProgress? = null,
) {
    fun seekTarget(positionMs: Long): Long? =
        if (window != null && canSeek && durationMs > 0) positionMs.coerceIn(0, durationMs) else null

    /** Display metadata never substitutes for the Player's genuine seek range. */
    fun progressReadout(playheadMs: Long, previewMs: Long?): PlaybackProgressReadout {
        val real = durationMs.takeIf { window != null && it > 0L }
        val fallback = retainedLocal?.takeIf {
            window != null && it.window == window && idleWithoutPlayIntent && !playing &&
                it.durationMs > 0L && positionMs in 0L..it.durationMs
        }?.durationMs
        val displayDuration = real ?: fallback
        val seekable = real != null && canSeek
        val displayed = (previewMs?.takeIf { seekable } ?: playheadMs).coerceAtLeast(0L)
        return PlaybackProgressReadout(displayDuration, displayed,
            displayed.coerceAtMost(displayDuration ?: 0L), seekable)
    }

    fun lyricsPosition(documentMediaId: String, previewMs: Long?): Long? =
        if (window?.mediaId == documentMediaId) (previewMs ?: positionMs).coerceAtLeast(0L) else null
}

internal data class RetainedLocalProgress(val window: PlaybackSeekWindow, val durationMs: Long)

internal data class PlaybackProgressReadout(
    val durationMs: Long?,
    val elapsedMs: Long,
    val fillPositionMs: Long,
    val seekable: Boolean,
)

internal data class PlaybackSeekRequest(val window: PlaybackSeekWindow, val positionMs: Long)

/** An invalidated drag remains invalid until its release; later motion cannot retarget it. */
internal data class PlaybackSeekDrag private constructor(
    private val capturedWindow: PlaybackSeekWindow?,
    private val draftMs: Long? = null,
) {
    fun update(rendered: PlaybackSeekWindow?, live: PlaybackSeekSnapshot, positionMs: Long): PlaybackSeekDrag {
        if (capturedWindow != live.window || capturedWindow != rendered) return PlaybackSeekDrag(null)
        return copy(draftMs = live.seekTarget(positionMs))
    }

    fun preview(window: PlaybackSeekWindow?): Long? = draftMs.takeIf { capturedWindow == window }

    fun release(live: PlaybackSeekSnapshot): PlaybackSeekRequest? {
        val window = capturedWindow ?: return null
        if (window != live.window) return null
        val target = draftMs?.let(live::seekTarget) ?: return null
        return PlaybackSeekRequest(window, target)
    }

    companion object {
        fun begin(rendered: PlaybackSeekWindow?, live: PlaybackSeekSnapshot, positionMs: Long): PlaybackSeekDrag =
            PlaybackSeekDrag(capturedWindow = rendered.takeIf { it == live.window })
                .update(rendered, live, positionMs)
    }
}
