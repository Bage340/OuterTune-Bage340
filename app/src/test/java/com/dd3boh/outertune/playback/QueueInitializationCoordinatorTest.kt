package com.dd3boh.outertune.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueInitializationCoordinatorTest {
    private val snapshot = QueueRestoreSnapshot(emptyList(), 19)

    @Test
    fun staleReadRetriesInsteadOfOverwritingANewerUserRevision() = runBlocking {
        val owner = QueueInitializationCoordinator()
        var revision = 1L
        var reads = 0
        val committed = mutableListOf<Long>()
        assertTrue(owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { revision },
            load = { reads++; if (reads == 1) revision++; snapshot },
            commit = { version, _ ->
                if (version == revision) { committed.add(version); true } else false
            }))
        assertEquals(2, reads)
        assertEquals(listOf(2L), committed)
    }

    @Test
    fun queuedStartupSkipsReloadAfterPlayInitializedAndPublishedItsQueue() = runBlocking {
        val owner = QueueInitializationCoordinator()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var initialized = false
        var reads = 0
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
                load = { reads++; started.complete(Unit); release.await(); snapshot },
                commit = { _, _ -> initialized = true; true })
        }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            owner.initialize(shouldLoad = { !initialized }, isActive = { true }, flush = { 0L },
                load = { reads++; snapshot }, commit = { _, _ -> true })
        }
        assertFalse(second.isCompleted)
        assertEquals(1, reads)
        release.complete(Unit)
        assertTrue(first.await())
        assertTrue(second.await())
        assertEquals(1, reads)
    }

    @Test
    fun activeExplicitReloadsDoNotReadOrCommitInParallel() = runBlocking {
        val owner = QueueInitializationCoordinator()
        val release = CompletableDeferred<Unit>()
        var reads = 0
        val commits = mutableListOf<Int>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
                load = { reads++; release.await(); snapshot }, commit = { _, _ -> commits.add(reads); true })
        }
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
                load = { reads++; snapshot }, commit = { _, _ -> commits.add(reads); true })
        }
        assertEquals(1, reads)
        release.complete(Unit)
        first.await()
        second.await()
        assertEquals(listOf(1, 2), commits)
    }

    @Test
    fun stoppedServiceCannotCommitAnAlreadyLoadedSnapshot() = runBlocking {
        val owner = QueueInitializationCoordinator()
        var active = true
        var commits = 0
        assertFalse(owner.initialize(shouldLoad = { true }, isActive = { active }, flush = { 0L },
            load = { active = false; snapshot }, commit = { _, _ -> commits++; true }))
        assertEquals(0, commits)
    }

    @Test
    fun cancelledInitializationDoesNotPublishEmptyStateOrKeepItsLock() = runBlocking {
        val owner = QueueInitializationCoordinator()
        var commits = 0
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
                load = { awaitCancellation() }, commit = { _, _ -> commits++; true })
        }
        pending.cancelAndJoin()
        assertEquals(0, commits)
        assertTrue(owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
            load = { snapshot }, commit = { _, _ -> commits++; true }))
        assertEquals(1, commits)
    }

    @Test
    fun cancellationAfterReadCannotCommitEvenIfLoadReturnsNormally() = runBlocking {
        val owner = QueueInitializationCoordinator()
        var commits = 0
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
                load = { currentCoroutineContext().cancel(); snapshot },
                commit = { _, _ -> commits++; true })
        }
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(0, commits)
    }

    @Test
    fun loadFailureReachesCallerAndDoesNotPoisonLaterInitialization() = runBlocking {
        val owner = QueueInitializationCoordinator()
        val failure = IllegalStateException("Owned restore failure")
        assertEquals(failure, runCatching {
            owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
                load = { throw failure }, commit = { _, _ -> error("must not commit failed read") })
        }.exceptionOrNull())
        assertTrue(owner.initialize(shouldLoad = { true }, isActive = { true }, flush = { 0L },
            load = { snapshot }, commit = { _, _ -> true }))
    }
}
