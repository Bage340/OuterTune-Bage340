package com.dd3boh.outertune.playback

import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlaybackStats
import com.dd3boh.outertune.extensions.metadata
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@UnstableApi
internal fun playbackStatsWindow(eventTime: AnalyticsListener.EventTime): Timeline.Window? =
    if (eventTime.windowIndex in 0 until eventTime.timeline.windowCount) {
        eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window())
    } else null

/** Translate the real measured occurrence, never player progress or total track length. */
@UnstableApi
internal fun measuredListeningFromPlaybackStats(
    eventTime: AnalyticsListener.EventTime,
    stats: PlaybackStats,
    window: Timeline.Window,
    occurrence: ActiveListeningPrefixes.Occurrence?,
    explicitExit: Boolean,
    endedAt: Long,
    generationFallback: () -> Long,
): CompletedListening = CompletedListening(
    songId = window.mediaItem.mediaId,
    measuredMs = stats.totalPlayTimeMs,
    durationMs = window.mediaItem.metadata?.duration?.toLong()?.times(1000L),
    explicitlyLeft = explicitExit,
    endedAtEpochMs = endedAt,
    localEnd = LocalDateTime.ofInstant(Instant.ofEpochMilli(endedAt), ZoneId.systemDefault()),
    historyGeneration = occurrence?.ticket?.historyGeneration ?: generationFallback(),
    // PlaybackStatsListener reports the occurrence start, not the terminal EventTime.
    occurrenceStartedElapsedMs = occurrence?.let { minOf(it.activatedElapsedMs, eventTime.realtimeMs) }
        ?: eventTime.realtimeMs,
)
