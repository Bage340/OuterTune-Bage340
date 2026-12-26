package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistFolderMutationStatus.*
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.utils.PlaylistFolders
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlaylistFolderMutationResultTest {
    private lateinit var db: MusicDatabase

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = MusicDatabase(Room.inMemoryDatabaseBuilder(app, InternalDatabase::class.java).allowMainThreadQueries().build())
        db.insert(SongEntity(id = "owned-a", title = "Owned local A", isLocal = true, localPath = "/fixture/a.wav"))
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun newFolderAndCaseInsensitiveDuplicateHaveDifferentOutcomes() {
        assertEquals(APPLIED, db.createPlaylistFolderResult("/", "North"))
        assertEquals(NAME_IN_USE, db.createPlaylistFolderResult("/", "North"))
        assertEquals(NAME_IN_USE, db.createPlaylistFolderResult("/", "NORTH"))
        assertEquals(setOf("/North/"), paths())
    }

    @Test
    fun aliasParentUsesExactPersistedCapitalizationForNewChild() {
        seed("/North/", "Spare")
        assertEquals(APPLIED, db.createPlaylistFolderResult("/nOrTh/", "Fresh"))
        assertEquals(setOf("/North/", "/North/Fresh/", "/Spare/"), paths())
        assertEquals(listOf("/North/Fresh/"), PlaylistFolders.children("/North/", paths()))
    }

    @Test
    fun missingParentCannotMakeAGhostFolder() {
        seed("/North/")
        assertEquals(DESTINATION_MISSING, db.createPlaylistFolderResult("/Missing/", "New"))
        assertEquals(setOf("/North/"), paths())
    }

    @Test
    fun invalidLocalFolderNameCannotChangeTheStoredPaths() {
        seed("/North/")
        assertEquals(INVALID, db.createPlaylistFolderResult("/", " spaced "))
        assertEquals(INVALID, db.renamePlaylistFolderResult("/North/", ""))
        assertEquals(INVALID, db.relocatePlaylistFolderResult("/North/", "/", "not/a/folder"))
        assertEquals(setOf("/North/"), paths())
    }

    @Test
    fun aliasRenameMovesTheRealSubtreeWithoutTouchingASimilarSibling() {
        seed("/North/", "Northish")
        assertTrue(db.createPlaylistFolder("/North/", "Nested"))
        ownPlaylist("owned-in", "/North/Nested/")
        ownPlaylist("owned-out", "/Northish/")
        val inBefore = db.exactLocalPlaylistOccurrences("owned-in")
        val outBefore = db.exactLocalPlaylistOccurrences("owned-out")
        assertEquals(APPLIED, db.renamePlaylistFolderResult("/nORTH/", "Renamed"))
        assertEquals(setOf("/Renamed/", "/Renamed/Nested/", "/Northish/"), paths())
        assertEquals("/Renamed/Nested/", playlistPath("owned-in"))
        assertEquals("/Northish/", playlistPath("owned-out"))
        assertEquals(inBefore, db.exactLocalPlaylistOccurrences("owned-in"))
        assertEquals(outBefore, db.exactLocalPlaylistOccurrences("owned-out"))
    }

    @Test
    fun caseOnlyRenameStaysAnExplicitUnchangedResult() {
        seed("/North/")
        ownPlaylist("owned-in", "/North/")
        assertEquals(UNCHANGED, db.renamePlaylistFolderResult("/North/", "NORTH"))
        assertEquals(UNCHANGED, db.renamePlaylistFolderResult("/nOrth/", "North"))
        assertTrue(db.renamePlaylistFolder("/North/", "north")) // preserve existing Boolean contract
        assertEquals(setOf("/North/"), paths())
        assertEquals("/North/", playlistPath("owned-in"))
    }

    @Test
    fun missingOrConflictingMoveReportsWhyAndDoesNotMutateSource() {
        seed("/North/", "South", "Spare")
        assertTrue(db.createPlaylistFolder("/South/", "north"))
        ownPlaylist("owned-in", "/North/")
        assertEquals(NAME_IN_USE, db.movePlaylistFolderResult("/North/", "/South/"))
        assertEquals(DESTINATION_MISSING, db.movePlaylistFolderResult("/North/", "/Missing/"))
        assertEquals(SOURCE_MISSING, db.movePlaylistFolderResult("/Missing/", "/Spare/"))
        assertEquals(NAME_IN_USE, db.renamePlaylistFolderResult("/North/", "South"))
        assertEquals("/North/", playlistPath("owned-in"))
        assertEquals(setOf("/North/", "/South/", "/South/north/", "/Spare/"), paths())
    }

    @Test
    fun moveToOwnDescendantAndRootDeletionAreRejected() {
        seed("/North/")
        assertTrue(db.createPlaylistFolder("/North/", "Child"))
        val before = paths()
        assertEquals(INVALID, db.movePlaylistFolderResult("/North/", "/North/Child/"))
        assertEquals(INVALID, db.deletePlaylistFolderResult("/"))
        assertEquals(before, paths())
    }

    @Test
    fun exactDestinationReceivesSubtreeAndExistingMembersOnlyOnce() {
        seed("/North/", "South")
        assertTrue(db.createPlaylistFolder("/North/", "Child"))
        ownPlaylist("owned-in", "/North/Child/")
        ownPlaylist("other", "/South/")
        val before = db.exactLocalPlaylistOccurrences("owned-in")
        assertEquals(APPLIED, db.movePlaylistFolderResult("/North/", "/SOUTH/"))
        assertEquals(setOf("/South/", "/South/North/", "/South/North/Child/"), paths())
        assertEquals("/South/North/Child/", playlistPath("owned-in"))
        assertEquals("/South/", playlistPath("other"))
        assertEquals(before, db.exactLocalPlaylistOccurrences("owned-in"))
        assertEquals(UNCHANGED, db.movePlaylistFolderResult("/South/North/", "/South/"))
    }

    @Test
    fun deletingOnlyGroupingKeepsPlaylistsAndAllTheirOccurrences() {
        seed("/North/", "Northish")
        assertTrue(db.createPlaylistFolder("/North/", "Child"))
        ownPlaylist("direct", "/North/")
        ownPlaylist("nested", "/North/Child/")
        ownPlaylist("sibling", "/Northish/")
        val before = listOf("direct", "nested", "sibling").associateWith(db::exactLocalPlaylistOccurrences)
        assertEquals(APPLIED, db.deletePlaylistFolderResult("/nOrTh/"))
        assertEquals(setOf("/Northish/"), paths())
        assertEquals("/", playlistPath("direct"))
        assertEquals("/", playlistPath("nested"))
        assertEquals("/Northish/", playlistPath("sibling"))
        before.forEach { (id, entries) -> assertEquals(entries, db.exactLocalPlaylistOccurrences(id)) }
        assertEquals(SOURCE_MISSING, db.deletePlaylistFolderResult("/North/"))
    }

    @Test
    fun failureDuringSubtreeRelocationRollsBackNewFoldersAndPlaylistPathChanges() {
        seed("/North/", "South")
        assertTrue(db.createPlaylistFolder("/North/", "Child"))
        ownPlaylist("owned-in", "/North/Child/")
        db.openHelper.writableDatabase.execSQL(
            """CREATE TRIGGER reject_owned_fixture_move BEFORE UPDATE OF path ON playlist
               WHEN OLD.id = 'owned-in' BEGIN SELECT RAISE(ABORT, 'fixture path failure'); END"""
        )
        val pathsBefore = paths()
        val before = db.exactLocalPlaylistOccurrences("owned-in")
        assertNotNull(runCatching { db.movePlaylistFolderResult("/North/", "/South/") }.exceptionOrNull())
        assertEquals(pathsBefore, paths())
        assertEquals("/North/Child/", playlistPath("owned-in"))
        assertEquals(before, db.exactLocalPlaylistOccurrences("owned-in"))
    }

    @Test
    fun competingCreatesHaveOnlyOneActualSuccess() = runBlocking {
        seed("/North/")
        val start = CompletableDeferred<Unit>()
        val jobs = listOf("Child", "child").map { name ->
            async(Dispatchers.IO) { start.await(); db.createPlaylistFolderResult("/nORTH/", name) }
        }
        start.complete(Unit)
        assertEquals(setOf(APPLIED, NAME_IN_USE), jobs.awaitAll().toSet())
        assertEquals(2, paths().size)
        assertEquals(1, paths().count { it.equals("/North/Child/", ignoreCase = true) })
    }

    @Test
    fun restoredBreadcrumbUsesNearestSurvivingPageAndKeepsVisibleImplicitAncestors() {
        val real = listOf("/North/", "/North/Deep/Child/", "/South/")
        assertEquals("/North/", PlaylistFolders.existingPage("/NORTH/", real))
        assertEquals("/North/", PlaylistFolders.existingPage("/North/Removed/Old/", real))
        assertEquals("/North/Deep/", PlaylistFolders.existingPage("/North/Deep/", real))
        assertEquals("/", PlaylistFolders.existingPage("/Removed/Old/", real))
    }

    @Test
    fun delayedFormFromAnotherNavigationRequestDoesNotOwnTheNewPage() {
        assertTrue(PlaylistFolders.ownsPage("/North/", "/North/", "/North/", "/North/"))
        assertTrue(PlaylistFolders.ownsPage("/North/", "/North/", "/north/", "/north/"))
        assertFalse(PlaylistFolders.ownsPage("/North/", "/North/", "/North/", "/South/"))
        assertFalse(PlaylistFolders.ownsPage("/North/", "/South/", "/South/", "/South/"))
        assertFalse(PlaylistFolders.ownsPage("/North/", null, null, "/North/"))
    }

    private fun seed(main: String, vararg others: String) {
        (listOf(PlaylistFolders.name(main)) + others).forEach {
            assertEquals(APPLIED, db.createPlaylistFolderResult("/", it))
        }
    }

    private fun ownPlaylist(id: String, path: String) {
        db.insert(PlaylistEntity(id = id, name = id, isLocal = true, path = path))
        db.insert(PlaylistSongMap(playlistId = id, songId = "owned-a", position = 0))
        db.insert(PlaylistSongMap(playlistId = id, songId = "owned-a", position = 1))
    }

    private fun playlistPath(id: String) = requireNotNull(db.localOccurrenceOrderOwner(id)).path
    private fun paths() = db.playlistFolderPaths().toSet()
}
