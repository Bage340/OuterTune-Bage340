package com.dd3boh.outertune.playback

import android.net.Uri
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.exoplayer.offline.Download
import com.dd3boh.outertune.playback.downloadManager.DownloadDirectoryManagerOt
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

internal enum class DownloadCacheCoverage { COMPLETE, MISSING, UNKNOWN }

private data class DownloadCoverageObservation(
    val coverage: DownloadCacheCoverage,
    val metadata: ContentMetadata? = null,
    val expectedLength: Long = -1,
)

private val unknownDownloadCoverage = DownloadCoverageObservation(DownloadCacheCoverage.UNKNOWN)
private val missingDownloadCoverage = DownloadCoverageObservation(DownloadCacheCoverage.MISSING)

/** A read-only playable candidate, not merely a COMPLETED row or a partial cache hit. */
internal data class BoundedDownloadPlayback(
    val mediaId: String,
    val indexed: Download,
    val metadata: ContentMetadata,
    val length: Long,
)

/** Existing bounds may supplement an unknown length; they must never disagree about the same source. */
internal fun consistentDownloadCacheEnd(indexedLength: Long, cacheLength: Long, pinnedLength: Long): Long? {
    if (indexedLength < -1 || cacheLength < -1 || pinnedLength < -1 ||
        indexedLength == 0L || cacheLength == 0L || pinnedLength == 0L
    ) return null
    val known = maxOf(indexedLength, cacheLength, pinnedLength)
    if (known <= 0 ||
        (indexedLength > 0 && indexedLength != known) ||
        (cacheLength > 0 && cacheLength != known) ||
        (pinnedLength > 0 && pinnedLength != known)
    ) return null
    return known
}

/** Logical bytes inside the agreed end; never count a physical surplus as part of the audio. */
internal fun confirmedDownloadSpanLength(expectedEnd: Long, position: Long, spanLength: Long): Long? {
    if (position < 0 || position >= expectedEnd || spanLength <= 0 || spanLength > Long.MAX_VALUE - position) return null
    return minOf(spanLength, expectedEnd - position)
}

private fun downloadCacheLength(metadata: ContentMetadata, download: Download): Long? =
    consistentDownloadCacheEnd(
        download.contentLength,
        metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L),
        pinnedStreamContentLength(metadata),
    )

/**
 * The snapshots returned by isCached and getCachedSpans are not atomic together. A readiness
 * decision must cover the whole representation using the files in the one observed span set.
 * Missing ranges are distinguishable from unstable or unreadable cache metadata.
 */
private fun inspectDownloadCacheCoverage(cache: Cache, download: Download): DownloadCoverageObservation {
    if (download.state != Download.STATE_COMPLETED) return unknownDownloadCoverage
    val cacheKey = download.request.customCacheKey ?: download.request.id
    return try {
        val metadata = cache.getContentMetadata(cacheKey)
        val expected = downloadCacheLength(metadata, download) ?: return unknownDownloadCoverage
        var end = 0L
        var missing = false
        for (span in cache.getCachedSpans(cacheKey)) {
            // An agreed finite end bounds the read, not the physical cache file. Do not
            // discard known-good prefix bytes merely because an old span has a surplus tail.
            if (span.position >= expected) break
            if (span.position < end) return unknownDownloadCoverage
            if (span.position != end) missing = true
            val count = confirmedDownloadSpanLength(expected, span.position, span.length) ?: return unknownDownloadCoverage
            val file = span.file ?: return unknownDownloadCoverage
            if (!file.isFile || !file.canRead() || file.length() < count) return unknownDownloadCoverage
            end = span.position + count
        }
        if (cache.getContentMetadata(cacheKey) != metadata) unknownDownloadCoverage
        else if (missing || end != expected) missingDownloadCoverage
        else DownloadCoverageObservation(DownloadCacheCoverage.COMPLETE, metadata, expected)
    } catch (_: IOException) {
        unknownDownloadCoverage
    } catch (_: IllegalStateException) {
        unknownDownloadCoverage
    } catch (_: SecurityException) {
        unknownDownloadCoverage
    }
}

internal fun observeDownloadCacheCoverage(cache: Cache, download: Download): DownloadCacheCoverage =
    inspectDownloadCacheCoverage(cache, download).coverage

internal fun hasCompleteDownloadCache(cache: Cache, download: Download): Boolean =
    observeDownloadCacheCoverage(cache, download) == DownloadCacheCoverage.COMPLETE

/** CacheDataSource must know the finite end itself; contradictory lengths cannot elect this source. */
internal fun canUseBoundedDownloadLength(expected: Long, cacheLength: Long, indexedLength: Long, pinnedLength: Long): Boolean =
    expected > 0 && cacheLength == expected &&
        (indexedLength <= 0 || indexedLength == expected) && (pinnedLength <= 0 || pinnedLength == expected)

internal fun boundedDownloadPlayback(cache: Cache, download: Download, mediaId: String): BoundedDownloadPlayback? {
    if (download.request.id != mediaId || (download.request.customCacheKey ?: mediaId) != mediaId) return null
    val proof = inspectDownloadCacheCoverage(cache, download)
    if (proof.coverage != DownloadCacheCoverage.COMPLETE) return null
    val metadata = proof.metadata ?: return null
    if (!canUseBoundedDownloadLength(
            proof.expectedLength, metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L),
            download.contentLength, pinnedStreamContentLength(metadata),
        )) return null
    return BoundedDownloadPlayback(mediaId, download, metadata, proof.expectedLength)
}

internal enum class DownloadCacheCopyOutcome { COPIED, ALREADY_EXACT, INCOMPLETE_OR_STALE, DESTINATION_CONFLICT }

internal data class DownloadCacheCopySummary(
    val copied: Int = 0,
    val alreadyExact: Int = 0,
    val notCopied: Int = 0,
    val conflicts: Int = 0,
    val unavailable: Boolean = false,
)

private data class CopySpan(val file: File, val bytes: Long, val fileLength: Long, val modifiedAt: Long) {
    fun isUnchanged() = file.isFile && file.length() == fileLength && file.lastModified() == modifiedAt
}

private data class CopySnapshot(val spans: List<CopySpan>, val length: Long, val metadata: ContentMetadata)

private fun downloadCopySnapshot(cache: Cache, download: Download): CopySnapshot? {
    if (download.state != Download.STATE_COMPLETED) return null
    val key = download.request.customCacheKey ?: download.request.id
    val metadata = cache.getContentMetadata(key)
    val length = downloadCacheLength(metadata, download) ?: return null
    var offset = 0L
    val parts = mutableListOf<CopySpan>()
    for (span in cache.getCachedSpans(key)) {
        if (offset >= length) break
        if (span.position != offset) return null
        val count = confirmedDownloadSpanLength(length, span.position, span.length) ?: return null
        val file = span.file?.takeIf { it.isFile && it.canRead() } ?: return null
        val fileLength = file.length()
        if (fileLength < count) return null
        parts += CopySpan(file, count, fileLength, file.lastModified())
        offset += count
    }
    return if (offset == length && metadata == cache.getContentMetadata(key)) {
        CopySnapshot(parts, length, metadata)
    } else null
}

private fun CopySnapshot.copyAndHash(output: OutputStream?, checkActive: () -> Unit): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    for (part in spans) {
        if (!part.isUnchanged()) throw IOException("Cached file changed before copying")
        part.file.inputStream().use { input ->
            var remaining = part.bytes
            while (remaining > 0) {
                checkActive()
                val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (count <= 0) throw IOException("Cached file ended during copying")
                output?.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                remaining -= count
            }
        }
        if (!part.isUnchanged()) throw IOException("Cached file changed during copying")
    }
    return digest.digest()
}

private fun DownloadDirectoryManagerOt.matchesCopy(
    uri: Uri,
    length: Long,
    expected: ByteArray,
    checkActive: () -> Unit,
): Boolean = openCopyReadback(uri).use { input ->
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var remaining = length
    while (remaining > 0) {
        checkActive()
        val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
        if (count <= 0) return@use false
        digest.update(buffer, 0, count)
        remaining -= count
    }
    input.read() == -1 && digest.digest().contentEquals(expected)
}

/** Export complete audio only. Originals remain authoritative even when the provider fails. */
internal fun copyCachedDownload(
    cache: Cache,
    download: Download,
    storage: DownloadDirectoryManagerOt,
    directory: Uri,
    displayName: String?,
    stillCurrent: () -> Boolean = { true },
    checkActive: () -> Unit = {},
): DownloadCacheCopyOutcome {
    if (!stillCurrent()) return DownloadCacheCopyOutcome.INCOMPLETE_OR_STALE
    val snapshot = downloadCopySnapshot(cache, download) ?: return DownloadCacheCopyOutcome.INCOMPLETE_OR_STALE
    val id = download.request.id
    fun requireCurrent() {
        checkActive()
        if (!stillCurrent() || downloadCopySnapshot(cache, download) != snapshot) {
            throw IOException("Cached copy source changed")
        }
    }
    storage.existingCopyTarget(directory, id)?.let { existing ->
        val expected = snapshot.copyAndHash(null, checkActive)
        val identical = storage.matchesCopy(existing, snapshot.length, expected, checkActive)
        requireCurrent()
        if (storage.existingCopyTarget(directory, id) != existing) throw IOException("Copy destination changed")
        return if (identical) DownloadCacheCopyOutcome.ALREADY_EXACT else DownloadCacheCopyOutcome.DESTINATION_CONFLICT
    }
    var expected: ByteArray? = null
    storage.saveVerifiedCopy(
        directory, id, displayName,
        write = { output -> expected = snapshot.copyAndHash(output, checkActive) },
        verify = { uri ->
            requireCurrent()
            if (!storage.matchesCopy(uri, snapshot.length, checkNotNull(expected), checkActive)) {
                throw IOException("External copy failed byte verification")
            }
            requireCurrent()
        },
    )
    return DownloadCacheCopyOutcome.COPIED
}
