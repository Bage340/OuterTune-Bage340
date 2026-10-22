package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsRefreshStorageTest {
    private val existing = LyricsEntity("song", "[00:01.00]Line\n[00:02.00]Translation", "LrcLib", 100, "lrclib")

    @Test
    fun identicalTextProducesNoReplacementOrTimestampChurn() {
        val result = RemoteLyricsResult.Found("LrcLib", existing.lyrics, true)

        assertNull(lyricsEntityForResult("song", result, "lrclib", 200, existing))
        assertEquals(100L, existing.lastCheckedAt)
    }

    @Test
    fun identicalPayloadFromAnotherProviderStillProducesNoReplacement() {
        val result = RemoteLyricsResult.Found("YouTube Music", existing.lyrics, true)

        assertNull(lyricsEntityForResult("song", result, "lrclib,youtube", 200, existing))
    }

    @Test
    fun recoveredPreferredProviderCanClearFailureMetadataWithoutChangingPayload() {
        val fallback = lyricsEntityForResult("song",
            RemoteLyricsResult.Found("LrcLib", existing.lyrics, true, LyricsFailureKind.AUTH),
            "lrclib,youtube", 100,
        )!!
        val recovered = lyricsEntityForResult("song",
            RemoteLyricsResult.Found("YouTube Music", existing.lyrics, true),
            "lrclib,youtube", 200, fallback,
        )!!

        assertEquals(existing.lyrics, recovered.lyrics)
        assertEquals("lrclib,youtube", recovered.providerSignature)
        assertEquals(false, shouldFetchLyrics(recovered, "lrclib,youtube", 500, false))
    }

    @Test
    fun identicalFallbackAfterFailureRetainsRevalidationCooldown() {
        val result = RemoteLyricsResult.Found("LrcLib", existing.lyrics, true, LyricsFailureKind.AUTH)
        val fallback = lyricsEntityForResult("song", result, "lrclib,youtube", 100)!!
        val checkedAt = 100 + PREFERRED_FAILURE_RETRY_MS
        val revalidated = lyricsEntityForResult("song", result, "lrclib,youtube", checkedAt, fallback) ?: fallback

        assertEquals(false, shouldFetchLyrics(revalidated, "lrclib,youtube", checkedAt + 1, false))
    }

    @Test
    fun changedTimingIsNotMistakenForIdenticalLyrics() {
        val raw = "[00:01.50]Line\n[00:02.00]Translation"
        val result = RemoteLyricsResult.Found("LrcLib", raw, true)

        assertEquals(raw, lyricsEntityForResult("song", result, "lrclib", 200, existing)?.lyrics)
    }

    @Test
    fun changedTranslationIsNotMistakenForIdenticalLyrics() {
        val raw = "[00:01.00]Line\n[00:02.00]New translation"
        val result = RemoteLyricsResult.Found("LrcLib", raw, true)

        assertEquals(raw, lyricsEntityForResult("song", result, "lrclib", 200, existing)?.lyrics)
    }

    @Test
    fun providerAbsenceCannotReplaceGoodLyricsWithNegativeCache() {
        assertNull(lyricsEntityForResult("song", RemoteLyricsResult.DefinitiveNotFound, "lrclib", 200, existing))
    }

    @Test
    fun providerAbsenceCannotEraseManualText() {
        val manual = LyricsEntity("song", "Manually edited text")

        assertNull(lyricsEntityForResult("song", RemoteLyricsResult.DefinitiveNotFound, "lrclib", 200, manual))
    }

    @Test
    fun absentOrNegativeCacheCanStillStoreDefinitiveAbsence() {
        for (previous in listOf(null, existing.copy(lyrics = LYRICS_NOT_FOUND))) {
            val replacement = lyricsEntityForResult("song", RemoteLyricsResult.DefinitiveNotFound, "lrclib", 200, previous)
            assertEquals(LYRICS_NOT_FOUND, replacement?.lyrics)
            assertEquals(200L, replacement?.lastCheckedAt)
        }
    }

    @Test
    fun transientFailureAndDisabledProvidersKeepGoodCacheUntouched() {
        for (result in listOf(RemoteLyricsResult.Indeterminate, RemoteLyricsResult.Skipped)) {
            assertNull(lyricsEntityForResult("song", result, "lrclib", 200, existing))
        }
    }
}
