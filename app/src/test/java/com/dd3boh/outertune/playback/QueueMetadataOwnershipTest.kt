package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueMetadataOwnershipTest {
    @Test
    fun additiveDeltaKeepsACompleteExistingShuffledPermutation() = withPlayer { player ->
        val board = board(player)
        val queue = board.addQueue("Target",listOf(item("first"),item("second")))!!
        queue.shuffled = true
        board.setCurrQueue(queue)
        board.addQueue("Target",listOf(item("new")),delta = true)
        assertEquals(listOf(0,1,2),queue.queue.map { it.shuffleIndex }.sorted())
    }

    @Test
    fun replacementFiltersMissingMetadataBeforeAssigningShuffleIndices() = withPlayer { player ->
        val board = board(player)
        val queue = board.addQueue("Target",listOf(item("old")))!!
        queue.shuffled = true
        board.addQueue("Target",listOf(item("first"),null,item("last")),replace = true)
        assertEquals(listOf(0,1),queue.queue.map { it.shuffleIndex })
    }

    @Test
    fun repeatedIncomingReferenceMustStillHaveACompleteShufflePermutation() = withPlayer { player ->
        val repeated = item("repeat")
        val board = board(player)
        val queue = board.addQueue("Repeated", listOf(repeated,item("other"),repeated))!!
        board.setCurrQueue(queue)
        board.shuffleCurrent()
        assertEquals(listOf(0,1,2), queue.queue.map { it.shuffleIndex }.sorted())
    }

    @Test
    fun insertionIntoCopiedQueueCannotChangeTheSourcePermutation() = withPlayer { player ->
        val source = MultiQueueObject(42,"Source",listOf("first","middle","last").mapIndexed { index,id ->
            item(id).copy(shuffleIndex = listOf(2,0,1)[index])
        }.toMutableList(),shuffled = true,queuePos = 2,index = 0)
        val board = QueueBoard(playback = { player },queues = mutableListOf(source),maxQueues = 19,persist = { _, _ -> })
        val before = source.queue.map { it.shuffleIndex }
        val copy = board.addQueue("Copy", source.getCurrentQueueShuffled())!!
        copy.shuffled = true
        board.setCurrQueue(copy)
        board.addSongsToQueue(copy,0,listOf(item("new")))
        assertEquals(before, source.queue.map { it.shuffleIndex })
        assertEquals(listOf(0,1,2),source.queue.map { it.shuffleIndex }.sorted())
    }

    @Test
    fun enqueuingCurrentMetadataCannotRewriteTheExistingOccurrence() = withPlayer { player ->
        val board = board(player)
        val queue = board.addQueue("Queue", listOf(item("repeat"),item("other")))!!
        board.setCurrQueue(queue)
        val existing = queue.queue.first()
        board.addSongsToQueue(queue,Int.MAX_VALUE,listOf(existing))
        assertEquals(0,existing.shuffleIndex)
        board.shuffleCurrent()
        assertEquals(listOf(0,1,2),queue.queue.map { it.shuffleIndex }.sorted())
    }

    @Test
    fun replacementCannotRewriteTheIncomingOwnersPermutation() = withPlayer { player ->
        val board = board(player)
        board.addQueue("Target",listOf(item("old")))
        val incoming = listOf(item("first").copy(shuffleIndex = 1),item("second").copy(shuffleIndex = 0))
        val replaced = board.addQueue("Target",incoming,replace = true)!!
        assertEquals(listOf(1,0),incoming.map { it.shuffleIndex })
        assertEquals(listOf(0,1),replaced.queue.map { it.shuffleIndex })
    }

    @Test
    fun additiveDeltaCannotRewriteAnIncomingOccurrenceThatWasNotAdded() = withPlayer { player ->
        val board = board(player)
        board.addQueue("Target",listOf(item("first")))
        val incoming = listOf(item("first").copy(shuffleIndex = 1),item("second").copy(shuffleIndex = 0))
        val updated = board.addQueue("Target",incoming,delta = true)!!
        assertEquals(listOf(1,0),incoming.map { it.shuffleIndex })
        assertEquals(listOf("first","second"),updated.queue.map { it.id })
    }

    private fun board(player: ExoPlayer) = QueueBoard(playback = { player },maxQueues = 19,persist = { _, _ -> })
    private fun item(id: String) = MediaMetadata(id,id,emptyList(),300,genre = null)
    private fun withPlayer(check: (ExoPlayer) -> Unit) {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        try { check(player) } finally { player.release() }
    }
}
