package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.models.MediaMetadata
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocalSelectionQueueAdmissionTest {
    private fun song(id: String, path: String = "/owned/$id.wav") =
        MediaMetadata(id, id, emptyList(), 9, genre = null, isLocal = true, localPath = path)

    private fun withBoard(max: Int = 3, run: (QueueBoard, ExoPlayer) -> Unit) {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        try { run(QueueBoard(playback = { player }, maxQueues = max, persist = { _, _ -> }), player) }
        finally { player.release() }
    }

    @Test fun filteredLocalNeverOverwritesSameNameSavedOccurrences() = withBoard { board, player ->
        val old = requireNotNull(board.addQueue("Local", listOf(song("A"), song("A"), song("C"))))
        board.setCurrQueue(old, shouldResume = false, selectedIndex = 1)
        player.seekTo(1, 2374)
        board.syncCurrentPosition()
        val oldPosition = old.lastSongPos
        assertTrue(board.canStageLocalSelection("Local", listOf(song("B")), 0, false))
        val chosen = requireNotNull(board.stageLocalSelection("Local", listOf(song("B")), 0, false))
        assertNotEquals(old.id, chosen.id)
        assertEquals("Local (2)", chosen.title)
        assertEquals(old.id, board.getCurrentQueue()?.id)
        assertEquals(listOf("A", "A", "C"), old.queue.map { it.id })
        assertEquals(1, old.queuePos)
        assertEquals(oldPosition, old.lastSongPos)
        assertEquals("A", player.currentMediaItem?.mediaId)
        board.setCurrQueue(chosen, shouldResume = false, selectedIndex = 0)
        assertEquals("B", player.currentMediaItem?.mediaId)
        assertEquals(listOf("A", "A", "C"), old.queue.map { it.id })
        assertEquals(2, board.masterQueues.size)
        assertFalse(player.playWhenReady)
    }

    @Test fun duplicatesReuseExactListAndUseSelectedOccurrenceNotFirstId() = withBoard { board, player ->
        val list = listOf(song("A"), song("B"), song("A"))
        val chosen = requireNotNull(board.stageLocalSelection("Local", list, 0, false))
        board.setCurrQueue(chosen, shouldResume = false, selectedIndex = 0)
        val again = requireNotNull(board.stageLocalSelection(" local ", list, 2, false))
        assertSame(chosen, again)
        assertEquals(0, chosen.queuePos)
        assertEquals(0, player.currentMediaItemIndex)
        board.setCurrQueue(again, shouldResume = false, selectedIndex = 2)
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(2, chosen.queuePos)
        assertEquals(listOf("A", "B", "A"), chosen.queue.map { it.id })
        assertEquals(1, board.masterQueues.size)
    }

    @Test fun saturatedBoardRejectsDifferentListWithoutEvictionOrIntentChange() = withBoard(1) { board, player ->
        val old = requireNotNull(board.addQueue("Local", listOf(song("A"))))
        board.setCurrQueue(old, shouldResume = false, selectedIndex = 0)
        assertFalse(board.canStageLocalSelection("Local", listOf(song("B")), 0, false))
        assertNull(board.stageLocalSelection("Local", listOf(song("B")), 0, false))
        assertFalse(board.canStageLocalSelection("Local", listOf(song("A")), 0, true))
        assertSame(old, board.stageLocalSelection("Local", listOf(song("A")), 0, false))
        assertEquals(listOf(old.id), board.masterQueues.map { it.id })
        assertEquals(old.id, board.getCurrentQueue()?.id)
        assertEquals("A", player.currentMediaItem?.mediaId)
        assertFalse(player.playWhenReady)
    }

    @Test fun identityIncludesPathAndModeNotOnlyTrackIdOrDisplayLabel() = withBoard { board, _ ->
        val original = requireNotNull(board.stageLocalSelection("Local", listOf(song("A")), 0, false))
        val shifted = requireNotNull(board.stageLocalSelection("LOCAL", listOf(song("A", "/owned/other.wav")), 0, false))
        assertNotSame(original, shifted)
        assertEquals("LOCAL (2)", shifted.title)
        val shuffled = requireNotNull(board.stageLocalSelection("Local", listOf(song("A")), 0, true))
        assertNotSame(original, shuffled)
        board.shuffle(shuffled, preserveCurrent = false)
        assertTrue(shuffled.shuffled)
        assertFalse(original.shuffled)
        assertSame(shuffled, board.stageLocalSelection("Local", listOf(song("A")), 0, true))
        assertSame(original, board.stageLocalSelection("Local", listOf(song("A")), 0, false))
    }

    @Test fun existingContinuationOwnershipCannotBeReusedByAStandaloneSelection() = withBoard { board, _ ->
        val prior = requireNotNull(board.addQueue("Local", listOf(song("A")), continuationEndpoint = "own-test-continuation"))
        val standalone = requireNotNull(board.stageLocalSelection("Local", listOf(song("A")), 0, false))
        assertNotEquals(prior.id, standalone.id)
        assertEquals("own-test-continuation", prior.playlistId)
        assertNull(standalone.playlistId)
    }

    @Test fun invalidSelectionDoesNotStageAnyQueue() = withBoard { board, _ ->
        assertNull(board.stageLocalSelection("Local", emptyList(), 0, false))
        assertNull(board.stageLocalSelection("Local", listOf(song("A")), -1, false))
        assertNull(board.stageLocalSelection("Local", listOf(song("A")), 1, false))
        assertNull(board.stageLocalSelection(" ", listOf(song("A")), 0, false))
        assertTrue(board.masterQueues.isEmpty())
    }

    @Test fun ambiguousCaseFoldedTitlesCannotClaimEitherExistingOwner() = withBoard { board, _ ->
        val one = requireNotNull(board.addQueue("Local", listOf(song("A"))))
        val two = requireNotNull(board.addQueue("LOCAL", listOf(song("B"))))
        val exact = requireNotNull(board.stageLocalSelection("Local", listOf(song("A")), 0, false))
        assertEquals("Local (2)", exact.title)
        assertNotEquals(one.id, exact.id)
        assertNotEquals(two.id, exact.id)
        assertEquals(listOf("A"), one.queue.map { it.id })
        assertEquals(listOf("B"), two.queue.map { it.id })
    }
}
