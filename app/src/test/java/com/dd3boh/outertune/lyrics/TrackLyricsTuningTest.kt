package com.dd3boh.outertune.lyrics

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.constants.LyricSourcePrefKey
import com.dd3boh.outertune.ui.component.findCurrentLineIndex
import com.dd3boh.outertune.ui.component.calculateLineProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.akanework.gramophone.logic.utils.SemanticLyrics
import org.akanework.gramophone.logic.utils.parseLrc
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TrackLyricsTuningTest {
    @get:Rule val folder = TemporaryFolder()
    private val a = "own-track-A"
    private val b = "own-track-B"
    private suspend fun <T> open(file: File, block: suspend (DataStore<Preferences>) -> T): T {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO), produceFile = { file })
        return try { block(store) } finally { job.cancelAndJoin() }
    }
    private fun file() = File(folder.root, "own-tuning.preferences_pb")
    private suspend fun DataStore<Preferences>.current(id: String) = observeTrackLyricsPreference(this,id).first()

    @Test fun exactIdsNeverShareSettingsAndDefaultUsesGlobalPreference() = runBlocking {
        open(file()) { store ->
            val ids = listOf("A", "a", "A0", "A\u0000", "A\u00e9", "A\ud83d\ude00")
            assertEquals(ids.size, ids.map(::trackLyricsTuningKey).toSet().size)
            assertNull(trackLyricsTuningKey("")); assertNull(trackLyricsTuningKey("a".repeat(513)))
            assertTrue(store.current(a).preferLocal)
            store.edit { it[LyricSourcePrefKey] = false }
            assertFalse(store.current(a).preferLocal)
            val override = TrackLyricsTuning(350, TrackLyricsSource.LOCAL_FIRST)
            assertEquals(TrackLyricsTuningOutcome.SAVED, saveTrackLyricsTuning(store,store.current(a),override) { true })
            assertEquals(override,store.current(a).tuning); assertTrue(store.current(a).preferLocal)
            assertEquals(TrackLyricsTuning(),store.current(b).tuning); assertFalse(store.current(b).preferLocal)
        }
    }
    @Test fun actualPreferencesSurviveCloseReopenAndResetRemovesOnlyOwnKey() = runBlocking {
        val f=file()
        open(f) { store ->
            store.edit { it[LyricSourcePrefKey] = true }
            assertEquals(TrackLyricsTuningOutcome.SAVED, saveTrackLyricsTuning(store,store.current(a),TrackLyricsTuning(-750,TrackLyricsSource.SAVED_FIRST)) { true })
            assertEquals(TrackLyricsTuningOutcome.SAVED, saveTrackLyricsTuning(store,store.current(b),TrackLyricsTuning(480)) { true })
        }
        open(f) { store ->
            val aa=store.current(a); assertEquals(TrackLyricsTuning(-750,TrackLyricsSource.SAVED_FIRST),aa.tuning);assertFalse(aa.preferLocal)
            assertEquals(TrackLyricsTuningOutcome.SAVED, saveTrackLyricsTuning(store,aa,TrackLyricsTuning()) { true })
            assertNull(store.data.first()[requireNotNull(trackLyricsTuningKey(a))]);assertTrue(store.current(a).preferLocal)
            assertEquals(480,store.current(b).tuning.offsetMs);assertEquals(true,store.data.first()[LyricSourcePrefKey])
            assertEquals(TrackLyricsTuningOutcome.UNCHANGED, saveTrackLyricsTuning(store,store.current(a),TrackLyricsTuning()) { true })
        }
    }
    @Test fun staleCurrentRowAndOwnerDuringEditNeverOverwriteTheActualPreference() = runBlocking {
        open(file()) { store ->
            val prior=store.current(a); val next=TrackLyricsTuning(600,TrackLyricsSource.SAVED_FIRST)
            assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(store,prior,next) { true })
            assertEquals(TrackLyricsTuningOutcome.STALE,saveTrackLyricsTuning(store,prior,TrackLyricsTuning(-120)) { true })
            assertEquals(next,store.current(a).tuning)
            var calls=0
            assertEquals(TrackLyricsTuningOutcome.STALE,saveTrackLyricsTuning(store,store.current(a),TrackLyricsTuning(-120)) { ++calls<3 })
            assertEquals(3,calls);assertEquals(next,store.current(a).tuning)
            assertEquals(TrackLyricsTuningOutcome.STALE,saveTrackLyricsTuning(store,store.current(b),TrackLyricsTuning(500)) { false })
            assertEquals(TrackLyricsTuning(),store.current(b).tuning)
        }
    }
    @Test fun cancellationAndMalformedOrOutOfRangeInputPreserveExistingData() = runBlocking {
        open(file()) { store ->
            val key=requireNotNull(trackLyricsTuningKey(a));store.edit { it[key]="unknown:future" }
            val invalid=store.current(a);assertFalse(invalid.canEdit)
            assertEquals(TrackLyricsTuningOutcome.INVALID,saveTrackLyricsTuning(store,invalid,TrackLyricsTuning(500)) { true })
            assertEquals("unknown:future",store.data.first()[key])
            assertEquals(TrackLyricsTuningOutcome.INVALID,saveTrackLyricsTuning(store,store.current(b),TrackLyricsTuning(MAX_LYRIC_OFFSET_MS+1)) { true })
            var calls=0
            try { saveTrackLyricsTuning(store,store.current(b),TrackLyricsTuning(500)) {
                if (++calls==3) throw CancellationException("own fixture cancellation")
                true
            }; fail("Cancellation must propagate") } catch (_: CancellationException) { }
            assertNull(store.current(b).raw);assertEquals("unknown:future",store.data.first()[key])
        }
    }
    @Test fun boundedEntriesNeverEvictOtherTrackSettings() = runBlocking {
        open(file()) { store ->
            store.edit { prefs -> repeat(2048) { i -> prefs[requireNotNull(trackLyricsTuningKey("fixture-$i"))]="100:GLOBAL" } }
            assertEquals(TrackLyricsTuningOutcome.LIMIT,saveTrackLyricsTuning(store,store.current(a),TrackLyricsTuning(500)) { true })
            assertEquals(2048,store.data.first().asMap().size)
            assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(store,store.current("fixture-0"),TrackLyricsTuning()) { true })
            assertEquals(TrackLyricsTuningOutcome.SAVED,saveTrackLyricsTuning(store,store.current(a),TrackLyricsTuning(500)) { true })
            assertEquals(2048,store.data.first().asMap().size);assertEquals(100,store.current("fixture-1").tuning.offsetMs)
        }
    }
    @Test fun exactClockAndInverseSeekAreSeparatedFromPlayerTimeAndHaveSafeBounds() {
        val lines=(parseLrc("[00:00.00]Own zero\n[00:01.00]Own one\n[00:03.00]Own three",false,true) as SemanticLyrics.SyncedLyrics).text
        assertEquals(-1,findCurrentLineIndex(lines,lyricClockPosition(0,-500)))
        assertEquals(1,findCurrentLineIndex(lines,lyricClockPosition(600,500)))
        assertEquals(0,findCurrentLineIndex(lines,lyricClockPosition(1100,-500)))
        assertEquals(1000L,lyricTapPlaybackPosition(1000uL,0));assertEquals(500L,lyricTapPlaybackPosition(1000uL,500));assertEquals(1500L,lyricTapPlaybackPosition(1000uL,-500))
        assertEquals(0L,lyricTapPlaybackPosition(250uL,500));assertEquals(Long.MAX_VALUE,lyricClockPosition(Long.MAX_VALUE,500));assertEquals(Long.MAX_VALUE,lyricTapPlaybackPosition(Long.MAX_VALUE.toULong(),-500));assertNull(lyricTapPlaybackPosition(ULong.MAX_VALUE,0))
        assertEquals(0f,calculateLineProgress(lines[0],lyricClockPosition(0,-500)),0f)
        assertEquals(3000uL,lines.last().start) // Raw authored timing unchanged.
    }
}
