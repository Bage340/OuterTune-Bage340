package com.dd3boh.outertune.playback

import com.dd3boh.outertune.models.MultiQueueObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

internal data class QueueRestoreSnapshot(
    val queues: List<MultiQueueObject>,
    val maxQueues: Int,
)

internal class QueueInitializationCoordinator {
    private val mutex = Mutex()

    suspend fun initialize(
        shouldLoad: () -> Boolean,
        isActive: () -> Boolean,
        flush: suspend () -> Long,
        load: suspend () -> QueueRestoreSnapshot,
        commit: suspend (Long, QueueRestoreSnapshot) -> Boolean,
    ): Boolean = mutex.withLock {
        currentCoroutineContext().ensureActive()
        if (!isActive()) return@withLock false
        if (!shouldLoad()) return@withLock true
        while (isActive()) {
            val revision = flush()
            val snapshot = load()
            currentCoroutineContext().ensureActive()
            if (!isActive()) return@withLock false
            if (commit(revision, snapshot)) return@withLock true
            yield()
        }
        false
    }
}
