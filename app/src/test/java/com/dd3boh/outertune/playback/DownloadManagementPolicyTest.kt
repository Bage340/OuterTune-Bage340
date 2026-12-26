package com.dd3boh.outertune.playback

import androidx.media3.exoplayer.offline.Download
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DownloadManagementPolicyTest {
    @Test
    fun terminalMarkerWithoutReadableAudioIsNotReady() {
        assertEquals(DownloadManagementStatus.UNAVAILABLE,
            downloadManagementStatus(Download.STATE_COMPLETED, Download.STOP_REASON_NONE, false))
        assertEquals(DownloadManagementStatus.READY,
            downloadManagementStatus(Download.STATE_COMPLETED, Download.STOP_REASON_NONE, true))
        assertEquals(DownloadManagementStatus.READY, downloadManagementStatus(null, 0, true))
        assertNull(downloadManagementStatus(null, 0, false))
        assertNull(downloadManagementStatus(Download.STATE_REMOVING, 0, false))
        assertNull(downloadManagementStatus(Download.STATE_RESTARTING, 0, false))
    }

    @Test
    fun pauseAllCannotPauseTerminalsOrResumeCancelledEntries() {
        val pause = DownloadManagementAction.PAUSE
        val resume = DownloadManagementAction.RESUME
        assertTrue(isDownloadManagementActionAllowed(pause, Download.STATE_QUEUED, 0))
        assertTrue(isDownloadManagementActionAllowed(pause, Download.STATE_DOWNLOADING, 0))
        assertFalse(isDownloadManagementActionAllowed(pause, Download.STATE_COMPLETED, 0))
        assertFalse(isDownloadManagementActionAllowed(pause, Download.STATE_RESTARTING, 0))
        assertTrue(isDownloadManagementActionAllowed(resume, Download.STATE_STOPPED, DOWNLOAD_MANAGEMENT_PAUSE))
        assertFalse(isDownloadManagementActionAllowed(resume, Download.STATE_STOPPED, 1))
        assertFalse(isDownloadManagementActionAllowed(resume, Download.STATE_FAILED, 0))
        assertEquals(DownloadManagementStatus.PAUSED,
            downloadManagementStatus(Download.STATE_STOPPED, DOWNLOAD_MANAGEMENT_PAUSE, false))
        assertEquals(DownloadManagementStatus.STOPPED, downloadManagementStatus(Download.STATE_STOPPED, 1, false))
    }

    @Test
    fun retryOnlyHandlesUnstoppedTerminalFailure() {
        val retry = DownloadManagementAction.RETRY
        assertTrue(isDownloadManagementActionAllowed(retry, Download.STATE_FAILED, 0))
        assertFalse(isDownloadManagementActionAllowed(retry, Download.STATE_FAILED, DOWNLOAD_MANAGEMENT_PAUSE))
        assertFalse(isDownloadManagementActionAllowed(retry, Download.STATE_DOWNLOADING, 0))
        assertFalse(isDownloadManagementActionAllowed(retry, Download.STATE_COMPLETED, 0))
    }

    @Test
    fun actualStorageReadIoFailureDoesNotHideKnownActiveInternalTransfer() {
        val storage = inspectDownloadExternalAvailability { throw IOException("Owned provider metadata unavailable") }
        assertEquals(DownloadExternalAvailability.UNKNOWN, storage)
        assertEquals(
            DownloadManagementStatus.ACTIVE,
            downloadManagementStatusForStorage(Download.STATE_DOWNLOADING, Download.STOP_REASON_NONE, storage, false),
        )
    }

    @Test
    fun actualStoragePermissionFailureKeepsKnownQueueButNotFalseReady() {
        val storage = inspectDownloadExternalAvailability { throw SecurityException("Owned provider fixture unavailable") }
        assertEquals(DownloadExternalAvailability.UNKNOWN, storage)
        assertEquals(DownloadManagementStatus.UNAVAILABLE,
            downloadManagementStatusForStorage(Download.STATE_COMPLETED, 0, storage, false))
        assertEquals(DownloadManagementStatus.READY,
            downloadManagementStatusForStorage(Download.STATE_COMPLETED, 0, storage, true))
        assertEquals(DownloadManagementStatus.QUEUED,
            downloadManagementStatusForStorage(Download.STATE_QUEUED, 0, storage, false))
    }

    @Test
    fun storageUnknownAuthorizesOnlyNonStartingPause() {
        val unknown = DownloadExternalAvailability.UNKNOWN
        assertTrue(allowsDownloadActionForStorage(DownloadManagementAction.PAUSE, unknown))
        assertFalse(allowsDownloadActionForStorage(DownloadManagementAction.RESUME, unknown))
        assertFalse(allowsDownloadActionForStorage(DownloadManagementAction.RETRY, unknown))
        assertFalse(allowsDownloadActionForStorage(DownloadManagementAction.PAUSE, DownloadExternalAvailability.AVAILABLE))
        assertTrue(allowsDownloadActionForStorage(DownloadManagementAction.RESUME, DownloadExternalAvailability.ABSENT))
        assertTrue(allowsDownloadActionForStorage(DownloadManagementAction.RETRY, DownloadExternalAvailability.ABSENT))
        assertEquals(DownloadManagementStatus.UNAVAILABLE, downloadManagementStatusForStorage(null, 0, unknown, false))
        assertNull(downloadManagementStatusForStorage(Download.STATE_REMOVING, 0, unknown, false))
    }

    @Test
    fun finishDownloadRequiresACompletedUnstoppedAttemptAndKnownAbsentExternalFile() {
        val finish = DownloadManagementAction.FINISH
        assertTrue(isDownloadManagementActionAllowed(finish, Download.STATE_COMPLETED, Download.STOP_REASON_NONE))
        for (state in listOf(Download.STATE_FAILED, Download.STATE_REMOVING, Download.STATE_QUEUED,
            Download.STATE_DOWNLOADING, Download.STATE_RESTARTING, Download.STATE_STOPPED)) {
            assertFalse(isDownloadManagementActionAllowed(finish, state, Download.STOP_REASON_NONE))
        }
        assertFalse(isDownloadManagementActionAllowed(finish, Download.STATE_COMPLETED, 2))
        assertTrue(allowsDownloadActionForStorage(finish, DownloadExternalAvailability.ABSENT))
        assertFalse(allowsDownloadActionForStorage(finish, DownloadExternalAvailability.UNKNOWN))
        assertFalse(allowsDownloadActionForStorage(finish, DownloadExternalAvailability.AVAILABLE))
        val rowWithoutExactRequest = DownloadManagementItem("fixture", "Owned only", DownloadManagementStatus.UNAVAILABLE,
            1, 2, finishMissingRange = true, external = DownloadExternalAvailability.ABSENT)
        assertNull(rowWithoutExactRequest.action())
    }

    @Test
    fun playlistCountsActualReadableOccurrencesIncludingRepeats() {
        val rows = listOf(
            DownloadManagementItem("A", "A", DownloadManagementStatus.READY, 20, 20),
            DownloadManagementItem("B", "B", DownloadManagementStatus.UNAVAILABLE, 20, 20),
            DownloadManagementItem("C", "C", DownloadManagementStatus.ACTIVE, 10, 20),
        )
        assertEquals(2 to 5, playlistDownloadCounts(listOf("A", "B", "A", "C", "unknown"), rows))
        assertEquals(0 to 0, playlistDownloadCounts(emptyList(), rows))
    }
}
