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
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueBoardPlaybackTest {
    @Test
    fun coldBoundariesAndRepeatUseDistinctOccurrencesRatherThanSongId() = withBoard { board, player, _ ->
        assertTrue(!player.canStepQueue(true) && !player.canStepQueue(false))
        assertTrue(board.restoreForControls())
        assertTrue(player.canStepQueue(true) && !player.canStepQueue(false))
        player.seekTo(2, 650)
        assertTrue(!player.canStepQueue(true) && player.canStepQueue(false))
        player.repeatMode = Player.REPEAT_MODE_ALL
        assertTrue(player.canStepQueue(true))
        player.seekToNextMediaItem()
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue(player.canStepQueue(false))
        assertTrue(!player.playWhenReady)
    }

    @Test
    fun emptyBoardAndSingleItemDoNotAdvertiseSkipEvenWithRepeat() = withBoard { _, player, _ ->
        val empty = QueueBoard(playback = { player }, maxQueues = 3, persist = { _, _ -> })
        assertTrue(!empty.restoreForControls())
        val single = empty.addQueue("one", listOf(song("only")))!!
        empty.setCurrQueue(single)
        player.repeatMode = Player.REPEAT_MODE_ALL
        assertTrue(!player.canStepQueue(true) && !player.canStepQueue(false))
        assertTrue(!player.playWhenReady)
    }

    @Test
    fun createAndSwitchBeforePlayKeepTheOriginalOccurrenceTimeAndPausedState() = withBoard { board, player, _ ->
        val active = board.getCurrentQueue()!!
        active.queuePos = 2
        active.lastSongPos = 673
        assertTrue(board.restoreForControls())
        val other = board.addQueue("other", listOf(song("new"), song("second")))!!
        assertEquals(0, board.setCurrQueue(other))
        assertEquals("new", player.currentMediaItem?.mediaId)
        assertTrue(!player.playWhenReady)
        assertEquals(2, board.setCurrQueue(active))
        assertEquals(673L, player.currentPosition)
        assertEquals(2, board.getAllQueues().size)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertTrue(!player.playWhenReady)
    }

    @Test
    fun reconnectDoesNotReplaceNewerPlaybackOrItsIntent() = withBoard { board, player, _ ->
        board.setCurrQueue()
        player.seekTo(2, 325)
        player.playWhenReady = true
        assertTrue(board.restoreForControls())
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(325L, player.currentPosition)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun coldControlsRestorePausedBeforeTheFirstSkipAndNeverRewindAnotherSelection() = withBoard { board, player, _ ->
        val saved = board.getCurrentQueue()!!
        saved.queuePos = 1
        saved.lastSongPos = 650
        assertTrue(board.restoreForControls())
        assertEquals(3, player.mediaItemCount)
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(650L, player.currentPosition)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertTrue(!player.playWhenReady)
        player.seekToNextMediaItem()
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(board.restoreForControls())
        assertEquals(2, player.currentMediaItemIndex)
        player.seekToPreviousMediaItem()
        player.seekToPreviousMediaItem()
        assertEquals(0, player.currentMediaItemIndex)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertTrue(!player.playWhenReady)
    }

    @Test
    fun coldControlsRestoreShuffledOccurrenceAndIgnoreRetiredBoard() = withBoard { board, player, _ ->
        val saved = board.getCurrentQueue()!!
        saved.shuffled = true
        saved.queue.forEachIndexed { i, song -> song.shuffleIndex = listOf(2, 0, 1)[i] }
        saved.queuePos = 2
        saved.lastSongPos = 530
        player.repeatMode = Player.REPEAT_MODE_ALL
        assertTrue(board.restoreForControls())
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(listOf("middle", "repeat", "repeat"), (0..2).map { player.getMediaItemAt(it).mediaId })
        assertTrue(player.shuffleModeEnabled)
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        assertEquals(530L, player.currentPosition)
        board.retire()
        player.clearMediaItems()
        assertTrue(!board.restoreForControls())
        assertEquals(0, player.mediaItemCount)
    }

    @Test
    fun loadingPersistedQueueCannotStartPastItsCurrentTrackEnd() = withBoard { board, player, _ ->
        val queue = board.getCurrentQueue()!!
        queue.lastSongPos = 243983
        board.setCurrQueue(queue)
        assertEquals(0L, player.currentPosition)
        assertEquals(0, player.currentMediaItemIndex)
    }

    @Test
    fun transitionSnapshotCannotPairNewOccurrenceWithPreviousTrackEnd() = withBoard { board, _, writes ->
        board.getCurrentQueue()!!.lastSongPos = 243983
        board.setCurrQueuePosIndex(1)
        val saved = writes.single().queues.single()
        assertEquals(1, saved.queuePos)
        assertEquals(androidx.media3.common.C.TIME_UNSET, saved.lastSongPos)
        assertTrue(writes.single().members.isEmpty())
    }

    @Test
    fun explicitSelectionPreservesRepeatedReferenceOccurrence() = withBoard { board, player, _ ->
        val canonical = board.getCurrentQueue()!!
        canonical.queue[2] = canonical.queue[0]
        assertEquals(2, board.setCurrQueue(canonical, false, selectedIndex = 2))
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(2, canonical.queuePos)
    }

    @Test
    fun invalidExplicitSelectionCannotChangeQueueOrPlayer() = withBoard { board, player, writes ->
        val canonical = board.getCurrentQueue()!!
        board.setCurrQueue(canonical)
        writes.clear()
        for (index in listOf(-1, canonical.queue.size)) {
            assertEquals(null, board.setCurrQueue(canonical, false, selectedIndex = index))
            assertEquals(0, player.currentMediaItemIndex)
            assertEquals(0, canonical.queuePos)
            assertTrue(writes.isEmpty())
        }
    }

    @Test
    fun explicitSelectionFromBeforeRenameUsesTheClickedRepeatedOccurrence() = withBoard { board, player, _ ->
        val detached = board.getCurrentQueue()!!
        board.renameQueue(detached, "Renamed detached queue")
        board.setCurrQueue(detached, false, selectedIndex = 2)
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(2, board.getCurrentQueue()!!.queuePos)
        assertEquals("Renamed detached queue", board.getCurrentQueue()!!.title)
    }

    @Test
    fun explicitSelectionMapsStaleDisplayOrderToCanonicalShuffledOccurrence() = withBoard { board, player, _ ->
        val canonical = board.getCurrentQueue()!!
        val detached = canonical.copy(queue = canonical.queue.map { it.copy() }.toMutableList())
        canonical.shuffled = true
        canonical.queue.forEachIndexed { index, metadata -> metadata.shuffleIndex = listOf(2, 0, 1)[index] }
        assertEquals(1, board.setCurrQueue(detached, false, selectedIndex = 2))
        assertEquals(2, canonical.queuePos)
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.shuffleModeEnabled)
    }

    @Test
    fun ambiguousDetachedSelectionAfterMemberReplacementLeavesCurrentPlayerUntouched() = withBoard { board, player, writes ->
        val canonical = board.getCurrentQueue()!!
        val detached = canonical.copy(queue = canonical.queue.map { it.copy() }.toMutableList())
        canonical.queue[1] = song("replacement")
        board.setCurrQueue(canonical)
        writes.clear()
        assertEquals(null, board.setCurrQueue(detached, false, selectedIndex = 2))
        assertEquals(0, player.currentMediaItemIndex)
        assertEquals(0, canonical.queuePos)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun explicitNullQueueStillClearsPlayerWithoutRemovingCanonicalQueue() = withBoard { board, player, writes ->
        board.setCurrQueue(board.getCurrentQueue())
        assertEquals(3, player.mediaItemCount)
        writes.clear()
        assertEquals(null, board.setCurrQueue(null))
        assertEquals(0, player.mediaItemCount)
        assertEquals(42L, board.getCurrentQueue()!!.id)
        assertTrue(writes.all { it.members.isEmpty() })
        assertEquals(3, board.getCurrentQueue()!!.queue.size)
    }

    @Test
    fun staleSameIdQueueCannotReplaceCanonicalShuffleAndCurrentOccurrence() = withBoard { board, player, _ ->
        val canonical = board.getCurrentQueue()!!
        canonical.shuffled = true
        canonical.queuePos = 2
        canonical.queue.forEachIndexed { index, metadata -> metadata.shuffleIndex = listOf(2, 0, 1)[index] }
        val stale = canonical.copy(shuffled = false, queuePos = 0,
            queue = canonical.queue.map { it.copy() }.toMutableList())
        board.setCurrQueue(stale)
        assertTrue("A stale render must not reset canonical shuffle mode", player.shuffleModeEnabled)
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(2, canonical.queuePos)
    }

    @Test
    fun removedQueueReferenceCannotLoadItemsOrPublishMetadata() = withBoard { board, player, writes ->
        board.setCurrQueue(board.getCurrentQueue())
        writes.clear()
        val removed = board.getCurrentQueue()!!.copy(id = 99)
        assertEquals(null, board.setCurrQueue(removed))
        assertEquals(3, player.mediaItemCount)
        assertTrue(writes.isEmpty())
        assertEquals(42L, board.getCurrentQueue()!!.id)
    }

    @Test
    fun queueReferenceFromBeforeRenameLoadsCurrentCanonicalTitle() = withBoard { board, player, writes ->
        val stale = board.getCurrentQueue()!!
        board.renameQueue(stale, "Current canonical name")
        writes.clear()
        assertEquals(0, board.setCurrQueue(stale))
        assertEquals(3, player.mediaItemCount)
        assertTrue(writes.isNotEmpty())
        assertTrue(writes.all { it.queues.single().title == "Current canonical name" })
        assertEquals("Current canonical name", board.getCurrentQueue()!!.title)
    }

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


    @Test
    fun linkedTrackDoesNotOverwriteSameNamedQueueOrMutateOriginalPause() = withBoard { board, player, _ ->
        val original = board.getCurrentQueue()!!
        original.queuePos = 2
        original.lastSongPos = 6090
        original.queue[2] = original.queue[2].copy(duration = 180)
        assertTrue(board.restoreForControls())
        val item = song("recording01").copy(title = "Queue 42")
        val linked = board.addExactLinkedTrack(item)!!
        assertEquals("Queue 42 (2)", linked.title)
        assertSame(original, board.getCurrentQueue())
        assertTrue(!player.playWhenReady)
        assertEquals(listOf("repeat", "middle", "repeat"), original.queue.map { it.id })
        assertEquals(6090L, original.lastSongPos)
        assertEquals(0, board.setCurrQueue(linked, shouldResume = false))
        assertEquals("recording01", player.currentMediaItem?.mediaId)
        assertSame(linked, board.addExactLinkedTrack(item))
        assertEquals(2, board.getAllQueues().size)
        assertEquals(2, board.setCurrQueue(original))
        assertEquals(6090L, player.currentPosition)
    }

    @Test
    fun exactLinkWithNoFreeSlotDoesNotEvictAQueueOrChangePlayer() = withBoard { _, player, _ ->
        val writes = mutableListOf<QueueSaveSnapshot>()
        val original = MultiQueueObject(42, "Owner", listOf(song("owner")).toMutableList(),
            queuePos = 0, index = 0)
        val board = QueueBoard(playback = { player }, queues = mutableListOf(original), maxQueues = 1,
            persist = { q, members -> writes.add(QueueSaveSnapshot.capture(q, members)) })
        assertTrue(board.restoreForControls())
        writes.clear()
        val linked = song("recording01").copy(title = "Owner")
        assertTrue(!board.canStageExactLinkedTrack(linked))
        assertNull(board.addExactLinkedTrack(linked))
        assertSame(original, board.getCurrentQueue())
        assertEquals(1, board.getAllQueues().size)
        assertEquals("owner", player.currentMediaItem?.mediaId)
        assertTrue(!player.playWhenReady)
        assertTrue(writes.isEmpty())
        assertTrue(board.canStageExactLinkedTrack(song("owner").copy(title = "Owner")))
        assertSame(original, board.addExactLinkedTrack(song("owner").copy(title = "Owner")))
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
