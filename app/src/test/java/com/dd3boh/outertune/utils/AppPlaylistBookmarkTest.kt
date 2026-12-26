package com.dd3boh.outertune.utils

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.constants.PlaylistFilter
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.dialog.addConfirmedPlaylistSongs
import com.zionhuang.innertube.models.PlaylistItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AppPlaylistBookmarkTest {
    private val savedAt = LocalDateTime.of(2026, 12, 20, 4, 0)
    private val appBookmark = PlaylistEntity(
        id = "own-bookmark", name = "Saved fixture", browseId = "inert-test:playlist",
        bookmarkedAt = savedAt, isLocalBookmark = true, isEditable = true,
    )

    @Test fun bookmarkKindWinsAcrossSourceEditabilityAndSnapshotSizes() {
        for (editable in listOf(false, true)) for (count in listOf(0, 3)) {
            assertEquals(PlaylistLibraryEntryKind.APP_BOOKMARK,
                appBookmark.copy(isEditable = editable).libraryEntryKind(count))
        }
        assertEquals(PlaylistLibraryEntryKind.APP_BOOKMARK,
            appBookmark.copy(browseId = null, bookmarkedAt = null).libraryEntryKind(0))
    }

    @Test fun normalStoredAndOnlineKindsKeepTheirExistingSemantics() {
        val regular = appBookmark.copy(isLocalBookmark = false, isEditable = false)
        assertEquals(PlaylistLibraryEntryKind.ONLINE_PLAYLIST, regular.libraryEntryKind(0))
        assertEquals(PlaylistLibraryEntryKind.STORED_PLAYLIST, regular.libraryEntryKind(3))
        assertEquals(PlaylistLibraryEntryKind.STORED_PLAYLIST, regular.copy(isEditable = true).libraryEntryKind(0))
        assertEquals(PlaylistLibraryEntryKind.STORED_PLAYLIST, regular.copy(isLocal = true).libraryEntryKind(0))
        assertEquals(PlaylistLibraryEntryKind.STORED_PLAYLIST, regular.copy(browseId = null).libraryEntryKind(0))
    }

    @Test fun incompleteOrContradictoryRowsCannotAuthorizeRemoval() {
        assertNull(appBookmark.copy(isLocalBookmark = false).appBookmarkSelection())
        assertNull(appBookmark.copy(isLocal = true).appBookmarkSelection())
        assertNull(appBookmark.copy(bookmarkedAt = null).appBookmarkSelection())
    }

    @Test fun explicitRemoveOnlyClearsTheMarkAndPreservesOrderedDuplicateOccurrences() = fixture { db ->
        val local = appBookmark.copy(id = "other-local", browseId = null, isLocal = true, isLocalBookmark = false)
        val synced = appBookmark.copy(id = "other-synced", browseId = "inert-test:other", isLocalBookmark = false)
        listOf(appBookmark, local, synced).forEach(db::insert)
        for (id in listOf("alpha", "beta")) db.insert(MediaMetadata(id, id, emptyList(), 40, genre = null))
        listOf("alpha", "beta", "alpha").forEachIndexed { index, id ->
            db.insert(PlaylistSongMap(playlistId = appBookmark.id, songId = id, position = index))
        }
        val before = db.transferPlaylistSongs(appBookmark.id)
        val reviewed = requireNotNull(appBookmark.appBookmarkSelection())
        assertEquals(AppPlaylistBookmarkWrite.APPLIED, db.removeAppPlaylistBookmark(reviewed))
        assertEquals(AppPlaylistBookmarkWrite.NO_LONGER_CURRENT, db.removeAppPlaylistBookmark(reviewed))
        assertEquals(setOf(local, synced, appBookmark.copy(bookmarkedAt = null)), db.playlistEntities().toSet())
        assertEquals(listOf("alpha", "beta", "alpha"), before.map { it.song.id })
        assertEquals(before, db.transferPlaylistSongs(appBookmark.id))
    }

    @Test fun reviewCannotRemoveRebookmarkedRetargetedOrReclassifiedRows() = fixture { db ->
        val reviewed = requireNotNull(appBookmark.appBookmarkSelection())
        val states = listOf(
            appBookmark.copy(bookmarkedAt = savedAt.plusMinutes(1)),
            appBookmark.copy(browseId = "inert-test:retargeted"),
            appBookmark.copy(isLocalBookmark = false),
            appBookmark.copy(isLocal = true),
        )
        db.insert(appBookmark)
        for (state in states) {
            db.update(state)
            assertEquals(AppPlaylistBookmarkWrite.NO_LONGER_CURRENT, db.removeAppPlaylistBookmark(reviewed))
            assertEquals(state, db.playlistEntities().single())
        }
    }

    @Test fun appBookmarksStayInLibraryButNeverAppearInEditableDestinationPicker() = fixture { db ->
        val ordinary = appBookmark.copy(id = "editable-control", browseId = null, isLocalBookmark = false, isLocal = true)
        db.insert(appBookmark)
        db.insert(ordinary)
        val all = db.playlists(PlaylistFilter.LIBRARY, PlaylistSortType.NAME, false).first().map { it.id }
        val targets = db.playlists(PlaylistFilter.LIBRARY, PlaylistSortType.NAME, false, 2).first().map { it.id }
        assertEquals(setOf(appBookmark.id, ordinary.id), all.toSet())
        assertEquals(listOf(ordinary.id), targets)
    }

    @Test fun alreadyOpenPickerCannotWriteToAReclassifiedBookmark() = fixture { db ->
        db.insert(appBookmark)
        db.insert(MediaMetadata("owned-untouched", "No transport", emptyList(), 40, genre = null))
        var calls = 0
        for (captured in listOf(appBookmark, appBookmark.copy(isLocalBookmark = false))) {
            val result = runCatching {
                db.addConfirmedPlaylistSongs(captured, listOf("owned-untouched"), remoteAdd = { _, _ ->
                    calls++
                    error("No transport is permitted in this fixture")
                }, fetchSnapshot = {
                    calls++
                    error("No transport is permitted in this fixture")
                })
            }
            assertTrue(result.exceptionOrNull() is IllegalStateException)
        }
        assertEquals(0, calls)
        assertTrue(db.transferPlaylistSongs(appBookmark.id).isEmpty())
        assertEquals(appBookmark, db.playlistEntities().single())
    }

    @Test fun explicitReaddReusesTheOpaqueReferenceAndRejectsAnOlderReview() = fixture { db ->
        db.insert(appBookmark)
        db.insert(MediaMetadata("owned-snapshot-song", "Stored title", emptyList(), 40, genre = null))
        db.insert(PlaylistSongMap(playlistId = appBookmark.id, songId = "owned-snapshot-song", position = 0))
        val snapshot = db.transferPlaylistSongs(appBookmark.id)
        val priorReview = requireNotNull(appBookmark.appBookmarkSelection())
        assertEquals(AppPlaylistBookmarkWrite.APPLIED, db.removeAppPlaylistBookmark(priorReview))
        val reference = PlaylistItem(requireNotNull(appBookmark.browseId), "Inert", null, null, null, null, null, null, true)
        val restored = db.addOnlinePlaylistToLibrary(reference)
        assertEquals(LocalPlaylistBookmarkOutcome.ADDED, restored.outcome)
        assertEquals(appBookmark.id, restored.playlist.id)
        assertEquals(snapshot, db.transferPlaylistSongs(appBookmark.id))
        assertEquals(AppPlaylistBookmarkWrite.NO_LONGER_CURRENT, db.removeAppPlaylistBookmark(priorReview))
        assertEquals(restored.playlist, db.playlistEntities().single())
    }

    @Test fun absentOrDifferentIdentityIsNeverRewritten() = fixture { db ->
        val reviewed = requireNotNull(appBookmark.appBookmarkSelection())
        val different = appBookmark.copy(id = "different-local-id")
        db.insert(different)
        assertEquals(AppPlaylistBookmarkWrite.NO_LONGER_CURRENT, db.removeAppPlaylistBookmark(reviewed))
        assertEquals(different, db.playlistEntities().single())
    }

    @Test fun localFolderOrganizationPreservesIdentityMarkAndMode() = fixture { db ->
        db.insert(appBookmark)
        assertTrue(db.createPlaylistFolder("/", "Owned"))
        val selection = requireNotNull(appBookmark.appBookmarkSelection())
        assertEquals(AppPlaylistBookmarkWrite.FOLDER_UNAVAILABLE, db.moveAppPlaylistBookmark(selection, "/absent"))
        assertEquals(appBookmark, db.playlistEntities().single())
        assertEquals(AppPlaylistBookmarkWrite.APPLIED, db.moveAppPlaylistBookmark(selection, "/Owned"))
        val moved = db.playlistEntities().single()
        assertEquals(appBookmark.copy(path = "/Owned/"), moved)
        assertEquals(selection, moved.appBookmarkSelection())
    }

    private fun fixture(block: suspend (MusicDatabase) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .setTransactionExecutor(Executor { it.run() }).build())
        try { block(db) } finally { db.close() }
    }
}
