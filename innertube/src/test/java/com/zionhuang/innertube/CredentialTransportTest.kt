package com.zionhuang.innertube

import com.sun.net.httpserver.HttpServer
import com.zionhuang.innertube.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Collections

/** Only synthetic credentials and loopback servers are used. */
class CredentialTransportTest {
    @Test fun foreignOriginNeverReceivesAccountCredentials() = runBlocking {
        Fixture().use { fixture ->
            withInnerTube { innerTube ->
                innerTube.httpGet(fixture.url) {
                    header("Cookie", "SAPISID=fixture-cookie")
                    header("Authorization", "fixture-authorization")
                }.bodyAsText()
                assertEquals(1, fixture.headers.size)
                assertNull(fixture.headers.single().first)
                assertNull(fixture.headers.single().second)
            }
        }
    }

    @Test fun readRedirectsStillWorkWithoutForwardingAccountCredentials() = runBlocking {
        Fixture().use { target ->
            Fixture(target.url).use { origin ->
                withInnerTube { innerTube ->
                    assertEquals("{}", innerTube.httpGet(origin.url) {
                        header("Cookie", "SAPISID=fixture-cookie")
                        header("Authorization", "fixture-authorization")
                    }.bodyAsText())
                    assertEquals(1, origin.headers.size)
                    assertEquals(1, target.headers.size)
                    assertNull(target.headers.single().first)
                    assertNull(target.headers.single().second)
                }
            }
        }
    }

    @Test fun playbackTrackingRejectsAnUntrustedOriginBeforeSending() = runBlocking {
        Fixture().use { fixture ->
            withInnerTube { innerTube ->
                innerTube.cookie = "SAPISID=fixture-cookie"
                val outcome = runCatching {
                    innerTube.registerPlayback(fixture.url, "fixture-cpn", null, YouTubeClient.WEB_REMIX)
                }
                assertEquals("Untrusted tracking must fail before transport", true, outcome.isFailure)
                assertEquals(0, fixture.headers.size)
            }
        }
    }

    private suspend fun withInnerTube(action: suspend (InnerTube) -> Unit) {
        val innerTube = InnerTube()
        try {
            action(innerTube)
        } finally {
            for (name in listOf("httpClient", "mutationClient")) {
                val field = InnerTube::class.java.getDeclaredField(name).apply { isAccessible = true }
                (field.get(innerTube) as HttpClient).close()
            }
        }
    }

    private class Fixture(redirect: String? = null) : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val headers = Collections.synchronizedList(mutableListOf<Pair<String?, String?>>())
        val url = "http://127.0.0.1:${server.address.port}/fixture"

        init {
            server.createContext("/fixture") { exchange ->
                exchange.use {
                    headers += exchange.requestHeaders.getFirst("Cookie") to exchange.requestHeaders.getFirst("Authorization")
                    exchange.requestBody.close()
                    if (redirect != null) exchange.responseHeaders.add("Location", redirect)
                    val body = "{}".toByteArray()
                    exchange.sendResponseHeaders(if (redirect == null) 200 else 302, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
            }
            server.start()
        }

        override fun close() = server.stop(0)
    }
}
