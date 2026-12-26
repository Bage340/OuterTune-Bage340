package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.SongEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadRegistryPublicationTest {
    @Test fun partialFolderObservationMergesFreshPathsWithoutChangingUnknownRowsOrStatuses() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        val earlier = LocalDateTime.of(2026, 12, 17, 12, 0)
        val now = earlier.plusMinutes(5)
        val unknownPath = "content://own.example/tree/A/document/previous"
        val freshPath = "content://own.example/tree/B/document/fresh"
        val initial = mapOf("previous" to earlier, "queued" to DownloadUtil.STATE_DOWNLOADING)
        val registry = MutableStateFlow(initial)
        try {
            val previous = SongEntity("previous", "Unknown own folder", localPath = unknownPath, dateDownload = earlier, liked = true)
            val queued = SongEntity("queued", "Other in-progress item", localPath = null, dateDownload = DownloadUtil.STATE_DOWNLOADING)
            database.insert(previous)
            database.insert(queued)
            database.insert(SongEntity("fresh", "Healthy new item", localPath = null))
            publishObservedExternalDownloads(database, emptyMap(), emptyMap(), registry)
            assertEquals(initial, registry.value)
            publishObservedExternalDownloads(database, mapOf("fresh" to now), mapOf("fresh" to freshPath), registry)
            assertEquals(initial + ("fresh" to now), registry.value)
            assertEquals(previous, database.song("previous").first()!!.song)
            assertEquals(queued, database.song("queued").first()!!.song)
            assertEquals(freshPath, database.song("fresh").first()!!.song.localPath)
            assertEquals(now, database.song("fresh").first()!!.song.dateDownload)
        } finally {
            database.close()
        }
    }

    @Test fun validatedProviderOnlyDownloadIsPublishedWithItsContentReference() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        val date = LocalDateTime.of(2026, 12, 17, 12, 0)
        val registry = MutableStateFlow<Map<String, LocalDateTime>>(emptyMap())
        val downloadsProvider = Uri.parse(
            "content://com.android.providers.downloads.documents/tree/raw%3A%2FDownload%2Ffixture" +
                "/document/raw%3A%2FDownload%2Ffixture%2Fcomplete.mka"
        )
        val externalStorage = Uri.parse(
            "content://com.android.externalstorage.documents/tree/primary%3AMusic" +
                "/document/primary%3AMusic%2Fcomplete.mka"
        )
        val legacyFile = File("/storage/emulated/0/Music/complete.mka")
        try {
            database.insert(SongEntity("saf", "Provider fixture", liked = true, localPath = null))
            database.insert(SongEntity("legacy", "Filesystem fixture", localPath = null))
            val states = mapOf("saf" to date, "legacy" to date)
            val locations = mapOf(
                "saf" to externalDownloadReference(downloadsProvider, null),
                "legacy" to externalDownloadReference(externalStorage, legacyFile),
            )
            publishDownloadRegistry(database, states, locations, emptySet(), registry)
            val providerSong = database.song("saf").first()!!.song
            assertEquals(downloadsProvider.toString(), providerSong.localPath)
            assertEquals(date, providerSong.dateDownload)
            assertTrue(providerSong.liked)
            assertEquals(legacyFile.absolutePath, database.song("legacy").first()!!.song.localPath)
            assertEquals(states, registry.value)
        } finally {
            database.close()
        }
    }

    @Test fun unsupportedReferenceIsNotConvertedIntoAPhysicalPathOrAPublicUrl() {
        for (reference in listOf(
            "https://example.invalid/tree/root/document/track.mka",
            "content:///tree/root/document/track.mka",
            "content://com.android.providers.downloads.documents/tree/root",
        )) {
            assertThrows(IOException::class.java) { externalDownloadReference(Uri.parse(reference), null) }
        }
    }

    @Test fun registryWaitsForDatabaseCommitAndPublishesAnIndependentMap() = runBlocking {
        val blocked = AtomicBoolean(false)
        val transactionStarted = CountDownLatch(1)
        val releaseTransaction = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val delegate = Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor { command ->
                executor.execute {
                    if (blocked.get()) {
                        transactionStarted.countDown()
                        check(releaseTransaction.await(10, TimeUnit.SECONDS))
                    }
                    command.run()
                }
            }.build()
        val database = MusicDatabase(delegate)
        val date = LocalDateTime.of(2026, 9, 1, 12, 0)
        val initial = mapOf("song" to date)
        val registry = MutableStateFlow(initial)
        val states = mutableMapOf<String, LocalDateTime?>("song" to null)
        try {
            database.insert(SongEntity("song", "Fixture", localPath = "/old/song.mka", dateDownload = date, liked = true))
            blocked.set(true)
            val update = async(Dispatchers.IO) {
                publishDownloadRegistry(database, states, emptyMap(), setOf("song"), registry)
            }
            assertTrue(transactionStarted.await(5, TimeUnit.SECONDS))
            assertFalse(update.isCompleted)
            assertEquals(initial, registry.value)
            releaseTransaction.countDown()
            update.await()

            assertTrue(registry.value.isEmpty())
            states["song"] = date
            assertTrue(registry.value.isEmpty())
            val song = database.song("song").first()!!.song
            assertEquals(null, song.dateDownload)
            assertEquals(null, song.localPath)
            assertTrue(song.liked)
            assertEquals("Fixture", song.title)
        } finally {
            releaseTransaction.countDown()
            database.close()
            executor.shutdownNow()
        }
    }
}
