package com.dd3boh.outertune

import android.net.Uri
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.response.ExactMusicLinkMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class MusicLinkResolverTest {
    private val exact = SongItem("fixture0001", "same title", emptyList(), thumbnail = "")
    private val sameName = exact.copy(id = "fixture0002")

    @Test fun ownLinkAndShortLinkOnly() {
        assertTrue(isMusicLink(Uri.parse("https://music.youtube.com/watch?v=fixture0001")))
        assertTrue(isMusicLink(Uri.parse("https://youtu.be/fixture0001")))
        assertFalse(isMusicLink(Uri.parse("https://music.youtube.com.invalid/watch?v=fixture0001")))
        assertFalse(isMusicLink(Uri.parse("file://music.youtube.com/watch?v=fixture0001")))
    }

    @Test fun appBoundaryDoesNotAcceptAnotherRecordingWithSameTitle() = runBlocking {
        assertEquals(ExactMusicLinkMetadata.Found(exact),
            resolveExactMusicLink(exact.id) { Result.success(ExactMusicLinkMetadata.Found(exact)) }.getOrThrow())
        assertEquals(ExactMusicLinkMetadata.Incomplete,
            resolveExactMusicLink(exact.id) { Result.success(ExactMusicLinkMetadata.Found(sameName)) }.getOrThrow())
        assertEquals(ExactMusicLinkMetadata.InvalidLink,
            resolveExactMusicLink("bad input") { error("must not request anything") }.getOrThrow())
    }

    @Test fun catalogDenialAndNoExactMatchRemainDistinct() = runBlocking {
        for (result in listOf(ExactMusicLinkMetadata.Unavailable, ExactMusicLinkMetadata.NotFound, ExactMusicLinkMetadata.Incomplete)) {
            var delivered: ExactMusicLinkMetadata? = null
            deliverCurrentMusicLink(exact.id, { true }, { Result.success(result) }) { delivered = it.getOrThrow() }
            assertEquals(result, delivered)
        }
    }

    @Test fun expiredUiIntentCannotDeliverALateExactRecord() = runBlocking {
        val flight = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var current = true
        var delivered = false
        val dispatch = async {
            deliverCurrentMusicLink(exact.id, { current }, {
                flight.complete(Unit)
                finish.await()
                Result.success(ExactMusicLinkMetadata.Found(exact))
            }) { delivered = true }
        }
        flight.await()
        current = false
        finish.complete(Unit)
        dispatch.await()
        assertFalse(delivered)
        deliverCurrentMusicLink(exact.id, { false }, { error("previous intent must not fetch") }) {
            error("previous intent must not deliver")
        }
    }

    @Test fun stalledMetadataEndsInNetworkTimeout() = runBlocking {
        var released = false
        val result = resolveExactMusicLink(exact.id, 30) {
            try { awaitCancellation() } finally { released = true }
        }
        assertTrue(result.exceptionOrNull() is SocketTimeoutException)
        assertTrue(released)
    }

    @Test fun lateButExactQueueMetadataCanMissOnlyTheLinkBudget() = runBlocking {
        var linkCompleted = false
        suspend fun queue() = Result.success(ExactMusicLinkMetadata.Found(exact)).also { delay(80) }
        val tight = resolveExactMusicLink(exact.id, 20) { queue().also { linkCompleted = true } }
        assertTrue(tight.exceptionOrNull() is SocketTimeoutException)
        assertFalse(linkCompleted)
        assertEquals(ExactMusicLinkMetadata.Found(exact), resolveExactMusicLink(exact.id, 1_000) { queue() }.getOrThrow())
    }
}
