package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.viewmodels.LibrarySearchInput
import com.dd3boh.outertune.viewmodels.LibrarySearchSession
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalQueuePreflightTest {
    @get:Rule val folder = TemporaryFolder()

    // Single-threaded deterministic progression using only the already shipped coroutine runtime.
    private class ManualDispatcher : CoroutineDispatcher() {
        private val waiting = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            waiting.addLast(block)
        }

        fun drain() {
            var steps = 0
            while (waiting.isNotEmpty()) {
                check(++steps <= 100) { "Unexpected unbounded test dispatch" }
                waiting.removeFirst().run()
            }
        }
    }

    private fun controlled(
        block: (LocalQueuePreflight, CoroutineScope, ManualDispatcher) -> Unit,
    ) {
        val dispatcher = ManualDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            block(LocalQueuePreflight(dispatcher), scope, dispatcher)
        } finally {
            scope.cancel()
            dispatcher.drain()
        }
    }

    private fun song(id: String, path: String?, local: Boolean = true) = MediaMetadata(
        id = id, title = id, artists = emptyList(), genre = null, duration = 9,
        isLocal = local, localPath = path, composeUidWorkaround = 0.0,
    )

    private suspend fun plan(
        source: List<MediaMetadata>,
        index: Int? = null,
        availability: (String?) -> Boolean = ::isReadableLocalAudioFile,
    ) = planLocalQueue(source, index, { it.localPath.takeIf { _ -> it.isLocal } }, { it }, availability)

    @Test
    fun mixedLibraryResultsPreserveCatalogEntriesWithoutClaimingTheyAreLocalFiles() = runBlocking {
        val missing = song("missing", "/owned/missing")
        val owned = song("owned", "/owned/ready")
        val catalog = song("catalog", null, local = false)
        val rows = listOf(missing, catalog, owned)
        val probes = mutableListOf<String?>()
        suspend fun prepare(index: Int) = planLocalQueue(
            rows, index, { it.localPath }, { it },
            isReadable = { path -> probes += path; path == owned.localPath },
            retainCatalogEntry = { !it.isLocal },
        )
        assertEquals(LocalQueuePlan.Ready(listOf(catalog, owned), 1), prepare(2))
        assertEquals(setOf(missing.localPath, owned.localPath), probes.toSet())
        probes.clear()
        assertEquals(LocalQueuePlan.Rejected(LocalQueueRejection.SELECTED_FILE_UNAVAILABLE), prepare(0))
        assertEquals(listOf(missing.localPath), probes)
        assertEquals(LocalQueuePlan.Ready(listOf(catalog, owned), 0), prepare(1))
    }

    @Test
    fun newLibrarySearchInputRejectsAnAlreadyPreparingOldRowAtTheQueueCommit() =
        controlled { gate, scope, dispatcher ->
            val owner = Any()
            val search = LibrarySearchSession()
            search.submit(LibrarySearchInput("old", owner, 1))
            val visible = search.request.value
            val read = CompletableDeferred<String>()
            val committed = mutableListOf<String>()
            gate.request(owner, scope, prepare = { withContext(NonCancellable) { read.await() } },
                isCurrent = { search.accepts(visible) }, apply = { committed += it })
            dispatcher.drain()
            search.submit(LibrarySearchInput("new", owner, 2))
            read.complete("old stopped row")
            dispatcher.drain()
            assertTrue(committed.isEmpty())
        }

    @Test
    fun onlyAReadableNonemptyFileIsConsidered() {
        val valid = folder.newFile("valid.wav").also { it.writeBytes(byteArrayOf(11, 12)) }
        val empty = folder.newFile("empty.wav")
        val dir = folder.newFolder("folder")
        assertTrue(isReadableLocalAudioFile(valid.path))
        assertFalse(isReadableLocalAudioFile(empty.path))
        assertFalse(isReadableLocalAudioFile(dir.path))
        assertFalse(isReadableLocalAudioFile(File(folder.root, "absent.wav").path))
        assertFalse(isReadableLocalAudioFile(null))
        assertFalse(isReadableLocalAudioFile(" "))
    }

    @Test
    fun clickedSecondOccurrenceIsRemappedWithoutDeduplication() = runBlocking {
        val a = song("a", "path-A")
        val empty = song("zero", "path-empty")
        val b = song("b", "path-B")
        val probes = mutableListOf<String?>()
        val r = plan(listOf(a, empty, a, b), index = 2) { path ->
            probes.add(path)
            path != empty.localPath
        }
        assertEquals(LocalQueuePlan.Ready(listOf(a, a, b), startIndex = 1), r)
        assertEquals(1, probes.count { it == a.localPath })
        assertEquals(setOf(a.localPath, b.localPath, empty.localPath), probes.toSet())
    }

    @Test
    fun refusingChosenMissingTrackDoesNotProbeOrSubstituteHealthyNeighbor() = runBlocking {
        val a = song("a", "valid")
        val empty = song("zero", "empty")
        val probes = mutableListOf<String?>()
        val r = plan(listOf(a, empty), index = 1) { path ->
            probes.add(path)
            path == a.localPath
        }
        assertEquals(LocalQueuePlan.Rejected(LocalQueueRejection.SELECTED_FILE_UNAVAILABLE), r)
        assertEquals(listOf(empty.localPath), probes)
    }

    @Test
    fun emptyBulkAndNonlocalOrBlankRecordsCannotProduceANewQueue() = runBlocking {
        val rows = listOf(song("online", "foreign", local = false), song("blank", " "), song("missing", null))
        assertEquals(LocalQueuePlan.Rejected(LocalQueueRejection.NO_READABLE_FILES), plan(rows) {
            error("Must not test a nonlocal or blank path")
        })
        assertEquals(LocalQueuePlan.Rejected(LocalQueueRejection.NO_READABLE_FILES), plan(emptyList()))
    }

    @Test
    fun inconsistentSelectionCannotFallBackToFirstOccurrence() = runBlocking {
        val a = song("a", "present")
        assertEquals(LocalQueuePlan.Rejected(LocalQueueRejection.SELECTED_FILE_UNAVAILABLE), plan(listOf(a), 5) {
            error("No file probe when the selection does not exist")
        })
    }

    @Test
    fun returnedFileIsRecheckedForTheNextRequestWithoutChangingItsRecord() = runBlocking {
        val file = File(folder.root, "later.wav")
        val row = song("a", file.path)
        assertEquals(LocalQueuePlan.Rejected(LocalQueueRejection.NO_READABLE_FILES), plan(listOf(row)))
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(LocalQueuePlan.Ready(listOf(row), startIndex = 0), plan(listOf(row)))
    }

    @Test
    fun onlyTheSamePendingResumeIsCancelledByASecondTap() = controlled { gate, scope, dispatcher ->
        val resume = Any()
        val browser = Any()
        val applied = mutableListOf<String>()
        gate.request(resume, scope, prepare = { "resume" }, isCurrent = { true }, apply = { applied.add(it) })
        assertFalse(gate.cancel(browser))
        assertTrue(gate.cancel(resume))
        assertFalse(gate.cancel(resume))
        dispatcher.drain()
        assertTrue(applied.isEmpty())

        gate.request(browser, scope, prepare = { "other" }, isCurrent = { true }, apply = { applied.add(it) })
        assertFalse(gate.cancel(resume))
        dispatcher.drain()
        assertEquals(listOf("other"), applied)
    }

    @Test
    fun lateReadFromOlderRequestCannotCommitAfterNewerRequest() = controlled { preflight, scope, dispatcher ->
        val releaseOld = CompletableDeferred<Unit>()
        val commits = mutableListOf<Int>()
        try {
            preflight.request(Any(), scope, prepare = {
                withContext(NonCancellable) { releaseOld.await() }
                1
            }, isCurrent = { true }, apply = { commits.add(it) })
            dispatcher.drain()
            preflight.request(Any(), scope, prepare = { 2 }, isCurrent = { true }, apply = { commits.add(it) })
            dispatcher.drain()
        } finally {
            releaseOld.complete(Unit)
            dispatcher.drain()
        }
        assertEquals(listOf(2), commits)
    }

    @Test
    fun disposeOfOneSurfaceCanOnlyCancelItsOwnPendingAction() = controlled { preflight, scope, dispatcher ->
        val oldOwner = Any()
        val newOwner = Any()
        val gate = CompletableDeferred<Unit>()
        val commits = mutableListOf<Int>()
        preflight.request(newOwner, scope, prepare = { gate.await(); 7 }, isCurrent = { true }, apply = { commits.add(it) })
        dispatcher.drain()
        preflight.cancel(oldOwner)
        gate.complete(Unit)
        dispatcher.drain()
        assertEquals(listOf(7), commits)
    }

    @Test
    fun changedQueueSnapshotCannotCommitAndExplicitTransportInvalidatesARequest() = controlled { preflight, scope, dispatcher ->
        val gate = CompletableDeferred<Unit>()
        var unchanged = true
        val commits = mutableListOf<Int>()

        preflight.request(Any(), scope, prepare = { gate.await(); 8 }, isCurrent = { unchanged }, apply = { commits.add(it) })
        dispatcher.drain()
        unchanged = false
        gate.complete(Unit)
        dispatcher.drain()

        preflight.request(Any(), scope, prepare = { 9 }, isCurrent = { true }, apply = { commits.add(it) })
        preflight.cancel()
        dispatcher.drain()
        assertTrue(commits.isEmpty())
    }
}
