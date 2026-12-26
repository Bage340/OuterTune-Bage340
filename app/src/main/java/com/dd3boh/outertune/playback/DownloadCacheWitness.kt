package com.dd3boh.outertune.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import androidx.media3.exoplayer.offline.Download

internal sealed interface DownloadCacheWitness {
    data class Coverage(
        val bytes: Long,
        val total: Long,
        val rangeCount: Int,
        val digest: String,
    ) : DownloadCacheWitness {
        val complete: Boolean get() = bytes == total
    }

    enum class Unverified : DownloadCacheWitness { UNKNOWN, UNSTABLE, LIMIT }
}

internal const val DOWNLOAD_WITNESS_MAX_SPANS = 128
private const val DOWNLOAD_WITNESS_MAX_BYTES = 64L * 1024 * 1024

internal data class WitnessSpan(
    val offset: Long,
    val length: Long,
    val file: File,
    val lastTouch: Long = 0,
)

internal data class WitnessCacheSnapshot(
    val length: Long,
    val spans: List<WitnessSpan>,
    val tooManySpans: Boolean = false,
)

private data class WitnessRange(val start: Long, val endExclusive: Long)
private data class WitnessFileStamp(val length: Long, val lastModified: Long)
private data class WitnessPart(val span: WitnessSpan, val logicalBytes: Long, val observedFile: WitnessFileStamp)

private fun fileStamp(file: File): WitnessFileStamp? =
    if (file.isFile) WitnessFileStamp(file.length(), file.lastModified()) else null

/**
 * Reads already-committed files, not a CacheDataSource or a cache lock. The digest covers
 * total length, normalized range boundaries, and ordered bytes (not arbitrary span splits).
 * Only bytes inside the agreed media end contribute, even when a physical span is longer.
 * Snapshot checks are observational: they do not prove future stability or file provenance.
 */
internal suspend fun inspectCachedDownload(
    cacheDirectory: File,
    readSnapshot: () -> WitnessCacheSnapshot?,
    maxBytes: Long = DOWNLOAD_WITNESS_MAX_BYTES,
): DownloadCacheWitness {
    val context = currentCoroutineContext()
    val unknown = DownloadCacheWitness.Unverified.UNKNOWN
    val unstable = DownloadCacheWitness.Unverified.UNSTABLE
    val limit = DownloadCacheWitness.Unverified.LIMIT
    val rangeOrder = compareBy<WitnessSpan> { it.offset }

    fun snapshot() = readSnapshot()?.let { it.copy(spans = it.spans.sortedWith(rangeOrder)) }
    val initial = try {
        context.ensureActive()
        snapshot()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: SecurityException) {
        null
    } ?: return unknown

    try {
        if (initial.tooManySpans || initial.spans.size > DOWNLOAD_WITNESS_MAX_SPANS) return limit
        if (initial.length <= 0 || initial.spans.isEmpty()) return unknown
        val sourcePrefix = cacheDirectory.absolutePath + File.separator
        val root = cacheDirectory.canonicalFile
        val usedFiles = HashSet<File>()
        val ranges = ArrayList<WitnessRange>()
        var bytes = 0L
        val parts = ArrayList<WitnessPart>()
        for (span in initial.spans) {
            context.ensureActive()
            // Spans are ordered. A span completely beyond the agreed end contributes no bytes.
            if (span.offset >= initial.length) break
            val count = confirmedDownloadSpanLength(initial.length, span.offset, span.length) ?: return unknown
            val end = span.offset + count
            val last = ranges.lastOrNull()
            if (last != null && span.offset < last.endExclusive) return unknown
            if (last != null && span.offset == last.endExclusive) {
                ranges[ranges.lastIndex] = last.copy(endExclusive = end)
            } else {
                ranges.add(WitnessRange(span.offset, end))
            }
            if (count > maxBytes - bytes) return limit
            bytes += count

            val absolute = span.file.absolutePath
            if (!absolute.startsWith(sourcePrefix)) return unknown
            val relative = absolute.removePrefix(sourcePrefix)
            if (relative.split(File.separatorChar).any { it.isEmpty() || it == "." || it == ".." }) return unknown
            val canonical = span.file.canonicalFile
            if (canonical != File(root, relative) || !usedFiles.add(canonical)) return unknown
            val stamp = fileStamp(span.file) ?: return unstable
            if (stamp.length != span.length) return unstable
            parts += WitnessPart(span, count, stamp)
        }
        if (parts.isEmpty()) return unknown

        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("OT-cache-witness-v1".toByteArray(Charsets.US_ASCII))
        digest.update(ByteBuffer.allocate(Long.SIZE_BYTES + Int.SIZE_BYTES)
            .putLong(initial.length).putInt(ranges.size).array())
        ranges.forEach { range ->
            digest.update(ByteBuffer.allocate(2 * Long.SIZE_BYTES)
                .putLong(range.start).putLong(range.endExclusive).array())
        }

        val buffer = ByteArray(32 * 1024)
        for ((span, logicalBytes, observedFile) in parts) {
            context.ensureActive()
            if (fileStamp(span.file) != observedFile) return unstable
            span.file.inputStream().use { input ->
                var remaining = logicalBytes
                while (remaining > 0) {
                    context.ensureActive()
                    val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (count <= 0) throw EOFException()
                    digest.update(buffer, 0, count)
                    remaining -= count
                }
            }
            if (fileStamp(span.file) != observedFile) return unstable
        }

        context.ensureActive()
        if (snapshot() != initial) return unstable
        if (parts.any { fileStamp(it.span.file) != it.observedFile }) return unstable
        context.ensureActive()
        return DownloadCacheWitness.Coverage(
            bytes, initial.length, ranges.size,
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) },
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        return unstable
    } catch (_: IllegalStateException) {
        return unstable
    } catch (_: SecurityException) {
        return unstable
    }
}

/** In-memory reference to the exact row presented to the user; no identifier is rendered. */
internal class DownloadCacheSelection(private val shown: Download) {
    fun matches(current: Download): Boolean =
        shown.request == current.request && shown.state == current.state &&
            shown.startTimeMs == current.startTimeMs && shown.updateTimeMs == current.updateTimeMs &&
            shown.stopReason == current.stopReason && shown.failureReason == current.failureReason &&
            shown.contentLength == current.contentLength && shown.bytesDownloaded == current.bytesDownloaded
}
