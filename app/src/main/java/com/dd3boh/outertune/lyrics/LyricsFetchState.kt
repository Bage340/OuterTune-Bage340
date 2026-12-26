package com.dd3boh.outertune.lyrics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LyricsFetchStatus { IDLE, LOADING, READY, NOT_FOUND, FAILED, PROVIDERS_DISABLED }
internal enum class LyricsLookupOrigin { AUTOMATIC, EXPLICIT }

internal data class LyricsFetchObservation(val status: LyricsFetchStatus, val origin: LyricsLookupOrigin)

/** A complete preferred-local document is not a failed automatic remote request.
 * An explicit user request remains visible even while that local document is still available.
 */
internal fun lyricsFetchForDisplay(
    observation: LyricsFetchObservation?,
    preferredLocalVisible: Boolean,
): LyricsFetchStatus =
    if (preferredLocalVisible && observation?.origin == LyricsLookupOrigin.AUTOMATIC) LyricsFetchStatus.IDLE
    else observation?.status ?: LyricsFetchStatus.IDLE

/** Ephemeral UI state. Failed requests never create a negative database cache. */
internal class LyricsFetchCoordinator(private val terminalLimit: Int = 32) {
    private val mutableStates = MutableStateFlow<Map<String, LyricsFetchObservation>>(emptyMap())
    val states = mutableStates.asStateFlow()
    private val requests = mutableMapOf<String, Long>()
    private var nextRequest = 0L

    suspend fun fetch(
        mediaId: String,
        origin: LyricsLookupOrigin = LyricsLookupOrigin.EXPLICIT,
        block: suspend () -> RemoteLyricsResult?,
    ) {
        val request = synchronized(this) {
            val token = ++nextRequest
            requests[mediaId] = token
            mutableStates.value = mutableStates.value + (mediaId to LyricsFetchObservation(LyricsFetchStatus.LOADING, origin))
            token
        }
        var terminal = LyricsFetchStatus.FAILED
        try {
            terminal = when (block()) {
                is RemoteLyricsResult.Found -> LyricsFetchStatus.READY
                RemoteLyricsResult.DefinitiveNotFound -> LyricsFetchStatus.NOT_FOUND
                RemoteLyricsResult.Indeterminate -> LyricsFetchStatus.FAILED
                RemoteLyricsResult.Skipped -> LyricsFetchStatus.PROVIDERS_DISABLED
                null -> LyricsFetchStatus.IDLE // A concurrent fetch already populated the cache.
            }
        } catch (timeout: TimeoutCancellationException) {
            throw timeout
        } catch (cancelled: CancellationException) {
            terminal = LyricsFetchStatus.IDLE
            throw cancelled
        } finally {
            synchronized(this) {
                if (requests[mediaId] == request) {
                    requests.remove(mediaId)
                    val updated = LinkedHashMap(mutableStates.value)
                    updated.remove(mediaId)
                    updated[mediaId] = LyricsFetchObservation(terminal, origin)
                    val terminals = updated.keys.filterNot { it in requests }
                    terminals.take((terminals.size - terminalLimit).coerceAtLeast(0)).forEach(updated::remove)
                    mutableStates.value = updated
                }
            }
        }
    }
}

/** Parsed cache/local lyrics remain visible while a refresh runs or fails. */
internal fun lyricsDisplayStatus(
    hasLyrics: Boolean,
    definitiveAbsence: Boolean,
    fetchStatus: LyricsFetchStatus,
): LyricsFetchStatus = when {
    hasLyrics -> LyricsFetchStatus.READY
    fetchStatus == LyricsFetchStatus.LOADING -> LyricsFetchStatus.LOADING
    fetchStatus == LyricsFetchStatus.FAILED || fetchStatus == LyricsFetchStatus.PROVIDERS_DISABLED -> fetchStatus
    definitiveAbsence || fetchStatus == LyricsFetchStatus.NOT_FOUND -> LyricsFetchStatus.NOT_FOUND
    else -> LyricsFetchStatus.IDLE
}
