package com.dd3boh.outertune.ui.player

import com.dd3boh.outertune.ui.component.VisibleSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueDisplayRowTest {
    private val firstA = row(0, "A", "A-first")
    private val hiddenB = row(1, "B", "B-only")
    private val secondA = row(2, "A", "A-second")
    private val full = listOf(firstA, hiddenB, secondA)

    @Test
    fun onlyVisibleBResolvesOriginalSecondRowRatherThanCompactFirstRow() {
        val filtered = full.filter { it.item == "B" }
        assertEquals(1, filtered.size)
        assertEquals(1, resolveQueueRowIndex(filtered[0], true) { full.getOrNull(it)?.occurrence })
    }

    @Test
    fun duplicateVisibleAResolvesThirdQueueOccurrence() {
        val filtered = full.filter { it.item == "A" }
        assertNotEquals(filtered[0].key, filtered[1].key)
        assertEquals(2, resolveQueueRowIndex(filtered[1], true) { full.getOrNull(it)?.occurrence })
        val scope = VisibleSelection(filtered) { it.key }
        assertEquals(listOf(secondA), scope.selectedRows(listOf(secondA.key)))
        assertEquals(listOf(firstA, secondA), scope.selectedRows(listOf(secondA.key, hiddenB.key, firstA.key)))
    }

    @Test
    fun omittedDisplayMetadataCannotRenumberLaterTimelineWindows() {
        val rowsWithMetadata = listOf(firstA, secondA)
        assertEquals(2, resolveQueueRowIndex(rowsWithMetadata[1], true) {
            if (it == secondA.originalIndex) secondA.occurrence else null
        })
        assertNull(resolveQueueRowIndex(rowsWithMetadata[1], true) { null })
    }

    @Test
    fun sameSongAtChangedUidOrMovedIndexDoesNotPassOldClosure() {
        val live = listOf(secondA, hiddenB, firstA)
        assertNull(resolveQueueRowIndex(secondA, true) { live.getOrNull(it)?.occurrence })
        assertNull(resolveQueueRowIndex(secondA, true) { row(2, "A", "new uid").occurrence })
        assertNull(resolveQueueRowIndex(secondA, true) { row(2, "B", "A-second").occurrence })
    }

    @Test
    fun changedQueueOwnerOrSearchScopeDeclinesBeforeAnyTimelineLookup() {
        var calls = 0
        assertNull(resolveQueueRowIndex(secondA, false) { calls++; secondA.occurrence })
        assertEquals(0, calls)
        assertEquals(2, resolveQueueRowIndex(secondA, true) { calls++; secondA.occurrence })
        assertEquals(1, calls)
    }

    @Test
    fun detachedIdenticalValueMustBeSameQueueOccurrenceInstance() {
        data class Track(val name: String)
        val original = Track("A")
        val duplicate = original.copy()
        fun occurrence(track: Track) = QueueRowOccurrence("A", QueueDetachedOccurrence(track))
        val row = QueueDisplayRow(2, occurrence(original), original)
        assertEquals(original, duplicate)
        assertEquals(2, resolveQueueRowIndex(row, true) { occurrence(original) })
        assertNull(resolveQueueRowIndex(row, true) { occurrence(duplicate) })
    }

    @Test
    fun queueStructureControlsAreDisabledForFilteredOrIncompleteOrReadOnlyViews() {
        assertTrue(mayEditQueueRows(false, false, false, false, true))
        assertFalse(mayEditQueueRows(true, false, false, false, true))
        assertFalse(mayEditQueueRows(false, true, false, false, true))
        assertFalse(mayEditQueueRows(false, false, true, false, true))
        assertFalse(mayEditQueueRows(false, false, false, true, true))
        assertFalse(mayEditQueueRows(false, false, false, false, false))
    }

    private fun row(index: Int, title: String, uid: String) =
        QueueDisplayRow(index, QueueRowOccurrence(title, QueueTimelineOccurrence(uid)), title)
}
