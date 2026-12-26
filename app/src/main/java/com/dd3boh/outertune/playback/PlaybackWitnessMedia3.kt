package com.dd3boh.outertune.playback

import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.Allocator

/**
 * ProgressiveMediaSource creates its DataSource synchronously in createPeriod().
 * Capture Media3's occurrence serial across that call only, without modifying an item,
 * URL, cache key, or DataSpec. Other/unattributable reads yield no witness.
 */
internal fun playbackWitnessMediaSourceFactory(
    source: (Long?) -> DataSource,
): MediaSource.Factory {
    val creatingPeriod = ThreadLocal<Long>()
    val delegate = DefaultMediaSourceFactory(DataSource.Factory { source(creatingPeriod.get()) })
    return object : MediaSource.Factory by delegate {
        override fun createMediaSource(mediaItem: MediaItem): MediaSource =
            object : WrappingMediaSource(delegate.createMediaSource(mediaItem)) {
                override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
                    val previous = creatingPeriod.get()
                    try {
                        if (id.isAd || id.windowSequenceNumber < 0) creatingPeriod.remove()
                        else creatingPeriod.set(id.windowSequenceNumber)
                        return super.createPeriod(id, allocator, startPositionUs)
                    } finally {
                        if (previous == null) creatingPeriod.remove() else creatingPeriod.set(previous)
                    }
                }
            }
    }
}

/** Only wraps the actual playback OkHttp source *under* Media3 caches, never DefaultDataSource. */
internal class PlaybackWitnessHttpSource(
    private val source: DataSource,
    private val windowSequence: Long?,
    private val witness: PlaybackNetworkWitness,
) : DataSource by source {
    private var key: String? = null

    override fun open(dataSpec: DataSpec): Long {
        key = null
        return source.open(dataSpec).also {
            if (isHttp(dataSpec.uri.scheme) && isHttp(source.uri?.scheme)) key = dataSpec.key
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val ticket = key?.let { witness.beginRead(it, windowSequence) }
        // OkHttp's transfer callbacks also count initial Range bytes discarded in open().
        // Only a positive value returned to Media3 here is an audio-source body read.
        return source.read(buffer, offset, length).also { witness.finishRead(ticket, it) }
    }

    override fun close() {
        key = null
        source.close()
    }

    private fun isHttp(scheme: String?): Boolean = "https".equals(scheme, true) || "http".equals(scheme, true)
}