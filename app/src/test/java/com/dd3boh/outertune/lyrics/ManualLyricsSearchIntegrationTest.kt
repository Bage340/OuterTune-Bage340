package com.dd3boh.outertune.lyrics

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.viewmodels.LyricsMenuViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ManualLyricsSearchIntegrationTest {
    private suspend fun withViewModel(
        timeoutMs: Long = 5000,
        search: suspend (String, String, String, Int, (LyricsResult) -> Unit) -> ManualLyricsSearchOutcome,
        verify: suspend (LyricsMenuViewModel) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).allowMainThreadQueries().build())
        val store = ViewModelStore()
        try {
            val viewModel = LyricsMenuViewModel(LyricsHelper(context, database), database, search, timeoutMs)
            store.put("lyrics", viewModel)
            verify(viewModel)
        } finally {
            store.clear()
            database.close()
        }
    }

    private suspend fun LyricsMenuViewModel.finishSearch() = withTimeout(5000) {
        viewModelScope.coroutineContext[Job]!!.children.toList().forEach { it.join() }
    }

    @Test fun providerFailureIsDistinctFromAbsenceAndRetryClearsFailure() = runBlocking {
        var fail = true
        val provider = object : LyricsProvider {
            override val id = "fake"
            override val name = "Fake"
            override fun isEnabled(context: Context) = true
            override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?) =
                if (fail) LyricsFetchResult.Failed(IOException("rate limited")) else LyricsFetchResult.NotFound
        }
        withViewModel(search = { id, title, artist, duration, callback ->
            searchManualLyrics(listOf(provider), id, title, artist, duration, callback, {})
        }) { viewModel ->
            viewModel.search("id", "Song", "Artist", 200)
            viewModel.finishSearch()
            assertEquals(ManualLyricsSearchError.Provider(LyricsFailureKind.TRANSIENT), viewModel.searchError.value)
            assertTrue(viewModel.results.value.isEmpty())
            assertFalse(viewModel.isLoading.value)
            fail = false
            viewModel.search("id", "Song", "Artist", 200)
            viewModel.finishSearch()
            assertNull(viewModel.searchError.value)
            assertTrue(viewModel.results.value.isEmpty())
        }
    }

    @Test fun timeoutKeepsUsablePartialResultsAndReportsFailure() = runBlocking {
        val partial = LyricsResult("Fallback", "plain lyrics")
        withViewModel(timeoutMs = 100, search = { _, _, _, _, callback ->
            callback(partial)
            awaitCancellation()
        }) { viewModel ->
            viewModel.search("id", "Song", "Artist", 200)
            viewModel.finishSearch()
            assertEquals(ManualLyricsSearchError.Timeout, viewModel.searchError.value)
            assertFalse(viewModel.isLoading.value)
            assertEquals(listOf(partial), viewModel.results.value)
        }
    }

    @Test fun cancelledPreviousSearchCannotPublishOrFinishReplacement() = runBlocking {
        val oldStarted = CompletableDeferred<Unit>()
        val oldCancelled = CompletableDeferred<Unit>()
        val releaseOld = CompletableDeferred<Unit>()
        val newStarted = CompletableDeferred<Unit>()
        val releaseNew = CompletableDeferred<Unit>()
        val current = LyricsResult("Current", "current lyrics")
        withViewModel(search = { id, _, _, _, callback ->
            if (id == "old") {
                oldStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        oldCancelled.complete(Unit)
                        releaseOld.await()
                        callback(LyricsResult("Stale", "stale lyrics"))
                    }
                }
            } else {
                newStarted.complete(Unit)
                releaseNew.await()
                callback(current)
                ManualLyricsSearchOutcome(listOf(current))
            }
        }) { viewModel ->
            viewModel.search("old", "Song", "Artist", 200)
            withTimeout(5000) { oldStarted.await() }
            viewModel.search("new", "Song", "Artist", 200)
            withTimeout(5000) { newStarted.await(); oldCancelled.await() }
            val jobs = viewModel.viewModelScope.coroutineContext[Job]!!.children.toList()
            releaseOld.complete(Unit)
            withTimeout(5000) { jobs.first { it.isCancelled }.join() }
            assertTrue("Old finally must not stop the replacement spinner", viewModel.isLoading.value)
            assertTrue("Stale callback must not publish", viewModel.results.value.isEmpty())
            assertNull(viewModel.searchError.value)
            releaseNew.complete(Unit)
            viewModel.finishSearch()
            assertEquals(listOf(current), viewModel.results.value)
            assertNull(viewModel.searchError.value)
            assertFalse(viewModel.isLoading.value)
        }
    }

    @Test fun explicitChoiceMustBelongToCurrentSearchGenerationAndMedia() = runBlocking {
        val one = LyricsResult("Own provider metadata", "Own text result one")
        val two = LyricsResult("Own provider metadata", "Own text result two")
        withViewModel(search = { id, _, _, _, callback ->
            val result = if (id == "one") one else two
            callback(result); ManualLyricsSearchOutcome(listOf(result))
        }) { viewModel ->
            val first = viewModel.search("one", "Own title", "Own artist", 9)
            viewModel.finishSearch()
            assertTrue(viewModel.acceptsSelection(first,"one",one))
            assertFalse(viewModel.acceptsSelection(first,"two",one))
            assertFalse(viewModel.acceptsSelection(first,"one",two))
            val second = viewModel.search("two", "Own title", "Own artist", 9)
            viewModel.finishSearch()
            assertFalse(viewModel.acceptsSelection(first,"one",one))
            assertTrue(viewModel.acceptsSelection(second,"two",two))
            viewModel.cancelSearch()
            assertFalse(viewModel.acceptsSelection(second,"two",two))
        }
    }
    @Test fun explicitCancellationStopsLoadingWithoutPublishingAnError() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        withViewModel(search = { _, _, _, _, _ ->
            started.complete(Unit)
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }) { viewModel ->
            viewModel.search("id", "Song", "Artist", 200)
            withTimeout(5000) { started.await() }
            viewModel.cancelSearch()
            withTimeout(5000) { cancelled.await() }
            viewModel.finishSearch()
            assertFalse(viewModel.isLoading.value)
            assertNull(viewModel.searchError.value)
        }
    }

    @Test fun eachFailureKindAndUnexpectedExceptionRemainTyped() = runBlocking {
        for (kind in LyricsFailureKind.entries) {
            withViewModel(search = { _, _, _, _, _ -> ManualLyricsSearchOutcome(emptyList(), setOf(kind)) }) { viewModel ->
                viewModel.search("id", "Song", "Artist", 200)
                viewModel.finishSearch()
                assertEquals(ManualLyricsSearchError.Provider(kind), viewModel.searchError.value)
                assertFalse(viewModel.isLoading.value)
            }
        }
        withViewModel(search = { _, _, _, _, _ -> throw IllegalStateException("unexpected") }) { viewModel ->
            viewModel.search("id", "Song", "Artist", 200)
            viewModel.finishSearch()
            assertEquals(ManualLyricsSearchError.Provider(LyricsFailureKind.INTERNAL), viewModel.searchError.value)
        }
    }

    @Test fun helperRetriesPartialFailureAndCachesOnlyCompleteResults() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val database = MusicDatabase(Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).allowMainThreadQueries().build())
        try {
            var fail = true
            var calls = 0
            val providers = listOf("primary", "fallback").map { name ->
                object : LyricsProvider {
                    override val id = name
                    override val name = name
                    override fun isEnabled(context: Context) = true
                    override suspend fun getLyrics(id: String, title: String, artist: String, duration: Int, album: String?): LyricsFetchResult {
                        calls++
                        return if (name == "fallback") LyricsFetchResult.Found("plain")
                        else if (fail) LyricsFetchResult.Failed(IOException("offline")) else LyricsFetchResult.NotFound
                    }
                }
            }
            val helper = LyricsHelper(context, database, providers)
            val first = helper.getAllLyrics("id", "Song", "Artist", 200, {})
            assertEquals(setOf(LyricsFailureKind.TRANSIENT), first.failureKinds)
            assertEquals(listOf(LyricsResult("fallback", "plain")), first.results)
            fail = false
            val second = helper.getAllLyrics("id", "Song", "Artist", 200, {})
            assertNull(second.error)
            assertEquals(4, calls)
            val delivered = mutableListOf<LyricsResult>()
            assertEquals(second, helper.getAllLyrics("id", "Song", "Artist", 200, delivered::add))
            assertEquals(second.results, delivered)
            assertEquals(4, calls)
            assertNull(database.lyrics("id").first())
        } finally {
            database.close()
        }
    }
}
