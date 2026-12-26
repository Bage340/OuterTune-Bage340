package com.dd3boh.outertune.lyrics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class LyricsFetchStateTest {
    @Test
    fun transientFailureEndsLoadingAndRetryRunsOnce() = runBlocking {
        val coordinator = LyricsFetchCoordinator()
        var calls = 0
        coordinator.fetch("song") {
            calls++
            assertEquals(LyricsFetchStatus.LOADING, coordinator.states.value["song"]?.status)
            RemoteLyricsResult.Indeterminate
        }
        assertEquals(LyricsFetchStatus.FAILED, coordinator.states.value["song"]?.status)
        coordinator.fetch("song") {
            calls++
            RemoteLyricsResult.Found("test", "lyrics", false)
        }
        assertEquals(2, calls)
        assertEquals(LyricsFetchStatus.READY, coordinator.states.value["song"]?.status)
    }

    @Test
    fun timeoutAndExceptionTerminateLoading() = runBlocking {
        val coordinator = LyricsFetchCoordinator()
        try {
            withTimeout(20) { coordinator.fetch("timeout") { awaitCancellation() } }
            fail("timeout must propagate")
        } catch (_: CancellationException) { }
        assertEquals(LyricsFetchStatus.FAILED, coordinator.states.value["timeout"]?.status)
        try {
            coordinator.fetch("exception") { throw IllegalStateException("failed") }
            fail("exception must propagate")
        } catch (_: IllegalStateException) { }
        assertEquals(LyricsFetchStatus.FAILED, coordinator.states.value["exception"]?.status)
    }

    @Test
    fun cancellationClearsLoadingAndPropagates() = runBlocking {
        val coordinator = LyricsFetchCoordinator()
        val started = CompletableDeferred<Unit>()
        val fetch = async {
            coordinator.fetch("song") { started.complete(Unit); awaitCancellation() }
        }
        started.await()
        fetch.cancel()
        try { fetch.await(); fail("cancel must propagate") } catch (_: CancellationException) { }
        assertEquals(LyricsFetchStatus.IDLE, coordinator.states.value["song"]?.status)
        assertEquals(LyricsFetchStatus.IDLE, lyricsDisplayStatus(false, false, coordinator.states.value.getValue("song").status))
        coordinator.fetch("song") { RemoteLyricsResult.Found("test", "retry", false) }
        assertEquals(LyricsFetchStatus.READY, coordinator.states.value["song"]?.status)
    }

    @Test
    fun cancelledOldRequestCannotReplaceNewLoadingOrReadyState() = runBlocking {
        for (completeNewFirst in listOf(false, true)) {
            val coordinator = LyricsFetchCoordinator()
            val oldStarted = CompletableDeferred<Unit>()
            val oldRequest = launch {
                coordinator.fetch("song") { oldStarted.complete(Unit); awaitCancellation() }
            }
            oldStarted.await()
            coordinator.fetch("other") { RemoteLyricsResult.DefinitiveNotFound }
            val newStarted = CompletableDeferred<Unit>()
            val releaseNew = CompletableDeferred<Unit>()
            val newRequest = launch {
                coordinator.fetch("song") {
                    newStarted.complete(Unit)
                    releaseNew.await()
                    RemoteLyricsResult.Found("test", "new", false)
                }
            }
            newStarted.await()
            if (completeNewFirst) {
                releaseNew.complete(Unit)
                newRequest.join()
            }
            oldRequest.cancelAndJoin()
            assertEquals(
                if (completeNewFirst) LyricsFetchStatus.READY else LyricsFetchStatus.LOADING,
                coordinator.states.value["song"]?.status,
            )
            assertEquals(LyricsFetchStatus.NOT_FOUND, coordinator.states.value["other"]?.status)
            releaseNew.complete(Unit)
            newRequest.join()
            assertEquals(LyricsFetchStatus.READY, coordinator.states.value["song"]?.status)
        }
    }

    @Test
    fun lateOldRequestCannotReplaceNewRequestOrOtherTrack() = runBlocking {
        val coordinator = LyricsFetchCoordinator()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val old = launch {
            coordinator.fetch("song") { started.complete(Unit); release.await(); RemoteLyricsResult.Indeterminate }
        }
        started.await()
        coordinator.fetch("other") { RemoteLyricsResult.DefinitiveNotFound }
        coordinator.fetch("song") { RemoteLyricsResult.Found("test", "new", false) }
        release.complete(Unit)
        old.join()
        assertEquals(LyricsFetchStatus.READY, coordinator.states.value["song"]?.status)
        assertEquals(LyricsFetchStatus.NOT_FOUND, coordinator.states.value["other"]?.status)
    }

    @Test
    fun cachedTextSurvivesOnlyTheCurrentTracksRefreshAndTransientFailure() = runBlocking {
        val coordinator = LyricsFetchCoordinator()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val active = launch {
            coordinator.fetch("cached") {
                started.complete(Unit)
                release.await()
                RemoteLyricsResult.Indeterminate
            }
        }
        started.await()
        val loading = coordinator.states.value.getValue("cached").status
        assertEquals(LyricsFetchStatus.LOADING, loading)
        assertEquals(LyricsFetchStatus.READY, lyricsDisplayStatus(true, false, loading))
        assertEquals(LyricsFetchStatus.IDLE, coordinator.states.value["other"]?.status ?: LyricsFetchStatus.IDLE)
        release.complete(Unit)
        active.join()
        val failed = coordinator.states.value.getValue("cached").status
        assertEquals(LyricsFetchStatus.FAILED, failed)
        assertEquals(LyricsFetchStatus.READY, lyricsDisplayStatus(true, false, failed))
    }

    @Test
    fun refreshOriginIsBoundToCurrentRequestAndOnlyAutomaticStatusIsHiddenByPreferredLocal() = runBlocking {
        val coordinator = LyricsFetchCoordinator()
        val automaticStarted = CompletableDeferred<Unit>()
        val releaseAutomatic = CompletableDeferred<Unit>()
        val automatic = launch {
            coordinator.fetch("song", LyricsLookupOrigin.AUTOMATIC) {
                automaticStarted.complete(Unit)
                releaseAutomatic.await()
                RemoteLyricsResult.Indeterminate
            }
        }
        automaticStarted.await()
        val auto = coordinator.states.value.getValue("song")
        assertEquals(LyricsFetchStatus.IDLE, lyricsFetchForDisplay(auto, preferredLocalVisible = true))
        assertEquals(LyricsFetchStatus.LOADING, lyricsFetchForDisplay(auto, preferredLocalVisible = false))

        coordinator.fetch("song", LyricsLookupOrigin.EXPLICIT) { RemoteLyricsResult.Indeterminate }
        releaseAutomatic.complete(Unit)
        automatic.join()

        val explicit = coordinator.states.value.getValue("song")
        assertEquals(LyricsLookupOrigin.EXPLICIT, explicit.origin)
        assertEquals(LyricsFetchStatus.FAILED, lyricsFetchForDisplay(explicit, preferredLocalVisible = true))
        assertEquals(LyricsFetchStatus.IDLE, lyricsFetchForDisplay(null, preferredLocalVisible = true))
        val failedAuto = LyricsFetchObservation(LyricsFetchStatus.FAILED, LyricsLookupOrigin.AUTOMATIC)
        assertEquals(LyricsFetchStatus.IDLE, lyricsFetchForDisplay(failedAuto, preferredLocalVisible = true))
        assertEquals(LyricsFetchStatus.FAILED, lyricsFetchForDisplay(failedAuto, preferredLocalVisible = false))
    }

    @Test
    fun terminalRetentionIsBoundedAndDoesNotEvictLoading() = runBlocking {
        val coordinator = LyricsFetchCoordinator(2)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val active = launch {
            coordinator.fetch("active") { started.complete(Unit); release.await(); RemoteLyricsResult.Indeterminate }
        }
        started.await()
        repeat(10) { index -> coordinator.fetch("song$index") { RemoteLyricsResult.Indeterminate } }
        assertEquals(LyricsFetchStatus.LOADING, coordinator.states.value["active"]?.status)
        assertEquals(3, coordinator.states.value.size)
        release.complete(Unit)
        active.join()
        assertEquals(2, coordinator.states.value.size)
    }

    @Test
    fun displayKeepsUsableLyricsBeforeFailureOrRefreshAndAbsenceIsDefinitive() {
        LyricsFetchStatus.entries.forEach { state ->
            assertEquals(LyricsFetchStatus.READY, lyricsDisplayStatus(true, false, state))
        }
        assertEquals(LyricsFetchStatus.LOADING, lyricsDisplayStatus(false, true, LyricsFetchStatus.LOADING))
        assertEquals(LyricsFetchStatus.NOT_FOUND, lyricsDisplayStatus(false, true, LyricsFetchStatus.IDLE))
        assertEquals(LyricsFetchStatus.FAILED, lyricsDisplayStatus(false, true, LyricsFetchStatus.FAILED))
        assertEquals(LyricsFetchStatus.FAILED, lyricsDisplayStatus(false, false, LyricsFetchStatus.FAILED))
        assertEquals(LyricsFetchStatus.IDLE, lyricsDisplayStatus(false, false, LyricsFetchStatus.IDLE))
    }
}
