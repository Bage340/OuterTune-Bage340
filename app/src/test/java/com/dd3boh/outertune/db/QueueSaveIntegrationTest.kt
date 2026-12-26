package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.playback.QueueSaveCoordinator
import com.dd3boh.outertune.playback.QueueSaveSnapshot
import com.dd3boh.outertune.playback.QueueInitializationCoordinator
import com.dd3boh.outertune.playback.QueueRestoreSnapshot
import com.dd3boh.outertune.playback.QueueBoard
import com.dd3boh.outertune.playback.queueResumePositionMs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueSaveIntegrationTest {
    @Test
    fun copiedQueuesAndRepeatedMetadataKeepIndependentPermutationsAfterReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "queue-metadata-ownership.db"
        var database = InternalDatabase.newTestInstance(context,name)
        try {
            val player = ExoPlayer.Builder(context).build()
            try {
                val writer = QueueSaveCoordinator(write = { it.persist(database) },onFailure = { throw AssertionError(it) })
                try {
                    val board = QueueBoard(playback = { player },maxQueues = 19,
                        persist = { queues,members -> writer.enqueue(queues,members) })
                    val repeated = MediaMetadata("repeat","Repeated",emptyList(),300,genre = null)
                    val other = repeated.copy(id = "other",title = "Other")
                    val source = board.addQueue("Source",listOf(repeated,other,repeated))!!
                    source.shuffled = true
                    source.queuePos = 2
                    source.lastSongPos = 4321
                    source.queue.forEachIndexed { index,song -> song.shuffleIndex = listOf(2,0,1)[index] }
                    board.setCurrQueue(source)
                    writer.enqueue(board.getAllQueues(),setOf(source.id))
                    val copy = board.addQueue("Copy",source.getCurrentQueueShuffled())!!
                    copy.shuffled = true
                    board.setCurrQueue(copy)
                    board.addSongsToQueue(copy,0,listOf(copy.queue.first()))
                    val copyIds = copy.queue.map { it.id }
                    val copyOrder = copy.queue.map { it.shuffleIndex }
                    val copyPosition = copy.queuePos
                    writer.flush()
                    writer.close()
                    withContext(Dispatchers.IO) { database.close() }
                    database = InternalDatabase.newTestInstance(context,name)
                    val restored = withContext(Dispatchers.IO) { database.readQueue().associateBy { it.title } }
                    assertEquals(setOf("Source","Copy"),restored.keys)
                    val restoredSource = restored.getValue("Source")
                    assertEquals(listOf("repeat","other","repeat"),restoredSource.queue.map { it.id })
                    assertEquals(listOf(2,0,1),restoredSource.queue.map { it.shuffleIndex })
                    assertEquals(2,restoredSource.queuePos)
                    assertEquals(4321L,restoredSource.lastSongPos)
                    assertTrue(restoredSource.shuffled)
                    val restoredCopy = restored.getValue("Copy")
                    assertEquals(copyIds,restoredCopy.queue.map { it.id })
                    assertEquals(copyOrder,restoredCopy.queue.map { it.shuffleIndex })
                    assertEquals((0..3).toList(),restoredCopy.queue.map { it.shuffleIndex }.sorted())
                    assertEquals(copyPosition,restoredCopy.queuePos)
                    assertTrue(restoredCopy.shuffled)
                } finally { writer.close() }
            } finally { player.release() }
        } finally {
            withContext(Dispatchers.IO) { database.close(); context.deleteDatabase(name) }
        }
    }

    @Test
    fun pausedRepeatedOccurrenceAndPositionSurviveRoomCloseReopen() = runBlocking {
        for (shuffled in listOf(false, true)) {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val name = "queue-position-$shuffled.db"
            var database = InternalDatabase.newTestInstance(context, name)
            val player = ExoPlayer.Builder(context).build()
            val original = queue().copy(shuffled = shuffled, lastSongPos = 9000,
                queue = queue().queue.mapIndexed { index, song ->
                    song.copy(duration = 300, shuffleIndex = listOf(2, 0, 1)[index])
                }.toMutableList())
            val writer = QueueSaveCoordinator(write = { it.persist(database) }, onFailure = { throw AssertionError(it) })
            val board = QueueBoard(playback = { player }, queues = mutableListOf(original), maxQueues = 19,
                persist = { queues, members -> writer.enqueue(queues, members) })
            try {
                writer.enqueue(listOf(original), setOf(original.id))
                board.setCurrQueue(original)
                val revision = writer.flush()
                player.seekTo(if (shuffled) 1 else 2, 1250)
                board.syncCurrentPosition()
                assertEquals(revision + 1, writer.flush())
                board.syncCurrentPosition()
                assertEquals(revision + 1, writer.flush())
                writer.close()
                withContext(Dispatchers.IO) { database.close() }
                database = InternalDatabase.newTestInstance(context, name)
                val restored = withContext(Dispatchers.IO) { database.readQueue().single() }
                assertEquals(2, restored.queuePos)
                assertEquals(1250L, restored.lastSongPos)
                assertEquals(shuffled, restored.shuffled)
                assertEquals(listOf("repeat", "middle", "repeat"), restored.queue.map { it.id })
                assertEquals(listOf(2, 0, 1), restored.queue.map { it.shuffleIndex })
                assertEquals(if (shuffled) 1 else 2, restored.getQueuePosShuffled())
                val endedPlayer = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
                    when (method.name) {
                        "getPlaybackState" -> Player.STATE_ENDED
                        "getCurrentPosition" -> 300060L
                        else -> error("Unexpected final snapshot operation: ${method.name}")
                    }
                } as Player
                withContext(Dispatchers.IO) {
                    QueueSaveSnapshot.capture(listOf(restored), emptySet(),
                        currentPosition = endedPlayer.queueResumePositionMs()).persist(database)
                    database.close()
                }
                database = InternalDatabase.newTestInstance(context, name)
                val endedRestored = withContext(Dispatchers.IO) { database.readQueue().single() }
                assertEquals(2, endedRestored.queuePos)
                assertEquals(0L, endedRestored.lastSongPos)
                assertEquals(shuffled, endedRestored.shuffled)
                assertEquals(listOf(2, 0, 1), endedRestored.queue.map { it.shuffleIndex })
            } finally {
                writer.close()
                player.release()
                withContext(Dispatchers.IO) { database.close(); context.deleteDatabase(name) }
            }
        }
    }

    @Test
    fun retirementDrainsAcceptedWriteAndRejectsLateCallbacksAcrossRoomReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "queue-retirement-drain.db"
        var database = InternalDatabase.newTestInstance(context, name)
        val original = queue().copy(shuffled = true, queuePos = 2)
        withContext(Dispatchers.IO) { database.saveQueue(original) }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val writer = QueueSaveCoordinator(write = { snapshot ->
            started.complete(Unit)
            release.await()
            snapshot.persist(database)
        }, onFailure = { throw AssertionError(it) })
        val board = QueueBoard(playback = { error("Retired callbacks must not read Player") },
            queues = mutableListOf(original), maxQueues = 19,
            persist = { queues, members -> writer.enqueue(queues, members) })
        try {
            board.renameQueue(original, "Accepted before retirement")
            started.await()
            val revision = writer.revision
            board.retire()
            board.renameQueue(original, "Late callback")
            board.unShuffleCurrent()
            board.setCurrQueuePosIndex(0)
            assertEquals(revision, writer.revision)
            val closing = async { writer.close() }
            kotlinx.coroutines.yield()
            assertFalse(closing.isCompleted)
            release.complete(Unit)
            closing.await()
            withContext(Dispatchers.IO) { database.close() }
            database = InternalDatabase.newTestInstance(context, name)
            val restored = withContext(Dispatchers.IO) { database.readQueue().single() }
            assertEquals("Accepted before retirement", restored.title)
            assertTrue(restored.shuffled)
            assertEquals(2, restored.queuePos)
            assertEquals(original.queue.map { it.id }, restored.queue.map { it.id })
            assertEquals(original.queue.map { it.shuffleIndex }, restored.queue.map { it.shuffleIndex })
        } finally {
            release.complete(Unit)
            writer.close()
            withContext(Dispatchers.IO) { database.close(); context.deleteDatabase(name) }
        }
    }

    @Test
    fun realPlayerExtensionAndCallbacksPersistOneFinalStateAcrossRoomReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "queue-player-extension.db"
        var database = InternalDatabase.newTestInstance(context, name)
        val player = ExoPlayer.Builder(context).build()
        val writer = QueueSaveCoordinator(write = { it.persist(database) }, onFailure = { throw AssertionError(it) })
        val original = queue()
        val board = QueueBoard(playback = { player }, queues = mutableListOf(original), maxQueues = 19,
            persist = { queues, members -> writer.enqueue(queues, members) })
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                board.setCurrQueuePosIndex(player.currentMediaItemIndex)
            }
        })
        try {
            writer.enqueue(listOf(original), setOf(original.id))
            val before = writer.flush()
            val updated = board.addQueue(original.title,
                listOf(MediaMetadata("appended", "Appended", emptyList(), 1, genre = null)),
                forceInsert = true, delta = false, shuffled = true)!!
            assertEquals(before + 1, writer.flush())
            assertEquals(4, player.mediaItemCount)
            withContext(Dispatchers.IO) { database.close() }
            database = InternalDatabase.newTestInstance(context, name)
            val restored = database.readQueue().single()
            assertEquals("Queue 42 +\u200B", restored.title)
            assertTrue(restored.shuffled)
            assertEquals(updated.queuePos, restored.queuePos)
            assertEquals(listOf("repeat", "middle", "repeat", "appended"), restored.queue.map { it.id })
            assertEquals(updated.queue.map { it.shuffleIndex }, restored.queue.map { it.shuffleIndex })
        } finally {
            player.release()
            writer.close()
            withContext(Dispatchers.IO) { database.close(); context.deleteDatabase(name) }
        }
    }

    @Test
    fun renameDuringInitializationRejectsTheOldRoomTitleWithoutRewritingMaps() = roundTrip { database ->
        val queue = queue().copy(shuffled = true, queuePos = 2)
        database.saveQueue(queue)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER forbid_rename_maps_insert BEFORE INSERT ON queue_song_map BEGIN SELECT RAISE(ABORT, 'rename must not insert maps'); END"
        )
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER forbid_rename_maps_delete BEFORE DELETE ON queue_song_map BEGIN SELECT RAISE(ABORT, 'rename must not delete maps'); END"
        )
        val writer = QueueSaveCoordinator(write = { it.persist(database) }, onFailure = { throw AssertionError(it) })
        val board = QueueBoard(playback = { error("No player needed for rename") },
            queues = mutableListOf(queue), maxQueues = 19,
            persist = { queues, members -> writer.enqueue(queues, members) })
        var reads = 0
        var committed: QueueRestoreSnapshot? = null
        try {
            assertTrue(QueueInitializationCoordinator().initialize(
                shouldLoad = { true }, isActive = { true }, flush = writer::flush,
                load = {
                    val loaded = QueueRestoreSnapshot(database.readQueue(), 19)
                    if (reads++ == 0) board.renameQueue(queue, "New title during read")
                    loaded
                },
                commit = { revision, loaded ->
                    if (revision == writer.revision) { committed = loaded; true } else false
                },
            ))
            assertEquals(2, reads)
            val restored = committed!!.queues.single()
            assertEquals("New title during read", restored.title)
            assertTrue(restored.shuffled)
            assertEquals(2, restored.queuePos)
            assertEquals(listOf("repeat", "middle", "repeat"), restored.queue.map { it.id })
        } finally {
            writer.close()
        }
    }

    @Test
    fun initializationWaitsForAcceptedWriterBeforeReadingRoom() = roundTrip { database -> coroutineScope {
        val queue = queue()
        database.saveQueue(queue)
        queue.shuffled = true
        queue.queue.forEachIndexed { index, song -> song.shuffleIndex = listOf(2, 0, 1)[index] }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val flushing = CompletableDeferred<Unit>()
        val writer = QueueSaveCoordinator(write = {
            started.complete(Unit)
            release.await()
            it.persist(database)
        }, onFailure = { throw AssertionError(it) })
        try {
            writer.enqueue(listOf(queue), setOf(queue.id))
            withTimeout(5_000) { started.await() }
            var reads = 0
            var restored: QueueRestoreSnapshot? = null
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                QueueInitializationCoordinator().initialize(
                    shouldLoad = { true }, isActive = { true },
                    flush = { flushing.complete(Unit); writer.flush() },
                    load = { reads++; QueueRestoreSnapshot(database.readQueue(), 19) },
                    commit = { revision, snapshot ->
                        if (revision == writer.revision) { restored = snapshot; true } else false
                    },
                )
            }
            flushing.await()
            assertEquals(0, reads)
            assertFalse(pending.isCompleted)
            release.complete(Unit)
            assertTrue(withTimeout(5_000) { pending.await() })
            assertEquals(1, reads)
            val loaded = restored!!.queues.single()
            assertTrue(loaded.shuffled)
            assertEquals(listOf("repeat", "middle", "repeat"), loaded.queue.map { it.id })
            assertEquals(listOf(2, 0, 1), loaded.queue.map { it.shuffleIndex })
        } finally {
            release.complete(Unit)
            writer.close()
        }
    } }

    @Test
    fun explicitRemovalOfLastMemberCannotRestoreTheOldTrack() = roundTrip { database ->
        val queue = queue()
        database.saveQueue(queue)
        queue.queue.clear()
        queue.queuePos = -1
        QueueSaveSnapshot.capture(listOf(queue), setOf(queue.id)).persist(database)
        assertTrue(database.getQueueSongs(queue.id).first().isEmpty())
        assertTrue(database.readQueue().isEmpty())
    }

    @Test
    fun queueMutationDuringSqlCannotMixCapturedModeAndNewPermutation() = runBlocking(Dispatchers.IO) {
        val captured = CountDownLatch(1)
        val release = CountDownLatch(1)
        val armed = AtomicBoolean(true)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .setQueryCallback({ sql, _ ->
                if (sql.startsWith("INSERT OR REPLACE INTO `queue`") && armed.compareAndSet(true, false)) {
                    captured.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
            }, Runnable::run).build())
        val errors = mutableListOf<Throwable>()
        val owner = QueueSaveCoordinator(write = { it.persist(database) }, onFailure = errors::add)
        try {
            val queue = queue()
            owner.enqueue(listOf(queue), setOf(queue.id))
            assertTrue(captured.await(5, TimeUnit.SECONDS))
            queue.shuffled = true
            queue.queuePos = 2
            queue.queue.forEachIndexed { index, song -> song.shuffleIndex = listOf(2, 0, 1)[index] }
            release.countDown()
            owner.flush()
            val restored = database.readQueue().single()
            assertTrue(errors.isEmpty())
            assertFalse(restored.shuffled)
            assertEquals(0, restored.queuePos)
            assertEquals(listOf(0, 1, 2), restored.queue.map { it.shuffleIndex })
        } finally {
            release.countDown()
            owner.close()
            database.close()
        }
    }

    @Test
    fun blockedOldWriteThenNewShuffleAndDrainSurviveRealRoomReopen() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "ordered-queue-save.db"
        var database = InternalDatabase.newTestInstance(context, name)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var writes = 0
        val errors = mutableListOf<Throwable>()
        val owner = QueueSaveCoordinator(write = {
            if (writes++ == 0) { started.complete(Unit); release.await() }
            it.persist(database)
        }, onFailure = errors::add)
        try {
            val queue = queue()
            owner.enqueue(listOf(queue), setOf(queue.id))
            withTimeout(5_000) { started.await() }
            queue.shuffled = true
            queue.queuePos = 2
            queue.queue.forEachIndexed { index, song -> song.shuffleIndex = listOf(2, 0, 1)[index] }
            owner.enqueue(listOf(queue), setOf(queue.id))
            owner.enqueue(listOf(queue), currentPosition = 45_678)
            release.complete(Unit)
            owner.close()
            database.close()
            database = InternalDatabase.newTestInstance(context, name)
            val restored = database.readQueue().single()
            assertTrue(errors.isEmpty())
            assertTrue(restored.shuffled)
            assertEquals(2, restored.queuePos)
            assertEquals(45_678L, restored.lastSongPos)
            assertEquals(listOf("repeat", "middle", "repeat"), restored.queue.map { it.id })
            assertEquals(listOf(2, 0, 1), restored.queue.map { it.shuffleIndex })
            assertEquals(listOf("middle", "repeat", "repeat"), restored.getCurrentQueueShuffled().map { it.id })
        } finally {
            release.complete(Unit)
            owner.close()
            database.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun metadataOnlyPositionAndOrderUpdatesDoNotRewriteSongMaps() = roundTrip { database ->
        val queues = listOf(queue(), queue(43))
        val owner = QueueSaveCoordinator(write = { it.persist(database) }, onFailure = { throw AssertionError(it) })
        try {
            owner.enqueue(queues, queues.mapTo(mutableSetOf()) { it.id })
            owner.flush()
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER forbid_queue_maps_insert BEFORE INSERT ON queue_song_map BEGIN SELECT RAISE(ABORT, 'maps must not change'); END"
            )
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER forbid_queue_maps_delete BEFORE DELETE ON queue_song_map BEGIN SELECT RAISE(ABORT, 'maps must not change'); END"
            )
            queues.first().queuePos = 2
            owner.enqueue(queues.reversed(), currentPosition = 123_456)
            owner.flush()
            val restored = database.readQueue()
            assertEquals(listOf(43L, 42L), restored.map { it.id })
            assertEquals(2, restored.last().queuePos)
            assertEquals(123_456L, restored.last().lastSongPos)
            assertEquals(3, restored.last().queue.size)
        } finally {
            owner.close()
        }
    }

    @Test
    fun failedCombinedWriteRollsBackBeforeRetryAndDoesNotLosePendingMembers() = roundTrip { database ->
        val original = queue()
        database.saveQueue(original)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_queue_update BEFORE UPDATE ON queue BEGIN SELECT RAISE(ABORT, 'owned rollback'); END"
        )
        val errors = mutableListOf<Throwable>()
        val owner = QueueSaveCoordinator(write = { it.persist(database) }, onFailure = errors::add)
        try {
            val replacement = queue().copy(title = "New title", shuffled = true, queuePos = 2)
            replacement.queue[0].shuffleIndex = 2
            replacement.queue[2].shuffleIndex = 0
            owner.enqueue(listOf(replacement), setOf(replacement.id))
            assertTrue(runCatching { owner.flush() }.isFailure)
            assertEquals(1, errors.size)
            val rolledBack = database.readQueue().single()
            assertFalse(rolledBack.shuffled)
            assertEquals(original.title, rolledBack.title)
            assertEquals(listOf(0, 1, 2), rolledBack.queue.map { it.shuffleIndex })
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_queue_update")
            owner.enqueue(listOf(replacement), currentPosition = 999)
            owner.flush()
            val retried = database.readQueue().single()
            assertTrue(retried.shuffled)
            assertEquals(listOf(2, 1, 0), retried.queue.map { it.shuffleIndex })
        } finally {
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS reject_queue_update")
            owner.close()
        }
    }

    @Test
    fun laterAuthoritativeRemovalCannotResurrectAnOlderPendingQueue() = roundTrip { database ->
        val first = queue()
        val second = queue(43)
        val old = QueueSaveSnapshot.capture(listOf(first, second), setOf(first.id, second.id))
        val latest = old.mergedWith(QueueSaveSnapshot.capture(listOf(second), emptySet()))
        latest.persist(database)
        assertEquals(listOf(43L), database.readQueue().map { it.id })
        QueueSaveSnapshot.capture(emptyList(), emptySet()).persist(database)
        assertTrue(database.readQueue().isEmpty())
    }

    private fun roundTrip(check: suspend (MusicDatabase) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "ordered-queue-fixture.db"
        val database = InternalDatabase.newTestInstance(context, name)
        try { check(database) } finally { database.close(); context.deleteDatabase(name) }
    }

    private fun queue(id: Long = 42) = MultiQueueObject(
        id = id, title = "Queue $id", index = 0, queuePos = 0,
        queue = listOf("repeat", "middle", "repeat").mapIndexed { index, song ->
            MediaMetadata(song, song, emptyList(), 1, genre = null, shuffleIndex = index)
        }.toMutableList(),
    )
}
