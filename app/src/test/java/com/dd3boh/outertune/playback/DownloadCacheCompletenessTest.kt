package com.dd3boh.outertune.playback

import android.net.Uri
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.common.C
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import java.util.NavigableSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadCacheCompletenessTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun boundedPlaybackNeedsTheExactItemKeyAnExplicitEndAndEveryByteFromThatResource() {
        val cache = SimpleCache(temporaryFolder.newFolder("bounded"), NoOpCacheEvictor())
        try {
            val download = completedDownload(6L)
            val bytes = byteArrayOf(1, 2, 3, 4, 5, 6)
            writeCachedBytes(cache, "song", 0, bytes.copyOfRange(0, 3))
            cache.applyContentMetadataMutations("song", ContentMetadataMutations().also {
                ContentMetadataMutations.setContentLength(it, 6L)
            })
            assertNull(boundedDownloadPlayback(cache, download, "song"))
            writeCachedBytes(cache, "song", 3, bytes.copyOfRange(3, 6))
            assertEquals(6L, boundedDownloadPlayback(cache, download, "song")?.length)
            assertNull(boundedDownloadPlayback(cache, download, "other song"))
            assertNull(boundedDownloadPlayback(cache, completedDownload(6L, "other-key"), "song"))
            assertNull(boundedDownloadPlayback(cache, completedDownload(3L), "song"))
            cache.applyContentMetadataMutations("song", ContentMetadataMutations().remove("exo_len"))
            assertTrue(hasCompleteDownloadCache(cache, download))
            assertNull(boundedDownloadPlayback(cache, download, "song"))
        } finally {
            cache.release()
        }
    }

    @Test
    fun completedIndexEntryIsNotPlayableOfflineUntilEveryByteIsCached() {
        val cache = SimpleCache(temporaryFolder.newFolder("cache"), NoOpCacheEvictor())
        try {
            val download = Download(
                DownloadRequest.Builder("song", Uri.parse("https://example.com/song"))
                    .setCustomCacheKey("song")
                    .build(),
                Download.STATE_COMPLETED,
                1L,
                2L,
                6L,
                Download.STOP_REASON_NONE,
                Download.FAILURE_REASON_NONE,
            )
            writeCachedBytes(cache, "song", 0L, byteArrayOf(1, 2, 3))

            assertFalse(hasCompleteDownloadCache(cache, download))

            writeCachedBytes(cache, "song", 3L, byteArrayOf(4, 5, 6))
            assertTrue(hasCompleteDownloadCache(cache, download))
        } finally {
            cache.release()
        }
    }

    @Test
    fun unknownLengthDoesNotTreatOneCachedByteAsACompleteOpenEndedDownload() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            val download = completedDownload(C.LENGTH_UNSET.toLong())
            writeCachedBytes(cache, "song", 0L, byteArrayOf(1))
            assertFalse(hasCompleteDownloadCache(cache, download))
            cache.applyContentMetadataMutations("song", ContentMetadataMutations().set("exo_len", 6L))
            assertFalse(hasCompleteDownloadCache(cache, download))
        } finally {
            cache.release()
        }
    }

    @Test
    fun metadataLengthAndCustomCacheKeyProveUnknownLengthDownloadCompleteness() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            val download = completedDownload(-1L, "audio-key")
            writeCachedBytes(cache, "audio-key", 0L, byteArrayOf(1, 2, 3, 4, 5, 6))
            cache.applyContentMetadataMutations("audio-key", ContentMetadataMutations().set("exo_len", 6L))
            assertTrue(hasCompleteDownloadCache(cache, download))
        } finally {
            cache.release()
        }
    }

    @Test
    fun externallyTruncatedCacheFileDoesNotCountAsAnOfflineCopy() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            writeCachedBytes(cache, "song", 0L, byteArrayOf(1, 2, 3, 4, 5, 6))
            cache.getCachedSpans("song").first().file!!.writeBytes(byteArrayOf(1))

            assertFalse(hasCompleteDownloadCache(cache, completedDownload(6L)))
        } finally {
            cache.release()
        }
    }

    @Test
    fun externallyDeletedCacheFileDoesNotCountAsAnOfflineCopy() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            writeCachedBytes(cache, "song", 0L, byteArrayOf(1, 2, 3, 4, 5, 6))
            assertTrue(cache.getCachedSpans("song").first().file!!.delete())

            assertFalse(hasCompleteDownloadCache(cache, completedDownload(6L)))
        } finally {
            cache.release()
        }
    }

    @Test
    fun rangeRemovedDuringSeparateObservationIsNotReadyOrSkippedByDownloadPreflight() {
        for (removeEntireResource in listOf(false, true)) {
            val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
            try {
                val completed = completedDownload(6L)
                writeCachedBytes(cache, "song", 0L, byteArrayOf(1, 2, 3))
                writeCachedBytes(cache, "song", 3L, byteArrayOf(4, 5, 6))
                assertTrue(hasCompleteDownloadCache(cache, completed))
                val changed = object : Cache by cache {
                    override fun getCachedSpans(key: String): NavigableSet<CacheSpan> {
                        check(key == "song")
                        if (removeEntireResource) cache.removeResource(key)
                        else cache.getCachedSpans(key).lastOrNull()?.takeIf { it.position == 3L }?.let(cache::removeSpan)
                        return cache.getCachedSpans(key)
                    }
                }
                val ready = hasCompleteDownloadCache(changed, completed)
                val status = downloadManagementStatusForStorage(completed.state, completed.stopReason,
                    DownloadExternalAvailability.ABSENT, ready)
                val plan = planDownloads(listOf(DownloadCandidate("song", "Owned fixture",
                    state = completed.state, hasCompleteCache = ready)))
                assertEquals(if (removeEntireResource) 0L else 3L, cache.getCachedBytes("song", 0, 6))
                assertEquals("OT049_COHERENT_READY allRemoved=$removeEntireResource ready=$ready " +
                    "status=$status skipped=${plan.alreadyDownloaded} queued=${plan.toQueue.size}",
                    Triple(false, DownloadManagementStatus.UNAVAILABLE, 1),
                    Triple(ready, status, plan.toQueue.size))
            } finally {
                cache.release()
            }
        }
    }

    @Test
    fun contradictoryPositiveEndsDoNotPromoteTheLargerCompleteRange() {
        val cache = SimpleCache(temporaryFolder.newFolder("contradictory-ends"), NoOpCacheEvictor())
        try {
            val ownedBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
            writeCachedBytes(cache, "song", 0, ownedBytes)
            cache.applyContentMetadataMutations("song", ContentMetadataMutations().set("exo_len", 8L))
            val metadataBefore = cache.getContentMetadata("song")
            val spansBefore = cache.getCachedSpans("song")
            val indexed = completedDownload(6L)
            assertEquals(DownloadCacheCoverage.UNKNOWN, observeDownloadCacheCoverage(cache, indexed))
            assertFalse(hasCompleteDownloadCache(cache, indexed))
            assertNull(boundedDownloadPlayback(cache, indexed, "song"))
            assertNull(downloadRegistryState(cache, indexed))
            assertEquals(metadataBefore, cache.getContentMetadata("song"))
            assertEquals(spansBefore, cache.getCachedSpans("song"))
            assertEquals(8L, cache.getCachedBytes("song", 0, 8))
        } finally { cache.release() }
    }

    @Test
    fun conflictWithPinnedRepresentationPreservesAlreadyVerifiedExternalCopy() {
        val cache = SimpleCache(temporaryFolder.newFolder("pinned-conflict"), NoOpCacheEvictor())
        try {
            val indexed = completedDownload(6L)
            val date = java.time.LocalDateTime.of(2026, 12, 22, 16, 0)
            writeCachedBytes(cache, "song", 0, byteArrayOf(1, 2, 3, 4, 5, 6))
            cache.applyContentMetadataMutations("song", ContentMetadataMutations()
                .set("exo_len", 6L)
                .set("custom_outertune_stream_length", 4L))
            assertEquals(DownloadCacheCoverage.UNKNOWN, observeDownloadCacheCoverage(cache, indexed))
            assertEquals(date, downloadRegistryState(cache, indexed, date))
            assertNull(boundedDownloadPlayback(cache, indexed, "song"))
            assertEquals(6L, cache.getCachedBytes("song", 0, 6))
            cache.applyContentMetadataMutations("song", ContentMetadataMutations()
                .set("custom_outertune_stream_length", 6L))
            assertTrue(hasCompleteDownloadCache(cache, indexed))
            assertEquals(6L, boundedDownloadPlayback(cache, indexed, "song")?.length)
        } finally { cache.release() }
    }

    @Test
    fun surplusOutsideAnAgreedEndNeverChangesTheBoundOrRemovesCachedBytes() {
        for (split in listOf(false, true)) {
            val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
            try {
                val indexed = completedDownload(6L)
                if (split) {
                    writeCachedBytes(cache, "song", 0, byteArrayOf(1, 2, 3, 4, 5, 6))
                    writeCachedBytes(cache, "song", 6, byteArrayOf(7, 8))
                } else {
                    writeCachedBytes(cache, "song", 0, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
                }
                cache.applyContentMetadataMutations("song", ContentMetadataMutations().set("exo_len", 6L))
                val original = cache.getCachedSpans("song")
                assertEquals(DownloadCacheCoverage.COMPLETE, observeDownloadCacheCoverage(cache, indexed))
                assertEquals(6L, boundedDownloadPlayback(cache, indexed, "song")?.length)
                assertEquals(original, cache.getCachedSpans("song"))
                assertEquals(8L, cache.getCachedBytes("song", 0, 8))
            } finally { cache.release() }
        }
    }

    @Test
    fun invalidZeroIsNotAnUnknownLengthAndConflictingBoundsDoNotBecomeMissing() {
        assertEquals(6L, consistentDownloadCacheEnd(-1, 6, -1))
        assertEquals(6L, consistentDownloadCacheEnd(6, -1, 6))
        assertNull(consistentDownloadCacheEnd(6, 0, 6))
        assertNull(consistentDownloadCacheEnd(0, 6, -1))
        assertNull(consistentDownloadCacheEnd(6, 8, 8))
        assertNull(consistentDownloadCacheEnd(-1, -1, -1))
    }

    private fun completedDownload(length: Long, key: String = "song") = Download(
        DownloadRequest.Builder("song", Uri.parse("https://example.com/song")).setCustomCacheKey(key).build(),
        Download.STATE_COMPLETED, 1L, 2L, length, Download.STOP_REASON_NONE, Download.FAILURE_REASON_NONE,
    )
}
