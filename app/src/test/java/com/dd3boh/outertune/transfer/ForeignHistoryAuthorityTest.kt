package com.dd3boh.outertune.transfer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForeignHistoryAuthorityTest {
    private val a = remote("abcdefghijk")
    private val b = remote("lmnopqrstuv")
    private val c = remote("WXYZabcdefg")
    private val d = remote("123456789ab")

    @Test
    fun categorySelectionUsesTheSameReviewedRecordsAndSeparatesExistingFromMissing() = runBlocking {
        val doc = document(listOf(a), listOf(b, c))
        val rows = listOf(event(a, "old"), event(b, "new-already-known-track"), event(c, "playlist-only"))
        val reviewed = staged(doc)
        val auth = ForeignHistoryAuthority.capture(rows, setOf(a.stableId, b.stableId), emptySet(), setOf("old"), reviewed)
        assertEquals(ForeignHistoryReview(3, 2, 1, 0, 0), auth.review(library = true, playlists = true))
        assertEquals(ForeignHistoryReview(3, 1, 1, 1, 0), auth.review(library = true, playlists = false))
        assertEquals(listOf(rows[1]), auth.selected(library = true, playlists = false))
        assertEquals(rows.drop(1), auth.selected(library = false, playlists = true))
    }

    @Test
    fun onlyHistoryOptInUsesItsCurrentCategoriesAndAReviewedCopyCannotWidenItself() = runBlocking {
        val doc = document(listOf(a), listOf(c))
        val rows = listOf(event(a, "present"), event(c, "playlist-only"))
        val reviewed = staged(doc)
        val auth = ForeignHistoryAuthority.capture(rows, setOf(a.stableId), emptySet(), emptySet(), reviewed)
        val original = TransferImportPreview(doc, reviewed, foreignSource = "Owned", foreignHistory = rows, historyAuthority = auth)
        assertTrue(original.selectedHistory().isEmpty())
        assertEquals(2, original.reviewHistory().available)
        val narrowed = original.foreignCategories(library = true, playlists = false, history = true)
        assertEquals(listOf(rows[0]), narrowed.selectedHistory())
        assertEquals(listOf(rows[0]), narrowed.foreignCategories(library = true, playlists = true, history = true).selectedHistory())
        assertEquals(rows, original.foreignCategories(library = true, playlists = true, history = true).selectedHistory())
        assertTrue(narrowed.foreignCategories(library = true, playlists = false, history = false).selectedHistory().isEmpty())
    }

    @Test
    fun aLocalIdCollisionAndRepeatedRowsNeverInflateTheHistoryPlan() = runBlocking {
        val doc = document(listOf(a, c, d), listOf(c))
        val unavailable = event(b, "metadata-not-in-review")
        val good = event(c, "same-reviewed-record")
        val rows = listOf(event(a, "prior"), good, good, event(d, "local-id"), unavailable)
        val auth = ForeignHistoryAuthority.capture(rows, emptySet(), setOf(d.stableId), setOf("prior"), staged(doc))
        assertEquals(ForeignHistoryReview(5, 1, 1, 2, 1), auth.review(library = true, playlists = true))
        assertEquals(listOf(good), auth.selected(library = true, playlists = true))
        assertEquals(listOf(good), auth.selected(library = false, playlists = true))
        assertEquals(ForeignHistoryReview(5, 0, 1, 3, 1), auth.review(library = false, playlists = false))
    }

    private fun remote(id: String) = TransferTrack(TrackSource.YOUTUBE, id, "Own $id")
    private fun event(track: TransferTrack, key: String) = ForeignHistoryRow(track.stableId, 1797796800123L, 6193, key, 1797796800123L)
    private fun document(library: List<TransferTrack>, playlist: List<TransferTrack>) =
        TransferDocument(library, listOf(TransferPlaylist("owned-test", "Owned", playlist)))
    private fun staged(doc: TransferDocument) = TransferStaging.stage(doc, emptySet(), emptySet())
}
