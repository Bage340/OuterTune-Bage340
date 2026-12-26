package com.dd3boh.outertune.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.dd3boh.outertune.models.MediaMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ListeningStartObserverTest {
    private val metadata = MediaMetadata("owned", "Owned listening", emptyList(), 120, genre = null)
    private val started = mutableListOf<MediaMetadata>()
    private val reasons = mutableListOf<Int>()
    private lateinit var player: OwnedPlayer

    @Before
    fun setUp() {
        player = OwnedPlayer()
        assertEquals(Player.STATE_IDLE, player.playbackState)
        player.addListener(ListeningStartObserver { started.add(it) })
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                reasons.add(reason)
            }
        })
    }

    @After
    fun tearDown() {
        if (::player.isInitialized) player.release()
    }

    @Test
    fun pausedAndBufferingDoNotStartLyricsUntilPlaybackReallyStarts() {
        val entries = listOf(Entry("first", metadata))
        player.publish(entries)
        player.publish(entries, playWhenReady = true, playbackState = Player.STATE_BUFFERING)
        assertTrue(started.isEmpty())
        player.publish(entries, playWhenReady = true)
        assertEquals(listOf(metadata), started)
    }

    @Test
    fun pauseResumeAndTransientFocusReturnDoNotRepeatTheAttempt() {
        val entries = listOf(Entry("first", metadata))
        player.publish(entries, playWhenReady = true)
        player.publish(entries)
        player.publish(entries, playWhenReady = true)
        player.publish(entries, playWhenReady = true,
            suppression = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
        player.publish(entries, playWhenReady = true)
        assertEquals(listOf(metadata), started)
    }

    @Test
    fun duplicateMediaIdsInDifferentOccurrencesEachStartOnce() {
        val entries = listOf(Entry("first", metadata), Entry("second", metadata))
        player.publish(entries, playWhenReady = true)
        player.publish(entries, index = 1, playWhenReady = true)
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals("second", player.currentTimeline.getWindow(1, Timeline.Window()).uid)
        assertEquals("reasons=$reasons starts=${started.map { it.id }}", listOf(metadata, metadata), started)
    }

    @Test
    fun actualRepeatTransitionOfTheSameWindowStartsANewAttempt() {
        val entries = listOf(Entry("first", metadata))
        player.publish(entries, playWhenReady = true, positionMs = 60_000)
        player.publish(entries, playWhenReady = true, positionMs = 0,
            discontinuity = Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        assertTrue(reasons.contains(Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT))
        assertEquals("reasons=$reasons starts=${started.map { it.id }}", listOf(metadata, metadata), started)
    }

    @Test
    fun reorderingTheSameWindowDoesNotCreateAnotherOccurrence() {
        val first = Entry("first", metadata)
        val second = Entry("second", metadata.copy(id = "next"))
        player.publish(listOf(first, second), playWhenReady = true)
        player.publish(listOf(second, first), index = 1, playWhenReady = true)
        assertEquals("reasons=$reasons starts=${started.map { it.title }}", listOf(metadata), started)
    }

    @Test
    fun onlyTheLatestPausedSelectionStartsWhenPlaybackBegins() {
        val next = metadata.copy(id = "next")
        val entries = listOf(Entry("first", metadata), Entry("second", next))
        player.publish(entries)
        player.publish(entries, index = 1)
        assertTrue(started.isEmpty())
        player.publish(entries, index = 1, playWhenReady = true)
        assertEquals(listOf(next), started)
    }

    @Test
    fun missingRichMetadataDoesNotConsumeTheListeningAttempt() {
        player.publish(listOf(Entry("first", null)), playWhenReady = true)
        assertTrue(started.isEmpty())
        player.publish(listOf(Entry("first", metadata)), playWhenReady = true)
        assertEquals(listOf(metadata), started)
    }

    @Test
    fun clearingThePlaylistAllowsANewSessionEvenWithAReusedUid() {
        val entries = listOf(Entry("first", metadata))
        player.publish(entries, playWhenReady = true)
        player.publish(emptyList(), playbackState = Player.STATE_IDLE)
        player.publish(entries, playWhenReady = true)
        assertEquals(listOf(metadata, metadata), started)
    }

    @Test
    fun metadataOnlyUpdateDoesNotStartTheSameOccurrenceAgain() {
        player.publish(listOf(Entry("first", metadata)), playWhenReady = true)
        player.publish(listOf(Entry("first", metadata.copy(title = "Owned corrected title"))), playWhenReady = true)
        assertEquals(listOf(metadata), started)
    }

    @Test
    fun replacingTheSourceWithTheSameMediaIdIsANewOccurrence() {
        player.publish(listOf(Entry("first", metadata)), playWhenReady = true)
        player.publish(listOf(Entry("replacement", metadata)), playWhenReady = true)
        assertEquals(listOf(metadata, metadata), started)
    }

    private data class Entry(val uid: Any, val metadata: MediaMetadata?)

    private class OwnedPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var currentSnapshot = State.Builder().build()

        override fun getState(): State = currentSnapshot

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

        fun publish(entries: List<Entry>, index: Int = 0, playWhenReady: Boolean = false,
                    playbackState: Int = Player.STATE_READY, positionMs: Long = 60_000,
                    suppression: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE, discontinuity: Int? = null) {
            val builder = State.Builder().setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
                .setPlaylist(entries.map { entry ->
                    val metadata = entry.metadata
                    val item = MediaItem.Builder().setMediaId(metadata?.id ?: "owned")
                        .setUri("https://fixture.invalid/" + (metadata?.id ?: "owned"))
                        .setTag(metadata)
                        .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(metadata?.title ?: "Missing metadata").build())
                        .build()
                    MediaItemData.Builder(entry.uid).setMediaItem(item).setDurationUs(120_000_000).build()
                })
                .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(playbackState).setContentPositionMs(positionMs)
                .setPlaybackSuppressionReason(suppression)
            if (entries.isNotEmpty()) builder.setCurrentMediaItemIndex(index)
            if (discontinuity != null) builder.setPositionDiscontinuity(discontinuity, positionMs)
            currentSnapshot = builder.build()
            invalidateState()
            ShadowLooper.idleMainLooper()
        }
    }
}
