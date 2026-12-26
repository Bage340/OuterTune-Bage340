package com.dd3boh.outertune.playback

import android.util.Log
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong

/** Transport timings only: no track IDs, URLs, cookies or integrity parameters. */
internal class DownloadTransferMetrics : TransferListener {
    private data class Sample(
        val session: Long,
        val initializedAt: Long,
        val rangeStart: Long,
        val rangeLength: Long,
        var startedAt: Long = initializedAt,
        var bytes: Long = 0,
        var reportedAt: Long = initializedAt,
        var reportedBytes: Long = 0,
    )

    private val sessions = AtomicLong()
    // Initialization can fail before an end callback; weak keys do not retain failed sources.
    private val samples = WeakHashMap<DataSource, Sample>()

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) return
        synchronized(samples) {
            samples[source] = Sample(sessions.incrementAndGet(), System.nanoTime(), dataSpec.position, dataSpec.length)
        }
    }

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) return
        val now = System.nanoTime()
        synchronized(samples) {
            val sample = samples.getOrPut(source) { Sample(sessions.incrementAndGet(), now, dataSpec.position, dataSpec.length) }
            sample.startedAt = now
            sample.reportedAt = now
        }
    }

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork || bytesTransferred <= 0) return
        val now = System.nanoTime()
        synchronized(samples) {
            val sample = samples[source] ?: return
            if (sample.bytes == 0L) {
                Log.i(TAG, "stage=download_transfer event=first_byte session=${sample.session} requestElapsedMs=${(now - sample.initializedAt) / 1_000_000} rangeStart=${sample.rangeStart} rangeLength=${sample.rangeLength}")
            }
            sample.bytes += bytesTransferred
            val intervalMs = (now - sample.reportedAt) / 1_000_000
            if (intervalMs >= 5_000) {
                val rate = (sample.bytes - sample.reportedBytes) * 1_000 / intervalMs
                Log.i(TAG, "stage=download_transfer event=progress session=${sample.session} bytes=${sample.bytes} bytesPerSec=$rate")
                sample.reportedAt = now
                sample.reportedBytes = sample.bytes
            }
        }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isNetwork) return
        val sample = synchronized(samples) { samples.remove(source) } ?: return
        val elapsedMs = ((System.nanoTime() - sample.startedAt) / 1_000_000).coerceAtLeast(1)
        // Closing a transfer also happens on cancellation; completion is owned by DownloadManager.
        Log.i(TAG, "stage=download_transfer event=closed session=${sample.session} bytes=${sample.bytes} elapsedMs=$elapsedMs bytesPerSec=${sample.bytes * 1_000 / elapsedMs}")
    }

    private companion object {
        const val TAG = "DownloadTransferMetrics"
    }
}
