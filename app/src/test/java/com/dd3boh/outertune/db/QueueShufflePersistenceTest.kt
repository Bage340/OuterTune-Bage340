package com.dd3boh.outertune.db

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueShufflePersistenceTest {
    @Test
    fun reopenedDatabasePreservesShuffleOrderAndRepeatedCurrentOccurrence() = roundTrip(2) { database ->
        val restored = database.readQueue().single()
        assertTrue(restored.shuffled)
        assertEquals(2, restored.queuePos)
        assertEquals(2, restored.getQueuePosShuffled())
        assertEquals(listOf("middle", "end", "repeat", "repeat"), restored.getCurrentQueueShuffled().map { it.id })
        assertEquals(listOf(3, 0, 2, 1), restored.queue.map { it.shuffleIndex })
        assertEquals(12_345L, restored.lastSongPos)
        val resumption = database.getResumptionQueue()!!
        assertEquals(2, resumption.queuePos)
        assertTrue(resumption.shuffled)
        assertEquals(listOf(3, 0, 2, 1), resumption.queue.map { it.shuffleIndex })
    }

    @Test
    fun repairedPositionCannotPersistAnImplicitShuffleReset() = roundTrip(-1) { database ->
        val restored = database.readQueue().single()
        assertEquals("middle", restored.getCurrentSong()?.id)
        restored.setCurrentQueuePos(-1)
        database.updateQueue(restored)

        val resumption = database.getResumptionQueue()!!
        assertTrue(resumption.shuffled)
        assertEquals(1, resumption.queuePos)
        assertEquals(0, resumption.getQueuePosShuffled())
        assertEquals(listOf(3, 0, 2, 1), resumption.queue.map { it.shuffleIndex })
    }

    @Test
    fun explicitUserDisableRemainsPersistedWithoutLosingOccurrenceOrder() = roundTrip(2) { database ->
        val restored = database.readQueue().single()
        restored.shuffled = false
        database.updateQueue(restored)

        val resumption = database.getResumptionQueue()!!
        assertFalse(resumption.shuffled)
        assertEquals(listOf("repeat", "middle", "repeat", "end"), resumption.getCurrentQueueShuffled().map { it.id })
        assertEquals(2, resumption.queuePos)
        assertEquals(listOf(3, 0, 2, 1), resumption.queue.map { it.shuffleIndex })
    }

    private fun roundTrip(position: Int, check: suspend (MusicDatabase) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "shuffle-roundtrip.db"
        var database = InternalDatabase.newTestInstance(context, name)
        try {
            database.saveQueue(MultiQueueObject(
                id = 42,
                title = "Shuffled queue",
                queue = listOf("repeat", "middle", "repeat", "end").mapIndexed { index, id ->
                    MediaMetadata(
                        id = id, title = id, artists = emptyList(), duration = 1, genre = null,
                        shuffleIndex = listOf(3, 0, 2, 1)[index],
                    )
                }.toMutableList(),
                shuffled = true,
                queuePos = position,
                lastSongPos = 12_345,
                index = 0,
            ))
            database.close()
            database = InternalDatabase.newTestInstance(context, name)
            check(database)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
