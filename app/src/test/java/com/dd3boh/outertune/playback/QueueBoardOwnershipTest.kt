package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QueueBoardOwnershipTest {
    @Test
    fun retiredMutationsCannotTouchReplacementMembersPlayerOrWriter() = withPlayer { player ->
        val writes = mutableListOf<QueueSaveSnapshot>()
        val retired = QueueBoard(playback = { player }, queues = mutableListOf(queue(42)), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        val oldCardOrder = requireNotNull(retired.captureSavedQueueOrder(retired.getAllQueues(), retired.getCurrentQueue()))
        val current = queue(84).copy(shuffled = true)
        val replacement = QueueBoard(playback = { player }, masterQueues = retired.masterQueues,
            queues = mutableListOf(current), maxQueues = 19, persist = { _, _ -> })
        replacement.setCurrQueue(current)
        retired.retire()
        retired.retire()
        assertNull(retired.addQueue("Stale", listOf(current.queue.single())))
        retired.enqueueEnd(listOf(queue(99).queue.single()))
        retired.addSongsToQueue(current, 0, listOf(queue(99).queue.single()))
        retired.removeSong(current, 0)
        retired.removeCurrentQueueSong(0)
        retired.deleteQueue(current)
        retired.renameQueue(current, "Stale")
        assertEquals(false, retired.moveSavedQueue(oldCardOrder, 42L, 1))
        retired.moveSong(0, 1)
        retired.shuffleCurrent()
        retired.unShuffleCurrent()
        retired.setCurrQueuePosIndex(1)
        assertNull(retired.setCurrQueue(0))
        assertNull(retired.setCurrQueue())
        assertNull(retired.setCurrQueue(current, selectedIndex = 0))
        assertNull(retired.setCurrQueue(null))
        assertEquals(-1, retired.getMasterIndex())
        assertNull(retired.getCurrentQueue())
        assertEquals(listOf(84L), replacement.masterQueues.map { it.id })
        assertEquals("Owned 84", current.title)
        assertEquals(listOf("owned-84"), current.queue.map { it.id })
        assertEquals(0, current.queuePos)
        assertTrue(current.shuffled)
        assertEquals(1, player.mediaItemCount)
        assertEquals("owned-84", player.currentMediaItem!!.mediaId)
        assertTrue(player.shuffleModeEnabled)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun replacementDuringNestedBatchCannotPublishOldMembersOrMode() = withPlayer { player ->
        val writes = mutableListOf<QueueSaveSnapshot>()
        val original = queue(42)
        val retired = QueueBoard(playback = { player }, queues = mutableListOf(original), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        var replacement: QueueBoard? = null
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (replacement != null) return
                val current = queue(84).copy(shuffled = true)
                replacement = QueueBoard(playback = { player }, masterQueues = retired.masterQueues,
                    queues = mutableListOf(current), maxQueues = 19, persist = { _, _ -> })
                retired.retire()
                replacement.setCurrQueue(current)
            }
        })
        assertNull(retired.addQueue(original.title, listOf(queue(99).queue.single()), forceInsert = true, delta = false))
        assertTrue(writes.isEmpty())
        assertEquals("Owned 84", replacement!!.getCurrentQueue()!!.title)
        assertEquals(listOf("owned-84"), replacement!!.getCurrentQueue()!!.queue.map { it.id })
        assertEquals("owned-84", player.currentMediaItem!!.mediaId)
        assertTrue(player.shuffleModeEnabled)
    }

    @Test
    fun retirementDuringSeamlessReloadCannotRemoveReplacementPlayerItems() {
        for (selection in listOf("object", "index", "current")) checkSeamlessRetirement(selection)
    }

    private fun checkSeamlessRetirement(selection: String) = withPlayer { player ->
        val original = queue(42)
        val writes = mutableListOf<QueueSaveSnapshot>()
        val retired = QueueBoard(playback = { player }, queues = mutableListOf(original), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        player.setMediaItems(listOf(queue(41), original, queue(43)).map { it.queue.single().toMediaItem() }, 1, 0)
        var replacement: QueueBoard? = null
        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (replacement != null) return
                val current = queue(84).copy(shuffled = true)
                replacement = QueueBoard(playback = { player }, masterQueues = retired.masterQueues,
                    queues = mutableListOf(current), maxQueues = 19, persist = { _, _ -> })
                retired.retire()
                replacement.setCurrQueue(current)
            }
        })
        val selected = when (selection) {
            "object" -> retired.setCurrQueue(original)
            "index" -> retired.setCurrQueue(0)
            else -> retired.setCurrQueue()
        }
        assertNull(selected)
        assertEquals(1, player.mediaItemCount)
        assertEquals("owned-84", player.currentMediaItem!!.mediaId)
        assertTrue(player.shuffleModeEnabled)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun retirementDoesNotDisableCurrentReplacementCallbacks() = withPlayer { player ->
        val retired = QueueBoard(playback = { player }, queues = mutableListOf(queue(42)), maxQueues = 19,
            persist = { _, _ -> })
        val writes = mutableListOf<QueueSaveSnapshot>()
        val current = queue(84).copy(shuffled = true)
        val replacement = QueueBoard(playback = { player }, masterQueues = retired.masterQueues,
            queues = mutableListOf(current), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        retired.retire()
        assertEquals(0, replacement.unShuffleCurrent())
        assertEquals(false, current.shuffled)
        assertEquals(0, replacement.shuffleCurrent())
        assertEquals(0, replacement.setCurrQueue(current))
        replacement.renameQueue(current, "Active replacement")
        assertEquals("Active replacement", replacement.getCurrentQueue()!!.title)
        assertTrue(writes.isNotEmpty())
        assertTrue(player.shuffleModeEnabled)
    }

    @Test
    fun retiredBoardCannotUnshuffleAReplacementQueueThroughSharedList() = withPlayer { player ->
        val writes = mutableListOf<QueueSaveSnapshot>()
        val retired = QueueBoard(playback = { player }, queues = mutableListOf(queue(42)), maxQueues = 19,
            persist = { queues, members -> writes.add(QueueSaveSnapshot.capture(queues, members)) })
        val replacement = QueueBoard(playback = { player }, masterQueues = retired.masterQueues,
            queues = mutableListOf(queue(84).copy(shuffled = true)), maxQueues = 19, persist = { _, _ -> })
        retired.retire()
        retired.unShuffleCurrent()
        assertTrue("A retired board changed the replacement queue's shuffle mode", replacement.getCurrentQueue()!!.shuffled)
        assertTrue("A retired board published into the active writer", writes.isEmpty())
    }

    @Test
    fun retiredBoardCannotCrashAfterReplacementReducesQueueCap() = withPlayer { player ->
        val retired = QueueBoard(playback = { player }, queues = mutableListOf(queue(42), queue(43)),
            maxQueues = 19, persist = { _, _ -> })
        QueueBoard(playback = { player }, masterQueues = retired.masterQueues,
            queues = mutableListOf(queue(84).copy(shuffled = true)), maxQueues = 1, persist = { _, _ -> })
        retired.retire()
        assertNull("A retired master index must not crash after cap replacement",
            runCatching { retired.unShuffleCurrent() }.exceptionOrNull())
    }

    private fun queue(identity: Long) = MultiQueueObject(identity, "Owned $identity",
        mutableListOf(MediaMetadata("owned-$identity", "Owned", emptyList(), 1, genre = null).copy(shuffleIndex = 0)),
        queuePos = 0, index = 0)

    private fun withPlayer(check: (ExoPlayer) -> Unit) {
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Application>()).build()
        try { check(player) } finally { player.release() }
    }
}
