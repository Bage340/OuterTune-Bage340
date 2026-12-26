package com.dd3boh.outertune.playback

import android.util.SparseArray
import androidx.media3.common.FlagSet
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.analytics.AnalyticsListener.Events
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.IOException

/**
 * Stats processes a coalesced batch in flag order, not elapsed-time order. A newer
 * timeline can create a session before an older discontinuity finishes it, violating
 * PlaybackStatsTracker's nonnegative-duration invariant. Normalize only the analytics
 * clock for this listener. Never change player events, media positions or session IDs.
 */
internal class OrderedPlaybackStats(
    private val stats: AnalyticsListener,
    private val onExplicitExit: (Any?, Any?, Boolean) -> Unit = { _, _, _ -> },
    private val onAnalyticsRetimed: (Long, Long) -> Unit = { _, _ -> },
) : AnalyticsListener {
    private var lastTime = Long.MIN_VALUE

    // Java default callbacks are not forwarded by Kotlin interface delegation. Preserve
    // each callback consumed by PlaybackStatsListener, including the discontinuity reason.
    override fun onPositionDiscontinuity(
        eventTime: EventTime, oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int,
    ) {
        onExplicitExit(oldPosition.windowUid, newPosition.windowUid, reason == Player.DISCONTINUITY_REASON_SEEK)
        stats.onPositionDiscontinuity(eventTime, oldPosition, newPosition, reason)
    }

    override fun onDroppedVideoFrames(eventTime: EventTime, droppedFrames: Int, elapsedMs: Long) =
        stats.onDroppedVideoFrames(eventTime, droppedFrames, elapsedMs)

    override fun onLoadError(
        eventTime: EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData,
        error: IOException, wasCanceled: Boolean,
    ) = stats.onLoadError(eventTime, loadEventInfo, mediaLoadData, error, wasCanceled)

    override fun onDrmSessionManagerError(eventTime: EventTime, error: Exception) =
        stats.onDrmSessionManagerError(eventTime, error)

    override fun onBandwidthEstimate(
        eventTime: EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long,
    ) = stats.onBandwidthEstimate(eventTime, totalLoadTimeMs, totalBytesLoaded, bitrateEstimate)

    override fun onDownstreamFormatChanged(eventTime: EventTime, mediaLoadData: MediaLoadData) =
        stats.onDownstreamFormatChanged(eventTime, mediaLoadData)

    override fun onVideoSizeChanged(eventTime: EventTime, videoSize: VideoSize) =
        stats.onVideoSizeChanged(eventTime, videoSize)

    override fun onEvents(player: Player, events: Events) {
        var reordered = false
        var latest = lastTime
        for (i in 0 until events.size()) {
            val time = events.getEventTime(events[i]).realtimeMs
            if (time < latest) reordered = true else latest = time
        }
        if (!reordered) {
            lastTime = latest
            stats.onEvents(player, events)
            return
        }
        val flags = FlagSet.Builder()
        val times = SparseArray<EventTime>(events.size())
        for (i in 0 until events.size()) {
            val flag = events[i]
            val event = events.getEventTime(flag)
            flags.add(flag)
            lastTime = maxOf(lastTime, event.realtimeMs)
            times.put(flag, if (event.realtimeMs == lastTime) event else with(event) {
                onAnalyticsRetimed(realtimeMs, lastTime)
                EventTime(
                    lastTime, timeline, windowIndex, mediaPeriodId, eventPlaybackPositionMs,
                    currentTimeline, currentWindowIndex, currentMediaPeriodId, currentPlaybackPositionMs,
                    totalBufferedDurationMs,
                )
            })
        }
        stats.onEvents(player, Events(flags.build(), times))
    }
}
