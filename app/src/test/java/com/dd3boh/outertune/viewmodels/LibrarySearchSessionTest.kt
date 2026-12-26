package com.dd3boh.outertune.viewmodels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibrarySearchSessionTest {
    @Test fun wildcardAndSlashAreLiteralWhileOrdinaryLettersAndUnicodeStayUnchanged() {
        assertEquals("%OT\\%\\_\\\\ È's%", literalLibraryPattern("OT%_\\ È's"))
        assertEquals("%a\\%%", literalLibraryPattern("a%"))
        assertEquals("%Jazz%", literalLibraryPattern("Jazz"))
    }

    @Test fun clearAndRetypeSameTextCannotReviveAnEarlierCandidate() {
        val s = LibrarySearchSession()
        val owner = Any()
        s.submit(LibrarySearchInput("owned", owner, 1))
        val first = s.request.value
        assertTrue(s.accepts(first))
        s.submit(LibrarySearchInput("", owner, 2))
        assertFalse(s.accepts(first))
        s.submit(LibrarySearchInput("owned", owner, 3))
        assertFalse(s.accepts(first))
        assertTrue(s.accepts(s.request.value))
    }

    @Test fun oldFilterResultCannotBeAppliedUnderTheNewTabEvenForIdenticalText() {
        val s = LibrarySearchSession()
        s.submit(LibrarySearchInput("same", Any(), 1))
        val all = s.request.value
        s.choose(LocalFilter.PLAYLIST)
        assertFalse(s.accepts(all))
        assertEquals("same", s.request.value.input?.text)
        assertEquals(LocalFilter.PLAYLIST, s.request.value.filter)
    }

    @Test fun oldObserverCannotCloseANewerExactInputWithinTheSameSearchOwner() {
        val s = LibrarySearchSession()
        val window = Any()
        val previous = LibrarySearchInput("prior", window, 1)
        val next = LibrarySearchInput("current", window, 2)
        s.submit(previous)
        s.submit(next)
        s.stop(previous)
        assertEquals(next, s.request.value.input)
        s.stop(next)
        assertNull(s.request.value.input)
    }

    @Test fun rotatedOrReopenedSearchRequiresTheSpecificNewOwnerEvenWithEqualTextAndRevision() {
        val s = LibrarySearchSession()
        val initial = LibrarySearchInput("same", Any(), 1)
        s.submit(initial)
        val old = s.request.value
        val reopened = LibrarySearchInput("same", Any(), 1)
        s.submit(reopened)
        s.stop(initial)
        assertFalse(s.accepts(old))
        assertEquals(reopened, s.request.value.input)
    }

    @Test fun focusedDuplicateSubmissionAndSameFilterDoNotStartAnotherRequest() {
        val s = LibrarySearchSession()
        val one = LibrarySearchInput("%", Any(), 4)
        s.submit(one)
        val exact = s.request.value
        s.submit(one)
        s.choose(LocalFilter.ALL)
        assertSame(exact, s.request.value)
    }

    @Test fun retriesApplyOnlyToTheExactRequestThatFailed() {
        val s = LibrarySearchSession()
        val owner = Any()
        s.submit(LibrarySearchInput("_A", owner, 1))
        val old = s.request.value
        s.choose(LocalFilter.ARTIST)
        s.retry(old)
        assertEquals(0L, s.request.value.retryRevision)
        val current = s.request.value
        s.retry(current)
        assertFalse(s.accepts(current))
        assertEquals(1L, s.request.value.retryRevision)
    }

    @Test fun delayedCandidateActionIsRejectedAfterChangingTheExactSearchIntent() = runBlocking {
        val s = LibrarySearchSession()
        val owner = Any()
        s.submit(LibrarySearchInput("old", owner, 1))
        val old = s.request.value
        val later = CompletableDeferred<Unit>()
        var applied = false
        val held = launch { later.await(); applied = s.accepts(old) }
        s.submit(LibrarySearchInput("new", owner, 2))
        later.complete(Unit)
        held.join()
        assertFalse(applied)
        assertTrue(s.accepts(s.request.value))
    }

    @Test fun distinctTypedGroupsNeverHideAnArtistOrPlaylistSharingARawIdWithASong() {
        data class Row(val kind: LocalFilter, val id: String, val label: String)
        val first = Row(LocalFilter.SONG, "id", "title hit")
        val duplicateViaArtist = Row(LocalFilter.SONG, "id", "artist hit")
        val artist = Row(LocalFilter.ARTIST, "id", "artist")
        val playlist = Row(LocalFilter.PLAYLIST, "id", "playlist")
        val another = Row(LocalFilter.SONG, "id2", "another")
        val result = distinctLibraryRows(listOf(first, artist, duplicateViaArtist, playlist, another), Row::kind, Row::id)
        assertEquals(listOf(first, another), result[LocalFilter.SONG])
        assertEquals(listOf(artist), result[LocalFilter.ARTIST])
        assertEquals(listOf(playlist), result[LocalFilter.PLAYLIST])
    }
}
