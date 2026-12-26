package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.ui.player.SavedQueueDrag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SavedQueueBoardReorderTest {
    @Test
    fun activeCardMovesWithOccurrencePauseModesAndOnlyOneOrderWrite() {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        try {
            val f = fixture { player }
            val active = f.cards.last()
            val media = active.getCurrentQueueShuffled()
            val occurrence = active.queue[2]
            player.setMediaItems(media.map { it.toMediaItem() }, active.getQueuePosShuffled(), 1_837)
            player.playWhenReady = false
            player.repeatMode = Player.REPEAT_MODE_ONE
            player.shuffleModeEnabled = true
            val timeline = player.currentTimeline
            val drop = f.drag(active.id).across(active.id, 22)
            assertEquals(listOf(11L, 44L, 22L, 33L), ids(drop.preview))
            assertEquals(listOf(11L, 22L, 33L, 44L), ids(f.board.getAllQueues()))
            assertTrue(f.writes.isEmpty())
            assertTrue(f.release(drop))
            assertSame(active, f.board.getCurrentQueue())
            assertSame(occurrence, active.queue[active.queuePos])
            assertEquals(listOf("owned-a", "owned-b", "owned-a"), active.queue.map { it.id })
            assertEquals(listOf(2, 0, 1), active.queue.map { it.shuffleIndex })
            assertEquals(1_837L, active.lastSongPos)
            assertEquals(1_837L, player.currentPosition)
            assertEquals(1, player.currentMediaItemIndex)
            assertSame(timeline, player.currentTimeline)
            assertFalse(player.playWhenReady)
            assertTrue(player.shuffleModeEnabled)
            assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
            val write = f.writes.single()
            assertEquals(listOf(11L, 44L, 22L, 33L), ids(write.queues))
            assertEquals(listOf(0, 1, 2, 3), write.queues.map { it.index })
            assertEquals(listOf(44L), write.queues.filter { it.isActive }.map { it.id })
            assertTrue(write.members.isEmpty())
            assertFalse(f.release(drop)) // a late duplicate release cannot write again
            assertEquals(1, f.writes.size)
        } finally {
            player.release()
        }
    }

    @Test
    fun nonactiveCardCrossesActiveInEitherDirectionWithoutSelectingAnything() {
        val f = fixture()
        val active = f.cards.last()
        val down = f.drag(11).across(11, 44)
        assertTrue(f.release(down))
        assertSame(active, f.board.getCurrentQueue())
        assertEquals(2, f.board.getMasterIndex())
        val up = f.drag(11).across(11, 22)
        assertTrue(f.release(up))
        assertSame(active, f.board.getCurrentQueue())
        assertEquals(3, f.board.getMasterIndex())
        assertEquals(listOf(11L, 22L, 33L, 44L), ids(f.board.getAllQueues()))
        assertEquals(2, f.writes.size)
    }

    @Test
    fun intermediateCallbacksComposeOneMoveByCardIdentity() {
        val f = fixture()
        val start = f.drag(22)
        val first = start.across(22, 33)
        val second = first.across(22, 44)
        assertSame(start.ticket, second.ticket)
        assertSame(second, second.across(33, 11))
        assertSame(second, second.across(22, 999))
        assertEquals(listOf(11L, 33L, 44L, 22L), ids(second.preview))
        assertTrue(f.writes.isEmpty())
        assertTrue(f.release(second))
        assertEquals(ids(second.preview), ids(f.board.getAllQueues()))
        assertEquals(1, f.writes.size)
    }

    @Test
    fun cancelledGestureNeverPublishesEvenThoughThePreviewWasMoved() {
        val f = fixture()
        val drag = f.drag(22).across(22, 44)
        assertEquals(listOf(11L, 33L, 44L, 22L), ids(drag.preview))
        assertFalse(f.release(drag, released = false))
        assertEquals(listOf(11L, 22L, 33L, 44L), ids(f.board.getAllQueues()))
        assertTrue(f.writes.isEmpty())
    }

    @Test
    fun oldGestureCannotFinishNewGestureOnSameCard() {
        val f = fixture()
        val first = f.drag(22).across(22, 11)
        val second = f.drag(22).across(22, 44)
        assertNotSame(first.ticket, second.ticket)
        assertFalse(f.release(second, ticket = first.ticket))
        assertTrue(f.writes.isEmpty())
        assertTrue(f.release(second))
        assertEquals(1, f.writes.size)
        assertEquals(listOf(11L, 33L, 44L, 22L), ids(f.board.getAllQueues()))
    }

    @Test
    fun returnToOriginStationaryAndInvalidDropsNeverWrite() {
        val f = fixture()
        val order = f.order()
        val start = f.drag(22)
        assertFalse(f.release(start))
        assertFalse(f.release(start.across(22, 44).across(22, 33)))
        assertNull(SavedQueueDrag.begin(order, 999))
        assertFalse(f.board.moveSavedQueue(order, 22, -1))
        assertFalse(f.board.moveSavedQueue(order, 22, 4))
        assertFalse(f.board.moveSavedQueue(order, 999, 2))
        assertTrue(f.writes.isEmpty())
    }

    @Test
    fun removalOfAnotherCardWithIndexesStillInRangeRejectsStaleDrop() {
        val f = fixture()
        val active = f.cards.last()
        val drag = f.drag(22).across(22, 33)
        f.board.deleteQueue(f.cards.first())
        assertEquals(listOf(22L, 33L, 44L), ids(f.board.getAllQueues()))
        assertFalse(f.release(drag))
        assertSame(active, f.board.getCurrentQueue())
        assertEquals(1, f.writes.size) // exactly the intentional removal
    }

    @Test
    fun insertionAndRemovalReturningTheSameCardsStillInvalidateTheGesture() {
        val f = fixture()
        val drag = f.drag(22).across(22, 44)
        val inserted = requireNotNull(f.board.addQueue("An owned extra queue", listOf(song("other", 0))))
        assertFalse(f.release(drag))
        f.board.deleteQueue(inserted)
        assertEquals(listOf(11L, 22L, 33L, 44L), ids(f.board.getAllQueues()))
        assertFalse(f.release(drag))
        assertEquals(2, f.writes.size) // intentional insertion and removal, not a stale order
    }

    @Test
    fun sameIdReplacementAfterRenameInvalidatesGestureAndOldCardActions() {
        val f = fixture()
        val oldCard = f.cards[1]
        val drag = f.drag(22).across(22, 44)
        f.board.renameQueue(oldCard, "Renamed owned card")
        val renamed = f.board.getAllQueues()[1]
        assertEquals(oldCard.id, renamed.id)
        assertNotSame(oldCard, renamed)
        assertFalse(f.board.ownsSavedQueueCard(oldCard))
        assertTrue(f.board.ownsSavedQueueCard(renamed))
        assertFalse(f.release(drag))
        assertEquals("Renamed owned card", f.writes.single().queues[1].title)
    }

    @Test
    fun realCurrentSwitchInvalidatesParkedGesture() {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        try {
            val f = fixture { player }
            val drag = f.drag(44).across(44, 11)
            val current = f.cards[1]
            assertEquals(0, f.board.setCurrQueue(current))
            val committed = ids(f.board.getAllQueues())
            assertFalse(f.release(drag))
            assertEquals(committed, ids(f.board.getAllQueues()))
            assertSame(current, f.board.getCurrentQueue())
            assertEquals(1, f.writes.size)
        } finally {
            player.release()
        }
    }

    @Test
    fun retiredOrOtherBoardCannotAcceptCapturedOrderEvenWithSameIds() {
        val f = fixture()
        val drag = f.drag(22).across(22, 44)
        val other = fixture()
        val destination = requireNotNull(drag.releasedDestination(drag.ticket, true))
        assertFalse(other.board.moveSavedQueue(drag.order, drag.movingId, destination))
        val shared = QueueBoard(
            playback = { error("Replacement must remain paused") },
            masterQueues = f.board.masterQueues,
            queues = other.cards.map { it.copy(queue = it.queue.toMutableList()) }.toMutableList(),
            maxQueues = 16,
            persist = { _, _ -> error("Replacement cannot be written by old gestures") },
        )
        f.board.retire()
        assertFalse(f.release(drag))
        assertFalse(shared.moveSavedQueue(drag.order, drag.movingId, destination))
        assertTrue(f.writes.isEmpty())
        assertTrue(other.writes.isEmpty())
        assertEquals(listOf(11L, 22L, 33L, 44L), ids(shared.getAllQueues()))
        assertEquals(44L, shared.getCurrentQueue()?.id)
    }

    @Test
    fun oldRenderedOrderAndIndexCannotCreateNewBoardLease() {
        val f = fixture()
        assertNull(f.board.captureSavedQueueOrder(f.cards.reversed(), f.cards.last()))
        assertNull(f.board.captureSavedQueueOrder(f.cards, f.cards.first()))
        assertNull(f.board.captureSavedQueueOrder(f.cards.map { it.copy() }, f.cards.last()))
        val one = QueueBoard(
            playback = { error("One card does not need playback") },
            queues = mutableListOf(f.cards.first()),
            maxQueues = 16,
            persist = { _, _ -> error("One card cannot reorder") },
        )
        val order = requireNotNull(one.captureSavedQueueOrder(one.getAllQueues(), one.getCurrentQueue()))
        assertNull(SavedQueueDrag.begin(order, f.cards.first().id))
    }

    private class Fixture(val board: QueueBoard, val cards: List<MultiQueueObject>, val writes: List<QueueSaveSnapshot>) {
        fun order() = requireNotNull(board.captureSavedQueueOrder(board.getAllQueues(), board.getCurrentQueue()))
        fun drag(id: Long) = requireNotNull(SavedQueueDrag.begin(order(), id))
        fun release(d: SavedQueueDrag, released: Boolean = true, ticket: Any = d.ticket): Boolean =
            d.releasedDestination(ticket, released)?.let { board.moveSavedQueue(d.order, d.movingId, it) } ?: false
    }

    private fun fixture(playback: () -> Player = { error("A board move must not access the media player") }): Fixture {
        val cards = listOf(11L, 22L, 33L, 44L).mapIndexed { index, id ->
            val active = id == 44L
            val songs = if (active) mutableListOf(song("owned-a", 2), song("owned-b", 0), song("owned-a", 1))
            else mutableListOf(song("owned-$id", 0))
            MultiQueueObject(id, "Owned $id", songs, shuffled = active, queuePos = if (active) 2 else 0,
                lastSongPos = if (active) 1_837L else 0L, index = index, isActive = active)
        }
        val writes = mutableListOf<QueueSaveSnapshot>()
        val board = QueueBoard(playback = playback, queues = cards.toMutableList(), maxQueues = 16,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        return Fixture(board, cards, writes)
    }

    private fun song(id: String, rank: Int) =
        MediaMetadata(id, "Own local $id", emptyList(), 9, genre = null).copy(shuffleIndex = rank)

    private fun ids(cards: List<MultiQueueObject>) = cards.map { it.id }
}
