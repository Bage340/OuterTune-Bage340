package com.dd3boh.outertune.playback

import android.content.Context
import com.dd3boh.outertune.constants.PauseListenHistoryKey
import com.dd3boh.outertune.constants.minPlaybackDurKey
import com.dd3boh.outertune.db.ListeningPrefixTicket
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Event
import com.dd3boh.outertune.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

internal data class ListeningHistoryPolicy(val paused: Boolean, val minimumPercent: Int)

internal data class CompletedListening(
    val songId: String,
    val measuredMs: Long,
    val durationMs: Long?,
    val explicitlyLeft: Boolean,
    val endedAtEpochMs: Long,
    val localEnd: LocalDateTime,
    val historyGeneration: Long,
    val occurrenceStartedElapsedMs: Long,
)

internal data class MeasuredListeningPrefix(
    val songId: String,
    val measuredMs: Long,
    val endedAtEpochMs: Long,
    val localEnd: LocalDateTime,
    val occurrenceStartedElapsedMs: Long,
)

/** Owns neither a player nor a recovery journal. Only one Room history writer persists measurements. */
@Singleton
internal class ListeningCompletionWriter(
    private val processScope: CoroutineScope,
    private val readPolicy: suspend () -> ListeningHistoryPolicy,
    private val enqueue: (Long, Event) -> Deferred<Boolean>?,
    private val privacyFence: ListeningHistoryPrivacyFence,
    private val enqueuePrefixSample: (ListeningPrefixTicket, Event) -> Deferred<Boolean>? = { _, _ -> null },
    private val enqueuePrefixFinal: (ListeningPrefixTicket, Event) -> Deferred<Boolean>? = { _, _ -> null },
    private val abandonPrefix: (ListeningPrefixTicket) -> Unit = {},
) {
    @Inject constructor(@ApplicationContext context: Context, database: MusicDatabase) : this(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        {
            val prefs = context.dataStore.data.first()
            ListeningHistoryPolicy(prefs[PauseListenHistoryKey] ?: false, prefs[minPlaybackDurKey] ?: 30)
        },
        database::enqueueMeasuredListening,
        listeningHistoryPrivacyFence,
        database::enqueueListeningPrefixSample,
        database::enqueueListeningPrefixFinal,
        database::abandonListeningPrefix,
    )

    // A missing/unavailable privacy preference must not cause a recording.
    private suspend fun allowedPolicy(): ListeningHistoryPolicy? = try {
        readPolicy().takeUnless { it.paused }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun sample(ticket: ListeningPrefixTicket, sample: MeasuredListeningPrefix): Deferred<Boolean> = processScope.async {
        if (sample.measuredMs <= 0L || ticket.songId != sample.songId || allowedPolicy() == null) return@async false
        val event = Event(
            songId = sample.songId, timestamp = sample.localEnd, playTime = sample.measuredMs,
            endedAtEpochMs = sample.endedAtEpochMs, countsAsHistory = false,
        )
        val receipt = privacyFence.admitIfAllowed(sample.occurrenceStartedElapsedMs) {
            enqueuePrefixSample(ticket, event)
        } ?: return@async false
        receipt.await()
    }

    fun submit(measured: CompletedListening, ticket: ListeningPrefixTicket? = null): Deferred<ListeningCompletion?> = processScope.async {
        try {
            if (measured.measuredMs <= 0L) return@async null
            val policy = allowedPolicy() ?: return@async null
            val completion = listeningCompletion(
                measured.measuredMs, measured.durationMs, policy.minimumPercent, measured.explicitlyLeft,
            ) ?: return@async null
            // A–C Stable delivery retains the previous release's history threshold.
            // Early/short listens are not a new statistics-only record in this scope.
            if (!completion.countsAsHistory) return@async null
            val event = Event(
                songId = measured.songId,
                timestamp = measured.localEnd,
                playTime = measured.measuredMs,
                endedAtEpochMs = measured.endedAtEpochMs,
                isSkip = completion.explicitSkip,
                countsAsHistory = completion.countsAsHistory,
            )
            val receipt = privacyFence.admitIfAllowed(measured.occurrenceStartedElapsedMs) {
                if (ticket == null) enqueue(measured.historyGeneration, event) else enqueuePrefixFinal(ticket, event)
            } ?: return@async null
            if (receipt.await()) completion else null
        } finally {
            if (ticket != null) abandonPrefix(ticket)
        }
    }
}
