package com.dd3boh.outertune.playback

/**
 * One explicit, service-local sample. A read may only contribute to the exact sample
 * that admitted it before I/O, and only for that sample's queue occurrence and key.
 * No identifiers leave this object through the UI snapshot.
 */
internal class PlaybackNetworkWitness(private val nowMs: () -> Long) {
    internal data class Snapshot(val active: Boolean, val bytes: Int)
    private class Sample(val key: String, val windowSequence: Long, val startMs: Long)

    private var sample: Sample? = null
    private var bytes = 0

    @Synchronized fun start(key: String?, windowSequence: Long?) {
        bytes = 0
        sample = if (!key.isNullOrEmpty() && windowSequence != null && windowSequence >= 0)
            Sample(key, windowSequence, nowMs()) else null
    }

    @Synchronized fun beginRead(key: String?, windowSequence: Long?): Any? =
        current()?.takeIf { it.key == key && it.windowSequence == windowSequence }

    @Synchronized fun finishRead(ticket: Any?, count: Int) {
        if (count <= 0 || ticket == null || current() !== ticket) return
        bytes += count.coerceAtMost(BYTE_LIMIT - bytes)
        if (bytes == BYTE_LIMIT) sample = null
    }

    @Synchronized fun stop() { sample = null }

    @Synchronized fun clear() {
        sample = null
        bytes = 0
    }

    @Synchronized fun snapshot(): Snapshot = Snapshot(current() != null, bytes)

    private fun current(): Sample? {
        val active = sample ?: return null
        if (nowMs() - active.startMs !in 0L until WINDOW_MS) {
            sample = null
            return null
        }
        return active
    }

    private companion object {
        const val WINDOW_MS = 15_000L
        const val BYTE_LIMIT = 8 * 1024 * 1024
    }
}