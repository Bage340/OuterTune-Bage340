package com.dd3boh.outertune.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MultiQueueObject
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withTimeout

internal fun playbackResumptionFuture(
    scope: CoroutineScope,
    initialized: StateFlow<Boolean>,
    player: Player,
    currentQueue: () -> MultiQueueObject?,
): ListenableFuture<MediaItemsWithStartPosition> = scope.future(Dispatchers.Main.immediate) {
    withTimeout(15_000) { initialized.first { it } }
    playbackResumptionItems(player, currentQueue())
}

internal fun playbackResumptionItems(player: Player, queue: MultiQueueObject?): MediaItemsWithStartPosition {
    if (player.currentMediaItem != null) {
        return MediaItemsWithStartPosition(
            (0 until player.mediaItemCount).map(player::getMediaItemAt),
            player.currentMediaItemIndex,
            player.currentPosition,
        )
    }
    if (queue?.getCurrentSong() == null) {
        return MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
    }
    val items = queue.getCurrentQueueShuffled().map { it.toMediaItem() }
    val startIndex = queue.getQueuePosShuffled()
    if (player.shuffleModeEnabled != queue.shuffled) player.shuffleModeEnabled = queue.shuffled
    return MediaItemsWithStartPosition(items, startIndex, queue.lastSongPos)
}

internal fun metadataResumptionItem(queue: MultiQueueObject?): MediaItemsWithStartPosition {
    val current = queue?.getCurrentSong()
        ?: return MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
    return MediaItemsWithStartPosition(listOf(current.toMediaItem()), 0, queue.lastSongPos)
}
