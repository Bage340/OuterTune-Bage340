package com.dd3boh.outertune.ui.dialog

import com.dd3boh.outertune.utils.PlaylistTargetOperations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class ConfirmedPlaylistAdditionTest {
    @Test fun cancellingWaitingSyncDoesNotBlockOtherTargetsOrTheNextOwner() = runBlocking {
        withTimeout(2_000) {
            val targets = PlaylistTargetOperations()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val owner = launch {
                targets.withTarget("target") { entered.complete(Unit); release.await() }
            }
            entered.await()
            val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
                targets.withTarget("target") { fail("Cancelled waiter must not run") }
            }
            assertEquals("independent", targets.withTarget("other") { "independent" })
            waiter.cancelAndJoin()
            release.complete(Unit)
            owner.join()
            assertEquals("next owner", targets.withTarget("target") { "next owner" })
        }
    }

    @Test fun failedTargetOperationReleasesOwnershipForTheNextCaller() = runBlocking {
        withTimeout(2_000) {
            val targets = PlaylistTargetOperations()
            val failure = IllegalStateException("fixture failure")
            try {
                targets.withTarget("target") { throw failure }
                fail("Operation failure must propagate")
            } catch (actual: IllegalStateException) {
                assertSame(failure, actual)
            }
            assertEquals("next owner", targets.withTarget("target") { "next owner" })
        }
    }

    @Test fun failedFinalReadbackIsReportedWithoutASecondReadback() = runBlocking {
        var reads = 0
        try {
            addConfirmedPlaylistSongs(listOf("A"), remoteAdd = {}, localAdd = {},
                reconcile = { reads++; throw java.io.IOException("readback unavailable") },
                reconcileAfterSuccess = true,
            )
            fail("Final readback failure must be reported")
        } catch (_: PlaylistAdditionReconciliationException) {
            assertEquals(1, reads)
        }
    }

    @Test fun timedOutFinalReadbackReportsUncertaintyRatherThanUserCancellation() = runBlocking {
        var reads = 0
        try {
            addConfirmedPlaylistSongs(listOf("A"), remoteAdd = {}, localAdd = {},
                reconcile = { reads++; withTimeout(1) { delay(1000); true } },
                reconcileAfterSuccess = true,
            )
            fail("Final readback timeout must be reported")
        } catch (actual: Exception) {
            assertEquals(PlaylistAdditionReconciliationException::class.java, actual.javaClass)
            assertEquals(TimeoutCancellationException::class.java, actual.cause?.javaClass)
            assertEquals(1, reads)
        }
    }

    @Test fun chunksCommitInOrderAndProgressCountsDuplicateOccurrences() = runBlocking {
        val songs = (1..101).map { "same" }
        val stored = mutableListOf<String>()
        val events = mutableListOf<String>()
        val progress = mutableListOf<Int>()
        addConfirmedPlaylistSongs(songs,
            remoteAdd = { events += "send:${it.size}" },
            localAdd = { stored += it; events += "commit:${it.size}" },
            onProgress = { progress += it.completed },
        )
        assertEquals(listOf("send:50", "commit:50", "send:50", "commit:50", "send:1", "commit:1"), events)
        assertEquals(songs, stored)
        assertEquals(listOf(0, 50, 100, 101), progress)
    }

    @Test fun ambiguousRemoteFailureReadsBackOnceWithoutReplayOrOptimisticWrite() = runBlocking {
        val stored = mutableListOf<String>()
        var sends = 0
        var readbacks = 0
        try {
            addConfirmedPlaylistSongs(listOf("A", "B"),
                remoteAdd = { sends++; error("lost acknowledgement") },
                localAdd = { stored += it },
                reconcile = { readbacks++; stored += "A"; true },
            )
            fail("Unknown remote result must remain a failure")
        } catch (_: IllegalStateException) {
            assertEquals(listOf("A"), stored)
            assertEquals(1, sends)
            assertEquals(1, readbacks)
        }
    }

    @Test fun cancellationDuringSecondRequestRetainsFirstChunkAndReconciles() = runBlocking {
        val secondRequest = CompletableDeferred<Unit>()
        val cancellation = CompletableDeferred<CancellationException>()
        val stored = mutableListOf<String>()
        var requests = 0
        var readbacks = 0
        val job = launch {
            try {
                addConfirmedPlaylistSongs((1..51).map { "song-$it" },
                    remoteAdd = { if (++requests == 2) { secondRequest.complete(Unit); awaitCancellation() } },
                    localAdd = { stored += it },
                    reconcile = { readbacks++; true },
                )
            } catch (error: CancellationException) {
                cancellation.complete(error)
                throw error
            }
        }
        secondRequest.await()
        job.cancelAndJoin()
        assertEquals((1..50).map { "song-$it" }, stored)
        assertEquals(2, requests)
        assertEquals(1, readbacks)
        assertEquals(true, cancellation.isCompleted)
    }

    @Test fun cancellationBeforeFirstMutationDoesNotReadBack() = runBlocking {
        var writes = 0
        var reads = 0
        try {
            addConfirmedPlaylistSongs(listOf("A"),
                remoteAdd = { writes++ }, localAdd = { writes++ },
                reconcile = { reads++; true },
                onProgress = { throw CancellationException("cancelled during preparation") },
            )
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            assertEquals(0, writes)
            assertEquals(0, reads)
        }
    }

    @Test fun localOnlyAdditionNeverSendsOrReconciles() = runBlocking {
        val stored = mutableListOf<String>()
        addConfirmedPlaylistSongs(listOf("local", "local"),
            remoteAdd = { error("Must not send local songs") },
            localAdd = { stored += it },
            needsRemote = { false },
            reconcile = { error("No remote changes to reconcile") },
            reconcileAfterSuccess = true,
        )
        assertEquals(listOf("local", "local"), stored)
    }

    @Test fun failedLocalCommitAfterAcknowledgementReadsBackRemoteState() = runBlocking {
        var reads = 0
        try {
            addConfirmedPlaylistSongs(listOf("A"),
                remoteAdd = {}, localAdd = { error("database failed") },
                reconcile = { reads++; true },
            )
            fail("Local failure must propagate")
        } catch (_: IllegalStateException) { assertEquals(1, reads) }
    }

    @Test fun failedReconciliationReportsUncertainStateAndPreservesCancellation() = runBlocking {
        for (failure in listOf(IllegalStateException("missing ack"), CancellationException("cancelled"))) {
            try {
                addConfirmedPlaylistSongs(listOf("A"),
                    remoteAdd = { throw failure }, localAdd = { error("No optimistic commit") },
                    reconcile = { false },
                )
                fail("Failure must propagate")
            } catch (actual: Exception) {
                if (failure is CancellationException) {
                    assertSame(failure, actual)
                    assertEquals(1, actual.suppressed.size)
                } else {
                    assertEquals(PlaylistAdditionReconciliationException::class.java, actual.javaClass)
                    assertSame(failure, actual.cause)
                }
            }
        }
    }

    @Test fun sameTargetCannotMutateConcurrentlyAndIsReleasedAfterCancellation() = runBlocking {
        val coordinator = PlaylistAdditionCoordinator()
        val entered = CompletableDeferred<Unit>()
        val first = launch { coordinator.withTarget("target") { entered.complete(Unit); awaitCancellation() } }
        entered.await()
        try {
            coordinator.withTarget("target") { fail("Concurrent target mutation must not start") }
            fail("Busy target must be rejected")
        } catch (_: PlaylistAdditionTargetBusyException) {
            assertEquals("other target works", coordinator.withTarget("other") { "other target works" })
        }
        first.cancelAndJoin()
        assertEquals("released", coordinator.withTarget("target") { "released" })
    }

    @Test fun confirmedFirstChunkSurvivesFailureOfTheNextChunk() = runBlocking {
        val songs = (1..51).map { "song-$it" }
        val stored = mutableListOf<String>()
        var sends = 0
        try {
            addConfirmedPlaylistSongs(songs,
                remoteAdd = { if (++sends == 2) error("second request failed") },
                localAdd = { stored += it },
            )
            fail("Second request must fail")
        } catch (_: IllegalStateException) {
            assertEquals((1..50).map { "song-$it" }, stored)
            assertEquals(2, sends)
        }
    }

    @Test fun allConfirmationChoicesSendTheSameEffectiveSongsToBothStores() = runBlocking {
        val songs = listOf("A", "B", "B")
        for (skip in listOf(emptySet(), setOf("A"))) {
            val events = mutableListOf<Pair<String, List<String>>>()
            addConfirmedPlaylistSongs(songs, skip,
                remoteAdd = { events += "remote" to it },
                localAdd = { events += "local" to it },
            )
            val expected = if (skip.isEmpty()) songs else listOf("B", "B")
            assertEquals(listOf("remote" to expected, "local" to expected), events)
        }
    }

    @Test fun remoteFailureOrCancellationNeverCommitsLocalSuccess() = runBlocking {
        for (failure in listOf(IllegalStateException("remote failed"), CancellationException("cancelled"))) {
            var localWrites = 0
            try {
                addConfirmedPlaylistSongs(listOf("A"),
                    remoteAdd = { throw failure },
                    localAdd = { localWrites++ },
                )
                fail("Remote failure must propagate")
            } catch (actual: Exception) {
                assertSame(failure, actual)
            }
            assertEquals(0, localWrites)
        }
    }

    @Test fun skippingEveryDuplicateDoesNotSendAnEmptyWrite() = runBlocking {
        var writes = 0
        addConfirmedPlaylistSongs(listOf("A"), setOf("A"),
            remoteAdd = { writes++ }, localAdd = { writes++ },
        )
        assertEquals(0, writes)
    }
}
