package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DownloadedLyricsSyncTest {
    private val song = MediaMetadata("owned", "Owned", emptyList(), 120, genre = null)

    @Test
    fun deduplicatesRemoteTracksAndCountsEachOutcome() = runBlocking {
        val outcomes = LyricsSyncOutcome.entries
        val calls = mutableListOf<String>()
        val songs = outcomes.mapIndexed { index, _ -> song.copy(id = "$index") }
        val runner = DownloadedLyricsSync(
            { DownloadedLyricsDiscovery(songs + songs + song.copy(id = "local", isLocal = true)) },
            { it },
            { metadata -> calls += metadata.id; outcomes[metadata.id.toInt()] },
        )
        val result = runner.run {}
        assertEquals(songs.map { it.id }, calls)
        assertEquals(LyricsSyncPhase.COMPLETED, result.phase)
        assertEquals(outcomes.size, result.total)
        assertEquals(outcomes.size, result.processed)
        outcomes.forEach { assertEquals(1, result.counts[it]) }
    }

    @Test
    fun fileRemovedAfterDiscoveryNeverReachesProvider() = runBlocking {
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song)) }, { null }, { error("Missing audio") })
        val result = runner.run {}
        assertEquals(1, result.counts[LyricsSyncOutcome.UNAVAILABLE])
        assertEquals(1, result.processed)
    }

    @Test
    fun itemFailureDoesNotAbortFollowingTracks() = runBlocking {
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song, song.copy(id = "next"))) }, { it }, {
            if (it.id == song.id) throw IOException("Owned failure")
            LyricsSyncOutcome.UPDATED
        })
        val result = runner.run {}
        assertEquals(LyricsSyncPhase.COMPLETED, result.phase)
        assertEquals(1, result.counts[LyricsSyncOutcome.FAILED])
        assertEquals(1, result.counts[LyricsSyncOutcome.UPDATED])
    }

    @Test
    fun availabilityFailureIsNotPresentedAsMissingFile() = runBlocking {
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song)) }, { throw IOException("Unreadable") }, { error("No fetch") })
        val result = runner.run {}
        assertEquals(1, result.counts[LyricsSyncOutcome.FAILED])
        assertEquals(0, result.counts[LyricsSyncOutcome.UNAVAILABLE] ?: 0)
    }

    @Test
    fun discoveryFailureIsNotAnEmptySuccessfulLibrary() = runBlocking {
        val runner = DownloadedLyricsSync({ throw IOException("SAF denied") }, { it }, { error("No fetch") })
        val result = runner.run {}
        assertEquals(LyricsSyncPhase.FAILED, result.phase)
        assertEquals(0, result.processed)
    }

    @Test
    fun emptyLibraryCompletesWithoutProviderCalls() = runBlocking {
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(emptyList()) }, { error("No check") }, { error("No fetch") })
        val result = runner.run {}
        assertEquals(LyricsSyncPhase.COMPLETED, result.phase)
        assertEquals(0, result.total)
    }

    @Test
    fun cancellationPublishesPartialProgressAndDoesNotFetchNextSong() = runBlocking {
        val progress = mutableListOf<LyricsSyncProgress>()
        val started = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song, song.copy(id = "next"))) }, { it }, {
            calls += it.id
            started.complete(Unit)
            awaitCancellation()
        })
        val job = launch(start = CoroutineStart.UNDISPATCHED) { runner.run(progress::add) }
        started.await()
        assertFalse(job.isCompleted)
        job.cancelAndJoin()
        assertEquals(listOf(song.id), calls)
        assertEquals(LyricsSyncPhase.CANCELLED, progress.last().phase)
        assertEquals(0, progress.last().processed)
    }

    @Test
    fun lateProviderReturnAfterCancellingTheLastTrackCannotPublishCompletion() = runBlocking {
        val progress = mutableListOf<LyricsSyncProgress>()
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song)) }, { it }, {
            currentCoroutineContext().cancel()
            LyricsSyncOutcome.UNCHANGED
        })
        launch { runner.run(progress::add) }.join()
        assertEquals(LyricsSyncPhase.CANCELLED, progress.last().phase)
        assertEquals(0, progress.last().processed)
        assertTrue(progress.none { it.phase == LyricsSyncPhase.COMPLETED })
    }

    @Test
    fun verifiedTracksAreProcessedButAnIncompleteFolderScanCannotCompleteTheWholeBatch() = runBlocking {
        val missing = song.copy(id = "moved")
        val prepared = song.copy(localPath = "/owned/prepared.wav")
        val runner = DownloadedLyricsSync(
            { DownloadedLyricsDiscovery(listOf(song, missing), externalDiscoveryIncomplete = true) },
            { if (it.id == song.id) prepared else null },
            { assertEquals(prepared, it); LyricsSyncOutcome.PRESERVED },
        )
        val result = runner.run {}
        assertEquals(LyricsSyncPhase.PARTIAL, result.phase)
        assertTrue(result.externalDiscoveryIncomplete)
        assertEquals(2, result.processed)
        assertEquals(1, result.counts[LyricsSyncOutcome.PRESERVED])
        assertEquals(1, result.counts[LyricsSyncOutcome.UNAVAILABLE])
    }

    @Test
    fun onlyUnobservableSourcesCannotLookLikeAnEmptySuccessfulScan() = runBlocking {
        val runner = DownloadedLyricsSync(
            { DownloadedLyricsDiscovery(emptyList(), externalDiscoveryIncomplete = true) },
            { error("No verified candidate") }, { error("No lookup") },
        )
        val result = runner.run {}
        assertEquals(LyricsSyncPhase.FAILED, result.phase)
        assertTrue(result.externalDiscoveryIncomplete)
    }

    @Test
    fun cancellationOfLargeDiscoveryStopsAtTheFirstSafeBoundaryWithoutConfirmingAnyOutcome() = runBlocking {
        var visited = 0
        val progress = mutableListOf<LyricsSyncProgress>()
        val runner = DownloadedLyricsSync({
            val owner = currentCoroutineContext()
            DownloadedLyricsDiscovery(object : AbstractList<MediaMetadata>() {
                override val size = 100_000
                override fun get(index: Int): MediaMetadata {
                    visited++
                    if (index == 3) owner.cancel()
                    return song.copy(id = "own-$index")
                }
            })
        }, { error("Cancelled before processing") }, { error("No lookup") })
        launch { runner.run(progress::add) }.join()
        assertEquals(4, visited)
        assertEquals(LyricsSyncPhase.CANCELLED, progress.last().phase)
        assertEquals(0, progress.last().processed)
    }

    @Test
    fun cancellationAfterAResultMayHaveBeenSavedMarksItUnconfirmedRatherThanCountingIt() = runBlocking {
        var durableResult = false
        val progress = mutableListOf<LyricsSyncProgress>()
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song)) }, { it }, {
            durableResult = true
            currentCoroutineContext().cancel()
            LyricsSyncOutcome.UPDATED
        })
        launch { runner.run(progress::add) }.join()
        assertTrue(durableResult)
        assertEquals(LyricsSyncPhase.CANCELLED, progress.last().phase)
        assertEquals(song.title, progress.last().unconfirmedTitle)
        assertEquals(0, progress.last().processed)
        assertTrue(progress.last().counts.isEmpty())
    }

    @Test
    fun traversalIsSequentialAndPublishesCurrentTitle() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val progress = mutableListOf<LyricsSyncProgress>()
        var calls = 0
        val runner = DownloadedLyricsSync({ DownloadedLyricsDiscovery(listOf(song, song.copy(id = "next", title = "Next"))) }, { it }, {
            calls++
            if (calls == 1) release.await()
            LyricsSyncOutcome.UNCHANGED
        })
        val job = launch(start = CoroutineStart.UNDISPATCHED) { runner.run(progress::add) }
        assertEquals(1, calls)
        assertEquals("Owned", progress.last().currentTitle)
        release.complete(Unit)
        job.join()
        assertEquals(2, calls)
        assertTrue(progress.any { it.currentTitle == "Next" })
        assertEquals(2, progress.last().counts[LyricsSyncOutcome.UNCHANGED])
    }
}
