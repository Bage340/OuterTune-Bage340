package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadStartCacheIntegrationTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val audio = ByteArray(65_537) { index -> (index * 37).toByte() }
    private val request = DownloadRequest.Builder("owned", Uri.parse("https://fixture.invalid/audio.mka"))
        .setCustomCacheKey("owned").build()
    private val upstream = DataSource.Factory { ByteArrayDataSource(audio) }

    @Test
    fun playerCacheHitStartsLyricsWhenCopiedIntoDownloadCacheWithoutOpeningNetwork() = fixture(true, false)

    @Test
    fun completeDownloadCacheDoesNotStartLyricsOrOpenUpstream() = fixture(false, true)

    @Test
    fun realManagerDeliversFastFirstBytesBeforeItsTerminalCleanup() = fixture(false, false)

    @Test
    fun activeMergeFinishingFromCompleteCacheStillNotifiesTheOriginalPositiveRead() = fixture(false, false, mergeDuringRead = true)

    private fun fixture(seedPlayer: Boolean, seedDownload: Boolean, mergeDuringRead: Boolean = false) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val provider = StandaloneDatabaseProvider(context)
        var playerForCleanup: SimpleCache? = null
        var downloadForCleanup: SimpleCache? = null
        var managerForCleanup: DownloadManager? = null
        val enteredRead = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        try {
            val playerCache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor(), provider)
            playerForCleanup = playerCache
            val downloadCache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor(), provider)
            downloadForCleanup = downloadCache
            for (cache in listOfNotNull(playerCache.takeIf { seedPlayer }, downloadCache.takeIf { seedDownload })) {
                val source = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream).createDataSource()
                CacheWriter(source, DataSpec.Builder().setUri(request.uri).setKey(request.id).build(), null, null).cache()
            }
            val networkOpens = AtomicInteger()
            val network = DataSource.Factory {
                val source = upstream.createDataSource()
                object : DataSource by source {
                    private var held = false

                    override fun open(dataSpec: DataSpec): Long {
                        networkOpens.incrementAndGet()
                        check(!seedPlayer && !seedDownload)
                        return source.open(dataSpec)
                    }

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        val count = source.read(buffer, offset, length)
                        if (mergeDuringRead && count > 0 && !held) {
                            held = true
                            enteredRead.countDown()
                            try {
                                check(releaseRead.await(15, TimeUnit.SECONDS))
                            } catch (cancelled: InterruptedException) {
                                check(releaseRead.await(15, TimeUnit.SECONDS))
                            }
                        }
                        return count
                    }
                }
            }
            val inner = CacheDataSource.Factory().setCache(playerCache).setUpstreamDataSourceFactory(network)
            val starts = mutableListOf<String>()
            val observer = DownloadStartObserver { starts.add(it) }
            val index = DefaultDownloadIndex(provider)
            val manager = DownloadManager(context, index, downloadStartFactory(downloadCache, inner, observer))
            managerForCleanup = manager
            manager.addListener(observer)
            manager.requirements = Requirements(0)
            manager.resumeDownloads()
            manager.addDownload(request)
            if (mergeDuringRead) {
                await { enteredRead.count == 0L }
                manager.addDownload(DownloadRequest.Builder(request.id, request.uri)
                    .setCustomCacheKey(request.id).setData(byteArrayOf(2)).build())
                await { manager.currentDownloads.any { it.state == Download.STATE_QUEUED && it.request.data.contentEquals(byteArrayOf(2)) } }
                releaseRead.countDown()
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (index.getDownload(request.id)?.state != Download.STATE_COMPLETED && System.nanoTime() < deadline) {
                ShadowLooper.idleMainLooper()
                Thread.sleep(5)
            }
            ShadowLooper.idleMainLooper()
            assertEquals(Download.STATE_COMPLETED, index.getDownload(request.id)?.state)
            assertTrue(hasCompleteDownloadCache(downloadCache, index.getDownload(request.id)!!))
            assertEquals(if (seedDownload) emptyList<String>() else listOf(request.id), starts)
            assertEquals(if (seedPlayer || seedDownload) 0 else 1, networkOpens.get())
        } finally {
            releaseRead.countDown()
            try {
                managerForCleanup?.release()
            } finally {
                try {
                    downloadForCleanup?.release()
                } finally {
                    try {
                        playerForCleanup?.release()
                    } finally {
                        provider.close()
                    }
                }
            }
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            if (condition()) return
            Thread.sleep(5)
        }
        throw AssertionError("Owned merge transition exceeded its bound")
    }
}
