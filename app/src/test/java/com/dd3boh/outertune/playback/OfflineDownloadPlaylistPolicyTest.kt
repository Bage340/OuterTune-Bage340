package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDownloadPlaylistPolicyTest {
    @Test fun unknownStorageStillAllowsAProvenCompleteInternalDownload() {
        assertTrue(isOfflineDownloadReady(DownloadExternalAvailability.UNKNOWN, completeInternalCache = true))
        assertTrue(isOfflineDownloadReady(DownloadExternalAvailability.ABSENT, completeInternalCache = true))
    }

    @Test fun emptyOrUnconfirmedSourcesAreNotPlayable() {
        assertFalse(isOfflineDownloadReady(DownloadExternalAvailability.UNKNOWN, completeInternalCache = false))
        assertFalse(isOfflineDownloadReady(DownloadExternalAvailability.ABSENT, completeInternalCache = false))
    }

    @Test fun verifiedExternalAudioDoesNotNeedAnInternalCache() {
        assertTrue(isOfflineDownloadReady(DownloadExternalAvailability.AVAILABLE, completeInternalCache = false))
    }

    @Test fun wholePlaylistOnlyRetainsTheOriginalVerifiedOrdering() {
        val result = verifiedOfflineSelection(listOf("B", "A", "C"), setOf("C", "B", "new"), { it })
        assertEquals(listOf("B", "C"), result)
    }

    @Test fun selectedUnavailableRowDoesNotSilentlyStartAnotherItem() {
        val result = verifiedOfflineSelection(listOf("B", "A", "C"), setOf("B", "C"), { it }, requiredId = "A")
        assertEquals(emptyList<String>(), result)
    }

    @Test fun selectedReadyRowKeepsOtherReadyRowsAndTheRightStartIndex() {
        val result = verifiedOfflineSelection(listOf("A", "B", "C"), setOf("B", "C"), { it }, requiredId = "C")
        assertEquals(listOf("B", "C"), result)
        assertEquals(1, result.indexOf("C"))
    }

    @Test fun snapshotOnlyNewlyReadyTrackCannotEnterAnEarlierSearchOrSelection() {
        val list = verifiedOfflineSelection(listOf("B"), setOf("B", "C"), { it }, requiredId = "C")
        assertEquals(emptyList<String>(), list)
    }
}
