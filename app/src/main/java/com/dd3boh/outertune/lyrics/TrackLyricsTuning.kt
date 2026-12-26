package com.dd3boh.outertune.lyrics

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dd3boh.outertune.constants.LyricSourcePrefKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Per-track source order only; existing provider availability/admission rules are unchanged. */
internal enum class TrackLyricsSource { GLOBAL, LOCAL_FIRST, SAVED_FIRST }
internal data class TrackLyricsTuning(val offsetMs: Int = 0, val source: TrackLyricsSource = TrackLyricsSource.GLOBAL) {
    fun isValid(): Boolean = offsetMs in -MAX_LYRIC_OFFSET_MS..MAX_LYRIC_OFFSET_MS
}
internal const val MAX_LYRIC_OFFSET_MS = 10_000
private const val KEY_PREFIX = "trackLyricsTuning.v1."
private const val MAX_ID_LENGTH = 512
private const val MAX_ENTRIES = 2048
private val DEFAULT_TUNING = TrackLyricsTuning()

/** Exact UTF-16 code units, not a truncated hash or title; no collisions for admitted IDs. */
internal fun trackLyricsTuningKey(mediaId: String): Preferences.Key<String>? {
    if (mediaId.isEmpty() || mediaId.length > MAX_ID_LENGTH) return null
    val suffix = buildString(mediaId.length * 4) {
        mediaId.forEach { append(it.code.toString(16).padStart(4, '0')) }
    }
    return stringPreferencesKey(KEY_PREFIX + suffix)
}

private fun encodeTuning(tuning: TrackLyricsTuning) = "${tuning.offsetMs}:${tuning.source.name}"
private fun decodeTuning(raw: String): TrackLyricsTuning? {
    val parts = raw.split(':', limit = 2)
    if (parts.size != 2) return null
    val offset = parts[0].toIntOrNull() ?: return null
    val source = TrackLyricsSource.entries.firstOrNull { it.name == parts[1] } ?: return null
    return TrackLyricsTuning(offset, source).takeIf { it.isValid() && encodeTuning(it) == raw }
}
internal data class TrackLyricsPreference(
    val mediaId: String,
    val tuning: TrackLyricsTuning,
    val raw: String?,
    val globalLocalFirst: Boolean,
    val canEdit: Boolean,
) {
    val preferLocal: Boolean get() = when (tuning.source) {
        TrackLyricsSource.GLOBAL -> globalLocalFirst
        TrackLyricsSource.LOCAL_FIRST -> true
        TrackLyricsSource.SAVED_FIRST -> false
    }
}
internal fun trackLyricsPreference(mediaId: String, prefs: Preferences): TrackLyricsPreference {
    val key = trackLyricsTuningKey(mediaId)
    val value = key?.let { prefs.asMap()[it] }
    val raw = value as? String
    val parsed = raw?.let(::decodeTuning)
    return TrackLyricsPreference(mediaId, parsed ?: DEFAULT_TUNING, raw,
        prefs[LyricSourcePrefKey] ?: true, key != null && (value == null || parsed != null))
}
internal fun observeTrackLyricsPreference(store: DataStore<Preferences>, mediaId: String): Flow<TrackLyricsPreference> =
    store.data.map { trackLyricsPreference(mediaId, it) }.distinctUntilChanged()

internal enum class TrackLyricsTuningOutcome { SAVED, UNCHANGED, STALE, INVALID, LIMIT, FAILED }
private class StaleTrackLyricsTuning : Exception()

/** Atomically compare the opened per-track preference and owner. No silent reset or eviction. */
internal suspend fun saveTrackLyricsTuning(
    store: DataStore<Preferences>, expected: TrackLyricsPreference, change: TrackLyricsTuning,
    stillCurrent: suspend () -> Boolean,
): TrackLyricsTuningOutcome = withContext(Dispatchers.IO) {
    if (!expected.canEdit || !change.isValid()) return@withContext TrackLyricsTuningOutcome.INVALID
    val key = trackLyricsTuningKey(expected.mediaId) ?: return@withContext TrackLyricsTuningOutcome.INVALID
    try {
        if (!stillCurrent()) return@withContext TrackLyricsTuningOutcome.STALE
        var outcome = TrackLyricsTuningOutcome.UNCHANGED
        store.edit { prefs ->
            val current = trackLyricsPreference(expected.mediaId, prefs)
            if (!stillCurrent() || !current.canEdit || current.raw != expected.raw) throw StaleTrackLyricsTuning()
            if (change == current.tuning && (change != DEFAULT_TUNING || current.raw == null)) return@edit
            if (change == DEFAULT_TUNING) {
                prefs.remove(key)
            } else {
                if (current.raw == null && prefs.asMap().keys.count { it.name.startsWith(KEY_PREFIX) } >= MAX_ENTRIES) {
                    outcome = TrackLyricsTuningOutcome.LIMIT
                    return@edit
                }
                prefs[key] = encodeTuning(change)
            }
            if (!stillCurrent()) throw StaleTrackLyricsTuning()
            outcome = TrackLyricsTuningOutcome.SAVED
        }
        outcome
    } catch (e: CancellationException) {
        throw e
    } catch (_: StaleTrackLyricsTuning) {
        TrackLyricsTuningOutcome.STALE
    } catch (_: Exception) {
        TrackLyricsTuningOutcome.FAILED
    }
}

/** Positive means lyrics appear earlier: advance only the lyric clock, never the player. */
internal fun lyricClockPosition(playbackMs: Long, offsetMs: Int): Long {
    val raw = playbackMs.coerceAtLeast(0L)
    val offset = offsetMs.coerceIn(-MAX_LYRIC_OFFSET_MS, MAX_LYRIC_OFFSET_MS).toLong()
    return if (offset > 0 && raw > Long.MAX_VALUE - offset) Long.MAX_VALUE else raw + offset
}

/** Inverse of the lyric clock, bounded by the existing player's seek policy after this conversion. */
internal fun lyricTapPlaybackPosition(startMs: ULong, offsetMs: Int): Long? {
    if (startMs > Long.MAX_VALUE.toULong()) return null
    val start = startMs.toLong()
    val offset = offsetMs.coerceIn(-MAX_LYRIC_OFFSET_MS, MAX_LYRIC_OFFSET_MS).toLong()
    return if (offset < 0 && start > Long.MAX_VALUE + offset) Long.MAX_VALUE else (start - offset).coerceAtLeast(0L)
}
