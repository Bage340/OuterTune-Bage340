package com.dd3boh.outertune.viewmodels

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.models.ItemsPage
import com.zionhuang.innertube.InnerTube
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.YouTubeLocale
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class ArtistItemsContinuationTest {
    private lateinit var innerTube: InnerTube
    private lateinit var originalClient: HttpClient
    private lateinit var fixtureClient: HttpClient
    private lateinit var originalLocale: YouTubeLocale
    private var viewModel: ArtistItemsViewModel? = null
    private val requests = AtomicInteger()
    private var entered: CountDownLatch? = null
    private var release: CountDownLatch? = null
    @Volatile private var continuation = continued(row("second"))
    @Volatile private var initialResponse: String? = null
    @Volatile private var delayInitial = false
    @Volatile private var albumResponse: String? = null
    @Volatile private var delayAlbum = false
    @Volatile private var otherAlbumResponse: String? = null

    @Before fun interceptTransport() {
        originalLocale = YouTube.locale
        innerTube = YouTube::class.java.getDeclaredField("innerTube").apply { isAccessible = true }.get(YouTube) as InnerTube
        val field = InnerTube::class.java.getDeclaredField("httpClient").apply { isAccessible = true }
        originalClient = field.get(innerTube) as HttpClient
        fixtureClient = HttpClient(OkHttp) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
            engine {
                addInterceptor { chain ->
                    requests.incrementAndGet()
                    val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
                    val input = Json.parseToJsonElement(body).jsonObject
                    val isContinuation = input.containsKey("continuation")
                    val browseId = input["browseId"]?.jsonPrimitive?.content
                    val isAlbum = browseId == "VLalbum-fixture" || browseId == "VLalbum-fixture-other"
                    val payload = when {
                        browseId == "VLalbum-fixture" -> checkNotNull(albumResponse)
                        browseId == "VLalbum-fixture-other" -> checkNotNull(otherAlbumResponse)
                        isContinuation -> continuation
                        else -> initialResponse ?: initial
                    }
                    if (isContinuation || delayInitial || isAlbum && delayAlbum) {
                        entered?.countDown()
                        check(release?.await(5, TimeUnit.SECONDS) != false)
                    }
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("Fixture").header("Content-Type", "application/json")
                        .body(payload.toResponseBody("application/json".toMediaType())).build()
                }
            }
        }
        field.set(innerTube, fixtureClient)
    }

    @After fun restoreTransport() {
        release?.countDown()
        viewModel?.viewModelScope?.cancel()
        YouTube.locale = originalLocale
        InnerTube::class.java.getDeclaredField("httpClient").apply { isAccessible = true }.set(innerTube, originalClient)
        fixtureClient.close()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun repeatedLoadingGestureMakesOnlyOneRequestForTheToken() = runBlocking {
        val model = readyModel()
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        try {
            model.loadMore()
            pumpUntil { entered!!.count == 0L }
            model.loadMore()
            repeat(10) { shadowOf(Looper.getMainLooper()).idle(); delay(10) }
            assertEquals(2, requests.get())
        } finally { release!!.countDown() }
        finish(model)
        assertEquals(listOf("first", "second"), model.itemsPage.value!!.items.map { it.id })
    }

    @Test fun delayedOldSnapshotCannotOverwriteAReplacementPage() = runBlocking {
        val model = readyModel()
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        try {
            model.loadMore()
            pumpUntil { entered!!.count == 0L }
            val replacement = ItemsPage(emptyList(), "replacement-token")
            model.itemsPage.value = replacement
            release!!.countDown()
            finish(model)
            assertSame(replacement, model.itemsPage.value)
        } finally { release!!.countDown() }
    }

    @Test fun partialPageKeepsAcceptedItemsAndTokenForAnExplicitRetry() = runBlocking {
        val model = readyModel()
        continuation = continued("${row("second")},{}")
        model.loadMore()
        finish(model)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        assertEquals("next", model.itemsPage.value!!.continuation)
        continuation = continued(row("second"))
        model.retry()
        finish(model)
        assertEquals(listOf("first", "second"), model.itemsPage.value!!.items.map { it.id })
        assertNull(model.itemsPage.value!!.continuation)
        assertEquals(3, requests.get())
    }

    @Test fun repeatedNextTokenCannotAppendAndKeepLoadingForever() = runBlocking {
        val model = readyModel()
        continuation = continued("${row("second")},$next")
        model.loadMore()
        finish(model)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        assertEquals("next", model.itemsPage.value!!.continuation)
    }

    @Test fun failedRequestReleasesTheGuardAndKeepsTheTokenForRetry() = runBlocking {
        val model = readyModel()
        continuation = """{"responseContext":{}}"""
        model.loadMore()
        finish(model)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        assertEquals("next", model.itemsPage.value!!.continuation)
        continuation = continued(row("second"))
        model.retry()
        finish(model)
        assertEquals(listOf("first", "second"), model.itemsPage.value!!.items.map { it.id })
        assertEquals(3, requests.get())
    }

    @Test fun returningToAnEarlierConsumedTokenDoesNotAppendAnotherPage() = runBlocking {
        val model = readyModel()
        continuation = continued("${row("second")},${next.replace("next", "later")}")
        model.loadMore()
        finish(model)
        assertEquals("later", model.itemsPage.value!!.continuation)
        continuation = continued("${row("third")},$next")
        model.loadMore()
        finish(model)
        assertEquals(listOf("first", "second"), model.itemsPage.value!!.items.map { it.id })
        assertEquals("later", model.itemsPage.value!!.continuation)
    }

    @Test fun initialFailureHasAnExplicitRetryInsteadOfAnEndlessLoadingState() = runBlocking {
        initialResponse = """{"responseContext":{}}"""
        val model = createModel()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.ERROR, model.loadState.value.phase)
        assertTrue(model.loadState.value.initial)
        assertTrue(model.loadState.value.canRetry)
        assertNull(model.itemsPage.value)
        initialResponse = initial
        model.retry()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.READY, model.loadState.value.phase)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        assertEquals(2, requests.get())
    }

    @Test fun initialPartialShowsAvailableRowsButDoesNotAutomaticallyPage() = runBlocking {
        initialResponse = initial.replace("\"contents\":[${row("first")},", "\"contents\":[${row("first")},{},")
        val model = createModel()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.PARTIAL, model.loadState.value.phase)
        assertTrue(model.loadState.value.initial)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        model.loadMore()
        finish(model)
        assertEquals(1, requests.get())
        initialResponse = initial.replace("first", "replacement")
        model.retry()
        finish(model)
        assertEquals(listOf("replacement"), model.itemsPage.value!!.items.map { it.id })
        assertEquals(ArtistItemsLoadPhase.READY, model.loadState.value.phase)
    }

    @Test fun partialContinuationStopsAutomaticRetriesAndDeduplicatesExplicitRetryGestures() = runBlocking {
        val model = readyModel()
        continuation = continued("${row("second")},{}")
        model.loadMore()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.PARTIAL, model.loadState.value.phase)
        assertFalse(model.loadState.value.initial)
        repeat(3) { model.loadMore() }
        finish(model)
        assertEquals(2, requests.get())
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        continuation = continued(row("second"))
        try {
            repeat(3) { model.retry() }
            pumpUntil { entered!!.count == 0L }
            assertEquals(ArtistItemsLoadPhase.LOADING_MORE, model.loadState.value.phase)
            assertFalse(model.loadState.value.canRetry)
            release!!.countDown()
            finish(model)
            assertEquals(3, requests.get())
            assertEquals(listOf("first", "second"), model.itemsPage.value!!.items.map { it.id })
        } finally { release!!.countDown() }
    }

    @Test fun recognizedEmptyInitialIsNotAnErrorOrLoadingState() = runBlocking {
        initialResponse = initial.replace("${row("first")},$next", "")
        val model = createModel()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.EMPTY, model.loadState.value.phase)
        assertFalse(model.loadState.value.canRetry)
        assertTrue(model.itemsPage.value!!.items.isEmpty())
        model.retry()
        finish(model)
        assertEquals(1, requests.get())
    }

    @Test fun failedInitialRetryDoesNotEraseAlreadyDisplayedPartialRows() = runBlocking {
        initialResponse = initial.replace("\"contents\":[${row("first")},", "\"contents\":[${row("first")},{},")
        val model = createModel()
        finish(model)
        val previous = model.itemsPage.value
        initialResponse = """{"responseContext":{}}"""
        model.retry()
        finish(model)
        assertSame(previous, model.itemsPage.value)
        assertEquals(ArtistItemsLoadPhase.ERROR, model.loadState.value.phase)
        assertTrue(model.loadState.value.initial)
    }

    @Test fun zeroRecognizedRowsOnSameScopePartialRetryDoesNotReplacePositiveRows() = runBlocking {
        initialResponse = initial.replace("${row("first")},", "${row("first")},{},")
        val model = readyModel()
        val previous = model.itemsPage.value
        assertEquals(ArtistItemsLoadPhase.PARTIAL, model.loadState.value.phase)
        assertEquals(listOf("first"), previous!!.items.map { it.id })

        initialResponse = initial.replace(row("first"), "{}")
        model.retry()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.PARTIAL, model.loadState.value.phase)
        assertSame(previous, model.itemsPage.value)
        assertTrue(model.loadState.value.initial)
        model.loadMore()
        finish(model)
        assertEquals(2, requests.get())
    }

    @Test fun acceptedTerminalEmptyRetrySupersedesPositiveRowsInsteadOfKeepingStaleState() = runBlocking {
        initialResponse = initial.replace(row("first"), "${row("first")},{}")
        val model = readyModel()
        assertEquals(ArtistItemsLoadPhase.PARTIAL, model.loadState.value.phase)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        initialResponse = initial.replace("${row("first")},$next", "")
        model.retry()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.EMPTY, model.loadState.value.phase)
        assertTrue(model.itemsPage.value!!.items.isEmpty())
        assertFalse(model.loadState.value.canRetry)
        assertEquals(2, requests.get())
    }

    @Test fun partialRetryUnderNewContextCannotRetainOldPositives() = runBlocking {
        val model = readyModel()
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        val originalGeneration = model.shownContextGeneration.value
        changeRegion()
        pumpUntil { model.loadState.value.phase == ArtistItemsLoadPhase.OUTDATED }
        initialResponse = initial.replace(row("first"), "{}")
        model.retry()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.PARTIAL, model.loadState.value.phase)
        assertTrue(model.itemsPage.value!!.items.isEmpty())
        assertNotEquals(originalGeneration, model.shownContextGeneration.value)
        assertEquals(2, requests.get())
    }

    @Test fun explicitBlankInitialCursorNeverStartsAContinuation() = runBlocking {
        initialResponse = initial.replace(next, next.replace("next", " "))
        val model = readyModel()
        assertEquals(ArtistItemsLoadPhase.PARTIAL, model.loadState.value.phase)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        assertNull(model.itemsPage.value!!.continuation)
        repeat(3) { model.loadMore() }
        finish(model)
        assertEquals(1, requests.get())
    }

    @Test fun retryWhileContinuationIsLoadingDoesNotStartAnotherRequest() = runBlocking {
        val model = readyModel()
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        try {
            model.loadMore()
            pumpUntil { entered!!.count == 0L }
            repeat(3) { model.retry(); model.loadMore() }
            repeat(10) { shadowOf(Looper.getMainLooper()).idle(); delay(10) }
            assertEquals(2, requests.get())
        } finally { release!!.countDown() }
        finish(model)
    }

    @Test fun emptyInitialWithTokenAndEmptyTerminalContinuationShowsEmpty() = runBlocking {
        initialResponse = initial.replace("${row("first")},", "")
        val model = readyModel()
        assertEquals(ArtistItemsLoadPhase.READY, model.loadState.value.phase)
        continuation = continued("")
        model.loadMore()
        finish(model)
        assertTrue(model.itemsPage.value!!.items.isEmpty())
        assertNull(model.itemsPage.value!!.continuation)
        assertEquals(ArtistItemsLoadPhase.EMPTY, model.loadState.value.phase)
        assertFalse(model.loadState.value.canRetry)
    }

    @Test fun initialPageBudgetStopsBeforeAnotherRequest() = runBlocking {
        val model = createModel(maxPages = 1)
        finish(model)
        assertEquals(ArtistItemsLoadPhase.LIMIT, model.loadState.value.phase)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        repeat(3) { model.loadMore(); model.retry() }
        finish(model)
        assertEquals(1, requests.get())
        assertFalse(model.loadState.value.canRetry)
    }

    @Test fun exactItemAndPageLimitsAllowATerminalPage() = runBlocking {
        val model = createModel(maxPages = 2, maxItems = 2)
        finish(model)
        model.loadMore()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.READY, model.loadState.value.phase)
        assertEquals(listOf("first", "second"), model.itemsPage.value!!.items.map { it.id })
        assertNull(model.itemsPage.value!!.continuation)
    }

    @Test fun itemOverflowKeepsAcceptedPageAndCannotAutoRetryForever() = runBlocking {
        val model = createModel(maxItems = 1)
        finish(model)
        val previous = model.itemsPage.value
        model.loadMore()
        finish(model)
        assertSame(previous, model.itemsPage.value)
        assertEquals(ArtistItemsLoadPhase.LIMIT, model.loadState.value.phase)
        repeat(3) { model.loadMore(); model.retry() }
        finish(model)
        assertEquals(2, requests.get())
    }

    @Test fun rawDuplicateRowsCountTowardTheBudgetBeforeDisplayDeduplication() = runBlocking {
        initialResponse = initial.replace(row("first"), "${row("first")},${row("first")}")
        val model = createModel(maxItems = 2)
        finish(model)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
        model.loadMore()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.LIMIT, model.loadState.value.phase)
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })
    }

    @Test fun oversizedInitialPageIsNotSilentlyTruncatedOrPublished() = runBlocking {
        initialResponse = initial.replace(row("first"), "${row("first")},${row("second")}")
        val model = createModel(maxItems = 1)
        finish(model)
        assertEquals(ArtistItemsLoadPhase.LIMIT, model.loadState.value.phase)
        assertNull(model.itemsPage.value)
        assertTrue(model.loadState.value.initial)
        assertFalse(model.loadState.value.canRetry)
    }

    @Test fun acceptedPageCapDoesNotFetchAThirdPage() = runBlocking {
        val model = createModel(maxPages = 2)
        finish(model)
        continuation = continued("${row("second")},${next.replace("next", "later")}")
        model.loadMore()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.LIMIT, model.loadState.value.phase)
        assertEquals("later", model.itemsPage.value!!.continuation)
        assertEquals(listOf("first", "second"), model.itemsPage.value!!.items.map { it.id })
        model.loadMore()
        finish(model)
        assertEquals(2, requests.get())
    }

    @Test fun invalidLimitsAreRejectedBeforeAnyRequest() {
        for ((pages, items) in listOf(0 to 1, 1 to 0, -1 to 1, 1001 to 1, 1 to 100001)) {
            assertThrows(IllegalArgumentException::class.java) { createModel(pages, items) }
        }
        assertEquals(0, requests.get())
    }

    @Test fun changingContextBeforePagingNeverSendsOldContinuationAndReloadsOnlyExplicitly() = runBlocking {
        val model = readyModel()
        changeRegion()
        model.loadMore()
        finish(model)
        assertEquals(ArtistItemsLoadPhase.OUTDATED, model.loadState.value.phase)
        assertEquals(1, requests.get())
        assertEquals(listOf("first"), model.itemsPage.value!!.items.map { it.id })

        initialResponse = initial.replace("first", "replacement")
        model.retry()
        finish(model)
        assertEquals(2, requests.get())
        assertEquals(listOf("replacement"), model.itemsPage.value!!.items.map { it.id })
        assertEquals(YouTube.artistCatalogContextGeneration.value, model.shownContextGeneration.value)
    }

    @Test fun oldContinuationIsDiscardedEvenWhenContextReturnsToItsOriginalValue() = runBlocking {
        val model = readyModel()
        val previous = model.itemsPage.value
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        try {
            model.loadMore()
            pumpUntil { entered!!.count == 0L }
            changeRegion()
            YouTube.locale = originalLocale
        } finally { release!!.countDown() }
        finish(model)
        assertSame(previous, model.itemsPage.value)
        assertEquals(ArtistItemsLoadPhase.OUTDATED, model.loadState.value.phase)
        assertEquals(2, requests.get())
    }

    @Test fun lateInitialResponseFromOldContextIsNeverPublished() = runBlocking {
        delayInitial = true
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        val model = createModel()
        try {
            pumpUntil { entered!!.count == 0L }
            changeRegion()
        } finally { release!!.countDown() }
        finish(model)
        assertNull(model.itemsPage.value)
        assertNull(model.shownContextGeneration.value)
        assertEquals(ArtistItemsLoadPhase.OUTDATED, model.loadState.value.phase)
    }

    @Test fun changingContextDuringContinuationKeepsAcceptedRowsAndDoesNotReplay() = runBlocking {
        val model = readyModel()
        val previous = model.itemsPage.value
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        try {
            model.loadMore()
            pumpUntil { entered!!.count == 0L }
            changeRegion()
        } finally { release!!.countDown() }
        finish(model)
        assertSame(previous, model.itemsPage.value)
        assertEquals(ArtistItemsLoadPhase.OUTDATED, model.loadState.value.phase)
        assertEquals(2, requests.get())
    }

    @Test fun cancelledContinuationCannotPublishItsResponse() = runBlocking {
        val model = readyModel()
        val previous = model.itemsPage.value
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        try {
            model.loadMore()
            pumpUntil { entered!!.count == 0L }
            model.viewModelScope.cancel()
        } finally { release!!.countDown() }
        pumpUntil { !model.requestInFlight }
        assertSame(previous, model.itemsPage.value)
    }

    private fun changeRegion() {
        YouTube.locale = originalLocale.copy(gl = if (originalLocale.gl == "CA") "US" else "CA")
    }

    private fun createModel(maxPages: Int? = null, maxItems: Int? = null): ArtistItemsViewModel {
        val saved = SavedStateHandle(mapOf("artistId" to "UCfixture", "browseId" to "UCfixture", "params" to "fixture"))
        return (if (maxPages == null && maxItems == null) ArtistItemsViewModel(saved)
            else ArtistItemsViewModel(saved, maxPages ?: 1000, maxItems ?: 100000)).also { viewModel = it }
    }

    private suspend fun readyModel(): ArtistItemsViewModel {
        val model = createModel()
        pumpUntil { model.itemsPage.value != null }
        finish(model)
        return model
    }

    private suspend fun finish(model: ArtistItemsViewModel) = pumpUntil {
        !model.requestInFlight && model.loadState.value.phase != ArtistItemsLoadPhase.LOADING
    }

    private suspend fun pumpUntil(condition: () -> Boolean) = withTimeout(5_000) {
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) break
            delay(10)
        }
    }

    private fun row(identity: String) = """{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Recording"}]}}}],"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"3:00"}]}}}],"playlistItemData":{"videoId":"$identity"},"thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"fixture-thumbnail","width":120,"height":120}]}}}}}"""
    private fun continued(items: String) = """{"responseContext":{},"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[$items]}}]}"""
    private val next = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}"""
    private val initial = """{"responseContext":{},"header":{"musicHeaderRenderer":{"title":{"runs":[{"text":"Fixture"}]}}},"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[{"musicPlaylistShelfRenderer":{"collapsedItemCount":0,"contents":[${row("first")},$next]}}]}}}}]}}}"""
}
