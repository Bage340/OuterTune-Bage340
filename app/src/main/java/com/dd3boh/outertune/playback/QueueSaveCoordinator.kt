package com.dd3boh.outertune.playback

import androidx.media3.common.C
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal data class QueueSaveSnapshot(
    val queues: List<MultiQueueObject>,
    val members: Map<Long, List<MediaMetadata>>,
) {
    fun mergedWith(newer: QueueSaveSnapshot): QueueSaveSnapshot {
        val retained = newer.queues.mapTo(mutableSetOf()) { it.id }
        return QueueSaveSnapshot(newer.queues, (members + newer.members).filterKeys { it in retained })
    }

    suspend fun persist(database: MusicDatabase) = database.withTransferTransaction {
        queues.forEach { queue ->
            members[queue.id]?.let { songs ->
                if (songs.isEmpty()) deleteAllQueueSongs(queue.id)
                else saveQueue(queue.copy(queue = songs.toMutableList()))
            }
        }
        val active = queues.lastOrNull { it.isActive } ?: queues.lastOrNull()
        persistQueueSnapshot(this, true, queues, active?.lastSongPos ?: C.TIME_UNSET)
    }

    companion object {
        fun capture(
            queues: List<MultiQueueObject>,
            membersChanged: Set<Long>,
            currentPosition: Long? = null,
        ): QueueSaveSnapshot {
            val activeIndex = queues.indexOfLast { it.isActive }.takeIf { it >= 0 } ?: queues.lastIndex
            return QueueSaveSnapshot(
                queues.mapIndexed { index, queue ->
                    queue.copy(queue = mutableListOf(), index = index,
                        isActive = index == activeIndex,
                        lastSongPos = if (index == activeIndex)
                            currentPosition ?: queue.lastSongPos else queue.lastSongPos)
                },
                queues.filter { it.id in membersChanged }.associate { queue ->
                    queue.id to queue.queue.map { it.copy(artists = it.artists.toList(), genre = it.genre?.toList()) }
                },
            )
        }
    }
}

internal class QueueSaveCoordinator(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val write: suspend (QueueSaveSnapshot) -> Unit,
    private val onFailure: (Throwable) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()
    private var pending: QueueSaveSnapshot? = null
    private var worker: Job? = null
    private var failure: Throwable? = null
    private var closed = false
    private var revisionNumber = 0L

    val revision: Long get() = synchronized(lock) { revisionNumber }

    fun enqueue(
        queues: List<MultiQueueObject>,
        membersChanged: Set<Long> = emptySet(),
        currentPosition: Long? = null,
    ): Boolean {
        val snapshot = QueueSaveSnapshot.capture(queues, membersChanged, currentPosition)
        var starting: Job? = null
        val accepted = synchronized(lock) {
            if (closed) return@synchronized false
            revisionNumber++
            pending = pending?.mergedWith(snapshot) ?: snapshot
            failure = null
            if (worker == null) {
                starting = scope.launch(start = CoroutineStart.LAZY) { consume() }
                worker = starting
            }
            true
        }
        starting?.start()
        return accepted
    }

    private suspend fun consume() {
        while (true) {
            val snapshot = synchronized(lock) {
                pending?.also { pending = null } ?: run { worker = null; null }
            } ?: return
            try {
                write(snapshot)
            } catch (error: Throwable) {
                synchronized(lock) {
                    pending = pending?.let(snapshot::mergedWith) ?: snapshot
                    failure = error
                    worker = null
                }
                if (error is CancellationException) throw error
                onFailure(error)
                return
            }
        }
    }

    suspend fun flush(): Long {
        while (true) {
            val running = synchronized(lock) {
                failure?.let { throw it }
                worker ?: return revisionNumber
            }
            running.join()
        }
    }

    suspend fun close() {
        synchronized(lock) { closed = true }
        try { flush() } finally { scope.cancel() }
    }
}
