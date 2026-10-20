package com.zionhuang.innertube

import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.Collections
import kotlin.concurrent.thread

/** Exercises the production client's engine against real loopback sockets. No account access. */
class MutationTransportTest {
    @Test fun lostResponseDoesNotReplayAnAlreadyReceivedMutation() = assertSingleMutation(null)
    @Test fun serviceUnavailableRetryAfterZeroDoesNotRepeatMutation() = assertSingleMutation(503)
    @Test fun requestTimeoutResponseDoesNotRepeatMutation() = assertSingleMutation(408)
    @Test fun temporaryRedirectDoesNotForwardOrRepeatMutation() = assertSingleMutation(307)

    private fun assertSingleMutation(firstStatus: Int?) = runBlocking {
        Fixture(firstStatus).use { fixture ->
            val innerTube = InnerTube()
            // Before the repair the mutation uses the sole read client; after it this is the
            // same long-lived mutation client used by the real business-write endpoints.
            val client = client(innerTube, "mutationClient") ?: checkNotNull(client(innerTube, "httpClient"))
            try {
                val outcome = runCatching {
                    if (firstStatus == null) client.post(fixture.url) {
                        setBody(ByteArrayContent("warm".toByteArray(), ContentType.Application.Json))
                    }.bodyAsText()
                    client.post(fixture.url) {
                        setBody(ByteArrayContent(payload.toByteArray(), ContentType.Application.Json))
                    }
                }
                fixture.awaitIdle()
                assertEquals(listOf("POST $payload"), fixture.requests.filterNot { it == "POST warm" })
                assertTrue("Unacknowledged mutation must return an error", outcome.isFailure)
            } finally {
                client(innerTube, "httpClient")?.close()
                client(innerTube, "mutationClient")?.close()
            }
        }
    }

    private fun client(innerTube: InnerTube, name: String): HttpClient? =
        InnerTube::class.java.declaredFields.firstOrNull { it.name == name }
            ?.apply { isAccessible = true }?.get(innerTube) as? HttpClient

    private val payload = """{"playlistId":"PLfixture","actions":[{"action":"ACTION_ADD_VIDEO","addedVideoId":"fixture-song"}]}"""

    private class Fixture(private val firstStatus: Int?) : AutoCloseable {
        private val server = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1")).apply { soTimeout = 150 }
        val url = "http://127.0.0.1:${server.localPort}/edit_playlist"
        val requests = Collections.synchronizedList(mutableListOf<String>())
        @Volatile private var stopped = false
        @Volatile private var failure: Throwable? = null
        private val worker = thread(isDaemon = true, name = "mutation-loopback-fixture") {
            try {
                var idleDeadline = System.nanoTime() + 5_000_000_000L
                while (!stopped && System.nanoTime() < idleDeadline) {
                    val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    socket.use {
                        it.soTimeout = 2000
                        val input = BufferedInputStream(it.getInputStream())
                        var keepAlive: Boolean
                        do {
                        val requestLine = input.line()
                        var length = 0
                        while (true) {
                            val header = input.line()
                            if (header.isEmpty()) break
                            if (header.startsWith("Content-Length:", ignoreCase = true)) {
                                length = header.substringAfter(':').trim().toInt()
                            }
                        }
                        val body = input.readNBytes(length).toString(Charsets.UTF_8)
                        requests += "${requestLine.substringBefore(' ')} $body"
                        idleDeadline = System.nanoTime() + 700_000_000L
                        keepAlive = firstStatus == null && body == "warm"
                        val status = when {
                            keepAlive -> 200
                            firstStatus == null && requests.size == 2 -> null
                            requests.size == 1 -> firstStatus
                            else -> 200
                        }
                        if (status != null) {
                            val extra = when (status) {
                                503 -> "Retry-After: 0\r\n"
                                307 -> "Location: $url\r\n"
                                else -> ""
                            }
                            it.getOutputStream().write(("HTTP/1.1 $status Fixture\r\n" + extra +
                                "Content-Length: 2\r\nContent-Type: application/json\r\nConnection: ${if (keepAlive) "keep-alive" else "close"}\r\n\r\n{}").toByteArray())
                            it.getOutputStream().flush()
                        }
                        } while (keepAlive)
                    }
                }
            } catch (error: Throwable) {
                if (!stopped) failure = error
            }
        }

        fun awaitIdle() {
            worker.join(3000)
            check(!worker.isAlive) { "Loopback fixture did not become idle" }
            failure?.let { throw AssertionError("Loopback fixture failed", it) }
        }

        override fun close() { stopped = true; server.close(); worker.join(1000) }

        private fun BufferedInputStream.line(): String {
            val bytes = ArrayList<Byte>()
            while (true) {
                val next = read()
                check(next >= 0) { "Unexpected end of HTTP headers" }
                if (next == '\n'.code) return bytes.toByteArray().toString(Charsets.US_ASCII).trimEnd('\r')
                bytes += next.toByte()
            }
        }
    }
}
