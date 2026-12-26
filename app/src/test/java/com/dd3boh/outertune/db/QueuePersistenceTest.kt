package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.playback.persistQueueSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueuePersistenceTest {
    private lateinit var database: MusicDatabase

    @Before fun setUp() {
        database = MusicDatabase(
            Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), InternalDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        )
        (1L..3L).forEach { database.saveQueue(queue(it)) }
    }

    @After fun tearDown() = database.close()

    @Test
    fun failedSnapshotReportsFailureAndRollsBackPruningAndEarlierUpdates() = runBlocking {
        val original = database.readQueue()
        database.openHelper.writableDatabase.execSQL(
            """CREATE TRIGGER fail_second_queue BEFORE UPDATE ON queue
               WHEN NEW.id = 2 BEGIN SELECT RAISE(ABORT, 'forced queue failure'); END"""
        )
        val detachedFailure = CountDownLatch(1)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (generateSequence(error) { it.cause }.any { it.message?.contains("forced queue failure") == true }) {
                detachedFailure.countDown()
            } else {
                previousHandler?.uncaughtException(thread, error)
                    ?: throw error
            }
        }
        try {
            val result = runCatching {
                database.updateAllQueues(original.take(2).map { it.copy(title = "Changed ${it.id}", queuePos = 1) })
            }
            if (result.isSuccess) {
                assertTrue("Detached update did not reach the forced failure", detachedFailure.await(5, TimeUnit.SECONDS))
            }
            val restored = database.readQueue()
            assertEquals("Failure must reach the caller and roll back pruning", original.map { it.id } to true, restored.map { it.id } to result.isFailure)
            assertTrue(generateSequence(result.exceptionOrNull()) { it.cause }.any { it.message?.contains("forced queue failure") == true })
            assertEquals(original.map { it.id }, restored.map { it.id })
            assertEquals(original.map { it.title }, restored.map { it.title })
            assertEquals(original.map { it.queuePos }, restored.map { it.queuePos })
            assertEquals(original.map { it.queue.map { song -> song.id } }, restored.map { it.queue.map { song -> song.id } })
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
    }

    @Test
    fun successfulSnapshotIsCommittedBeforeReturnWithOrderedMembersUnchanged() = runBlocking {
        val original = database.readQueue()
        database.updateAllQueues(listOf(original[1].copy(title = "Second renamed", queuePos = 1), original[0]))

        val restored = database.readQueue()
        assertEquals(listOf(2L, 1L), restored.map { it.id })
        assertEquals(listOf("Second renamed", "Queue 1"), restored.map { it.title })
        assertEquals(listOf(0, 1), restored.map { it.index })
        assertEquals(1, restored[0].queuePos)
        assertEquals(original[1].queue.map { it.id }, restored[0].queue.map { it.id })
        assertEquals(original[0].queue.map { it.id }, restored[1].queue.map { it.id })
    }

    @Test
    fun uninitializedEmptyBoardCannotDeletePersistedQueues() = runBlocking {
        val original = database.readQueue()
        persistQueueSnapshot(database, initialized = false, queues = emptyList(), currentPosition = 0)

        val restored = database.readQueue()
        assertEquals(original.map { it.id }, restored.map { it.id })
        assertEquals(original.map { it.lastSongPos }, restored.map { it.lastSongPos })
        assertEquals(original.map { it.queue.map { song -> song.id } }, restored.map { it.queue.map { song -> song.id } })
    }

    @Test
    fun initializedExplicitlyEmptyBoardStillRemovesAllQueues() = runBlocking {
        persistQueueSnapshot(database, initialized = true, queues = emptyList(), currentPosition = 0)
        assertTrue(database.readQueue().isEmpty())
    }

    @Test
    fun initializedBoardSavesOnlyItsCurrentQueuePositionAndKeepsMembers() = runBlocking {
        val original = database.readQueue()
        persistQueueSnapshot(database, initialized = true, queues = original, currentPosition = 12_345)

        val restored = database.readQueue()
        assertEquals(listOf(original[0].lastSongPos, original[1].lastSongPos, 12_345L), restored.map { it.lastSongPos })
        assertEquals(original.map { it.queue.map { song -> song.id } }, restored.map { it.queue.map { song -> song.id } })
    }

    private fun queue(id: Long) = MultiQueueObject(
        id = id,
        title = "Queue $id",
        queue = listOf("song-$id", "song-$id", "other-$id").mapIndexed { index, song ->
            MediaMetadata(id = song, title = song, artists = emptyList(), duration = 1, genre = null, shuffleIndex = index)
        }.toMutableList(),
        queuePos = 0,
        index = id.toInt() - 1,
    )
}
