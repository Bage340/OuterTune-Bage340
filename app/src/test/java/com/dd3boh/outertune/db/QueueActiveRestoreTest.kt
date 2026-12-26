package com.dd3boh.outertune.db

import android.app.Application
import androidx.media3.exoplayer.ExoPlayer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.playback.QueueBoard
import com.dd3boh.outertune.playback.QueueSaveCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueActiveRestoreTest {
    @Test
    fun movingActiveQueueDoesNotChangeColdResumptionOrWriteItsTimeIntoAnotherQueue() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "queue-active-order.db"
        var database = InternalDatabase.newTestInstance(context, name)
        val player = ExoPlayer.Builder(context).build()
        val writer = QueueSaveCoordinator(write = { it.persist(database) }, onFailure = { throw AssertionError(it) })
        try {
            val first = queue(41).copy(lastSongPos = 111)
            val active = queue(42).copy(shuffled = true, queuePos = 2, lastSongPos = 222)
            val board = QueueBoard(playback = { player }, queues = mutableListOf(first, active), maxQueues = 19,
                persist = { queues, members -> writer.enqueue(queues, members) })
            writer.enqueue(board.getAllQueues(), setOf(41, 42))
            board.setCurrQueue(active)
            val order = requireNotNull(board.captureSavedQueueOrder(board.getAllQueues(), board.getCurrentQueue()))
            assertTrue(board.moveSavedQueue(order, active.id, 0))
            writer.enqueue(board.getAllQueues(), currentPosition = 4567)
            writer.close()
            withContext(Dispatchers.IO) { database.close() }
            database = InternalDatabase.newTestInstance(context, name)
            val restored = withContext(Dispatchers.IO) { database.readQueue() }
            assertEquals(listOf(42L, 41L), restored.map { it.id })
            assertEquals(111L, restored.single { it.id == 41L }.lastSongPos)
            val resumed = withContext(Dispatchers.IO) { database.getResumptionQueue() }!!
            assertEquals(42L, resumed.id)
            assertEquals(4567L, resumed.lastSongPos)
            assertEquals(2, resumed.queuePos)
            assertTrue(resumed.shuffled)
            val rebuilt = QueueBoard(playback = { player }, queues = restored.toMutableList(), maxQueues = 19, persist = { _, _ -> })
            assertEquals(42L, rebuilt.getCurrentQueue()!!.id)
            val reduced = QueueBoard(playback = { player }, queues = restored.toMutableList(), maxQueues = 1, persist = { _, _ -> })
            assertEquals(42L, reduced.getCurrentQueue()!!.id)
        } finally {
            writer.close()
            player.release()
            withContext(Dispatchers.IO) { database.close(); context.deleteDatabase(name) }
        }
    }

    @Test
    fun corruptPermutationIsRepairedWithoutChangingModeRawOccurrenceOrTime() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "queue-corrupt-order.db"
        val database = InternalDatabase.newTestInstance(context, name)
        try {
            withContext(Dispatchers.IO) {
                val broken = queue(42).copy(shuffled = true, queuePos = 2, lastSongPos = 1250)
                broken.queue.forEachIndexed { index, song -> song.shuffleIndex = listOf(0, 0, 8)[index] }
                database.saveQueue(broken)
                val restored = database.readQueue().single()
                assertTrue(restored.shuffled)
                assertEquals(2, restored.queuePos)
                assertEquals(1250L, restored.lastSongPos)
                assertEquals(listOf(0, 1, 2), restored.queue.map { it.shuffleIndex })
                assertEquals(listOf(0, 1, 2), database.getResumptionQueue()!!.queue.map { it.shuffleIndex })
            }
        } finally { withContext(Dispatchers.IO) { database.close(); context.deleteDatabase(name) } }
    }

    @Test
    fun queueMetadataAndMembersAreReadInsideTheSameRoomTransaction() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "queue-read-transaction.db"
        lateinit var database: MusicDatabase
        val transactions = mutableListOf<Boolean>()
        val delegate = Room.databaseBuilder(context, InternalDatabase::class.java, name)
            .setQueryCallback({ sql, _ ->
                if (sql.startsWith("SELECT * from queue ORDER BY")) {
                    transactions.add(database.openHelper.readableDatabase.inTransaction())
                }
            }, Executor { it.run() }).build()
        database = MusicDatabase(delegate)
        try {
            withContext(Dispatchers.IO) {
                database.saveQueue(queue(42))
                database.readQueue()
                database.getResumptionQueue()
            }
            assertEquals(2, transactions.size)
            assertTrue(transactions.all { it })
        } finally { withContext(Dispatchers.IO) { database.close(); context.deleteDatabase(name) } }
    }

    private fun queue(id: Long) = MultiQueueObject(id, "Queue $id", listOf("repeat", "middle", "repeat")
        .mapIndexed { index, song -> MediaMetadata(song, song, emptyList(), 300, genre = null, shuffleIndex = index) }
        .toMutableList(), queuePos = 0, index = 0)
}
