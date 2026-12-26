package com.dd3boh.outertune.lyrics

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class StoredLyricsMutationTest {
    private val id = "OWN-LOCAL-TEXT-95"
    private val original = LyricsEntity(id, "Own stored revision one", provider = "fixture", lastCheckedAt = 123, providerSignature = "fixture")
    private val newer = LyricsEntity(id, "Own stored revision two")
    private fun snapshot(row: LyricsEntity?, source: LyricsDocumentSource = LyricsDocumentSource.STORED_TEXT,
                         local: String? = null) = requireNotNull(makeLyricsMenuSnapshot(id, row, source, local))
    private suspend fun withDb(block: suspend (MusicDatabase) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).allowMainThreadQueries().build())
        try { block(db) } finally { db.close() }
    }

    @Test fun staleActualRowRejectsDeleteAndSaveWithoutTouchingNewerVersion() = runBlocking {
        withDb { db ->
            db.upsert(original)
            val expected = snapshot(original)
            db.upsert(newer)
            assertEquals(StoredLyricsOutcome.STALE, mutateStoredLyrics(db, expected, StoredLyricsChange.Delete) { true })
            assertEquals(StoredLyricsOutcome.STALE, mutateStoredLyrics(db, expected, StoredLyricsChange.Save("Own draft")) { true })
            assertEquals(newer, db.lyrics(id).first())
        }
    }

    @Test fun fileOnlyAndNegativeAreNotDeletableUserRows() = runBlocking {
        withDb { db ->
            val file = snapshot(null, LyricsDocumentSource.LOCAL_FILE, "Own local document")
            assertFalse(file.canDelete)
            assertEquals("Own local document", file.editorText)
            assertEquals(StoredLyricsOutcome.INVALID, mutateStoredLyrics(db, file, StoredLyricsChange.Delete) { true })
            assertNull(db.lyrics(id).first())
            val negative = LyricsEntity(id,LyricsEntity.LYRICS_NOT_FOUND,lastCheckedAt=99)
            db.upsert(negative)
            val marker = snapshot(negative, LyricsDocumentSource.NEGATIVE_CACHE, "Own local document")
            assertFalse(marker.canDelete)
            assertEquals(StoredLyricsOutcome.INVALID, mutateStoredLyrics(db, marker, StoredLyricsChange.Delete) { true })
            assertEquals(negative, db.lyrics(id).first())
            db.upsert(original)
            val fileWithSaved = snapshot(original, LyricsDocumentSource.LOCAL_FILE, "Own sidecar")
            assertFalse(fileWithSaved.canDelete)
            assertEquals(original.lyrics, fileWithSaved.editorText)
            assertEquals(StoredLyricsOutcome.INVALID, mutateStoredLyrics(db, fileWithSaved, StoredLyricsChange.Delete) { true })
            assertEquals(original, db.lyrics(id).first())
        }
    }

    @Test fun explicitOwnCopyAndExactDeleteHaveSeparateDurableOutcomes() = runBlocking {
        withDb { db ->
            val file = snapshot(null, LyricsDocumentSource.LOCAL_FILE, "Own local document")
            assertEquals(StoredLyricsOutcome.SAVED, mutateStoredLyrics(db, file, StoredLyricsChange.Save("Own saved app copy")) { true })
            val row = LyricsEntity(id,"Own saved app copy")
            assertEquals(row, db.lyrics(id).first())
            assertEquals(StoredLyricsOutcome.DELETED, mutateStoredLyrics(db, snapshot(row), StoredLyricsChange.Delete) { true })
            assertNull(db.lyrics(id).first())
        }
    }

    @Test fun identicalOrBlankEditKeepsWholeOriginalRowAndProvenance() = runBlocking {
        withDb { db ->
            db.upsert(original)
            assertEquals(StoredLyricsOutcome.UNCHANGED, mutateStoredLyrics(db, snapshot(original), StoredLyricsChange.Save(original.lyrics)) { true })
            for (bad in listOf("", "   ", LyricsEntity.LYRICS_NOT_FOUND)) {
                assertEquals(StoredLyricsOutcome.INVALID, mutateStoredLyrics(db, snapshot(original), StoredLyricsChange.Save(bad)) { true })
                assertEquals(original, db.lyrics(id).first())
            }
        }
    }

    @Test fun ownerChangesBeforeOrDuringWriteRollBackActualMutation() = runBlocking {
        withDb { db ->
            db.upsert(original)
            assertEquals(StoredLyricsOutcome.STALE, mutateStoredLyrics(db, snapshot(original), StoredLyricsChange.Save("Own stale")) { false })
            var calls=0
            assertEquals(StoredLyricsOutcome.STALE, mutateStoredLyrics(db, snapshot(original), StoredLyricsChange.Save("Own stale")) { ++calls < 3 })
            assertEquals(3,calls)
            assertEquals(original, db.lyrics(id).first())
            calls=0
            assertEquals(StoredLyricsOutcome.STALE, mutateStoredLyrics(db, snapshot(original), StoredLyricsChange.Delete) { ++calls < 3 })
            assertEquals(original, db.lyrics(id).first())
        }
    }

    @Test fun cancellationDuringActualWriteRollsBackWithoutFalseSuccess() = runBlocking {
        withDb { db ->
            db.upsert(original)
            var calls=0
            try {
                mutateStoredLyrics(db, snapshot(original), StoredLyricsChange.Save("Own canceled edit")) {
                    if (++calls == 3) throw CancellationException("owned controlled cancellation")
                    true
                }
                fail("Cancellation must propagate")
            } catch (_: CancellationException) { }
            assertEquals(original, db.lyrics(id).first())
        }
    }

    @Test fun lateAutomaticResultCannotOverwriteACommittedManualVersion() = runBlocking {
        withDb { db ->
            db.upsert(original)
            assertEquals(StoredLyricsOutcome.SAVED, mutateStoredLyrics(db, snapshot(original), StoredLyricsChange.Save(newer.lyrics)) { true })
            val late = persistLyricsResult(db,id,RemoteLyricsResult.Found("fixture", "Own late result", false),"fixture",42,original)
            assertNull(late)
            assertEquals(newer, db.lyrics(id).first())
        }
    }
}
