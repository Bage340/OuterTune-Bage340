package com.dd3boh.outertune.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.models.MediaMetadata

internal class ListeningStartObserver(private val onStarted: (MediaMetadata) -> Unit) : Player.Listener {
    private data class Occurrence(val windowUid: Any, val mediaId: String, val repeatGeneration: Long)

    private val window = Timeline.Window()
    private var lastStarted: Occurrence? = null
    private var repeatGeneration = 0L

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) repeatGeneration++
    }

    override fun onEvents(player: Player, events: Player.Events) {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) {
            lastStarted = null
            repeatGeneration = 0
            return
        }
        if (!player.isPlaying) return
        val metadata = player.currentMetadata ?: return
        val index = player.currentMediaItemIndex
        if (index !in 0 until timeline.windowCount) return
        val occurrence = Occurrence(timeline.getWindow(index, window).uid, metadata.id, repeatGeneration)
        if (occurrence == lastStarted) return
        lastStarted = occurrence
        onStarted(metadata)
    }
}
