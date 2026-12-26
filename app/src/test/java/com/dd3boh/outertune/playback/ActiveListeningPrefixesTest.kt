package com.dd3boh.outertune.playback

import com.dd3boh.outertune.db.ListeningPrefixTicket
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset

class ActiveListeningPrefixesTest {
    private val zone = ZoneId.of("UTC")
    private val epoch = 1_798_000_000_000L
    private val writes = ArrayList<Pair<ListeningPrefixTicket, MeasuredListeningPrefix>>()
    private val abandoned = ArrayList<ListeningPrefixTicket>()
    private var commit = CompletableDeferred<Boolean>()
    private var grant = true
    private val track = ActiveListeningPrefixes(
        open = { if (grant) ListeningPrefixTicket(5, it) else null },
        write = { token, value -> writes += token to value; commit },
        abandon = { abandoned.add(it) },
    )

    @Test fun ownRepeatOccurrencesOfTheSameSongHaveDifferentTicketsAndAnAtMostOneInFlightWrite() {
        track.activate("window-one", "A", 200)
        track.sample("window-one", "A", 100, 2_500, epoch, zone)
        repeat(400) { track.sample("window-one", "A", 100, 3_000L + it, epoch, zone) }
        track.activate("window-two", "A", 300)
        track.sample("window-two", "A", 300, 3_000, epoch, zone)
        assertEquals(1, writes.size)
        val first = writes.single()
        assertEquals(100L, first.second.occurrenceStartedElapsedMs)
        assertEquals(epoch, first.second.localEnd.toInstant(ZoneOffset.UTC).toEpochMilli())
        assertSame(first.first, checkNotNull(track.complete("window-one", "A")).ticket)
        assertNull(track.complete("window-one", "A"))
        commit.complete(true)
        commit = CompletableDeferred()
        track.sample("window-two", "A", 300, 3_000, epoch, zone)
        assertEquals(2, writes.size)
        assertNotSame(first.first, writes.last().first)
        assertEquals(3_000L, writes.last().second.measuredMs)
    }

    @Test fun wrongMediaOrMissingActiveIdentityNeverCreatesAValidMeasurement() {
        track.activate("active", "A", 12)
        track.sample("not-yet-active", "A", 10, 4_000, epoch, zone)
        track.sample("active", "B", 10, 4_000, epoch, zone)
        track.sample("active", "A", 10, 1_000, epoch, zone)
        assertTrue(writes.isEmpty())
        assertNull(track.complete("active", "B"))
        assertEquals(1, abandoned.size)
        track.sample("active", "A", 10, 4_000, epoch, zone)
        assertTrue(writes.isEmpty())
    }

    @Test fun privacyAdmissionFailureAndRetiringCannotLeaveAnotherSessionAuthorized() {
        grant = false
        track.activate("protected", "A", 20)
        track.sample("protected", "A", 20, 7_000, epoch, zone)
        grant = true
        assertNull(track.complete("protected", "A"))
        track.activate("new", "A", 50)
        track.retire()
        assertEquals(1, abandoned.size)
        assertNull(track.complete("new", "A"))
        assertTrue(writes.isEmpty())
    }
}
