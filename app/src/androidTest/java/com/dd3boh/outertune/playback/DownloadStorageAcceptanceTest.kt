package com.dd3boh.outertune.playback

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dd3boh.outertune.playback.downloadManager.DownloadDirectoryManagerOt
import com.dd3boh.outertune.playback.downloadManager.DownloadManagerOt
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DownloadStorageAcceptanceTest {
    private lateinit var context: Context
    private lateinit var directory: File
    private lateinit var cache: SimpleCache
    private val bytes = byteArrayOf(1, 2, 3, 4, 5, 6)
    private val authority = "com.dd3boh.outertune.b3.acceptance.fixture"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("Storage acceptance uses the isolated Preview debug package", context.packageName == "com.dd3boh.outertune.preview.debug")
        directory = File(context.cacheDir, "download-acceptance-${UUID.randomUUID()}")
        check(directory.mkdirs())
        cache = SimpleCache(File(directory, "cache"), NoOpCacheEvictor())
    }

    @After
    fun tearDown() {
        try {
            if (::cache.isInitialized) cache.release()
        } finally {
            if (::directory.isInitialized) check(directory.deleteRecursively())
        }
    }

    @Test
    fun migrationPublishesExactBytesBeforeRemovingSourceAndDeletedDestinationIsNotReady() {
        write(bytes)
        val destination = File(directory, "destination").apply { check(mkdirs()) }
        val storage = DownloadDirectoryManagerOt(context, Uri.EMPTY, emptyList()).apply {
            mainDir = DocumentFile.fromFile(destination)
            allDirs = listOf(requireNotNull(mainDir))
        }
        val manager = DownloadManagerOt(storage)
        val saved = migrateCachedDownload(cache, completed()) { data ->
            assertTrue(hasCompleteDownloadCache(cache, completed()))
            assertArrayEquals(bytes, data)
            manager.enqueue("song", data, "Fixture")
        }
        assertNotNull(saved)
        assertArrayEquals(bytes, context.contentResolver.openInputStream(requireNotNull(saved))!!.use { it.readBytes() })
        assertEquals(setOf("song"), storage.getAvailableFiles(false).keys)
        assertEquals(1, destination.listFiles()!!.size)
        assertFalse(destination.listFiles()!!.single().name.endsWith(".partial"))
        assertFalse(hasCompleteDownloadCache(cache, completed()))
        assertTrue(destination.listFiles()!!.single().delete())
        assertNull(storage.getFilePathIfExists("song"))
        assertTrue(storage.getAvailableFiles(false).isEmpty())
        assertNull(downloadRegistryState(cache, completed()))
    }

    @Test
    fun interruptedNativeCopyRemovesPendingDestinationButRetainsSource() {
        write(bytes)
        val destination = File(directory, "interrupted").apply { check(mkdirs()) }
        val storage = DownloadDirectoryManagerOt(context, Uri.EMPTY, emptyList()).apply {
            mainDir = DocumentFile.fromFile(destination)
            allDirs = listOf(requireNotNull(mainDir))
        }
        val interrupted = object : InputStream() {
            private var position = 0
            override fun read(): Int {
                if (position == 3) throw IOException("Synthetic copy interruption")
                return bytes[position++].toInt()
            }
        }
        assertThrows(IOException::class.java) {
            migrateCachedDownload(cache, completed()) {
                storage.saveFile("song", interrupted, "Fixture") ?: throw IOException("No destination")
            }
        }
        assertTrue(hasCompleteDownloadCache(cache, completed()))
        assertTrue(destination.listFiles()!!.isEmpty())
        assertTrue(storage.getAvailableFiles(false).isEmpty())
    }

    @Test
    fun unavailableMigrationDestinationRetainsOnlyAudioCopy() {
        write(bytes)
        val manager = DownloadManagerOt(DownloadDirectoryManagerOt(context, Uri.EMPTY, emptyList()))
        assertThrows(IOException::class.java) {
            migrateCachedDownload(cache, completed()) { manager.enqueue("song", it, "Fixture") }
        }
        assertTrue(hasCompleteDownloadCache(cache, completed()))
        assertArrayEquals(bytes, cache.getCachedSpans("song").single().file!!.readBytes())
    }

    @Test
    fun shortenedIndexCannotPublishPartialPinnedRepresentation() {
        pinStreamRepresentation("song", listOf(cache), CachedStreamRepresentation(251, "audio/webm", 6))
        write(bytes.copyOf(3))
        var published = false
        assertFalse(hasCompleteDownloadCache(cache, completed(3)))
        assertNull(migrateCachedDownload(cache, completed(3)) { published = true; Uri.EMPTY })
        assertFalse(published)
        assertTrue(cache.isCached("song", 0, 3))
    }

    @Test
    fun removedOrTruncatedSpanCannotKeepCompletedRegistryState() {
        write(bytes)
        assertNotNull(downloadRegistryState(cache, completed()))
        val file = cache.getCachedSpans("song").single().file!!
        file.writeBytes(bytes.copyOf(1))
        assertNull(downloadRegistryState(cache, completed()))
        assertTrue(file.delete())
        assertNull(downloadRegistryState(cache, completed()))
    }

    @Test
    fun binderProviderFailurePreservesPriorIndexAndRecoversWithoutDeletingFiles() {
        val resolver = context.contentResolver
        resolver.call(authority, "available", null, null)
        try {
            val tree = DocumentsContract.buildTreeDocumentUri(authority, "root")
            val manager = DownloadDirectoryManagerOt(context, tree, emptyList())
            val before = manager.getAvailableFiles(false)
            assertEquals(setOf("song"), before.keys)
            resolver.call(authority, "unavailable", null, null)
            assertThrows(Exception::class.java) { manager.getAvailableFiles(false) }
            assertEquals(before, manager.getAvailableFiles(true))
            resolver.call(authority, "available", null, null)
            assertEquals(before, manager.getAvailableFiles(false))
        } finally {
            resolver.call(authority, "available", null, null)
        }
    }

    private fun write(data: ByteArray) {
        val hole = cache.startReadWrite("song", 0, data.size.toLong())
        try {
            val file = cache.startFile("song", 0, data.size.toLong())
            file.writeBytes(data)
            cache.commitFile(file, data.size.toLong())
        } finally {
            cache.releaseHoleSpan(hole)
        }
    }

    private fun completed(length: Long = 6) = Download(
        DownloadRequest.Builder("song", Uri.parse("https://example.invalid/fixture")).build(),
        Download.STATE_COMPLETED, 1L, 2L, length, Download.STOP_REASON_NONE, Download.FAILURE_REASON_NONE,
    )
}
