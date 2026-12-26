package com.dd3boh.outertune.ui.dialog

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.SongEntity
import com.zionhuang.innertube.InnerTube
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.zionhuang.innertube.models.body.Action
import com.zionhuang.innertube.models.body.EditPlaylistBody
import com.zionhuang.innertube.models.response.EditPlaylistResponse
import com.zionhuang.innertube.pages.PlaylistPage
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.Collections
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlaylistAdditionTransportTest {
    @Test fun lostSecondBatchAcknowledgementReadsBackAppliedOccurrencesWithoutReplayingPost() = assertSecondBatchFailure(null)
    @Test fun badRequestOnSecondBatchRemains400WithoutRepeatingMutation() = assertSecondBatchFailure(400)
    @Test fun conflictOnSecondBatchRemains409WithoutRepeatingMutation() = assertSecondBatchFailure(409)

    private fun assertSecondBatchFailure(secondStatus: Int?) = runBlocking {
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(), InternalDatabase::class.java,
        ).allowMainThreadQueries().build())
        val innerTube = InnerTube()
        fun client(name: String) = InnerTube::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.get(innerTube) as HttpClient
        val mutationClient = client("mutationClient")
        try {
            val target = PlaylistEntity(id = "target", name = "Fixture", browseId = "PLfixture")
            database.insert(target)
            database.insert(SongEntity(id = "remote", title = "Fixture song", localPath = null))
            Fixture(secondStatus, beforeSecondRequest = {
                assertEquals(50, runBlocking { database.playlistSongs("target").first().size })
            }).use { fixture ->
                var readbacks = 0
                val result = runCatching {
                    database.addConfirmedPlaylistSongs(target, List(51) { "remote" },
                        remoteAdd = { browseId, ids ->
                            mutationClient.post(fixture.url) {
                                contentType(ContentType.Application.Json)
                                setBody(EditPlaylistBody(
                                    WEB_REMIX.toContext(innerTube.locale, null, null), browseId,
                                    ids.map { Action.AddVideoAction(addedVideoId = it) },
                                ))
                            }.body<EditPlaylistResponse>().confirmedAdditions(ids)
                        },
                        fetchSnapshot = {
                            readbacks++
                            PlaylistPage(
                                playlist = PlaylistItem("PLfixture", "Fixture", null, null, "https://example.invalid/art", null, null, null),
                                songs = fixture.appliedSongs(), songsContinuation = null, continuation = null,
                                snapshotComplete = true,
                            )
                        },
                    )
                }
                fixture.awaitIdle()
                assertTrue("A lost acknowledgement must remain a failed addition", result.isFailure)
                if (secondStatus != null) {
                    assertEquals(secondStatus, (result.exceptionOrNull() as ClientRequestException).response.status.value)
                }
                assertEquals(listOf(50, 1), fixture.requests.map { it.size })
                assertEquals(1, readbacks)
                val rows = database.playlistSongs("target").first()
                val appliedCount = if (secondStatus == null) 51 else 50
                assertEquals(List(appliedCount) { "remote" }, rows.map { it.map.songId })
                assertEquals((0 until appliedCount).map { "set-$it" }, rows.map { it.map.setVideoId })
                assertEquals((0 until appliedCount).toList(), rows.map { it.map.position })
            }
        } finally {
            mutationClient.close()
            client("httpClient").close()
            database.close()
        }
    }

    private class Fixture(private val secondStatus: Int?, private val beforeSecondRequest: () -> Unit) : AutoCloseable {
        private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 100 }
        val url = "http://127.0.0.1:${server.localPort}/edit_playlist"
        val requests = Collections.synchronizedList(mutableListOf<List<String>>())
        private val applied = Collections.synchronizedList(mutableListOf<SongItem>())
        @Volatile private var stopped = false
        @Volatile private var failure: Throwable? = null
        private val worker = thread(isDaemon = true, name = "playlist-bulk-loopback") {
            try {
                var deadline = System.nanoTime() + 5_000_000_000L
                while (!stopped && System.nanoTime() < deadline) {
                    val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    socket.use {
                        it.soTimeout = 2_000
                        val input = BufferedInputStream(it.getInputStream())
                        var keepAlive: Boolean
                        do {
                            check(input.line().startsWith("POST "))
                            var length = 0
                            while (true) {
                                val header = input.line()
                                if (header.isEmpty()) break
                                if (header.startsWith("Content-Length:", true)) length = header.substringAfter(':').trim().toInt()
                            }
                            val request = Json.parseToJsonElement(input.readNBytes(length).toString(Charsets.UTF_8)).jsonObject
                            val ids = request.getValue("actions").jsonArray.map { action ->
                                action.jsonObject.getValue("addedVideoId").jsonPrimitive.content
                            }
                            if (requests.size == 1) beforeSecondRequest()
                            requests += ids
                            val offset = applied.size
                            if (requests.size != 2 || secondStatus == null) {
                                ids.forEachIndexed { index, id -> applied += SongItem(
                                    id = id, title = "Fixture song", artists = emptyList(),
                                    thumbnail = "https://example.invalid/art", setVideoId = "set-${offset + index}",
                                ) }
                            }
                            deadline = System.nanoTime() + 700_000_000L
                            keepAlive = requests.size == 1
                            // A dropped ACK is distinct from an explicit rejection of batch two.
                            if (requests.size != 2 || secondStatus != null) {
                                val results = ids.mapIndexed { index, id ->
                                    """{"playlistEditVideoAddedResultData":{"videoId":"$id","setVideoId":"set-${offset + index}"}}"""
                                }.joinToString(",")
                                val status = if (requests.size == 2) secondStatus else 200
                                val body = if (status == 200) {
                                    """{"status":"STATUS_SUCCEEDED","playlistEditResults":[$results]}""".toByteArray()
                                } else {
                                    """{"error":{"code":$status,"message":"Fixture rejection"}}""".toByteArray()
                                }
                                val headers = "HTTP/1.1 $status Fixture\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: ${if (keepAlive) "keep-alive" else "close"}\r\n\r\n"
                                it.getOutputStream().write(headers.toByteArray() + body)
                                it.getOutputStream().flush()
                            }
                        } while (keepAlive)
                    }
                }
            } catch (error: Throwable) {
                if (!stopped) failure = error
            }
        }

        fun appliedSongs(): List<SongItem> = synchronized(applied) { applied.toList() }

        fun awaitIdle() {
            worker.join(3_000)
            check(!worker.isAlive) { "Loopback fixture did not become idle" }
            failure?.let { throw AssertionError("Loopback fixture failed", it) }
        }

        override fun close() {
            stopped = true
            server.close()
            worker.join(3_000)
        }

        private fun BufferedInputStream.line(): String {
            val bytes = ArrayList<Byte>()
            while (true) {
                val next = read()
                check(next >= 0) { "Unexpected end of fixture request" }
                if (next == '\n'.code) return bytes.toByteArray().toString(Charsets.US_ASCII).trimEnd('\r')
                bytes += next.toByte()
            }
        }
    }
}
