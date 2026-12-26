package com.dd3boh.outertune.playback.queues

import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistLibraryPlaybackQueueTest {
    private val actual = ArtistEntity(id = "LAAbCdEfGh", name = "Maple", isLocal = true)
    private val different = ArtistEntity(id = "LAIjKlMnOp", name = "Unrelated credit", isLocal = true)

    private fun song(id: String, local: Boolean = true, credits: List<ArtistEntity> = listOf(actual)) = Song(
        song = SongEntity(id = id, title = "Same visible title", duration = 12, isLocal = local,
            localPath = if (local) "/Music/test-only/$id.flac" else null),
        artists = credits,
    )

    @Test
    fun keepsOrderAndStartsAtTheSelectedNonFirstStableRow() {
        val songs = mutableListOf(song("a"), song("b"), song("c"))
        val queue = checkNotNull(artistLibraryPlaybackQueue(actual.id, "Library spelling", songs, "b"))
        songs.reverse()
        assertEquals("Library spelling", queue.title)
        assertEquals(listOf("a", "b", "c"), queue.items.map { it.id })
        assertEquals("b", queue.items[queue.startIndex].id)
        assertEquals("/Music/test-only/b.flac", queue.items[queue.startIndex].localPath)
        assertNull(queue.playlistId)
        assertFalse(queue.startShuffled)
        assertFalse(queue.hasNextPage())
    }

    @Test
    fun sameTitleAfterResortDoesNotRedirectTheSelectedId() {
        val queue = checkNotNull(artistLibraryPlaybackQueue(actual.id, actual.name, listOf(song("c"), song("a"), song("b")), "b"))
        assertEquals(2, queue.startIndex)
        assertEquals(listOf("c", "a", "b"), queue.items.map { it.id })
    }

    @Test
    fun staleOrEmptySelectionCannotStartADifferentTrack() {
        assertNull(artistLibraryPlaybackQueue(actual.id, actual.name, listOf(song("new")), "removed"))
        assertNull(artistLibraryPlaybackQueue(actual.id, null, emptyList(), "a"))
    }

    @Test
    fun nullableArtistRowUsesOnlyTheMatchingCreditAndNeverBlocksPlay() {
        val linked = checkNotNull(artistLibraryPlaybackQueue(actual.id, null, listOf(song("a", credits = listOf(different, actual))), "a"))
        assertEquals("Maple", linked.title)
        val unrelated = checkNotNull(artistLibraryPlaybackQueue(actual.id, " ", listOf(song("a", credits = listOf(different))), "a"))
        assertNull(unrelated.title)
        assertTrue(unrelated.items.single().isLocal)
    }

    @Test
    fun mixedSavedLibraryKeepsTrackProvenanceWithoutAnOnlineContinuation() {
        val queue = checkNotNull(artistLibraryPlaybackQueue(actual.id, actual.name, listOf(song("local"), song("saved-online", false)), "local"))
        assertTrue(queue.items[0].isLocal)
        assertFalse(queue.items[1].isLocal)
        assertNull(queue.items[1].localPath)
        assertNull(queue.playlistId)
        assertFalse(queue.hasNextPage())
    }
}
