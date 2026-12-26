package com.dd3boh.outertune.transfer

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ForeignLibraryImportTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun exactDonorFixturesPreserveRepeatsAndReplayIsIdempotent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cases = listOf(
            donor(24) to "OuterTune schema 24",
            zip("song.db" to donor(23, "836919488e5757d9cd74c597b006469e"),
                "settings.preferences_pb" to byteArrayOf(123),
                "missing_song_archive.json" to byteArrayOf(98)) to "AsterTune schema 23",
            zip("song.db" to donor(27, "97db64b5931f5806e29cedc562515673")) to "InterTune schema 27",
            zip("song.db" to donor(69), "backup.json" to manifest(69), "settings.json" to byteArrayOf(123)) to
                "Metrolist Android format 2 / schema 69",
        )
        for ((bytes, label) in cases) {
            val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
            try {
                val cache = folder.newFolder()
                val repo = TransferRepository(database, LocalReferenceAccess { error("Foreign path must not be accessed") })
                val preview = repo.prepareForeignImport(bytes, cache)
                assertEquals(label, preview.foreignSource)
                assertTrue(database.withTransferTransaction { playlistEntities().isEmpty() })
                assertEquals(1, preview.staged.unresolvedCount)
                val result = repo.commitImport(preview)
                assertEquals(2, result.createdSongs)
                assertEquals(3, result.addedPlaylistEntries)
                val id = preview.document.playlists.single().stableId
                database.withTransferTransaction {
                    assertTrue(playlistEntities().single().isLocal)
                    assertNull(playlistEntities().single().browseId)
                    assertEquals(listOf("abcdefghijk", "lmnopqrstuv", "abcdefghijk"),
                        songMapsToPlaylist(id, 0).map { it.songId })
                }
                assertTrue(database.song("abcdefghijk").first()!!.song.liked)
                if (!label.startsWith("Metrolist")) {
                    val imported = database.song("abcdefghijk").first()!!.song
                    assertEquals(java.time.LocalDateTime.of(2023, 11, 14, 22, 13, 20), imported.likedDate)
                    assertEquals(java.time.LocalDateTime.of(2023, 11, 14, 22, 13, 20), imported.inLibrary)
                }
                assertEquals(0, result.importedListeningEvents)
                val option = repo.prepareForeignImport(bytes, cache).foreignCategories(true, true, true)
                val replay = repo.commitImport(option)
                assertEquals(0, replay.addedPlaylistEntries)
                assertEquals(if (label.startsWith("OuterTune")) 2 else 0, replay.importedListeningEvents)
                assertEquals(0, repo.commitImport(option).importedListeningEvents)
                assertTrue(cache.listFiles()!!.isEmpty())
            } finally {
                database.close()
            }
        }
    }

    @Test fun exactInnerTuneLegacyZipUsesOnlyVerifiedColumns() = runBlocking {
        val cache = folder.newFolder()
        val cases = listOf(
            Triple(12, "8db3d5731dbcc716a90427d4dde63c66", "InnerTune schema 12"),
            Triple(14, "8d828b8d2d5ddc5730c653d29c853ff0", "InnerTune (Malopieds) schema 14"),
        )
        for ((version, identity, label) in cases) {
            val file = folder.newFile()
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("PRAGMA user_version=$version")
                db.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)")
                db.execSQL("INSERT INTO room_master_table VALUES(42,?)", arrayOf(identity))
                db.execSQL("CREATE TABLE song(id TEXT PRIMARY KEY,title TEXT,duration INTEGER,albumName TEXT,liked INTEGER,inLibrary INTEGER)")
                db.execSQL("INSERT INTO song VALUES('abcdefghijk','A',12,NULL,1,1700000000000),('lmnopqrstuv','B',24,'Album',0,NULL)")
                db.execSQL("CREATE TABLE artist(id TEXT PRIMARY KEY,name TEXT)")
                db.execSQL("CREATE TABLE song_artist_map(songId TEXT,artistId TEXT,position INTEGER)")
                db.execSQL("CREATE TABLE playlist(id TEXT PRIMARY KEY,name TEXT,browseId TEXT)")
                db.execSQL("INSERT INTO playlist VALUES('remote','Mix','not-imported')")
                db.execSQL("CREATE TABLE playlist_song_map(id INTEGER PRIMARY KEY,playlistId TEXT,songId TEXT,position INTEGER)")
                db.execSQL("INSERT INTO playlist_song_map VALUES(3,'remote','abcdefghijk',2),(1,'remote','abcdefghijk',0),(2,'remote','lmnopqrstuv',1)")
            }
            val bytes = zip("song.db" to file.readBytes(), "settings.preferences_pb" to byteArrayOf(123))
            val source = ForeignLibraryImport.read(bytes, cache)
            assertEquals(label, source.label)
            val liked = source.document.library.single()
            assertTrue(liked.liked)
            assertNull(liked.originalLikedDate)
            assertEquals(java.time.LocalDateTime.of(2023, 11, 14, 22, 13, 20), liked.originalLibraryDate)
            assertFalse(source.document.playlists.single().bookmarked)
            assertTrue(source.history.isEmpty())
            val context = ApplicationProvider.getApplicationContext<Application>()
            val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
            try {
                val repo = TransferRepository(database, LocalReferenceAccess { error("Foreign URI") })
                val preview = repo.prepareForeignImport(bytes, cache)
                assertTrue(database.withTransferTransaction { playlistEntities().isEmpty() })
                assertEquals(3, repo.commitImport(preview).addedPlaylistEntries)
                val id = preview.document.playlists.single().stableId
                assertEquals(listOf("abcdefghijk", "lmnopqrstuv", "abcdefghijk"),
                    database.withTransferTransaction { songMapsToPlaylist(id, 0).map { it.songId } })
                assertEquals(0, repo.commitImport(repo.prepareForeignImport(bytes, cache)).addedPlaylistEntries)
            } finally {
                database.close()
            }
        }
        assertTrue(cache.listFiles()!!.isEmpty())
    }

    @Test fun exactViMusicAndRiMusicNativeSqlitePreservesOnlyProvenFieldsAndMeasuredHistory() = runBlocking {
        val cases = listOf(
            Triple(23, "205c24811149a247279bcbfdc2d6c396", "ViMusic schema 23"),
            Triple(27, "2cc96339f3c4d18e5f5475a3975033c5", "RiMusic Android schema 27"),
        )
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cache = folder.newFolder()
        val sourceKeys = mutableSetOf<String>()
        for ((version, identity, label) in cases) {
            val file = folder.newFile()
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("PRAGMA user_version=$version")
                db.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)")
                db.execSQL("INSERT INTO room_master_table VALUES(42,?)", arrayOf(identity))
                db.execSQL("CREATE TABLE Song(id TEXT PRIMARY KEY,title TEXT,artistsText TEXT,durationText TEXT,likedAt INTEGER,totalPlayTimeMs INTEGER)")
                db.execSQL("INSERT INTO Song VALUES('abcdefghijk','A','A & B','1:05',1700000000000,99000),('lmnopqrstuv','B',NULL,'bad',-1,99000),('local:123','Local',NULL,NULL,1,1)")
                db.execSQL("CREATE TABLE Playlist(id INTEGER PRIMARY KEY,name TEXT,browseId TEXT)")
                db.execSQL("INSERT INTO Playlist VALUES(1,'Mix','must-not-import')")
                db.execSQL("CREATE TABLE SongPlaylistMap(songId TEXT,playlistId INTEGER,position INTEGER,PRIMARY KEY(songId,playlistId))")
                db.execSQL("INSERT INTO SongPlaylistMap VALUES('abcdefghijk',1,1),('lmnopqrstuv',1,0),('local:123',1,2)")
                db.execSQL("CREATE TABLE Event(id INTEGER PRIMARY KEY,songId TEXT,timestamp INTEGER,playTime INTEGER)")
                db.execSQL("INSERT INTO Event VALUES(1,'abcdefghijk',1700000012345,32001),(2,'abcdefghijk',1700000012345,32001),(3,'local:123',1700000012345,32001)")
            }
            val bytes = file.readBytes()
            val source = ForeignLibraryImport.read(bytes, cache)
            assertEquals(label, source.label)
            assertEquals(listOf("abcdefghijk"), source.document.library.map { it.stableId })
            assertEquals(65, source.document.library.single().durationSeconds)
            assertFalse(source.document.library.single().inLibrary)
            assertEquals(listOf("lmnopqrstuv", "abcdefghijk"),
                source.document.playlists.single().tracks.map { it.stableId })
            assertEquals(2, source.history.size)
            assertTrue(source.history.all { it.endedAtEpochMs == 1700000012345L && it.playTimeMs == 32001L })
            assertTrue(source.history.all { sourceKeys.add(it.sourceKey) })
            assertTrue(runCatching { ForeignLibraryImport.read(zip("song.db" to bytes), cache) }
                .exceptionOrNull() is TransferException)
            val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
            try {
                val repo = TransferRepository(database, LocalReferenceAccess { error("Foreign URI") })
                val preview = repo.prepareForeignImport(bytes, cache)
                assertTrue(database.withTransferTransaction { playlistEntities().isEmpty() })
                val first = repo.commitImport(preview)
                assertEquals(2, first.addedPlaylistEntries)
                assertEquals(0, first.importedListeningEvents)
                val optIn = repo.prepareForeignImport(bytes, cache).foreignCategories(true, true, true)
                val imported = repo.commitImport(optIn)
                assertEquals(0, imported.addedPlaylistEntries)
                assertEquals(2, imported.importedListeningEvents)
                assertEquals(0, repo.commitImport(optIn).importedListeningEvents)
                assertFalse(database.song("lmnopqrstuv").first()!!.song.liked)
            } finally {
                database.close()
            }
        }
        assertTrue(cache.listFiles()!!.isEmpty())
    }

    @Test fun simpMusicExactLibraryZipPreservesOccurrencesNotCacheOrHistory() = runBlocking {
        val file = folder.newFile()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("PRAGMA user_version=34")
            db.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT INTO room_master_table VALUES(42,'04bf6ccc3ae79d18766762b85033b991')")
            db.execSQL("CREATE TABLE song(videoId TEXT PRIMARY KEY,title TEXT,artistName TEXT,albumName TEXT,durationSeconds INTEGER,liked INTEGER,inLibrary INTEGER,favoriteAt INTEGER)")
            db.execSQL("INSERT INTO song VALUES('abcdefghijk','A',?,NULL,65,1,1,2),('lmnopqrstuv','B',NULL,NULL,34,0,1,2),('01234567890','Cache only',NULL,NULL,20,0,1,2)",
                arrayOf("""["First","Second"]"""))
            db.execSQL("CREATE TABLE local_playlist(id INTEGER PRIMARY KEY,title TEXT,youtubePlaylistId TEXT)")
            db.execSQL("INSERT INTO local_playlist VALUES(1,'Mix','must-not-import')")
            db.execSQL("CREATE TABLE pair_song_local_playlist(id INTEGER PRIMARY KEY,playlistId INTEGER,songId TEXT,position INTEGER)")
            db.execSQL("INSERT INTO pair_song_local_playlist VALUES(3,1,'abcdefghijk',2),(2,1,'lmnopqrstuv',1),(1,1,'abcdefghijk',0)")
            db.execSQL("CREATE TABLE GoogleAccountEntity(email TEXT,netscapeCookie TEXT)")
        }
        val cache = folder.newFolder()
        val native = file.readBytes()
        val bytes = zip("Music Database" to native, "settings.preferences_pb" to byteArrayOf(123))
        val source = ForeignLibraryImport.read(bytes, cache)
        assertEquals("SimpMusic Android schema 34", source.label)
        val song = source.document.library.single()
        assertEquals(listOf("First", "Second"), song.artists)
        assertNull(song.originalLikedDate)
        assertFalse(song.inLibrary)
        assertTrue(source.history.isEmpty())
        assertTrue(runCatching { ForeignLibraryImport.read(native, cache) }.exceptionOrNull() is TransferException)
        assertTrue(runCatching {
            ForeignLibraryImport.read(zip("Music Database" to native, "download/unsafe" to byteArrayOf(1)), cache)
        }.exceptionOrNull() is TransferException)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        try {
            val repo = TransferRepository(database, LocalReferenceAccess { error("Foreign URI") })
            val preview = repo.prepareForeignImport(bytes, cache)
            assertTrue(database.withTransferTransaction { playlistEntities().isEmpty() })
            assertEquals(3, repo.commitImport(preview).addedPlaylistEntries)
            val id = preview.document.playlists.single().stableId
            assertEquals(listOf("abcdefghijk", "lmnopqrstuv", "abcdefghijk"),
                database.withTransferTransaction { songMapsToPlaylist(id, 0).map { it.songId } })
            assertEquals(0, repo.commitImport(repo.prepareForeignImport(bytes, cache)).addedPlaylistEntries)
            assertNull(database.song("01234567890").first())
        } finally {
            database.close()
        }
        assertTrue(cache.listFiles()!!.isEmpty())
    }

    @Test fun disabledTracksCategoryDoesNotSetLikesDuringPlaylistImport() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        try {
            val repo = TransferRepository(database, LocalReferenceAccess { false })
            val preview = repo.prepareForeignImport(donor(24), folder.newFolder()).foreignCategories(false, true)
            assertTrue(preview.document.library.isEmpty())
            assertEquals(3, repo.commitImport(preview).addedPlaylistEntries)
            assertFalse(database.song("abcdefghijk").first()!!.song.liked)
        } finally {
            database.close()
        }
    }

    @Test fun unsupportedIdentityForeignViewsAndUnsafeZipFailClosed() = runBlocking {
        val cache = folder.newFolder()
        val invalid = listOf(
            donor(24, identity = "wrong"),
            donor(23, identity = "97db64b5931f5806e29cedc562515673"),
            donor(69, identity = ""),
            zip("song.db" to donor(27, "97db64b5931f5806e29cedc562515673"),
                "missing_song_archive.json" to byteArrayOf(1)),
            donor(24, viewInsteadOfSong = true),
            zip("song.db" to donor(69), "backup.json" to manifest(68)),
            zip("../song.db" to donor(24)),
            zip("song.db" to donor(24), "song.db-wal" to byteArrayOf(1)),
            zip("song.db" to byteArrayOf(1, 2, 3)),
        )
        for (bytes in invalid) {
            assertTrue(runCatching { ForeignLibraryImport.read(bytes, cache) }.exceptionOrNull() is TransferException)
            assertTrue(cache.listFiles()!!.isEmpty())
        }
    }

    private fun manifest(version: Int) =
        """{"formatVersion":2,"platform":"ANDROID","databaseVersion":$version}""".toByteArray()

    private fun donor(version: Int, identity: String = "60f17cdf813784b22a3938f4141b4ba7", viewInsteadOfSong: Boolean = false): ByteArray {
        val file = folder.newFile()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("PRAGMA user_version=$version")
            db.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT INTO room_master_table VALUES(42,?)", arrayOf(identity))
            db.execSQL("CREATE TABLE " + (if (viewInsteadOfSong) "song_base" else "song") +
                "(id TEXT PRIMARY KEY,title TEXT,duration INTEGER,albumName TEXT,liked INTEGER,inLibrary INTEGER,isLocal INTEGER,likedDate INTEGER)")
            if (viewInsteadOfSong) db.execSQL("CREATE VIEW song AS SELECT * FROM song_base")
            else db.execSQL("INSERT INTO song VALUES('abcdefghijk','A',12,NULL,1,1700000000000,0,1700000000000),('lmnopqrstuv','B',24,'Album',0,1,0,NULL),('local1','Local',11,NULL,0,1,1,NULL)")
            db.execSQL("CREATE TABLE artist(id TEXT PRIMARY KEY, name TEXT)")
            db.execSQL("CREATE TABLE song_artist_map(songId TEXT,artistId TEXT,position INTEGER)")
            db.execSQL("INSERT INTO artist VALUES('artist','Artist')")
            db.execSQL("INSERT INTO song_artist_map VALUES('abcdefghijk','artist',0)")
            db.execSQL("CREATE TABLE playlist(id TEXT PRIMARY KEY,name TEXT,bookmarkedAt INTEGER,browseId TEXT)")
            db.execSQL("INSERT INTO playlist VALUES('remote','Mix',1,'not-imported')")
            db.execSQL("CREATE TABLE event(id INTEGER PRIMARY KEY,songId TEXT,timestamp INTEGER,playTime INTEGER)")
            db.execSQL("INSERT INTO event VALUES(1,'abcdefghijk',1700000000000,5000),(2,'abcdefghijk',1700000000000,5000)")
            db.execSQL("CREATE TABLE playlist_song_map(id INTEGER PRIMARY KEY,playlistId TEXT,songId TEXT,position INTEGER)")
            db.execSQL("INSERT INTO playlist_song_map VALUES(3,'remote','abcdefghijk',2),(1,'remote','abcdefghijk',0),(2,'remote','lmnopqrstuv',1)")
        }
        return file.readBytes()
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
