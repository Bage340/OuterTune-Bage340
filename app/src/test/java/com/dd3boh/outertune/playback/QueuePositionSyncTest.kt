package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueuePositionSyncTest {
    @Test
    fun naturalEndPersistsAReplayablePositionForTheSameShuffledOccurrence() {
        val queue = MultiQueueObject(42, "Ended fixture",
            listOf("repeat", "middle", "repeat").mapIndexed { index, id -> item(id).copy(shuffleIndex = listOf(2,0,1)[index]) }.toMutableList(),
            shuffled = true, queuePos = 2, lastSongPos = 9000, index = 0)
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getCurrentMediaItem" -> queue.queue[2].toMediaItem()
                "getMediaItemCount" -> 3
                "getCurrentMediaItemIndex" -> 1
                "getCurrentPosition" -> 300999L
                "getPlaybackState" -> Player.STATE_ENDED
                else -> error("Unexpected Player operation: ${method.name}")
            }
        } as Player
        val writes = mutableListOf<QueueSaveSnapshot>()
        val board = QueueBoard(playback = { player }, queues = mutableListOf(queue), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        board.syncCurrentPosition()
        assertEquals(2, writes.single().queues.single().queuePos)
        assertEquals(0L, writes.single().queues.single().lastSongPos)
        assertTrue(writes.single().queues.single().shuffled)
        assertTrue(writes.single().members.isEmpty())
    }

    @Test
    fun pausedSeekPublishesTheNewPositionWithoutRewritingMembers() = withBoard { board, player, writes ->
        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                board.syncCurrentPosition()
            }
        })
        player.seekTo(0, 1250)
        assertEquals(1, writes.size)
        assertEquals(0, writes.single().queues.single().queuePos)
        assertEquals(1250L, writes.single().queues.single().lastSongPos)
        assertTrue(writes.single().members.isEmpty())
        assertEquals(false, player.playWhenReady)
    }

    @Test
    fun anotherOccurrenceOfTheSameIdUsesItsExactRawSlot() = withBoard { board, player, writes ->
        player.seekTo(2, 345)
        board.syncCurrentPosition()
        assertEquals(2, writes.single().queues.single().queuePos)
        assertEquals(345L, writes.single().queues.single().lastSongPos)
        assertEquals("repeat", player.currentMediaItem!!.mediaId)
    }

    @Test
    fun shuffledPositionKeepsPermutationAndRawRepeatedOccurrence() = withBoard(true) { board, player, writes ->
        player.seekTo(1, 321)
        board.syncCurrentPosition()
        val queue = board.getCurrentQueue()!!
        assertEquals(2, queue.queuePos)
        assertEquals(321L, writes.single().queues.single().lastSongPos)
        assertTrue(queue.shuffled)
        assertEquals(listOf(2, 0, 1), queue.queue.map { it.shuffleIndex })
    }

    @Test
    fun identicalPositionDoesNotEnqueueAnotherSnapshot() = withBoard { board, player, writes ->
        board.syncCurrentPosition()
        assertTrue(writes.isEmpty())
        player.seekTo(0, 1250)
        board.syncCurrentPosition()
        board.syncCurrentPosition()
        assertEquals(1, writes.size)
    }

    @Test
    fun incompleteOrUnrelatedTimelineCannotOverwriteTheAcceptedPair() = withBoard { board, player, writes ->
        player.removeMediaItem(2)
        board.syncCurrentPosition()
        player.setMediaItems(List(3) { item("unrelated-$it").toMediaItem() })
        board.syncCurrentPosition()
        assertEquals(0, board.getCurrentQueue()!!.queuePos)
        assertEquals(9000L, board.getCurrentQueue()!!.lastSongPos)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun retiredPositionSyncDoesNotReadPlayerOrPublish() {
        val board = QueueBoard(playback = { error("Retired callback read Player") },
            queues = mutableListOf(), maxQueues = 19,
            persist = { _, _ -> error("Retired callback published") })
        board.retire()
        board.syncCurrentPosition()
    }

    private fun withBoard(shuffled: Boolean = false, check: (QueueBoard, ExoPlayer, MutableList<QueueSaveSnapshot>) -> Unit) {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        val writes = mutableListOf<QueueSaveSnapshot>()
        val queue = MultiQueueObject(42, "Position fixture",
            listOf("repeat", "middle", "repeat").mapIndexed { index, id -> item(id).copy(shuffleIndex = listOf(2,0,1)[index]) }.toMutableList(),
            shuffled = shuffled, queuePos = 0, lastSongPos = 9000, index = 0)
        val board = QueueBoard(playback = { player }, queues = mutableListOf(queue), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        try {
            board.setCurrQueue(queue)
            writes.clear()
            check(board, player, writes)
        } finally { player.release() }
    }

    private fun item(id: String) = MediaMetadata(id, id, emptyList(), 300, genre = null)
}
