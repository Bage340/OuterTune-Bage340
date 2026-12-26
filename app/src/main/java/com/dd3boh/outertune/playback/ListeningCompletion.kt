package com.dd3boh.outertune.playback

/** Counts actual measured wall playback, never media position or duration added by seeking. */
internal data class ListeningCompletion(val countsAsHistory: Boolean, val explicitSkip: Boolean)

internal fun listeningCompletion(
    actualPlaybackMillis: Long,
    trackDurationMillis: Long?,
    minimumPercent: Int,
    explicitlyLeftTrack: Boolean,
): ListeningCompletion? {
    if (actualPlaybackMillis <= 0) return null
    val duration = trackDurationMillis?.takeIf { it > 0 }
    val qualifies = duration != null &&
        actualPlaybackMillis.toDouble() / duration >= minimumPercent.coerceIn(1, 99) / 100.0
    return ListeningCompletion(qualifies, duration != null && !qualifies && explicitlyLeftTrack)
}

/** Transitional intent belongs to an in-process timeline occurrence, not a shared song ID. */
internal class ExplicitListeningExits {
    private val pending = LinkedHashSet<Any>()

    @Synchronized
    fun record(oldOccurrence: Any?, newOccurrence: Any?, isExplicitSeek: Boolean) {
        if (!isExplicitSeek || oldOccurrence == null || newOccurrence == null || oldOccurrence == newOccurrence) return
        pending.remove(oldOccurrence)
        pending.add(oldOccurrence)
        while (pending.size > 24) pending.remove(pending.first())
    }

    @Synchronized
    fun take(occurrence: Any?): Boolean = occurrence != null && pending.remove(occurrence)
}
