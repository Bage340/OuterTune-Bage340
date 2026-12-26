package com.dd3boh.outertune.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisibleSelectionTest {
    private data class Entry(val id: Int, val title: String)

    private val firstA = Entry(10, "A")
    private val hiddenB = Entry(30, "B")
    private val secondA = Entry(20, "A")

    @Test
    fun selectingSecondRepeatDoesNotSelectFirstOrLegacyTrackKey() {
        val scope = VisibleSelection(listOf(firstA, secondA)) { playlistOccurrenceKey(it.id) }

        assertEquals(2, scope.size)
        assertEquals(listOf(secondA), scope.selectedRows(listOf(playlistOccurrenceKey(secondA.id))))
        assertTrue(scope.selectedRows(listOf("A")).isEmpty())
    }

    @Test
    fun selectAllUsesOnlyVisibleOccurrencesInDisplayOrder() {
        val ordered = listOf(firstA, hiddenB, secondA)
        fun scope(rows: List<Entry>) = VisibleSelection(rows) { playlistOccurrenceKey(it.id) }
        val filtered = scope(ordered.filter { it.title == "A" })
        val unfiltered = scope(ordered)

        assertEquals(listOf(playlistOccurrenceKey(10), playlistOccurrenceKey(20)), filtered.allKeys())
        assertEquals(listOf(firstA, secondA), filtered.selectedRows(unfiltered.allKeys()))
        assertEquals(ordered, unfiltered.selectedRows(unfiltered.allKeys().reversed()))
    }

    @Test
    fun nestedFolderResultIsSelectableAndUnshownRowsNeverReachPayload() {
        val parent = "own-parent"
        val child = "own-nested-child"
        val neighbor = "different-folder"
        val scope = VisibleSelection(listOf(child, parent)) { it }

        assertEquals(2, scope.size)
        assertEquals(listOf(child), scope.selectedRows(listOf(neighbor, child)))
        assertEquals(listOf(child, parent), scope.selectedRows(listOf(parent, child, child, neighbor)))
        assertTrue(scope.selectedRows(emptyList()).isEmpty())
    }

    @Test
    fun delayedOldResultsDoNotReappearEvenAfterReturningToSameSearchText() {
        val a = VisibleSelectionScope("/owned/folder", "alpha")
        val b = a.copy(query = "beta")
        val original = VisibleRowsRequest(a)
        val newer = VisibleRowsRequest(b)
        val repeated = VisibleRowsRequest(a)
        val oldResult = VisibleRowsResult(original, listOf("old Alpha"))
        val newResult = VisibleRowsResult(newer, listOf("Beta"))
        val currentResult = VisibleRowsResult(repeated, listOf("new Alpha"))

        assertEquals(listOf("old Alpha"), oldResult.rowsFor(original))
        assertTrue(oldResult.rowsFor(newer).isEmpty())
        assertTrue(oldResult.rowsFor(repeated).isEmpty())
        assertTrue(newResult.rowsFor(repeated).isEmpty())
        assertEquals(listOf("new Alpha"), currentResult.rowsFor(repeated))
    }

    @Test
    fun emptyPendingOrNewOwnerCannotActOnEarlierSelection() {
        val originalScope = VisibleSelectionScope("/owned/one", "clip")
        val otherScope = originalScope.copy(owner = "/owned/two")
        val old = VisibleRowsResult(VisibleRowsRequest(originalScope), listOf("old Clip"))
        val empty = VisibleSelection(old.rowsFor(VisibleRowsRequest(otherScope))) { it }

        assertEquals(0, empty.size)
        assertTrue(empty.allKeys().isEmpty())
        assertTrue(empty.selectedRows(listOf("old Clip")).isEmpty())
        assertNotEquals(originalScope, otherScope)
        assertNotEquals(originalScope.copy(query = ""), originalScope.copy(query = null))
    }
}
