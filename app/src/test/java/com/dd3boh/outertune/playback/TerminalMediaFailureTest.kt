package com.dd3boh.outertune.playback

import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import com.dd3boh.outertune.utils.YTPlayerUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TerminalMediaFailureTest {
    @Test
    fun knownWrappedTimeoutAndConnectionAreDifferent() {
        assertEquals(MediaSourceFailure.TIMEOUT, terminalMediaSourceFailure(IOException("wrapped", SocketTimeoutException())))
        assertEquals(MediaSourceFailure.CONNECTION, terminalMediaSourceFailure(IOException("wrapped", UnknownHostException())))
    }

    @Test
    fun restrictedIsConfirmedOnlyByTheExistingTypedCode() {
        assertEquals(MediaSourceFailure.RESTRICTED,
            terminalMediaSourceFailure(IOException("wrapper", PlaybackException("test", null, YTPlayerUtils.ACCESS_RESTRICTED))))
        assertNull(terminalMediaSourceFailure(IOException("test restricted timeout remote no network")))
    }

    @Test
    fun noConfirmedStreamRequiresTheResolverTypeNotAGenericRemoteError() {
        assertEquals(MediaSourceFailure.NO_CONFIRMED_STREAM, terminalMediaSourceFailure(IOException("result", NoConfirmedAudioStream("test"))))
        assertNull(terminalMediaSourceFailure(PlaybackException("No validated stream", null, PlaybackException.ERROR_CODE_REMOTE_ERROR)))
        assertNull(terminalMediaSourceFailure(IOException("read cancelled", CancellationException("test"))))
    }

    @Test
    fun queuedRetryAndSubsequentUnknownOutcomeClearTheOldFailure() {
        val tracker = DownloadTerminalFailures()
        val failed = attempt()
        assertEquals(MediaSourceFailure.TIMEOUT, tracker.observe(failed, SocketTimeoutException()))
        assertEquals(MediaSourceFailure.TIMEOUT, tracker.get(failed))
        val active = attempt(state = Download.STATE_QUEUED, update = 30)
        tracker.observe(active, null)
        assertNull(tracker.get(active))
        assertNull(tracker.get(failed))
        val unknown = attempt(update = 40)
        tracker.observe(unknown, IOException("test unknown"))
        assertNull(tracker.get(unknown))
    }

    @Test
    fun witnessMustMatchRequestAndBothTimesEvenWhenTheMediaIdIsEqual() {
        val tracker = DownloadTerminalFailures()
        val failed = attempt()
        tracker.observe(failed, SocketTimeoutException())
        assertNull(tracker.get(attempt(starter = 11)))
        assertNull(tracker.get(attempt(update = 21)))
        assertNull(tracker.get(attempt(uriPath = "different")))
        assertNull(tracker.get(attempt(state = Download.STATE_COMPLETED)))
        assertEquals(MediaSourceFailure.TIMEOUT, tracker.get(attempt()))
        tracker.forget(failed.request.id)
        assertNull(tracker.get(failed))
    }

    @Test
    fun boundedWitnessStoreKeepsRecentDistinctFailuresOnly() {
        val tracker = DownloadTerminalFailures(capacity = 2)
        listOf("one", "two", "three").forEach { tracker.observe(attempt(id = it), SocketTimeoutException()) }
        assertNull(tracker.get(attempt(id = "one")))
        assertEquals(MediaSourceFailure.TIMEOUT, tracker.get(attempt(id = "two")))
        assertEquals(MediaSourceFailure.TIMEOUT, tracker.get(attempt(id = "three")))
        tracker.observe(attempt(id = "three"), null)
        assertNull(tracker.get(attempt(id = "three")))
    }

    @Test
    fun typedStorageFullKeepsExactFailedAttemptAndDoesNotInferFromText() {
        val full = IOException("synthetic private marker", ErrnoException("write", OsConstants.ENOSPC))
        assertEquals("STORAGE_FULL", terminalMediaSourceFailure(full)?.name)
        assertNull(terminalMediaSourceFailure(IOException("No space left on device")))
        assertNull(terminalMediaSourceFailure(IOException("unrelated errno", ErrnoException("write", OsConstants.EACCES))))
        val tracker = DownloadTerminalFailures()
        val failed = attempt()
        assertEquals("STORAGE_FULL", tracker.observe(failed, full)?.name)
        assertEquals("STORAGE_FULL", tracker.get(failed)?.name)
        assertNull(tracker.get(attempt(update = 21)))
        tracker.observe(attempt(state = Download.STATE_QUEUED, update = 30), null)
        assertNull(tracker.get(failed))
    }

    private fun attempt(
        state: Int = Download.STATE_FAILED,
        id: String = "fixture",
        uriPath: String = "original",
        starter: Long = 10,
        update: Long = 20,
    ) = Download(
        DownloadRequest.Builder(id, Uri.parse("https://fixture.invalid/$uriPath")).build(),
        state, starter, update, -1, Download.STOP_REASON_NONE,
        if (state == Download.STATE_FAILED) Download.FAILURE_REASON_UNKNOWN else Download.FAILURE_REASON_NONE,
    )
}
