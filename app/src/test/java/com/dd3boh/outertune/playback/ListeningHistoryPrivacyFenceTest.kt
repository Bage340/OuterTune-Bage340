package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningHistoryPrivacyFenceTest {
    @Test fun changingPauseRejectsPreviousAndAmbiguousStartsButNotANewOccurrence() {
        val fence = ListeningHistoryPrivacyFence()
        var writes = 0
        fun queue(at: Long) = fence.admitIfAllowed(at) { ++writes; true } == true

        assertTrue(queue(0))
        fence.invalidateAt(60)
        fence.invalidateAt(140)
        assertFalse(queue(58))
        assertFalse(queue(92))
        assertFalse(queue(140))
        assertTrue(queue(141))
        assertEquals(2, writes)
    }

    @Test fun coalescedAnalyticsCannotMovePrivateStartPastTheLatestPauseChange() {
        val fence = ListeningHistoryPrivacyFence()
        fence.invalidateAt(100)
        fence.analyticsRetimed(98, 120)
        assertFalse(fence.admitIfAllowed(120) { true } == true)
        assertTrue(fence.admitIfAllowed(121) { true } == true)

        // A post-boundary callback cannot perpetually extend the conservative gap.
        fence.analyticsRetimed(110, 150)
        assertTrue(fence.admitIfAllowed(122) { true } == true)
        fence.invalidateAt(145)
        assertFalse(fence.admitIfAllowed(145) { true } == true)
        assertTrue(fence.admitIfAllowed(146) { true } == true)
    }
}
