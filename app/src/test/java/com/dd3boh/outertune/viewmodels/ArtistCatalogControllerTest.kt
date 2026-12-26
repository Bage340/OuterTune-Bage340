package com.dd3boh.outertune.viewmodels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class ArtistCatalogControllerTest {
    private val defaultEpoch = 1L
    private val online = ArtistCatalogEnvironment(artistRead = true, validatedNetwork = true, browseContextGeneration = defaultEpoch)
    private val remote = "UC_TestArtist"
    private class Stepper : CoroutineDispatcher() {
        private val posted = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            posted.addLast(block)
        }

        fun drain() {
            repeat(64) {
                val next = posted.removeFirstOrNull() ?: return
                next.run()
            }
            check(posted.isEmpty()) { "Unexpected unbounded test event queue" }
        }
    }

    private class TestScope : CoroutineScope {
        private val stepper = Stepper()
        override val coroutineContext: CoroutineContext = SupervisorJob() + stepper
        fun runCurrent() = stepper.drain()
    }

    private fun runCase(body: TestScope.() -> Unit) {
        val scope = TestScope()
        try {
            scope.body()
        } finally {
            scope.cancel()
            scope.runCurrent()
        }
    }


    private fun <T : Any> standardOwner(
        artistId: String, scope: TestScope, choice: ArtistCatalogChoice,
        load: suspend (String) -> Result<T>, onFailure: (Throwable) -> Unit = {},
    ) = ArtistCatalogController(artistId, scope, choice, { defaultEpoch }, { id, _ -> load(id) }, onFailure)

    @Test fun ownLocalArtistRemainsLocalWithZeroProviderRequestsEvenOnline() = runCase {
        var calls = 0
        val owner = standardOwner("LAAbCdEfGh", this, ArtistCatalogChoice.AUTO, {
            calls++
            Result.success("not allowed for an owned artist")
        })
        owner.setVisible(true)
        owner.updateEnvironment(online.copy(databaseArtistIsLocal = true, hasLibraryContent = true))
        owner.select(ArtistCatalogChoice.ONLINE)
        owner.retry()
        runCurrent()
        assertEquals(0, calls)
        assertEquals(ArtistCatalogMode.LIBRARY, owner.presentation.value.mode)
        assertFalse(owner.presentation.value.remoteSupported)
        assertTrue(owner.presentation.value.hasLibraryContent)
    }

    @Test fun authoritativeLocalRowAlsoWinsForRemoteShapedIdentity() = runCase {
        var calls = 0
        val owner = standardOwner(remote, this, ArtistCatalogChoice.ONLINE, {
            calls++
            Result.success("not local")
        })
        owner.setVisible(true)
        owner.updateEnvironment(online.copy(artistRead = false))
        runCurrent()
        assertEquals(0, calls)
        owner.updateEnvironment(online.copy(databaseArtistIsLocal = true))
        runCurrent()
        assertEquals(0, calls)
        assertEquals(ArtistCatalogMode.LIBRARY, owner.presentation.value.mode)
    }

    @Test fun offlineRemoteKeepsLocalLibraryThenAdmitsExactlyOneRequestOnValidatedRoute() = runCase {
        val calls = mutableListOf<String>()
        val owner = standardOwner(remote, this, ArtistCatalogChoice.AUTO, {
            calls += it
            Result.success("artist page")
        })
        owner.setVisible(true)
        val offline = online.copy(validatedNetwork = false, hasLibraryContent = true)
        owner.updateEnvironment(offline)
        runCurrent()
        assertTrue(calls.isEmpty())
        assertEquals(ArtistCatalogMode.LIBRARY, owner.presentation.value.mode)
        assertTrue(owner.presentation.value.hasLibraryContent)

        owner.updateEnvironment(offline.copy(validatedNetwork = true))
        owner.updateEnvironment(online)
        runCurrent()
        assertEquals(listOf(remote), calls)
        assertEquals("artist page", owner.presentation.value.page)
        assertEquals(ArtistCatalogMode.ONLINE, owner.presentation.value.mode)

        owner.updateEnvironment(offline)
        runCurrent()
        assertEquals(ArtistCatalogMode.LIBRARY, owner.presentation.value.mode)
        assertEquals(listOf(remote), calls)
    }

    @Test fun explicitLibraryChoiceSurvivesMetadataChangesAndReconnectPerArtist() = runCase {
        var calls = 0
        val owner = standardOwner(remote, this, ArtistCatalogChoice.LIBRARY, {
            calls++
            Result.success("on request")
        })
        owner.setVisible(true)
        owner.updateEnvironment(online.copy(hasLibraryContent = true))
        owner.updateEnvironment(online.copy(validatedNetwork = false))
        owner.updateEnvironment(online)
        runCurrent()
        assertEquals(ArtistCatalogMode.LIBRARY, owner.presentation.value.mode)
        assertEquals(0, calls)
        owner.select(ArtistCatalogChoice.ONLINE)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(ArtistCatalogMode.ONLINE, owner.presentation.value.mode)
    }

    @Test fun lateCancelledResultCannotReplaceNewVisibleResult() = runCase {
        val old = CompletableDeferred<String>()
        val fresh = CompletableDeferred<String>()
        var attempts = 0
        val owner = standardOwner(remote, this, ArtistCatalogChoice.AUTO, {
            val result = if (++attempts == 1) old else fresh
            // Account for an adapter which finishes late even after the screen closes.
            Result.success(withContext(NonCancellable) { result.await() })
        })
        owner.updateEnvironment(online)
        owner.setVisible(true)
        runCurrent()
        assertEquals(1, attempts)
        owner.setVisible(false)
        assertFalse(owner.presentation.value.loading)
        owner.setVisible(true)
        runCurrent()
        assertEquals(2, attempts)
        fresh.complete("fresh result")
        runCurrent()
        old.complete("stale result")
        runCurrent()
        assertEquals("fresh result", owner.presentation.value.page)
        assertFalse(owner.presentation.value.failed)
    }

    @Test fun retryIsExplicitAndSingleWhileRequestInFlight() = runCase {
        val fresh = CompletableDeferred<String>()
        val errors = mutableListOf<Throwable>()
        var attempts = 0
        val owner = standardOwner(remote, this, ArtistCatalogChoice.AUTO, {
            if (++attempts == 1) Result.failure(IllegalStateException("owned test error"))
            else Result.success(fresh.await())
        }, onFailure = { errors += it })
        owner.updateEnvironment(online)
        owner.setVisible(true)
        runCurrent()
        assertTrue(owner.presentation.value.failed)
        assertEquals(1, attempts)
        assertEquals(1, errors.size)
        owner.updateEnvironment(online.copy(hasLibraryContent = true))
        runCurrent()
        assertEquals(1, attempts)
        owner.retry()
        owner.retry()
        runCurrent()
        assertEquals(2, attempts)
        assertTrue(owner.presentation.value.loading)
        fresh.complete("retry worked")
        runCurrent()
        owner.retry()
        runCurrent()
        assertEquals(2, attempts)
        assertEquals("retry worked", owner.presentation.value.page)
    }

    @Test fun offlineOrClosedScreenCannotAdmitOrRetainRequest() = runCase {
        var attempts = 0
        var cancelled = false
        val owner = standardOwner<String>(remote, this, ArtistCatalogChoice.AUTO, {
            attempts++
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        })
        owner.updateEnvironment(online)
        runCurrent()
        assertEquals(0, attempts)
        owner.setVisible(true)
        runCurrent()
        assertEquals(1, attempts)
        owner.updateEnvironment(online.copy(validatedNetwork = false, hasLibraryContent = true))
        owner.retry()
        runCurrent()
        assertTrue(cancelled)
        assertFalse(owner.presentation.value.loading)
        assertEquals(1, attempts)
        owner.setVisible(false)
    }

    @Test fun unrecognizedIdDoesNotBorrowRemoteIdentityFromAvailability() = runCase {
        var attempts = 0
        val owner = standardOwner("unverified_artist_alias", this, ArtistCatalogChoice.ONLINE, {
            attempts++
            Result.success("wrong route")
        })
        owner.updateEnvironment(online.copy(hasLibraryContent = true))
        owner.setVisible(true)
        runCurrent()
        assertEquals(0, attempts)
        assertFalse(owner.presentation.value.remoteSupported)
        assertEquals(ArtistCatalogMode.LIBRARY, owner.presentation.value.mode)
    }

    @Test fun epochChangeReplacesAlreadyPresentedPageWithoutWaitingForRoomOrNetwork() = runCase {
        val upstreamEpoch = MutableStateFlow(17L)
        val calls = mutableListOf<Long>()
        val owner = ArtistCatalogController(remote, this, ArtistCatalogChoice.AUTO, { upstreamEpoch.value }, { _, observed ->
            calls += observed
            Result.success("owned remote result $observed")
        })
        owner.updateEnvironment(online.copy(hasLibraryContent = true, browseContextGeneration = upstreamEpoch.value))
        owner.setVisible(true)
        runCurrent()
        assertEquals("owned remote result 17", owner.presentation.value.page)

        upstreamEpoch.value = 18L
        owner.updateEnvironment(online.copy(hasLibraryContent = true, browseContextGeneration = upstreamEpoch.value))
        assertNull("Previous page must not be presented after a new browse context", owner.presentation.value.page)
        runCurrent()
        assertEquals("owned remote result 18", owner.presentation.value.page)
        assertEquals(listOf(17L, 18L), calls)
        assertTrue(owner.presentation.value.hasLibraryContent)
    }

    @Test fun epochChangeDropsLateFormerRequestBeforeFreshResponse() = runCase {
        val upstreamEpoch = MutableStateFlow(30L)
        val obsolete = CompletableDeferred<String>()
        val fresh = CompletableDeferred<String>()
        val calls = mutableListOf<Long>()
        val owner = ArtistCatalogController(remote, this, ArtistCatalogChoice.ONLINE, { upstreamEpoch.value }, { _, observed ->
            calls += observed
            Result.success(withContext(NonCancellable) {
                if (observed == 30L) obsolete.await() else fresh.await()
            })
        })
        owner.updateEnvironment(online.copy(browseContextGeneration = upstreamEpoch.value))
        owner.setVisible(true)
        runCurrent()
        assertEquals(listOf(30L), calls)
        upstreamEpoch.value = 31L
        owner.updateEnvironment(online.copy(browseContextGeneration = upstreamEpoch.value))
        obsolete.complete("obsolete owned result")
        runCurrent()
        try {
            assertNull("In-flight data from the old context must not enter the presentation", owner.presentation.value.page)
            assertEquals(listOf(30L, 31L), calls)
            assertTrue(owner.presentation.value.loading)
        } finally {
            fresh.complete("current owned result")
            runCurrent()
        }
        assertEquals("current owned result", owner.presentation.value.page)
    }

    @Test fun libraryDoesNotRenderPreviouslyPresentedRemotePage() = runCase {
        var calls = 0
        val owner = standardOwner(remote, this, ArtistCatalogChoice.AUTO, {
            calls++
            Result.success("remote title and action")
        })
        owner.updateEnvironment(online.copy(hasLibraryContent = true))
        owner.setVisible(true)
        runCurrent()
        assertEquals("remote title and action", owner.presentation.value.page)
        owner.select(ArtistCatalogChoice.LIBRARY)
        assertTrue(owner.presentation.value.hasLibraryContent)
        assertNull("Library presentation cannot use remote-only title or actions", owner.presentation.value.page)
        owner.select(ArtistCatalogChoice.ONLINE)
        runCurrent()
        assertEquals("remote title and action", owner.presentation.value.page)
        assertEquals(1, calls)
    }

    @Test fun liveLeaseRejectsLatePageBeforeTheCombinedEnvironmentReceivesTheUpdate() = runCase {
        val authority = MutableStateFlow(6L)
        val stop = CompletableDeferred<String>()
        val calls = mutableListOf<Long>()
        val errors = mutableListOf<Throwable>()
        val owner = ArtistCatalogController(remote, this, ArtistCatalogChoice.AUTO, { authority.value }, { _, epoch ->
            calls += epoch
            if (epoch == 6L) Result.success(stop.await()) else Result.success("fresh result")
        }, { errors += it })
        owner.setVisible(true)
        owner.updateEnvironment(online.copy(browseContextGeneration = 6L))
        runCurrent()
        authority.value = 7L
        stop.complete("obsolete result")
        runCurrent()
        assertNull(owner.presentation.value.page)
        assertFalse(owner.presentation.value.failed)
        assertTrue(errors.isEmpty())
        assertEquals(listOf(6L), calls)
        owner.updateEnvironment(online.copy(browseContextGeneration = 7L))
        runCurrent()
        assertEquals("fresh result", owner.presentation.value.page)
        assertEquals(7L, owner.presentation.value.pageContextGeneration)
    }

    @Test fun unknownOrStaleEnvironmentCannotSubmitUntilAuthorityAgrees() = runCase {
        val authority = MutableStateFlow(50L)
        val started = mutableListOf<Long>()
        val owner = ArtistCatalogController(remote, this, ArtistCatalogChoice.AUTO, { authority.value }, { _, epoch ->
            started += epoch
            Result.success("page $epoch")
        })
        owner.setVisible(true)
        owner.updateEnvironment(online.copy(browseContextGeneration = null))
        runCurrent()
        assertFalse(owner.presentation.value.loading)
        assertTrue(started.isEmpty())
        owner.updateEnvironment(online.copy(browseContextGeneration = 50L))
        authority.value = 51L
        runCurrent()
        assertTrue("Even the lazily scheduled old request must not start", started.isEmpty())
        owner.updateEnvironment(online.copy(browseContextGeneration = 51L))
        runCurrent()
        assertEquals(listOf(51L), started)
        assertEquals("page 51", owner.presentation.value.page)
    }

    @Test fun staleCallbackCannotUseRemotePageAndTheLibraryChoiceSurvivesClosedEpochChange() = runCase {
        val authority = MutableStateFlow(61L)
        val requested = mutableListOf<Long>()
        val owner = ArtistCatalogController(remote, this, ArtistCatalogChoice.AUTO, { authority.value }, { _, generation ->
            requested += generation
            Result.success(Any())
        })
        owner.setVisible(true)
        owner.updateEnvironment(online.copy(browseContextGeneration = 61L, hasLibraryContent = true))
        runCurrent()
        val previous = checkNotNull(owner.presentation.value.page)
        assertTrue(owner.permitsRemoteAction(previous))
        authority.value = 62L
        assertFalse("Even a captured click checks the live context", owner.permitsRemoteAction(previous))
        owner.select(ArtistCatalogChoice.LIBRARY)
        owner.setVisible(false)
        owner.updateEnvironment(online.copy(browseContextGeneration = 62L, hasLibraryContent = true))
        owner.setVisible(true)
        runCurrent()
        assertEquals(ArtistCatalogMode.LIBRARY, owner.presentation.value.mode)
        assertTrue(owner.presentation.value.hasLibraryContent)
        assertNull(owner.presentation.value.page)
        assertEquals(listOf(61L), requested)
        owner.select(ArtistCatalogChoice.ONLINE)
        runCurrent()
        assertEquals(listOf(61L, 62L), requested)
        assertFalse(owner.permitsRemoteAction(previous))
        assertTrue(owner.permitsRemoteAction(checkNotNull(owner.presentation.value.page)))
    }

    @Test fun olderFailureIsNotReportedInTheNextContext() = runCase {
        val authority = MutableStateFlow(71L)
        val old = CompletableDeferred<Unit>()
        val errors = mutableListOf<Throwable>()
        val owner = ArtistCatalogController(remote, this, ArtistCatalogChoice.ONLINE, { authority.value }, { _, epoch ->
            if (epoch == 71L) {
                withContext(NonCancellable) { old.await() }
                Result.failure(IllegalStateException("obsolete controlled failure"))
            } else Result.success("new controlled success")
        }, { errors += it })
        owner.setVisible(true)
        owner.updateEnvironment(online.copy(browseContextGeneration = 71L))
        runCurrent()
        authority.value = 72L
        owner.updateEnvironment(online.copy(browseContextGeneration = 72L))
        old.complete(Unit)
        runCurrent()
        assertTrue(errors.isEmpty())
        assertFalse(owner.presentation.value.failed)
        assertEquals("new controlled success", owner.presentation.value.page)
    }
}
