package com.dd3boh.outertune.transfer

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.SongEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ForeignHistoryRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun reviewTracksASelectedMixedImportAndFreshReplayReportsNothingNew() = runBlocking {
        withRepo { _, repo ->
            val cache = folder.newFolder()
            val first = repo.prepareForeignImport(fixture(seed = true), cache).foreignCategories(true, true, true)
            assertEquals(1, repo.commitImport(first).importedListeningEvents)
            val file = fixture(seed = false)
            val offered = repo.prepareForeignImport(file, cache)
            assertEquals(ForeignHistoryReview(3, 2, 1, 0, 0), offered.reviewHistory())
            assertEquals(0, repo.commitImport(offered.foreignCategories(true, false, false)).importedListeningEvents)
            val narrow = offered.foreignCategories(true, false, true)
            assertEquals(ForeignHistoryReview(3, 1, 1, 1, 0), narrow.reviewHistory())
            val result = repo.commitImport(narrow)
            assertEquals(1, result.importedListeningEvents)
            assertEquals(0, result.skippedReviewedListeningEvents)
            val replay = repo.prepareForeignImport(file, cache).foreignCategories(true, false, true)
            assertEquals(ForeignHistoryReview(3, 0, 2, 1, 0), replay.reviewHistory())
            assertEquals(0, repo.commitImport(replay).importedListeningEvents)
        }
    }

    @Test
    fun aNewlyPresentTrackCannotExpandAnOlderReviewedHistoryConsent() = runBlocking {
        withRepo { database, repo ->
            val cache = folder.newFolder()
            repo.commitImport(repo.prepareForeignImport(fixture(seed = true), cache).foreignCategories(true, true, true))
            val file = fixture(seed = false)
            val old = repo.prepareForeignImport(file, cache).foreignCategories(false, false, true)
            assertEquals(ForeignHistoryReview(3, 1, 1, 1, 0), old.reviewHistory())
            database.withTransferTransaction { insert(SongEntity(id = C, title = "Newly present own C", localPath = null)) }
            assertEquals(1, repo.commitImport(old).importedListeningEvents)
            val fresh = repo.prepareForeignImport(file, cache).foreignCategories(false, false, true)
            assertEquals(ForeignHistoryReview(3, 1, 2, 0, 0), fresh.reviewHistory())
            assertEquals(1, repo.commitImport(fresh).importedListeningEvents)
        }
    }

    @Test
    fun anEventImportedSinceReviewIsCountedAsSkippedNotRewritten() = runBlocking {
        withRepo { database, repo ->
            val cache = folder.newFolder()
            repo.commitImport(repo.prepareForeignImport(fixture(seed = true), cache).foreignCategories(true, true, true))
            val file = fixture(seed = false)
            val frozen = repo.prepareForeignImport(file, cache).foreignCategories(true, false, true)
            val newer = repo.prepareForeignImport(file, cache).foreignCategories(true, false, true)
            assertEquals(1, frozen.reviewHistory().available)
            assertEquals(1, repo.commitImport(newer).importedListeningEvents)
            val old = repo.commitImport(frozen)
            assertEquals(0, old.importedListeningEvents)
            assertEquals(1, old.skippedReviewedListeningEvents)
            val keys = newer.selectedHistory().map { it.sourceKey }
            assertEquals(keys, database.withTransferTransaction { transferExistingListeningSourceKeys(keys) })
        }
    }

    private suspend fun withRepo(block: suspend (MusicDatabase, TransferRepository) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        try {
            block(db, TransferRepository(db, LocalReferenceAccess { error("No foreign URI") },
                RemoteTrackMetadataResolver { error("No network lookup") }))
        } finally {
            db.close()
        }
    }

    private fun fixture(seed: Boolean): ByteArray {
        val f = folder.newFile()
        SQLiteDatabase.openOrCreateDatabase(f, null).use { d ->
            d.execSQL("PRAGMA user_version=27")
            d.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)")
            d.execSQL("INSERT INTO room_master_table VALUES(42,'2cc96339f3c4d18e5f5475a3975033c5')")
            d.execSQL("CREATE TABLE Song(id TEXT PRIMARY KEY,title TEXT,artistsText TEXT,durationText TEXT,likedAt INTEGER,totalPlayTimeMs INTEGER)")
            d.execSQL("INSERT INTO Song VALUES(?, 'A', NULL, '1:11', 1700000012345, 6193), (?, 'B', NULL, '0:46', -1, 10349)", arrayOf(A, B))
            d.execSQL("CREATE TABLE Playlist(id INTEGER PRIMARY KEY,name TEXT,browseId TEXT)")
            d.execSQL("INSERT INTO Playlist VALUES(1,'Owned B A',NULL)")
            d.execSQL("CREATE TABLE SongPlaylistMap(songId TEXT,playlistId INTEGER,position INTEGER,PRIMARY KEY(songId,playlistId))")
            d.execSQL("INSERT INTO SongPlaylistMap VALUES(?,1,0),(?,1,1)", arrayOf(B, A))
            d.execSQL("CREATE TABLE Event(id INTEGER PRIMARY KEY,songId TEXT,timestamp INTEGER,playTime INTEGER)")
            d.execSQL("INSERT INTO Event VALUES(1,?,1797796800123,6193)", arrayOf(A))
            if (!seed) {
                d.execSQL("INSERT INTO Song VALUES(?,'C',NULL,'0:52',NULL,8174)", arrayOf(C))
                d.execSQL("INSERT INTO Playlist VALUES(2,'Owned C only',NULL)")
                d.execSQL("INSERT INTO SongPlaylistMap VALUES(?,2,0)", arrayOf(C))
                d.execSQL("INSERT INTO Event VALUES(2,?,1797797700456,10349),(3,?,1797798600789,8174)", arrayOf(B, C))
            }
        }
        return f.readBytes().also { assertTrue(it.isNotEmpty()) }
    }

    private companion object {
        const val A = "abcdefghijk"
        const val B = "lmnopqrstuv"
        const val C = "WXYZabcdefg"
    }
}
