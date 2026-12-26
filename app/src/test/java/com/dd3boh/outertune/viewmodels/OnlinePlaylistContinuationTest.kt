package com.dd3boh.outertune.viewmodels

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.ui.dialog.preparePlaylistAddition
import com.zionhuang.innertube.InnerTube
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.utils.completed
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class OnlinePlaylistContinuationTest {
    private lateinit var database: MusicDatabase
    private lateinit var innerTube: InnerTube
    private lateinit var originalClient: HttpClient
    private lateinit var fixtureClient: HttpClient
    private var viewModel: OnlinePlaylistViewModel? = null
    private val requests = AtomicInteger()
    @Volatile private var continuationResponse = "{\"responseContext\":{}}"
    private var initialResponse: String? = null
    private var continuationEntered: CountDownLatch? = null
    private var continuationRelease: CountDownLatch? = null

    @Before fun setUp() {
        database = MusicDatabase(Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), InternalDatabase::class.java).allowMainThreadQueries().build())
        innerTube = YouTube::class.java.getDeclaredField("innerTube").apply { isAccessible = true }.get(YouTube) as InnerTube
        val field = InnerTube::class.java.getDeclaredField("httpClient").apply { isAccessible = true }
        originalClient = field.get(innerTube) as HttpClient
        fixtureClient = HttpClient(OkHttp) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
            engine {
                addInterceptor { chain ->
                    val fixture = if (requests.incrementAndGet() == 1) initialResponse ?: initial else {
                        continuationEntered?.countDown()
                        check(continuationRelease?.await(5, TimeUnit.SECONDS) != false) { "Fixture continuation was not released" }
                        continuationResponse
                    }
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("Fixture").header("Content-Type", "application/json")
                        .body(fixture.toResponseBody("application/json".toMediaType())).build()
                }
            }
        }
        field.set(innerTube, fixtureClient)
    }

    @After fun tearDown() {
        continuationRelease?.countDown()
        viewModel?.viewModelScope?.cancel()
        InnerTube::class.java.getDeclaredField("httpClient").apply { isAccessible = true }.set(innerTube, originalClient)
        fixtureClient.close()
        database.close()
    }

    @Test fun failedBulkContinuationStopsAndKeepsSongsAndTokenForManualRetry() = runBlocking {
        val model = OnlinePlaylistViewModel(SavedStateHandle(mapOf("playlistId" to "PLfixture")), database).also { viewModel = it }
        withTimeout(5_000) { model.playlistSongs.filter { it.isNotEmpty() }.first() }
        withTimeout(5_000) { while (model.isLoading.value) delay(10) }
        model.loadRemainingSongs()
        withTimeout(1_000) { while (requests.get() < 2 || model.isLoading.value) delay(10) }
        assertEquals(2, requests.get())
        assertEquals(listOf("song-1"), model.playlistSongs.value.map { it.id })
        assertEquals("next", model.continuation)
        assertFalse(model.isLoading.value)

        continuationResponse = """{"responseContext":{},"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${song.replace("song-1", "song-2").replace("set-1", "set-2")}]}}]}"""
        model.getContinuation("next")
        assertEquals(3, requests.get())
        assertEquals(listOf("song-1", "song-2"), model.playlistSongs.value.map { it.id })
        assertNull(model.continuation)
    }

    @Test fun incompleteContinuationKeepsSongsAndTokenForRetry() = runBlocking {
        val model = readyModel()
        continuationResponse = continuationItems("${song.replace("song-1", "song-2").replace("set-1", "set-2")},{}")
        assertFalse(model.getContinuation("next"))
        assertEquals(listOf("song-1"), model.playlistSongs.value.map { it.id })
        assertEquals("next", model.continuation)
        continuationResponse = continuationItems(song.replace("song-1", "song-2").replace("set-1", "set-2"))
        assertTrue(model.getContinuation("next"))
        assertEquals(listOf("song-1", "song-2"), model.playlistSongs.value.map { it.id })
    }

    @Test fun repeatedContinuationCannotAppendAndKeepBulkLoadingForever() = runBlocking {
        val model = readyModel()
        continuationResponse = continuationItems("${song.replace("song-1", "song-2").replace("set-1", "set-2")},${token("next")}")
        assertFalse(model.getContinuation("next"))
        assertEquals(listOf("song-1"), model.playlistSongs.value.map { it.id })
        assertEquals("next", model.continuation)
    }

    @Test fun consumedContinuationCannotAppendTheSameOccurrenceAgain() = runBlocking {
        val model = readyModel()
        continuationResponse = continuationItems("${song.replace("song-1", "song-2").replace("set-1", "set-2")},${token("last")}")
        assertTrue(model.getContinuation("next"))
        assertFalse(model.getContinuation("next"))
        assertEquals(2, requests.get())
        assertEquals(listOf("song-1", "song-2"), model.playlistSongs.value.map { it.id })
        assertEquals("last", model.continuation)
    }

    @Test fun concurrentRequestsForOneTokenAppendExactlyOnePage() = runBlocking {
        val model = readyModel()
        continuationResponse = continuationItems(song.replace("song-1", "song-2").replace("set-1", "set-2"))
        continuationEntered = CountDownLatch(1)
        continuationRelease = CountDownLatch(1)
        val outcomes = kotlinx.coroutines.coroutineScope {
            val first = async(Dispatchers.IO) { model.getContinuation("next") }
            try {
                assertTrue("First HTTP request did not enter", continuationEntered!!.await(5, TimeUnit.SECONDS))
                val second = async(start = CoroutineStart.UNDISPATCHED) { model.getContinuation("next") }
                continuationRelease!!.countDown()
                listOf(first.await(), second.await())
            } finally {
                continuationRelease!!.countDown()
            }
        }
        assertEquals(listOf(false, true), outcomes.sorted())
        assertEquals(2, requests.get())
        assertEquals(listOf("song-1", "song-2"), model.playlistSongs.value.map { it.id })
        assertNull(model.continuation)
    }

    @Test fun fullSourceAcrossPagesKeepsRepeatedVideosWithDifferentMembershipIds() = runBlocking {
        initialResponse = initial.replace(song, (0..49).joinToString(",") { song.replace("set-1", "source-$it") })
        continuationResponse = continuationItems(song.replace("set-1", "source-50"))
        val page = YouTube.playlist("PLfixture").completed().getOrThrow()
        assertEquals(2, requests.get())
        assertEquals((0..50).map { "source-$it" }, page.songs.map { it.setVideoId })
        assertEquals(List(51) { "song-1" }, database.preparePlaylistAddition(page))
    }

    @Test fun duplicatedSourceMembershipAcrossPagesFailsBeforeMetadataInsertion() = runBlocking {
        initialResponse = initial.replace(song, (0..49).joinToString(",") { song.replace("set-1", "source-$it") })
        continuationResponse = continuationItems(song.replace("set-1", "source-49"))
        val page = YouTube.playlist("PLfixture").completed().getOrThrow()
        assertTrue(runCatching { database.preparePlaylistAddition(page) }.isFailure)
        assertEquals(2, requests.get())
        assertNull(database.song("song-1").first())
    }

    private suspend fun readyModel(): OnlinePlaylistViewModel {
        val model = OnlinePlaylistViewModel(SavedStateHandle(mapOf("playlistId" to "PLfixture")), database).also { viewModel = it }
        withTimeout(5_000) { model.playlistSongs.filter { it.isNotEmpty() }.first() }
        withTimeout(5_000) { while (model.isLoading.value) delay(10) }
        return model
    }

    private fun continuationItems(items: String) = """{"responseContext":{},"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[$items]}}]}"""

    private fun token(value: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$value"}}}}"""

    private val song = """{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Fixture song"}]}}}],"playlistItemData":{"playlistSetVideoId":"set-1","videoId":"song-1"},"thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://example.invalid/song.jpg","width":120,"height":120}]}}}}}"""
    private val initial = """{"responseContext":{},"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[{"musicResponsiveHeaderRenderer":{"title":{"runs":[{"text":"Fixture"}]},"subtitle":{"runs":[]},"buttons":[]}}]}}}}],"secondaryContents":{"sectionListRenderer":{"contents":[{"musicPlaylistShelfRenderer":{"collapsedItemCount":0,"contents":[$song,{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}]}}]}}}}}"""
}
