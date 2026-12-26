package com.dd3boh.outertune.lyrics

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlinx.serialization.SerializationException
import java.io.IOException

class ManualLyricsSearchTest {
    @Test fun failedProviderMustRetainAnInspectableOutcome() = runBlocking {
        val outcome = searchManualLyrics(
            listOf(provider("failed", LyricsFetchResult.Failed(IOException("offline")))),
            "id", "Song", "Artist", 200, {}, {},
        )
        assertNotNull("A provider failure must retain its cause instead of collapsing to null", outcome)
        assertEquals(emptyList<LyricsResult>(), outcome.results)
        assertEquals(setOf(LyricsFailureKind.TRANSIENT), outcome.failureKinds)
        assertEquals(ManualLyricsSearchError.Provider(LyricsFailureKind.TRANSIENT), outcome.error)
    }

    private fun provider(name: String, result: LyricsFetchResult) = object : LyricsProvider {
        override val id = name
        override val name = name
        override fun isEnabled(context: Context) = true
        override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?) = result
    }

    @Test fun failedSearchDeliversFallbackButIsNotCacheableAndCanRetry() = runBlocking {
        val error = IOException("offline")
        val delivered = mutableListOf<LyricsResult>()
        val errors = mutableListOf<Exception>()
        val cacheable = searchManualLyrics(
            listOf(provider("failed", LyricsFetchResult.Failed(error)), provider("fallback", LyricsFetchResult.Found("plain"))),
            "id", "Song", "Artist", 200, delivered::add, errors::add,
        )
        assertEquals(delivered, cacheable.results)
        assertEquals(setOf(LyricsFailureKind.TRANSIENT), cacheable.failureKinds)
        assertEquals(listOf(LyricsResult("fallback", "plain")), delivered)
        assertEquals(listOf(error), errors)

        val retry = searchManualLyrics(listOf(provider("recovered", LyricsFetchResult.Found("timed"))),
            "id", "Song", "Artist", 200, {}, {})
        assertEquals(listOf(LyricsResult("recovered", "timed")), retry.results)
        assertEquals(emptySet<LyricsFailureKind>(), retry.failureKinds)
    }

    @Test fun unanimousAbsenceIsCacheableButCancellationPropagates() = runBlocking {
        assertEquals(ManualLyricsSearchOutcome(emptyList()), searchManualLyrics(listOf(provider("absent", LyricsFetchResult.NotFound)),
            "id", "Song", "Artist", 200, {}, {}))
        val cancelled = CancellationException("cancelled")
        try {
            searchManualLyrics(listOf(provider("cancelled", LyricsFetchResult.Failed(cancelled))),
                "id", "Song", "Artist", 200, {}, {})
            throw AssertionError("Cancellation must propagate")
        } catch (caught: CancellationException) {
            assertSame(cancelled, caught)
        }
    }

    @Test fun failureKindsArePreservedWithoutSuppressingOtherProviders() = runBlocking {
        val cases = listOf(
            IOException("offline") to LyricsFailureKind.TRANSIENT,
            IllegalStateException("HTTP 401") to LyricsFailureKind.AUTH,
            IllegalStateException("HTTP 429") to LyricsFailureKind.RATE_LIMIT,
            SerializationException("invalid response") to LyricsFailureKind.PARSE,
            IllegalStateException("unexpected") to LyricsFailureKind.INTERNAL,
        )
        for ((cause, kind) in cases) {
            val delivered = mutableListOf<LyricsResult>()
            val outcome = searchManualLyrics(
                listOf(provider("failure", LyricsFetchResult.Failed(cause)), provider("fallback", LyricsFetchResult.Found("plain"))),
                "id", "Song", "Artist", 200, delivered::add, {},
            )
            assertEquals(setOf(kind), outcome.failureKinds)
            assertEquals(ManualLyricsSearchError.Provider(kind), outcome.error)
            assertEquals(listOf(LyricsResult("fallback", "plain")), outcome.results)
            assertEquals(outcome.results, delivered)
        }
    }

    @Test fun multipleFailuresKeepAllKindsAndHaveDeterministicPriority() = runBlocking {
        val outcome = searchManualLyrics(
            listOf(provider("network", LyricsFetchResult.Failed(IOException("offline"))),
                provider("limited", LyricsFetchResult.Failed(IllegalStateException("HTTP 429")))),
            "id", "Song", "Artist", 200, {}, {},
        )
        assertEquals(setOf(LyricsFailureKind.TRANSIENT, LyricsFailureKind.RATE_LIMIT), outcome.failureKinds)
        assertEquals(ManualLyricsSearchError.Provider(LyricsFailureKind.RATE_LIMIT), outcome.error)
    }
}
