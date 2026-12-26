package com.dd3boh.outertune.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueActivationOwnershipTest {
    @Test
    fun emptyUnownedResultKeepsPriorQueuePositionAndPauseIntent() {
        val before = Triple("owned A", 340L, false)
        val actual = when (queueActivationChoice(hasResolvedItems = false, ownsActivePreload = false)) {
            QueueActivationChoice.KEEP_CURRENT_INTENT -> before
            else -> Triple("unexpected", 0L, true)
        }
        assertEquals(before, actual)
    }

    @Test
    fun emptyResultMayUseOnlyThePreloadStillOwnedByThisRequest() {
        assertEquals(QueueActivationChoice.USE_OWNED_PRELOAD, queueActivationChoice(false, true))
        assertEquals(QueueActivationChoice.KEEP_CURRENT_INTENT, queueActivationChoice(false, false))
        assertEquals(QueueActivationChoice.USE_RESOLVED_ITEMS, queueActivationChoice(true, false))
        assertEquals(QueueActivationChoice.USE_RESOLVED_ITEMS, queueActivationChoice(true, true))
    }

    @Test
    fun delayedEarlierActivationCannotResumeAudioAfterExplicitPauseOrSeek() = runBlocking {
        val gate = QueueActivationOwnership()
        val accepted = mutableListOf<String>()
        val pending = CompletableDeferred<String>()
        val request = gate.issue()
        val earlier = launch(start = CoroutineStart.UNDISPATCHED) {
            val resolved = pending.await()
            if (gate.isCurrent(request)) accepted += resolved
        }
        gate.invalidate()
        pending.complete("old pending queue")
        earlier.join()
        assertTrue(accepted.isEmpty())
        assertFalse(gate.isCurrent(request))
    }

    @Test
    fun backToBackQueueStartsCommitOnlyTheLatestTicket() {
        val gate = QueueActivationOwnership()
        val older = gate.issue()
        val newer = gate.issue()
        assertFalse(gate.isCurrent(older))
        assertTrue(gate.isCurrent(newer))
        gate.invalidate()
        assertFalse(gate.isCurrent(newer))
        assertTrue(gate.isCurrent(gate.issue()))
    }
}
