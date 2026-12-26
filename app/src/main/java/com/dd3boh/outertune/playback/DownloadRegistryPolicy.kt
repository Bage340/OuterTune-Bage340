package com.dd3boh.outertune.playback

import android.content.ContentResolver
import android.net.Uri
import androidx.media3.datasource.cache.Cache
import androidx.media3.exoplayer.offline.Download
import com.dd3boh.outertune.db.MusicDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

internal enum class DownloadFolderScanOutcome { COMPLETE, PARTIAL, UNAVAILABLE, FAILED, BUSY }

/**
 * A completed file in an authorized SAF tree can be readable without any
 * filesystem path. Keep the provider reference; never guess one from a document ID.
 * Only pass child URIs already validated by the external download directory owner.
 */
internal fun externalDownloadReference(uri: Uri, canonicalFile: File?): String {
    val segments = uri.pathSegments
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank() ||
        segments.size != 4 || segments[0] != "tree" || segments[2] != "document"
    ) {
        throw IOException("Unable to resolve downloaded file")
    }
    // Preserve the established canonical path representation for external storage.
    return canonicalFile?.absolutePath ?: uri.toString()
}

internal fun downloadRegistryState(
    cache: Cache,
    download: Download?,
    externalDate: LocalDateTime? = null,
): LocalDateTime? {
    if (externalDate != null) return externalDate
    return when (download?.state) {
        Download.STATE_COMPLETED -> if (hasCompleteDownloadCache(cache, download)) {
            Instant.ofEpochMilli(download.updateTimeMs).atZone(ZoneOffset.UTC).toLocalDateTime()
        } else null
        Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING -> DownloadUtil.STATE_DOWNLOADING
        else -> null
    }
}

internal suspend fun publishDownloadRegistry(
    database: MusicDatabase,
    states: Map<String, LocalDateTime?>,
    externalPaths: Map<String, String>,
    previousLocalPathIds: Set<String>,
    registry: MutableStateFlow<Map<String, LocalDateTime>>,
) {
    database.withTransferTransaction {
        states.forEach { (id, state) ->
            when {
                state == null -> removeDownloadSong(id)
                id in externalPaths -> registerDownloadSong(id, state, externalPaths.getValue(id))
                else -> {
                    if (id in previousLocalPathIds) removeDownloadSong(id)
                    updateDownloadStatus(id, state)
                }
            }
        }
    }
    registry.value = states.mapNotNull { (id, state) -> state?.let { id to it } }.toMap()
}

/** A partial folder scan has evidence only for positives, never for a removal or reset. */
internal suspend fun publishObservedExternalDownloads(
    database: MusicDatabase,
    dates: Map<String, LocalDateTime>,
    paths: Map<String, String>,
    registry: MutableStateFlow<Map<String, LocalDateTime>>,
) {
    if (paths.isEmpty()) return
    require(dates.keys == paths.keys)
    database.withTransferTransaction {
        paths.forEach { (id, path) -> registerDownloadSong(id, dates.getValue(id), path) }
    }
    registry.update { previous -> previous + dates }
}
