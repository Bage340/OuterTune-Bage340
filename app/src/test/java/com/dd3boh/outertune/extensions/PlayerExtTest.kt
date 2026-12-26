package com.dd3boh.outertune.extensions

import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerExtTest {
    @Test fun idleAndEndedStatesShowPlayEvenWithRetainedPlayIntent() {
        assertFalse(shouldShowPauseButton(Player.STATE_IDLE, true))
        assertFalse(shouldShowPauseButton(Player.STATE_ENDED, true))
    }

    @Test fun readyAndBufferingStatesReflectThePlayIntent() {
        for (state in listOf(Player.STATE_READY, Player.STATE_BUFFERING)) {
            assertTrue(shouldShowPauseButton(state, true))
            assertFalse(shouldShowPauseButton(state, false))
        }
    }

    @Test fun idlePlayerWithRetainedPlayIntentPreparesAndStartsOnOnePress() {
        val fixture = ButtonPlayer(Player.STATE_IDLE, true)
        fixture.player.togglePlayPause()
        assertEquals(listOf("prepare", "playWhenReady=true"), fixture.commands)
        assertTrue(fixture.playWhenReady)
    }

    @Test fun idlePausedPlayerPreparesAndStarts() {
        val fixture = ButtonPlayer(Player.STATE_IDLE, false)
        fixture.player.togglePlayPause()
        assertEquals(listOf("prepare", "playWhenReady=true"), fixture.commands)
        assertTrue(fixture.playWhenReady)
    }

    @Test fun readyPausedPlayerResumesWithoutPreparingAgain() {
        val fixture = ButtonPlayer(Player.STATE_READY, false)
        fixture.player.togglePlayPause()
        assertEquals(listOf("playWhenReady=true"), fixture.commands)
    }

    @Test fun readyPlayingPlayerPauses() {
        val fixture = ButtonPlayer(Player.STATE_READY, true)
        fixture.player.togglePlayPause()
        assertEquals(listOf("playWhenReady=false"), fixture.commands)
        assertFalse(fixture.playWhenReady)
    }

    @Test fun bufferingPlayIntentCanBePausedWithoutPreparingAgain() {
        val fixture = ButtonPlayer(Player.STATE_BUFFERING, true)
        fixture.player.togglePlayPause()
        assertEquals(listOf("playWhenReady=false"), fixture.commands)
    }

    @Test fun pausedBufferingCanResumeWithoutPreparingAgain() {
        val fixture = ButtonPlayer(Player.STATE_BUFFERING, false)
        fixture.player.togglePlayPause()
        assertEquals(listOf("playWhenReady=true"), fixture.commands)
    }

    @Test fun endedPlayerWithRetainedPlayIntentRestartsInsteadOfPausing() {
        val fixture = ButtonPlayer(Player.STATE_ENDED, true, currentIndex = 2, itemCount = 3)
        fixture.player.togglePlayPause()
        assertEquals(listOf("seekTo=2,0", "playWhenReady=true"), fixture.commands)
        assertTrue(fixture.playWhenReady)
    }

    @Test fun endedPausedPlayerSeeksBeforeStarting() {
        val fixture = ButtonPlayer(Player.STATE_ENDED, false)
        fixture.player.togglePlayPause()
        assertEquals(listOf("seekTo=0,0", "playWhenReady=true"), fixture.commands)
    }

    @Test fun replayKeepsTheSecondOccurrenceOfTheSameMediaId() {
        val timelineIds = listOf("a", "a", "b")
        val secondA = 1
        assertEquals(timelineIds[0], timelineIds[secondA])
        val fixture = ButtonPlayer(Player.STATE_ENDED, false, currentIndex = secondA, itemCount = timelineIds.size)
        fixture.player.togglePlayPause()
        assertEquals(listOf("seekTo=1,0", "playWhenReady=true"), fixture.commands)
    }

    @Test fun endedPlayerWithNoCurrentOccurrenceDoesNotSeekOrPlay() {
        for ((index, count) in listOf(0 to 0, 3 to 2, -1 to 5)) {
            val fixture = ButtonPlayer(Player.STATE_ENDED, false, currentIndex = index, itemCount = count)
            fixture.player.togglePlayPause()
            assertTrue(fixture.commands.isEmpty())
            assertFalse(fixture.playWhenReady)
        }
    }

    private class ButtonPlayer(
        private var playbackState: Int,
        var playWhenReady: Boolean,
        private val currentIndex: Int = 0,
        private val itemCount: Int = 1,
    ) {
        val commands = mutableListOf<String>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, arguments ->
            when (method.name) {
                "getPlaybackState" -> playbackState
                "getPlayWhenReady" -> playWhenReady
                "getCurrentMediaItemIndex" -> currentIndex
                "getMediaItemCount" -> itemCount
                "setPlayWhenReady" -> {
                    playWhenReady = arguments!![0] as Boolean
                    commands += "playWhenReady=$playWhenReady"
                    null
                }
                "prepare" -> {
                    commands += "prepare"
                    playbackState = Player.STATE_BUFFERING
                    null
                }
                "seekTo" -> {
                    commands += "seekTo=${arguments!![0]},${arguments[1]}"
                    null
                }
                else -> error("Unexpected player command: ${method.name}")
            }
        } as Player
    }
}
