package com.dd3boh.outertune.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsScrollGeometryTest {
    @Test
    fun decorativePaddingDoesNotMakeShortLyricsDraggable() {
        assertNull(geometry(rows = 1, measured = 1, body = 120, viewport = 600, before = 460, after = 460))
        assertNull(geometry(rows = 3, measured = 2, body = 160, viewport = 600, before = 460, after = 460))
        assertNull(geometry(rows = 3, measured = 3, body = 600, viewport = 600, before = 460, after = 460))
    }

    @Test
    fun boundedTimedProjectionCanReachBothEndsAndExactMidpoint() {
        val lyrics = requireNotNull(geometry(rows = 49, measured = 8, body = 792))
        assertEquals(LyricsScrollTarget(0), lyrics.target(0f))
        assertEquals(LyricsScrollTarget(24), lyrics.target(0.5f))
        assertEquals(LyricsScrollTarget(48), lyrics.target(1f))
        assertEquals(LyricsScrollTarget(0), lyrics.target(-0.2f))
        assertEquals(LyricsScrollTarget(48), lyrics.target(3f))
    }

    @Test
    fun longUntimedLyricsMoveInsideTheSingleTextItem() {
        val lyrics = requireNotNull(geometry(rows = 1, measured = 1, body = 2_500,
            viewport = 600, before = 360, after = 300, index = 0, offset = 1_280))
        assertEquals(2_560, lyrics.singleItemExtentPx)
        assertEquals(0.5f, lyrics.progress, 0.0001f)
        assertEquals(LyricsScrollTarget(0, 0), lyrics.target(0f))
        assertEquals(LyricsScrollTarget(0, 1_280), lyrics.target(0.5f))
        assertEquals(LyricsScrollTarget(0, 2_560), lyrics.target(1f))
    }

    @Test
    fun staleEmptyAndNonfiniteActionsCannotRequestAnInvalidScroll() {
        assertNull(geometry(rows = 0, measured = 0, body = 0))
        assertNull(geometry(rows = 2, measured = 3, body = 900))
        assertNull(geometry(rows = 20, measured = 2, body = 250, viewport = 0))
        assertNull(geometry(rows = 20, measured = 8, body = 880, backward = false, forward = false))
        val lyrics = requireNotNull(geometry(rows = 48, measured = 9, body = 900))
        assertNull(lyrics.target(Float.NaN))
        assertNull(lyrics.target(Float.POSITIVE_INFINITY))
    }

    @Test
    fun aPartialRowContributesToProgressBetweenWholeRows() {
        val at = requireNotNull(geometry(rows = 21, measured = 8, body = 800, index = 5, offset = 50, firstSize = 100))
        assertEquals(0.275f, at.progress, 0.0001f)
        assertEquals(600f / 2_100f, at.viewportFraction, 0.0001f)
    }

    @Test
    fun contentBoundariesReportTrueZeroAndOneEvenWhenTheVisibleRowIsClamped() {
        val top = requireNotNull(geometry(rows = 21, measured = 8, body = 800, index = 2, backward = false))
        val bottom = requireNotNull(geometry(rows = 21, measured = 8, body = 800, index = 15, forward = false))
        assertEquals(0f, top.progress, 0.0001f)
        assertEquals(1f, bottom.progress, 0.0001f)
    }

    @Test
    fun activeThumbAndManualReadingHoldTakePriorityOverAudioFollow() {
        assertEquals(LyricsFollowMode.HOLD, lyricsFollowMode(thumbHeld = true, manualPreviewTime = 0, audioSeeking = false))
        assertEquals(LyricsFollowMode.HOLD, lyricsFollowMode(thumbHeld = true, manualPreviewTime = 0, audioSeeking = true))
        assertEquals(LyricsFollowMode.HOLD, lyricsFollowMode(thumbHeld = false, manualPreviewTime = 50, audioSeeking = false))
    }

    @Test
    fun endingTheHoldResumesTheRightKindOfFollowWithoutSeekingAudio() {
        assertEquals(LyricsFollowMode.ANIMATE, lyricsFollowMode(thumbHeld = false, manualPreviewTime = 0, audioSeeking = false))
        assertEquals(LyricsFollowMode.SNAP, lyricsFollowMode(thumbHeld = false, manualPreviewTime = 0, audioSeeking = true))
    }

    private fun geometry(
        rows: Int,
        measured: Int,
        body: Long,
        viewport: Int = 600,
        before: Int = 300,
        after: Int = 300,
        index: Int = 0,
        offset: Int = 0,
        firstSize: Int = 100,
        backward: Boolean = true,
        forward: Boolean = true,
    ) = lyricsScrollGeometry(rows, measured, body, viewport, before, after, index, offset, firstSize, backward, forward)
}
