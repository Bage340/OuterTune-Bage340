package com.dd3boh.outertune.models

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiQueueShuffleTest {
    @Test
    fun repairedOccurrenceCannotKeepAnUnknownPreviousTracksPosition() {
        val queue = queue(-1).copy(lastSongPos = 3210)
        queue.validateQueuePos()
        assertEquals(1, queue.queuePos)
        assertEquals(C.TIME_UNSET, queue.lastSongPos)
        assertTrue(queue.shuffled)
        assertEquals(listOf(2, 0, 1), queue.queue.map { it.shuffleIndex })
    }

    @Test
    fun anotherRepeatedShuffledOccurrenceCannotInheritThePreviousPosition() {
        val queue = queue(2).copy(lastSongPos = 243983)
        queue.setCurrentQueuePos(2)
        assertEquals(0, queue.queuePos)
        assertEquals(C.TIME_UNSET, queue.lastSongPos)
        assertTrue(queue.shuffled)
        assertEquals(listOf(2, 0, 1), queue.queue.map { it.shuffleIndex })
    }

    @Test
    fun sameOccurrenceAndTransientInvalidIndexKeepSavedPosition() {
        val queue = queue(2).copy(lastSongPos = 3210)
        for (index in listOf(1, C.INDEX_UNSET, 3)) {
            queue.setCurrentQueuePos(index)
            assertEquals(2, queue.queuePos)
            assertEquals(3210L, queue.lastSongPos)
        }
    }

    @Test
    fun invalidRestoredPositionKeepsShuffleModeAndOrderedOccurrences() {
        for (position in listOf(-1, 3, Int.MAX_VALUE)) {
            val queue = queue(position)

            assertEquals("First shuffled occurrence", "second", queue.getCurrentSong()?.title)
            assertTrue(queue.shuffled)
            assertEquals(listOf(2, 0, 1), queue.queue.map { it.shuffleIndex })
            assertEquals(listOf("second", "third", "first"), queue.getCurrentQueueShuffled().map { it.title })
            assertEquals(0, queue.getQueuePosShuffled())
            assertEquals(1, queue.queuePos)
        }
    }

    @Test
    fun transientUnsetOrOutOfBoundsPlayerIndexKeepsCurrentOccurrence() {
        val queue = queue(2)

        for (position in listOf(C.INDEX_UNSET, 3, Int.MAX_VALUE)) {
            queue.setCurrentQueuePos(position)
            assertEquals("third", queue.getCurrentSong()?.title)
            assertEquals(2, queue.queuePos)
            assertEquals(1, queue.getQueuePosShuffled())
            assertTrue(queue.shuffled)
        }
    }

    @Test
    fun validShuffledSeekTracksOccurrenceRatherThanRepeatedSongId() {
        val queue = queue(2)

        queue.setCurrentQueuePos(2)

        assertEquals("first", queue.getCurrentSong()?.title)
        assertEquals(0, queue.queuePos)
        assertTrue(queue.shuffled)
    }

    @Test
    fun emptyQueueHasNoCurrentSongWithoutTurningShuffleOff() {
        val queue = queue(-1).copy(queue = mutableListOf())

        assertNull(queue.getCurrentSong())
        assertEquals(C.INDEX_UNSET, queue.getQueuePosShuffled())
        assertTrue(queue.shuffled)
    }

    @Test
    fun unshuffledPositionRecoveryDoesNotRewriteSavedShuffleOrder() {
        val queue = queue(99).copy(shuffled = false)

        assertEquals("first", queue.getCurrentSong()?.title)
        assertEquals(0, queue.getQueuePosShuffled())
        assertEquals(listOf(2, 0, 1), queue.queue.map { it.shuffleIndex })
    }

    private fun queue(position: Int) = MultiQueueObject(
        id = 1,
        title = "Queue",
        queue = listOf("first", "second", "third").mapIndexed { index, title ->
            MediaMetadata(
                id = if (index == 1) "different" else "repeated",
                title = title,
                artists = emptyList(),
                duration = 1,
                genre = null,
                shuffleIndex = listOf(2, 0, 1)[index],
            )
        }.toMutableList(),
        shuffled = true,
        queuePos = position,
        index = 0,
    )
}
