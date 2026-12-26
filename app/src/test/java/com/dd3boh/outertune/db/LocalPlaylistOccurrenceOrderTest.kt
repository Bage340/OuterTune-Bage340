package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.ui.screens.playlist.LocalPlaylistOccurrenceDrag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocalPlaylistOccurrenceOrderTest {
    private lateinit var db: MusicDatabase
    private val playlist = PlaylistEntity(id = "owned-editable", name = "Owned editable", isLocal = true)
    private val neighbor = PlaylistEntity(id = "owned-other", name = "Owned other", isLocal = true)
    private val a = SongEntity(id = "own-a", title = "Owned A", isLocal = true, localPath = "/fixture/a.wav")
    private val b = SongEntity(id = "own-b", title = "Owned B", isLocal = true, localPath = "/fixture/b.wav")
    private val c = SongEntity(id = "own-c", title = "Owned C", isLocal = true, localPath = "/fixture/c.wav")

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = MusicDatabase(Room.inMemoryDatabaseBuilder(app, InternalDatabase::class.java).allowMainThreadQueries().build())
        listOf(a, b, c).forEach(db::insert)
        db.insert(playlist)
        db.insert(neighbor)
        db.insert(map(31, neighbor, b, 0))
        audit()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun firstAndLastIdenticalSongsMoveByDifferentOccurrenceIds() {
        seed()
        val before = observed()
        val control = db.exactLocalPlaylistOccurrences(neighbor.id)
        val first = requireNotNull(LocalPlaylistOccurrenceDrag.begin(playlist, before, 11)).across(11, 12)
        assertEquals(listOf(12, 11, 13), first.preview.map { it.map.id })
        assertTrue(release(first))
        assertEquals(listOf(12, 11, 13), ids())
        assertEquals(listOf(b.id, a.id, a.id), observed().map { it.song.id })
        val second = requireNotNull(LocalPlaylistOccurrenceDrag.begin(playlist, observed(), 13)).across(13, 12)
        assertTrue(release(second))
        assertEquals(listOf(13, 12, 11), ids())
        assertEquals(listOf(a.id, b.id, a.id), observed().map { it.song.id })
        assertEquals(before.map { it.map.copy(position = 0) }.toSet(), rows().map { it.copy(position = 0) }.toSet())
        assertEquals(control, db.exactLocalPlaylistOccurrences(neighbor.id))
        assertEquals(5, writes())
    }

    @Test
    fun androidCancelAfterAVisiblePreviewDoesNotDispatchAnyRoomWrite() {
        seed()
        val drag = begin(11).across(11, 12)
        assertEquals(listOf(12, 11, 13), drag.preview.map { it.map.id })
        assertFalse(release(drag, released = false))
        assertEquals(listOf(11, 12, 13), ids())
        assertEquals(0, writes())
    }

    @Test
    fun delayedEndFromOneGestureCannotPublishTheNextGesturesPreview() {
        seed()
        val earlier = begin(11).across(11, 12)
        val later = begin(11).across(11, 13)
        assertFalse(release(later, ticket = earlier.ticket))
        assertEquals(listOf(11, 12, 13), ids())
        assertEquals(0, writes())
        assertTrue(release(later))
        assertEquals(listOf(12, 13, 11), ids())
    }

    @Test
    fun movingBackToOriginalPositionAndMissingTargetsHaveNoWrites() {
        seed()
        val initial = begin(11)
        val away = initial.across(11, 12)
        assertSame(away, away.across(12, 13))
        assertSame(away, away.across(11, 99))
        assertFalse(release(away.across(11, 12)))
        assertFalse(release(initial))
        assertFalse(db.reorderLocalPlaylistOccurrence(playlist, rows(), 11, -1))
        assertFalse(db.reorderLocalPlaylistOccurrence(playlist, rows(), 11, 3))
        assertFalse(db.reorderLocalPlaylistOccurrence(playlist, rows(), 99, 2))
        assertEquals(0, writes())
    }

    @Test
    fun insertionAheadOfAStillValidDestinationDoesNotMoveTheOtherOccurrence() {
        seed()
        val stale = begin(11).across(11, 13)
        db.insert(map(14, playlist, c, -3))
        assertFalse(stale.matches(playlist, observed()))
        assertFalse(release(stale))
        assertEquals(listOf(14, 11, 12, 13), ids())
        assertEquals(0, writes())
    }

    @Test
    fun removedRowAndReplacedEqualSongIdCannotBeTreatedAsTheOldOccurrence() {
        seed()
        val stale = begin(11).across(11, 12)
        db.delete(rows().first())
        assertFalse(release(stale))
        db.insert(map(14, playlist, a, 0))
        assertEquals(listOf(a.id, b.id, a.id), observed().map { it.song.id })
        assertFalse(release(stale))
        assertEquals(listOf(14, 12, 13), ids())
        assertEquals(0, writes())
    }

    @Test
    fun newerCommittedOrderCannotBeReplacedByAnotherGestureThatSawThePreviousOrder() {
        seed()
        val first = begin(11).across(11, 12)
        val delayed = begin(13).across(13, 11)
        assertTrue(release(first))
        assertFalse(release(delayed))
        assertEquals(listOf(12, 11, 13), ids())
        assertEquals(2, writes())
    }

    @Test
    fun destinationInAnotherPlaylistAndRenamedOwnerAreRefused() {
        seed()
        val drag = begin(11).across(11, 12)
        assertNull(LocalPlaylistOccurrenceDrag.begin(neighbor, observed(), 11))
        assertFalse(db.reorderLocalPlaylistOccurrence(neighbor, drag.originalOccurrences, 11, 1))
        val renamed = playlist.copy(name = "Renamed own")
        db.update(renamed)
        assertFalse(drag.matches(renamed, observed()))
        assertFalse(release(drag))
        assertEquals(listOf(11, 12, 13), ids())
        assertEquals(listOf(31), db.exactLocalPlaylistOccurrences(neighbor.id).map { it.id })
        assertEquals(0, writes())
    }

    @Test
    fun readOnlyLinkedBookmarkAndSynchronizedOwnersNeverReachLocalPositionWrites() {
        seed()
        val captured = begin(11).across(11, 12)
        listOf(playlist.copy(isLocalBookmark = true), playlist.copy(isLocal = false, browseId = "fixture-only"))
            .forEach { changed ->
                db.update(changed)
                assertNull(LocalPlaylistOccurrenceDrag.begin(changed, observed(), 11))
                assertFalse(db.reorderLocalPlaylistOccurrence(changed, rows(), 11, 1))
                assertFalse(release(captured))
                assertEquals(0, writes())
            }
        assertEquals(listOf(11, 12, 13), ids())
    }

    @Test
    fun sparseSlotsMoveExactlyTheRepeatedOccurrenceWithoutRecreatingMembers() {
        seed(listOf(2, 9, 41))
        val initial = rows()
        val last = begin(13).across(13, 11)
        assertTrue(release(last))
        assertEquals(listOf(13, 11, 12), ids())
        assertEquals(listOf(2, 9, 41), rows().map { it.position })
        assertEquals(initial.map { it.copy(position = 0) }.toSet(), rows().map { it.copy(position = 0) }.toSet())
        assertEquals(3, writes())
    }

    @Test
    fun validExplicitDropResolvesLegacyTiesWithoutTouchingOtherPlaylist() {
        seed(listOf(0, 0, 9))
        val control = db.exactLocalPlaylistOccurrences(neighbor.id)
        val drag = begin(12).across(12, 11)
        assertEquals(listOf(11, 12, 13), ids())
        assertEquals(0, writes())
        assertTrue(release(drag))
        assertEquals(listOf(12, 11, 13), ids())
        assertEquals(listOf(0, 1, 2), rows().map { it.position })
        assertEquals(control, db.exactLocalPlaylistOccurrences(neighbor.id))
    }

    @Test
    fun stableOccurrenceWithDifferentPositionOrPayloadRejectsOldSnapshot() {
        seed()
        val drag = begin(13).across(13, 11)
        val original = db.exactLocalPlaylistOccurrences(neighbor.id)
        db.update(rows().last().copy(setVideoId = "own-replacement-data"))
        val before = writes()
        assertFalse(release(drag))
        assertEquals(listOf(11, 12, 13), ids())
        assertEquals(original, db.exactLocalPlaylistOccurrences(neighbor.id))
        assertEquals(before, writes())
    }

    @Test
    fun realRoomFailureRollsBackEarlierPositionInTheSameMove() {
        seed()
        db.openHelper.writableDatabase.execSQL(
            """CREATE TRIGGER reject_owned_second_position BEFORE UPDATE OF position ON playlist_song_map
               WHEN OLD.id = 11 BEGIN SELECT RAISE(ABORT, 'fixture position failure'); END"""
        )
        val drag = begin(11).across(11, 12)
        assertNotNull(runCatching { release(drag) }.exceptionOrNull())
        assertEquals(listOf(11, 12, 13), ids())
        assertEquals(listOf(0, 1, 2), rows().map { it.position })
        assertEquals(0, writes())
    }

    @Test
    fun concurrentDropsOnOneSnapshotCommitAtMostOneOrder() = runBlocking {
        seed()
        val first = begin(11).across(11, 12)
        val second = begin(13).across(13, 11)
        val start = CompletableDeferred<Unit>()
        val jobs = listOf(first, second).map { move -> async(Dispatchers.IO) { start.await(); release(move) } }
        start.complete(Unit)
        assertEquals(1, jobs.awaitAll().count { it })
        assertTrue(ids() in setOf(listOf(12, 11, 13), listOf(13, 11, 12)))
        assertEquals(listOf(0, 1, 2), rows().map { it.position })
    }

    private fun seed(positions: List<Int> = listOf(0, 1, 2)) {
        listOf(a, b, a).forEachIndexed { index, song ->
            db.insert(map(11 + index, playlist, song, positions[index]))
        }
    }

    private fun map(id: Int, owner: PlaylistEntity, song: SongEntity, position: Int) =
        PlaylistSongMap(id, owner.id, song.id, position, "owned-map-$id")

    private fun observed(): List<PlaylistSong> =
        runBlocking { db.playlistSongs(playlist.id).first() }.sortedWith(compareBy({ it.map.position }, { it.map.id }))

    private fun rows() = db.exactLocalPlaylistOccurrences(playlist.id)
    private fun ids() = rows().map { it.id }
    private fun begin(moving: Int) = requireNotNull(LocalPlaylistOccurrenceDrag.begin(playlist, observed(), moving))

    private fun release(d: LocalPlaylistOccurrenceDrag, released: Boolean = true, ticket: Any = d.ticket): Boolean =
        d.releasedDestination(ticket, released)?.let { db.reorderLocalPlaylistOccurrence(d.owner, d.originalOccurrences, d.movingId, it) } ?: false

    private fun audit() {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE fixture_occurrence_writes (id INTEGER NOT NULL)")
        sql.execSQL(
            """CREATE TRIGGER fixture_position_write AFTER UPDATE OF position ON playlist_song_map
               BEGIN INSERT INTO fixture_occurrence_writes VALUES (NEW.id); END"""
        )
    }

    private fun writes(): Int = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM fixture_occurrence_writes").use {
        check(it.moveToFirst())
        it.getInt(0)
    }
}
