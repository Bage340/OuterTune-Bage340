package com.dd3boh.outertune.playback

import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.models.MultiQueueObject

internal fun persistQueueSnapshot(
    database: MusicDatabase,
    initialized: Boolean,
    queues: List<MultiQueueObject>,
    currentPosition: Long,
) {
    // Before initialization, an empty board is not an authoritative queue snapshot.
    if (!initialized) return
    (queues.lastOrNull { it.isActive } ?: queues.lastOrNull())?.let { it.lastSongPos = currentPosition }
    database.updateAllQueues(queues)
}
