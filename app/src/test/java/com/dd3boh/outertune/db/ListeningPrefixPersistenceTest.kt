package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.entities.Event
import com.dd3boh.outertune.db.entities.SongEntity
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ListeningPrefixPersistenceTest {
    private lateinit var db: MusicDatabase
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val date = LocalDateTime.of(2026, 12, 21, 12, 0)
    private val epoch = date.toInstant(ZoneOffset.UTC).toEpochMilli()

    @Before fun init() {
        db = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .allowMainThreadQueries().build())
        seed(db)
    }

    @After fun finish() { db.close() }

    private fun seed(target: MusicDatabase) = target.insert(SongEntity(id = SONG, title = "Own local FLAC", localPath = null))
    private fun event(ms: Long, history: Boolean = false, skip: Boolean = false): Event {
        val at = epoch + ms
        return Event(songId = SONG, timestamp = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneOffset.UTC),
            playTime = ms, endedAtEpochMs = at, countsAsHistory = history, isSkip = skip)
    }

    private fun ticket(target: MusicDatabase = db) =
        checkNotNull(target.openListeningPrefix(target.listeningHistoryGeneration(), SONG))

    private suspend fun await(receipt: Deferred<Boolean>?) = withTimeout(5_000) { checkNotNull(receipt).await() }

    private data class Row(val id: Long, val ms: Long, val epoch: Long, val history: Int, val skip: Int, val source: String?)

    private fun rows(target: MusicDatabase = db): List<Row> = target.openHelper.readableDatabase.query(
        "SELECT id,playTime,endedAtEpochMs,countsAsHistory,isSkip,sourceKey FROM event ORDER BY id",
    ).use { q ->
        buildList { while (q.moveToNext()) add(Row(q.getLong(0), q.getLong(1), q.getLong(2), q.getInt(3), q.getInt(4), q.getString(5))) }
    }

    private fun count(target: MusicDatabase = db): Int = target.openHelper.readableDatabase.query(
        "SELECT COALESCE(SUM(count),0) FROM playCount WHERE song=? AND year=2026 AND month=12", arrayOf(SONG),
    ).use { q -> check(q.moveToFirst()); q.getInt(0) }

    @Test fun onePositiveRowMovesFromActualPrefixToExactlyOneHistoryCount() = runBlocking {
        val token = ticket()
        assertTrue(await(db.enqueueListeningPrefixSample(token, event(2_521))))
        val first = rows().single()
        assertTrue(first.id > 0)
        assertEquals(Row(first.id, 2_521, epoch + 2_521, 0, 0, null), first)
        assertEquals(0, count())
        assertTrue(await(db.enqueueListeningPrefixSample(token, event(4_200))))
        assertFalse(await(db.enqueueListeningPrefixSample(token, event(2_999))))
        assertTrue(await(db.enqueueListeningPrefixFinal(token, event(9_000, history = true))))
        assertFalse(await(db.enqueueListeningPrefixFinal(token, event(9_000, history = true))))
        assertFalse(await(db.enqueueListeningPrefixSample(token, event(12_000))))
        assertEquals(listOf(Row(first.id, 9_000, epoch + 9_000, 1, 0, null)), rows())
        assertEquals(1, count())
    }

    @Test fun deliberateShortExitFinalizesOneExistingRowAndNeverAddsAHistoryCount() = runBlocking {
        val token = ticket()
        assertTrue(await(db.enqueueListeningPrefixSample(token, event(2_521))))
        val id = rows().single().id
        assertTrue(await(db.enqueueListeningPrefixFinal(token, event(2_751, skip = true))))
        assertFalse(await(db.enqueueListeningPrefixFinal(token, event(2_751, skip = true))))
        assertEquals(listOf(Row(id, 2_751, epoch + 2_751, 0, 1, null)), rows())
        assertEquals(0, count())
    }

    @Test fun abortingTheFinalCounterWriteLeavesOnlyTheCommittedPrefix() = runBlocking {
        val token = ticket()
        assertTrue(await(db.enqueueListeningPrefixSample(token, event(2_521))))
        val before = rows()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER own_count_abort BEFORE INSERT ON playCount " +
            "BEGIN SELECT RAISE(ABORT, 'controlled counter failure'); END")
        assertFalse(await(db.enqueueListeningPrefixFinal(token, event(9_000, history = true))))
        assertEquals(before, rows())
        assertEquals(0, count())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER own_count_abort")
        assertFalse(await(db.enqueueListeningPrefixFinal(token, event(9_000, history = true))))
        assertEquals(before, rows())
    }

    @Test fun missingExistingRowCannotBeRecreatedByAnAuthorizedOldTicket() = runBlocking {
        val token = ticket()
        assertTrue(await(db.enqueueListeningPrefixSample(token, event(2_600))))
        db.openHelper.writableDatabase.execSQL("DELETE FROM event")
        assertFalse(await(db.enqueueListeningPrefixSample(token, event(5_200))))
        assertFalse(await(db.enqueueListeningPrefixFinal(token, event(9_000, history = true))))
        assertTrue(rows().isEmpty())
        assertEquals(0, count())
    }

    @Test fun privacyChangeRemovesOnlyUnfinishedOwnPrefixAndFencesBeforePreferenceCommit() = runBlocking {
        assertTrue(await(db.enqueueMeasuredListening(db.listeningHistoryGeneration(), event(9_000, history = true))))
        val finalBefore = rows().single()
        val token = ticket()
        val pending = db.enqueueListeningPrefixSample(token, event(2_550))
        val change = checkNotNull(db.beginListeningPrivacyChange())
        assertTrue(await(pending))
        assertTrue(await(change.revoked))
        assertNull(db.openListeningPrefix(db.listeningHistoryGeneration(), SONG))
        assertNull(db.enqueueListeningPrefixFinal(token, event(9_000, history = true)))
        assertEquals(listOf(finalBefore), rows())
        assertEquals(1, count())
        db.confirmListeningPrivacyChange(change)
        assertTrue(await(db.enqueueListeningPrefixSample(ticket(), event(4_000))))
        assertEquals(2, rows().size)
    }

    @Test fun failedPauseStaysClosedUntilExplicitSuccessfulRetryAndDoesNotMakeUpAnything() = runBlocking {
        val token = ticket()
        assertTrue(await(db.enqueueListeningPrefixSample(token, event(2_700))))
        val before = rows()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER own_pause_abort BEFORE DELETE ON event " +
            "BEGIN SELECT RAISE(ABORT, 'controlled clear failure'); END")
        val failed = checkNotNull(db.beginListeningPrivacyChange())
        assertFalse(await(failed.revoked))
        db.confirmListeningPrivacyChange(failed)
        assertNull(db.openListeningPrefix(db.listeningHistoryGeneration(), SONG))
        assertNull(db.enqueueListeningPrefixSample(token, event(9_000)))
        assertEquals(before, rows())
        sql.execSQL("DROP TRIGGER own_pause_abort")
        val retry = checkNotNull(db.beginListeningPrivacyChange())
        assertTrue(await(retry.revoked))
        assertTrue(rows().isEmpty())
        db.confirmListeningPrivacyChange(retry)
        assertNotNull(db.openListeningPrefix(db.listeningHistoryGeneration(), SONG))
    }

    @Test fun aClearRollbackRetainsOnlyTheAlreadyVisibleRowAndRetiresItsIdentity() = runBlocking {
        val token = ticket()
        assertTrue(await(db.enqueueListeningPrefixSample(token, event(3_388))))
        val before = rows()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER own_clear_abort BEFORE DELETE ON event " +
            "BEGIN SELECT RAISE(ABORT, 'controlled clear failure'); END")
        assertFalse(await(db.clearListeningHistoryInOrder()))
        assertNull(db.enqueueListeningPrefixFinal(token, event(9_000, history = true)))
        assertEquals(before, rows())
        sql.execSQL("DROP TRIGGER own_clear_abort")
        assertTrue(await(db.clearListeningHistoryInOrder()))
        assertTrue(rows().isEmpty())
        assertEquals(0, count())
    }

    @Test fun restoreSealDrainsEarlierAuthorizedSampleAndRejectsFutureWrites() = runBlocking {
        val token = ticket()
        val pending = db.enqueueListeningPrefixSample(token, event(2_550))
        val seal = db.sealListeningWritesForRestore()
        assertTrue(await(pending))
        assertTrue(await(seal))
        assertEquals(2_550L, rows().single().ms)
        assertNull(db.openListeningPrefix(db.listeningHistoryGeneration(), SONG))
        assertNull(db.enqueueListeningPrefixFinal(token, event(9_000, history = true)))
        assertNull(db.beginListeningPrivacyChange())
    }

    @Test fun aFreshRoomOpenSeesOnlyAlreadyRecordedStatsAndDoesNotReplay() = runBlocking {
        val file = Files.createTempDirectory("ot34p").resolve("proof.db").toFile()
        val open = { MusicDatabase(Room.databaseBuilder(context, InternalDatabase::class.java, file.absolutePath)
            .allowMainThreadQueries().build()) }
        val first = open()
        val expected = try {
            seed(first)
            assertTrue(await(first.enqueueListeningPrefixSample(ticket(first), event(2_521))))
            rows(first)
        } finally { first.close() }
        val reopened = open()
        try {
            assertEquals(expected, rows(reopened))
            assertEquals(0, count(reopened))
            assertTrue(await(reopened.enqueueListeningPrefixFinal(ticket(reopened), event(9_000, history = true))))
            assertEquals(expected, rows(reopened).dropLast(1))
            assertEquals(2, rows(reopened).size)
            assertEquals(1, count(reopened))
        } finally { reopened.close() }
    }

    private companion object { const val SONG = "ot34-own-only" }
}
