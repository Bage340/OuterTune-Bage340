package com.dd3boh.outertune.utils

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.Artist
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.pages.PlaylistPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlaylistCopyTest {
    private val remote = PlaylistItem("PLsource", "Same title", null, null, null, null, null, null, false)
    private fun song(id: String) = SongItem(id, id, emptyList(), thumbnail = "owned-thumbnail", setVideoId = "source-set-$id")

    @Test fun localCopyCreatesNewIdentityAndKeepsOrderedOccurrencesAndSourceData() = fixture { database ->
        val source = PlaylistEntity(id = "source", name = remote.title, browseId = remote.id,
            bookmarkedAt = LocalDateTime.of(2026, 1, 2, 3, 4), isLocalBookmark = true)
        val cached = SongEntity("repeated", "User metadata", localPath = null, liked = true,
            dateDownload = LocalDateTime.of(2026, 2, 3, 4, 5))
        database.insert(source)
        database.insert(cached)
        database.insert(PlaylistSongMap(playlistId = source.id, songId = cached.id, position = 7, setVideoId = "original-set"))
        val originalMaps = database.transferPlaylistSongs(source.id)
        val songs = (0 until 63).map { song(if (it % 3 == 0) "repeated" else "song-$it") }
        val copy = database.copyOnlinePlaylistLocally(PlaylistPage(remote, songs, null, null), remote.title)
        assertTrue(copy.id != source.id && copy.id != remote.id)
        assertTrue(copy.isLocal && copy.isEditable)
        assertFalse(copy.isLocalBookmark)
        assertEquals(null, copy.browseId)
        assertNotNull(copy.bookmarkedAt)
        assertEquals(remote.title, copy.name)
        val maps = database.transferPlaylistSongs(copy.id).map { it.map }
        assertEquals(songs.map { it.id }, maps.map { it.songId })
        assertEquals((0 until 63).toList(), maps.map { it.position })
        assertTrue(maps.all { it.setVideoId == null })
        assertEquals(source, database.playlistEntities().first { it.id == source.id })
        assertEquals(originalMaps, database.transferPlaylistSongs(source.id))
        assertEquals(cached, database.song(cached.id).first()!!.song)
    }

    @Test fun concurrentCopiesWithSameNameHaveIndependentNewIdentities() = fixture { database ->
        val page = PlaylistPage(remote, listOf(song("repeat"), song("repeat")), null, null)
        val copies = coroutineScope { (1..4).map { async { database.copyOnlinePlaylistLocally(page, remote.title) } }.awaitAll() }
        assertEquals(4, copies.map { it.id }.distinct().size)
        assertEquals(4, database.playlistEntities().size)
        copies.forEach {
            assertEquals(listOf("repeat", "repeat"), database.transferPlaylistSongs(it.id).map { it.song.id })
        }
    }

    @Test fun emptyCompleteSnapshotCanCreateAnEditableCopyInAnExistingFolder() = fixture { database ->
        assertTrue(database.createPlaylistFolder("/", "Copies"))
        val result = database.copyOnlinePlaylistLocally(PlaylistPage(remote, emptyList(), null, null), " Empty ", "/copies")
        assertEquals("Empty", result.name)
        assertEquals("/Copies/", result.path)
        assertTrue(result.isLocal && result.isEditable)
        assertTrue(database.transferPlaylistSongs(result.id).isEmpty())
    }

    @Test fun tenThousandTrackBoundaryIsCopiedWithoutTruncationOrSqlBindOverflow() = fixture { database ->
        val songs = (0 until 10000).map { song("large-$it") }
        val copy = database.copyOnlinePlaylistLocally(PlaylistPage(remote, songs, null, null), "Large copy")
        val maps = database.songMapsToPlaylist(copy.id, 0)
        assertEquals(10000, maps.size)
        assertEquals(songs.map { it.id }, maps.map { it.songId })
        assertEquals((0 until 10000).toList(), maps.map { it.position })
        assertTrue(maps.all { it.setVideoId == null })
    }

    @Test fun incompleteOrOversizedSnapshotsAndInvalidInputsCannotWrite() = fixture { database ->
        val valid = PlaylistPage(remote, listOf(song("one")), null, null)
        val invalid = listOf(valid.copy(snapshotComplete = false), valid.copy(songsContinuation = "next"),
            valid.copy(continuation = "section"), valid.copy(playlist = remote.copy(id = "")),
            valid.copy(songs = listOf(song(""))), valid.copy(songs = List(10001) { song("one") }))
        invalid.forEach { page ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { database.copyOnlinePlaylistLocally(page, "Copy") }
            }
        }
        for ((name, folder) in listOf(" " to "/", "Copy" to "/Missing/", "Copy" to "/../")) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { database.copyOnlinePlaylistLocally(valid, name, folder) }
            }
        }
        assertTrue(database.playlistEntities().isEmpty())
        assertTrue(database.transferSongEntities(listOf("one")).isEmpty())
    }

    @Test fun localSongIdentityAndExistingTargetCannotBeRepurposed() = fixture { database ->
        val target = PlaylistEntity(id = "reserved", name = "Existing target", isLocal = true)
        val local = SongEntity("collision", "Local file", localPath = "/music/original.mp3", isLocal = true, liked = true)
        database.insert(target)
        database.insert(local)
        val valid = PlaylistPage(remote, listOf(song("new")), null, null)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { database.copyOnlinePlaylistLocally(valid, "Copy", targetId = target.id) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { database.copyOnlinePlaylistLocally(valid.copy(songs = listOf(song(local.id))), "Copy") }
        }
        assertEquals(listOf(target), database.playlistEntities())
        assertEquals(local, database.song(local.id).first()!!.song)
        assertTrue(database.transferSongEntities(listOf("new")).isEmpty())
    }

    @Test fun mapFailureRollsBackNewPlaylistSongAndArtist() = fixture { database ->
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_copy_map BEFORE INSERT ON playlist_song_map BEGIN SELECT RAISE(ABORT, 'owned copy failure'); END")
        val page = PlaylistPage(remote, listOf(song("one").copy(artists = listOf(Artist("Owned artist", "owned-artist")))), null, null)
        assertThrows(Exception::class.java) {
            runBlocking { database.copyOnlinePlaylistLocally(page, "Copy") }
        }
        for (table in listOf("playlist", "playlist_song_map", "song", "artist", "song_artist_map")) {
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use {
                assertTrue(it.moveToFirst())
                assertEquals(table, 0, it.getInt(0))
            }
        }
    }

    @Test fun cancellationAtLastMapWriteRollsBackTheEntireCopy() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        lateinit var copyJob: Job
        val maps = AtomicInteger()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) {
                    if (sqlQuery.startsWith("INSERT", ignoreCase = true) && sqlQuery.contains("playlist_song_map")) {
                        if (maps.incrementAndGet() == 2) copyJob.cancel()
                    }
                }
            }, Executor { task -> task.run() }).build())
        try {
            copyJob = launch(start = CoroutineStart.LAZY) {
                database.copyOnlinePlaylistLocally(PlaylistPage(remote, listOf(song("one"), song("two")), null, null), "Copy")
            }
            copyJob.start()
            copyJob.join()
            assertEquals(2, maps.get())
            assertTrue(copyJob.isCancelled)
            assertTrue(database.playlistEntities().isEmpty())
            assertTrue(database.transferSongEntities(listOf("one", "two")).isEmpty())
        } finally { database.close() }
    }

    private fun fixture(block: suspend (MusicDatabase) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        try { block(database) } finally { database.close() }
    }
}
