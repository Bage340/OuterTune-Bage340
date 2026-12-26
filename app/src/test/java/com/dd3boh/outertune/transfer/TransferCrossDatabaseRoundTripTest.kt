package com.dd3boh.outertune.transfer

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TransferCrossDatabaseRoundTripTest {
    @Test fun jsonExportImportsIntoAnotherRoomAndRepeatedImportIsIdempotent() = checkRoundTrip(TransferFormat.JSON)

    @Test fun csvExportImportsIntoAnotherRoomAndRepeatedImportIsIdempotent() = checkRoundTrip(TransferFormat.CSV)

    @Test fun m3uExportImportsIntoAnotherRoomAndRepeatedImportIsIdempotent() = checkRoundTrip(TransferFormat.M3U8)

    private fun checkRoundTrip(format: TransferFormat) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val source = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        val destination = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        val access = LocalReferenceAccess { it == "/owned/audio.mp3" }
        val offlineOnly = RemoteTrackMetadataResolver { error("Own export contains metadata; no network lookup") }
        val remote = TransferTrack(TrackSource.YOUTUBE, "AbCdEf12345", "Remote, \"quoted\"",
            listOf("One", "Two"), "Album", 120, liked = true, inLibrary = true)
        val local = TransferTrack(TrackSource.LOCAL, "LSowned", "Локальный трек", listOf("Автор"),
            null, 50, "/owned/audio.mp3", inLibrary = true)
        val document = TransferDocument(listOf(remote, local), listOf(TransferPlaylist("owned-mix", "Mix", listOf(local, remote))))
        suspend fun exportOwned(repository: TransferRepository) = repository.export(format,
            listOf("owned-mix"), includeLibrary = format != TransferFormat.M3U8)
        try {
            val exporter = TransferRepository(source, access, offlineOnly)
            val importer = TransferRepository(destination, access, offlineOnly)
            exporter.import(TransferFormat.JSON, TransferCodec.encode(TransferFormat.JSON, document))
            source.withTransferTransaction {
                insert(PlaylistSongMap(playlistId = "owned-mix", songId = local.stableId, position = 2))
            }
            val exported = exportOwned(exporter)
            val preview = importer.prepareImport(format, exported)
            assertEquals(0, preview.staged.unresolvedCount)
            val created = importer.commitImport(preview)
            assertEquals(2, created.createdSongs)
            assertEquals(1, created.createdPlaylists)
            assertEquals(3, created.addedPlaylistEntries)
            assertEquals(TransferCodec.decode(format, exported),
                TransferCodec.decode(format, exportOwned(importer)))
            assertEquals(listOf(local.stableId, remote.stableId, local.stableId),
                destination.transferPlaylistSongs("owned-mix").map { it.song.id })
            assertTrue(destination.song(remote.stableId).first()!!.song.liked)
            val before = exportOwned(importer)
            val repeated = importer.commitImport(importer.prepareImport(format, exported))
            assertEquals(0, repeated.createdSongs)
            assertEquals(0, repeated.createdPlaylists)
            assertEquals(0, repeated.addedPlaylistEntries)
            assertEquals(TransferCodec.decode(format, before),
                TransferCodec.decode(format, exportOwned(importer)))
            destination.openHelper.readableDatabase.query("PRAGMA integrity_check").use {
                assertTrue(it.moveToFirst())
                assertEquals("ok", it.getString(0))
            }
            destination.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        } finally {
            source.close()
            destination.close()
        }
    }
}
