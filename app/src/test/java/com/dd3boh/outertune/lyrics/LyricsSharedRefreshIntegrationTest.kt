package com.dd3boh.outertune.lyrics

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LyricsSharedRefreshIntegrationTest {
    private val song = MediaMetadata("owned", "Owned", emptyList(), 120, genre = null)
    private val text = "[00:00.00]Owned text"

    @Test
    fun automaticRefreshRechecksFreshNegativeWithoutWaitingSevenDays() = fixture { helper, database, provider ->
        database.upsert(LyricsEntity(song.id, LYRICS_NOT_FOUND, lastCheckedAt = System.currentTimeMillis(),
            providerSignature = provider.id))
        assertFalse(helper.shouldFetch(song.id))

        helper.refreshAutomatically(song)

        assertEquals(1, provider.calls.get())
        assertEquals(text, database.lyrics(song.id).first()?.lyrics)
    }

    @Test
    fun failedAutomaticLookupSharesCooldownWithCurrentAndPrefetchButNotExplicitRetry() = fixture { helper, database, provider ->
        provider.resolve = { LyricsFetchResult.Failed() }
        helper.refreshAutomatically(song)
        helper.fetchAndStoreRemote(song, LyricsFetchRole.CURRENT)
        assertEquals("Cooldown must retain a visible Retry after failure", LyricsFetchStatus.FAILED, helper.fetchStates.value[song.id]?.status)
        helper.fetchAndStoreRemote(song, LyricsFetchRole.PREFETCH)
        assertEquals("Nonforced callers must not repeat an unsuccessful automatic lookup", 1, provider.calls.get())
        assertNull(database.lyrics(song.id).first())

        helper.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals("Explicit Retry must bypass background cooldown", 2, provider.calls.get())
        assertEquals(LyricsFetchStatus.FAILED, helper.fetchStates.value[song.id]?.status)
    }

    @Test
    fun failedCurrentLookupSharesCooldownWithFollowingAutomaticRequest() = fixture { helper, _, provider ->
        provider.resolve = { LyricsFetchResult.Failed() }
        helper.fetchAndStoreRemote(song, LyricsFetchRole.CURRENT)
        helper.refreshAutomatically(song)
        assertEquals(1, provider.calls.get())
    }

    @Test
    fun overlappingAutomaticAndPrefetchDoNotPerformSequentialDuplicateAfterFailure() = fixture { helper, _, provider ->
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        provider.resolve = { started.complete(Unit); release.await(); LyricsFetchResult.Failed() }
        withTimeout(5_000) {
            val automatic = launch { helper.refreshAutomatically(song) }
            started.await()
            val prefetch = launch { helper.fetchAndStoreRemote(song, LyricsFetchRole.PREFETCH) }
            release.complete(Unit)
            automatic.join()
            prefetch.join()
        }
        assertEquals(1, provider.calls.get())
    }

    @Test
    fun currentLookupJoiningAutomaticFailurePublishesRetryInsteadOfIdle() = fixture { helper, _, provider ->
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        provider.resolve = { started.complete(Unit); release.await(); LyricsFetchResult.Failed() }
        withTimeout(5_000) {
            val automatic = launch { helper.refreshAutomatically(song) }
            started.await()
            val current = launch { helper.fetchAndStoreRemote(song, LyricsFetchRole.CURRENT) }
            release.complete(Unit)
            automatic.join()
            current.join()
        }
        assertEquals(1, provider.calls.get())
        assertEquals(LyricsFetchStatus.FAILED, helper.fetchStates.value[song.id]?.status)
    }

    @Test
    fun automaticAndManualRefetchPreserveSelectedText() = fixture { helper, database, provider ->
        val manual = LyricsEntity(song.id, "Manual text")
        database.upsert(manual)
        helper.refreshAutomatically(song)
        assertEquals(0, provider.calls.get())
        assertEquals(manual, database.lyrics(song.id).first())

        helper.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals(0, provider.calls.get())
        assertEquals(manual, database.lyrics(song.id).first())
    }

    @Test
    fun unchangedAndFailedExplicitRefetchDoNotWriteEvenTheirTimestamp() = fixture { helper, database, provider ->
        val original = LyricsEntity(song.id, text, provider = provider.name,
            lastCheckedAt = 123, providerSignature = "${provider.id}|preferred-failure=TRANSIENT")
        database.upsert(original)
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER forbid_lyrics_update BEFORE UPDATE ON lyrics BEGIN SELECT RAISE(ABORT, 'no lyric writes'); END"
        )
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER forbid_lyrics_insert BEFORE INSERT ON lyrics BEGIN SELECT RAISE(ABORT, 'no lyric writes'); END"
        )
        helper.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals(1, provider.calls.get())
        assertEquals(original, database.lyrics(song.id).first())
        provider.resolve = { LyricsFetchResult.Failed() }
        helper.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals(2, provider.calls.get())
        assertEquals(original, database.lyrics(song.id).first())
    }

    @Test
    fun explicitRefetchAdoptsChangedProviderText() = fixture { helper, database, provider ->
        database.upsert(LyricsEntity(song.id, "Old text", provider = provider.name,
            lastCheckedAt = 123, providerSignature = provider.id))
        helper.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals(1, provider.calls.get())
        assertEquals(text, database.lyrics(song.id).first()?.lyrics)
        assertEquals(LyricsFetchStatus.READY, helper.fetchStates.value[song.id]?.status)
    }

    @Test
    fun automaticRefreshPublishesOnlyAdmittedLookupAndCooldownKeepsFailure() = fixture { helper, database, provider ->
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        provider.resolve = {
            started.complete(Unit)
            release.await()
            LyricsFetchResult.Failed()
        }
        withTimeout(5_000) {
            val active = launch { helper.refreshAutomatically(song) }
            started.await()
            assertEquals(LyricsFetchStatus.LOADING, helper.fetchStates.value[song.id]?.status)
            release.complete(Unit)
            active.join()
        }
        assertEquals(LyricsFetchStatus.FAILED, helper.fetchStates.value[song.id]?.status)
        helper.refreshAutomatically(song)
        assertEquals(LyricsFetchStatus.FAILED, helper.fetchStates.value[song.id]?.status)
        assertEquals(1, provider.calls.get())
        assertNull(database.lyrics(song.id).first())
    }

    @Test
    fun noProvidersIsDistinctFromTransientFailureAndNotPersisted() = fixture { helper, database, provider ->
        provider.enabled = false
        helper.refreshAutomatically(song)
        assertEquals(LyricsFetchStatus.PROVIDERS_DISABLED, helper.fetchStates.value[song.id]?.status)
        helper.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals(LyricsFetchStatus.PROVIDERS_DISABLED, helper.fetchStates.value[song.id]?.status)
        assertEquals(0, provider.calls.get())
        assertNull(database.lyrics(song.id).first())
        provider.enabled = true
        provider.resolve = { LyricsFetchResult.Failed() }
        helper.fetchAndStoreRemote(song, LyricsFetchRole.MANUAL, forceRefresh = true)
        assertEquals(LyricsFetchStatus.FAILED, helper.fetchStates.value[song.id]?.status)
        assertEquals(1, provider.calls.get())
        assertNull(database.lyrics(song.id).first())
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
        override val id = "owned-test-provider"
        override val name = "Owned provider"
        val calls = AtomicInteger()
        var resolve: suspend () -> LyricsFetchResult = { LyricsFetchResult.Found(text) }
        var enabled = true
        override fun isEnabled(context: Context) = enabled
        override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?): LyricsFetchResult {
            calls.incrementAndGet()
            return resolve()
        }
    }
}
