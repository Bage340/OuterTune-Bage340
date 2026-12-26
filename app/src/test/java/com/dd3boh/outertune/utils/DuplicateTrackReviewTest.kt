package com.dd3boh.outertune.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateTrackReviewTest {
    private fun track(
        id: String,
        title: String = "Recording",
        artists: List<DuplicateReviewArtist> = listOf(DuplicateReviewArtist("artist", "Artist")),
        duration: Int = 100,
        local: Boolean = false,
        path: String? = null,
    ) = DuplicateReviewTrack(id, title, artists, duration, local, path)

    @Test fun metadataCandidatesKeepUnicodeCreditOrderAndStableIdentity() = runBlocking {
        val credits = listOf(DuplicateReviewArtist("artist", "Artist"), DuplicateReviewArtist(null, "Guest"))
        val first = track("one", " Ｒｅｃｏｒｄｉｎｇ\u00a0 ", credits, 100)
        val second = track("two", "recording", credits.reversed(), 102, local = true)
        val original = listOf(first, second)
        val result = reviewDuplicateTrackCandidates(original)
        val group = result.groups.single()
        assertEquals(DuplicateReviewReason.METADATA_SIMILARITY, group.reason)
        assertEquals(listOf("one", "two"), group.songIds)
        assertEquals(100, group.minDurationSeconds)
        assertEquals(102, group.maxDurationSeconds)
        assertEquals(2, result.reviewedTrackCount)
        assertEquals(result, reviewDuplicateTrackCandidates(original.reversed()))
        assertEquals(listOf(first, second), original)
    }

    @Test fun differentArtistsKnownIdNamesakesAndVersionsAreNotMerged() = runBlocking {
        val original = track("original")
        val variants = listOf(track("other-artist", artists = listOf(DuplicateReviewArtist("different", "Artist"))),
            track("different-name", artists = listOf(DuplicateReviewArtist(null, "Other"))),
            track("live", title = "Recording (Live)"), track("remix", title = "Recording (Remix)"),
            track("clean", title = "Recording (Clean)"), track("acoustic", title = "Recording (Acoustic)"))
        assertTrue(reviewDuplicateTrackCandidates(listOf(original) + variants).groups.isEmpty())
    }

    @Test fun durationClustersAreAnchoredAndUnknownDurationIsNotAUniversalMatch() = runBlocking {
        val result = reviewDuplicateTrackCandidates(listOf(track("first", duration = 100),
            track("second", duration = 102), track("third", duration = 104), track("unknown", duration = -1),
            track("zero", duration = 0)))
        assertEquals(listOf("first", "second"), result.groups.single().songIds)
        assertEquals(2, result.metadataUnreviewableTrackCount)
        assertFalse(result.groups.any { "third" in it.songIds || "unknown" in it.songIds })
    }

    @Test fun storedLocalReferenceIsExactAndDoesNotClaimFileByteIdentity() = runBlocking {
        val result = reviewDuplicateTrackCandidates(listOf(
            track("one", "First", duration = -1, local = true, path = "content://provider/tree/A"),
            track("two", "Second", duration = -1, local = true, path = "content://provider/tree/A"),
            track("case", "Third", duration = -1, local = true, path = "content://provider/tree/a"),
            track("remote", "Remote", duration = -1, path = "content://provider/tree/A"),
            track("missing", "Missing", duration = -1, local = true)))
        val group = result.groups.single()
        assertEquals(DuplicateReviewReason.STORED_LOCAL_REFERENCE, group.reason)
        assertEquals(listOf("one", "two"), group.songIds)
        assertEquals(null, group.minDurationSeconds)
        assertEquals(5, result.metadataUnreviewableTrackCount)
    }

    @Test fun repeatedMembershipRowsCountOnceAndConflictingIdentityIsRejected() = runBlocking<Unit> {
        val repeated = track("one")
        val result = reviewDuplicateTrackCandidates(listOf(repeated, track("two"), repeated))
        assertEquals(2, result.reviewedTrackCount)
        assertEquals(listOf("one", "two"), result.groups.single().songIds)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { reviewDuplicateTrackCandidates(listOf(repeated, repeated.copy(title = "Different"))) }
        }
    }

    @Test fun blankMetadataIsUnreviewableButUnknownArtistNamesCanBePossibleCandidates() = runBlocking {
        val result = reviewDuplicateTrackCandidates(listOf(track("unknown-one", artists = listOf(DuplicateReviewArtist(null, "Guest"))),
            track("unknown-two", artists = listOf(DuplicateReviewArtist(null, " guest ")), local = true),
            track("blank-title", title = " "), track("no-credits", artists = emptyList()),
            track("blank-credit", artists = listOf(DuplicateReviewArtist(null, " ")))))
        assertEquals(listOf("unknown-one", "unknown-two"), result.groups.single().songIds)
        assertEquals(3, result.metadataUnreviewableTrackCount)
    }

    @Test fun boundedOutputReportsFullMembershipAndOmittedGroups() = runBlocking {
        val tracks = listOf(track("a1", "A"), track("a2", "A"), track("a3", "A"),
            track("b1", "B"), track("b2", "B"))
        val result = reviewDuplicateTrackCandidates(tracks, maxGroups = 1, maxMembersPerGroup = 2)
        assertEquals(1, result.groups.size)
        assertEquals(3, result.groups.single().totalMemberCount)
        assertEquals(2, result.groups.single().songIds.size)
        assertEquals(1, result.omittedGroupCount)
        assertEquals(result, reviewDuplicateTrackCandidates(tracks.reversed(), 1, 2))
    }

    @Test fun inputAndCreditBudgetsRejectBeforeUnboundedCopying() = runBlocking<Unit> {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { reviewDuplicateTrackCandidates(List(100001) { track("$it") }) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { reviewDuplicateTrackCandidates(listOf(track("credits", artists = List(101) { DuplicateReviewArtist("$it", "$it") }))) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                val credits = List(100) { DuplicateReviewArtist("$it", "$it") }
                reviewDuplicateTrackCandidates(List(3001) { track("$it", artists = credits) })
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { reviewDuplicateTrackCandidates(listOf(track(""))) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { reviewDuplicateTrackCandidates(emptyList(), maxGroups = 0) }
        }
    }

    @Test fun fiftyThousandRowsAreReviewedWithBoundedOutputWithoutAllPairs() = runBlocking {
        val rows = (0 until 50000).map { track("song-$it", "Recording ${it / 5}", duration = 100 + it % 2) }
        val result = reviewDuplicateTrackCandidates(rows)
        assertEquals(50000, result.reviewedTrackCount)
        assertEquals(1000, result.groups.size)
        assertEquals(9000, result.omittedGroupCount)
        assertTrue(result.groups.all { it.totalMemberCount == 5 && it.songIds.size == 5 })
    }

    @Test fun cancellationDuringInputTraversalStopsTheReview() = runBlocking {
        lateinit var reviewJob: Job
        var visited = 0
        val rows = object : AbstractList<DuplicateReviewTrack>() {
            override val size = 50000
            override fun get(index: Int): DuplicateReviewTrack {
                visited++
                if (visited == 1000) reviewJob.cancel(CancellationException("Owned review cancellation"))
                return track("song-$index")
            }
        }
        reviewJob = launch(start = CoroutineStart.LAZY) { reviewDuplicateTrackCandidates(rows) }
        reviewJob.start()
        reviewJob.join()
        assertTrue(reviewJob.isCancelled)
        assertTrue(visited in 1000..1002)
    }
}
