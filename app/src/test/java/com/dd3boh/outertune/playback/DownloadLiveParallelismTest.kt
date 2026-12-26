package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayOutputStream
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadLiveParallelismTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun activeLimitChangesRetainPartialCacheAndResumeWithoutDuplicateTransfers() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val provider = StandaloneDatabaseProvider(context)
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor(), provider)
        val upstream = GatedSourceFactory()
        val index = DefaultDownloadIndex(provider)
        val resolver = ResolvingDataSource.Factory(upstream) { spec ->
            spec.withResolvedDownloadStream(CachedStreamUrl(
                spec.key!!, spec.uri.toString(), Long.MAX_VALUE, "fixture", emptyMap(), upstream.representation,
            ))
        }
        val starts = mutableListOf<String>()
        val observer = DownloadStartObserver { starts.add(it) }
        val manager = DownloadManager(context, index, downloadStartFactory(cache, resolver, observer))
        manager.addListener(observer)
        try {
            manager.requirements = Requirements(0)
            manager.maxParallelDownloads = 1
            manager.resumeDownloads()
            for (id in listOf("first", "second", "third", "fourth")) {
                pinStreamRepresentation(id, listOf(cache), upstream.representation)
                manager.addDownload(DownloadRequest.Builder(id, Uri.parse("https://fixture.invalid/$id.mka"))
                    .setMimeType("audio/webm").setCustomCacheKey(id).build())
            }
            await { upstream.blocked.size == 1 }
            assertEquals(setOf("first"), upstream.blocked.toSet())

            manager.maxParallelDownloads = 3
            await { upstream.blocked.size == 3 }
            assertEquals(setOf("first", "second", "third"), upstream.blocked.toSet())

            manager.maxParallelDownloads = 1
            await {
                upstream.blocked.toSet() == setOf("first") &&
                    cache.getCachedBytes("second", 0, upstream.audio.size.toLong()) == 16_384L &&
                    cache.getCachedBytes("third", 0, upstream.audio.size.toLong()) == 16_384L
            }
            assertEquals(16_384L, cache.getCachedBytes("second", 0, upstream.audio.size.toLong()))
            assertEquals(16_384L, cache.getCachedBytes("third", 0, upstream.audio.size.toLong()))

            manager.maxParallelDownloads = 2
            await { upstream.blocked.size == 2 }
            assertEquals(16_384L, upstream.resumedAt["second"])
            manager.maxParallelDownloads = 3
            await { upstream.blocked.size == 3 }
            assertEquals(16_384L, upstream.resumedAt["third"])
            assertFalse("One media id must never have overlapping transfers", upstream.duplicate.get())

            manager.setStopReason("second", 1)
            await {
                upstream.blocked.toSet() == setOf("first", "third", "fourth") &&
                    cache.getCachedBytes("second", 0, upstream.audio.size.toLong()) == 32_768L
            }
            assertEquals(Download.STATE_STOPPED, index.getDownload("second")!!.state)
            manager.setStopReason("second", Download.STOP_REASON_NONE)

            upstream.finish.countDown()
            await { listOf("first", "second", "third", "fourth").all { index.getDownload(it)?.state == Download.STATE_COMPLETED } }
            assertTrue(upstream.blocked.isEmpty())
            assertFalse(upstream.duplicate.get())
            assertEquals(32_768L, upstream.resumedAt["second"])
            index.getDownloads().use { assertEquals(4, it.count) }
            assertEquals(listOf("first", "fourth", "second", "third"), starts.sorted())
            for (id in listOf("first", "second", "third", "fourth")) {
                assertTrue(hasCompleteDownloadCache(cache, index.getDownload(id)!!))
                val source = CacheDataSource.Factory().setCache(cache).createDataSource()
                val actual = ByteArrayOutputStream()
                try {
                    source.open(DataSpec.Builder().setUri("https://fixture.invalid/$id.mka").setKey(id).build())
                    val buffer = ByteArray(4_096)
                    while (true) {
                        val count = source.read(buffer, 0, buffer.size)
                        if (count == C.RESULT_END_OF_INPUT) break
                        actual.write(buffer, 0, count)
                    }
                } finally {
                    source.close()
                }
                assertArrayEquals(upstream.audio, actual.toByteArray())
            }
        } finally {
            upstream.finish.countDown()
            manager.release()
            cache.release()
            provider.close()
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            if (condition()) return
            Thread.sleep(5)
        }
        fail("Download transition did not finish within its bound")
    }

    private class GatedSourceFactory : DataSource.Factory {
        val audio = ByteArray(65_537) { index -> (index * 37).toByte() }
        val representation = CachedStreamRepresentation(251, "audio/webm", audio.size.toLong())
        val blocked = ConcurrentHashMap.newKeySet<String>()
        val active = ConcurrentHashMap.newKeySet<String>()
        val resumedAt = ConcurrentHashMap<String, Long>()
        val duplicate = AtomicBoolean()
        val finish = CountDownLatch(1)

        override fun createDataSource(): DataSource = object : DataSource {
            private lateinit var request: DataSpec
            private var position = 0
            private var start = 0

            override fun addTransferListener(transferListener: TransferListener) = Unit

            override fun open(dataSpec: DataSpec): Long {
                request = dataSpec
                if (!active.add(request.key!!)) duplicate.set(true)
                start = dataSpec.position.toInt()
                position = start
                if (start > 0) resumedAt[request.key!!] = start.toLong()
                return (audio.size - position).toLong()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                if (position == audio.size) return C.RESULT_END_OF_INPUT
                if (position > start && finish.count > 0) {
                    blocked.add(request.key!!)
                    try {
                        finish.await()
                    } catch (error: InterruptedException) {
                        throw InterruptedIOException("Fixture transfer cancelled").apply { initCause(error) }
                    }
                }
                val count = minOf(length, 16_384, audio.size - position)
                audio.copyInto(buffer, offset, position, position + count)
                position += count
                return count
            }

            override fun getUri(): Uri = request.uri

            override fun close() {
                if (::request.isInitialized) {
                    blocked.remove(request.key!!)
                    active.remove(request.key!!)
                }
            }
        }
    }
}
