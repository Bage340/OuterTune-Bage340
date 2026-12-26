package com.dd3boh.outertune.ui.menu

import com.dd3boh.outertune.R
import com.dd3boh.outertune.lyrics.LyricsFailureKind
import com.dd3boh.outertune.lyrics.ManualLyricsSearchError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LyricsSearchMessageTest {
    @Test fun onlySuccessfulAbsenceUsesNotFound() {
        assertEquals(R.string.lyrics_not_found, lyricsSearchMessage(null, true))
        for (kind in LyricsFailureKind.entries) {
            val message = lyricsSearchMessage(ManualLyricsSearchError.Provider(kind), true)
            assertNotEquals(R.string.lyrics_not_found, message)
            assertNotEquals(R.string.error_unknown, message)
        }
        assertEquals(R.string.error_timeout, lyricsSearchMessage(ManualLyricsSearchError.Timeout, true))
    }

    @Test fun offlineAndProviderCausesUseActionableMessages() {
        assertEquals(R.string.error_no_internet, lyricsSearchMessage(null, false))
        assertEquals(R.string.error_no_internet, lyricsSearchMessage(ManualLyricsSearchError.Timeout, false))
        val expected = mapOf(
            LyricsFailureKind.TRANSIENT to R.string.lyrics_search_network_error,
            LyricsFailureKind.AUTH to R.string.lyrics_search_auth_error,
            LyricsFailureKind.RATE_LIMIT to R.string.lyrics_search_rate_limit_error,
            LyricsFailureKind.PARSE to R.string.lyrics_search_parse_error,
            LyricsFailureKind.INTERNAL to R.string.lyrics_load_failed,
        )
        for ((kind, resource) in expected) {
            assertEquals(resource, lyricsSearchMessage(ManualLyricsSearchError.Provider(kind), true))
        }
    }
}
