package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.entities.QueueEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueIdentityTest {
    @Test
    fun repeatedCandidateDoesNotOverwriteExistingQueueOrItsOrderedOccurrences() = runBlocking {
        val database = MusicDatabase(
            Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), InternalDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        )
        try {
            val original = queue(42, "Original", 0, listOf("original-a", "original-a", "original-b"))
            database.saveQueue(original)
            val occupied = mutableSetOf(original.id)
            val first = queue(QueueEntity.generateQueueId(occupied, 42), "First new", 1, listOf("first-new"))
            occupied.add(first.id)
            database.saveQueue(first)
            val second = queue(QueueEntity.generateQueueId(occupied, 42), "Second new", 2, listOf("second-new"))
            database.saveQueue(second)

            val restored = database.readQueue()
            assertEquals(3, restored.size)
            assertEquals(listOf(42L, 43L, 44L), restored.map { it.id })
            assertEquals(listOf("Original", "First new", "Second new"), restored.map { it.title })
            assertEquals(listOf("original-a", "original-a", "original-b"), restored[0].queue.map { it.id })
            assertEquals(listOf("first-new"), restored[1].queue.map { it.id })
            assertEquals(listOf("second-new"), restored[2].queue.map { it.id })
            assertEquals(listOf(0, 1, 2), restored[0].queue.map { it.shuffleIndex })
        } finally {
            database.close()
        }
    }

    @Test
    fun availableCandidateKeepsItsIdentity() {
        assertEquals(99L, QueueEntity.generateQueueId(setOf(42L, 43L), 99))
        assertEquals(42L, QueueEntity.generateQueueId(emptySet(), 42))
    }

    @Test
    fun occupiedMaximumWrapsAndSkipsOccupiedMinimumValues() {
        assertEquals(Long.MIN_VALUE + 2, QueueEntity.generateQueueId(setOf(Long.MAX_VALUE, Long.MIN_VALUE, Long.MIN_VALUE + 1), Long.MAX_VALUE))
    }

    private fun queue(id: Long, title: String, index: Int, songs: List<String>) = MultiQueueObject(
        id = id,
        title = title,
        queue = songs.mapIndexed { position, song ->
            MediaMetadata(id = song, title = song, artists = emptyList(), duration = 1, genre = null, shuffleIndex = position)
        }.toMutableList(),
        queuePos = 0,
        index = index,
    )
}
