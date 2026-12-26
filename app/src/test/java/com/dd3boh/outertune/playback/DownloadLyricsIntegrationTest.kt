package com.dd3boh.outertune.playback

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.room.Room
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.constants.LyricSourcePrefKey
import com.dd3boh.outertune.playback.downloadManager.DownloadDirectoryManagerOt
import com.dd3boh.outertune.playback.downloadManager.buildDownloadFileName
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.lyrics.DownloadedLyricsSync
import com.dd3boh.outertune.lyrics.LyricsFetchResult
import com.dd3boh.outertune.lyrics.LyricsFetchRole
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.lyrics.LyricsProvider
import com.dd3boh.outertune.lyrics.LyricsSyncOutcome
import com.dd3boh.outertune.lyrics.LyricsSyncPhase
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.utils.dataStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadLyricsIntegrationTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val metadata = MediaMetadata("owned", "Owned download",
        listOf(MediaMetadata.Artist("owned-artist", "Owned artist")), 120, genre = null)
    private val audio = ByteArray(65_537) { index -> (index * 37).toByte() }
    private val text = "[00:00.00]Owned lyrics"

    @Test
    fun realDownloadUtilCompletesAudioWhileAutomaticLyricsProviderIsSuspended() = fixture { fixture ->
        fixture.seedPlayer()
        assertEquals(0, fixture.provider.calls.get())
        fixture.start()
        await { fixture.provider.started.isCompleted && fixture.completed() }
        assertFalse(fixture.provider.release.isCompleted)
        assertNull(fixture.lyrics())
        assertTrue(hasCompleteDownloadCache(fixture.downloadCache, fixture.util.downloadManager.downloadIndex.getDownload(metadata.id)!!))
        fixture.finishLyrics()
        assertEquals(text, fixture.lyrics()?.lyrics)
        assertEquals(1, fixture.provider.calls.get())
    }

    @Test
    fun identicalStoredLyricsKeepPayloadAndTimestampWithoutSqlWrites() = fixture { fixture ->
        val original = LyricsEntity(metadata.id, text, provider = fixture.provider.name,
            lastCheckedAt = 123, providerSignature = fixture.provider.id)
        fixture.writeLyrics(original)
        fixture.trackLyricWrites()
        fixture.seedPlayer()
        fixture.start()
        await { fixture.provider.started.isCompleted && fixture.completed() }
        fixture.finishLyrics()
        assertEquals(original, fixture.lyrics())
        assertEquals(0, fixture.lyricWrites())
        assertEquals(1, fixture.provider.calls.get())
    }

    @Test
    fun manualEditDuringDownloadLookupSurvivesLateProviderResult() = fixture { fixture ->
        fixture.seedPlayer()
        fixture.start()
        await { fixture.provider.started.isCompleted && fixture.completed() }
        val manual = LyricsEntity(metadata.id, "Owned manual edit")
        fixture.writeLyrics(manual)
        fixture.trackLyricWrites()
        fixture.finishLyrics()
        assertEquals(manual, fixture.lyrics())
        assertEquals(0, fixture.lyricWrites())
        assertEquals(1, fixture.provider.calls.get())
    }

    @Test
    fun listeningAndDownloadRefreshesShareOneAutomaticProviderLookup() = fixture { fixture ->
        fixture.seedPlayer()
        fixture.start()
        await { fixture.provider.started.isCompleted && fixture.completed() }
        runBlocking(Dispatchers.IO) { withTimeout(5_000) { fixture.helper.refreshAutomatically(metadata) } }
        assertEquals(1, fixture.provider.calls.get())
        fixture.finishLyrics()
        assertEquals(text, fixture.lyrics()?.lyrics)
        assertEquals(1, fixture.provider.calls.get())
    }

    @Test
    fun downloadedLyricsRemainReadableAfterFileBackedRoomReopenWithoutProviderAccess() {
        val path = temporaryFolder.root.resolve("owned-offline.db").absolutePath
        fixture(databasePath = path) { fixture ->
            fixture.seedPlayer()
            fixture.start()
            await { fixture.provider.started.isCompleted && fixture.completed() }
            fixture.finishLyrics()
            fixture.trackLyricWrites()
        }
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.databaseBuilder(context, InternalDatabase::class.java, path).build())
        val calls = AtomicInteger()
        val offlineProvider = object : LyricsProvider {
            override val id = "offline-sentinel"
            override val name = "Offline sentinel"
            override fun isEnabled(context: Context) = true
            override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?): LyricsFetchResult {
                calls.incrementAndGet()
                throw AssertionError("Stored offline lyrics must not need a provider")
            }
        }
        try {
            runBlocking(Dispatchers.IO) {
                assertNotNull(LyricsHelper(context, database, listOf(offlineProvider)).getLyrics(metadata))
                assertEquals(text, database.lyrics(metadata.id).first()?.lyrics)
                database.openHelper.readableDatabase.query("SELECT writes FROM owned_lyrics_writes").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                }
            }
            assertEquals(0, calls.get())
        } finally {
            database.close()
        }
    }

    @Test
    fun completeDownloadCacheDoesNotCallLyricsProvider() = fixture { fixture ->
        fixture.seed(fixture.downloadCache)
        fixture.start()
        await { fixture.completed() }
        assertEquals(0, fixture.provider.calls.get())
        assertNull(fixture.lyrics())
    }

    @Test
    fun publicMetadataDownloadRegistersItsMetadataBeforeServiceEnqueue() = fixture(insertMetadata = false) { fixture ->
        fixture.util.download(metadata)
        await { shadowOf(fixture.context).peekNextStartedService() != null }
        val intent = shadowOf(fixture.context).nextStartedService
        assertNotNull(intent)
        assertEquals("com.dd3boh.outertune.playback.ExoDownloadService", intent.component?.className)
        val stored = runBlocking(Dispatchers.IO) { fixture.database.song(metadata.id).first() }
        assertEquals("DownloadUtil must not enqueue a request whose known metadata is absent", metadata.title, stored?.title)
        assertEquals(listOf("Owned artist"), stored?.artists?.map { it.name })
        assertEquals(0, fixture.provider.calls.get())
    }

    @Test
    fun publicEntityDownloadRegistersItsMetadataBeforeServiceEnqueue() = fixture(insertMetadata = false) { fixture ->
        fixture.util.download(SongEntity(metadata.id, metadata.title, duration = metadata.duration, localPath = null))
        await { shadowOf(fixture.context).peekNextStartedService() != null }
        assertEquals(metadata.title, runBlocking(Dispatchers.IO) { fixture.database.song(metadata.id).first()?.title })
        assertEquals(0, fixture.provider.calls.get())
    }

    @Test
    fun publicMetadataDownloadDoesNotOverwriteAnExistingUserSong() = fixture { fixture ->
        val original = runBlocking(Dispatchers.IO) {
            val song = fixture.database.song(metadata.id).first()!!
            fixture.database.update(song.song.copy(title = "Owned user title", liked = true))
            fixture.database.song(metadata.id).first()!!
        }
        fixture.util.download(metadata.copy(title = "New remote title"))
        await { shadowOf(fixture.context).peekNextStartedService() != null }
        assertEquals(original, runBlocking(Dispatchers.IO) { fixture.database.song(metadata.id).first() })
        assertEquals(0, fixture.provider.calls.get())
    }

    @Test
    fun asynchronousUiInsertIsCommittedBeforePublicDownloadServiceEnqueue() {
        val executor = Executors.newSingleThreadExecutor()
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            fixture(insertMetadata = false, executor = executor) { fixture ->
                executor.execute {
                    held.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                }
                assertTrue(held.await(5, TimeUnit.SECONDS))
                fixture.database.transaction { insert(metadata) }
                fixture.util.download(metadata)
                ShadowLooper.idleMainLooper()
                assertNull(shadowOf(fixture.context).peekNextStartedService())
                release.countDown()
                await { shadowOf(fixture.context).peekNextStartedService() != null }
                assertNotNull(runBlocking(Dispatchers.IO) { fixture.database.song(metadata.id).first() })
                assertEquals(0, fixture.provider.calls.get())
            }
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun lyricsDiscoveryIgnoresMarkersAndPlayerCacheButAcceptsCompleteDownloadCache() = fixture { fixture ->
        runBlocking(Dispatchers.IO) {
            fixture.database.updateDownloadStatus(metadata.id, java.time.LocalDateTime.now())
            assertTrue(fixture.util.downloadedLyricsCandidates().tracks.isEmpty())
            fixture.seedPlayer()
            assertTrue(fixture.util.downloadedLyricsCandidates().tracks.isEmpty())
        }
        fixture.start()
        await { fixture.completed() }
        runBlocking(Dispatchers.IO) {
            assertEquals(listOf(metadata.id), fixture.util.downloadedLyricsCandidates().tracks.map { it.id })
            assertTrue(fixture.util.isDownloadAvailable(metadata.id))
            fixture.downloadCache.removeResource(metadata.id)
            assertFalse(fixture.util.isDownloadAvailable(metadata.id))
            assertTrue(fixture.util.downloadedLyricsCandidates().tracks.isEmpty())
        }
    }

    @Test
    fun externalDiscoveryRevalidatesPublishedFileWithoutMutatingSongOrRegistry() = fixture { fixture ->
        val directory = temporaryFolder.newFolder()
        val published = java.io.File(directory,
            buildDownloadFileName(metadata.title, metadata.id, BuildConfig.FLAVOR.startsWith("preview")))
        published.writeBytes(audio)
        java.io.File(directory, "pending-owned.partial").writeBytes(audio)
        val manager = DownloadDirectoryManagerOt(fixture.context, Uri.EMPTY, emptyList())
        manager.allDirs = listOf(DocumentFile.fromFile(directory))
        fixture.util.localMgr = manager
        runBlocking(Dispatchers.IO) {
            val beforeSong = fixture.database.song(metadata.id).first()
            val beforeRegistry = fixture.util.downloads.value
            assertEquals(listOf(metadata.id), fixture.util.downloadedLyricsCandidates().tracks.map { it.id })
            assertTrue(fixture.util.isDownloadAvailable(metadata.id))
            assertTrue(published.delete())
            org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                runBlocking(Dispatchers.IO) { fixture.util.isDownloadAvailable(metadata.id) }
            }
            assertTrue(fixture.util.downloadedLyricsCandidates().tracks.isEmpty())
            assertEquals(beforeSong, fixture.database.song(metadata.id).first())
            assertEquals(beforeRegistry, fixture.util.downloads.value)
            assertEquals(0, fixture.provider.calls.get())
        }
    }

    @Test
    fun inaccessibleExternalDiscoveryFailsVisiblyWithoutClearingRegistry() = fixture { fixture ->
        fixture.util.localMgr = DownloadDirectoryManagerOt(fixture.context,
            Uri.parse("content://owned-unavailable/tree/root"), emptyList())
        runBlocking(Dispatchers.IO) {
            fixture.database.updateDownloadStatus(metadata.id, java.time.LocalDateTime.now())
            val beforeSong = fixture.database.song(metadata.id).first()
            val beforeRegistry = fixture.util.downloads.value
            val sync = DownloadedLyricsSync(fixture.util::downloadedLyricsCandidates,
                fixture.util::prepareDownloadedLyricsCandidate, fixture.helper::synchronizeDownloadedLyrics)
            val result = sync.run {}
            assertEquals(LyricsSyncPhase.FAILED, result.phase)
            assertEquals(beforeSong, fixture.database.song(metadata.id).first())
            assertEquals(beforeRegistry, fixture.util.downloads.value)
            assertEquals(0, fixture.provider.calls.get())
        }
    }

    @Test
    fun bulkUsesASidecarBesideTheCurrentlyValidatedDownloadWithoutPersistingItsPath() = fixture { fixture ->
        val directory = temporaryFolder.newFolder()
        val published = java.io.File(directory,
            buildDownloadFileName(metadata.title, metadata.id, BuildConfig.FLAVOR.startsWith("preview")))
        published.writeBytes(audio)
        java.io.File(directory, published.nameWithoutExtension + ".lrc").writeText("[00:00.01]Preserved owned local text")
        val manager = DownloadDirectoryManagerOt(fixture.context, Uri.EMPTY, emptyList())
        manager.allDirs = listOf(DocumentFile.fromFile(directory))
        fixture.util.localMgr = manager
        runBlocking(Dispatchers.IO) {
            val prefs = fixture.context.dataStore
            val originalPref = prefs.data.first()[LyricSourcePrefKey]
            prefs.edit { it[LyricSourcePrefKey] = true }
            val beforeSong = fixture.database.song(metadata.id).first()
            val beforeRegistry = fixture.util.downloads.value
            try {
                val sync = DownloadedLyricsSync(fixture.util::downloadedLyricsCandidates,
                    fixture.util::prepareDownloadedLyricsCandidate, fixture.helper::synchronizeDownloadedLyrics)
                val result = sync.run {}
                assertEquals(LyricsSyncPhase.COMPLETED, result.phase)
                assertEquals(1, result.counts[LyricsSyncOutcome.PRESERVED])
                assertEquals(0, fixture.provider.calls.get())
                assertEquals(beforeSong, fixture.database.song(metadata.id).first())
                assertEquals(beforeRegistry, fixture.util.downloads.value)
                assertNull(fixture.database.lyrics(metadata.id).first())
            } finally {
                prefs.edit {
                    if (originalPref == null) it.remove(LyricSourcePrefKey)
                    else it[LyricSourcePrefKey] = originalPref
                }
            }
        }
    }

    @Test
    fun previewKeepsVerifiedSiblingOnAnIncompleteFolderScanWithoutChangingRegistry() = fixture { fixture ->
        val preview = BuildConfig.FLAVOR.startsWith("preview")
        val available = temporaryFolder.newFolder()
        val missing = java.io.File(available, "owned-unavailable-sibling")
        val published = java.io.File(available, buildDownloadFileName(metadata.title, metadata.id, preview))
        published.writeBytes(audio)
        val manager = DownloadDirectoryManagerOt(fixture.context, Uri.EMPTY, emptyList())
        manager.allDirs = listOf(DocumentFile.fromFile(missing), DocumentFile.fromFile(available))
        fixture.util.localMgr = manager
        runBlocking(Dispatchers.IO) {
            val beforeSong = fixture.database.song(metadata.id).first()
            val beforeRegistry = fixture.util.downloads.value
            val sync = DownloadedLyricsSync(fixture.util::downloadedLyricsCandidates,
                fixture.util::prepareDownloadedLyricsCandidate, {
                    assertEquals(published.absolutePath, it.localPath)
                    LyricsSyncOutcome.UNCHANGED
                })
            val result = sync.run {}
            assertEquals(if (preview) LyricsSyncPhase.PARTIAL else LyricsSyncPhase.FAILED, result.phase)
            assertEquals(if (preview) 1 else 0, result.processed)
            assertEquals(preview, result.externalDiscoveryIncomplete)
            assertEquals(beforeSong, fixture.database.song(metadata.id).first())
            assertEquals(beforeRegistry, fixture.util.downloads.value)
            assertEquals(0, fixture.provider.calls.get())
        }
    }

    @Test
    fun freshMenuValidationFindsNewPublishedExternalFileWithoutRegistryWrites() = fixture { fixture ->
        val directory = temporaryFolder.newFolder()
        val manager = DownloadDirectoryManagerOt(fixture.context, Uri.EMPTY, emptyList())
        manager.allDirs = listOf(DocumentFile.fromFile(directory))
        fixture.util.localMgr = manager
        assertTrue(manager.getAvailableFiles(false).isEmpty())
        java.io.File(directory, buildDownloadFileName(metadata.title, metadata.id,
            BuildConfig.FLAVOR.startsWith("preview"))).writeBytes(audio)
        runBlocking(Dispatchers.IO) {
            val beforeSong = fixture.database.song(metadata.id).first()
            val beforeRegistry = fixture.util.downloads.value
            val action = com.dd3boh.outertune.ui.menu.resolveSongDownloadAction(Download.STATE_STOPPED) {
                fixture.util.isDownloadAvailable(metadata.id, refreshExternalIndex = true)
            }
            assertEquals(com.dd3boh.outertune.ui.menu.SongDownloadAction.DOWNLOADED, action)
            assertEquals(beforeSong, fixture.database.song(metadata.id).first())
            assertEquals(beforeRegistry, fixture.util.downloads.value)
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            if (condition()) return
            Thread.sleep(5)
        }
        throw AssertionError("Owned download/lyrics transition exceeded its bound")
    }

    private fun fixture(insertMetadata: Boolean = true, executor: java.util.concurrent.Executor? = null,
                        databasePath: String? = null, check: (Fixture) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val builder = if (databasePath == null) Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            else Room.databaseBuilder(context, InternalDatabase::class.java, databasePath)
        if (executor != null) builder.setTransactionExecutor(executor)
        val database = MusicDatabase(builder.build())
        var fixture: Fixture? = null
        try {
            runBlocking(Dispatchers.IO) {
                database.song(metadata.id).first()
                if (insertMetadata) database.insert(metadata)
            }
            fixture = Fixture(context, database)
            check(fixture)
        } finally {
            try {
                fixture?.close()
            } finally {
                database.close()
            }
        }
    }

    private inner class Fixture(val context: Application, val database: MusicDatabase) {
        val provider = OwnedProvider()
        val helper = LyricsHelper(context, database, listOf(provider))
        private val cacheDatabase = StandaloneDatabaseProvider(context)
        val downloadCache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor(), cacheDatabase)
        private val playerCache = SimpleCache(temporaryFolder.newFolder(), NoOpCacheEvictor(), cacheDatabase)
        val util = DownloadUtil(context, database, cacheDatabase, downloadCache, playerCache, helper)

        fun seedPlayer() = seed(playerCache)

        fun seed(cache: SimpleCache) {
            pinStreamRepresentation(metadata.id, listOf(downloadCache, playerCache),
                CachedStreamRepresentation(251, "audio/webm", audio.size.toLong()), recordContentLength = true)
            val source = CacheDataSource.Factory().setCache(cache)
                .setUpstreamDataSourceFactory(DataSource.Factory { ByteArrayDataSource(audio) }).createDataSource()
            CacheWriter(source, DataSpec.Builder().setUri("https://fixture.invalid/owned.mka").setKey(metadata.id).build(), null, null).cache()
        }

        fun start() {
            util.downloadManager.requirements = Requirements(0)
            util.downloadManager.resumeDownloads()
            util.downloadManager.addDownload(DownloadRequest.Builder(metadata.id, Uri.parse("https://fixture.invalid/owned.mka"))
                .setCustomCacheKey(metadata.id).setData(metadata.title.toByteArray()).build())
        }

        fun completed() = util.downloadManager.downloadIndex.getDownload(metadata.id)?.state == Download.STATE_COMPLETED

        fun lyrics() = runBlocking(Dispatchers.IO) { database.lyrics(metadata.id).first() }

        fun writeLyrics(entity: LyricsEntity) = runBlocking(Dispatchers.IO) { database.upsert(entity) }

        fun finishLyrics() {
            provider.release.complete(Unit)
            runBlocking(Dispatchers.IO) {
                withTimeout(5_000) { helper.fetchAndStoreRemote(metadata, LyricsFetchRole.PREFETCH) }
            }
        }

        fun trackLyricWrites() = runBlocking(Dispatchers.IO) {
            database.openHelper.writableDatabase.execSQL("CREATE TABLE owned_lyrics_writes (writes INTEGER NOT NULL)")
            database.openHelper.writableDatabase.execSQL("INSERT INTO owned_lyrics_writes VALUES (0)")
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER count_lyrics_update AFTER UPDATE ON lyrics BEGIN UPDATE owned_lyrics_writes SET writes=writes+1; END")
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER count_lyrics_insert AFTER INSERT ON lyrics BEGIN UPDATE owned_lyrics_writes SET writes=writes+1; END")
        }

        fun lyricWrites() = runBlocking(Dispatchers.IO) {
            database.openHelper.readableDatabase.query("SELECT writes FROM owned_lyrics_writes").use { cursor ->
                check(cursor.moveToFirst())
                cursor.getInt(0)
            }
        }

        fun close() {
            provider.release.complete(Unit)
            try {
                if (provider.calls.get() > 0) finishLyrics()
            } finally {
                try {
                    util.downloadManager.release()
                    ShadowLooper.idleMainLooper()
                    runBlocking(Dispatchers.IO) { util.rescanDownloads() }
                } finally {
                    try {
                        playerCache.release()
                    } finally {
                        try {
                            downloadCache.release()
                        } finally {
                            cacheDatabase.close()
                        }
                    }
                }
            }
        }
    }

    private inner class OwnedProvider : LyricsProvider {
        override val id = "owned-download-provider"
        override val name = "Owned download provider"
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        override fun isEnabled(context: Context) = true
        override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?): LyricsFetchResult {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            return LyricsFetchResult.Found(text)
        }
    }
}
