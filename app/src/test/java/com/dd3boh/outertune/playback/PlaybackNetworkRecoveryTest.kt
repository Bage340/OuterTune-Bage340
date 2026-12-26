package com.dd3boh.outertune.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackNetworkRecoveryTest {
    private val recovery = PlaybackNetworkRecovery()
    private val occurrence = Any()

    @Test
    fun reachableDeviceRouteDoesNotWaitForAnEndpointConnectionFailure() {
        assertFalse(recovery.defer(MediaSourceFailure.CONNECTION, true, occurrence, true))
        assertFalse(recovery.defer(MediaSourceFailure.TIMEOUT, true, occurrence, true))
        assertFalse(recovery.reconnected(occurrence, playWhenReady = true, idle = true))
    }

    @Test
    fun deviceConnectivityDoesNotReplaceAnExplicitTrackFailureWithAWait() {
        for (cause in listOf(MediaSourceFailure.RESTRICTED, MediaSourceFailure.NO_CONFIRMED_STREAM, null)) {
            assertFalse(recovery.defer(cause, false, occurrence, true))
            assertFalse(recovery.reconnected(occurrence, playWhenReady = true, idle = true))
        }
    }

    @Test
    fun actualOfflineTransportFailureRepreparesTheSameOccurrenceAtMostOnce() {
        for (cause in listOf(MediaSourceFailure.CONNECTION, MediaSourceFailure.TIMEOUT)) {
            assertTrue(recovery.defer(cause, false, occurrence, true))
            assertTrue(recovery.reconnected(occurrence, playWhenReady = true, idle = true))
            assertFalse(recovery.reconnected(occurrence, playWhenReady = true, idle = true))
        }
    }

    @Test
    fun pausedOrMissingOccurrenceCannotArmRecovery() {
        assertFalse(recovery.defer(MediaSourceFailure.CONNECTION, false, occurrence, false))
        assertFalse(recovery.defer(MediaSourceFailure.CONNECTION, false, null, true))
        assertFalse(recovery.reconnected(occurrence, playWhenReady = true, idle = true))
    }

    @Test
    fun laterPauseDifferentOccurrenceOrExistingRecoveryCannotTriggerAnExtraPrepare() {
        assertTrue(recovery.defer(MediaSourceFailure.CONNECTION, false, occurrence, true))
        assertFalse(recovery.reconnected(occurrence, playWhenReady = false, idle = true))
        assertTrue(recovery.defer(MediaSourceFailure.CONNECTION, false, occurrence, true))
        // Two repeats of one track have different timeline-window identities.
        assertFalse(recovery.reconnected(Any(), playWhenReady = true, idle = true))
        assertTrue(recovery.defer(MediaSourceFailure.CONNECTION, false, occurrence, true))
        assertFalse(recovery.reconnected(occurrence, playWhenReady = true, idle = false))
        assertTrue(recovery.defer(MediaSourceFailure.CONNECTION, false, occurrence, true))
        recovery.clear()
        assertFalse(recovery.reconnected(occurrence, playWhenReady = true, idle = true))
    }
}
