package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.utils.PreparedRestoreArchive
import com.dd3boh.outertune.utils.RestoreArchiveOverview
import com.dd3boh.outertune.utils.RestoreFileWitness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PreviewRestoreSelectionTest {
    private fun archive(name: String) = PreparedRestoreArchive(
        database = File("owned-restore-$name.db"),
        settings = null,
        overview = RestoreArchiveOverview(13, 2, 2, 25, false),
        databaseWitness = RestoreFileWitness(0, byteArrayOf()),
        settingsWitness = null,
    )

    @Test
    fun cancelDuringReadCannotBecomeReadyOrConfirm() {
        val selection = PreviewRestoreSelection()
        val pick = checkNotNull(selection.startPick())
        assertTrue(selection.isReading(pick.reading))
        assertNull(selection.confirm(pick.reading.request))
        assertNull(selection.dismiss(pick.reading.request))
        assertFalse(selection.prepared(pick.reading, archive("cancelled")))
        selection.unavailable(pick.reading)
        assertNull(selection.stage.value)
    }

    @Test
    fun newerSelectionRetiresOnlyOldStageAndCannotBeChangedByLateCallbacks() {
        val selection = PreviewRestoreSelection()
        val a = checkNotNull(selection.startPick())
        val b = checkNotNull(selection.startPick())
        assertFalse(selection.prepared(a.reading, archive("late")))
        selection.cancelReading(a.reading)
        selection.unavailable(a.reading)
        assertSame(b.reading, selection.stage.value)
        val bArchive = archive("current")
        assertTrue(selection.prepared(b.reading, bArchive))
        val c = checkNotNull(selection.startPick())
        assertSame(bArchive, c.retired)
        assertNull(selection.dismiss(b.reading.request))
        assertNull(selection.confirm(b.reading.request))
        assertSame(c.reading, selection.stage.value)
    }

    @Test
    fun cancelOfReadyReturnsOnlyThatArchiveAndInvalidatesItsConfirmation() {
        val selection = PreviewRestoreSelection()
        val pick = checkNotNull(selection.startPick())
        val prepared = archive("ready")
        assertTrue(selection.prepared(pick.reading, prepared))
        assertSame(prepared, selection.dismiss(pick.reading.request))
        assertNull(selection.confirm(pick.reading.request))
        assertNull(selection.stage.value)
    }

    @Test
    fun applyClaimsTheExactReadyPointerOnceAndBlocksAnotherPickUntilResolved() {
        val selection = PreviewRestoreSelection()
        val pick = checkNotNull(selection.startPick())
        val prepared = archive("approved")
        assertTrue(selection.prepared(pick.reading, prepared))
        val commit = checkNotNull(selection.confirm(pick.reading.request))
        assertSame(prepared, commit.archive)
        assertNull(selection.confirm(pick.reading.request))
        assertNull(selection.startPick())
        assertNull(selection.dismiss(pick.reading.request))
        selection.cannotApply(commit.applying)
        assertEquals(RestoreReviewStage.Unavailable(pick.reading.request), selection.stage.value)
        assertNull(selection.confirm(pick.reading.request))
        val next = checkNotNull(selection.startPick())
        selection.cannotApply(commit.applying)
        assertSame(next.reading, selection.stage.value)
    }
}
