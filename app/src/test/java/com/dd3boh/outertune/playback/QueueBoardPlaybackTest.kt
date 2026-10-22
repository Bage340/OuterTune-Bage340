package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueBoardPlaybackTest {
    @Test
    fun existingExtensionCallbackFailureRetainsOnlyTheChangedQueueMembers() {
        for (separateExtension in listOf(false, true)) withBoard { board, player, writes ->
            val original = board.getCurrentQueue()!!
            val title = if (separateExtension) original.title else original.title + " +\u200B"
            val changedId = if (separateExtension) 43L else original.id
            if (separateExtension) {
                board.masterQueues.add(original.copy(id = changedId, title = title + " +\u200B", index = 1,
                    queue = original.queue.map { it.copy() }.toMutableList()))
            } else {
                board.renameQueue(original, title)
            }
            writes.clear()
            val failure = IllegalStateException("Owned existing extension callback failure")
            val failingListener = object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { throw failure }
            }
            player.addListener(failingListener)
            try {
                assertSame(failure, runCatching {
                    board.addQueue(title, listOf(song("appended")), forceInsert = true, delta = false)
                }.exceptionOrNull())
            } finally { player.removeListener(failingListener) }
            assertEquals(1, writes.size)
            assertEquals(setOf(changedId), writes.single().members.keys)
            assertEquals(4, writes.single().members.getValue(changedId).size)
        }
    }

    @Test
    fun extensionCallbackFailureCannotLoseAlreadyAppendedMembers() = withBoard { board, player, writes ->
        val failure = IllegalStateException("Owned extension callback failure")
        val failingListener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { throw failure }
        }
        player.addListener(failingListener)
        try {
            assertSame(failure, runCatching {
                board.addQueue("Queue 42", listOf(song("appended")), forceInsert = true, delta = false)
            }.exceptionOrNull())
        } finally { player.removeListener(failingListener) }
        assertEquals(1, writes.size)
        assertEquals(listOf("repeat", "middle", "repeat", "appended"), writes.single().members.getValue(42).map { it.id })
    }

    @Test
    fun insertingBeforeShuffledCurrentOccurrenceDoesNotSelectAnotherRepeat() = withBoard { board, player, writes ->
        val original = board.getCurrentQueue()!!
        original.shuffled = true
        original.queuePos = 2
        original.queue.forEachIndexed { index, metadata -> metadata.shuffleIndex = listOf(2, 0, 1)[index] }
        val playingOccurrence = original.queue[2]
        board.addSongsToQueue(original, 1, listOf(song("inserted")))
        assertSame("Repeated media IDs must not hide a changed occurrence", playingOccurrence, original.queue[original.queuePos])
        assertEquals(2, original.queuePos)
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(2, writes.single().queues.single().queuePos)
    }

    @Test
    fun callbackFailureStillSavesAcceptedMembersAndReleasesTheBatch() = withBoard { board, player, writes ->
        val failure = IllegalStateException("Owned callback failure")
        val failingListener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { throw failure }
        }
        player.addListener(failingListener)
        try {
            assertSame(failure, runCatching {
                board.addSongsToQueue(board.getCurrentQueue()!!, Int.MAX_VALUE, listOf(song("appended")))
            }.exceptionOrNull())
        } finally { player.removeListener(failingListener) }
        assertEquals(1, writes.size)
        assertEquals(4, writes.single().members.getValue(42).size)
        writes.clear()
        board.renameQueue(board.getCurrentQueue()!!, "After callback failure")
        assertEquals(1, writes.size)
        assertTrue(writes.single().members.isEmpty())
    }

    @Test
    fun bypassAppendUpdatesRealPlayerWithoutPublishingIntermediateState() = withBoard { board, player, writes ->
        val original = board.getCurrentQueue()!!
        board.addSongsToQueue(original, Int.MAX_VALUE, listOf(song("appended")), saveToDb = false)
        assertEquals(4, player.mediaItemCount)
        assertEquals("appended", player.getMediaItemAt(3).mediaId)
        assertTrue("Bypass must include synchronous Player transition saves", writes.isEmpty())
        board.renameQueue(board.getCurrentQueue()!!, "After bypass")
        assertEquals(1, writes.size)
    }

    @Test
    fun ordinaryAppendPublishesOneFullStateDespiteSynchronousPlayerCallbacks() = withBoard { board, player, writes ->
        board.addSongsToQueue(board.getCurrentQueue()!!, Int.MAX_VALUE, listOf(song("appended")))
        assertEquals(4, player.mediaItemCount)
        assertEquals(1, writes.size)
        assertEquals(listOf("repeat", "middle", "repeat", "appended"), writes.single().members.getValue(42).map { it.id })
    }

    @Test
    fun extensionAppendPublishesOnlyFinalRenamedShuffledState() = withBoard { board, player, writes ->
        val updated = board.addQueue("Queue 42", listOf(song("appended")), forceInsert = true, delta = false, shuffled = true)!!
        assertEquals(4, player.mediaItemCount)
        assertEquals(1, writes.size)
        val saved = writes.single()
        assertEquals("Queue 42 +\u200B", saved.queues.single().title)
        assertTrue(saved.queues.single().shuffled)
        assertEquals(4, saved.members.getValue(42).size)
        assertEquals((0..3).toList(), saved.members.getValue(42).map { it.shuffleIndex }.sorted())
        assertEquals(updated.queuePos, saved.queues.single().queuePos)
    }

    private fun withBoard(check: (QueueBoard, ExoPlayer, MutableList<QueueSaveSnapshot>) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val player = ExoPlayer.Builder(context).build()
        val writes = mutableListOf<QueueSaveSnapshot>()
        val original = MultiQueueObject(42, "Queue 42", listOf("repeat", "middle", "repeat")
            .mapIndexed { index, identity -> song(identity).copy(shuffleIndex = index) }.toMutableList(),
            queuePos = 0, index = 0)
        val board = QueueBoard(playback = { player }, queues = mutableListOf(original), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                board.setCurrQueuePosIndex(player.currentMediaItemIndex)
            }
        })
        try { check(board, player, writes) } finally { player.release() }
    }

    private fun song(identity: String) = MediaMetadata(identity, identity, emptyList(), 1, genre = null)
}
