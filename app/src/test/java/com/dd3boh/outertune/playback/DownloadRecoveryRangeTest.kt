package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.wav.WavExtractor
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.di.AppModule
import com.dd3boh.outertune.R
import com.dd3boh.outertune.BuildConfig
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Host proof of the real Media3 cache/index and HTTP Range contract with owned bytes.
 * It does not emulate Android package replacement, adbd, SAF grants or speaker output. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadRecoveryRangeTest {
    @Test
    fun realRangeCacheAndIndexReopenRetainReadyAndPartialWithoutRedownloadingComplete() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val complete = "rec-complete"
        val paused = "rec-paused"
        val cancelled = "rec-cancelled"
        val failed = "rec-failed"
        val ids = setOf(complete, paused, cancelled, failed)
        val audio = wav()
        val shape = CachedStreamRepresentation(900, "audio/wav", audio.size.toLong())
        val split = 16_384L
        val count = audio.size.toLong()
        // Actual production provisioning names, but in the fresh Robolectric application only.
        assertTrue(!context.filesDir.resolve("download").exists())
        assertTrue(!context.getDatabasePath("exoplayer_internal.db").exists())
        LocalRangeServer(ids, failed, audio).use { upstream ->
            fun open(): Session {
                val provider = StandaloneDatabaseProvider(context)
                val cache = AppModule.provideDownloadCache(context, provider)
                val index = DefaultDownloadIndex(provider)
                val http = DefaultHttpDataSource.Factory().setConnectTimeoutMs(2000).setReadTimeoutMs(4000)
                val source = ResolvingDataSource.Factory(http) { spec ->
                    val id = requireNotNull(spec.key)
                    check(id in ids && spec.uri.toString() == upstream.uri(id).toString())
                    // As in DownloadUtil, re-pin only the validated source inside the resolver.
                    // Media3 discards metadata when a failed request has no cache spans.
                    withStreamRepresentationLock(id) {
                        pinStreamRepresentation(id, listOf(cache), shape, recordContentLength = true)
                        spec.withResolvedDownloadStream(CachedStreamUrl(
                            id, spec.uri.toString(), Long.MAX_VALUE, "local-fixture",
                            emptyMap(), shape,
                        ), pinnedStreamContentLength(cache, id))
                    }
                }
                val observer = DownloadStartObserver { }
                val manager = DownloadManager(context, index, downloadStartFactory(cache, source, observer))
                manager.addListener(observer)
                manager.requirements = Requirements(0)
                manager.minRetryCount = 0
                manager.maxParallelDownloads = 1
                manager.resumeDownloads()
                return Session(provider, cache, index, manager, source)
            }

            fun request(id: String) = DownloadRequest.Builder(id, upstream.uri(id)).setCustomCacheKey(id)
                .setMimeType("audio/wav").build()

            open().use { first ->
                for (id in ids) pinStreamRepresentation(id, listOf(first.cache), shape)
                val partialSource = CacheDataSource.Factory().setCache(first.cache)
                    .setUpstreamDataSourceFactory(first.source).createDataSource()
                try {
                    partialSource.open(DataSpec.Builder().setUri(upstream.uri(paused)).setKey(paused).setLength(split).build())
                    assertArrayEquals(audio.copyOf(split.toInt()), readUntilEnd(partialSource))
                } finally { partialSource.close() }
                assertEquals(split, first.cache.getCachedBytes(paused, 0, count))
                first.manager.addDownload(request(paused), DOWNLOAD_MANAGEMENT_PAUSE)
                first.manager.addDownload(request(cancelled), 1)
                first.manager.addDownload(request(complete))
                first.manager.addDownload(request(failed))
                await {
                    first.index.getDownload(complete)?.state == Download.STATE_COMPLETED &&
                        first.index.getDownload(failed)?.state == Download.STATE_FAILED
                }
                assertTrue(hasCompleteDownloadCache(first.cache, first.row(complete)))
                assertEquals(DOWNLOAD_MANAGEMENT_PAUSE, first.row(paused).stopReason)
                assertEquals(count, first.cache.getCachedBytes(complete, 0, count))
                assertEquals(split, first.cache.getCachedBytes(paused, 0, count))
                assertEquals(shape, cachedStreamRepresentation(paused, listOf(first.cache)))
                assertEquals(listOf("bytes=0-16383"), upstream.forId(paused).map { it.range })
                assertEquals(1, upstream.forId(complete).size)
            }
            open().use { reopened ->
                assertTrue(hasCompleteDownloadCache(reopened.cache, reopened.row(complete)))
                val held = reopened.row(paused)
                val stopped = reopened.row(cancelled)
                val retry = reopened.row(failed)
                assertEquals(request(paused), held.request)
                assertEquals(request(failed), retry.request)
                assertEquals(DOWNLOAD_MANAGEMENT_PAUSE, held.stopReason)
                assertEquals(1, stopped.stopReason)
                assertEquals(split, reopened.cache.getCachedBytes(paused, 0, count))
                assertEquals(shape, cachedStreamRepresentation(paused, listOf(reopened.cache)))
                org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                    pinStreamRepresentation(paused, listOf(reopened.cache), shape.copy(itag = shape.itag + 1), recordContentLength = true)
                }
                assertEquals(split, reopened.cache.getCachedBytes(paused, 0, count))
                assertTrue(isDownloadManagementActionAllowed(DownloadManagementAction.RESUME, held.state, held.stopReason))
                assertTrue(isDownloadManagementActionAllowed(DownloadManagementAction.RETRY, retry.state, retry.stopReason))
                assertTrue(!isDownloadManagementActionAllowed(DownloadManagementAction.RESUME, stopped.state, stopped.stopReason))
                upstream.fail.set(false)
                reopened.manager.setStopReason(held.request.id, Download.STOP_REASON_NONE)
                reopened.manager.addDownload(retry.request)
                await { listOf(paused, failed).all { reopened.index.getDownload(it)?.state == Download.STATE_COMPLETED } }
                val ranges = upstream.forId(paused).map { it.range }
                assertEquals(2, ranges.size)
                assertEquals("bytes=0-16383", ranges[0])
                assertTrue(ranges[1] == "bytes=16384-" || ranges[1] == "bytes=16384-" + (audio.size - 1))
                assertEquals(listOf(206, 206), upstream.forId(paused).map { it.status })
                val retryHits = upstream.forId(failed)
                assertEquals(2, retryHits.size)
                assertEquals(503, retryHits[0].status)
                assertEquals(retryHits[0].range, retryHits[1].range)
                val retriedRange = retryHits[1].range
                assertTrue(retriedRange == null || retriedRange.startsWith("bytes=0-"))
                assertEquals(if (retriedRange == null) 200 else 206, retryHits[1].status)
                assertEquals(1, upstream.forId(complete).size)
                assertTrue(upstream.forId(cancelled).isEmpty())
                upstream.stop()
                for (id in listOf(complete, paused, failed)) {
                    val row = reopened.row(id)
                    assertTrue(hasCompleteDownloadCache(reopened.cache, row))
                    assertEquals(shape, cachedStreamRepresentation(id, listOf(reopened.cache)))
                    val source = CacheDataSource.Factory().setCache(reopened.cache).createDataSource()
                    try {
                        val length = source.open(DataSpec.Builder().setUri(row.request.uri).setKey(id).build())
                        val input = DefaultExtractorInput(source, 0, length)
                        assertTrue(WavExtractor().sniff(input))
                        // Flushing the sniff cursor must not consume bytes from the user-visible input.
                        input.resetPeekPosition()
                        val actual = ByteArray(audio.size)
                        input.readFully(actual, 0, actual.size)
                        assertArrayEquals(audio, actual)
                        assertEquals(C.RESULT_END_OF_INPUT, input.read(ByteArray(1), 0, 1))
                    } finally { source.close() }
                }
            }
        }
    }

    /**
     * Distinct from the pre-seeded partial above: actual production downloader/range
     * factory in the owned host application must commit a positive HTTP body prefix
     * on premature EOF. No provider, authorization, Android deployment or real music.
     */
    @Test
    fun actualManagerInterruptedHttpBodyRetainsPartialAcrossReopenAndReadsOnlySuffix() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val id = "rec-body-cut"
        val audio = wav() // Reuse the existing deterministic owned WAV fixture.
        val total = audio.size.toLong()
        val cutoff = 16_384L
        val shape = CachedStreamRepresentation(900, "audio/wav", total)
        val cacheDirectory = context.filesDir.resolve("download")
        assertTrue(!cacheDirectory.exists())
        assertTrue(!context.getDatabasePath("exoplayer_internal.db").exists())

        LocalRangeServer(setOf(id), "", audio, interruptBodyId = id, interruptAfter = cutoff.toInt()).use { upstream ->
            fun open(): Session {
                val provider = StandaloneDatabaseProvider(context)
                val cache = AppModule.provideDownloadCache(context, provider)
                val index = DefaultDownloadIndex(provider)
                val http = checkedDownloadHttpFactory(OkHttpDataSource.Factory(
                    OkHttpClient.Builder()
                        .connectTimeout(2, TimeUnit.SECONDS)
                        .readTimeout(4, TimeUnit.SECONDS)
                        .build()
                ))
                val source = ResolvingDataSource.Factory(http) { spec ->
                    check(spec.key == id && spec.uri.toString() == upstream.uri(id).toString())
                    withStreamRepresentationLock(id) {
                        pinStreamRepresentation(id, listOf(cache), shape, recordContentLength = true)
                        spec.withResolvedDownloadStream(CachedStreamUrl(
                            id, spec.uri.toString(), Long.MAX_VALUE, "owned-loopback",
                            emptyMap(), shape,
                        ), pinnedStreamContentLength(cache, id))
                    }
                }
                val observer = DownloadStartObserver { }
                val manager = DownloadManager(context, index, downloadStartFactory(cache, source, observer))
                manager.addListener(observer)
                manager.requirements = Requirements(0)
                // Expose the first genuine body interruption as a terminal attempt;
                // do not simulate the production application's general retry policy.
                manager.minRetryCount = 0
                manager.maxParallelDownloads = 1
                manager.resumeDownloads()
                return Session(provider, cache, index, manager, source)
            }

            val request = DownloadRequest.Builder(id, upstream.uri(id)).setCustomCacheKey(id)
                .setMimeType("audio/wav").build()

            fun witness(session: Session): DownloadCacheWitness.Coverage = runBlocking {
                val result = inspectCachedDownload(cacheDirectory, {
                    WitnessCacheSnapshot(total, session.cache.getCachedSpans(id).map { span ->
                        WitnessSpan(span.position, span.length, checkNotNull(span.file), span.lastTouchTimestamp)
                    })
                })
                assertTrue("Owned committed spans must be inspectable: ${result::class.simpleName}",
                    result is DownloadCacheWitness.Coverage)
                result as DownloadCacheWitness.Coverage
            }

            fun readCache(session: Session, start: Long, length: Long): ByteArray {
                val reader = CacheDataSource.Factory().setCache(session.cache).createDataSource()
                return try {
                    reader.open(DataSpec.Builder().setUri(request.uri).setKey(id)
                        .setPosition(start).setLength(length).build())
                    readUntilEnd(reader)
                } finally { reader.close() }
            }

            val partial = open().use { first ->
                assertTrue(first.cache.getCachedSpans(id).isEmpty())
                assertEquals(null, first.index.getDownload(id))
                assertTrue(upstream.forId(id).isEmpty())
                first.manager.addDownload(request)
                await { first.index.getDownload(id)?.state == Download.STATE_FAILED }
                val failed = first.row(id)
                assertEquals(request, failed.request)
                assertEquals(Download.STATE_FAILED, failed.state)
                assertEquals(listOf(cutoff.toInt()), upstream.interruptedBodySizes())
                assertEquals(1, upstream.forId(id).size)
                assertTrue(!hasCompleteDownloadCache(first.cache, failed))
                assertEquals(cutoff, first.cache.getCachedBytes(id, 0, total))
                assertEquals(shape, cachedStreamRepresentation(id, listOf(first.cache)))
                assertArrayEquals(audio.copyOf(cutoff.toInt()), readCache(first, 0, cutoff))
                witness(first).also {
                    assertEquals(cutoff, it.bytes)
                    assertEquals(total, it.total)
                    assertTrue(!it.complete)
                    println("OT088 interruption=HTTP_BODY_EOF actualPrefix=${it.bytes} indexState=FAILED indexBytes=${failed.bytesDownloaded}")
                }
            }

            open().use { reopened ->
                val failed = reopened.row(id)
                assertEquals(request, failed.request)
                assertEquals(Download.STATE_FAILED, failed.state)
                assertTrue(!hasCompleteDownloadCache(reopened.cache, failed))
                assertEquals(partial, witness(reopened))
                assertEquals(shape, cachedStreamRepresentation(id, listOf(reopened.cache)))
                assertArrayEquals(audio.copyOf(cutoff.toInt()), readCache(reopened, 0, cutoff))
                assertEquals(1, upstream.forId(id).size) // No automatic re-fetch on reopen.

                // One ordinary same-request action in this isolated manager. No delayed
                // action, replacement identity, external source or concurrent mutation.
                assertTrue(isDownloadManagementActionAllowed(DownloadManagementAction.RETRY,
                    failed.state, failed.stopReason))
                reopened.manager.addDownload(failed.request)
                await { reopened.index.getDownload(id)?.state == Download.STATE_COMPLETED }
                val completed = reopened.row(id)
                val hits = upstream.forId(id)
                assertEquals(2, hits.size)
                assertTrue(hits[1].range == "bytes=$cutoff-" ||
                    hits[1].range == "bytes=$cutoff-${audio.size - 1}")
                assertEquals(206, hits[1].status)
                assertEquals(total, reopened.cache.getCachedBytes(id, 0, total))
                assertTrue(hasCompleteDownloadCache(reopened.cache, completed))
                val full = witness(reopened)
                assertTrue(full.complete)
                assertEquals(total, full.bytes)
                assertEquals(shape, cachedStreamRepresentation(id, listOf(reopened.cache)))

                upstream.stop()
                assertArrayEquals(audio, readCache(reopened, 0, total))
                val seek = 24_000L
                assertArrayEquals(audio.copyOfRange(seek.toInt(), audio.size),
                    readCache(reopened, seek, total - seek))
                // Sniff and EOF on the previously committed owned media, no upstream.
                val reader = CacheDataSource.Factory().setCache(reopened.cache).createDataSource()
                try {
                    val length = reader.open(DataSpec.Builder().setUri(request.uri).setKey(id).build())
                    val input = DefaultExtractorInput(reader, 0, length)
                    assertTrue(WavExtractor().sniff(input))
                    input.resetPeekPosition()
                    val exact = ByteArray(audio.size)
                    input.readFully(exact, 0, exact.size)
                    assertArrayEquals(audio, exact)
                    assertEquals(C.RESULT_END_OF_INPUT, input.read(ByteArray(1), 0, 1))
                } finally { reader.close() }
                println("OT088 reopenPartial=${partial.bytes} suffixRange=${hits[1].range} completeBytes=${full.bytes} cacheSeek=$seek eof=true requests=${hits.size}")
            }
        }
    }

    @Test
    fun actualManagerOwnHttpRejectionKeepsPreciseNeutralDiagnostic() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val id = "own-http-error"
        val audio = wav()
        assertTrue(!context.filesDir.resolve("download").exists())
        LocalRangeServer(setOf(id), id, audio).use { server ->
            val provider = StandaloneDatabaseProvider(context)
            val cache = AppModule.provideDownloadCache(context, provider)
            val index = DefaultDownloadIndex(provider)
            val http = checkedDownloadHttpFactory(OkHttpDataSource.Factory(
                OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS)
                    .readTimeout(4, TimeUnit.SECONDS).build()
            ))
            val observer = DownloadStartObserver { }
            val manager = DownloadManager(context, index, downloadStartFactory(cache, http, observer))
            val finalError = AtomicReference<Exception?>(null)
            val terminal = DownloadTerminalFailures()
            try {
                manager.addListener(observer)
                manager.addListener(object : DownloadManager.Listener {
                    override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) {
                        if (download.state == Download.STATE_FAILED && finalException != null) {
                            terminal.observe(download, finalException)
                            finalError.set(finalException)
                        }
                    }
                })
                manager.requirements = Requirements(0)
                manager.minRetryCount = 0 // Observe one controlled terminal response only.
                manager.maxParallelDownloads = 1
                manager.resumeDownloads()
                val request = DownloadRequest.Builder(id, server.uri(id)).setCustomCacheKey(id)
                    .setMimeType("audio/wav").build()
                manager.addDownload(request)
                await { index.getDownload(id)?.state == Download.STATE_FAILED && finalError.get() != null }
                val row = requireNotNull(index.getDownload(id))
                assertEquals(request, row.request)
                val actual = checkNotNull(finalError.get())
                val response = generateSequence(actual as Throwable) { it.cause }.take(12)
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().single()
                assertEquals(503, response.responseCode)
                assertEquals(1, server.forId(id).size)
                assertEquals(503, server.forId(id).single().status)
                assertEquals(0L, cache.getCachedBytes(id, 0, audio.size.toLong()))
                assertTrue(!hasCompleteDownloadCache(cache, row))
                val category = terminal.get(row)?.name
                println("OT089 actualOwnHttpStatus=${response.responseCode} failedState=${row.state} cachedBytes=0 terminalCategory=$category requests=1")
                // A server returned a typed error. Do not equate it with offline, no streams,
                // authentication or a specific service policy; no retry or fallback is expected.
                val preview = BuildConfig.FLAVOR.startsWith("preview")
                assertEquals(if (preview) "HTTP_RESPONSE" else null, category)
                val playerError = PlaybackException("Owned response", actual, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
                assertEquals(if (preview) "HTTP_RESPONSE" else null, terminalMediaSourceFailure(playerError)?.name)
                assertEquals(if (preview) R.string.media_source_failure_http_response else R.string.error_unknown,
                    playbackErrorMessageResource(playerError))
                val strongerTypedFailure = PlaybackException("Own typed reason", playerError,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                assertEquals(MediaSourceFailure.TIMEOUT, terminalMediaSourceFailure(strongerTypedFailure))
                assertEquals(null, terminalMediaSourceFailure(IOException("Unverified HTTP 503 text")))
                assertTrue(!PlaybackNetworkRecovery().defer(terminalMediaSourceFailure(playerError), false, "own", true))
            } finally {
                try { manager.release() } finally { try { cache.release() } finally { provider.close() } }
            }
        }
    }

    private class Session(
        val provider: StandaloneDatabaseProvider, val cache: SimpleCache, val index: DefaultDownloadIndex,
        val manager: DownloadManager, val source: ResolvingDataSource.Factory,
    ) : AutoCloseable {
        fun row(id: String): Download = requireNotNull(index.getDownload(id))
        override fun close() {
            try { manager.release() } finally {
                try { cache.release() } finally { provider.close() }
            }
        }
    }

    private fun readUntilEnd(data: androidx.media3.datasource.DataSource): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = data.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) return out.toByteArray()
            out.write(buf, 0, n)
        }
    }

    private fun wav(): ByteArray {
        val pcm = 65536
        val a = ByteBuffer.allocate(44 + pcm).order(ByteOrder.LITTLE_ENDIAN)
        a.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36 + pcm)
        a.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16).putShort(1).putShort(1)
        a.putInt(16000).putInt(32000).putShort(2).putShort(16)
        a.put("data".toByteArray(Charsets.US_ASCII)).putInt(pcm)
        repeat(pcm / 2) { a.putShort(((it % 67 - 33) * 72).toShort()) }
        return a.array()
    }

    private fun await(check: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
        while (System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            if (check()) return
            Thread.sleep(8)
        }
        fail("Controlled HTTP/media state did not finish before deadline")
    }

    private class LocalRangeServer(
        private val ids: Set<String>,
        private val failed: String,
        private val wav: ByteArray,
        private val interruptBodyId: String? = null,
        private val interruptAfter: Int = 0,
    ) : AutoCloseable {
        data class Hit(val id: String, val range: String?, val status: Int)
        private val server = ServerSocket().apply {
            bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0), 4)
        }
        private val port = server.localPort
        private val hits = CopyOnWriteArrayList<Hit>()
        private val interruptedBodies = CopyOnWriteArrayList<Int>()
        private val cutOnce = AtomicBoolean()
        val fail = AtomicBoolean(true)
        private val stopped = AtomicBoolean()
        private val worker = Thread({
            try {
                while (!stopped.get()) {
                    server.accept().use { socket ->
                        socket.soTimeout = 3000
                        answer(socket)
                    }
                }
            } catch (error: SocketException) {
                if (!stopped.get()) throw error
            }
        }, "owned-loopback-range").apply { isDaemon = true; start() }

        fun uri(id: String): Uri {
            require(id in ids)
            return Uri.parse("http://127.0.0.1:$port/owned/$id")
        }
        fun forId(id: String) = hits.filter { it.id == id }
        fun interruptedBodySizes(): List<Int> = interruptedBodies.toList()
        private fun readAsciiLine(input: java.io.InputStream): String {
            val line = ByteArrayOutputStream()
            while (line.size() <= 4096) {
                val byte = input.read()
                check(byte >= 0) { "Owned HTTP request ended mid-header" }
                if (byte == 10) return line.toString("US-ASCII").trimEnd('\r')
                check(byte in 9..126) { "Only ASCII fixture requests are accepted" }
                line.write(byte)
            }
            error("Owned HTTP header too long")
        }
        private fun answer(socket: Socket) {
            require(socket.inetAddress.isLoopbackAddress)
            val inStream = socket.getInputStream().buffered()
            val url = Regex("GET /owned/([a-z-]+) HTTP/1\\.1").matchEntire(readAsciiLine(inStream))
            val id = url?.groupValues?.get(1)
            var range: String? = null
            var foundEnd = false
            for (i in 0 until 32) {
                val line = readAsciiLine(inStream)
                if (line.isEmpty()) { foundEnd = true; break }
                if (line.startsWith("Range:", ignoreCase = true)) {
                    check(range == null)
                    range = line.substringAfter(':').trim()
                }
            }
            val output = socket.getOutputStream().buffered()
            fun headers(code: Int, reason: String, contentLength: Int, contentRange: String? = null) {
                val head = buildString {
                    append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
                    append("Connection: close\r\nAccept-Ranges: bytes\r\nContent-Type: audio/wav\r\n")
                    append("Content-Length: ").append(contentLength).append("\r\n")
                    if (contentRange != null) append("Content-Range: ").append(contentRange).append("\r\n")
                    append("\r\n")
                }
                output.write(head.toByteArray(Charsets.US_ASCII))
            }
            if (!foundEnd || id == null || id !in ids) {
                headers(400, "Bad request", 0); output.flush(); return
            }
            if (id == failed && fail.get()) {
                hits += Hit(id, range, 503)
                headers(503, "Service Unavailable", 0); output.flush(); return
            }
            val endpoints = range?.let { Regex("bytes=(\\d+)-(\\d*)").matchEntire(it) }
            val start = endpoints?.groups?.get(1)?.value?.toIntOrNull() ?: 0
            val finish = (endpoints?.groups?.get(2)?.value?.toIntOrNull() ?: (wav.size - 1)).coerceAtMost(wav.size - 1)
            if (start !in 0..finish || (range != null && endpoints == null)) {
                headers(416, "Range Not Satisfiable", 0); output.flush(); return
            }
            val result = if (range == null) 200 else 206
            hits += Hit(id, range, result)
            headers(result, if (result == 200) "OK" else "Partial Content", finish - start + 1,
                if (result == 206) "bytes $start-$finish/" + wav.size else null)
            val bodyLength = finish - start + 1
            if (id == interruptBodyId && start == 0 && cutOnce.compareAndSet(false, true)) {
                check(interruptAfter in 1 until bodyLength)
                output.write(wav, start, interruptAfter)
                output.flush()
                interruptedBodies += interruptAfter
                // Socket.use closes immediately: real premature EOF on the declared body.
                return
            }
            output.write(wav, start, bodyLength)
            output.flush()
        }
        fun stop() {
            if (stopped.compareAndSet(false, true)) {
                server.close()
                worker.join(4000)
                check(!worker.isAlive)
            }
        }
        override fun close() = stop()
    }
}
