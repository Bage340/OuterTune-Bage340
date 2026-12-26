package com.dd3boh.outertune.playback

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueResumptionTest {
    @Test
    fun durationRoundedDownToSecondsKeepsItsLastFractionalSecond() {
        val queue = queue().copy(lastSongPos = 213500,
            queue = queue().queue.map { it.copy(duration = 213) }.toMutableList())
        assertEquals(213500L, playbackResumptionItems(ResumptionPlayer(false).player, queue).startPositionMs)
        assertEquals(213500L, metadataResumptionItem(queue).startPositionMs)
    }

    @Test
    fun stalePastEndOrNegativePositionCannotBeUsedForSystemResumption() {
        for (position in listOf(243983L, 214000L, -1L)) {
            val queue = queue().copy(lastSongPos = position,
                queue = queue().queue.map { it.copy(duration = 213) }.toMutableList())
            val result = playbackResumptionItems(ResumptionPlayer(false).player, queue)
            assertEquals(C.TIME_UNSET, result.startPositionMs)
            assertEquals(3, result.startIndex)
            assertEquals(listOf(2,0,3,1), queue.queue.map { it.shuffleIndex })
            assertTrue(queue.shuffled)
        }
    }

    @Test
    fun metadataResumptionDoesNotAdvertiseAnInvalidSavedTime() {
        val queue = queue().copy(lastSongPos = 243983,
            queue = queue().queue.map { it.copy(duration = 213) }.toMutableList())
        assertEquals(C.TIME_UNSET, metadataResumptionItem(queue).startPositionMs)
    }

    @Test
    fun validPositionAndUnknownDurationKeepTheirSavedTime() {
        for ((duration, position) in listOf(213 to 212999L, 0 to 243983L, -1 to 243983L)) {
            val queue = queue().copy(lastSongPos = position,
                queue = queue().queue.map { it.copy(duration = duration) }.toMutableList())
            assertEquals(position, playbackResumptionItems(ResumptionPlayer(false).player, queue).startPositionMs)
            assertEquals(position, metadataResumptionItem(queue).startPositionMs)
        }
    }

    @Test
    fun completionCannotOverwriteUserSelectionQueuedByTheMainThreadSnapshot() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val ready = MutableStateFlow(false)
        val order = mutableListOf<String>()
        var selection = emptyList<String>()
        var failure: Throwable? = null
        val fixture = ResumptionPlayer(false, onShuffleWrite = {
            Handler(Looper.getMainLooper()).post {
                selection = listOf("new-user-choice")
                order += "user"
            }
        })
        try {
            val future = playbackResumptionFuture(scope, ready, fixture.player, ::queue)
            Futures.addCallback(future, object : FutureCallback<MediaItemsWithStartPosition> {
                override fun onSuccess(result: MediaItemsWithStartPosition) {
                    selection = result.mediaItems.map { it.mediaId }
                    order += "completion"
                }
                override fun onFailure(error: Throwable) { failure = error }
            }, Executor { command ->
                if (Looper.myLooper() == Looper.getMainLooper()) command.run()
                else Handler(Looper.getMainLooper()).post(command)
            })
            ready.value = true
            await { future.isDone && (failure != null || order.size == 2) }
            failure?.let { throw AssertionError(it) }
            assertEquals(listOf("completion", "user"), order)
            assertEquals(listOf("new-user-choice"), selection)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancellingOwnerWhileWaitingForInitializationPreventsAnyPlayerMutation() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val ready = MutableStateFlow(false)
        val fixture = ResumptionPlayer(false)
        val future = playbackResumptionFuture(scope, ready, fixture.player) { error("cancelled owner must not read queue") }
        assertFalse(future.isDone)
        scope.cancel()
        await { future.isDone }
        assertTrue(future.isCancelled)
        ready.value = true
        ShadowLooper.idleMainLooper()
        assertTrue(fixture.shuffleWrites.isEmpty())
    }

    @Test
    fun systemResumptionRestoresModeAndRepeatedCurrentOccurrenceWithoutReshuffling() {
        val queue = queue()
        val fixture = ResumptionPlayer(false)

        val result = playbackResumptionItems(fixture.player, queue)

        assertTrue(fixture.shuffled)
        assertEquals(listOf(true), fixture.shuffleWrites)
        assertEquals(listOf("middle", "end", "repeat", "repeat"), result.mediaItems.map { it.mediaId })
        assertEquals(3, result.startIndex)
        assertEquals(12_345L, result.startPositionMs)
        assertEquals(listOf(2, 0, 3, 1), queue.queue.map { it.shuffleIndex })
        assertEquals(2, queue.queuePos)
    }

    @Test
    fun explicitUserDisableIsRestoredWithoutChangingOrder() {
        val queue = queue().apply { shuffled = false }
        val fixture = ResumptionPlayer(true)
        val result = playbackResumptionItems(fixture.player, queue)

        assertFalse(fixture.shuffled)
        assertEquals(listOf(false), fixture.shuffleWrites)
        assertEquals(listOf("repeat", "middle", "repeat", "end"), result.mediaItems.map { it.mediaId })
        assertEquals(2, result.startIndex)
    }

    @Test
    fun alreadyMatchingModeDoesNotIssueAnotherShuffleCommand() {
        val fixture = ResumptionPlayer(true)
        playbackResumptionItems(fixture.player, queue())
        assertTrue(fixture.shuffleWrites.isEmpty())
    }

    @Test
    fun metadataOnlyResumptionReturnsCurrentItemAtSingletonIndexZero() {
        val queue = queue()
        val result = metadataResumptionItem(queue)

        assertEquals(listOf("repeat"), result.mediaItems.map { it.mediaId })
        assertEquals(0, result.startIndex)
        assertEquals(12_345L, result.startPositionMs)
        assertTrue(queue.shuffled)
        assertEquals(listOf(2, 0, 3, 1), queue.queue.map { it.shuffleIndex })
    }

    @Test
    fun invalidSavedPositionIsRepairedWithoutDisablingOrReorderingShuffle() {
        val queue = queue().apply { queuePos = -1 }
        val result = playbackResumptionItems(ResumptionPlayer(false).player, queue)

        assertEquals(0, result.startIndex)
        assertTrue(queue.shuffled)
        assertEquals(listOf(2, 0, 3, 1), queue.queue.map { it.shuffleIndex })
    }

    @Test
    fun absentAndEmptyQueuesDoNotChangePlayerModeOrThrow() {
        for (queue in listOf(null, queue().copy(queue = mutableListOf()))) {
            val fixture = ResumptionPlayer(true)
            val result = playbackResumptionItems(fixture.player, queue)
            assertTrue(result.mediaItems.isEmpty())
            assertEquals(C.INDEX_UNSET, result.startIndex)
            assertTrue(fixture.shuffleWrites.isEmpty())
            assertTrue(metadataResumptionItem(queue).mediaItems.isEmpty())
        }
    }

    @Test
    fun userSelectionThatLoadedDuringResumptionWinsOverSavedQueue() {
        val live = listOf(MediaItem.Builder().setMediaId("new-first").build(), MediaItem.Builder().setMediaId("new-current").build())
        val fixture = ResumptionPlayer(false, live, 1, 4321)
        val result = playbackResumptionItems(fixture.player, queue())

        assertEquals(live, result.mediaItems)
        assertEquals(1, result.startIndex)
        assertEquals(4321L, result.startPositionMs)
        assertFalse(fixture.shuffled)
        assertTrue(fixture.shuffleWrites.isEmpty())
    }

    private fun queue() = MultiQueueObject(
        id = 1, title = "owned-resumption", queue = listOf("repeat", "middle", "repeat", "end").mapIndexed { index, id ->
            MediaMetadata(id, id, emptyList(), 300, genre = null, shuffleIndex = listOf(2, 0, 3, 1)[index])
        }.toMutableList(), shuffled = true, queuePos = 2, lastSongPos = 12_345, index = 0,
    )

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            if (condition()) return
            Thread.sleep(1)
        }
        throw AssertionError("Resumption future did not complete within bound")
    }

    private class ResumptionPlayer(
        var shuffled: Boolean,
        live: List<MediaItem> = emptyList(),
        index: Int = 0,
        position: Long = 0,
        onShuffleWrite: () -> Unit = {},
    ) {
        val shuffleWrites = mutableListOf<Boolean>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, arguments ->
            when (method.name) {
                "getCurrentMediaItem" -> live.getOrNull(index)
                "getShuffleModeEnabled" -> shuffled
                "setShuffleModeEnabled" -> {
                    shuffled = arguments!![0] as Boolean
                    shuffleWrites += shuffled
                    onShuffleWrite()
                    null
                }
                "getMediaItemCount" -> live.size
                "getMediaItemAt" -> live[arguments!![0] as Int]
                "getCurrentMediaItemIndex" -> index
                "getCurrentPosition" -> position
                else -> error("Unexpected player operation: ${method.name}")
            }
        } as Player
    }
}
