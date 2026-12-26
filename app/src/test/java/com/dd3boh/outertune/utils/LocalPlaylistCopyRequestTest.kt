package com.dd3boh.outertune.utils

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.pages.PlaylistPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocalPlaylistCopyRequestTest {
    private val source = PlaylistItem("PLsource", "Source", null, null, null, null, null, null, false)
    private val page = PlaylistPage(source, listOf("one", "two", "one").map {
        SongItem(it, it, emptyList(), thumbnail = "owned-thumbnail", setVideoId = "source-$it")
    }, null, null)

    @Test fun repeatedIntentKeepsOneTargetAndDoesNotReloadOrWrite() = fixture { database, writes ->
        val loads = AtomicInteger()
        val request = LocalPlaylistCopyRequest(database, source.id, " Copy ") {
            loads.incrementAndGet()
            page
        }
        val first = request.execute()
        val writesAfterFirst = writes.get()
        val repeated = request.execute()
        assertEquals(first, repeated)
        assertEquals(1, loads.get())
        assertEquals(writesAfterFirst, writes.get())
        assertEquals(1, database.playlistEntities().size)
        assertEquals("Copy", first.name)
        assertTrue(first.isLocal && first.isEditable && first.browseId == null)
        assertEquals(listOf("one", "two", "one"), database.transferPlaylistSongs(first.id).map { it.song.id })
        assertEquals(LocalPlaylistCopyPhase.COMPLETED, request.phase.value)
    }

    @Test fun loaderFailureWritesNothingAndExplicitRetryCanSucceed() = fixture { database, writes ->
        var unavailable = true
        val loads = AtomicInteger()
        val request = LocalPlaylistCopyRequest(database, source.id, "Copy") {
            loads.incrementAndGet()
            check(!unavailable) { "Owned unavailable fixture" }
            page
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { request.execute() } }
        assertEquals(0, writes.get())
        assertEquals(LocalPlaylistCopyPhase.IDLE, request.phase.value)
        unavailable = false
        request.execute()
        assertEquals(2, loads.get())
        assertEquals(1, database.playlistEntities().size)
    }

    @Test fun cancellationDuringLoadLeavesNoRowsAndAllowsExplicitRetry() = fixture { database, writes ->
        val entered = CompletableDeferred<Unit>()
        var waitForCancellation = true
        val request = LocalPlaylistCopyRequest(database, source.id, "Copy") {
            if (waitForCancellation) {
                entered.complete(Unit)
                awaitCancellation()
            }
            page
        }
        coroutineScope {
            val running = launch { request.execute() }
            entered.await()
            running.cancelAndJoin()
        }
        assertEquals(0, writes.get())
        assertTrue(database.playlistEntities().isEmpty())
        waitForCancellation = false
        request.execute()
        assertEquals(1, database.playlistEntities().size)
    }

    @Test fun concurrentGestureOnSameRequestIsBusyInsteadOfCreatingAnotherTarget() = fixture { database, _ ->
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val request = LocalPlaylistCopyRequest(database, source.id, "Copy") {
            entered.complete(Unit)
            release.await()
            page
        }
        coroutineScope {
            val first = async { request.execute() }
            entered.await()
            assertThrows(PlaylistTargetBusyException::class.java) { runBlocking { request.execute() } }
            release.complete(Unit)
            first.await()
        }
        assertEquals(1, database.playlistEntities().size)
    }

    @Test fun wrongSourceAndPreexistingIdentityCannotBeAdopted() = fixture { database, _ ->
        val request = LocalPlaylistCopyRequest(database, source.id, "Copy") {
            page.copy(playlist = source.copy(id = "PLother"))
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { request.execute() } }
        assertTrue(database.playlistEntities().isEmpty())
        val existing = PlaylistEntity(id = "reserved", name = "User playlist", isLocal = true)
        database.insert(existing)
        val loads = AtomicInteger()
        val collision = LocalPlaylistCopyRequest(database, source.id, "Copy", targetId = existing.id) {
            loads.incrementAndGet()
            page
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { collision.execute() } }
        assertEquals(0, loads.get())
        assertEquals(listOf(existing), database.playlistEntities())
    }

    @Test fun cancelAtLastMapRollsBackAndRetryReusesSnapshotAndTarget() = runBlocking(Dispatchers.IO) {
        lateinit var copyJob: Job
        val mapWrites = AtomicInteger()
        var cancelWrites = true
        val database = database { sql ->
            if (cancelWrites && sql.startsWith("INSERT", true) && sql.contains("playlist_song_map")) {
                if (mapWrites.incrementAndGet() == page.songs.size) copyJob.cancel()
            }
        }
        try {
            val loads = AtomicInteger()
            val request = LocalPlaylistCopyRequest(database, source.id, "Copy", targetId = "owned-target") {
                loads.incrementAndGet()
                page
            }
            copyJob = launch(start = CoroutineStart.LAZY) { request.execute() }
            copyJob.start()
            copyJob.join()
            assertTrue(copyJob.isCancelled)
            assertTrue(database.playlistEntities().isEmpty())
            cancelWrites = false
            val result = request.execute()
            assertEquals("owned-target", result.id)
            assertEquals(1, loads.get())
            assertEquals(3, database.transferPlaylistSongs(result.id).size)
        } finally { database.close() }
    }

    @Test fun cancellationAfterCommitIsReconciledWithoutCreatingAnotherTarget() = fixture { database, writes ->
        lateinit var copyJob: Job
        val request = LocalPlaylistCopyRequest(database, source.id, "Copy") { page }
        coroutineScope {
            copyJob = launch(start = CoroutineStart.LAZY) { request.execute() }
            val observer = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                request.phase.collect { phase ->
                    if (phase == LocalPlaylistCopyPhase.COMPLETED) copyJob.cancel()
                }
            }
            copyJob.start()
            copyJob.join()
            observer.cancelAndJoin()
        }
        assertTrue(copyJob.isCancelled)
        assertEquals(1, database.playlistEntities().size)
        val writesAfterCommit = writes.get()
        val recovered = request.execute()
        assertEquals(database.playlistEntities().single(), recovered)
        assertEquals(writesAfterCommit, writes.get())
    }

    @Test fun changedCommittedTargetIsNotOverwrittenOrDuplicatedOnRetry() = fixture { database, writes ->
        val request = LocalPlaylistCopyRequest(database, source.id, "Copy") { page }
        val copied = request.execute()
        database.renamePlaylist(copied.id, "User renamed copy")
        val writesBeforeRetry = writes.get()
        assertThrows(IllegalStateException::class.java) { runBlocking { request.execute() } }
        assertEquals(writesBeforeRetry, writes.get())
        assertEquals("User renamed copy", database.playlistEntities().single().name)
        assertEquals(3, database.transferPlaylistSongs(copied.id).size)
        assertEquals(LocalPlaylistCopyPhase.IDLE, request.phase.value)
    }

    @Test fun invalidSnapshotIsNotCachedAndCanBeRefetchedByExplicitRetry() = fixture { database, writes ->
        val invalid = listOf(page.copy(snapshotComplete = false), page.copy(songsContinuation = "next"),
            page.copy(songs = List(10001) { page.songs.first() }),
            page.copy(songs = listOf(page.songs.first().copy(id = ""))))
        invalid.forEach { badPage ->
            var available = false
            val loads = AtomicInteger()
            val request = LocalPlaylistCopyRequest(database, source.id, "Copy") {
                loads.incrementAndGet()
                if (available) page else badPage
            }
            val writesBefore = writes.get()
            assertThrows(IllegalArgumentException::class.java) { runBlocking { request.execute() } }
            assertEquals(writesBefore, writes.get())
            available = true
            request.execute()
            assertEquals(2, loads.get())
        }
        assertEquals(4, database.playlistEntities().size)
    }

    private fun database(onQuery: (String) -> Unit): MusicDatabase {
        val context = ApplicationProvider.getApplicationContext<Application>()
        return MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) = onQuery(sqlQuery)
            }, Executor { task -> task.run() }).build())
    }

    private fun fixture(block: suspend (MusicDatabase, AtomicInteger) -> Unit) = runBlocking(Dispatchers.IO) {
        val writes = AtomicInteger()
        val database = database { sql ->
            if (!sql.contains("room_", true) && listOf("INSERT", "UPDATE", "DELETE").any { sql.startsWith(it, true) }) {
                writes.incrementAndGet()
            }
        }
        try { block(database, writes) } finally { database.close() }
    }
}
