package com.dd3boh.outertune.lyrics

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadedLyricsRefreshIntegrationTest {
    private val song = MediaMetadata("owned", "Owned", emptyList(), 120, genre = null)
    private val text = "[00:00.00]Owned text"

    @Test
    fun storedNewPayloadIsUpdatedAndImmediateRepeatReusesOutcomeWithoutWrites() = fixture { helper, database, provider ->
        assertEquals(LyricsSyncOutcome.UPDATED, helper.synchronizeDownloadedLyrics(song))
        assertEquals(text, database.lyrics(song.id).first()?.lyrics)
        trackWrites(database)
        assertEquals(LyricsSyncOutcome.UNCHANGED, helper.synchronizeDownloadedLyrics(song))
        assertEquals(1, provider.calls.get())
        assertEquals(0, writes(database))
    }

    @Test
    fun identicalPayloadDoesNotWriteEvenTheTimestamp() = fixture { helper, database, provider ->
        val original = managed(provider)
        database.upsert(original)
        trackWrites(database)
        assertEquals(LyricsSyncOutcome.UNCHANGED, helper.synchronizeDownloadedLyrics(song))
        assertEquals(original, database.lyrics(song.id).first())
        assertEquals(0, writes(database))
    }

    @Test
    fun failureWithPositiveCacheIsNotReportedAsSuccessfulRefresh() = fixture { helper, database, provider ->
        val original = managed(provider)
        database.upsert(original)
        provider.resolve = { LyricsFetchResult.Failed() }
        trackWrites(database)
        repeat(2) { assertEquals(LyricsSyncOutcome.FAILED, helper.synchronizeDownloadedLyrics(song)) }
        assertEquals(original, database.lyrics(song.id).first())
        assertEquals(1, provider.calls.get())
        assertEquals(0, writes(database))
    }

    @Test
    fun absenceDoesNotRemovePreviouslyCachedLyrics() = fixture { helper, database, provider ->
        val original = managed(provider)
        database.upsert(original)
        provider.resolve = { LyricsFetchResult.NotFound }
        trackWrites(database)
        assertEquals(LyricsSyncOutcome.UNAVAILABLE, helper.synchronizeDownloadedLyrics(song))
        assertEquals(original, database.lyrics(song.id).first())
        assertEquals(0, writes(database))
    }

    @Test
    fun manualTextIsProtectedBeforeCallingProvider() = fixture { helper, database, provider ->
        val manual = LyricsEntity(song.id, "Manual")
        database.upsert(manual)
        trackWrites(database)
        assertEquals(LyricsSyncOutcome.PRESERVED, helper.synchronizeDownloadedLyrics(song))
        assertEquals(manual, database.lyrics(song.id).first())
        assertEquals(0, provider.calls.get())
        assertEquals(0, writes(database))
    }

    @Test
    fun manualEditWhileFetchingIsNotCountedAsOurUpdate() = fixture { helper, database, provider ->
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        provider.resolve = { started.complete(Unit); release.await(); LyricsFetchResult.Found(text) }
        withTimeout(5_000) {
            val result = async { helper.synchronizeDownloadedLyrics(song) }
            started.await()
            val manual = LyricsEntity(song.id, "Manual while fetching")
            database.upsert(manual)
            trackWrites(database)
            release.complete(Unit)
            assertEquals(LyricsSyncOutcome.PRESERVED, result.await())
            assertEquals(manual, database.lyrics(song.id).first())
            assertEquals(0, writes(database))
        }
    }

    @Test
    fun deletedRowWhileFetchingIsNotReportedAsSuccessfulUpdate() = fixture { helper, database, provider ->
        database.upsert(managed(provider))
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        provider.resolve = { started.complete(Unit); release.await(); LyricsFetchResult.Found("[00:00.00]New") }
        withTimeout(5_000) {
            val result = async { helper.synchronizeDownloadedLyrics(song) }
            started.await()
            database.openHelper.writableDatabase.execSQL("DELETE FROM lyrics WHERE id='owned'")
            trackWrites(database)
            release.complete(Unit)
            assertEquals(LyricsSyncOutcome.SKIPPED, result.await())
            assertNull(database.lyrics(song.id).first())
            assertEquals(0, writes(database))
        }
    }

    private fun managed(provider: OwnedProvider) = LyricsEntity(song.id, text,
        provider.name, 123, provider.id)

    @Test
    fun concurrentAutomaticAndBatchKeepManualTextWithoutDuplicateLookups() = fixture { helper, database, provider ->
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        provider.resolve = { started.complete(Unit); release.await(); LyricsFetchResult.Found(text) }
        withTimeout(5_000) {
            val automatic = launch { helper.refreshAutomatically(song) }
            started.await()
            val batch = async(start = CoroutineStart.UNDISPATCHED) { helper.synchronizeDownloadedLyrics(song) }
            val manual = LyricsEntity(song.id, "Selected during shared lookup")
            database.upsert(manual)
            trackWrites(database)
            release.complete(Unit)
            automatic.join()
            assertEquals(LyricsSyncOutcome.PRESERVED, batch.await())
            assertEquals(1, provider.calls.get())
            assertEquals(manual, database.lyrics(song.id).first())
            assertEquals(0, writes(database))
        }
    }

    @Test
    fun automaticRequestWhileBatchOwnsFetchDoesNotStartAnotherProvider() = fixture { helper, _, provider ->
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        provider.resolve = { started.complete(Unit); release.await(); LyricsFetchResult.Found(text) }
        withTimeout(5_000) {
            val batch = async { helper.synchronizeDownloadedLyrics(song) }
            started.await()
            helper.refreshAutomatically(song)
            assertEquals(1, provider.calls.get())
            release.complete(Unit)
            assertEquals(LyricsSyncOutcome.UPDATED, batch.await())
            assertEquals(1, provider.calls.get())
        }
    }

    private fun trackWrites(database: MusicDatabase) {
        val sqlite = database.openHelper.writableDatabase
        sqlite.execSQL("CREATE TABLE owned_lyrics_writes (writes INTEGER NOT NULL)")
        sqlite.execSQL("INSERT INTO owned_lyrics_writes VALUES (0)")
        sqlite.execSQL("CREATE TRIGGER count_sync_insert AFTER INSERT ON lyrics BEGIN UPDATE owned_lyrics_writes SET writes=writes+1; END")
        sqlite.execSQL("CREATE TRIGGER count_sync_update AFTER UPDATE ON lyrics BEGIN UPDATE owned_lyrics_writes SET writes=writes+1; END")
    }

    private fun writes(database: MusicDatabase): Int =
        database.openHelper.readableDatabase.query("SELECT writes FROM owned_lyrics_writes").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    private fun fixture(check: suspend (LyricsHelper, MusicDatabase, OwnedProvider) -> Unit) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
        val provider = OwnedProvider()
        try {
            check(LyricsHelper(context, database, listOf(provider)), database, provider)
        } finally {
            database.close()
        }
    }

    private inner class OwnedProvider : LyricsProvider {
        override val id = "owned-sync-provider"
        override val name = "Owned sync provider"
        val calls = AtomicInteger()
        var resolve: suspend () -> LyricsFetchResult = { LyricsFetchResult.Found(text) }
        override fun isEnabled(context: Context) = true
        override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?): LyricsFetchResult {
            calls.incrementAndGet()
            return resolve()
        }
    }
}
