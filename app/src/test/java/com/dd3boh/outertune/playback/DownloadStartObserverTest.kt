package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadStartObserverTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private lateinit var provider: StandaloneDatabaseProvider
    private lateinit var cache: SimpleCache
    private lateinit var manager: DownloadManager
    private lateinit var observer: DownloadStartObserver
    private val started = mutableListOf<String>()
    private val upstream = DataSource.Factory { ByteArrayDataSource(byteArrayOf(1, 2)) }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        provider = StandaloneDatabaseProvider(context)
        cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor(), provider)
        manager = DownloadManager(context, provider, cache, upstream, Runnable::run)
        observer = DownloadStartObserver { started.add(it) }
    }

    @After
    fun tearDown() {
        try {
            if (::manager.isInitialized) manager.release()
        } finally {
            try {
                if (::cache.isInitialized) cache.release()
            } finally {
                if (::provider.isInitialized) provider.close()
            }
        }
    }

    @Test
    fun stateAndOpenDoNotStartLyricsUntilPositiveBytesAreDeliveredOnOwnerLooper() {
        val request = request()
        update(request, Download.STATE_QUEUED)
        update(request, Download.STATE_DOWNLOADING)
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
        val source = observer.upstreamFactory(request, upstream).createDataSource()
        try {
            source.open(spec(request))
            assertTrue(started.isEmpty())
            assertEquals(0, source.read(ByteArray(2), 0, 0))
            ShadowLooper.idleMainLooper()
            assertTrue(started.isEmpty())
            assertEquals(2, source.read(ByteArray(2), 0, 2))
            assertTrue(started.isEmpty())
            ShadowLooper.idleMainLooper()
            assertEquals(listOf(request.id), started)
            assertEquals(C.RESULT_END_OF_INPUT, source.read(ByteArray(2), 0, 2))
            ShadowLooper.idleMainLooper()
            assertEquals(listOf(request.id), started)
        } finally {
            source.close()
        }
    }

    @Test
    fun queuedStoppedAndResumedTasksRetainOneAttemptForTheirWork() {
        val request = request()
        update(request, Download.STATE_DOWNLOADING)
        read(request)
        ShadowLooper.idleMainLooper()
        for (state in listOf(Download.STATE_QUEUED, Download.STATE_DOWNLOADING,
            Download.STATE_STOPPED, Download.STATE_DOWNLOADING)) {
            update(request, state)
            if (state == Download.STATE_DOWNLOADING) read(request)
        }
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(request.id), started)
    }

    @Test
    fun activeRequestMergeKeepsAttemptButRejectsOldRequestBytes() {
        val original = request()
        val replacement = request()
        assertNotSame(original, replacement)
        assertEquals(original, replacement)
        update(original, Download.STATE_DOWNLOADING)
        update(replacement, Download.STATE_QUEUED)
        update(replacement, Download.STATE_DOWNLOADING)
        read(original)
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
        read(replacement)
        ShadowLooper.idleMainLooper()
        update(original, Download.STATE_QUEUED)
        update(original, Download.STATE_DOWNLOADING)
        read(original)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(original.id), started)
    }

    @Test
    fun terminalReaddAtSameMillisecondIsNewWorkAndIgnoresLateOldBytes() {
        val original = request()
        val replacement = request()
        update(original, Download.STATE_DOWNLOADING)
        read(original)
        update(original, Download.STATE_COMPLETED)
        update(replacement, Download.STATE_DOWNLOADING)
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
        read(replacement)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(replacement.id), started)
        update(replacement, Download.STATE_COMPLETED)
        update(original, Download.STATE_DOWNLOADING)
        read(original)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(original.id, original.id), started)
    }

    @Test
    fun pendingPositiveReadSurvivesMergeWithinTheSameWorkWithoutANewRead() {
        val original = request()
        update(original, Download.STATE_DOWNLOADING)
        read(original)
        val replacement = request()
        update(replacement, Download.STATE_QUEUED)
        update(replacement, Download.STATE_DOWNLOADING)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(original.id), started)
    }

    @Test
    fun pendingOldReadCannotStartReaddedWorkEvenIfRequestObjectIsReused() {
        val request = request()
        update(request, Download.STATE_DOWNLOADING)
        read(request)
        update(request, Download.STATE_COMPLETED)
        update(request, Download.STATE_DOWNLOADING)
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
        read(request)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(request.id), started)
    }

    @Test
    fun failureRemovalAndRestartingForgetPreviousWork() {
        val request = request()
        for (state in listOf(Download.STATE_FAILED, Download.STATE_REMOVING, Download.STATE_RESTARTING)) {
            update(request, Download.STATE_DOWNLOADING)
            read(request)
            ShadowLooper.idleMainLooper()
            update(request, state)
        }
        update(request, Download.STATE_DOWNLOADING)
        read(request)
        ShadowLooper.idleMainLooper()
        observer.onDownloadRemoved(manager, download(request, Download.STATE_REMOVING))
        update(request, Download.STATE_DOWNLOADING)
        read(request)
        ShadowLooper.idleMainLooper()
        assertEquals(List(5) { request.id }, started)
    }

    @Test
    fun zeroEofAndReadFailureDoNotStartAnAttempt() {
        val request = request()
        update(request, Download.STATE_DOWNLOADING)
        for (count in listOf(0, C.RESULT_END_OF_INPUT)) {
            val factory = DataSource.Factory {
                object : DataSource by upstream.createDataSource() {
                    override fun read(buffer: ByteArray, offset: Int, length: Int) = count
                }
            }
            read(request, factory)
        }
        val failure = IOException("Fixture read failed")
        val factory = DataSource.Factory {
            object : DataSource by upstream.createDataSource() {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int = throw failure
            }
        }
        assertEquals(failure, assertThrows(IOException::class.java) { read(request, factory) })
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
    }

    @Test
    fun failedOpenDoesNotStartAnAttempt() {
        val request = request()
        update(request, Download.STATE_DOWNLOADING)
        val factory = DataSource.Factory {
            object : DataSource by upstream.createDataSource() {
                override fun open(dataSpec: DataSpec): Long = throw IOException("Fixture open failed")
            }
        }
        assertThrows(IOException::class.java) { read(request, factory) }
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
    }

    @Test
    fun unseenOrRemovedWorkCannotStartLyrics() {
        val request = request()
        read(request)
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
        update(request, Download.STATE_DOWNLOADING)
        observer.onDownloadRemoved(manager, download(request, Download.STATE_REMOVING))
        read(request)
        ShadowLooper.idleMainLooper()
        assertTrue(started.isEmpty())
    }

    private fun read(request: DownloadRequest, factory: DataSource.Factory = upstream) {
        val source = observer.upstreamFactory(request, factory).createDataSource()
        try {
            source.open(spec(request))
            source.read(ByteArray(2), 0, 2)
        } finally {
            source.close()
        }
    }

    private fun request() = DownloadRequest.Builder("owned", Uri.parse("https://fixture.invalid/audio.mka"))
        .setCustomCacheKey("owned").build()

    private fun spec(request: DownloadRequest) = DataSpec.Builder().setUri(request.uri).setKey(request.id).build()

    private fun update(request: DownloadRequest, state: Int) = observer.onDownloadChanged(manager, download(request, state), null)

    private fun download(request: DownloadRequest, state: Int) = Download(request, state, 7, 7,
        C.LENGTH_UNSET.toLong(), if (state == Download.STATE_STOPPED) 1 else Download.STOP_REASON_NONE,
        if (state == Download.STATE_FAILED) Download.FAILURE_REASON_UNKNOWN else Download.FAILURE_REASON_NONE)
}
