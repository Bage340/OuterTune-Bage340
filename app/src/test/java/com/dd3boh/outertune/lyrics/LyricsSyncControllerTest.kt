package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class LyricsSyncControllerTest {
    private val song = MediaMetadata("owned", "Owned", emptyList(), 120, genre = null)

    @Test
    fun repeatedStartUsesOneJobAndCanRestartAfterCompletion() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song)) }, { it }, {
            calls++
            release.await()
            LyricsSyncOutcome.UNCHANGED
        })
        val controller = LyricsSyncController(this, runner)
        assertTrue(controller.start())
        assertFalse(controller.start())
        yield()
        assertEquals(1, calls)
        release.complete(Unit)
        yield()
        assertEquals(LyricsSyncPhase.COMPLETED, controller.progress.value.phase)
        assertTrue(controller.start())
        yield()
        assertEquals(2, calls)
        assertEquals(1, controller.progress.value.processed)
    }

    @Test
    fun restartWaitsForCancelledOwnerToFinishCleanup() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cleaning = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song)) }, { it }, {
            calls++
            if (calls == 1) {
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { cleaning.complete(Unit); release.await() }
                }
            }
            LyricsSyncOutcome.UNCHANGED
        })
        val controller = LyricsSyncController(this, runner)
        controller.start()
        started.await()
        controller.cancel()
        cleaning.await()
        assertFalse(controller.start())
        release.complete(Unit)
        yield()
        assertEquals(LyricsSyncPhase.CANCELLED, controller.progress.value.phase)
        assertTrue(controller.start())
        yield()
        assertEquals(2, calls)
        assertEquals(LyricsSyncPhase.COMPLETED, controller.progress.value.phase)
    }

    @Test
    fun cancellingBeforeDispatchDoesNotLeaveDiscoveringStateForever() {
        val dispatcher = QueuedDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = LyricsSyncController(scope, DownloadedLyricsSync(
            { error("Cancelled before discovery") }, { it }, { error("No fetch") }))
        try {
            controller.start()
            assertEquals(LyricsSyncPhase.DISCOVERING, controller.progress.value.phase)
            controller.cancel()
            dispatcher.drain()
            assertEquals(LyricsSyncPhase.CANCELLED, controller.progress.value.phase)
        } finally {
            scope.cancel()
            dispatcher.drain()
        }
    }

    @Test
    fun parentScopeCancellationStopsTheBatch() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[kotlinx.coroutines.Job]))
        val controller = LyricsSyncController(scope, DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song)) }, { it }, {
            started.complete(Unit)
            awaitCancellation()
        }))
        controller.start()
        started.await()
        scope.cancel()
        yield()
        assertEquals(LyricsSyncPhase.CANCELLED, controller.progress.value.phase)
    }

    @Test
    fun replacingTheViewKeepsOneDiscoveryAndItsResult() = runBlocking {
        val discoveryEntered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var discoveries = 0
        var processed = 0
        val controller = LyricsSyncController(this, DownloadedLyricsSync({
            discoveries++
            discoveryEntered.complete(Unit)
            release.await()
            DownloadedLyricsDiscovery(listOf(song))
        }, { it }, {
            processed++
            LyricsSyncOutcome.PRESERVED
        }))

        assertTrue(controller.start())
        discoveryEntered.await()
        controller.onScreenDisposed(changingConfiguration = true)
        assertEquals(LyricsSyncPhase.DISCOVERING, controller.progress.value.phase)
        assertFalse(controller.start())
        assertEquals(1, discoveries)
        release.complete(Unit)
        yield()
        val finished = controller.progress.value
        assertEquals(LyricsSyncPhase.COMPLETED, finished.phase)
        assertEquals(1, finished.processed)
        assertEquals(1, finished.counts[LyricsSyncOutcome.PRESERVED] ?: 0)
        controller.onScreenDisposed(changingConfiguration = true)
        assertEquals(finished, controller.progress.value)
        assertEquals(1, processed)
    }

    @Test
    fun leavingAfterViewReplacementStopsTheSameOwnerWithoutInventingAnotherResult() = runBlocking {
        val laterSong = song.copy(id = "owned-next", title = "Owned next")
        val enteredNext = CompletableDeferred<Unit>()
        var fetched = 0
        val controller = LyricsSyncController(this, DownloadedLyricsSync({
            DownloadedLyricsDiscovery(listOf(song, laterSong))
        }, { it }, {
            fetched++
            if (it.id == song.id) LyricsSyncOutcome.PRESERVED
            else {
                enteredNext.complete(Unit)
                awaitCancellation()
            }
        }))

        assertTrue(controller.start())
        enteredNext.await()
        controller.onScreenDisposed(changingConfiguration = true)
        assertEquals(LyricsSyncPhase.RUNNING, controller.progress.value.phase)
        assertFalse(controller.start())
        controller.onScreenDisposed(changingConfiguration = false)
        yield()
        val finished = controller.progress.value
        assertEquals(LyricsSyncPhase.CANCELLED, finished.phase)
        assertEquals(1, finished.processed)
        assertEquals(2, finished.total)
        assertEquals(1, finished.counts[LyricsSyncOutcome.PRESERVED] ?: 0)
        assertEquals(2, fetched)
    }

    @Test
    fun explicitCancelStillWorksWhenTheFirstViewRecreatedBeforeDispatch() {
        val dispatcher = QueuedDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val controller = LyricsSyncController(scope, DownloadedLyricsSync(
            { error("Do not start cancelled discovery") }, { it }, { error("No provider lookup") }))
        try {
            controller.start()
            controller.onScreenDisposed(changingConfiguration = true)
            assertEquals(LyricsSyncPhase.DISCOVERING, controller.progress.value.phase)
            controller.cancel()
            dispatcher.drain()
            assertEquals(LyricsSyncPhase.CANCELLED, controller.progress.value.phase)
            assertEquals(0, controller.progress.value.processed)
        } finally {
            scope.cancel()
            dispatcher.drain()
        }
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val pending = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.addLast(block) }
        fun drain() { while (pending.isNotEmpty()) pending.removeFirst().run() }
    }
}
