package com.dd3boh.outertune.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class DeferredQueueReshuffleTest {
    @Test
    fun currentRequestWaitsForPlayerEventsAndRunsOnce() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val owner = DeferredQueueReshuffle(this) { gate.await() }
        owner.request({ true }) { calls++ }
        yield()
        assertEquals(0, calls)
        gate.complete(Unit)
        yield()
        assertEquals(1, calls)
        owner.invalidate()
        assertEquals(1, calls)
    }

    @Test
    fun explicitInvalidationPreventsTheDelayedAction() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val owner = DeferredQueueReshuffle(this) { gate.await() }
        owner.request({ true }) { calls++ }
        yield()
        owner.invalidate()
        gate.complete(Unit)
        yield()
        assertEquals(0, calls)
    }

    @Test
    fun onlyTheLatestBoundaryRequestCanRun() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val owner = DeferredQueueReshuffle(this) { gate.await() }
        owner.request({ true }) { calls.add("old") }
        yield()
        owner.request({ true }) { calls.add("current") }
        yield()
        gate.complete(Unit)
        yield()
        assertEquals(listOf("current"), calls)
    }

    @Test
    fun replacedQueueOrBoardCannotReceiveOldWork() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val original = Any()
        var current = original
        var calls = 0
        val owner = DeferredQueueReshuffle(this) { gate.await() }
        owner.request({ current === original }) { calls++ }
        yield()
        current = Any()
        gate.complete(Unit)
        yield()
        assertEquals(0, calls)
    }

    @Test
    fun explicitOffOnAbaDoesNotReviveTheOldRequest() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var enabled = true
        var calls = 0
        val owner = DeferredQueueReshuffle(this) { gate.await() }
        owner.request({ enabled }) { calls++ }
        yield()
        enabled = false
        owner.invalidate()
        enabled = true
        owner.invalidate()
        gate.complete(Unit)
        yield()
        assertEquals(0, calls)
    }

    @Test
    fun serviceScopeCancellationReleasesPendingWork() = runBlocking {
        val serviceJob = SupervisorJob(coroutineContext[Job])
        val scope = CoroutineScope(coroutineContext + serviceJob)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val owner = DeferredQueueReshuffle(scope) { gate.await() }
        try {
            owner.request({ true }) { calls++ }
            yield()
            scope.cancel()
            gate.complete(Unit)
            yield()
            assertEquals(0, calls)
        } finally { scope.cancel() }
    }
}
