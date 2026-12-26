package com.dd3boh.outertune.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryExportSessionTest {
    private val first = LibraryExportTarget.Playlist("playlist-A", "First")
    private val other = LibraryExportTarget.Playlist("playlist-B", "Other")

    @Test
    fun pickerRetainsExactOriginalTargetWhileTheOriginatingUiCanDisappear() {
        val session = LibraryExportSession()
        assertTrue(session.offer(first))
        val task = requireNotNull(session.choose(TransferFormat.JSON))
        assertEquals("First.json", task.suggestedFileName)
        assertSame(first, task.target)
        // The source composable can disappear or request a new list; the pending operation is activity-owned.
        session.dismissChoice()
        assertFalse(session.offer(other))
        assertNull(session.choose(TransferFormat.CSV))
        assertEquals(LibraryExportState.Waiting(task), session.state)

        val result = session.receive(TransferFormat.JSON, hasDocument = true) as LibraryExportResult.Write
        assertSame(task, result.task)
        assertSame(first, result.task.target)
        assertFalse(session.offer(other))
        assertTrue(session.finish(task))
        assertEquals(LibraryExportState.Idle, session.state)
    }

    @Test
    fun mismatchedAndDuplicateResultsCannotStartOrFinishAnExport() {
        val session = LibraryExportSession()
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.JSON, hasDocument = true))
        assertTrue(session.offer(first))
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.JSON, hasDocument = true))
        val task = requireNotNull(session.choose(TransferFormat.JSON))
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.CSV, hasDocument = true))
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.M3U8, hasDocument = false))
        assertEquals(LibraryExportState.Waiting(task), session.state)
        assertEquals(LibraryExportResult.Write(task), session.receive(TransferFormat.JSON, hasDocument = true))
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.JSON, hasDocument = true))
        assertFalse(session.finish(LibraryExportTask(first, TransferFormat.JSON)))
        assertEquals(LibraryExportState.Writing(task), session.state)
        assertTrue(session.finish(task))
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.JSON, hasDocument = true))
    }

    @Test
    fun cancellationClearsTheConfirmedExportWithoutAWriteAndTheNextTargetIsIndependent() {
        val session = LibraryExportSession()
        assertTrue(session.offer(first))
        val cancelled = requireNotNull(session.choose(TransferFormat.JSON))
        assertEquals(LibraryExportResult.Cancelled, session.receive(TransferFormat.JSON, hasDocument = false))
        assertFalse(session.finish(cancelled))
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.JSON, hasDocument = true))
        assertTrue(session.offer(other))
        val next = requireNotNull(session.choose(TransferFormat.CSV))
        assertEquals("Other.csv", next.suggestedFileName)
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.JSON, hasDocument = true))
        assertEquals(LibraryExportResult.Write(next), session.receive(TransferFormat.CSV, hasDocument = true))
        assertSame(other, next.target)
    }

    @Test
    fun aRestoredResultWithoutItsTargetCannotWriteAndMakesAFreshSelectionPossible() {
        val session = LibraryExportSession(restoredFormat = TransferFormat.CSV)
        assertEquals(LibraryExportState.Orphaned(TransferFormat.CSV), session.state)
        assertFalse(session.offer(other))
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.JSON, hasDocument = true))
        assertEquals(LibraryExportResult.Interrupted, session.receive(TransferFormat.CSV, hasDocument = true))
        assertEquals(LibraryExportState.Idle, session.state)
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.CSV, hasDocument = true))
        assertTrue(session.offer(other))
        val new = requireNotNull(session.choose(TransferFormat.CSV))
        assertSame(other, new.target)
        assertEquals(LibraryExportResult.Write(new), session.receive(TransferFormat.CSV, hasDocument = true))
    }

    @Test
    fun cancelFromTheRestoredPickerIsNotReportedAsAnExportFailure() {
        val session = LibraryExportSession(restoredFormat = TransferFormat.M3U8)
        assertEquals(LibraryExportResult.Cancelled, session.receive(TransferFormat.M3U8, hasDocument = false))
        assertEquals(LibraryExportState.Idle, session.state)
        assertTrue(session.offer(other))
    }

    @Test
    fun obsoleteLaunchFailureCannotReleaseTheCurrentPicker() {
        val session = LibraryExportSession()
        assertTrue(session.offer(first))
        val failed = requireNotNull(session.choose(TransferFormat.JSON))
        assertFalse(session.launchFailed(LibraryExportTask(first, TransferFormat.JSON)))
        assertTrue(session.launchFailed(failed))
        assertTrue(session.offer(other))
        val next = requireNotNull(session.choose(TransferFormat.JSON))
        assertFalse(session.launchFailed(failed))
        assertEquals(LibraryExportResult.Write(next), session.receive(TransferFormat.JSON, hasDocument = true))
    }

    @Test
    fun allThreeFormatsRemainAvailableForAnAlreadyLoadedSinglePlaylistWithoutChangingOrder() {
        val a = TransferTrack(TrackSource.LOCAL, "A", "A", emptyList(), null, 2, "/own/A.wav", false, false)
        val b = a.copy(stableId = "B", title = "B", localUri = "/own/B.wav")
        val original = TransferDocument(emptyList(), listOf(TransferPlaylist("A-B-A", "List", listOf(a, b, a))))
        for (format in TransferFormat.entries) {
            val session = LibraryExportSession()
            val target = LibraryExportTarget.Document(original, "List")
            assertTrue(session.offer(target))
            val task = requireNotNull(session.choose(format))
            assertEquals(LibraryExportResult.Write(task), session.receive(format, hasDocument = true))
            val exported = (task.target as LibraryExportTarget.Document).document
            assertSame(original, exported)
            assertEquals(listOf("A", "B", "A"), exported.playlists.single().tracks.map { it.stableId })
            assertEquals("List.${format.name.lowercase()}", task.suggestedFileName)
        }
    }

    @Test
    fun m3uRequiresOnePlaylistAndCancellingBeforeThePickerDoesNotSaveAnything() {
        val session = LibraryExportSession()
        assertTrue(session.offer(LibraryExportTarget.Library))
        assertNull(session.choose(TransferFormat.M3U8))
        session.dismissChoice()
        assertEquals(LibraryExportState.Idle, session.state)
        assertEquals(LibraryExportResult.Ignored, session.receive(TransferFormat.M3U8, hasDocument = true))

        assertTrue(session.offer(LibraryExportTarget.Document(TransferDocument(emptyList(), emptyList()), "Empty")))
        assertNull(session.choose(TransferFormat.M3U8))
        session.dismissChoice()
        assertTrue(session.offer(first))
        assertEquals("First.m3u8", requireNotNull(session.choose(TransferFormat.M3U8)).suggestedFileName)
    }

    @Test
    fun directFolderM3uKeepsThePreparedPayloadInTheOneActivityPickerSlot() {
        val session = LibraryExportSession()
        val encoded = byteArrayOf(1, 2, 3)
        val target = LibraryExportTarget.FolderM3u(encoded, "Selected".safeTransferFileName())
        assertTrue(session.offer(target))
        assertNull(session.choose(TransferFormat.JSON))
        assertNull(session.choose(TransferFormat.CSV))
        val task = requireNotNull(session.choose(TransferFormat.M3U8))
        assertEquals("Selected.m3u8", task.suggestedFileName)
        assertFalse(session.offer(other))
        assertNull(session.choose(TransferFormat.M3U8))
        val result = session.receive(TransferFormat.M3U8, hasDocument = true) as LibraryExportResult.Write
        assertSame(task, result.task)
        assertSame(encoded, (result.task.target as LibraryExportTarget.FolderM3u).encoded)
    }

    @Test
    fun cancellingFolderM3uDoesNotPoisonTheNextM3uPicker() {
        val session = LibraryExportSession()
        assertTrue(session.offer(LibraryExportTarget.FolderM3u(byteArrayOf(1), "Previous")))
        val cancelled = requireNotNull(session.choose(TransferFormat.M3U8))
        assertEquals(LibraryExportResult.Cancelled, session.receive(TransferFormat.M3U8, hasDocument = false))
        assertFalse(session.finish(cancelled))
        assertTrue(session.offer(other))
        val next = requireNotNull(session.choose(TransferFormat.M3U8))
        assertEquals(LibraryExportResult.Write(next), session.receive(TransferFormat.M3U8, hasDocument = true))
        assertSame(other, next.target)
    }
}
