package com.dd3boh.outertune.ui.component

import com.dd3boh.outertune.models.MediaMetadata

/** Optional for the verified Downloads view; regular playlists keep their existing behavior. */
fun interface OfflineQueueGate {
    fun withReady(items: List<MediaMetadata>, action: (List<MediaMetadata>) -> Unit)
}

internal fun OfflineQueueGate?.withReadyOrOriginal(
    items: List<MediaMetadata>,
    action: (List<MediaMetadata>) -> Unit,
) {
    if (this == null) action(items) else withReady(items, action)
}
