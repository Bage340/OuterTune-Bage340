package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticLyricsRefreshTest {
    private val key = AutomaticLyricsRefresh.Key("song", "Title", "Artist", 120, "youtube,lrclib")
    private val found = RemoteLyricsResult.Found("LrcLib", "Text", false)

    @Test
    fun overlappingDownloadAndListeningRequestsRunOnce() = runBlocking {
        val owner = AutomaticLyricsRefresh(clock = { 0L })
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val first = launch {
            owner.run(key) { calls++; started.complete(Unit); release.await(); found }
        }
        started.await()
        owner.run(key) { calls++; found }
        release.complete(Unit)
        first.join()
        owner.run(key) { calls++; found }
        assertEquals(1, calls)
    }

    @Test
    fun cooldownUsesCompletionTimeAndConfigurationIdentity() = runBlocking {
        var now = 0L
        val owner = AutomaticLyricsRefresh(clock = { now })
        var calls = 0
        owner.run(key) { calls++; now = 100_000L; found }
        now += 29_999L
        owner.run(key) { calls++; found }
        owner.run(key.copy(providerSignature = "lrclib")) { calls++; found }
        now++
        owner.run(key) { calls++; found }
        assertEquals(3, calls)
    }

    @Test
    fun preferredRateLimitBackoffIsNotLostWhenPayloadIsIdentical() = runBlocking {
        var now = 0L
        val owner = AutomaticLyricsRefresh(clock = { now })
        var calls = 0
        val fallback = found.copy(preferredFailure = LyricsFailureKind.RATE_LIMIT)
        owner.run(key) { calls++; fallback }
        now = 3_599_999L
        owner.run(key) { calls++; fallback }
        now++
        owner.run(key) { calls++; fallback }
        assertEquals(2, calls)
    }

    @Test
    fun metadataChangesAndMonotonicClockRollbackDoNotReuseStaleAttempts() = runBlocking {
        var now = 100L
        val owner = AutomaticLyricsRefresh(clock = { now })
        var calls = 0
        owner.run(key) { calls++; found }
        owner.run(key.copy(albumTitle = "Different album")) { calls++; found }
        owner.run(key.copy(isLocal = true, localPath = "/owned/song.mp3")) { calls++; found }
        now = 0L
        owner.run(key) { calls++; found }
        assertEquals(4, calls)
    }

    @Test
    fun cancellationReleasesEntryAndPermitWithoutCooldown() = runBlocking {
        val owner = AutomaticLyricsRefresh(parallelism = 1, clock = { 0L })
        val started = CompletableDeferred<Unit>()
        val cancelled = launch {
            owner.run(key) { started.complete(Unit); awaitCancellation() }
        }
        started.await()
        cancelled.cancelAndJoin()
        var calls = 0
        owner.run(key) { calls++; found }
        assertEquals(1, calls)
    }

    @Test
    fun boundedRetentionNeverEvictsActiveOrQueuedWork() = runBlocking {
        val owner = AutomaticLyricsRefresh(parallelism = 1, capacity = 2, clock = { 0L })
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val first = launch {
            owner.run(key) { calls++; started.complete(Unit); release.await(); found }
        }
        started.await()
        val queued = launch(start = CoroutineStart.UNDISPATCHED) {
            owner.run(key.copy(mediaId = "queued")) { calls++; found }
        }
        owner.run(key.copy(mediaId = "overflow")) { error("capacity must reject excess work") }
        owner.run(key) { error("active work must not be evicted") }
        release.complete(Unit)
        first.join()
        queued.join()
        owner.run(key.copy(mediaId = "new")) { calls++; found }
        assertEquals(3, calls)
    }

    @Test
    fun concurrencyLimitAppliesAcrossDifferentSongs() = runBlocking {
        val owner = AutomaticLyricsRefresh(parallelism = 2, clock = { 0L })
        val release = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        val jobs = (1..8).map { index ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                owner.run(key.copy(mediaId = "song$index")) {
                    active++
                    peak = maxOf(peak, active)
                    release.await()
                    active--
                    found
                }
            }
        }
        assertEquals(2, active)
        release.complete(Unit)
        jobs.forEach { it.join() }
        assertEquals(2, peak)
        assertEquals(0, active)
    }

    @Test
    fun providerExceptionsPropagateButDoNotCreateRetryStorm() = runBlocking {
        var now = 0L
        val owner = AutomaticLyricsRefresh(clock = { now })
        var propagated = false
        try {
            owner.run(key) { error("provider defect") }
        } catch (_: IllegalStateException) {
            propagated = true
        }
        assertTrue(propagated)
        owner.run(key) { error("failure cooldown must apply") }
        now = PREFERRED_FAILURE_RETRY_MS
        var retried = false
        owner.run(key) { retried = true; found }
        assertTrue(retried)
    }

    @Test
    fun manualSelectedAndLegacyPositiveRowsAreProtectedBeforeRemoteRequest() {
        val manual = LyricsEntity("song", "Text")
        assertFalse(canAutomaticallyRefreshLyrics(manual))
        assertFalse(canAutomaticallyRefreshLyrics(manual.copy(provider = "LrcLib")))
        assertFalse(canAutomaticallyRefreshLyrics(manual.copy(lastCheckedAt = 100, providerSignature = "lrclib")))
        assertFalse(canAutomaticallyRefreshLyrics(manual.copy(provider = "LrcLib", providerSignature = "lrclib")))
        assertTrue(canAutomaticallyRefreshLyrics(manual.copy(provider = "LrcLib", lastCheckedAt = 100, providerSignature = "lrclib")))
        assertTrue(canAutomaticallyRefreshLyrics(null))
        assertTrue(canAutomaticallyRefreshLyrics(manual.copy(lyrics = LYRICS_NOT_FOUND)))
    }

    @Test
    fun joiningFailureWaitsForOwnerAndRetainsOutcomeDuringCooldown() = runBlocking {
        val owner = AutomaticLyricsRefresh(clock = { 0L })
        val release = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            owner.run(key) { release.await(); RemoteLyricsResult.Indeterminate }
        }
        val joined = async(start = CoroutineStart.UNDISPATCHED) {
            owner.run(key, awaitExisting = true) { error("must join existing lookup") }
        }
        assertFalse(joined.isCompleted)
        release.complete(Unit)
        first.join()
        assertEquals(RemoteLyricsResult.Indeterminate, joined.await())
        assertEquals(RemoteLyricsResult.Indeterminate,
            owner.run(key, awaitExisting = true) { error("failure cooldown must apply") })
    }

    @Test
    fun cancellingOwnerUnblocksJoinersWithoutCoolingDownTheNextAttempt() = runBlocking {
        val owner = AutomaticLyricsRefresh(clock = { 0L })
        val first = launch(start = CoroutineStart.UNDISPATCHED) { owner.run(key) { awaitCancellation() } }
        val joined = async(start = CoroutineStart.UNDISPATCHED) {
            owner.run(key, awaitExisting = true) { error("must join owner") }
        }
        first.cancelAndJoin()
        assertEquals(RemoteLyricsResult.Indeterminate, joined.await())
        assertEquals(found, owner.run(key) { found })
    }

    @Test
    fun completedOwnerRetainsNoSecondCopyOfTheLyricsPayload() = runBlocking {
        val owner = AutomaticLyricsRefresh(clock = { 0L })
        assertEquals(found, owner.run(key) { found })
        assertEquals(null, owner.run(key, awaitExisting = true) { error("healthy cooldown must apply") })
    }

    @Test
    fun summaryRetainsSuccessfulResolutionWithoutRetainingRawLyrics() = runBlocking {
        val owner = AutomaticLyricsRefresh(clock = { 0L })
        owner.run(key) { found }
        assertEquals(AutomaticLyricsRefresh.Outcome.FOUND,
            owner.summarize(key) { error("Reuse healthy outcome") })
        assertEquals(null, owner.run(key, awaitExisting = true) { error("No retained payload") })
    }

    @Test
    fun cancellingSummaryWaiterDoesNotCancelTheExistingOwner() = runBlocking {
        val owner = AutomaticLyricsRefresh(clock = { 0L })
        val release = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { owner.run(key) { release.await(); found } }
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
            owner.summarize(key) { error("Join owner") }
        }
        waiter.cancelAndJoin()
        assertTrue(first.isActive)
        release.complete(Unit)
        first.join()
        assertEquals(AutomaticLyricsRefresh.Outcome.FOUND, owner.summarize(key) { error("Reuse outcome") })
    }
}
