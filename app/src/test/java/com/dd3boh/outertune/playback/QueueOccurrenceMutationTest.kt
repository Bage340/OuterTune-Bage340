package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueOccurrenceMutationTest {
    @Test
    fun reshufflingRepeatedIdsKeepsTheSameRawOccurrenceAndLiveTime() = withBoard { board, player, queue, _ ->
        queue.queue[1] = song("repeat", 0)
        val current = queue.queue[2]
        board.setCurrQueue(queue)
        player.seekTo(2222)
        board.syncCurrentPosition()
        board.shuffleCurrent()
        board.setCurrQueue()
        assertEquals(2, queue.queuePos)
        assertSame(current, player.currentMediaItem!!.localConfiguration!!.tag)
        assertEquals(2222L, player.currentPosition)
    }

    @Test
    fun unshufflingRepeatedIdsKeepsTheSameRawOccurrenceAndLiveTime() = withBoard { board, player, queue, _ ->
        queue.queue[1] = song("repeat", 0)
        val current = queue.queue[2]
        board.setCurrQueue(queue)
        player.seekTo(2222)
        board.syncCurrentPosition()
        board.unShuffleCurrent()
        board.setCurrQueue()
        assertEquals(2, queue.queuePos)
        assertSame(current, player.currentMediaItem!!.localConfiguration!!.tag)
        assertEquals(2222L, player.currentPosition)
    }

    @Test
    fun insertingAnotherRepeatedOccurrenceCannotStealTheCurrentOccurrence() = withBoard { board, player, queue, _ ->
        queue.queue[1] = song("repeat", 0)
        val current = queue.queue[2]
        board.setCurrQueue(queue)
        player.seekTo(2222)
        board.syncCurrentPosition()
        board.addSongsToQueue(queue, 1, listOf(current))
        assertEquals(2, queue.queuePos)
        assertSame(current, player.currentMediaItem!!.localConfiguration!!.tag)
        assertEquals(2222L, player.currentPosition)
    }

    @Test
    fun delayedPreloadTitleKeepsAnExplicitUserRename() = withBoard { board, _, queue, _ ->
        board.renameQueue(queue, "User title")
        assertEquals("User title", board.resolvePreloadTitle(queue.id, "Original", "Remote title"))
        assertEquals(listOf("User title"), board.masterQueues.map { it.title })
    }

    @Test
    fun delayedPreloadTitleCannotMergeWithAnotherQueueOrResurrectADeletedOne() = withBoard { board, _, queue, _ ->
        board.addQueue("Remote title", listOf(song("other", 0)))
        assertEquals("Original", board.resolvePreloadTitle(queue.id, "Original", "Remote title"))
        board.deleteQueue(queue)
        assertNull(board.resolvePreloadTitle(queue.id, "Original", "Late title"))
        assertEquals(listOf("Remote title"), board.masterQueues.map { it.title })
    }

    @Test
    fun switchingAwayCapturesTheLiveTimeOfThePreviousOccurrence() = withBoard { board, player, queue, _ ->
        board.setCurrQueue(queue)
        player.seekTo(2222)
        val other = board.addQueue("Other", listOf(song("other", 0)))!!
        board.setCurrQueue(other)
        assertEquals(2222L, queue.lastSongPos)
        assertEquals(2, queue.queuePos)
    }

    @Test
    fun renamingCannotCreateAnAmbiguousExistingQueueTitle() = withBoard { board, _, queue, writes ->
        val other = board.addQueue("Other", listOf(song("other", 0)))!!
        writes.clear()
        board.renameQueue(queue, other.title)
        assertEquals("Original", board.masterQueues.single { it.id == queue.id }.title)
        assertTrue(writes.isEmpty())
        board.renameQueue(queue, "   ")
        assertEquals("Original", board.masterQueues.single { it.id == queue.id }.title)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun shuffledRemovalBeforeCurrentKeepsRawOccurrenceAndTime() = withBoard { board, _, queue, writes ->
        val current = queue.queue[2]
        assertTrue(board.removeCurrentQueueSong(0))
        assertSame(current, queue.queue[queue.queuePos])
        assertEquals(1, queue.queuePos)
        assertEquals(0, queue.getQueuePosShuffled())
        assertEquals(1250L, queue.lastSongPos)
        assertEquals(listOf(0, 1), queue.queue.map { it.shuffleIndex }.sorted())
        assertEquals(1, writes.single().queues.single().queuePos)
        assertTrue(queue.shuffled)
    }

    @Test
    fun deletingCurrentSelectsImmediateSuccessorAndClearsOldTime() = withBoard { board, _, queue, _ ->
        val successor = queue.queue[0]
        assertTrue(board.removeCurrentQueueSong(1))
        assertSame(successor, queue.queue[queue.queuePos])
        assertEquals(C.TIME_UNSET, queue.lastSongPos)
        assertEquals(1, queue.getQueuePosShuffled())
    }

    @Test
    fun shuffledMoveKeepsRawOccurrenceWhileItsDisplayedIndexChanges() = withBoard { board, _, queue, writes ->
        val current = queue.queue[2]
        board.moveSong(1, 0)
        assertSame(current, queue.queue[queue.queuePos])
        assertEquals(2, queue.queuePos)
        assertEquals(0, queue.getQueuePosShuffled())
        assertEquals(1250L, queue.lastSongPos)
        assertEquals(listOf(0, 1, 2), queue.queue.map { it.shuffleIndex }.sorted())
        assertEquals(2, writes.single().queues.single().queuePos)
    }

    @Test
    fun orderedMoveKeepsPlayingOccurrenceAndTimeWithoutDependingOnLivePlayerIndex() = withBoard { board, _, queue, _ ->
        queue.shuffled = false
        val current = queue.queue[2]
        board.moveSong(2, 0)
        assertSame(current, queue.queue[0])
        assertEquals(0, queue.queuePos)
        assertEquals(1250L, queue.lastSongPos)
    }

    @Test
    fun staleIndicesCannotMutateOrPublishQueue() = withBoard { board, _, queue, writes ->
        val before = queue.queue.toList()
        assertFalse(board.removeCurrentQueueSong(-1))
        assertFalse(board.removeCurrentQueueSong(3))
        board.moveSong(-1, 1)
        board.moveSong(0, 3)
        board.moveSong(1, 1)
        assertEquals(before, queue.queue)
        assertEquals(1250L, queue.lastSongPos)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun exactQueueJumpChoosesRequestedRepeatAndClearsPreviousTime() = withBoard { board, _, queue, _ ->
        queue.shuffled = false
        queue.queuePos = 0
        val result = board.addQueue(queue.title, queue.queue.toList(), startIndex = 2)
        assertSame(queue, result)
        assertEquals(2, queue.queuePos)
        assertEquals(C.TIME_UNSET, queue.lastSongPos)
    }

    @Test
    fun addingOnlyMissingMetadataCannotEvictAnExistingQueue() = withBoard { _, player, queue, writes ->
        val limited = QueueBoard(playback = { player }, queues = mutableListOf(queue), maxQueues = 1,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        assertNull(limited.addQueue("Missing", listOf(null, null)))
        assertSame(queue, limited.getCurrentQueue())
        assertTrue(writes.isEmpty())
    }

    @Test
    fun staleQueueFromBeforeRenameCannotChangeAnotherQueueWithItsOldTitle() = withBoard { board, _, queue, _ ->
        board.renameQueue(queue, "Renamed")
        val other = board.addQueue("Original", listOf(song("other", 0)))!!
        board.setCurrQueue(other)
        board.deleteQueue(queue)
        assertEquals(listOf(other.id), board.masterQueues.map { it.id })
        assertSame(other, board.getCurrentQueue())
    }

    @Test
    fun extensionAppendReturnsTheQueueThatActuallyReceivedTheSongs() = withBoard { board, _, queue, _ ->
        val extension = board.addQueue(queue.title + " +\u200B", listOf(song("extension", 0)))!!
        val changed = board.addQueue(queue.title, listOf(song("added", 0)), forceInsert = true, delta = false)
        assertSame(extension, changed)
        assertEquals(listOf("extension", "added"), extension.queue.map { it.id })
        assertEquals(3, queue.queue.size)
    }

    @Test
    fun switchingBetweenRepeatedIdsCannotReuseThePreviousOccurrencesTime() = withBoard { board, player, queue, _ ->
        queue.shuffled = false
        queue.queuePos = 0
        board.setCurrQueue(queue)
        player.seekTo(1250)
        board.setCurrQueue(queue, false, selectedIndex = 2)
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(0L, player.currentPosition)
        assertEquals(2, queue.queuePos)
    }

    @Test
    fun replacementAtTheSameRawIndexCannotInheritPreviousTracksTime() = withBoard { board, _, queue, _ ->
        board.addQueue(queue.title, listOf(song("replacement", 0)), replace = true)
        assertEquals(0, queue.queuePos)
        assertEquals(C.TIME_UNSET, queue.lastSongPos)
    }

    @Test
    fun normalizedStartIndexSelectsTheSameAvailableInputOccurrence() = withBoard { board, _, _, _ ->
        val added = board.addQueue("Missing middle", listOf(song("first", 0), null, song("last", 0)), startIndex = 2)!!
        assertEquals(1, added.queuePos)
        assertEquals("last", added.getCurrentSong()!!.id)
        val outOfBounds = board.addQueue("Out of bounds", listOf(song("first", 0), song("last", 0)), startIndex = 99)!!
        assertEquals(1, outOfBounds.queuePos)
    }

    @Test
    fun insertionUsingRemovedQueueReferenceCannotTouchPlayerOrWriter() = withBoard { board, player, queue, writes ->
        board.deleteQueue(queue)
        writes.clear()
        board.addSongsToQueue(queue, 0, listOf(song("late", 0)))
        assertEquals(0, player.mediaItemCount)
        assertEquals(3, queue.queue.size)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun everyExplicitLoadIncludingReturnToSameQueueChangesTheSelectionTicket() = withBoard { board, _, queue, _ ->
        val initial = board.selectionRevision
        board.setCurrQueue(queue)
        assertEquals(initial + 1, board.selectionRevision)
        board.setCurrQueue(null)
        board.setCurrQueue(queue)
        assertEquals(initial + 3, board.selectionRevision)
    }

    private fun withBoard(check: (QueueBoard, ExoPlayer, MultiQueueObject, MutableList<QueueSaveSnapshot>) -> Unit) {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        val queue = MultiQueueObject(42, "Original", listOf("repeat", "middle", "repeat")
            .mapIndexed { index, id -> song(id, listOf(2, 0, 1)[index]) }.toMutableList(),
            shuffled = true, queuePos = 2, lastSongPos = 1250, index = 0)
        val writes = mutableListOf<QueueSaveSnapshot>()
        val board = QueueBoard(playback = { player }, queues = mutableListOf(queue), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        try { check(board, player, queue, writes) } finally { player.release() }
    }

    private fun song(id: String, order: Int) = MediaMetadata(id, id, emptyList(), 300, genre = null, shuffleIndex = order)
}
