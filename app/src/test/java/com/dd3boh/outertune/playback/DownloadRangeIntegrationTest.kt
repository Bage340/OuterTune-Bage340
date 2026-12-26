package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.playback.downloadManager.DownloadDirectoryManagerOt
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadRangeIntegrationTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val audio = ByteArray(65_537) { index -> (index * 37).toByte() }
    private val spec = DataSpec.Builder().setUri("https://fixture.invalid/audio").setKey("song").build()

    @Test fun coldKnownLengthUsesFiniteRangeAndCachesExactContent() = fixture { caches, server ->
        caches.download()
        assertEquals("bytes=0-65536", server.ranges.single())
        caches.assertComplete()
    }

    @Test fun ignoredRange200StillCachesExactContent() = fixture(Mode.IGNORE_RANGE) { caches, server ->
        caches.download()
        assertEquals("bytes=0-65536", server.ranges.single())
        caches.assertComplete()
    }

    @Test fun resumeReusesPrefixAndSkipsAnIgnoredRange200Prefix() = fixture(Mode.IGNORE_RANGE) { caches, server ->
        caches.seed(caches.downloadCache, 0, 17_000)
        caches.download()
        assertEquals("bytes=17000-65536", server.ranges.single())
        caches.assertComplete()
    }

    @Test fun finiteHolesAcrossBothCachesPreserveAllBytes() = fixture { caches, server ->
        caches.seed(caches.downloadCache, 0, 7_000)
        caches.seed(caches.downloadCache, 23_000, audio.size)
        caches.seed(caches.playerCache, 11_000, 15_000)
        caches.download()
        assertEquals(listOf("bytes=7000-10999", "bytes=15000-22999"), server.ranges)
        caches.assertComplete()
    }

    @Test fun honestShort206CannotFinishOrPublishTruncatedAudio() = fixture(Mode.SHORT) { caches, _ ->
        assertThrows(IOException::class.java) { caches.download() }
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
    }

    @Test fun declaredFullLengthWithTruncatedBodyCannotFinish() = fixture(Mode.TRUNCATED) { caches, _ ->
        assertThrows(IOException::class.java) { caches.download() }
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
    }

    @Test fun wrongContentRangeStartIsRejected() = fixture(Mode.WRONG_START) { caches, _ ->
        assertThrows(IOException::class.java) { caches.download() }
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
    }

    @Test fun pinnedLengthPreventsShortenedIndexFromBecomingReady() = fixture { caches, _ ->
        caches.seed(caches.downloadCache, 0, 5_000)
        caches.downloadCache.applyContentMetadataMutations("song", ContentMetadataMutations().set("exo_len", 5_000L))
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed(5_000)))
        val destination = temporaryFolder.newFolder()
        val storage = DownloadDirectoryManagerOt(ApplicationProvider.getApplicationContext<Application>(), Uri.EMPTY, emptyList())
        storage.mainDir = DocumentFile.fromFile(destination)
        storage.allDirs = listOf(requireNotNull(storage.mainDir))
        assertEquals(DownloadCacheCopyOutcome.INCOMPLETE_OR_STALE,
            copyCachedDownload(caches.downloadCache, caches.completed(5_000), storage, requireNotNull(storage.mainDir).uri, "Track"))
        assertTrue(destination.listFiles()!!.isEmpty())
        assertEquals(5_000L, caches.downloadCache.getCachedBytes("song", 0, audio.size.toLong()))
    }

    @Test fun unknownFormatLengthRemainsOpenEndedAndReadsToActualEof() = fixture(knownLength = false) { caches, server ->
        caches.download()
        assertNull(server.ranges.single())
        caches.assertComplete()
    }

    @Test fun finiteRequestAndHeadersArePreservedForAnInteriorHole() {
        val original = spec.buildUpon().setPosition(12).setLength(30).setHttpRequestHeaders(mapOf("X-Fixture" to "kept")).build()
        val resolved = original.withResolvedDownloadStream(stream("https://fixture.invalid/resolved", true))
        assertEquals(12L, resolved.position)
        assertEquals(30L, resolved.length)
        assertEquals("kept", resolved.httpRequestHeaders["X-Fixture"])
        assertEquals("song", resolved.key)
        assertEquals(C.LENGTH_UNSET.toLong(), spec.withResolvedStream(stream("https://fixture.invalid/playback", true)).length)
    }

    @Test fun cancellationRetainsPartialBytesAndResumeCompletesExactly() {
        for (readBlockSize in listOf(null, 3_000)) fixture { caches, server ->
            assertThrows(InterruptedIOException::class.java) { caches.download(cancelAfterBytes = 16_384, readBlockSize = readBlockSize) }
            assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
            val retained = caches.downloadCache.getCachedBytes("song", 0, audio.size.toLong())
            assertTrue("Cancellation must retain a nonempty partial prefix", retained >= 16_384 && retained < audio.size)
            caches.download()
            assertEquals(listOf("bytes=0-65536", "bytes=$retained-65536"), server.ranges)
            caches.assertComplete()
        }
    }

    @Test fun truncatedBodyCanResumeWithoutCorruptionOrClearingCaches() = fixture(Mode.TRUNCATED) { caches, server ->
        assertThrows(IOException::class.java) { caches.download() }
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
        server.mode = Mode.NORMAL
        caches.download()
        caches.assertComplete()
    }

    @Test fun rejected403RetainsPrefixAndRetryResumesTheSameRepresentation() = fixture(Mode.FORBIDDEN) { caches, server ->
        caches.seed(caches.downloadCache, 0, 17_000)
        val failure = assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) { caches.download() }
        assertEquals(403, failure.responseCode)
        assertEquals(listOf("bytes=17000-65536", "bytes=17000-65536"), server.ranges)
        assertEquals(17_000L, caches.downloadCache.getCachedBytes("song", 0, audio.size.toLong()))
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
        server.mode = Mode.NORMAL
        caches.download()
        assertEquals(List(3) { "bytes=17000-65536" }, server.ranges)
        caches.assertComplete()
    }

    @Test fun unknownHttpAndFormatLengthCompleteOnlyAfterActualEof() = fixture(Mode.UNKNOWN_LENGTH, knownLength = false) { caches, server ->
        caches.download()
        assertNull(server.ranges.single())
        caches.assertComplete()
    }

    @Test fun boundedRequestNeverExtendsBeyondThePinnedRepresentation() {
        val stream = stream("https://fixture.invalid/audio", true)
        val resolved = spec.buildUpon().setPosition(audio.size - 10L).setLength(100).build().withResolvedDownloadStream(stream)
        assertEquals(10L, resolved.length)
        assertEquals(C.LENGTH_UNSET.toLong(), spec.buildUpon().setPosition(audio.size.toLong()).build().withResolvedDownloadStream(stream).length)
        assertThrows(IOException::class.java) { spec.buildUpon().setPosition(audio.size + 1L).build().withResolvedDownloadStream(stream) }
    }

    @Test fun responseTotalMustMatchPinnedLengthEvenWhenRequestedBytesMatch() = fixture(Mode.WRONG_TOTAL) { caches, _ ->
        assertThrows(IOException::class.java) { caches.download() }
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
    }

    @Test fun unknownFormatCannotTreatPartial206AsTheWholeResource() = fixture(Mode.SHORT_UNBOUNDED, knownLength = false) { caches, _ ->
        assertThrows(IOException::class.java) { caches.download() }
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed(5_000)))
    }

    @Test fun chunkedOrCloseDelimited206StillEnforcesTheRequestedBodyLength() = fixture(Mode.EOF_WITHOUT_LENGTH) { caches, _ ->
        assertThrows(IOException::class.java) { caches.download() }
        assertFalse(hasCompleteDownloadCache(caches.downloadCache, caches.completed()))
    }

    @Test fun legacyHolesLearnStandardLengthInsideResolverWithoutAnEofRequest() = fixture(latePin = true) { caches, server ->
        caches.seed(caches.downloadCache, 0, 7_000)
        caches.seed(caches.downloadCache, 23_000, audio.size)
        caches.seed(caches.playerCache, 11_000, 15_000)
        caches.download()
        assertEquals(listOf("bytes=7000-10999", "bytes=15000-22999"), server.ranges)
        caches.assertComplete()
    }

    private fun stream(url: String, knownLength: Boolean) = CachedStreamUrl(
        "song", url, Long.MAX_VALUE, "fixture", emptyMap(),
        CachedStreamRepresentation(251, "audio/webm", audio.size.toLong().takeIf { knownLength }),
    )

    private fun fixture(mode: Mode = Mode.NORMAL, knownLength: Boolean = true, latePin: Boolean = false, block: (Caches, Server) -> Unit) {
        Server(mode).use { server ->
            val player = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
            val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
            try {
                pinStreamRepresentation("song", listOf(player, downloads), stream(server.url, knownLength).representation!!, recordContentLength = !latePin)
                block(Caches(player, downloads, server, knownLength), server)
            } finally {
                downloads.release()
                player.release()
            }
        }
    }

    private inner class Caches(val playerCache: SimpleCache, val downloadCache: SimpleCache, val server: Server, val knownLength: Boolean) {
        fun seed(cache: SimpleCache, start: Int, end: Int) = writeCachedBytes(cache, "song", start.toLong(), audio.copyOfRange(start, end))

        fun download(cancelAfterBytes: Long? = null, readBlockSize: Int? = null) {
            val http = OkHttpDataSource.Factory(OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build())
            val requests = if (readBlockSize == null) http else object : HttpDataSource.Factory by http {
                override fun createDataSource(): HttpDataSource {
                    val upstream = http.createDataSource()
                    return object : HttpDataSource by upstream {
                        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                            if (length == 0) return 0
                            val target = minOf(length, readBlockSize)
                            var copied = 0
                            while (copied < target) {
                                val count = upstream.read(buffer, offset + copied, target - copied)
                                if (count == C.RESULT_END_OF_INPUT) return if (copied == 0) count else copied
                                copied += count
                            }
                            return copied
                        }
                    }
                }
            }
            val resolver = ResolvingDataSource.Factory(
                CacheDataSource.Factory().setCache(playerCache).setUpstreamDataSourceFactory(checkedDownloadHttpFactory(requests))
            ) { requested ->
                val stream = stream(server.url, knownLength)
                pinStreamRepresentation("song", listOf(playerCache, downloadCache), stream.representation!!, recordContentLength = true)
                requested.withResolvedDownloadStream(stream, pinnedStreamContentLength(playerCache, "song").takeIf { it > 0 })
            }
            val source = CacheDataSource.Factory().setCache(downloadCache).setUpstreamDataSourceFactory(resolver).createDataSourceForDownloading()
            lateinit var writer: CacheWriter
            writer = CacheWriter(source, spec, ByteArray(4_096)) { _, cached, _ ->
                if (cancelAfterBytes != null && cached >= cancelAfterBytes) writer.cancel()
            }
            writer.cache()
        }

        fun completed(length: Long = audio.size.toLong()) = Download(
            DownloadRequest.Builder("song", spec.uri).setCustomCacheKey("song").build(),
            Download.STATE_COMPLETED, 1, 2, length, Download.STOP_REASON_NONE, Download.FAILURE_REASON_NONE,
        )

        fun assertComplete() {
            assertTrue(hasCompleteDownloadCache(downloadCache, completed()))
            val reader = CacheDataSource.Factory().setCache(downloadCache).createDataSource()
            val actual = ByteArrayOutputStream()
            try {
                reader.open(spec)
                val buffer = ByteArray(4_096)
                while (true) {
                    val count = reader.read(buffer, 0, buffer.size)
                    if (count == C.RESULT_END_OF_INPUT) break
                    actual.write(buffer, 0, count)
                }
            } finally { reader.close() }
            assertArrayEquals(audio, actual.toByteArray())
            assertEquals(251, cachedStreamRepresentation("song", listOf(playerCache, downloadCache))!!.itag)
        }
    }

    private enum class Mode { NORMAL, IGNORE_RANGE, SHORT, TRUNCATED, WRONG_START, UNKNOWN_LENGTH, WRONG_TOTAL, SHORT_UNBOUNDED, EOF_WITHOUT_LENGTH, FORBIDDEN }

    private inner class Server(@Volatile var mode: Mode) : AutoCloseable {
        private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 100 }
        val url = "http://127.0.0.1:${socket.localPort}/audio"
        val ranges = Collections.synchronizedList(mutableListOf<String?>())
        @Volatile private var stopped = false
        @Volatile private var failure: Throwable? = null
        private val worker = thread(isDaemon = true, name = "download-range-fixture") {
            try {
                while (!stopped) {
                    val connection = try { socket.accept() } catch (_: SocketTimeoutException) { continue }
                    connection.use { accepted ->
                        accepted.soTimeout = 2_000
                        val input = BufferedInputStream(accepted.getInputStream())
                        check(input.line().startsWith("GET "))
                        var range: String? = null
                        while (true) {
                            val header = input.line()
                            if (header.isEmpty()) break
                            if (header.startsWith("Range:", true)) range = header.substringAfter(':').trim()
                        }
                        ranges += range
                        if (mode == Mode.FORBIDDEN) {
                            accepted.getOutputStream().write("HTTP/1.1 403 Fixture\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            return@use
                        }
                        val parsed = range?.let { Regex("bytes=(\\d+)-(\\d*)").matchEntire(it) }
                        val start = if (mode == Mode.IGNORE_RANGE) 0 else parsed?.groupValues?.get(1)?.toInt() ?: 0
                        val end = if (mode == Mode.IGNORE_RANGE) audio.lastIndex else parsed?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }?.toInt() ?: audio.lastIndex
                        val actualEnd = if (mode == Mode.SHORT || mode == Mode.SHORT_UNBOUNDED) minOf(end, start + 4_999) else end
                        val body = audio.copyOfRange(start, actualEnd + 1)
                        val partial = (range != null && mode != Mode.IGNORE_RANGE) || mode == Mode.SHORT_UNBOUNDED
                        val responseStart = if (mode == Mode.WRONG_START) start + 1 else start
                        val total = if (mode == Mode.WRONG_TOTAL) audio.size + 10 else audio.size
                        val contentRange = if (partial) "Content-Range: bytes $responseStart-$actualEnd/$total\r\n" else ""
                        val contentLength = if (mode == Mode.UNKNOWN_LENGTH || mode == Mode.EOF_WITHOUT_LENGTH) "" else "Content-Length: ${body.size}\r\n"
                        val header = "HTTP/1.1 ${if (partial) 206 else 200} Fixture\r\n$contentLength$contentRange" + "Connection: close\r\n\r\n"
                        accepted.getOutputStream().write(header.toByteArray(Charsets.US_ASCII))
                        accepted.getOutputStream().write(if (mode == Mode.TRUNCATED || mode == Mode.EOF_WITHOUT_LENGTH) body.copyOf(body.size / 2) else body)
                    }
                }
            } catch (error: Throwable) { if (!stopped) failure = error }
        }

        override fun close() {
            stopped = true
            socket.close()
            worker.join(3_000)
            check(!worker.isAlive)
            failure?.let { throw AssertionError("Range fixture failed", it) }
        }

        private fun BufferedInputStream.line(): String {
            val bytes = ByteArrayOutputStream()
            while (true) {
                val next = read()
                check(next >= 0)
                if (next == '\n'.code) return bytes.toString(Charsets.US_ASCII.name()).trimEnd('\r')
                bytes.write(next)
            }
        }
    }
}
