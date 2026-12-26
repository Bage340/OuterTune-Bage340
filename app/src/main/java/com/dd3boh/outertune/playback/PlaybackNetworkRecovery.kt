package com.dd3boh.outertune.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline

internal fun Player.networkRecoveryWindowUid(): Any? {
    val timeline = currentTimeline
    val index = currentMediaItemIndex
    return if (index in 0 until timeline.windowCount) timeline.getWindow(index, Timeline.Window()).uid else null
}

/**
 * Main-thread playback intent for a single queue occurrence. A transport error alone isn't
 * evidence that Android is offline, and a later network callback doesn't grant play intent.
 */
internal class PlaybackNetworkRecovery {
    private var waitingWindow: Any? = null

    fun defer(
        failure: MediaSourceFailure?,
        connected: Boolean,
        window: Any?,
        playWhenReady: Boolean,
    ): Boolean {
        waitingWindow = window.takeIf {
            playWhenReady && !connected &&
                (failure == MediaSourceFailure.CONNECTION || failure == MediaSourceFailure.TIMEOUT)
        }
        return waitingWindow != null
    }

    /** Consume once; the caller may prepare, but must not call play or seek. */
    fun reconnected(window: Any?, playWhenReady: Boolean, idle: Boolean): Boolean {
        val expected = waitingWindow
        clear()
        return expected != null && window == expected && playWhenReady && idle
    }

    fun clear() {
        waitingWindow = null
    }
}
