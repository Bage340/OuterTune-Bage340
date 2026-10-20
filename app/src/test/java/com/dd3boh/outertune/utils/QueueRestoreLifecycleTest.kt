package com.dd3boh.outertune.utils

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueRestoreLifecycleTest {
    @Test
    fun closedQueueOwnerCannotOverwriteRestoredDatabase() = runBlocking {
        withContext(Dispatchers.IO) {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val activeName = "queue-active.db"
            val stagedName = "$activeName-staged"
            val activeFile = context.getDatabasePath(activeName)
            val stagedFile = context.getDatabasePath(stagedName)
            activeFile.parentFile!!.mkdirs()
            val previous = InternalDatabase.newTestInstance(context, activeName)
            var staged: MusicDatabase? = null
            var restored: MusicDatabase? = null
            try {
                previous.saveQueue(queue(1, "Previous"))
                val oldSnapshot = previous.readQueue()
                staged = InternalDatabase.newTestInstance(context, stagedName)
                staged.saveQueue(queue(99, "Restored"))
                requireCompleteCheckpoint(staged)
                staged.close()
                staged = null
                requireCompleteCheckpoint(previous)
                previous.close()
                deleteDatabaseSidecars(activeFile)
                installRestoredFiles(listOf(RestoreFileReplacement(stagedFile, activeFile)))

                val lateSave = runCatching { previous.updateAllQueues(oldSnapshot) }
                restored = InternalDatabase.newTestInstance(context, activeName)
                val queues = restored.readQueue()
                assertEquals(listOf(99L), queues.map { it.id })
                assertEquals(listOf("Restored"), queues.map { it.title })
                assertEquals(listOf("song-99"), queues.single().queue.map { it.id })
                assertTrue("Closed queue owner must reject its late snapshot", lateSave.isFailure)
            } finally {
                restored?.close()
                staged?.close()
                previous.close()
                context.deleteDatabase(activeName)
                context.deleteDatabase(stagedName)
            }
        }
    }

    private fun queue(id: Long, title: String) = MultiQueueObject(
        id = id,
        title = title,
        queue = mutableListOf(MediaMetadata(id = "song-$id", title = title, artists = emptyList(), duration = 1, genre = null)),
        queuePos = 0,
        index = 0,
    )
}
