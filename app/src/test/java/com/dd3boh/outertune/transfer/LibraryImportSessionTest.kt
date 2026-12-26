package com.dd3boh.outertune.transfer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryImportSessionTest {
    private val sourceTrack = TransferTrack(TrackSource.YOUTUBE, "TA78Stub001", "Own synthetic track")
    private val document = TransferDocument(listOf(sourceTrack), listOf(TransferPlaylist("own-list", "Owned", listOf(sourceTrack))))
    private val reviewed = TransferImportPreview(document, TransferStaging.stage(document, emptySet(), emptySet()), foreignSource = "Own source")
    private val result = TransferImportResult(1, 0, 1, 0, 1, 0, 0)

    @Test fun chooserIsLaunchedOnceAcrossConfigurationBeforeAcceptingAnyResult() = spec {
        val session = session()
        session.requestPicker()
        val ticket = (session.state.value as LibraryImportState.Pick).ticket
        session.pickerResult(ticket) { error("Callback was not admitted yet") }
        assertEquals(LibraryImportState.Pick(ticket), session.state.value)
        assertTrue(session.markPickerLaunched(ticket))
        session.onScreenDisposed(changingConfiguration = true)
        session.requestPicker()
        assertEquals(LibraryImportState.Pick(ticket, launched = true), session.state.value)
        assertFalse(session.markPickerLaunched(ticket))
        session.pickerResult(ticket) { reviewed }
        assertSame(reviewed, session.review().original)
    }

    @Test fun canceledOrForeignPickerCallbacksCannotBeAdoptedByTheNextTicket() = spec {
        val session = session()
        val old = session.launchPicker()
        session.pickerResult(old, null)
        assertEquals(LibraryImportState.Idle, session.state.value)
        val current = session.launchPicker()
        assertTrue(current > old)
        session.pickerResult(old) { error("Must not open a stale document") }
        session.pickerLaunchFailed(old)
        assertEquals(LibraryImportState.Pick(current, launched = true), session.state.value)
        session.pickerResult(current) { reviewed }
        assertEquals(current, session.review().consent.ticket)
    }

    @Test fun readingContinuesAcrossConfigurationAndPublishesOneReview() = spec {
        val session = session()
        val ticket = session.launchPicker()
        val started = CompletableDeferred<Unit>()
        val unblock = CompletableDeferred<Unit>()
        try {
            session.pickerResult(ticket) { started.complete(Unit); unblock.await(); reviewed }
            started.await()
            session.onScreenDisposed(changingConfiguration = true)
            assertEquals(LibraryImportState.Read(ticket), session.state.value)
            unblock.complete(Unit)
            assertEquals(ticket, session.review().consent.ticket)
        } finally { unblock.complete(Unit) }
    }

    @Test fun delayedLoadAfterBackCannotReplaceOrResurrectTheNextDocument() = spec {
        val session = session()
        val ticket = session.launchPicker()
        val started = CompletableDeferred<Unit>()
        val unblock = CompletableDeferred<Unit>()
        val exited = CompletableDeferred<Unit>()
        try {
            session.pickerResult(ticket) {
                try {
                    withContext(NonCancellable) {
                        started.complete(Unit)
                        unblock.await()
                        reviewed
                    }
                } finally { exited.complete(Unit) }
            }
            started.await()
            session.onScreenDisposed(changingConfiguration = false)
            assertEquals(LibraryImportState.Idle, session.state.value)
            val next = session.launchPicker()
            val fresh = reviewed.copy(foreignSource = "Next reviewed source")
            session.pickerResult(next) { fresh }
            assertSame(fresh, session.review().original)
            unblock.complete(Unit)
            exited.await()
            assertEquals(next, session.review().consent.ticket)
        } finally { unblock.complete(Unit) }
    }

    @Test fun categoryChangeSurvivesRotationAndInvalidatesEarlierConsent() = spec {
        val committed = mutableListOf<TransferImportPreview>()
        val session = LibraryImportSession(this) { committed += it; result }
        session.pickerResult(session.launchPicker()) { reviewed }
        val initial = session.review()
        assertEquals(LibraryImportChoices(), initial.choices)
        val changed = initial.choices.copy(playlists = false, history = true)
        session.change(initial.consent, changed)
        session.onScreenDisposed(changingConfiguration = true)
        val current = session.review()
        assertEquals(changed, current.choices)
        assertEquals(initial.consent.revision + 1, current.consent.revision)
        session.confirm(initial.consent)
        assertEquals(current, session.state.value)
        assertTrue(committed.isEmpty())
        session.confirm(current.consent)
        val done = session.completed()
        assertEquals(changed, done.choices)
        assertEquals(1, committed.size)
        assertTrue(committed.single().document.playlists.isEmpty())
        assertEquals(document.library, committed.single().document.library)
    }

    @Test fun disablingEveryCategoryNeverStartsAWrite() = spec {
        var writes = 0
        val session = LibraryImportSession(this) { writes++; result }
        session.pickerResult(session.launchPicker()) { reviewed }
        val initial = session.review()
        session.change(initial.consent, LibraryImportChoices(tracks = false, playlists = false))
        val current = session.review()
        session.confirm(current.consent)
        assertEquals(current, session.state.value)
        assertEquals(0, writes)
    }

    @Test fun aWriteAndItsResultSurviveConfigurationButDoNotCommitTwice() = spec {
        var writes = 0
        val start = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val session = LibraryImportSession(this) { writes++; start.complete(Unit); finish.await(); result }
        try {
            session.pickerResult(session.launchPicker()) { reviewed }
            val key = session.review().consent
            session.confirm(key); start.await()
            session.onScreenDisposed(changingConfiguration = true)
            session.confirm(key); session.dismiss(); session.requestPicker()
            assertEquals(LibraryImportState.Write(key.ticket), session.state.value)
            assertEquals(1, writes)
            finish.complete(Unit)
            val done = session.completed()
            session.onScreenDisposed(changingConfiguration = true)
            session.confirm(key)
            assertEquals(done, session.state.value)
            assertEquals(1, writes)
        } finally { finish.complete(Unit) }
    }

    @Test fun actualNavigationFromAReviewDropsConsentAndDefaultsFutureChoices() = spec {
        val session = session()
        session.pickerResult(session.launchPicker()) { reviewed }
        val original = session.review()
        session.change(original.consent, original.choices.copy(history = true))
        val stale = session.review().consent
        session.onScreenDisposed(changingConfiguration = false)
        session.confirm(stale)
        assertEquals(LibraryImportState.Idle, session.state.value)
        session.pickerResult(session.launchPicker()) { reviewed }
        assertEquals(LibraryImportChoices(), session.review().choices)
    }

    @Test fun departureDuringWriteDoesNotRevealTheOldResultOrAllowASecondWrite() = spec {
        var writes = 0
        val finish = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val session = LibraryImportSession(this) { writes++; started.complete(Unit); finish.await(); result }
        try {
            session.pickerResult(session.launchPicker()) { reviewed }
            val consent = session.review().consent
            session.confirm(consent); started.await()
            session.onScreenDisposed(changingConfiguration = false)
            session.requestPicker(); session.confirm(consent)
            assertEquals(LibraryImportState.Write(consent.ticket), session.state.value)
            finish.complete(Unit)
            session.state.first { it == LibraryImportState.Idle }
            assertEquals(1, writes)
        } finally { finish.complete(Unit) }
    }

    @Test fun failedDocumentNeedsFreshPickerAndNeverKeepsAnOldConfirmation() = spec {
        val session = session()
        val t = session.launchPicker()
        session.pickerResult(t) { throw TransferException("Controlled rejected document") }
        assertEquals(LibraryImportState.Failed("Controlled rejected document"), session.state.first { it is LibraryImportState.Failed })
        session.onScreenDisposed(changingConfiguration = true)
        session.confirm(LibraryImportConsent(t, 0))
        assertTrue(session.state.value is LibraryImportState.Failed)
        session.dismiss()
        val next = session.launchPicker(); assertTrue(next > t)
        session.pickerResult(next) { reviewed }
        assertSame(reviewed, session.review().original)
    }

    private fun CoroutineScope.session() = LibraryImportSession(this) { error("No write was permitted in this case") }

    private fun LibraryImportSession.launchPicker(): Long {
        requestPicker()
        val t = (state.value as LibraryImportState.Pick).ticket
        assertTrue(markPickerLaunched(t))
        return t
    }

    private suspend fun LibraryImportSession.review() =
        state.first { it is LibraryImportState.Review } as LibraryImportState.Review

    private suspend fun LibraryImportSession.completed() =
        state.first { it is LibraryImportState.Result } as LibraryImportState.Result

    private fun spec(scenario: suspend CoroutineScope.() -> Unit) = runBlocking {
        withTimeout(5000, scenario)
    }
}
