package com.dd3boh.outertune.transfer

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TransferRepositoryTest {
    @get:Rule val ownedFiles = TemporaryFolder()

    private lateinit var database: MusicDatabase
    private lateinit var repository: TransferRepository
    private val remote = TransferTrack(TrackSource.YOUTUBE, "AbCdEf12345", "Remote", listOf("One", "Two"), "Album", 120, liked = true, inLibrary = true)
    private val local = TransferTrack(TrackSource.LOCAL, "LSimport", "Local", listOf("Artist"), null, 50, "/music/local.mp3", inLibrary = true)

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).allowMainThreadQueries().build())
        repository = TransferRepository(database, LocalReferenceAccess { it == "/music/local.mp3" })
    }

    @After fun tearDown() = database.close()

    @Test fun importsOfflineRemoteAndLocalMetadataThenExportsOrderedPlaylist() = runBlocking {
        val document = TransferDocument(listOf(remote, local), listOf(TransferPlaylist("p1", "Mix", listOf(local, remote))))
        val preview = repository.prepareImport(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
        assertEquals(0, preview.staged.unresolvedCount)
        val result = repository.commitImport(preview)
        assertEquals(2, result.createdSongs)
        assertEquals(1, result.createdPlaylists)
        assertEquals(2, result.addedPlaylistEntries)
        assertEquals(0, result.skippedUnresolved)
        assertEquals("Remote", database.song(remote.stableId).first()?.song?.title)
        assertEquals(listOf("One", "Two"), database.transferArtistNames(listOf(remote.stableId)).map { it.name })
        assertEquals(120, database.song(remote.stableId).first()?.song?.duration)
        assertEquals("Album", database.song(remote.stableId).first()?.song?.albumName)
        val exported = TransferCodec.decode(TransferFormat.JSON, repository.export(TransferFormat.JSON, listOf("p1")))
        assertEquals(document, exported)
    }

    @Test fun importDoesNotAdmitPathThatWasUnresolvedAtExplicitReview() = runBlocking {
        val current = ownedFiles.newFile("existing.wav").apply { writeBytes(byteArrayOf(1, 2)) }
        val later = ownedFiles.root.resolve("appears-after-review.wav")
        val pending = local.copy(stableId = "LSreviewSecond", localUri = "/music/appears-after-review.wav", title = "Later own file")
        val files = mapOf(local.localUri to current, pending.localUri to later)
        repository = TransferRepository(
            database,
            LocalReferenceAccess { reference -> files[reference]?.let { it.isFile && it.length() > 0 } == true },
            RemoteTrackMetadataResolver { error("Only owned local fixtures in this review") },
        )
        val document = TransferDocument(listOf(local, pending),
            listOf(TransferPlaylist("reviewed-old", "Reviewed older", listOf(local, pending, local))))
        val preview = repository.prepareImport(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
        assertEquals(2, preview.staged.unresolvedCount)
        assertFalse(later.exists())
        later.writeBytes(byteArrayOf(3, 4))
        assertTrue(later.isFile)

        val accepted = repository.commitImport(preview)
        assertEquals("Do not import the file the user saw as unresolved", 1, accepted.createdSongs)
        assertEquals(2, accepted.skippedUnresolved)
        assertNull(database.song(pending.stableId).first())
        assertEquals(listOf(local.stableId, local.stableId),
            database.songMapsToPlaylist("reviewed-old", 0).map { it.songId })

        // A newly requested preview can legitimately include that very same file.
        val nextDocument = document.copy(playlists = listOf(
            TransferPlaylist("reviewed-new", "Explicitly reviewed again", listOf(local, pending, local))))
        val nextBytes = TransferCodec.encode(TransferFormat.JSON, nextDocument)
        val newPreview = repository.prepareImport(TransferFormat.JSON, nextBytes)
        assertEquals(0, newPreview.staged.unresolvedCount)
        assertEquals(1, repository.commitImport(newPreview).createdSongs)
        assertEquals(listOf(local.stableId, pending.stableId, local.stableId),
            database.songMapsToPlaylist("reviewed-new", 0).map { it.songId })
        val replay = repository.import(TransferFormat.JSON, nextBytes)
        assertEquals(0, replay.createdSongs)
        assertEquals(0, replay.addedPlaylistEntries)
    }

    @Test fun recheckingReviewedPathsCannotTradeARevokedFileForAnUnreviewedOne() = runBlocking {
        val originalDate = LocalDateTime.of(2026, 9, 1, 12, 0)
        val sentinel = SongEntity(id = "kept-song", title = "Existing", localPath = null, liked = true, inLibrary = originalDate)
        database.insert(sentinel)
        val first = ownedFiles.newFile("temporarily-visible.wav").apply { writeBytes(byteArrayOf(1, 2)) }
        val replacement = ownedFiles.root.resolve("becomes-visible.wav")
        val pending = local.copy(stableId = "LSnewlyAvailable", localUri = "/music/becomes-visible.wav", title = "Later")
        val files = mapOf(local.localUri to first, pending.localUri to replacement)
        repository = TransferRepository(
            database,
            LocalReferenceAccess { reference -> files[reference]?.let { it.isFile && it.length() > 0 } == true },
            RemoteTrackMetadataResolver { error("Only owned local fixtures in this review") },
        )
        val bytes = TransferCodec.encode(TransferFormat.JSON, TransferDocument(listOf(local, pending), emptyList()))
        val preview = repository.prepareImport(TransferFormat.JSON, bytes)
        assertEquals(1, preview.staged.unresolvedCount)
        assertTrue(first.renameTo(ownedFiles.root.resolve("temporarily-away.wav")))
        replacement.writeBytes(byteArrayOf(3, 4))

        val result = repository.commitImport(preview)
        assertEquals("Availability recheck must only narrow", 0, result.createdSongs)
        assertEquals(2, result.skippedUnresolved)
        assertEquals(1, count("SELECT COUNT(*) FROM song"))
        assertEquals(sentinel, database.song(sentinel.id).first()?.song)
    }

    @Test fun missingLocalIsSkippedAndExistingFlagsAreNeverDowngraded() = runBlocking {
        repository = TransferRepository(database, LocalReferenceAccess { false })
        val originalDate = LocalDateTime.of(2026, 9, 1, 12, 0)
        database.insert(SongEntity(id = remote.stableId, title = "Existing", localPath = null, liked = true, inLibrary = originalDate))
        val incoming = TransferDocument(listOf(remote.copy(liked = false, inLibrary = false), local),
            listOf(TransferPlaylist("p2", "Mix", listOf(remote.copy(liked = false, inLibrary = false), local, remote))))
        val result = repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, incoming))
        assertEquals(0, result.createdSongs)
        assertEquals(2, result.skippedUnresolved)
        assertEquals(2, result.addedPlaylistEntries)
        assertEquals(true, database.song(remote.stableId).first()?.song?.liked)
        assertEquals(originalDate, database.song(remote.stableId).first()?.song?.inLibrary)
        assertNull(database.song(local.stableId).first())
        val maps = database.songMapsToPlaylist("p2", 0)
        assertEquals(listOf(remote.stableId, remote.stableId), maps.map { it.songId })
    }

    @Test fun malformedImportAndDatabaseFailureLeaveNoPartialWrites() = runBlocking {
        assertTrue(runCatching { repository.import(TransferFormat.JSON, "{".toByteArray()) }.exceptionOrNull() is TransferException)
        assertEquals(0, count("SELECT COUNT(*) FROM song"))
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_second_map BEFORE INSERT ON playlist_song_map WHEN NEW.songId = 'ZyXwVu98765' BEGIN SELECT RAISE(ABORT, 'forced failure'); END"
        )
        val second = remote.copy(stableId = "ZyXwVu98765", title = "Second")
        val document = TransferDocument(emptyList(), listOf(TransferPlaylist("rollback", "Rollback", listOf(remote, second))))
        assertNotNull(runCatching { repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document)) }.exceptionOrNull())
        assertEquals(0, count("SELECT COUNT(*) FROM song"))
        assertEquals(0, count("SELECT COUNT(*) FROM playlist"))
        assertEquals(0, count("SELECT COUNT(*) FROM playlist_song_map"))
    }

    @Test fun matchesLocalByExactPathAndNeverMergesRemoteByTitle() = runBlocking {
        database.insert(SongEntity(id = "LSactual", title = "Local", isLocal = true, localPath = local.localUri))
        val sameTitleNewVideo = remote.copy(stableId = "ZyXwVu98765", title = "Local", artists = emptyList(), liked = false, inLibrary = false)
        val document = TransferDocument(listOf(local, sameTitleNewVideo), emptyList())
        val result = repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
        assertEquals(1, result.createdSongs)
        assertEquals(1, result.reusedSongs)
        assertEquals(2, count("SELECT COUNT(*) FROM song"))
        assertEquals("LSactual", database.transferLocalSongEntities(listOf(local.localUri!!)).single().id)
        assertNotNull(database.song(sameTitleNewVideo.stableId).first())
    }

    @Test fun likedOnlySongRetainsSeparateLibraryFlagAcrossImportAndExport() = runBlocking {
        val likedOnly = remote.copy(inLibrary = false)
        val document = TransferDocument(listOf(likedOnly), emptyList())
        repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
        val stored = database.song(likedOnly.stableId).first()!!.song
        assertTrue(stored.liked)
        assertNull(stored.inLibrary)
        val exported = TransferCodec.decode(TransferFormat.JSON, repository.export(TransferFormat.JSON, emptyList()))
        assertEquals(document, exported)
    }

    @Test fun repeatedImportDoesNotDuplicateSongsOrPlaylistMembership() = runBlocking {
        val document = TransferDocument(listOf(remote), listOf(TransferPlaylist("repeat", "Repeat", listOf(remote, remote))))
        val bytes = TransferCodec.encode(TransferFormat.JSON, document)
        repository.import(TransferFormat.JSON, bytes)
        val result = repository.import(TransferFormat.JSON, bytes)
        assertEquals(0, result.createdSongs)
        assertEquals(0, result.createdPlaylists)
        assertEquals(0, result.addedPlaylistEntries)
        assertEquals(1, count("SELECT COUNT(*) FROM song"))
        assertEquals(2, count("SELECT COUNT(*) FROM playlist_song_map"))
    }

    @Test fun importAppendsOnlyMissingOccurrencesWithoutReorderingOrReplacingExistingMetadata() = runBlocking {
        suspend fun importTracks(tracks: List<TransferTrack>) = repository.import(
            TransferFormat.JSON,
            TransferCodec.encode(TransferFormat.JSON,
                TransferDocument(emptyList(), listOf(TransferPlaylist("existing-order", "Mix", tracks)))),
        )
        val unrelated = remote.copy(stableId = "ZyXwVu98765", liked = false)
        importTracks(listOf(remote, unrelated))
        val originalSong = database.song(remote.stableId).first()!!.song
        val changedMetadata = remote.copy(title = "Do not replace", liked = false)
        val incoming = listOf(changedMetadata, local, changedMetadata)
        val result = importTracks(incoming)
        assertEquals(2, result.addedPlaylistEntries)
        assertEquals(1, result.skippedDuplicateEntries)
        assertEquals(listOf(remote.stableId, unrelated.stableId, local.stableId, remote.stableId),
            database.songMapsToPlaylist("existing-order", 0).map { it.songId })
        assertEquals(originalSong, database.song(remote.stableId).first()!!.song)
        val replay = importTracks(incoming)
        assertEquals(0, replay.addedPlaylistEntries)
        assertEquals(3, replay.skippedDuplicateEntries)
        assertEquals(3, count("SELECT COUNT(*) FROM song"))
        assertEquals(4, count("SELECT COUNT(*) FROM playlist_song_map"))
    }

    @Test fun bulkImportPreservesCountsAndPositionForHundredAndThousandTracks() = runBlocking {
        for (size in listOf(100, 1000)) {
            val tracks = (0 until size).map { remote.copy(stableId = "%011d".format(it), title = "Track $it", artists = emptyList(), liked = false, inLibrary = false) }
            val document = TransferDocument(emptyList(), listOf(TransferPlaylist("bulk-$size", "Bulk $size", tracks)))
            val result = repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
            assertEquals(size - if (size == 1000) 100 else 0, result.createdSongs)
            assertEquals(size, result.addedPlaylistEntries)
            val positions = database.songMapsToPlaylist("bulk-$size", 0).map { it.position }
            assertEquals((0 until size).toList(), positions)
        }
    }

    @Test fun bareM3uYouTubeUrlResolvesMetadataBeforePreviewAndCommit() = runBlocking {
        repository = TransferRepository(database, LocalReferenceAccess { false }, RemoteTrackMetadataResolver { id ->
            assertEquals(remote.stableId, id)
            remote.copy(liked = false, inLibrary = false)
        })
        val m3u = "#EXTM3U\nhttps://www.youtube.com/watch?v=${remote.stableId}\n".toByteArray()
        val preview = repository.prepareImport(TransferFormat.M3U8, m3u)
        val track = preview.document.playlists.single().tracks.single()
        assertEquals("Remote", track.title)
        assertEquals(listOf("One", "Two"), track.artists)
        assertEquals("Album", track.album)
        assertEquals(120, track.durationSeconds)
        repository.commitImport(preview)
        assertEquals("Remote", database.song(remote.stableId).first()?.song?.title)
        assertEquals(listOf("One", "Two"), database.transferArtistNames(listOf(remote.stableId)).map { it.name })
    }

    @Test fun failedM3uMetadataLookupKeepsImportUsableOffline() = runBlocking {
        repository = TransferRepository(database, LocalReferenceAccess { false }, RemoteTrackMetadataResolver {
            throw java.io.IOException("offline")
        })
        val m3u = "#EXTM3U\nhttps://www.youtube.com/watch?v=${remote.stableId}\n".toByteArray()
        val preview = repository.prepareImport(TransferFormat.M3U8, m3u)
        assertEquals(remote.stableId, preview.document.playlists.single().tracks.single().title)
        assertEquals(1, repository.commitImport(preview).createdSongs)
        assertEquals(remote.stableId, database.song(remote.stableId).first()?.song?.title)
    }

    @Test fun fullLibraryReimportPreservesBookmarkedOnlinePlaylistAndMembership() = runBlocking {
        val bookmarked = LocalDateTime.of(2026, 9, 1, 12, 0)
        val online = PlaylistEntity(
            id = "online-row", name = "Online mix", browseId = "VLonline123", isLocal = false,
            bookmarkedAt = bookmarked, thumbnailUrl = "https://example.com/art.jpg", remoteSongCount = 1,
        )
        database.insert(online)
        database.insert(SongEntity(id = remote.stableId, title = remote.title, localPath = null))
        database.insert(PlaylistSongMap(playlistId = online.id, songId = remote.stableId, position = 0, setVideoId = "set-video"))
        val exported = repository.export(TransferFormat.JSON)
        val result = repository.import(TransferFormat.JSON, exported)
        assertEquals(0, result.createdPlaylists)
        assertEquals(1, result.reusedPlaylists)
        assertEquals(1, result.unchangedReferencedPlaylists)
        assertEquals(0, result.addedPlaylistEntries)
        assertEquals(online, database.playlistEntities().single { it.id == online.id })
        assertEquals("set-video", database.songMapsToPlaylist(online.id, 0).single().setVideoId)
    }

    @Test fun bookmarkedOnlinePlaylistImportsAsLocalSnapshotInCleanDatabase() = runBlocking {
        val online = PlaylistEntity(id = "online-row", name = "Online mix", browseId = "VLonline123",
            isLocal = false, bookmarkedAt = LocalDateTime.of(2026, 9, 1, 12, 0))
        database.insert(online)
        database.insert(SongEntity(id = remote.stableId, title = remote.title, localPath = null))
        database.insert(PlaylistSongMap(playlistId = online.id, songId = remote.stableId, position = 0))
        val exported = repository.export(TransferFormat.JSON)
        database.close()
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).allowMainThreadQueries().build())
        repository = TransferRepository(database, LocalReferenceAccess { false })
        val result = repository.import(TransferFormat.JSON, exported)
        assertEquals(1, result.createdPlaylists)
        val restored = database.playlistEntities().single()
        assertEquals(online.id, restored.id)
        assertNull(restored.browseId)
        assertTrue(restored.isLocal)
        assertNotNull(restored.bookmarkedAt)
        assertEquals(listOf(remote.stableId), database.songMapsToPlaylist(restored.id, 0).map { it.songId })
        val repeat = repository.import(TransferFormat.JSON, exported)
        assertEquals(0, repeat.createdPlaylists)
        assertEquals(0, repeat.addedPlaylistEntries)
    }

    @Test fun forgedRemotePlaylistCannotCreateOrModifyAccountLinkedRow() = runBlocking {
        val trusted = PlaylistEntity(id = "trusted", name = "My playlist", browseId = "VLprivate123", isLocal = false)
        database.insert(trusted)
        val forged = TransferPlaylist("attacker-row", "Imported copy", listOf(remote), isLocal = false,
            browseId = trusted.browseId, bookmarked = true)
        repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON,
            TransferDocument(emptyList(), listOf(forged))))
        assertEquals(trusted, database.playlistEntities().single { it.id == trusted.id })
        assertTrue(database.songMapsToPlaylist(trusted.id, 0).isEmpty())
        val protectedReplay = forged.copy(stableId = trusted.id, tracks = listOf(remote, remote))
        val attempt = repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON,
            TransferDocument(emptyList(), listOf(protectedReplay))))
        assertEquals(0, attempt.addedPlaylistEntries)
        assertEquals(trusted, database.playlistEntities().single { it.id == trusted.id })
        assertTrue(database.songMapsToPlaylist(trusted.id, 0).isEmpty())
        val imported = database.playlistEntities().single { it.id == forged.stableId }
        assertTrue(imported.isLocal)
        assertNull(imported.browseId)
    }

    @Test fun localImportReusesSameFileUnderNormalizedAccessiblePath() = runBlocking {
        database.insert(SongEntity(id = "LSactual", title = "Existing", isLocal = true, localPath = "/music/local.mp3"))
        repository = TransferRepository(database, LocalReferenceAccess { true })
        val movedSpelling = local.copy(stableId = "LSother", localUri = "/music/./local.mp3")
        val result = repository.import(TransferFormat.JSON,
            TransferCodec.encode(TransferFormat.JSON, TransferDocument(listOf(movedSpelling), emptyList())))
        assertEquals(0, result.createdSongs)
        assertEquals(1, result.reusedSongs)
        assertEquals(1, count("SELECT COUNT(*) FROM song"))
        assertEquals("Existing", database.song("LSactual").first()?.song?.title)
    }

    @Test fun conflictingLocalStableIdDoesNotMergeDifferentAccessiblePaths() = runBlocking {
        database.insert(SongEntity(id = "LSactual", title = "Existing", isLocal = true, localPath = "/music/one.mp3"))
        repository = TransferRepository(database, LocalReferenceAccess { true })
        val incoming = local.copy(stableId = "LSactual", localUri = "/music/two.mp3")
        val result = repository.import(TransferFormat.JSON,
            TransferCodec.encode(TransferFormat.JSON, TransferDocument(listOf(incoming), emptyList())))
        assertEquals(1, result.createdSongs)
        assertEquals(2, count("SELECT COUNT(*) FROM song"))
        assertEquals("/music/one.mp3", database.song("LSactual").first()?.song?.localPath)
        assertEquals("/music/two.mp3", database.transferLocalSongEntities(listOf("/music/two.mp3")).single().localPath)
    }

    @Test fun equivalentLocalPathsInOneImportCreateOneSongAndRetainAllOccurrences() = runBlocking {
        repository = TransferRepository(database, LocalReferenceAccess { true })
        val alias = local.copy(stableId = "LSalias", localUri = "/music/./local.mp3")
        val localhostAlias = local.copy(stableId = "LShostAlias", localUri = "file://localhost/music/local.mp3")
        val document = TransferDocument(emptyList(), listOf(TransferPlaylist("aliases", "Aliases", listOf(local, alias, localhostAlias))))
        val result = repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
        assertEquals(1, result.createdSongs)
        assertEquals(3, result.addedPlaylistEntries)
        assertEquals(0, result.skippedDuplicateEntries)
        assertEquals(1, count("SELECT COUNT(*) FROM song"))
        assertEquals(List(3) { local.stableId }, database.songMapsToPlaylist("aliases", 0).map { it.songId })
    }

    @Test fun excessivelyNestedJsonDoesNotWriteDatabase() = runBlocking {
        val nested = "[".repeat(80) + "0" + "]".repeat(80)
        val malicious = "{\"schemaVersion\":1,\"library\":[],\"playlists\":[],\"extra\":$nested}"
        assertTrue(runCatching { repository.import(TransferFormat.JSON, malicious.toByteArray()) }.exceptionOrNull() is TransferException)
        assertEquals(0, count("SELECT COUNT(*) FROM song"))
        assertEquals(0, count("SELECT COUNT(*) FROM playlist"))
    }

    @Test fun sameNameAcrossLocalAndRemoteImportKeepsSeparateArtistScope() = runBlocking {
        val ownLocal = local.copy(artists = listOf("Own Same Name"))
        val ownRemote = remote.copy(artists = listOf("Own Same Name"))
        val document = TransferDocument(listOf(ownRemote, ownLocal), emptyList())
        val result = repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
        assertEquals(2, result.createdSongs)
        val localCredit = database.song(ownLocal.stableId).first()!!.artists.single()
        val remoteCredit = database.song(ownRemote.stableId).first()!!.artists.single()
        assertTrue(localCredit.isLocal)
        assertFalse(remoteCredit.isLocal)
        assertNotEquals(localCredit.id, remoteCredit.id)
        assertEquals(localCredit.name, remoteCredit.name)
        assertEquals(0, repository.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document)).createdSongs)
        assertEquals(localCredit.id, database.song(ownLocal.stableId).first()!!.artists.single().id)
        assertEquals(remoteCredit.id, database.song(ownRemote.stableId).first()!!.artists.single().id)
    }
    @Test fun sharedArtistsAreLookedUpOncePerImportAndKeepTheirOrder() = runBlocking {
        val lookups = AtomicInteger()
        recreateDatabaseWithQueryCallback { sql ->
            if (sql.contains("FROM artist", ignoreCase = true) && sql.contains("WHERE name", ignoreCase = true)) {
                lookups.incrementAndGet()
            }
        }
        val tracks = (0 until 100).map { remote.copy(stableId = "%011d".format(it)) }
        val result = repository.import(TransferFormat.JSON,
            TransferCodec.encode(TransferFormat.JSON, TransferDocument(tracks, emptyList())))
        assertEquals(100, result.createdSongs)
        assertEquals(2, lookups.get())
        assertEquals(2, count("SELECT COUNT(*) FROM artist"))
        assertEquals(200, count("SELECT COUNT(*) FROM song_artist_map"))
        assertEquals(listOf("One", "Two"), database.transferArtistNames(listOf(tracks.last().stableId)).map { it.name })
    }

    @Test fun cancellationDuringFinalPlaylistWriteRollsBackSongsArtistsAndMembership() = runBlocking {
        lateinit var importJob: Job
        val mapWrites = AtomicInteger()
        recreateDatabaseWithQueryCallback { sql ->
            if (sql.startsWith("INSERT", ignoreCase = true) && sql.contains("playlist_song_map", ignoreCase = true)) {
                if (mapWrites.incrementAndGet() == 2) importJob.cancel()
            }
        }
        val second = remote.copy(stableId = "ZyXwVu98765")
        val document = TransferDocument(emptyList(), listOf(TransferPlaylist("cancel", "Cancel", listOf(remote, second))))
        val preview = repository.prepareImport(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
        importJob = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { repository.commitImport(preview) }
        importJob.start()
        importJob.join()
        assertEquals("Cancellation must occur while executing real membership writes", 2, mapWrites.get())
        assertTrue(importJob.isCancelled)
        assertEquals(0, count("SELECT COUNT(*) FROM song"))
        assertEquals(0, count("SELECT COUNT(*) FROM artist"))
        assertEquals(0, count("SELECT COUNT(*) FROM song_artist_map"))
        assertEquals(0, count("SELECT COUNT(*) FROM playlist"))
        assertEquals(0, count("SELECT COUNT(*) FROM playlist_song_map"))
    }

    private fun recreateDatabaseWithQueryCallback(onQuery: (String) -> Unit) {
        database.close()
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) = onQuery(sqlQuery)
            }, Executor { it.run() })
            .build())
        repository = TransferRepository(database, LocalReferenceAccess { it == "/music/local.mp3" })
    }

    private fun count(sql: String): Int = database.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
}
