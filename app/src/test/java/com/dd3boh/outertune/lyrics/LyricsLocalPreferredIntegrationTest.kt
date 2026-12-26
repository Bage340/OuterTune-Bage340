package com.dd3boh.outertune.lyrics

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.constants.LyricSourcePrefKey
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.utils.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LyricsLocalPreferredIntegrationTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun actualPreferredLocalFileSatisfiesAutomaticLookupWithoutPublishingRemoteFailure() = fixture { h, db, spy, song, sidecar ->
        sidecar.writeText(LOCAL)
        spy.answer = LyricsFetchResult.Failed()
        assertTrue(h.getLyrics(song)!!.unsyncedText.any { it.first == "Owned local line" })
        assertEquals(0, spy.calls.get())

        h.refreshAutomatically(song)

        assertEquals("A ready preferred sidecar should not call a remote provider", 0, spy.calls.get())
        assertNull("A satisfied automatic lookup must not publish loading/failure", h.fetchStates.value[song.id])
        assertNull("Do not write a row for a working sidecar", db.lyrics(song.id).first())
    }

    @Test
    fun satisfiedLocalGuardDoesNotStartCooldownForNewlyAbsentSidecar() = fixture { h, db, spy, song, sidecar ->
        sidecar.writeText(LOCAL)
        h.refreshAutomatically(song)
        assertEquals(0, spy.calls.get())

        // Same occurrence/request key, but the only local input is no longer usable.
        sidecar.writeText("")
        h.refreshAutomatically(song)

        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(song.id).first()?.lyrics)
    }

    @Test
    fun remotePreferenceStillFetchesWithWorkingLocalFallback() = fixture(preferLocal = false) { h, db, spy, song, sidecar ->
        sidecar.writeText(LOCAL)

        h.refreshAutomatically(song)

        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(song.id).first()?.lyrics)
        assertTrue(h.getLyrics(song)!!.unsyncedText.any { it.first == "Provider result" })
    }

    @Test
    fun absentFileStillAdmitsAutomaticLookup() = fixture { h, db, spy, song, sidecar ->
        assertTrue(!sidecar.exists())

        h.refreshAutomatically(song)

        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(song.id).first()?.lyrics)
    }

    @Test
    fun unreadableContainerAndBlankSidecarAreNotUsableLocalText() = fixture { h, db, spy, song, sidecar ->
        assertTrue(File(sidecar.parentFile, "owned.ttml").mkdir())
        sidecar.writeText("  \n\t")
        assertNull(h.getLocalLyrics(song, h.getParserOptions()))

        h.refreshAutomatically(song)

        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(song.id).first()?.lyrics)
    }

    @Test
    fun unsupportedFirstSidecarDoesNotMaskValidLowerPriorityLocalText() = fixture { h, _, spy, song, sidecar ->
        File(sidecar.parentFile, "owned.ttml").writeText("<invalid/>")
        sidecar.writeText(LOCAL)
        assertTrue(h.getLyrics(song)!!.unsyncedText.any { it.first == "Owned local line" })

        h.refreshAutomatically(song)

        assertEquals(0, spy.calls.get())
    }

    @Test
    fun parserErrorPlaceholderDoesNotSatisfyAutomaticLyricLookup() = fixture { h, db, spy, song, sidecar ->
        sidecar.writeText("[offset:99999999999999999999999999]\n[00:00.01]Unparseable offset")
        assertNull("Only real parsed sidecar text counts", h.getLocalLyrics(song, h.getParserOptions()))

        h.refreshAutomatically(song)

        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(song.id).first()?.lyrics)
    }

    @Test
    fun unreadableLrcPathIsNotParsedAsVisibleText() = fixture { h, db, spy, song, sidecar ->
        assertTrue(sidecar.mkdir())
        assertNull(h.getLocalLyrics(song, h.getParserOptions()))

        h.refreshAutomatically(song)

        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(song.id).first()?.lyrics)
    }

    @Test
    fun availableDownloadWithPreferredSidecarIsPreservedByTheBulkOwner() = fixture { h, db, spy, song, sidecar ->
        val downloaded = song.copy(isLocal = false)
        sidecar.writeText(LOCAL)

        assertEquals(LyricsSyncOutcome.PRESERVED, h.synchronizeDownloadedLyrics(downloaded))
        assertEquals(0, spy.calls.get())
        assertNull(db.lyrics(downloaded.id).first())
        assertNull(h.fetchStates.value[downloaded.id])
    }

    @Test
    fun removingThePreferredSidecarAdmitsTheNextBulkLookupWithoutArtificialCooldown() = fixture { h, db, spy, song, sidecar ->
        val downloaded = song.copy(isLocal = false)
        sidecar.writeText(LOCAL)
        assertEquals(LyricsSyncOutcome.PRESERVED, h.synchronizeDownloadedLyrics(downloaded))
        sidecar.writeText("")

        assertEquals(LyricsSyncOutcome.UPDATED, h.synchronizeDownloadedLyrics(downloaded))
        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(downloaded.id).first()?.lyrics)
    }

    @Test
    fun preferredSidecarCanWinImmediatelyOverAWarmProviderOutcome() = fixture { h, db, spy, song, sidecar ->
        val downloaded = song.copy(isLocal = false)
        assertEquals(LyricsSyncOutcome.UPDATED, h.synchronizeDownloadedLyrics(downloaded))
        val before = db.lyrics(downloaded.id).first()
        sidecar.writeText(LOCAL)

        assertEquals(LyricsSyncOutcome.PRESERVED, h.synchronizeDownloadedLyrics(downloaded))
        assertEquals(1, spy.calls.get())
        assertEquals(before, db.lyrics(downloaded.id).first())
        assertTrue(h.getLyrics(downloaded)!!.unsyncedText.any { it.first == "Owned local line" })
    }

    @Test
    fun bulkStillUsesTheConfiguredProviderWhenRemoteIsPreferred() = fixture(preferLocal = false) { h, db, spy, song, sidecar ->
        val downloaded = song.copy(isLocal = false)
        sidecar.writeText(LOCAL)

        assertEquals(LyricsSyncOutcome.UPDATED, h.synchronizeDownloadedLyrics(downloaded))
        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(downloaded.id).first()?.lyrics)
    }

    @Test
    fun explicitRetryStillUsesProviderAndManualCustodyIsPreserved() = fixture { h, db, spy, song, sidecar ->
        sidecar.writeText(LOCAL)
        h.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals(1, spy.calls.get())
        assertEquals(REMOTE, db.lyrics(song.id).first()?.lyrics)
        val authored = LyricsEntity(song.id, "Existing handwritten text")
        db.upsert(authored)

        h.refreshAutomatically(song)
        h.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)

        assertEquals(1, spy.calls.get())
        assertEquals(authored, db.lyrics(song.id).first())
    }

    @Test
    fun perTrackSourceOverrideUsesActualLocalOrStoredTextAndProtectsOtherTrack() = fixture { h, db, spy, song, sidecar ->
        val context = ApplicationProvider.getApplicationContext<Application>()
        sidecar.writeText(LOCAL)
        val original = LyricsEntity(song.id,"[00:00.00]Own app text\n[00:03.00]Own app second")
        db.upsert(original)
        val pref = h.trackPreference(song.id).first()
        assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(context.dataStore,pref,TrackLyricsTuning(0,TrackLyricsSource.SAVED_FIRST)) { true })
        assertTrue(h.getLyrics(song)!!.unsyncedText.any { it.first == "Own app text" })
        assertTrue(h.getLyrics(song.copy(id="other-owned-refresh"))!!.unsyncedText.any { it.first == "Owned local line" })
        assertEquals(0,spy.calls.get());assertEquals(original,db.lyrics(song.id).first())
        context.dataStore.edit { it[LyricSourcePrefKey] = false }
        assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(context.dataStore,h.trackPreference(song.id).first(),TrackLyricsTuning(0,TrackLyricsSource.LOCAL_FIRST)) { true })
        assertTrue(h.getLyrics(song)!!.unsyncedText.any { it.first == "Owned local line" })
        assertEquals(0,spy.calls.get());assertEquals(LOCAL,sidecar.readText());assertEquals(original,db.lyrics(song.id).first())
    }

    @Test
    fun directCurrentAndPrefetchHonorExplicitLocalChoiceWithoutCallingOwnedProvider() = fixture(preferLocal=false) { h, db, spy, song, sidecar ->
        val context=ApplicationProvider.getApplicationContext<Application>()
        sidecar.writeText(LOCAL)
        assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(context.dataStore,h.trackPreference(song.id).first(),TrackLyricsTuning(0,TrackLyricsSource.LOCAL_FIRST)) { true })
        h.fetchAndStoreRemote(song,LyricsFetchRole.CURRENT)
        h.fetchAndStoreRemote(song,LyricsFetchRole.PREFETCH)
        h.refreshAutomatically(song)
        assertEquals(0,spy.calls.get());assertNull(db.lyrics(song.id).first())
        assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(context.dataStore,h.trackPreference(song.id).first(),TrackLyricsTuning(0,TrackLyricsSource.SAVED_FIRST)) { true })
        h.fetchAndStoreRemote(song,LyricsFetchRole.CURRENT)
        assertEquals(1,spy.calls.get());assertEquals(REMOTE,db.lyrics(song.id).first()?.lyrics)
    }

    @Test
    fun newlyPreferredLocalTextStopsTheLateControlledAutomaticWrite() = fixture(preferLocal=false) { h, db, spy, song, sidecar ->
        val context=ApplicationProvider.getApplicationContext<Application>()
        sidecar.writeText(LOCAL)
        val started=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
        spy.beforeResult = { started.complete(Unit);release.await() }
        coroutineScope {
            val work=launch { h.refreshAutomatically(song) }
            started.await()
            assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(context.dataStore,h.trackPreference(song.id).first(),TrackLyricsTuning(0,TrackLyricsSource.LOCAL_FIRST)) { true })
            release.complete(Unit);work.join()
        }
        assertEquals(1,spy.calls.get());assertNull(db.lyrics(song.id).first())
        assertTrue(h.getLyrics(song)!!.unsyncedText.any { it.first=="Owned local line" })
    }

    private fun fixture(
        preferLocal: Boolean = true,
        check: suspend (LyricsHelper, MusicDatabase, ProviderSpy, MediaMetadata, File) -> Unit,
    ) = runBlocking(Dispatchers.IO) {
        withTimeout(12_000) {
            val context = ApplicationProvider.getApplicationContext<Application>()
            context.dataStore.edit { it[LyricSourcePrefKey] = preferLocal }
            val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build())
            val spy = ProviderSpy()
            val audio = folder.newFile("owned.flac")
            val sidecar = File(audio.parentFile, "owned.lrc")
            val song = MediaMetadata("test-owned-local", "Owned only", emptyList(), 14,
                genre = null, isLocal = true, localPath = audio.path)
            try {
                check(LyricsHelper(context, database, listOf(spy)), database, spy, song, sidecar)
            } finally {
                database.close()
                context.dataStore.edit { it.remove(LyricSourcePrefKey); it.remove(requireNotNull(trackLyricsTuningKey(song.id))) }
            }
        }
    }

    private class ProviderSpy : LyricsProvider {
        override val id = "test-sidecar-spy"
        override val name = "Owned spy (no network)"
        val calls = AtomicInteger()
        var answer: LyricsFetchResult = LyricsFetchResult.Found(REMOTE)
        var beforeResult: suspend () -> Unit = {}

        override fun isEnabled(context: Context) = true
        override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?): LyricsFetchResult {
            calls.incrementAndGet();beforeResult();return answer
        }
    }

    companion object {
        private const val LOCAL = "[00:00.00]Owned local line\n[00:04.25]Later local line"
        private const val REMOTE = "[00:00.00]Provider result"
    }
}
