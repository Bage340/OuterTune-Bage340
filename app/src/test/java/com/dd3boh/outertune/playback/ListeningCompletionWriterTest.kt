package com.dd3boh.outertune.playback

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Event
import com.dd3boh.outertune.db.entities.SongEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ListeningCompletionWriterTest {
    private lateinit var db: MusicDatabase
    private lateinit var scope: CoroutineScope
    private val id = "OwnedF13001"
    private val date = LocalDateTime.of(2026, 12, 17, 15, 5)
    private val epoch = 1_797_519_900_000L

    @Before fun init() {
        db = MusicDatabase(Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(), InternalDatabase::class.java,
        ).allowMainThreadQueries().build())
        db.insert(SongEntity(id = id, title = "Synthetic F13", localPath = null))
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After fun close() {
        scope.cancel()
        db.close()
    }

    @Test fun cancellingTheServiceWaiterDoesNotDiscardTheAlreadyFinalLocalEvent() = runBlocking {
        val reading = CompletableDeferred<Unit>()
        val policy = CompletableDeferred<ListeningHistoryPolicy>()
        val recorder = writer {
            reading.complete(Unit)
            policy.await()
        }
        val finished = recorder.submit(measured())
        val serviceWaiter = launch(Dispatchers.IO) { finished.await() }
        withTimeout(5_000) { reading.await() }
        serviceWaiter.cancelAndJoin()
        policy.complete(ListeningHistoryPolicy(false, 30))
        assertEquals(ListeningCompletion(true, false), withTimeout(5_000) { finished.await() })
        drain()
        assertEquals(listOf(listOf(8_322L, 1L, 0L, epoch)), rows())
        assertEquals(1, countForMonth())
    }

    @Test fun aDelayedRetiringCallbackCannotResurrectClearedListeningHistory() = runBlocking {
        val previous = writer { ListeningHistoryPolicy(false, 30) }.submit(measured())
        assertNotNull(withTimeout(5_000) { previous.await() })
        val reading = CompletableDeferred<Unit>()
        val policy = CompletableDeferred<ListeningHistoryPolicy>()
        val recorder = writer {
            reading.complete(Unit)
            policy.await()
        }
        val oldCapture = measured()
        val pending = recorder.submit(oldCapture)
        withTimeout(5_000) { reading.await() }
        db.clearListeningHistoryInOrder()
        policy.complete(ListeningHistoryPolicy(false, 30))
        assertNull(withTimeout(5_000) { pending.await() })
        drain()
        assertTrue(rows().isEmpty())
        assertEquals("Clear has never erased monthly counters", 1, countForMonth())

        val next = recorder.submit(measured(ms = 9_001L))
        assertEquals(ListeningCompletion(true, false), withTimeout(5_000) { next.await() })
        drain()
        assertEquals(listOf(listOf(9_001L, 1L, 0L, epoch)), rows())
        assertEquals(2, countForMonth())
    }

    @Test fun queueAdmissionIsNotACommitWhileTheRoomWriterIsHeld() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        db.transaction {
            entered.complete(Unit)
            check(release.await(5, TimeUnit.SECONDS))
        }
        try {
            withTimeout(5_000) { entered.await() }
            val receipt = checkNotNull(db.enqueueMeasuredListening(db.listeningHistoryGeneration(),
                Event(songId = id, timestamp = date, playTime = 5000, endedAtEpochMs = epoch)))
            assertFalse("Admission cannot be reported as a successful commit", receipt.isCompleted)
            release.countDown()
            assertTrue(withTimeout(5_000) { receipt.await() })
            assertEquals(1, countForMonth())
            assertEquals(1, rows().size)
        } finally {
            release.countDown()
        }
    }

    @Test fun transactionErrorAndFailedClearAreNotReportedAsSuccess() = runBlocking {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("""
            CREATE TRIGGER reject_owned_playcount BEFORE UPDATE ON playCount
            BEGIN SELECT RAISE(ABORT, 'own test playCount failure'); END
        """.trimIndent())
        val recorder = writer { ListeningHistoryPolicy(false, 30) }
        assertNull(withTimeout(5_000) { recorder.submit(measured()).await() })
        assertTrue(rows().isEmpty())
        assertEquals(0, countForMonth())
        sql.execSQL("DROP TRIGGER reject_owned_playcount")
        assertNotNull(withTimeout(5_000) { recorder.submit(measured()).await() })
        val before = rows()
        val oldCapture = measured(ms = 9_104L)
        sql.execSQL("""
            CREATE TRIGGER reject_owned_clear BEFORE DELETE ON event
            BEGIN SELECT RAISE(ABORT, 'own test Clear failure'); END
        """.trimIndent())
        assertFalse(withTimeout(5_000) { db.clearListeningHistoryInOrder().await() })
        assertEquals(before, rows())
        assertNull(withTimeout(5_000) { recorder.submit(oldCapture).await() })
        sql.execSQL("DROP TRIGGER reject_owned_clear")
        assertTrue(withTimeout(5_000) { db.clearListeningHistoryInOrder().await() })
        assertTrue(rows().isEmpty())
        assertEquals("Clear has never erased monthly counters", 1, countForMonth())
    }

    @Test fun validatedRestoreSealsTheSingleHistoryWriterAndDrainsAlreadyAdmittedRows() = runBlocking {
        val generation = db.listeningHistoryGeneration()
        val event = Event(songId = id, timestamp = date, playTime = 5000, endedAtEpochMs = epoch)
        val admitted = checkNotNull(db.enqueueMeasuredListening(generation, event))
        val sealed = db.sealListeningWritesForRestore()
        assertNull(db.enqueueMeasuredListening(generation, event))
        assertNull(db.enqueueMeasuredListening(db.listeningHistoryGeneration(), event))
        assertFalse(withTimeout(5_000) { db.clearListeningHistoryInOrder().await() })
        assertTrue(withTimeout(5_000) { sealed.await() })
        assertTrue(admitted.await())
        assertEquals(1, rows().size)
    }

    @Test fun pauseUnavailablePreferencesAndZeroWallTimeDoNotRecordOrCount() = runBlocking {
        val calls = AtomicInteger()
        val paused = writer {
            calls.incrementAndGet()
            ListeningHistoryPolicy(true, 30)
        }
        assertNull(withTimeout(5_000) { paused.submit(measured(ms = 0L)).await() })
        assertEquals(0, calls.get())
        assertNull(withTimeout(5_000) { paused.submit(measured()).await() })
        assertEquals(1, calls.get())
        val unavailable = writer { throw IOException("synthetic preference failure") }
        assertNull(withTimeout(5_000) { unavailable.submit(measured()).await() })
        drain()
        assertTrue(rows().isEmpty())
        assertEquals(0, countForMonth())
    }

    @Test fun briefAndExplicitEarlyDepartureDoNotAddStatsOnlyRowsInACScope() = runBlocking {
        val recorder = writer { ListeningHistoryPolicy(false, 30) }
        val quiet = withTimeout(5_000) { recorder.submit(measured(ms = 2_104L)).await() }
        val explicit = withTimeout(5_000) { recorder.submit(measured(ms = 2_105L, explicit = true)).await() }
        assertNull(quiet)
        assertNull(explicit)
        drain()
        assertTrue(rows().isEmpty())
        assertEquals(0, countForMonth())
    }

    @Test fun failedCountWriteRollsBackItsEventAndMissingSongDoesNotCreateOne() = runBlocking {
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fixture_fail_counter BEFORE INSERT ON playCount " +
                "BEGIN SELECT RAISE(ABORT, 'fixture counter failure'); END",
        )
        val recorder = writer { ListeningHistoryPolicy(false, 30) }
        withTimeout(5_000) {
            recorder.submit(measured()).await()
            recorder.submit(measured().copy(songId = "OtherF13001")).await()
        }
        drain()
        assertTrue(rows().isEmpty())
        assertEquals(0, countForMonth())
        assertEquals(1, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM song").use {
            it.moveToFirst(); it.getInt(0)
        })
    }

    @Test fun eligibleOccurrenceCannotCarryPausedListeningIntoHistoryAfterRecordingResumes() = runBlocking {
        val fence = ListeningHistoryPrivacyFence()
        val recorder = writer(fence) { ListeningHistoryPolicy(false, 30) }
        fence.invalidateAt(50)
        val protected = measured(ms = 8_470L, explicit = true, started = 100L)
        fence.invalidateAt(200)

        assertNull(withTimeout(5_000) { recorder.submit(protected).await() })
        drain()
        assertTrue(rows().isEmpty())
        assertEquals(0, countForMonth())

        // The same song is allowed on a new, unambiguously later occurrence.
        val next = measured(ms = 8_032L, explicit = true, started = 201L)
        assertEquals(ListeningCompletion(true, false), withTimeout(5_000) { recorder.submit(next).await() })
        drain()
        assertEquals(listOf(listOf(8_032L, 1L, 0L, epoch)), rows())
        assertEquals(1, countForMonth())
    }

    @Test fun changingPauseDuringTheAsyncPolicyReadCannotCommitTheOldOccurrence() = runBlocking {
        val fence = ListeningHistoryPrivacyFence()
        val reading = CompletableDeferred<Unit>()
        val policy = CompletableDeferred<ListeningHistoryPolicy>()
        val recorder = writer(fence) {
            reading.complete(Unit)
            policy.await()
        }
        val pending = recorder.submit(measured(started = 50L))
        withTimeout(5_000) { reading.await() }
        fence.invalidateAt(55)
        fence.invalidateAt(60)
        policy.complete(ListeningHistoryPolicy(false, 30))
        assertNull(withTimeout(5_000) { pending.await() })
        drain()
        assertTrue(rows().isEmpty())
        assertEquals(0, countForMonth())
    }

    @Test fun clearCannotRecordPreClearPlaybackWhenTheCallbackSeesTheNewRoomGeneration() = runBlocking {
        val fence = ListeningHistoryPrivacyFence()
        val recorder = writer(fence) { ListeningHistoryPolicy(false, 30) }
        assertNotNull(withTimeout(5_000) { recorder.submit(measured(started = 50L)).await() })
        drain()
        assertEquals(1, countForMonth())

        fence.invalidateAt(200L)
        db.clearListeningHistoryInOrder()
        drain()
        assertTrue(rows().isEmpty())

        // The callback is captured after Clear: measured() has the new database
        // generation, but the accumulated listening belongs to the old occurrence.
        val late = measured(ms = 8_368L, explicit = true, started = 135L)
        assertEquals(db.listeningHistoryGeneration(), late.historyGeneration)
        assertNull(withTimeout(5_000) { recorder.submit(late).await() })
        drain()
        assertTrue(rows().isEmpty())
        assertEquals(1, countForMonth())

        val fresh = measured(ms = 8_815L, explicit = true, started = 201L)
        assertEquals(ListeningCompletion(true, false), withTimeout(5_000) { recorder.submit(fresh).await() })
        drain()
        assertEquals(listOf(listOf(8_815L, 1L, 0L, epoch)), rows())
        assertEquals(2, countForMonth())
    }

    private fun writer(
        fence: ListeningHistoryPrivacyFence = ListeningHistoryPrivacyFence(),
        policy: suspend () -> ListeningHistoryPolicy,
    ) = ListeningCompletionWriter(scope, policy, db::enqueueMeasuredListening, fence)

    private fun measured(ms: Long = 8_322L, explicit: Boolean = false, started: Long = 100L) =
        CompletedListening(id, ms, 20_000L, explicit, epoch, date, db.listeningHistoryGeneration(), started)

    private suspend fun drain() = withTimeout(5_000) { db.withTransferTransaction { } }

    private fun rows() = db.openHelper.readableDatabase.query(
        "SELECT playTime,countsAsHistory,isSkip,endedAtEpochMs FROM event ORDER BY id",
    ).use { cursor ->
        buildList { while (cursor.moveToNext()) add((0..3).map(cursor::getLong)) }
    }

    private fun countForMonth() = db.openHelper.readableDatabase.query(
        "SELECT COALESCE(SUM(count),0) FROM playCount WHERE song=? AND year=2026 AND month=12",
        arrayOf(id),
    ).use { it.moveToFirst(); it.getInt(0) }
}
