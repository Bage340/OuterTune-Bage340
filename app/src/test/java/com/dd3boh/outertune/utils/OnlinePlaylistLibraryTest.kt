package com.dd3boh.outertune.utils

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.models.MediaMetadata
import com.zionhuang.innertube.models.PlaylistItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class OnlinePlaylistLibraryTest {
    private val remote = PlaylistItem("PLowned", "Online", null, "1.2K songs", "thumbnail", null, null, null, true)
    private val song = MediaMetadata("owned", "Owned song",
        listOf(MediaMetadata.Artist("owned-artist", "Owned artist")), 120, genre = null)

    @Test fun explicitLocalAddClaimsAnAlreadyRemoteBookmarkedReference() = fixture { database ->
        val existing = PlaylistEntity(id = "remote-liked", name = "Account reference", browseId = remote.id,
            bookmarkedAt = java.time.LocalDateTime.of(2026, 1, 2, 3, 4))
        database.insert(existing)
        val result = database.addOnlinePlaylistToLibrary(remote)
        assertEquals("An account bookmark is not yet a durable app-only bookmark",
            LocalPlaylistBookmarkOutcome.ADDED, result.outcome)
        assertEquals(existing.id, result.playlist.id)
        assertEquals(existing.bookmarkedAt, result.playlist.bookmarkedAt)
        assertTrue(result.playlist.isLocalBookmark)
        assertEquals(LocalPlaylistBookmarkOutcome.ALREADY_PRESENT,
            database.addOnlinePlaylistToLibrary(remote).outcome)
    }

    @Test fun remoteOverwriteOnlyRemovesAccountOwnedMissingBookmarks() = fixture { database ->
        val added = database.addOnlinePlaylistToLibrary(remote).playlist
        val timestamp = java.time.LocalDateTime.of(2026, 1, 2, 3, 4)
        val account = PlaylistEntity(id = "account", name = "Account", browseId = "PLaccount", bookmarkedAt = timestamp)
        val retained = account.copy(id = "retained", browseId = "PLretained")
        val local = account.copy(id = "local", browseId = null, isLocal = true)
        listOf(account, retained, local).forEach(database::insert)
        assertEquals(1, database.removeMissingRemotePlaylistBookmarks(listOf("PLretained")))
        val rows = database.playlistEntities().associateBy { it.id }
        assertEquals(added, rows[added.id])
        assertEquals(account.copy(bookmarkedAt = null), rows[account.id])
        assertEquals(retained, rows[retained.id])
        assertEquals(local, rows[local.id])
        assertEquals(1, database.removeMissingRemotePlaylistBookmarks(emptyList()))
        assertEquals(added, database.playlistEntities().first { it.id == added.id })
        assertEquals(0, database.removeMissingRemotePlaylistBookmarks(emptyList()))
    }

    @Test fun oldHeartAndDeleteReadCurrentOwnershipInsteadOfTheirCapturedRow() = fixture { database ->
        val captured = PlaylistEntity(id = "stale-heart", name = "Captured", browseId = remote.id)
        database.insert(captured)
        database.insert(song)
        database.insert(PlaylistSongMap(playlistId = captured.id, songId = song.id, position = 0))
        database.addOnlinePlaylistToLibrary(remote)
        database.renamePlaylist(captured.id, "Renamed from an old screen")
        var accountChanges = 0
        database.withPlaylistLibraryReference(browseId = captured.browseId) { current ->
            requireNotNull(current)
            if (!current.isLocalBookmark) accountChanges++
            update(current.localToggleLike())
        }
        assertEquals(0, accountChanges)
        val removed = database.playlistEntities().single()
        assertTrue(removed.isLocalBookmark)
        assertEquals("Renamed from an old screen", removed.name)
        assertEquals(null, removed.bookmarkedAt)
        assertEquals(listOf(song.id), database.transferPlaylistSongs(captured.id).map { it.song.id })
        database.addOnlinePlaylistToLibrary(remote)
        database.withPlaylistLibraryReference(playlistId = captured.id) { current ->
            requireNotNull(current)
            if (!current.isLocal && !current.isLocalBookmark) accountChanges++
            delete(current)
        }
        assertEquals(0, accountChanges)
        assertTrue(database.playlistEntities().isEmpty())
        assertNotNull(database.song(song.id).first())
    }

    @Test fun metadataRefreshAndRemoteReappearancePreserveExplicitLocalChoice() = fixture { database ->
        val added = database.addOnlinePlaylistToLibrary(remote, listOf(song)).playlist
        database.update(added, remote.copy(title = "Updated server title"))
        val updated = database.playlistEntities().single()
        assertEquals(added.copy(name = "Updated server title", remoteSongCount = 1), updated)
        database.update(updated.localToggleLike())
        assertEquals(0, database.restoreRemotePlaylistBookmark(added.id, java.time.LocalDateTime.now()))
        assertEquals(null, database.playlistEntities().single().bookmarkedAt)
        assertEquals(listOf(song.id), database.transferPlaylistSongs(added.id).map { it.song.id })
        val account = PlaylistEntity(id = "account", name = "Account", browseId = "PLaccount")
        database.insert(account)
        assertEquals(1, database.restoreRemotePlaylistBookmark(account.id, java.time.LocalDateTime.now()))
        assertEquals(0, database.restoreRemotePlaylistBookmark(account.id, java.time.LocalDateTime.now()))
    }

    @Test fun largeRemoteLibraryCannotOverflowSqlBindParameters() = fixture { database ->
        val timestamp = java.time.LocalDateTime.of(2026, 1, 2, 3, 4)
        val retained = PlaylistEntity(id = "retained-large", name = "Retained", browseId = "PL34999", bookmarkedAt = timestamp)
        database.insert(retained)
        database.insert(retained.copy(id = "missing-large", browseId = "PLmissing"))
        assertEquals(1, database.removeMissingRemotePlaylistBookmarks((0 until 35000).map { "PL$it" }))
        assertEquals(retained, database.playlistEntities().first { it.id == retained.id })
    }

    @Test fun staleLibrarySnapshotCannotEraseConcurrentExplicitBookmark() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .setTransactionExecutor(Executor { task -> task.run() }).build())
        val releaseSnapshot = CompletableDeferred<Unit>()
        try {
            val existing = PlaylistEntity(id = "owned-library-race", name = "Owned", browseId = remote.id)
            database.insert(existing)
            withTimeout(10000) {
                val snapshotReady = CompletableDeferred<Unit>()
                val sync = async(start = CoroutineStart.UNDISPATCHED) {
                    playlistTargetOperations.withTarget(REMOTE_PLAYLIST_LIBRARY_TARGET) {
                        snapshotReady.complete(Unit)
                        releaseSnapshot.await()
                        database.playlistEntities().filter { !it.isLocal && it.bookmarkedAt != null }.forEach {
                            database.update(it.copy(bookmarkedAt = null))
                        }
                    }
                }
                snapshotReady.await()
                val add = async(start = CoroutineStart.UNDISPATCHED) { database.addOnlinePlaylistToLibrary(remote) }
                try {
                    releaseSnapshot.complete(Unit)
                    sync.await()
                    assertEquals(LocalPlaylistBookmarkOutcome.ADDED, add.await().outcome)
                    val saved = database.playlistEntities().single()
                    assertEquals(existing.id, saved.id)
                    assertNotNull("A snapshot fetched before the explicit add must not erase it", saved.bookmarkedAt)
                } finally {
                    releaseSnapshot.complete(Unit)
                    add.cancel()
                    sync.cancel()
                    add.join()
                    sync.join()
                }
            }
        } finally {
            releaseSnapshot.complete(Unit)
            database.close()
        }
    }

    @Test fun cancelledLibraryWaitCannotWriteAndDoesNotPoisonLaterAdd() = fixture { database ->
        coroutineScope {
            playlistTargetOperations.withTarget(REMOTE_PLAYLIST_LIBRARY_TARGET) {
                val waiting = launch(start = CoroutineStart.UNDISPATCHED) { database.addOnlinePlaylistToLibrary(remote, listOf(song)) }
                assertFalse(waiting.isCompleted)
                waiting.cancelAndJoin()
                assertTrue(waiting.isCancelled)
                assertTrue(database.playlistEntities().isEmpty())
                assertEquals(null, database.song(song.id).first())
            }
            assertEquals(LocalPlaylistBookmarkOutcome.ADDED, database.addOnlinePlaylistToLibrary(remote, listOf(song)).outcome)
        }
    }

    @Test fun failedLibraryFetchReleasesOwnerBeforeNextExplicitAdd() = fixture { database ->
        try {
            playlistTargetOperations.withTarget(REMOTE_PLAYLIST_LIBRARY_TARGET) { throw IOException("owned fetch failure") }
            throw AssertionError("Failure must propagate")
        } catch (failure: IOException) {
            assertEquals("owned fetch failure", failure.message)
        }
        assertTrue(database.playlistEntities().isEmpty())
        assertEquals(LocalPlaylistBookmarkOutcome.ADDED, database.addOnlinePlaylistToLibrary(remote).outcome)
    }

    @Test fun ownAndForeignPlaylistsBecomeReferencesNotLocalClones() = fixture { database ->
        for (editable in listOf(true, false)) {
            val item = remote.copy(id = "PL$editable", isEditable = editable)
            val result = database.addOnlinePlaylistToLibrary(item, listOf(song))
            assertEquals(LocalPlaylistBookmarkOutcome.ADDED, result.outcome)
            val added = result.playlist
            assertEquals(item.id, added.browseId)
            assertEquals(editable, added.isEditable)
            assertFalse(added.isLocal)
            assertTrue(added.isLocalBookmark)
            assertNotNull(added.bookmarkedAt)
            assertEquals("thumbnail", added.thumbnailUrl)
            assertEquals(listOf(song.id), database.transferPlaylistSongs(added.id).map { it.song.id })
        }
    }

    @Test fun repeatedAddKeepsIdentityTimestampAndExistingCachedOrder() = fixture { database ->
        val added = database.addOnlinePlaylistToLibrary(remote, listOf(song, song.copy(id = "second"))).playlist
        val maps = database.transferPlaylistSongs(added.id)
        database.openHelper.writableDatabase.execSQL("CREATE TABLE owned_bookmark_writes (writes INTEGER NOT NULL)")
        database.openHelper.writableDatabase.execSQL("INSERT INTO owned_bookmark_writes VALUES (0)")
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER count_bookmark_update AFTER UPDATE ON playlist BEGIN UPDATE owned_bookmark_writes SET writes=writes+1; END")
        val repeated = database.addOnlinePlaylistToLibrary(remote.copy(title = "Partial new title"), emptyList())
        assertEquals(LocalPlaylistBookmarkOutcome.ALREADY_PRESENT, repeated.outcome)
        assertEquals(added, repeated.playlist)
        assertEquals(maps, database.transferPlaylistSongs(added.id))
        assertEquals(1, database.playlistEntities().size)
        database.openHelper.readableDatabase.query("SELECT writes FROM owned_bookmark_writes").use {
            assertTrue(it.moveToFirst())
            assertEquals(0, it.getInt(0))
        }
    }

    @Test fun concurrentAddsUseOneBrowseIdentityAndDoNotDuplicateMaps() = fixture { database ->
        val results = coroutineScope {
            (1..4).map { async { database.addOnlinePlaylistToLibrary(remote, listOf(song)) } }.awaitAll()
        }
        assertEquals(1, results.map { it.playlist.id }.distinct().size)
        assertEquals(1, results.count { it.outcome == LocalPlaylistBookmarkOutcome.ADDED })
        assertEquals(3, results.count { it.outcome == LocalPlaylistBookmarkOutcome.ALREADY_PRESENT })
        assertEquals(1, database.playlistEntities().size)
        assertEquals(1, database.transferPlaylistSongs(results.first().playlist.id).size)
    }

    @Test fun existingReferenceOnlyChangesBookmarkAndPreservesUserMetadataAndMaps() = fixture { database ->
        val existing = PlaylistEntity(id = "existing", name = "User title", browseId = remote.id,
            isEditable = true, path = "/User", remoteSongCount = 90)
        database.insert(existing)
        database.insert(song)
        database.insert(PlaylistSongMap(playlistId = existing.id, songId = song.id, position = 7, setVideoId = "server-set"))
        val beforeMaps = database.transferPlaylistSongs(existing.id)
        val change = database.addOnlinePlaylistToLibrary(remote, listOf(song.copy(id = "partial")))
        assertEquals(LocalPlaylistBookmarkOutcome.ADDED, change.outcome)
        val result = change.playlist
        assertNotNull(result.bookmarkedAt)
        assertEquals(existing.copy(bookmarkedAt = result.bookmarkedAt, isLocalBookmark = true), result)
        assertEquals(beforeMaps, database.transferPlaylistSongs(existing.id))
        assertEquals(null, database.song("partial").first())
    }

    @Test fun cacheFailureRollsBackPlaylistSongsAndArtistsTogether() = fixture { database ->
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_owned_map BEFORE INSERT ON playlist_song_map BEGIN SELECT RAISE(ABORT, 'owned failure'); END")
        assertThrows(Exception::class.java) {
            runBlocking(Dispatchers.IO) { database.addOnlinePlaylistToLibrary(remote, listOf(song)) }
        }
        assertTrue(database.playlistEntities().isEmpty())
        assertEquals(null, database.song(song.id).first())
        assertEquals(0, count(database, "artist"))
        assertEquals(0, count(database, "song_artist_map"))
    }

    @Test fun localConflictAndHistoricalDuplicateReferencesAreNotSilentlyRewritten() = fixture { database ->
        val local = PlaylistEntity(id = "local", name = "Local", browseId = remote.id, isLocal = true)
        database.insert(local)
        assertThrows(IllegalStateException::class.java) {
            runBlocking(Dispatchers.IO) { database.addOnlinePlaylistToLibrary(remote) }
        }
        assertEquals(listOf(local), database.playlistEntities())
        database.update(local.copy(isLocal = false))
        database.insert(local.copy(id = "duplicate", isLocal = false))
        val before = database.playlistEntities()
        assertThrows(IllegalStateException::class.java) {
            runBlocking(Dispatchers.IO) { database.addOnlinePlaylistToLibrary(remote) }
        }
        assertEquals(before, database.playlistEntities())
    }

    @Test fun likedMusicAndBlankIdentityCannotCreateOrdinaryPlaylistRows() = fixture { database ->
        for (id in listOf("LM", "SE", "")) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking(Dispatchers.IO) { database.addOnlinePlaylistToLibrary(remote.copy(id = id)) }
            }
        }
        assertTrue(database.playlistEntities().isEmpty())
    }

    @Test fun cancellationAtFinalMapWriteRollsBackTheEntireNewReference() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        lateinit var addJob: Job
        val writes = AtomicInteger()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) {
                    if (sqlQuery.startsWith("INSERT", ignoreCase = true) && sqlQuery.contains("playlist_song_map")) {
                        if (writes.incrementAndGet() == 2) addJob.cancel()
                    }
                }
            }, Executor { it.run() }).build())
        try {
            addJob = launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                database.addOnlinePlaylistToLibrary(remote, listOf(song, song.copy(id = "second")))
            }
            addJob.start()
            addJob.join()
            assertEquals(2, writes.get())
            assertTrue(addJob.isCancelled)
            withContext(Dispatchers.IO) {
                for (table in listOf("song", "artist", "song_artist_map", "playlist", "playlist_song_map")) {
                    assertEquals(table, 0, count(database, table))
                }
            }
        } finally { database.close() }
    }

    private fun count(database: MusicDatabase, table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    private fun fixture(check: suspend (MusicDatabase) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        try { check(database) } finally { database.close() }
    }
}
