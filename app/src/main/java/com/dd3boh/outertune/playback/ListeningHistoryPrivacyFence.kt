package com.dd3boh.outertune.playback

/**
 * Media3 supplies one total per finalized occurrence, not per privacy preference interval.
 * A total which may cover a period before the last Pause change or Clear is ineligible. A
 * still-active occurrence can reach completion after Room advances its Clear generation;
 * the new Room generation alone does not make earlier listening eligible.
 * This process-local boundary does not persist playback or replace Room's ordering of Clear
 * and already-enqueued writes.
 */
internal class ListeningHistoryPrivacyFence {
    // All values use Android's elapsed realtime, the same clock as Media3 analytics.
    private var invalidatedAt = Long.MIN_VALUE
    private var rejectThrough = Long.MIN_VALUE

    @Synchronized
    fun invalidateAt(elapsedMs: Long) {
        invalidatedAt = maxOf(invalidatedAt, elapsedMs)
        rejectThrough = maxOf(rejectThrough, invalidatedAt)
    }

    /**
     * OrderedPlaybackStats may move an old callback forward to keep the analytics clock
     * monotone. That never turns old playback into an eligible new occurrence. A genuinely
     * new occurrence at the same ambiguous instant is also rejected conservatively.
     */
    @Synchronized
    fun analyticsRetimed(originalElapsedMs: Long, reportedElapsedMs: Long) {
        if (originalElapsedMs <= invalidatedAt) {
            rejectThrough = maxOf(rejectThrough, reportedElapsedMs)
        }
    }

    /** Return the queue admission receipt without waiting for database I/O under this lock. */
    @Synchronized
    fun <T> admitIfAllowed(occurrenceStartedElapsedMs: Long, enqueue: () -> T?): T? =
        if (occurrenceStartedElapsedMs >= 0L && occurrenceStartedElapsedMs > rejectThrough) enqueue() else null
}

internal val listeningHistoryPrivacyFence = ListeningHistoryPrivacyFence()
