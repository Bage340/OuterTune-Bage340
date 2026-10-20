package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.constants.ArtistFilter
import com.dd3boh.outertune.constants.ArtistSortType
import com.dd3boh.outertune.constants.AlbumFilter
import com.dd3boh.outertune.constants.AlbumSortType
import com.dd3boh.outertune.constants.PlaylistFilter
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.AlbumEntity
import com.dd3boh.outertune.db.entities.AlbumArtistMap
import com.dd3boh.outertune.db.entities.SongAlbumMap
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongArtistMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.playback.DownloadUtil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadCountTest {
    private lateinit var database: MusicDatabase
    private val completed = LocalDateTime.of(2026, 10, 15, 7, 0)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .allowMainThreadQueries().build())
        database.insert(PlaylistEntity(id = "mixed", name = "Fixture", browseId = "VLfixture",
            isLocal = false, bookmarkedAt = completed))
        database.insert(ArtistEntity(id = "UCfixture", name = "Fixture artist", bookmarkedAt = completed))
        database.insert(AlbumEntity(id = "album", title = "Fixture album", songCount = 4, duration = 240,
            bookmarkedAt = completed))
        database.insert(AlbumArtistMap(albumId = "album", artistId = "UCfixture", order = 0))
        listOf("complete" to completed, "active" to DownloadUtil.STATE_DOWNLOADING,
            "invalid" to DownloadUtil.STATE_INVALID, "missing" to null).forEachIndexed { index, (id, state) ->
            database.insert(SongEntity(id = id, title = id, inLibrary = completed, localPath = null,
                albumId = "album", dateDownload = state))
            database.insert(PlaylistSongMap(songId = id, playlistId = "mixed", position = index))
            database.insert(SongArtistMap(songId = id, artistId = "UCfixture", position = 0))
            database.insert(SongAlbumMap(songId = id, albumId = "album", index = index))
        }
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun playlistCounterExcludesQueuedInvalidAndMissingCopies() = runBlocking {
        val playlist = database.playlist("mixed").first()!!
        assertEquals(4, playlist.songCount)
        assertEquals(1, playlist.downloadCount)
    }

    @Test
    fun playlistBrowseSearchAndLibraryUseTheSameCompletedCount() = runBlocking {
        assertEquals(1, database.playlistByBrowseId("VLfixture").first()!!.downloadCount)
        assertEquals(1, database.searchPlaylists("Fixture").first().single().downloadCount)
        assertEquals(1, database.playlists(PlaylistFilter.LIBRARY, PlaylistSortType.CREATE_DATE, false)
            .first().single().downloadCount)
    }

    @Test
    fun completedCountChangesOnlyWhenAJobCompletesOrItsCopyBecomesInvalid() = runBlocking {
        database.updateDownloadStatus("active", completed.plusSeconds(1))
        assertEquals(2, database.playlist("mixed").first()!!.downloadCount)
        database.updateDownloadStatus("complete", DownloadUtil.STATE_INVALID)
        assertEquals(1, database.playlist("mixed").first()!!.downloadCount)
    }

    @Test
    fun readyPlaylistOccurrencesAreCountedWithoutCollapsingDuplicates() = runBlocking {
        database.insert(PlaylistSongMap(songId = "complete", playlistId = "mixed", position = 4))
        val playlist = database.playlist("mixed").first()!!
        assertEquals(5, playlist.songCount)
        assertEquals(2, playlist.downloadCount)
    }

    @Test
    fun emptyAndQueuedOnlyPlaylistsHaveNoCompletedCopies() = runBlocking {
        database.insert(PlaylistEntity(id = "empty", name = "Empty", isLocal = true))
        database.insert(PlaylistEntity(id = "queued", name = "Queued", isLocal = true))
        database.insert(PlaylistSongMap(songId = "active", playlistId = "queued", position = 0))
        assertEquals(0, database.playlist("empty").first()!!.downloadCount)
        assertEquals(0, database.playlist("queued").first()!!.downloadCount)
    }

    @Test
    fun artistDetailSearchAndLibraryExcludeUnfinishedCopies() = runBlocking {
        assertEquals(1, database.artist("UCfixture").first()!!.downloadCount)
        assertEquals(1, database.searchArtists("Fixture artist").first().single().downloadCount)
        assertEquals(1, database.artists(ArtistFilter.LIBRARY, ArtistSortType.CREATE_DATE, false)
            .first().single().downloadCount)
    }

    @Test
    fun downloadedCollectionsKeepQueuedJobsReachableWithZeroCompletedCount() = runBlocking {
        database.updateDownloadStatus("complete", null)
        val playlists = database.playlists(PlaylistFilter.DOWNLOADED, PlaylistSortType.CREATE_DATE, false).first()
        val artists = database.artists(ArtistFilter.DOWNLOADED, ArtistSortType.CREATE_DATE, false).first()
        val albums = database.albums(AlbumFilter.DOWNLOADED, AlbumSortType.CREATE_DATE, false).first()
        assertEquals(1, playlists.size)
        assertEquals(0, playlists.single().downloadCount)
        assertEquals(1, artists.size)
        assertEquals(0, artists.single().downloadCount)
        assertEquals(1, albums.size)
        assertEquals(0, albums.single().downloadCount)
    }

    @Test
    fun albumDetailSearchArtistAndLibraryExcludeUnfinishedCopies() = runBlocking {
        assertEquals(1, database.album("album").first()!!.downloadCount)
        assertEquals(1, database.albumWithSongs("album").first()!!.downloadCount)
        assertEquals(1, database.searchAlbums("Fixture album").first().single().downloadCount)
        assertEquals(1, database.artistAlbums("UCfixture").first().single().downloadCount)
        assertEquals(1, database.albums(AlbumFilter.LIBRARY, AlbumSortType.CREATE_DATE, false)
            .first().single().downloadCount)
    }

    @Test
    fun openArtistListUpdatesWhenACopyCompletesAndBecomesInvalid() = assertLiveCounts(
        database.artists(ArtistFilter.LIBRARY, ArtistSortType.CREATE_DATE, false)
            .map { it.single().downloadCount }
    )

    @Test
    fun openAlbumListUpdatesWhenACopyCompletesAndBecomesInvalid() = assertLiveCounts(
        database.albums(AlbumFilter.LIBRARY, AlbumSortType.CREATE_DATE, false)
            .map { it.single().downloadCount }
    )

    private fun assertLiveCounts(flow: Flow<Int>) = runBlocking {
        listOf("complete", "active", "invalid").forEach { database.updateDownloadStatus(it, null) }
        val counts = Channel<Int>(Channel.UNLIMITED)
        val collector = launch(Dispatchers.Default) { flow.collect { counts.send(it) } }
        suspend fun nextCount(expected: Int) = withTimeout(5_000) {
            counts.receiveAsFlow().first { it == expected }
        }
        try {
            assertEquals(0, nextCount(0))
            database.updateDownloadStatus("active", completed)
            assertEquals(1, nextCount(1))
            database.updateDownloadStatus("active", DownloadUtil.STATE_INVALID)
            assertEquals(0, nextCount(0))
        } finally {
            collector.cancelAndJoin()
            counts.cancel()
        }
    }
}
