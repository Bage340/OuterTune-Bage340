package com.dd3boh.outertune.playback.downloadManager

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.playback.DownloadCacheCopyOutcome
import com.dd3boh.outertune.playback.copyCachedDownload
import com.dd3boh.outertune.playback.writeCachedBytes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.NavigableSet

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadManagerOtTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun migrationSaveFailureIsReportedToCallerBeforeCachedAudioCanBeRemoved() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val unavailableDirectory = DownloadDirectoryManagerOt(context, Uri.EMPTY, emptyList())
        val manager = DownloadManagerOt(unavailableDirectory)

        assertThrows(IOException::class.java) {
            manager.enqueue("R4v3-B0y", byteArrayOf(1, 2, 3), "Track")
        }
    }

    @Test
    fun verifiedCopyRetainsTheOnlyAudioCopyWhenDestinationIsUnavailable() {
        val storage = DownloadDirectoryManagerOt(ApplicationProvider.getApplicationContext<Application>(), Uri.EMPTY, emptyList())
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            addCachedBytes(cache)
            assertThrows(IOException::class.java) { copyCachedDownload(cache, completedDownload(), storage, Uri.EMPTY, "Track") }
            assertTrue(cache.isCached("song", 0, 6))
        } finally {
            cache.release()
        }
    }

    @Test
    fun verifiedCopyPreservesBothCopiesEvenWhenTheOperationSucceeds() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            addCachedBytes(cache)
            assertExactExport(cache)
            assertTrue(cache.isCached("song", 0, 6))
        } finally {
            cache.release()
        }
    }

    @Test
    fun incompleteSourceIsNeverPublishedOrRemovedDuringVerifiedCopy() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            writeCachedBytes(cache, "song", 0L, byteArrayOf(1, 2, 3))
            val (dir, storage) = fixtureDirectory()
            assertEquals(DownloadCacheCopyOutcome.INCOMPLETE_OR_STALE,
                copyCachedDownload(cache, completedDownload(), storage, requireNotNull(storage.mainDir).uri, "Track"))
            assertTrue(dir.listFiles()!!.isEmpty())
            assertTrue(cache.isCached("song", 0, 3))
        } finally {
            cache.release()
        }
    }

    @Test
    fun verifiedCopyDoesNotAppendUnindexedBytesFromAnExtendedSpanFile() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            addCachedBytes(cache)
            cache.getCachedSpans("song").first().file!!.appendBytes(byteArrayOf(99, 100))
            assertExactExport(cache)
            assertTrue(cache.isCached("song", 0, 6))
            assertEquals(2, cache.getCachedSpans("song").size)
        } finally {
            cache.release()
        }
    }

    @Test
    fun verifiedCopyDoesNotAppendSpansBeyondTheCompletedDownload() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            addCachedBytes(cache)
            writeCachedBytes(cache, "song", 9L, byteArrayOf(99, 100, 101))
            assertExactExport(cache)
            assertTrue(cache.isCached("song", 9, 3))
        } finally {
            cache.release()
        }
    }

    @Test
    fun verifiedCopyClipsTheFinalSpanToTheCompletedLength() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            writeCachedBytes(cache, "song", 0L, byteArrayOf(1, 2, 3, 4, 5, 6, 99, 100))
            assertExactExport(cache)
            assertTrue(cache.isCached("song", 0, 8))
        } finally {
            cache.release()
        }
    }

    @Test
    fun verifiedCopyRejectsReadTimeTruncationWithoutPublishingOrRemovingRemainingAudio() {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            addCachedBytes(cache)
            val spans = cache.getCachedSpans("song")
            val changingCache = changeBeforeCopy(cache) {
                RandomAccessFile(spans.last().file!!, "rw").use { it.setLength(1) }
            }
            val (dir, storage) = fixtureDirectory()
            assertThrows(IOException::class.java) {
                copyCachedDownload(changingCache, completedDownload(), storage, requireNotNull(storage.mainDir).uri, "Track")
            }
            assertTrue(dir.listFiles()!!.isEmpty())
            assertTrue(cache.getCachedSpans("song").size == 2)
            assertArrayEquals(byteArrayOf(1, 2, 3), spans.first().file!!.readBytes())
            assertArrayEquals(byteArrayOf(4), spans.last().file!!.readBytes())
        } finally {
            cache.release()
        }
    }

    @Test
    fun verifiedCopyRejectsLostLeadingCoverageAndPreservesRemainingAudio() {
        assertLostCoverageIsNotPublished(removeFirst = true)
    }

    @Test
    fun verifiedCopyRejectsLostTrailingCoverageAndPreservesRemainingAudio() {
        assertLostCoverageIsNotPublished(removeFirst = false)
    }

    private fun assertLostCoverageIsNotPublished(removeFirst: Boolean) {
        val cache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor())
        try {
            addCachedBytes(cache)
            val spans = cache.getCachedSpans("song")
            val remaining = if (removeFirst) spans.last() else spans.first()
            val changingCache = changeBeforeCopy(cache) {
                cache.removeSpan(if (removeFirst) spans.first() else spans.last())
            }
            val (dir, storage) = fixtureDirectory()
            assertThrows(IOException::class.java) {
                copyCachedDownload(changingCache, completedDownload(), storage, requireNotNull(storage.mainDir).uri, "Track")
            }
            assertTrue(dir.listFiles()!!.isEmpty())
            assertTrue(cache.getCachedSpans("song").single() == remaining)
            assertArrayEquals(if (removeFirst) byteArrayOf(4, 5, 6) else byteArrayOf(1, 2, 3), remaining.file!!.readBytes())
        } finally {
            cache.release()
        }
    }

    private fun fixtureDirectory(): Pair<File, DownloadDirectoryManagerOt> {
        val dir = temporaryFolder.newFolder()
        val storage = DownloadDirectoryManagerOt(ApplicationProvider.getApplicationContext<Application>(), Uri.EMPTY, emptyList())
        storage.mainDir = DocumentFile.fromFile(dir)
        storage.allDirs = listOf(requireNotNull(storage.mainDir))
        return dir to storage
    }

    private fun assertExactExport(cache: Cache) {
        val (dir, storage) = fixtureDirectory()
        assertEquals(DownloadCacheCopyOutcome.COPIED,
            copyCachedDownload(cache, completedDownload(), storage, requireNotNull(storage.mainDir).uri, "Track"))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), dir.listFiles()!!.single().readBytes())
    }

    private fun changeBeforeCopy(cache: Cache, change: () -> Unit): Cache = object : Cache by cache {
        private var spanReads = 0

        override fun getCachedSpans(key: String): NavigableSet<CacheSpan> {
            if (++spanReads == 2) change()
            return cache.getCachedSpans(key)
        }
    }

    private fun addCachedBytes(cache: SimpleCache) {
        writeCachedBytes(cache, "song", 0L, byteArrayOf(1, 2, 3))
        writeCachedBytes(cache, "song", 3L, byteArrayOf(4, 5, 6))
    }

    private fun completedDownload() = Download(
        DownloadRequest.Builder("song", Uri.parse("https://example.com/song")).setCustomCacheKey("song").build(),
        Download.STATE_COMPLETED, 1L, 2L, 6L, Download.STOP_REASON_NONE, Download.FAILURE_REASON_NONE,
    )
}
