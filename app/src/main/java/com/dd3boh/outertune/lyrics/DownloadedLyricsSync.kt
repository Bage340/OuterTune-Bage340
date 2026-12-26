package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class LyricsSyncOutcome { UPDATED, UNCHANGED, UNAVAILABLE, FAILED, PRESERVED, SKIPPED }

enum class LyricsSyncPhase { IDLE, DISCOVERING, RUNNING, COMPLETED, PARTIAL, CANCELLED, FAILED }

data class LyricsSyncProgress(
    val phase: LyricsSyncPhase = LyricsSyncPhase.IDLE,
    val total: Int = 0,
    val processed: Int = 0,
    val currentTitle: String? = null,
    val counts: Map<LyricsSyncOutcome, Int> = emptyMap(),
    val externalDiscoveryIncomplete: Boolean = false,
    val unconfirmedTitle: String? = null,
)

/** Only tracks found through an admissible source; an unavailable folder is not an empty folder. */
internal data class DownloadedLyricsDiscovery(
    val tracks: List<MediaMetadata>,
    val externalDiscoveryIncomplete: Boolean = false,
)

internal class DownloadedLyricsSync(
    private val discover: suspend () -> DownloadedLyricsDiscovery,
    private val prepareAvailable: suspend (MediaMetadata) -> MediaMetadata?,
    private val refresh: suspend (MediaMetadata) -> LyricsSyncOutcome,
) {
    suspend fun run(onProgress: (LyricsSyncProgress) -> Unit): LyricsSyncProgress {
        val scope = currentCoroutineContext()
        var progress = LyricsSyncProgress(phase = LyricsSyncPhase.DISCOVERING)
        var inFlightTitle: String? = null
        onProgress(progress)
        try {
            val discovery = discover()
            scope.ensureActive()
            progress = progress.copy(externalDiscoveryIncomplete = discovery.externalDiscoveryIncomplete)
            val identities = HashSet<String>()
            val songs = ArrayList<MediaMetadata>()
            for (song in discovery.tracks) {
                scope.ensureActive()
                if (!song.isLocal && identities.add(song.id)) songs.add(song)
            }
            if (songs.isEmpty() && discovery.externalDiscoveryIncomplete) {
                progress = progress.copy(phase = LyricsSyncPhase.FAILED)
                onProgress(progress)
                return progress
            }

            progress = progress.copy(phase = LyricsSyncPhase.RUNNING, total = songs.size)
            onProgress(progress)
            for (song in songs) {
                scope.ensureActive()
                progress = progress.copy(currentTitle = song.title)
                onProgress(progress)
                val outcome = try {
                    val ready = prepareAvailable(song)
                    scope.ensureActive()
                    if (ready == null) LyricsSyncOutcome.UNAVAILABLE else {
                        inFlightTitle = song.title
                        refresh(ready)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    LyricsSyncOutcome.FAILED
                }
                // Cancellation can land after a durable refresh but before the owner's
                // acknowledgement. Do not invent a successful count or say it was not saved.
                scope.ensureActive()
                inFlightTitle = null
                progress = progress.copy(
                    processed = progress.processed + 1,
                    counts = progress.counts + (outcome to ((progress.counts[outcome] ?: 0) + 1)),
                )
                onProgress(progress)
            }
            scope.ensureActive()
            val finish = if (discovery.externalDiscoveryIncomplete) LyricsSyncPhase.PARTIAL
            else LyricsSyncPhase.COMPLETED
            progress = progress.copy(phase = finish, currentTitle = null)
        } catch (cancelled: CancellationException) {
            onProgress(progress.copy(
                phase = LyricsSyncPhase.CANCELLED, currentTitle = null, unconfirmedTitle = inFlightTitle,
            ))
            throw cancelled
        } catch (_: Exception) {
            progress = progress.copy(phase = LyricsSyncPhase.FAILED, currentTitle = null)
        }
        onProgress(progress)
        return progress
    }
}
