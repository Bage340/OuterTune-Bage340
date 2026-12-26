package com.dd3boh.outertune.playback

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.db.entities.FormatEntity
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal data class CachedStreamRepresentation(val itag: Int, val mimeType: String, val contentLength: Long?)

private const val ITAG_KEY = "custom_outertune_stream_itag"
private const val MIME_KEY = "custom_outertune_stream_mime"
private const val LENGTH_KEY = "custom_outertune_stream_length"
private val representationLocks = ConcurrentHashMap<String, Any>()
private val activeStreamReads = ConcurrentHashMap<String, Int>()

internal fun pinnedStreamContentLength(metadata: ContentMetadata): Long = metadata.get(LENGTH_KEY, -1L)

internal fun pinnedStreamContentLength(cache: Cache, mediaId: String): Long =
    pinnedStreamContentLength(cache.getContentMetadata(mediaId))

internal fun <T> withStreamRepresentationLock(mediaId: String, block: () -> T): T =
    synchronized(representationLocks.getOrPut(mediaId) { Any() }, block)

internal fun canonicalStreamMimeType(mimeType: String): String =
    mimeType.lowercase().replace("\"", "").replace(" ", "")

internal fun compatibleStreamRepresentations(first: CachedStreamRepresentation, second: CachedStreamRepresentation): Boolean =
    first.itag == second.itag && canonicalStreamMimeType(first.mimeType) == canonicalStreamMimeType(second.mimeType) &&
        (first.contentLength == null || second.contentLength == null || first.contentLength == second.contentLength)

internal fun cachedStreamRepresentation(
    mediaId: String,
    caches: List<Cache>,
    legacyFormat: FormatEntity? = null,
): CachedStreamRepresentation? {
    var pinned: CachedStreamRepresentation? = null
    for (cache in caches) {
        val metadata = cache.getContentMetadata(mediaId)
        val itag = metadata.get(ITAG_KEY, -1L)
        val mime = metadata.get(MIME_KEY, "").orEmpty()
        val spans = cache.getCachedSpans(mediaId)
        val representation = if (itag > 0 && mime.isNotEmpty()) {
            CachedStreamRepresentation(itag.toInt(), mime, metadata.get(LENGTH_KEY, -1L).takeIf { it > 0 })
        } else if (spans.isNotEmpty()) {
            // Older caches did not record identity. Infer only from a compatible DB format;
            // never discard retained bytes when their representation cannot be established.
            val legacy = legacyFormat?.takeIf {
                it.itag > 0 && it.contentLength > 0 && it.mimeType.startsWith("audio/")
            } ?: throw IOException("Cached audio format is unknown; clear the partial cache before retrying")
            val cacheLength = metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L)
            if ((cacheLength >= 0 && cacheLength != legacy.contentLength) ||
                spans.any { it.position > legacy.contentLength - it.length }) {
                throw IOException("Cached audio length does not match its recorded format")
            }
            CachedStreamRepresentation(
                legacy.itag,
                canonicalStreamMimeType(legacy.mimeType + if (legacy.codecs.isEmpty()) "" else ";codecs=${legacy.codecs}"),
                legacy.contentLength,
            )
        } else null
        if (representation != null) {
            val previous = pinned
            if (previous != null && !compatibleStreamRepresentations(previous, representation)) {
                throw IOException("Player and download caches contain different audio formats")
            }
            pinned = representation.copy(contentLength = representation.contentLength ?: previous?.contentLength)
        }
    }
    return pinned
}

internal fun pinStreamRepresentation(
    mediaId: String,
    caches: List<Cache>,
    representation: CachedStreamRepresentation,
    legacyFormat: FormatEntity? = null,
    recordContentLength: Boolean = false,
) {
    val previous = cachedStreamRepresentation(mediaId, caches, legacyFormat)
    if (previous != null && !compatibleStreamRepresentations(previous, representation)) {
        throw IOException("Resolved audio format differs from the retained cached bytes")
    }
    val pin = representation.copy(contentLength = representation.contentLength ?: previous?.contentLength)
    pin.contentLength?.let { length ->
        for (cache in caches) {
            val retainedLength = cache.getContentMetadata(mediaId).get(ContentMetadata.KEY_CONTENT_LENGTH, -1L)
            if ((retainedLength >= 0 && retainedLength != length) ||
                cache.getCachedSpans(mediaId).any { it.position > length - it.length }) {
                throw IOException("Resolved audio length differs from the retained cached bytes")
            }
        }
    }
    val mutations = ContentMetadataMutations()
        .set(ITAG_KEY, pin.itag.toLong())
        .set(MIME_KEY, canonicalStreamMimeType(pin.mimeType))
        .set(LENGTH_KEY, pin.contentLength ?: -1L)
    if (recordContentLength) pin.contentLength?.let { ContentMetadataMutations.setContentLength(mutations, it) }
    caches.forEach { it.applyContentMetadataMutations(mediaId, mutations) }
}


/**
 * A failed attempt can leave format metadata in one or both caches before any audio arrives.
 * Only remove those format pins while both caches are known idle and have no committed bytes.
 * Actual partial/complete bytes and any current reader/writer keep pinning. Stick to the same
 * player -> download monitor order, and leave all unrelated metadata in place.
 */
internal fun reclaimUnbackedStreamMirror(
    mediaId: String,
    playerCache: Cache,
    downloadCache: Cache,
    allowBothMirrors: Boolean = BuildConfig.FLAVOR.startsWith("preview"),
): Boolean =
    withStreamRepresentationLock(mediaId) {
        if (activeStreamReads.containsKey(mediaId)) return@withStreamRepresentationLock false
        val player = playerCache as? SimpleCache ?: return@withStreamRepresentationLock false
        val download = downloadCache as? SimpleCache ?: return@withStreamRepresentationLock false
        if (player === download) return@withStreamRepresentationLock false
        try {
            synchronized(player) {
                synchronized(download) {
                    val caches = listOf(player, download)
                    if (caches.any { it.hasCacheSpansOrLockedWrite(mediaId) }) {
                        return@withStreamRepresentationLock false
                    }
                    val mirrors = caches.map { it to it.getContentMetadata(mediaId) }.filter { (_, metadata) ->
                        metadata.get(ITAG_KEY, -1L) > 0 && !metadata.get(MIME_KEY, "").isNullOrEmpty()
                    }
                    if (mirrors.isEmpty() || (!allowBothMirrors && mirrors.size != 1)) {
                        return@withStreamRepresentationLock false
                    }
                    for ((cache, metadata) in mirrors) {
                        val mirroredLength = metadata.get(LENGTH_KEY, -1L)
                        val mutations = ContentMetadataMutations().remove(ITAG_KEY).remove(MIME_KEY).remove(LENGTH_KEY)
                        // Preserve independently different length metadata as before.
                        if (mirroredLength > 0 && metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L) == mirroredLength) {
                            mutations.remove(ContentMetadata.KEY_CONTENT_LENGTH)
                        }
                        cache.applyContentMetadataMutations(mediaId, mutations)
                    }
                    true
                }
            }
        } catch (_: IOException) {
            false // Do not assume empty or safe if the actual cache state could not be inspected.
        }
    }

private fun acquireStreamRead(
    mediaId: String,
    playerCache: Cache,
    downloadCache: Cache,
    tryRecoverOrphan: Boolean,
): AutoCloseable {
    withStreamRepresentationLock(mediaId) {
        if (tryRecoverOrphan) reclaimUnbackedStreamMirror(mediaId, playerCache, downloadCache)
        activeStreamReads[mediaId] = (activeStreamReads[mediaId] ?: 0) + 1
    }
    val closed = AtomicBoolean()
    return AutoCloseable {
        if (closed.compareAndSet(false, true)) withStreamRepresentationLock(mediaId) {
            val count = activeStreamReads[mediaId] ?: return@withStreamRepresentationLock
            if (count <= 1) activeStreamReads.remove(mediaId) else activeStreamReads[mediaId] = count - 1
            Unit
        }
    }
}

/** Counts actual open read chains, including reads that elected not to write a cache span. */
internal fun trackStreamCacheUse(
    factory: DataSource.Factory,
    playerCache: Cache,
    downloadCache: Cache,
    recoverBeforePlayback: Boolean = false,
): DataSource.Factory = DataSource.Factory {
    val upstream = factory.createDataSource()
    object : DataSource by upstream {
        private var lease: AutoCloseable? = null

        override fun open(dataSpec: DataSpec): Long {
            check(lease == null)
            val scheme = dataSpec.uri.scheme
            lease = dataSpec.key?.takeIf { key ->
                scheme != "file" && scheme != "content" && !isLocalPlayback(key, null, null)
            }?.let { key -> acquireStreamRead(key, playerCache, downloadCache, recoverBeforePlayback && scheme == null) }
            return try {
                upstream.open(dataSpec)
            } catch (failure: Throwable) {
                releaseRead()
                throw failure
            }
        }

        override fun close() {
            try {
                upstream.close()
            } finally {
                releaseRead()
            }
        }

        private fun releaseRead() {
            val prior = lease
            lease = null
            prior?.close()
        }
    }
}
