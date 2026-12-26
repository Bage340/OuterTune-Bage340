package com.dd3boh.outertune.ui.menu

import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class SongDownloadActionTest {
    @Test
    fun completedMarkerNeedsActualAvailableAudio() = runBlocking {
        assertEquals(SongDownloadAction.DOWNLOADED,
            resolveSongDownloadAction(Download.STATE_COMPLETED) { true })
        assertEquals(SongDownloadAction.DOWNLOAD,
            resolveSongDownloadAction(Download.STATE_COMPLETED) { false })
    }

    @Test
    fun missingMarkerDoesNotHideActualCompletedAudio() = runBlocking {
        assertEquals(SongDownloadAction.DOWNLOADED,
            resolveSongDownloadAction(Download.STATE_STOPPED) { true })
        assertEquals(SongDownloadAction.DOWNLOAD,
            resolveSongDownloadAction(Download.STATE_STOPPED) { false })
        assertEquals(SongDownloadAction.DOWNLOAD,
            resolveSongDownloadAction(null) { false })
        assertEquals(SongDownloadAction.DOWNLOADED,
            resolveSongDownloadAction(null) { true })
    }

    @Test
    fun activeAndQueuedKeepCancelWithoutWaitingForFileValidation() = runBlocking {
        for (state in listOf(Download.STATE_DOWNLOADING, Download.STATE_QUEUED, Download.STATE_RESTARTING)) {
            assertEquals(SongDownloadAction.ACTIVE,
                resolveSongDownloadAction(state) { error("No file IO for active work") })
        }
    }

    @Test
    fun unreadableAudioIsNotPresentedAsDownloaded() = runBlocking {
        assertEquals(SongDownloadAction.DOWNLOAD,
            resolveSongDownloadAction(Download.STATE_COMPLETED) { throw IOException("Unreadable") })
    }

    @Test
    fun cancellationIsNotTurnedIntoEnabledDownloadAction() {
        assertThrows(CancellationException::class.java) {
            runBlocking { resolveSongDownloadAction(Download.STATE_COMPLETED) { throw CancellationException("Dismissed") } }
        }
    }
}
