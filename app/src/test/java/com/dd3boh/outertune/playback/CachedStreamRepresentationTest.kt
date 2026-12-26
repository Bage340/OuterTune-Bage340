package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.dd3boh.outertune.db.entities.FormatEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CachedStreamRepresentationTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val opus = CachedStreamRepresentation(251, "audio/webm;codecs=opus", 8)

    @Test
    fun urlExpiryOrRestartKeepsTheRepresentationOfCachedBytes() {
        val directory = temporaryFolder.newFolder()
        SimpleCache(directory, NoOpCacheEvictor()).let { cache ->
            try {
                pinStreamRepresentation("song", listOf(cache), opus)
                writeCachedBytes(cache, "song", 0, byteArrayOf(1, 2, 3))
            } finally { cache.release() }
        }
        SimpleCache(directory, NoOpCacheEvictor()).let { reopened ->
            try {
                assertEquals(opus, cachedStreamRepresentation("song", listOf(reopened)))
                pinStreamRepresentation("song", listOf(reopened), opus)
                assertEquals(3L, reopened.getCachedBytes("song", 0, 8))
                assertThrows(IOException::class.java) {
                    pinStreamRepresentation("song", listOf(reopened), opus.copy(itag = 140, mimeType = "audio/mp4"))
                }
                assertEquals(opus, cachedStreamRepresentation("song", listOf(reopened)))
                assertEquals(3L, reopened.getCachedBytes("song", 0, 8))
                pinStreamRepresentation("unknown-length", listOf(reopened), opus.copy(contentLength = null))
                writeCachedBytes(reopened, "unknown-length", 0, byteArrayOf(4, 5, 6))
                assertThrows(IOException::class.java) {
                    pinStreamRepresentation("unknown-length", listOf(reopened), opus.copy(contentLength = 2))
                }
                assertEquals(3L, reopened.getCachedBytes("unknown-length", 0, 3))
            } finally { reopened.release() }
        }
    }

    @Test
    fun failedZeroBytePlaybackCannotBlockNextIndependentlyAvailableFormat() {
        val playback = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val mediaId = "owned-stalled-audio"
        // Two legal synthetic formats for the same recording. The first request opened a
        // cache hole and recorded a validated choice, then failed before delivering any audio.
        val nextAuthorizedOffer = CachedStreamRepresentation(140, "audio/mp4;codecs=mp4a.40.2", 12L)
        try {
            val writer = checkNotNull(playback.startReadWriteNonBlocking(mediaId, 0, 8))
            try {
                pinStreamRepresentation(mediaId, listOf(playback, downloads), opus, recordContentLength = true)
            } finally {
                playback.releaseHoleSpan(writer)
            }
            assertEquals(0L, playback.getCachedBytes(mediaId, 0, 64))
            assertEquals(0L, downloads.getCachedBytes(mediaId, 0, 64))
            // The real Media3 release discarded the opened empty player cache entry;
            // it cannot notify the unused companion cache about its mirrored metadata.
            assertEquals(-1L, pinnedStreamContentLength(playback, mediaId))
            assertEquals(8L, pinnedStreamContentLength(downloads, mediaId))
            assertEquals(8L, downloads.getContentMetadata(mediaId).get(ContentMetadata.KEY_CONTENT_LENGTH, -1L))
            val recovered = prepareNextUncachedPlaybackAttempt(mediaId, playback, downloads)
            assertEquals("The next normal offer must not be constrained by a zero-byte orphan", null, recovered)
            assertEquals(-1L, downloads.getContentMetadata(mediaId).get(ContentMetadata.KEY_CONTENT_LENGTH, -1L))
            pinStreamRepresentation(mediaId, listOf(playback, downloads), nextAuthorizedOffer)
            assertEquals(nextAuthorizedOffer, cachedStreamRepresentation(mediaId, listOf(playback, downloads)))
            assertEquals(0L, playback.getCachedBytes(mediaId, 0, 64))
            assertEquals(0L, downloads.getCachedBytes(mediaId, 0, 64))
        } finally {
            downloads.release()
            playback.release()
        }
    }

    private fun prepareNextUncachedPlaybackAttempt(mediaId: String, playback: SimpleCache, downloads: SimpleCache): CachedStreamRepresentation? {
        var selectedRepresentation: CachedStreamRepresentation? = null
        val ordinaryResolver = DataSource.Factory {
            val route = ByteArrayDataSource(byteArrayOf(1, 2, 3))
            object : DataSource by route {
                override fun open(dataSpec: DataSpec): Long {
                    selectedRepresentation = cachedStreamRepresentation(mediaId, listOf(playback, downloads))
                    return route.open(dataSpec)
                }
            }
        }
        val guarded = trackStreamCacheUse(ordinaryResolver, playback, downloads, recoverBeforePlayback = true).createDataSource()
        try {
            guarded.open(testSpec(mediaId))
            return selectedRepresentation
        } finally {
            guarded.close()
        }
    }

    private fun testSpec(id: String): DataSpec = DataSpec.Builder().setUri(Uri.parse(id)).setKey(id).build()

    private fun orphanedPin(id: String, playback: SimpleCache, downloads: SimpleCache) {
        val hole = checkNotNull(playback.startReadWriteNonBlocking(id, 0, 8))
        try {
            pinStreamRepresentation(id, listOf(playback, downloads), opus, recordContentLength = true)
        } finally {
            playback.releaseHoleSpan(hole)
        }
    }

    @Test
    fun activeWriteAndActualReadEachProtectAnUnwrittenMirror() {
        val player = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val id = "still-active"
        try {
            orphanedPin(id, player, downloads)
            val write = checkNotNull(player.startReadWriteNonBlocking(id, 0, 8))
            try {
                assertTrue(player.hasCacheSpansOrLockedWrite(id))
                assertFalse(reclaimUnbackedStreamMirror(id, player, downloads))
                assertEquals(opus, cachedStreamRepresentation(id, listOf(player, downloads)))
            } finally { player.releaseHoleSpan(write) }

            val normal = DataSource.Factory { ByteArrayDataSource(byteArrayOf(7, 8)) }
            val openReader = trackStreamCacheUse(normal, player, downloads).createDataSource()
            try {
                assertEquals(2L, openReader.open(testSpec(id)))
                assertFalse(player.hasCacheSpansOrLockedWrite(id)) // The actual reader, not the cache hole, protects it.
                assertFalse(reclaimUnbackedStreamMirror(id, player, downloads))
                assertEquals(opus, cachedStreamRepresentation(id, listOf(player, downloads)))
            } finally { openReader.close() }
            assertTrue(reclaimUnbackedStreamMirror(id, player, downloads))
            assertEquals(null, cachedStreamRepresentation(id, listOf(player, downloads)))
        } finally {
            downloads.release()
            player.release()
        }
    }

    @Test
    fun retainedPartialBytesBlockRecoveryAndStayByteExact() {
        val player = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val id = "actual-partial"
        try {
            orphanedPin(id, player, downloads)
            val bytes = byteArrayOf(6, 8, 7)
            writeCachedBytes(player, id, 0, bytes)
            assertFalse(reclaimUnbackedStreamMirror(id, player, downloads))
            assertEquals(3L, player.getCachedBytes(id, 0, 64))
            assertArrayEquals(bytes, checkNotNull(player.getCachedSpans(id).single().file).readBytes())
            assertEquals(opus, cachedStreamRepresentation(id, listOf(player, downloads),
                FormatEntity(id = id, itag = opus.itag, mimeType = "audio/webm", codecs = "opus", bitrate = 128000, sampleRate = null, contentLength = 8L)))
        } finally {
            downloads.release()
            player.release()
        }
    }

    @Test
    fun retryReconciliationLeavesIndependentMetadataAndDoesNotTouchUnrelatedSong() {
        val player = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val id = "zero-length-witness"
        try {
            orphanedPin(id, player, downloads)
            downloads.applyContentMetadataMutations(id, ContentMetadataMutations().set("independent-provenance", "unchanged"))
            ContentMetadataMutations.setContentLength(ContentMetadataMutations(), 15).also {
                downloads.applyContentMetadataMutations(id, it) // no assertion that this foreign length is ours
            }
            pinStreamRepresentation("another-track", listOf(downloads), opus)
            assertTrue(reclaimUnbackedStreamMirror(id, player, downloads))
            val metadata = downloads.getContentMetadata(id)
            assertEquals("unchanged", metadata.get("independent-provenance", ""))
            assertEquals(15L, metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L))
            assertEquals(-1L, pinnedStreamContentLength(downloads, id))
            assertEquals(opus, cachedStreamRepresentation("another-track", listOf(downloads)))
        } finally {
            downloads.release()
            player.release()
        }
    }

    @Test
    fun idleMirrorsFromBothCachesDoNotPinAFormatWhichNeverDeliveredAByte() {
        val player = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val id = "unwritten-two-cache-resolution"
        val caches = listOf(player, downloads)
        try {
            // Validate the exact legacy decision on the same Media3 input before the Preview path.
            pinStreamRepresentation(id, caches, opus, recordContentLength = true)
            caches.forEachIndexed { index, cache ->
                assertFalse(cache.hasCacheSpansOrLockedWrite(id))
                cache.applyContentMetadataMutations(id, ContentMetadataMutations().set("fixture-origin", index.toLong()))
            }
            assertFalse(reclaimUnbackedStreamMirror(id, player, downloads, allowBothMirrors = false))
            assertThrows(IOException::class.java) {
                pinStreamRepresentation(id, caches, opus.copy(itag = 140), recordContentLength = true)
            }
            val replacement = CachedStreamRepresentation(140, "audio/mp4;codecs=mp4a.40.2", 12L)
            assertTrue(reclaimUnbackedStreamMirror(id, player, downloads, allowBothMirrors = true))
            assertEquals(null, cachedStreamRepresentation(id, caches))
            pinStreamRepresentation(id, caches, replacement, recordContentLength = true)
            caches.forEachIndexed { index, cache ->
                assertEquals(index.toLong(), cache.getContentMetadata(id).get("fixture-origin", -1L))
            }
            assertEquals(replacement, cachedStreamRepresentation(id, caches))
        } finally {
            downloads.release()
            player.release()
        }
    }

    @Test
    fun twoMirrorsCannotEjectThePinWhileEitherCacheContainsAudioOrHoldsAWrite() {
        val player = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            val caches = listOf(player, downloads)
            for ((index, selected) in caches.withIndex()) {
                val id = "owned-partial-$index"
                pinStreamRepresentation(id, caches, opus, recordContentLength = true)
                val hole = checkNotNull(selected.startReadWriteNonBlocking(id, 0, 3))
                try {
                    assertFalse(reclaimUnbackedStreamMirror(id, player, downloads, allowBothMirrors = true))
                } finally {
                    selected.releaseHoleSpan(hole)
                }
                pinStreamRepresentation(id, caches, opus, recordContentLength = true)
                val expected = byteArrayOf(1, 2, 3)
                writeCachedBytes(selected, id, 0L, expected)
                assertFalse(reclaimUnbackedStreamMirror(id, player, downloads, allowBothMirrors = true))
                assertEquals(opus, cachedStreamRepresentation(id, caches))
                assertArrayEquals(expected, checkNotNull(selected.getCachedSpans(id).single().file).readBytes())
            }
        } finally {
            downloads.release()
            player.release()
        }
    }

    @Test
    fun incompatiblePlayerAndDownloadBytesFailWithoutRemovingEitherCopy() {
        val player = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        val downloads = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            pinStreamRepresentation("song", listOf(player), opus)
            writeCachedBytes(player, "song", 0, byteArrayOf(1, 2, 3))
            pinStreamRepresentation("song", listOf(downloads), opus.copy(contentLength = 9))
            writeCachedBytes(downloads, "song", 0, ByteArray(9))
            assertThrows(IOException::class.java) { cachedStreamRepresentation("song", listOf(player, downloads)) }
            assertEquals(3L, player.getCachedBytes("song", 0, 8))
            assertEquals(9L, downloads.getCachedBytes("song", 0, 9))
        } finally {
            downloads.release()
            player.release()
        }
    }
}
