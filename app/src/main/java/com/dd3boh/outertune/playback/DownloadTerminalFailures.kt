package com.dd3boh.outertune.playback

import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest

/** Media3 persists only generic FAILED. Keep a small, process-local witness of the exact callback. */
internal class DownloadTerminalFailures(private val capacity: Int = 64) {
    private data class Witness(
        val request: DownloadRequest,
        val startTimeMs: Long,
        val updateTimeMs: Long,
        val reason: MediaSourceFailure,
    )

    private val witnesses = linkedMapOf<String, Witness>()

    init {
        require(capacity > 0)
    }

    @Synchronized
    fun observe(download: Download, finalException: Exception?): MediaSourceFailure? {
        val id = download.request.id
        witnesses.remove(id)
        if (download.state != Download.STATE_FAILED) return null
        val reason = terminalMediaSourceFailure(finalException) ?: return null
        witnesses[id] = Witness(download.request, download.startTimeMs, download.updateTimeMs, reason)
        while (witnesses.size > capacity) witnesses.remove(witnesses.keys.first())
        return reason
    }

    @Synchronized
    fun get(download: Download): MediaSourceFailure? {
        if (download.state != Download.STATE_FAILED) return null
        return witnesses[download.request.id]?.takeIf {
            it.startTimeMs == download.startTimeMs && it.updateTimeMs == download.updateTimeMs &&
                it.request == download.request
        }?.reason
    }

    @Synchronized
    fun forget(id: String) {
        witnesses.remove(id)
    }
}
