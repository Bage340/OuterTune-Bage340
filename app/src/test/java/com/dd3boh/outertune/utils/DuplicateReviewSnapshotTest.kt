package com.dd3boh.outertune.utils

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongArtistMap
import com.dd3boh.outertune.db.entities.SongEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DuplicateReviewSnapshotTest {
    @Test fun scopeIncludesOwnedLibraryAndVisibleMembershipsButNotUnrelatedCache() = fixture { database ->
        val date = LocalDateTime.of(2026, 1, 2, 3, 4)
        val songs = listOf(
            SongEntity("library", "Recording", localPath = null, inLibrary = date),
            SongEntity("liked", "Recording", localPath = null, liked = true),
            SongEntity("downloaded", "Recording", localPath = null, dateDownload = date),
            SongEntity("local", "Recording", localPath = "content://owned-provider/Unavailable", isLocal = true),
            SongEntity("member", "Recording", localPath = null),
            SongEntity("cache", "Recording", localPath = null),
            SongEntity("hidden-member", "Recording", localPath = null))
        songs.forEach { database.insert(it) }
        database.insert(ArtistEntity("artist", "Artist"))
        database.insert(ArtistEntity("guest", "Guest"))
        songs.forEach { database.insert(SongArtistMap(it.id, "artist", 0)) }
        database.insert(SongArtistMap("member", "guest", 1))
        database.insert(PlaylistEntity("visible", "Visible", bookmarkedAt = date, isLocal = true))
        database.insert(PlaylistEntity("hidden", "Hidden", bookmarkedAt = null, isLocal = true))
        database.insert(PlaylistSongMap(playlistId = "visible", songId = "member", position = 0))
        database.insert(PlaylistSongMap(playlistId = "visible", songId = "member", position = 1))
        database.insert(PlaylistSongMap(playlistId = "hidden", songId = "hidden-member", position = 0))
        val before = rows(database)
        val snapshot = database.loadDuplicateReviewSnapshot()
        val review = reviewDuplicateTrackCandidates(snapshot)
        assertEquals(listOf("downloaded", "library", "liked", "local", "member"), snapshot.map { it.id })
        assertEquals(listOf(DuplicateReviewArtist("artist", "Artist"), DuplicateReviewArtist("guest", "Guest")),
            snapshot.single { it.id == "member" }.artists)
        assertEquals("content://owned-provider/Unavailable", snapshot.single { it.id == "local" }.storedLocalPath)
        assertEquals(5, review.reviewedTrackCount)
        assertEquals(before, rows(database))
    }

    @Test fun largeSnapshotReadsArtistCreditsInChunksInsteadOfPerSongFlows() = runBlocking(Dispatchers.IO) {
        var observing = false
        val bindCounts = mutableListOf<Int>()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) {
                    if (observing && sqlQuery.contains("FROM song_artist_map")) bindCounts += bindArgs.size
                }
            }, Executor { task -> task.run() }).build())
        try {
            database.insert(ArtistEntity("artist", "Artist"))
            database.withTransferTransaction {
                repeat(2105) { index ->
                    val identity = "song-$index"
                    insert(SongEntity(identity, "Recording", localPath = null, liked = true))
                    insert(SongArtistMap(identity, "artist", 0))
                }
            }
            val before = rows(database)
            observing = true
            val snapshot = database.loadDuplicateReviewSnapshot()
            observing = false
            assertEquals(2105, snapshot.size)
            assertTrue(snapshot.all { it.artists == listOf(DuplicateReviewArtist("artist", "Artist")) })
            assertEquals(listOf(901, 901, 306), bindCounts)
            assertEquals(before, rows(database))
        } finally { database.close() }
    }

    @Test fun trackAndPerTrackCreditCapsRejectWithoutChangingAnyTable() = fixture { database ->
        database.insert(SongEntity("first", "Recording", localPath = null, liked = true))
        database.insert(SongEntity("second", "Recording", localPath = null, liked = true))
        val beforeTrackLimit = rows(database)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { database.loadDuplicateReviewSnapshot(maxTracks = 1) }
        }
        assertEquals(beforeTrackLimit, rows(database))
        repeat(101) { index ->
            database.insert(ArtistEntity("artist-$index", "Artist $index"))
            database.insert(SongArtistMap("first", "artist-$index", index))
        }
        val beforeCreditLimit = rows(database)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { database.loadDuplicateReviewSnapshot() }
        }
        assertEquals(beforeCreditLimit, rows(database))
    }

    private fun rows(database: MusicDatabase): Map<String, List<List<String?>>> {
        val names = database.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        return names.associateWith { table ->
            database.openHelper.readableDatabase.query("SELECT * FROM \"${table.replace("\"", "\"\"")}\"").use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add((0 until cursor.columnCount).map { index ->
                            if (cursor.isNull(index)) null else if (cursor.getType(index) == android.database.Cursor.FIELD_TYPE_BLOB)
                                cursor.getBlob(index).toList().toString() else cursor.getString(index)
                        })
                    }
                }
            }
        }
    }

    private fun fixture(block: suspend (MusicDatabase) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        try { block(database) } finally { database.close() }
    }
}
