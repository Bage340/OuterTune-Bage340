package com.dd3boh.outertune.playback

import android.app.Application
import android.util.SparseArray
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.FlagSet
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EVENT_POSITION_DISCONTINUITY
import androidx.media3.exoplayer.analytics.AnalyticsListener.EVENT_TIMELINE_CHANGED
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.analytics.AnalyticsListener.Events
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class OrderedPlaybackStatsTest {
    @Test fun regressionsAcrossBatchesPreservePositionsAndForwardDefaultInterfaceCallbacks() {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        try {
            val received = mutableListOf<EventTime>()
            var dropped = 0
            val retimed = mutableListOf<Pair<Long, Long>>()
            val adapter = OrderedPlaybackStats(object : AnalyticsListener {
                override fun onDroppedVideoFrames(eventTime: EventTime, droppedFrames: Int, elapsedMs: Long) {
                    dropped += droppedFrames
                }

                override fun onEvents(player: Player, events: Events) {
                    received.add(events.getEventTime(EVENT_TIMELINE_CHANGED))
                }
            }, onAnalyticsRetimed = { raw, ordered -> retimed.add(raw to ordered) })
            for (at in listOf(100L, 77L, 140L)) {
                val event = EventTime(at, Timeline.EMPTY, 0, null, at, Timeline.EMPTY, 0, null, at, 0)
                val flags = FlagSet.Builder().add(EVENT_TIMELINE_CHANGED).build()
                val times = SparseArray<EventTime>().apply { put(EVENT_TIMELINE_CHANGED, event) }
                adapter.onDroppedVideoFrames(event, 2, 1)
                adapter.onEvents(player, Events(flags, times))
            }
            assertEquals(6, dropped)
            assertEquals(listOf(77L to 100L), retimed)
            assertEquals(listOf(100L, 100L, 140L), received.map { it.realtimeMs })
            assertEquals(listOf(100L, 77L, 140L), received.map { it.currentPlaybackPositionMs })
        } finally {
            player.release()
        }
    }

    @Test fun delayedDiscontinuityCannotFinishANewerStatsSessionInThePast() {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        try {
            player.setMediaItems(listOf("a", "b").map { MediaItem.fromUri("file:///fixture/$it") })
            fun event(time: Long, index: Int) = EventTime(
                time, player.currentTimeline, index, null, 83,
                player.currentTimeline, index, null, 83, 0,
            )
            fun emit(stats: AnalyticsListener) {
                val flags = FlagSet.Builder().add(EVENT_TIMELINE_CHANGED).add(EVENT_POSITION_DISCONTINUITY).build()
                val times = SparseArray<EventTime>()
                times.put(EVENT_TIMELINE_CHANGED, event(205, 0))
                times.put(EVENT_POSITION_DISCONTINUITY, event(194, 1))
                stats.onEvents(player, Events(flags, times))
            }
            val failure = assertThrows(IllegalArgumentException::class.java) {
                emit(PlaybackStatsListener(false, null))
            }
            assertTrue(failure.stackTrace.any { it.methodName == "updatePlaybackState" })
            val finished = mutableListOf<Int>()
            emit(OrderedPlaybackStats(PlaybackStatsListener(false) { start, _ -> finished.add(start.windowIndex) }))
            assertEquals(listOf(0), finished)
            assertEquals(0, player.currentMediaItemIndex)
            assertEquals(Player.STATE_IDLE, player.playbackState)
        } finally {
            player.release()
        }
    }
}
