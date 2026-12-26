package com.dd3boh.outertune.playback

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.common.C
import java.io.EOFException
import java.io.IOException

private data class DownloadRangeContext(val total: Long, val originalCustomData: Any?)

internal fun DataSpec.withResolvedDownloadStream(stream: CachedStreamUrl, pinnedContentLength: Long? = null): DataSpec {
    val resolved = withResolvedStream(stream)
    val total = (pinnedContentLength ?: stream.representation?.contentLength)?.takeIf { it > 0 } ?: return resolved
    if (position > total) throw EOFException("Download position exceeds its pinned length")
    val remaining = total - position
    val previousContext = customData as? DownloadRangeContext
    val original = if (previousContext != null) previousContext.originalCustomData else customData
    return resolved.buildUpon()
        .setCustomData(DownloadRangeContext(total, original))
        .setLength(if (remaining == 0L) C.LENGTH_UNSET.toLong() else if (length == C.LENGTH_UNSET.toLong()) remaining else minOf(length, remaining))
        .build()
}

internal fun checkedDownloadHttpFactory(factory: HttpDataSource.Factory): DataSource.Factory =
    DataSource.Factory { CheckedDownloadHttpDataSource(factory.createDataSource()) }

private class CheckedDownloadHttpDataSource(private val upstream: HttpDataSource) : DataSource by upstream {
    private var remaining = C.LENGTH_UNSET.toLong()

    override fun open(dataSpec: DataSpec): Long {
        val context = dataSpec.customData as? DownloadRangeContext
        val expectedTotal = context?.total
        remaining = dataSpec.length
        if (remaining == C.LENGTH_UNSET.toLong() && expectedTotal != null) remaining = expectedTotal - dataSpec.position
        val request = if (context != null) dataSpec.buildUpon().setCustomData(context.originalCustomData).build() else dataSpec
        val openedLength = upstream.open(request)
        val headers = upstream.responseHeaders
        val contentLengthHeader = headers.entries.firstOrNull { it.key.equals("Content-Length", true) }?.value?.singleOrNull()
        val declaredLength = contentLengthHeader?.toLongOrNull()
        if (contentLengthHeader != null && (declaredLength == null || declaredLength < 0)) {
            throw IOException("Invalid download content length")
        }
        if (upstream.responseCode == 206) {
            val header = headers.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.singleOrNull()
            val match = header?.let { CONTENT_RANGE.matchEntire(it.trim()) }
                ?: throw IOException("Download response has no valid content range")
            val start = match.groupValues[1].toLongOrNull() ?: throw IOException("Invalid download range start")
            val end = match.groupValues[2].toLongOrNull() ?: throw IOException("Invalid download range end")
            val totalText = match.groupValues[3]
            val total = if (totalText == "*") null else totalText.toLongOrNull() ?: throw IOException("Invalid download total length")
            if (expectedTotal != null && total != null && total != expectedTotal) {
                throw IOException("Download total differs from its pinned representation")
            }
            if (remaining == C.LENGTH_UNSET.toLong()) {
                val resourceLength = total ?: throw IOException("Unbounded partial response has no total length")
                remaining = resourceLength - dataSpec.position
            }
            if (start != dataSpec.position || end < start || (total != null && end >= total) ||
                end - start != remaining - 1 || (declaredLength != null && declaredLength != remaining)) {
                throw IOException("Download response differs from its requested range")
            }
        } else if (upstream.responseCode == 200 && expectedTotal != null && declaredLength != null && declaredLength != expectedTotal) {
            throw IOException("Download total differs from its pinned representation")
        }
        if (remaining == C.LENGTH_UNSET.toLong()) remaining = openedLength
        if (remaining != C.LENGTH_UNSET.toLong() && openedLength != C.LENGTH_UNSET.toLong() && openedLength != remaining) {
            throw EOFException("Download response is shorter than its requested range")
        }
        return if (openedLength == C.LENGTH_UNSET.toLong()) remaining else openedLength
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val requested = if (remaining > 0) minOf(length.toLong(), remaining).toInt() else length
        val count = upstream.read(buffer, offset, requested)
        if (count == C.RESULT_END_OF_INPUT && remaining > 0) {
            throw EOFException("Download body ended before its requested range")
        }
        if (count > 0 && remaining != C.LENGTH_UNSET.toLong()) remaining -= count
        return count
    }

    private companion object {
        val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE)
    }
}
