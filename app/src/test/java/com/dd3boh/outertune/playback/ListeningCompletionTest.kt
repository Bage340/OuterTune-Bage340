package com.dd3boh.outertune.playback

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ListeningCompletionTest {
    @Test fun noMeasuredPlaybackIsNotBackfilledFromPositionOrTrackDuration() {
        assertNull(listeningCompletion(0, 60_000, 30, true))
        assertNull(listeningCompletion(-1, 60_000, 30, false))
    }

    @Test fun measuredShortListenOnlyBecomesASkipOnExplicitDeparture() {
        assertEquals(ListeningCompletion(false, false), listeningCompletion(5_000, 60_000, 30, false))
        assertEquals(ListeningCompletion(false, true), listeningCompletion(5_000, 60_000, 30, true))
        assertEquals(ListeningCompletion(true, false), listeningCompletion(18_000, 60_000, 30, true))
        assertEquals(ListeningCompletion(false, false), listeningCompletion(5_000, null, 30, true))
    }

    @Test fun skipIntentIsConsumedOnceForOneOccurrenceNotTheWholeSong() {
        val exits = ExplicitListeningExits()
        exits.record("first", "first", true)
        exits.record("next", "other", false)
        exits.record("first", "second", true)
        assertTrue(exits.take("first"))
        assertFalse(exits.take("first"))
        assertFalse(exits.take("second"))
        assertFalse(exits.take("next"))
    }

    @Test fun expiredOrEmptyColdResumptionNeverStartsAService() = runBlocking {
        var closed = false
        assertFalse(withinResumptionBudget(30) {
            try { awaitCancellation() } finally { closed = true }
        })
        assertTrue(closed)
        assertFalse(withinResumptionBudget(1_000) { false })
        assertTrue(withinResumptionBudget(1_000) { true })
    }
}
