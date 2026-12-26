package com.zionhuang.innertube

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class NewPipeCancellationTest {
    @Test fun cancellingExtractionAbortsTheInFlightBodyRead() = assertAborts(false)
    @Test fun resolutionDeadlineAbortsTheInFlightExtractorRequest() = assertAborts(true)

    private fun assertAborts(deadline: Boolean) = runBlocking {
        // Initialize the production bridge, then redirect every upstream request to loopback.
        NewPipeUtils
        val original = NewPipe.getDownloader()
        val received = CountDownLatch(1)
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                exchange.sendResponseHeaders(200, 2)
                exchange.responseBody.write('{'.code)
                exchange.responseBody.flush()
                received.countDown()
                release.await(5, TimeUnit.SECONDS)
                runCatching { exchange.responseBody.write('}'.code) }
            }
        }
        server.start()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder()
                .url("http://127.0.0.1:${server.address.port}/fixture").build())
        }.build()
        val type = Class.forName("com.zionhuang.innertube.NewPipeDownloaderImpl")
        val downloader = type.getDeclaredConstructor(Proxy::class.java)
            .apply { isAccessible = true }.newInstance(null) as Downloader
        type.getDeclaredField("client").apply { isAccessible = true }.set(downloader, client)
        NewPipe.init(downloader)
        try {
            val pending = launch(Dispatchers.Default) {
                if (deadline) withTimeout(500) { NewPipeUtils.getSignatureTimestamp("abcdefghijk") }
                else NewPipeUtils.getSignatureTimestamp("abcdefghijk")
            }
            try {
                assertTrue("Extractor must reach the local server", received.await(3, TimeUnit.SECONDS))
                if (!deadline) pending.cancel()
                val aborted = withTimeoutOrNull(1_500) { pending.join(); true } ?: false
                assertTrue("Cancellation/deadline must finish without waiting for the server body", aborted)
            } finally {
                release.countDown()
                pending.join()
            }
        } finally {
            NewPipe.init(original)
            server.stop(0)
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }
}
