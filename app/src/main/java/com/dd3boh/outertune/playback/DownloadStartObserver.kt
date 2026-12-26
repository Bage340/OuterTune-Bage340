package com.dd3boh.outertune.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloaderFactory

internal fun downloadStartFactory(
    cache: Cache,
    upstreamFactory: DataSource.Factory,
    observer: DownloadStartObserver,
) = DownloaderFactory { request ->
    DefaultDownloaderFactory(
        CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(observer.upstreamFactory(request, upstreamFactory)),
        Runnable::run,
    ).createDownloader(request)
}

internal class DownloadStartObserver(
    private val handler: Handler = Handler(Util.getCurrentOrMainLooper()),
    private val onStarted: (String) -> Unit,
) : DownloadManager.Listener {
    private data class Work(val startTimeMs: Long, var request: DownloadRequest, var started: Boolean = false)

    private val work = mutableMapOf<String, Work>()

    override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) {
        val id = download.request.id
        when (download.state) {
            Download.STATE_COMPLETED, Download.STATE_FAILED, Download.STATE_REMOVING, Download.STATE_RESTARTING -> work.remove(id)
            else -> {
                val existing = work[id]
                if (existing != null && existing.startTimeMs == download.startTimeMs) {
                    existing.request = download.request
                } else if (download.state == Download.STATE_DOWNLOADING) {
                    work[id] = Work(download.startTimeMs, download.request)
                } else {
                    work.remove(id)
                }
            }
        }
    }

    override fun onDownloadRemoved(manager: DownloadManager, download: Download) {
        work.remove(download.request.id)
    }

    fun upstreamFactory(request: DownloadRequest, upstreamFactory: DataSource.Factory): DataSource.Factory {
        var owner: Work? = null
        val bindOwner = Runnable { owner = work[request.id]?.takeIf { it.request === request } }
        if (Looper.myLooper() == handler.looper) bindOwner.run() else handler.post(bindOwner)
        return DataSource.Factory {
            val upstream = upstreamFactory.createDataSource()
            object : DataSource by upstream {
                private var signalled = false

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    val count = upstream.read(buffer, offset, length)
                    if (count > 0 && !signalled) {
                        signalled = true
                        handler.post {
                            val current = owner
                            if (current != null && work[request.id] === current && !current.started) {
                                current.started = true
                                onStarted(request.id)
                            }
                        }
                    }
                    return count
                }
            }
        }
    }
}
