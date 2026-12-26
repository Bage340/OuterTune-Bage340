package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.core.app.ApplicationProvider
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlaybackNetworkWitnessTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun matchingReadRequiresAnExplicitArmForTheSameOccurrenceAndKey() {
        val witness = PlaybackNetworkWitness { 0L }
        assertNull(witness.beginRead("owned", 1))
        witness.start("owned", null)
        assertFalse(witness.snapshot().active)
        witness.start("owned", 1)
        assertNull(witness.beginRead(null, 1))
        assertNull(witness.beginRead("other", 1))
        assertNull(witness.beginRead("owned", 2))
        assertNull(witness.beginRead("owned", null))
        val current = witness.beginRead("owned", 1)
        assertNotNull(current)
        witness.finishRead(current, 0)
        witness.finishRead(current, C.RESULT_END_OF_INPUT)
        witness.finishRead(current, 42)
        assertEquals(42, witness.snapshot().bytes)
    }

    @Test fun stopTransitionRepeatAndRearmRejectLateReads() {
        val witness = PlaybackNetworkWitness { 0L }
        witness.start("owned", 18)
        val old = witness.beginRead("owned", 18)
        witness.stop()
        witness.finishRead(old, 80)
        assertEquals(0, witness.snapshot().bytes)
        witness.start("owned", 18)
        witness.finishRead(old, 80)
        assertEquals(0, witness.snapshot().bytes)
        witness.clear()
        witness.start("owned", 19)
        assertNull(witness.beginRead("owned", 18))
        witness.finishRead(old, 80)
        assertEquals(0, witness.snapshot().bytes)
        witness.finishRead(witness.beginRead("owned", 19), 60)
        assertEquals(60, witness.snapshot().bytes)
        witness.clear()
        assertEquals(PlaybackNetworkWitness.Snapshot(false, 0), witness.snapshot())
    }

    @Test fun timeoutAndLimitBoundCountsWithoutOverflow() {
        var clock = 0L
        val witness = PlaybackNetworkWitness { clock }
        witness.start("owned", 1)
        val ticket = witness.beginRead("owned", 1)
        clock = 15_000
        witness.finishRead(ticket, 4)
        assertEquals(PlaybackNetworkWitness.Snapshot(false, 0), witness.snapshot())
        witness.start("owned", 1)
        witness.finishRead(witness.beginRead("owned", 1), Int.MAX_VALUE)
        assertEquals(PlaybackNetworkWitness.Snapshot(false, 8 * 1024 * 1024), witness.snapshot())
    }

    @Test fun realOkHttpRedirectHeaderAndIgnoredRangeOpenDoNotCountDiscardedBytes() {
        val hits = AtomicInteger()
        val body = ByteArray(64) { it.toByte() }
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 5_000 }
        val serverError = AtomicReference<Throwable?>()
        val serving = thread(isDaemon = true, name = "owned-playback-witness-loopback") {
            try {
                repeat(2) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5_000
                        val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        val path = input.readLine().split(" ")[1]
                        var endOfHeaders = false
                        repeat(48) {
                            if (!endOfHeaders) endOfHeaders = input.readLine() == ""
                        }
                        check(endOfHeaders)
                        hits.incrementAndGet()
                        val response = socket.getOutputStream()
                        val headers = when (path) {
                            "/redirect" -> "HTTP/1.1 302 Found\r\nLocation: /audio\r\nContent-Length: 0\r\n"
                            // Ignore Range: open() really reads/discards bytes 0..15.
                            "/audio" -> "HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\n" +
                                "X-Fixture-Header: not audio\r\nContent-Length: 64\r\n"
                            else -> error("Invalid owned test request")
                        }
                        response.write((headers + "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                        if (path == "/audio") response.write(body)
                        response.flush()
                    }
                }
            } catch (error: Throwable) {
                serverError.set(error)
            }
        }
        val witness = PlaybackNetworkWitness { 0L }
        val http = OkHttpDataSource.Factory(
            OkHttpClient.Builder().proxy(Proxy.NO_PROXY).callTimeout(5L, TimeUnit.SECONDS).build()
        )
        val source = PlaybackWitnessHttpSource(http.createDataSource(), 7, witness)
        try {
            witness.start("owned", 7)
            val spec = DataSpec.Builder().setKey("owned")
                .setUri("http://127.0.0.1:${server.localPort}/redirect").setPosition(16).setLength(8).build()
            assertEquals(8L, source.open(spec))
            assertEquals(2, hits.get())
            assertEquals(0, witness.snapshot().bytes)
            val sample = ByteArray(8)
            assertEquals(sample.size, source.read(sample, 0, sample.size))
            assertArrayEquals(body.copyOfRange(16, 24), sample)
            assertEquals(8, witness.snapshot().bytes)
            assertEquals(C.RESULT_END_OF_INPUT, source.read(sample, 0, sample.size))
            assertEquals(8, witness.snapshot().bytes)
        } finally {
            source.close()
            server.close()
            serving.join(6_000)
        }
        assertFalse(serving.isAlive)
        assertNull(serverError.get())
    }

    @Test fun actualPlaybackCacheAndPhysicalFileSourcesDoNotTouchHttpOrProveNetwork() {
        val caches = listOf(
            SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor()),
            SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor()),
        )
        val context = ApplicationProvider.getApplicationContext<Application>()
        val witness = PlaybackNetworkWitness { 0L }
        // DefaultDataSource eagerly constructs the upstream; only an actual HTTP
        // request is forbidden. Use the same witness wrapper as playback.
        val http = OkHttpDataSource.Factory(OkHttpClient.Builder().proxy(Proxy.NO_PROXY).addInterceptor {
            error("Neither physical files nor either cache may open HTTP")
        }.build())
        val route = playbackCacheDataSourceFactory(
            caches[0], caches[1],
            DefaultDataSource.Factory(context, DataSource.Factory {
                PlaybackWitnessHttpSource(http.createDataSource(), 12, witness)
            }),
            streamResolver = { error("No stream resolution for cache hit or physical file") },
        )
        val bytes = byteArrayOf(21, 22, 23)
        try {
            for ((index, cache) in caches.withIndex()) {
                val key = "owned-$index"
                writeCachedBytes(cache, key, 0, bytes)
                witness.start(key, 12)
                val spec = DataSpec.Builder().setUri("http://127.0.0.1/never")
                    .setKey(key).setLength(bytes.size.toLong()).build()
                assertSource(route.createDataSource(), spec, bytes)
                assertEquals(0, witness.snapshot().bytes)
            }
            val file = temporaryFolder.newFile().also { it.writeBytes(bytes) }
            witness.start("owned-local", 12)
            val spec = DataSpec.Builder().setUri(Uri.fromFile(file)).setKey("owned-local").build()
            assertSource(route.createDataSource(), spec, bytes)
            assertEquals(0, witness.snapshot().bytes)
        } finally { caches.forEach(SimpleCache::release) }
    }

    private fun assertSource(source: DataSource, spec: DataSpec, expected: ByteArray) {
        try {
            source.open(spec)
            val sample = ByteArray(expected.size)
            var cursor = 0
            while (cursor < sample.size) {
                val n = source.read(sample, cursor, sample.size - cursor)
                assertTrue(n > 0)
                cursor += n
            }
            assertArrayEquals(expected, sample)
        } finally { source.close() }
    }
}