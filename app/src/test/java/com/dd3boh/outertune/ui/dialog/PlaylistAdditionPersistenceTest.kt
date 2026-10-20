package com.dd3boh.outertune.ui.dialog

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.pages.PlaylistPage
import com.zionhuang.innertube.models.response.PlaylistAddedVideo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlaylistAdditionPersistenceTest {
    private lateinit var database: MusicDatabase

    @Before fun seedMixedPlaylist() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).allowMainThreadQueries().build())
        database.insert(PlaylistEntity(id = "target", name = "Target", browseId = "PLtarget"))
        database.insert(SongEntity(id = "remote", title = "Remote", isLocal = false, localPath = null))
        database.insert(SongEntity(id = "local", title = "Local", isLocal = true, localPath = "/music/local.mp3"))
        database.insert(PlaylistSongMap(playlistId = "target", songId = "remote", position = 0, setVideoId = "old-remote-set"))
        database.insert(PlaylistSongMap(playlistId = "target", songId = "local", position = 1))
        database.insert(PlaylistSongMap(playlistId = "target", songId = "local", position = 2))
    }

    @After fun close() = database.close()

    @Test fun revokedEditableTargetCannotSendOrCommitSelectedSongs() = runBlocking {
        val selected = database.playlist("target").first()!!.playlist
        val before = database.playlistSongs("target").first()
        database.update(selected.copy(isEditable = false))
        var sends = 0
        val result = runCatching {
            database.addConfirmedPlaylistSongs(selected, listOf("remote"),
                remoteAdd = { _, ids -> sends++; ids.map { PlaylistAddedVideo(it, "ack") } },
                fetchSnapshot = { snapshot().copy(songs = listOf(song("remote", "ack"))) },
            )
        }
        assertEquals("A stale editable choice must never send a POST", 0, sends)
        assertTrue(result.isFailure)
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun revokedLocalTargetCannotCommitSelectedSongs() = runBlocking {
        val selected = database.playlist("target").first()!!.playlist.copy(isLocal = true, browseId = null)
        database.update(selected.copy(isEditable = false))
        val before = database.playlistSongs("target").first()
        val result = runCatching {
            database.addConfirmedPlaylistSongs(selected, listOf("local"),
                remoteAdd = { _, _ -> error("Local addition must not send") },
            )
        }
        assertTrue("Read-only local target must reject the transaction", result.isFailure)
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun incompleteOrAmbiguousSourceCannotInsertMetadataBeforeRejection() = runBlocking {
        val before = database.playlistSongs("target").first()
        val badPages = listOf(
            snapshot().copy(snapshotComplete = false),
            snapshot().copy(songsContinuation = "next"),
            snapshot().copy(songs = listOf(song("new", " "))),
            snapshot().copy(songs = listOf(song("new", "same"), song("other-new", "same"))),
            snapshot().copy(songs = listOf(song(" ", "set"))),
        )
        for (page in badPages) {
            assertTrue("Incomplete or ambiguous source must fail before insertion", runCatching { database.preparePlaylistAddition(page) }.isFailure)
            assertNull(database.song("new").first())
            assertNull(database.song("other-new").first())
            assertEquals(before, database.playlistSongs("target").first())
        }
    }

    @Test fun completeSourceKeepsRepeatedVideosWithDistinctMembershipsAndSamePlaylistName() = runBlocking {
        val source = snapshot().copy(
            playlist = snapshot().playlist.copy(id = "PLsource", title = "Target"),
            songs = (0..100).map { song("new", "source-$it") },
        )
        assertEquals(List(101) { "new" }, database.preparePlaylistAddition(source))
        assertEquals(listOf("remote", "local", "local"), database.playlistSongs("target").first().map { it.map.songId })
    }

    @Test fun acknowledgedBatchesCommitBeforeNextSendAndKeepAll101Occurrences() = runBlocking {
        val selected = database.playlist("target").first()!!.playlist
        val sourceIds = (0..100).map { if (it % 2 == 0) "remote" else "local" }
        val remoteSongs = mutableListOf(song("remote", "old-remote-set"))
        val batchSizes = mutableListOf<Int>()
        val progress = mutableListOf<Int>()
        var committed = 0
        database.addConfirmedPlaylistSongs(selected, sourceIds,
            remoteAdd = { targetId, ids ->
                assertEquals("PLtarget", targetId)
                assertEquals(3 + committed, database.playlistSongs("target").first().size)
                batchSizes += ids.size
                ids.map { id -> PlaylistAddedVideo(id, "ack-${remoteSongs.size}").also { remoteSongs += song(it.videoId, it.setVideoId) } }
            },
            fetchSnapshot = { snapshot().copy(songs = remoteSongs.toList()) },
            onProgress = { if (!it.reconciling) { committed = it.completed; progress += it.completed } },
        )
        val rows = database.playlistSongs("target").first()
        // Local-only occurrences are retained; their remote neighbours keep the source order.
        assertEquals(104, rows.size)
        assertEquals(listOf("remote", "local", "local") + sourceIds, rows.map { it.map.songId })
        assertEquals(List(52) { "remote" }, rows.filter { it.map.setVideoId != null }.map { it.map.songId })
        assertEquals(52, rows.count { it.map.songId == "local" })
        assertEquals(52, rows.mapNotNull { it.map.setVideoId }.distinct().size)
        assertEquals(listOf(25, 25, 1), batchSizes)
        assertEquals(listOf(0, 50, 100, 101), progress)
        assertEquals((0..103).toList(), rows.map { it.map.position })
    }

    @Test fun cancellationBetweenBatchesKeepsAcknowledgedRowsAndNeverSendsTheNextBatch() = runBlocking {
        val selected = database.playlist("target").first()!!.playlist
        val remoteSongs = mutableListOf(song("remote", "old-remote-set"))
        var sends = 0
        var reads = 0
        val result = runCatching {
            database.addConfirmedPlaylistSongs(selected, List(51) { "remote" },
                remoteAdd = { _, ids -> sends++; ids.map { PlaylistAddedVideo(it, "ack-${remoteSongs.size}").also { ack -> remoteSongs += song(ack.videoId, ack.setVideoId) } } },
                fetchSnapshot = { reads++; snapshot().copy(songs = remoteSongs.toList()) },
                onProgress = { if (it.completed == 50 && !it.reconciling) throw CancellationException("fixture cancellation between batches") },
            )
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(1, sends)
        assertEquals(1, reads)
        val rows = database.playlistSongs("target").first()
        assertEquals(53, rows.size)
        assertEquals(51, rows.mapNotNull { it.map.setVideoId }.distinct().size)
        assertEquals(2, rows.count { it.map.songId == "local" })
    }

    @Test fun failedAcknowledgedCommitRollsBackRowsAndDoesNotSendAnotherBatch() = runBlocking {
        val selected = database.playlist("target").first()!!.playlist
        val before = database.playlistSongs("target").first()
        database.openHelper.writableDatabase.execSQL(
            """CREATE TRIGGER fail_playlist_batch BEFORE INSERT ON playlist_song_map
               WHEN NEW.position = 4 BEGIN SELECT RAISE(ABORT, 'forced playlist failure'); END"""
        )
        var sends = 0
        var reads = 0
        val result = runCatching {
            database.addConfirmedPlaylistSongs(selected, List(51) { "remote" },
                remoteAdd = { _, ids -> sends++; ids.mapIndexed { i, id -> PlaylistAddedVideo(id, "ack-$i") } },
                fetchSnapshot = { reads++; error("readback unavailable after committed remote write") },
            )
        }
        assertTrue(result.exceptionOrNull() is PlaylistAdditionReconciliationException)
        assertEquals(1, sends)
        assertEquals(1, reads)
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun newlyCreatedEmptyTargetUsesItsIdAndPersistsDistinctDuplicateMemberships() = runBlocking {
        val selected = PlaylistEntity(id = "new-target", name = "Target", browseId = "PLnew-target")
        database.insert(selected)
        val before = database.playlistSongs("target").first()
        database.addConfirmedPlaylistSongs(selected, listOf("remote", "remote"),
            remoteAdd = { targetId, ids ->
                assertEquals("PLnew-target", targetId)
                ids.mapIndexed { i, id -> PlaylistAddedVideo(id, "new-ack-$i") }
            },
            fetchSnapshot = { id -> snapshot().copy(playlist = snapshot().playlist.copy(id = id), songs = listOf(song("remote", "new-ack-0"), song("remote", "new-ack-1"))) },
        )
        val rows = database.playlistSongs("new-target").first()
        assertEquals(listOf("remote", "remote"), rows.map { it.map.songId })
        assertEquals(listOf("new-ack-0", "new-ack-1"), rows.map { it.map.setVideoId })
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun completeReadbackKeepsLocalOccurrencesAndRemoteTargetIdentities() = runBlocking {
        assertTrue(database.reconcilePlaylistAddition("target", snapshot()))
        val rows = database.playlistSongs("target").first()
        assertEquals(listOf("new", "local", "local", "remote"), rows.map { it.map.songId })
        assertEquals(listOf("new-set", null, null, "remote-set"), rows.map { it.map.setVideoId })
        assertEquals(listOf(0, 1, 2, 3), rows.map { it.map.position })
        assertEquals("/music/local.mp3", database.song("local").first()!!.song.localPath)
    }

    @Test fun incompleteReadbackNeverReplacesExistingMemberships() = runBlocking {
        val before = database.playlistSongs("target").first()
        assertFalse(database.reconcilePlaylistAddition("target", snapshot().copy(snapshotComplete = false)))
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun differentRemoteTargetNeverReplacesSelectedPlaylist() = runBlocking {
        val before = database.playlistSongs("target").first()
        assertFalse(database.reconcilePlaylistAddition("target", snapshot().copy(playlist = snapshot().playlist.copy(id = "PLother"))))
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun playlistConvertedToLocalIsNotOverwrittenByRemoteReadback() = runBlocking {
        database.playlistDesync("target")
        val before = database.playlistSongs("target").first()
        assertFalse(database.reconcilePlaylistAddition("target", snapshot()))
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun staleReadbackCannotEraseAnAcknowledgedOccurrence() = runBlocking {
        val before = database.playlistSongs("target").first()
        assertFalse(database.reconcilePlaylistAddition("target", snapshot(), setOf("acknowledged-but-not-visible-yet")))
        assertEquals(before, database.playlistSongs("target").first())
    }

    @Test fun readbackWithoutUniqueTargetIdentitiesPreservesCache() = runBlocking {
        val before = database.playlistSongs("target").first()
        for (songs in listOf(listOf(song("new", "same"), song("remote", "same")), listOf(song("new", " ")))) {
            assertFalse(database.reconcilePlaylistAddition("target", snapshot().copy(songs = songs)))
            assertEquals(before, database.playlistSongs("target").first())
        }
    }

    private fun snapshot() = PlaylistPage(
        playlist = PlaylistItem("PLtarget", "Target", null, null, "https://example.invalid/target.jpg", null, null, null),
        songs = listOf(song("new", "new-set"), song("remote", "remote-set")),
        songsContinuation = null,
        continuation = null,
        snapshotComplete = true,
    )

    private fun song(id: String, setId: String) = SongItem(
        id = id, title = id, artists = emptyList(), thumbnail = "https://example.invalid/song.jpg", setVideoId = setId,
    )
}
