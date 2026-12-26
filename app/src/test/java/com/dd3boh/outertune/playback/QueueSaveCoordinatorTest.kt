package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueSaveCoordinatorTest {
    @Test
    fun renameEmitsOneMetadataSnapshotWithoutChangingMembersOrPosition() {
        val writes = mutableListOf<QueueSaveSnapshot>()
        val original = queue().copy(shuffled = true, queuePos = 2)
        val board = QueueBoard(playback = { error("No player needed for rename") },
            queues = mutableListOf(original), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        board.renameQueue(original, "Renamed")
        assertEquals(1, writes.size)
        val saved = writes.single()
        assertTrue(saved.members.isEmpty())
        assertEquals("Renamed", saved.queues.single().title)
        assertTrue(saved.queues.single().shuffled)
        assertEquals(2, saved.queues.single().queuePos)
        assertEquals(123L, saved.queues.single().lastSongPos)
        assertEquals(listOf("repeat", "middle", "repeat"), board.getCurrentQueue()!!.queue.map { it.id })
    }

    @Test
    fun unchangedNameAndMissingQueueDoNotPublishARevision() {
        val writes = mutableListOf<QueueSaveSnapshot>()
        val original = queue()
        val board = QueueBoard(playback = { error("No player needed for rename") },
            queues = mutableListOf(original), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        board.renameQueue(original, original.title)
        board.renameQueue(queue(43), "Missing")
        assertTrue(writes.isEmpty())
    }

    @Test
    fun newQueueAtLimitPublishesOnlyTheFinalAuthoritativeSnapshot() {
        val writes = mutableListOf<QueueSaveSnapshot>()
        val board = QueueBoard(playback = { error("No player needed for queue creation") },
            queues = mutableListOf(queue()), maxQueues = 1,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        val added = board.addQueue("New queue", listOf(queue().queue.first()))!!
        assertEquals(1, writes.size)
        assertEquals(listOf(added.id), writes.single().queues.map { it.id })
        assertEquals(setOf(added.id), writes.single().members.keys)
    }

    @Test
    fun flushRevisionTracksAcceptedRequestsAndNotRejectedClosedRequests() = runBlocking {
        val owner = QueueSaveCoordinator(Dispatchers.Unconfined, write = {}, onFailure = { throw AssertionError(it) })
        owner.enqueue(listOf(queue()), setOf(42))
        assertEquals(1L, owner.flush())
        owner.enqueue(listOf(queue()), currentPosition = 777)
        assertEquals(2L, owner.flush())
        owner.close()
        assertFalse(owner.enqueue(emptyList()))
        assertEquals(2L, owner.revision)
    }

    @Test
    fun bypassShuffleDoesNotPersistHalfFinishedState() {
        val writes = mutableListOf<QueueSaveSnapshot>()
        val board = QueueBoard(playback = { error("No player needed for queue transformation") },
            queues = mutableListOf(queue(), queue(43)), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        board.shuffle(0, preserveCurrent = false, bypassSaveToDb = true)
        assertTrue("The caller must commit the finished permutation/position once", writes.isEmpty())
    }

    @Test
    fun ordinaryShufflePersistsOneFullSnapshotAfterMovingQueueToCurrentPosition() {
        val writes = mutableListOf<QueueSaveSnapshot>()
        val board = QueueBoard(playback = { error("No player needed for queue transformation") },
            queues = mutableListOf(queue(), queue(43)), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        board.shuffle(0, preserveCurrent = false)
        assertEquals(1, writes.size)
        assertEquals(listOf(43L, 42L), writes.single().queues.map { it.id })
        assertEquals(setOf(42L), writes.single().members.keys)
        assertTrue(writes.single().queues.last().shuffled)
    }

    @Test
    fun immediatelyCompletedWorkerDoesNotLeaveADeadOwner() = runBlocking<Unit> {
        val writes = mutableListOf<QueueSaveSnapshot>()
        val owner = QueueSaveCoordinator(Dispatchers.Unconfined, write = writes::add,
            onFailure = { throw AssertionError(it) })
        try {
            owner.enqueue(listOf(queue()), setOf(42))
            owner.enqueue(listOf(queue()), currentPosition = 777)
            assertEquals("A completed immediate worker must not block the next save", 2, writes.size)
            withTimeout(1_000) { owner.flush() }
        } finally {
            runCatching { withTimeout(1_000) { owner.close() } }
        }
    }

    @Test
    fun snapshotDetachesModeMembersAndCurrentOccurrenceBeforeDispatch() {
        val queue = queue()
        val captured = QueueSaveSnapshot.capture(listOf(queue), setOf(queue.id), currentPosition = 456)
        queue.shuffled = true
        queue.queuePos = 2
        queue.title = "New title"
        queue.queue[0].shuffleIndex = 2
        queue.queue.removeAt(1)

        assertFalse(captured.queues.single().shuffled)
        assertEquals(0, captured.queues.single().queuePos)
        assertEquals("Queue 42", captured.queues.single().title)
        assertEquals(456L, captured.queues.single().lastSongPos)
        assertEquals(123L, queue.lastSongPos)
        assertEquals(listOf("repeat", "middle", "repeat"), captured.members.getValue(queue.id).map { it.id })
        assertEquals(listOf(0, 1, 2), captured.members.getValue(queue.id).map { it.shuffleIndex })
    }

    @Test
    fun mergedMetadataKeepsPendingMembersButPruningCannotResurrectRemovedQueues() {
        val first = queue()
        val second = queue(43)
        val members = QueueSaveSnapshot.capture(listOf(first, second), setOf(first.id, second.id))
        first.queuePos = 2
        val merged = members.mergedWith(QueueSaveSnapshot.capture(listOf(first), emptySet()))
        assertEquals(listOf(42L), merged.queues.map { it.id })
        assertEquals(setOf(42L), merged.members.keys)
        assertEquals(2, merged.queues.single().queuePos)
        assertEquals(3, merged.members.getValue(42).size)
    }

    @Test
    fun delayedOldWriteCannotFinishAfterNewShuffleOrFinalPosition() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val writes = mutableListOf<QueueSaveSnapshot>()
        val owner = QueueSaveCoordinator(Dispatchers.Unconfined, write = {
            if (writes.isEmpty()) release.await()
            writes.add(it)
        }, onFailure = { throw AssertionError(it) })
        try {
            val queue = queue()
            owner.enqueue(listOf(queue), setOf(queue.id))
            queue.shuffled = true
            queue.queuePos = 2
            queue.queue.forEachIndexed { index, song -> song.shuffleIndex = listOf(2, 0, 1)[index] }
            owner.enqueue(listOf(queue), setOf(queue.id))
            owner.enqueue(listOf(queue), currentPosition = 999)
            val draining = async(start = CoroutineStart.UNDISPATCHED) { owner.flush() }
            assertFalse(draining.isCompleted)
            release.complete(Unit)
            draining.await()

            assertEquals(2, writes.size)
            assertFalse(writes.first().queues.single().shuffled)
            assertTrue(writes.last().queues.single().shuffled)
            assertEquals(2, writes.last().queues.single().queuePos)
            assertEquals(999L, writes.last().queues.single().lastSongPos)
            assertEquals(listOf(2, 0, 1), writes.last().members.getValue(queue.id).map { it.shuffleIndex })
        } finally {
            release.complete(Unit)
            owner.close()
        }
    }

    @Test
    fun pendingBurstCoalescesInsteadOfRetainingThousandsOfSnapshots() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val writes = mutableListOf<QueueSaveSnapshot>()
        val owner = QueueSaveCoordinator(Dispatchers.Unconfined, write = {
            if (writes.isEmpty()) release.await()
            writes.add(it)
        }, onFailure = { throw AssertionError(it) })
        try {
            val queue = queue()
            owner.enqueue(listOf(queue), setOf(queue.id))
            repeat(2_000) { position ->
                queue.queuePos = position % 3
                owner.enqueue(listOf(queue), currentPosition = position.toLong())
            }
            release.complete(Unit)
            owner.flush()
            assertEquals(2, writes.size)
            assertEquals(1_999L, writes.last().queues.single().lastSongPos)
            assertTrue(writes.last().members.isEmpty())
        } finally {
            release.complete(Unit)
            owner.close()
        }
    }

    @Test
    fun failureIsReportedAndFlushFailsUntilANewRequestRetriesPreservedMembers() = runBlocking {
        val failure = IllegalStateException("Owned write failure")
        val errors = mutableListOf<Throwable>()
        val writes = mutableListOf<QueueSaveSnapshot>()
        var fail = true
        val owner = QueueSaveCoordinator(Dispatchers.Unconfined, write = {
            if (fail) throw failure
            writes.add(it)
        }, onFailure = errors::add)
        try {
            val queue = queue()
            owner.enqueue(listOf(queue), setOf(queue.id))
            assertEquals(failure, runCatching { owner.flush() }.exceptionOrNull())
            assertEquals(listOf(failure), errors)
            fail = false
            queue.queuePos = 2
            owner.enqueue(listOf(queue), currentPosition = 888)
            owner.flush()
            assertEquals(2, writes.single().queues.single().queuePos)
            assertEquals(3, writes.single().members.getValue(queue.id).size)
        } finally {
            fail = false
            owner.close()
        }
    }

    @Test
    fun closeDrainsAcceptedWorkAndRejectsLaterRequests() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var completed = false
        val owner = QueueSaveCoordinator(Dispatchers.Unconfined, write = { release.await(); completed = true },
            onFailure = { throw AssertionError(it) })
        owner.enqueue(listOf(queue()), setOf(42))
        val closing = async(start = CoroutineStart.UNDISPATCHED) { owner.close() }
        assertFalse(closing.isCompleted)
        assertFalse(owner.enqueue(emptyList()))
        release.complete(Unit)
        closing.await()
        assertTrue(completed)
    }

    private fun queue(id: Long = 42) = MultiQueueObject(
        id = id, title = "Queue $id", index = 0, queuePos = 0, lastSongPos = 123,
        queue = listOf("repeat", "middle", "repeat").mapIndexed { index, song ->
            MediaMetadata(song, song, emptyList(), 1, genre = null, shuffleIndex = index)
        }.toMutableList(),
    )
}
