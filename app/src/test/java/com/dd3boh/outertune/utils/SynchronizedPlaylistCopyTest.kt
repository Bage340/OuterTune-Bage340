package com.dd3boh.outertune.utils

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.zionhuang.innertube.MAX_PLAYLIST_ADD_ACTIONS
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.response.PlaylistAddedVideo
import com.zionhuang.innertube.pages.PlaylistPage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SynchronizedPlaylistCopyTest {
    @get:Rule val folder = TemporaryFolder()

    private val source = "PLsource"
    private val target = "PLnew-owned-copy"
    private val tracks = List(63) { SongItem("video-" + it % 9, "song", emptyList(), thumbnail = "", setVideoId = "source-$it") }

    @Test fun explicitPrivacyAndAckedBatchesPreserveAllOrderedOccurrences() = fixture { db ->
        val original = PlaylistEntity(id = "original", name = "Copy", browseId = source, isLocalBookmark = true)
        db.insert(original)
        val remote = FakeRemote(db)
        val copy = request(db, remote).execute()
        assertFalse(copy.isLocal)
        assertFalse(copy.isLocalBookmark)
        assertEquals(target, copy.browseId)
        assertEquals(listOf(SynchronizedCopyPrivacy.UNLISTED), remote.creates)
        assertEquals(listOf(MAX_PLAYLIST_ADD_ACTIONS, tracks.size - MAX_PLAYLIST_ADD_ACTIONS), remote.batchSizes)
        assertEquals(1, remote.targetReads)
        val actual = db.transferPlaylistSongs(copy.id).map { it.map }
        assertEquals(tracks.map { it.id }, actual.map { it.songId })
        assertEquals(remote.items.map { it.setVideoId }, actual.map { it.setVideoId })
        assertEquals(original, db.playlistEntities().single { it.id == original.id })
        assertEquals(copy.id, request(db, remote).execute(checkOnly = true).id)
        assertEquals(1, remote.creates.size)
    }

    @Test fun lostCreateIsDurableAcrossNewRequestAndNeverReplayed() = fixture { db ->
        val remote = FakeRemote(db).apply { failCreate = true }
        assertUnresolved { request(db, remote).execute() }
        remote.failCreate = false
        assertUnresolved { request(db, remote).execute() }
        assertUnresolved { request(db, remote).execute(checkOnly = true) }
        assertEquals(1, remote.creates.size)
        assertTrue(remote.batchSizes.isEmpty())
        assertTrue(db.playlistEntities().isEmpty())
    }

    @Test fun lostFinalBatchAckCanOnlyReadBackFullyMatchedCopyWithoutReplay() = fixture { db ->
        val remote = FakeRemote(db).apply { failSecondAppend = true; commitLostBatch = true }
        assertUnresolved { request(db, remote).execute() }
        val copy = request(db, remote).execute(checkOnly = true)
        assertEquals(tracks.map { it.id }, db.transferPlaylistSongs(copy.id).map { it.map.songId })
        assertEquals(1, remote.creates.size)
        assertEquals(2, remote.batchSizes.size)
    }

    @Test fun ambiguousPartialIsPreservedAndNeverAutomaticallyRetried() = fixture { db ->
        val remote = FakeRemote(db).apply { failSecondAppend = true }
        assertUnresolved { request(db, remote).execute() }
        assertUnresolved { request(db, remote).execute() }
        assertUnresolved { request(db, remote).execute(checkOnly = true) }
        val copy = db.playlistEntities().single()
        assertEquals(tracks.take(MAX_PLAYLIST_ADD_ACTIONS).map { it.id },
            db.transferPlaylistSongs(copy.id).map { it.map.songId })
        assertEquals(1, remote.creates.size)
        assertEquals(2, remote.batchSizes.size)
    }

    @Test fun incompleteSourceAndCheckOnlyWithoutJournalNeverWrite() = fixture { db ->
        val remote = FakeRemote(db).apply { incompleteSource = true }
        assertUnresolved { request(db, remote).execute() }
        remote.incompleteSource = false
        assertUnresolved { request(db, remote).execute(checkOnly = true) }
        assertTrue(remote.creates.isEmpty())
        assertTrue(db.playlistEntities().isEmpty())
    }

    @Test fun interruptedJournalReplaceCannotCreateAnotherTarget() = fixture { db ->
        val journalDirectory = File(folder.root, "private-no-backup/playlist-copy").apply { check(mkdirs()) }
        File(journalDirectory, "copy-" + copyIdentityDigest(source) + ".json.candidate").writeText("incomplete")
        val remote = FakeRemote(db)
        assertUnresolved { request(db, remote).execute() }
        assertTrue(remote.creates.isEmpty())
        assertTrue(remote.batchSizes.isEmpty())
    }

    @Test fun changesInAccountOrSourceOrderDoNotRepeatRemoteWrites() = fixture { db ->
        val remote = FakeRemote(db).apply { failSecondAppend = true }
        assertUnresolved { request(db, remote).execute() }
        assertUnresolved { request(db, remote, "other-account").execute() }
        remote.sourceItems = tracks.reversed()
        assertUnresolved { request(db, remote).execute() }
        assertEquals(1, remote.creates.size)
        assertEquals(2, remote.batchSizes.size)
    }

    private fun request(db: MusicDatabase, remote: FakeRemote, account: String = "fixture-account") =
        SynchronizedPlaylistCopyRequest(
            db, source, "Copy", SynchronizedCopyPrivacy.UNLISTED,
            SynchronizedPlaylistCopyJournal(File(folder.root, "private-no-backup/playlist-copy"), source), { account },
            load = { remote.load(it) },
            create = { name, privacy -> remote.create(name, privacy) },
            append = { target, songs -> remote.append(target, songs) },
        )

    private suspend fun assertUnresolved(action: suspend () -> Any) {
        val failure = runCatching { action() }.exceptionOrNull()
        assertTrue(failure is SynchronizedCopyUnresolved)
    }

    private fun fixture(block: suspend (MusicDatabase) -> Unit): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java)
            .allowMainThreadQueries().build())
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private inner class FakeRemote(private val db: MusicDatabase) {
        val creates = mutableListOf<SynchronizedCopyPrivacy>()
        val items = mutableListOf<SongItem>()
        val batchSizes = mutableListOf<Int>()
        var failCreate = false
        var failSecondAppend = false
        var commitLostBatch = false
        var incompleteSource = false
        var targetReads = 0
        var sourceItems = tracks

        fun load(id: String): PlaylistPage {
            assertTrue(id == source || id == target)
            if (id == target) targetReads++
            return PlaylistPage(
                PlaylistItem(id, if (id == source) "Original" else "Copy", null, null, null, null, null, null,
                    isEditable = id == target),
                if (id == source) sourceItems else items.toList(), null, null,
                snapshotComplete = id != source || !incompleteSource,
            )
        }

        fun create(name: String, privacy: SynchronizedCopyPrivacy): String {
            assertEquals("Copy", name)
            creates += privacy
            if (failCreate) throw IOException("Controlled lost acknowledgement")
            return target
        }

        fun append(id: String, ids: List<String>): List<PlaylistAddedVideo> {
            assertEquals(target, id)
            val copy = db.playlistEntities().single { it.browseId == target }
            assertEquals(batchSizes.sum(), db.transferPlaylistSongs(copy.id).size)
            batchSizes += ids.size
            val fails = failSecondAppend && batchSizes.size == 2
            val additions = ids.mapIndexed { index, video -> PlaylistAddedVideo(video, "target-" + (items.size + index)) }
            if (!fails || commitLostBatch) {
                items += additions.map { SongItem(it.videoId, "song", emptyList(), thumbnail = "", setVideoId = it.setVideoId) }
            }
            if (fails) throw IOException("Controlled lost acknowledgement")
            return additions
        }
    }
}
