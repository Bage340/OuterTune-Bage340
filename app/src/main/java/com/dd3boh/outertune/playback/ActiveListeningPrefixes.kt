package com.dd3boh.outertune.playback

import com.dd3boh.outertune.db.ListeningPrefixTicket
import kotlinx.coroutines.Deferred
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Main-looper state for measurements from the existing Media3 analytics listener only. */
internal class ActiveListeningPrefixes(
    private val open: (String) -> ListeningPrefixTicket?,
    private val write: (ListeningPrefixTicket, MeasuredListeningPrefix) -> Deferred<Boolean>,
    private val abandon: (ListeningPrefixTicket) -> Unit,
) {
    internal class Occurrence(val ticket: ListeningPrefixTicket, val activatedElapsedMs: Long) {
        var lastRequestedMs: Long = 0
    }

    private val owned = LinkedHashMap<String, Occurrence>()
    private var inFlight: Deferred<Boolean>? = null

    fun activate(id: String, songId: String, activatedElapsedMs: Long) {
        if (id.isBlank() || songId.isBlank() || activatedElapsedMs < 0 || id in owned || owned.size >= MAX_SESSIONS) return
        open(songId)?.let { owned[id] = Occurrence(it, activatedElapsedMs) }
    }

    fun sample(id: String, songId: String, startedElapsedMs: Long, measuredMs: Long, epoch: Long, zone: ZoneId) {
        val occurrence = owned[id] ?: return
        if (inFlight?.isCompleted == false || occurrence.ticket.songId != songId || startedElapsedMs < 0 ||
            measuredMs < SAMPLE_INTERVAL_MS || measuredMs <= occurrence.lastRequestedMs
        ) return
        occurrence.lastRequestedMs = measuredMs
        inFlight = write(occurrence.ticket, MeasuredListeningPrefix(
            songId, measuredMs, epoch, LocalDateTime.ofInstant(Instant.ofEpochMilli(epoch), zone),
            minOf(startedElapsedMs, occurrence.activatedElapsedMs),
        ))
    }

    fun complete(id: String, songId: String?): Occurrence? {
        val occurrence = owned.remove(id) ?: return null
        if (occurrence.ticket.songId == songId) return occurrence
        abandon(occurrence.ticket)
        return null
    }

    fun retire() {
        owned.values.forEach { abandon(it.ticket) }
        owned.clear()
    }

    internal companion object {
        const val SAMPLE_INTERVAL_MS = 2_500L
        private const val MAX_SESSIONS = 3
    }
}
