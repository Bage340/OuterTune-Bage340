package com.dd3boh.outertune.ui.component

import org.akanework.gramophone.logic.utils.SemanticLyrics.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsScrollStateTest {
    @Test
    fun pausedLongToShortReplacementDiscardsOldIndexAndResolvesNewRow() {
        val previous = List(30) { lyric("Owned line $it", it * 1_000L) }
        val current = listOf(lyric("Alpha", 3_000), lyric("Beta", 12_000))
        val pausedAt = 14_000L

        val obsolete = findCurrentLineIndex(previous, pausedAt)
        assertEquals(14, obsolete)
        assertNull(lyricsScrollLineBreaks(current, obsolete))
        val active = findCurrentLineIndex(current, pausedAt)
        assertEquals(1, active)
        assertEquals("Beta", current[active].text)
        assertEquals(0, lyricsScrollLineBreaks(current, active))
    }

    @Test
    fun absentRowsAndPositionBeforeFirstNeverRequestScroll() {
        val current = listOf(lyric("First", 3_000))
        assertEquals(-1, findCurrentLineIndex(emptyList(), 14_000))
        assertEquals(-1, findCurrentLineIndex(current, -1))
        assertEquals(-1, findCurrentLineIndex(current, 2_999))
        assertNull(lyricsScrollLineBreaks(current, -1))
        assertNull(lyricsScrollLineBreaks(emptyList(), 0))
    }

    @Test
    fun multilineAndTranslatedRowsRetainTheExistingAnchorAndOffset() {
        val current = listOf(
            lyric("Original\nContinued", 3_000),
            lyric("Translation", 3_000, translated = true),
            lyric("Next", 12_000),
        )
        assertEquals(0, findCurrentLineIndex(current, 11_999))
        assertEquals(1, lyricsScrollLineBreaks(current, 0))
        assertEquals(2, findCurrentLineIndex(current, 12_000))
    }

    private fun lyric(text: String, time: Long, translated: Boolean = false) =
        LyricLine(text, time.toULong(), (time + 1_000).toULong(), null, null, translated)
}
