package com.dd3boh.outertune.lyrics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LyricsFetchLocksTest {
    @Test
    fun sameSongIsSerializedWhileOtherSongsCanRunAndCompletedKeysAreReleased() = runBlocking {
        val locks = LyricsFetchLocks()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var secondRan = false
        val first = launch {
            locks.withLock("same") { started.complete(Unit); release.await() }
        }
        started.await()
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            locks.withLock("same") { secondRan = true }
        }
        locks.withLock("other") { assertFalse(secondRan) }
        assertEquals(1, locks.retainedKeys)
        release.complete(Unit)
        first.join()
        second.join()
        assertEquals(true, secondRan)
        assertEquals(0, locks.retainedKeys)
    }

    @Test
    fun cancellingWaiterDoesNotRemoveTheActiveSongsLock() = runBlocking {
        val locks = LyricsFetchLocks()
        val started = CompletableDeferred<Unit>()
        val active = launch {
            locks.withLock("song") { started.complete(Unit); awaitCancellation() }
        }
        started.await()
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
            locks.withLock("song") { error("must stay queued") }
        }
        waiter.cancelAndJoin()
        assertEquals(1, locks.retainedKeys)
        active.cancelAndJoin()
        assertEquals(0, locks.retainedKeys)
    }

    @Test
    fun exceptionsAndManyUniqueTracksLeaveNoRetainedKeys() = runBlocking {
        val locks = LyricsFetchLocks()
        repeat(1_000) { index -> locks.withLock("song$index") { Unit } }
        try {
            locks.withLock("failed") { error("failure") }
        } catch (_: IllegalStateException) {
            assertEquals(0, locks.retainedKeys)
        }
        assertEquals(0, locks.retainedKeys)
    }
}
