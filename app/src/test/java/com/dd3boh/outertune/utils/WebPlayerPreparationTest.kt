package com.dd3boh.outertune.utils

import android.app.Application
import android.util.Log
import androidx.media3.common.PlaybackException
import com.dd3boh.outertune.utils.potoken.PoTokenResult
import com.zionhuang.innertube.models.response.PlayerResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WebPlayerPreparationTest {
    @Test
    fun slowOptionalPreparationIsCancelledOnceAndDoesNotStarveOtherStages() = runBlocking {
        var timestamps = 0
        var cleaned = false
        val token = PoTokenResult("fixture", "fixture", "fixture")
        val preparation = WebPlayerPreparation({
            timestamps++
            try { awaitCancellation() } finally { cleaned = true }
        }, { token }, stageBudgetMillis = 30)
        assertNull(preparation.signatureTimestamp())
        assertTrue(cleaned)
        assertNull(preparation.signatureTimestamp())
        assertEquals(1, timestamps)
        assertSame(token, preparation.poToken("fixture"))
        assertTrue(ShadowLog.getLogsForTag("WebPlayerPreparation").any { "outcome=timed_out" in it.msg })
    }

    @Test
    fun timedOutMetadataReadDoesNotPreventTheNextExistingClientFromReturning() = runBlocking {
        var closed = false
        val timed = YTPlayerUtils.playerResponseWithinBudget<String>("fixture-1", 30) {
            try { awaitCancellation() } finally { closed = true }
        }
        assertTrue(timed.exceptionOrNull() is java.net.SocketTimeoutException)
        assertTrue(closed)
        val usable = YTPlayerUtils.playerResponseWithinBudget("fixture-2", 100) { Result.success("metadata") }
        assertEquals("metadata", usable.getOrThrow())
    }

    @Test
    fun lateTransportSuccessAndObservedTransportFailureRemainDistinctFromTheReadDeadline() = runBlocking {
        var returned = false
        suspend fun response(): Result<String> {
            delay(80)
            returned = true
            return Result.success("metadata")
        }
        val missed = YTPlayerUtils.playerResponseWithinBudget("fixture", 20) { response() }
        assertTrue(missed.exceptionOrNull() is java.net.SocketTimeoutException)
        assertTrue(!returned)
        assertEquals("metadata", YTPlayerUtils.playerResponseWithinBudget("fixture", 1_000) { response() }.getOrThrow())
        val upstream = java.net.SocketTimeoutException("controlled underlying transport")
        val transport = YTPlayerUtils.playerResponseWithinBudget<String>("fixture", 1_000) { Result.failure(upstream) }
        assertSame(upstream, transport.exceptionOrNull())
    }

    @Test
    fun confirmedAccessRestrictionIsNotRetriedWithinTheSameResolution() = runBlocking {
        var calls = 0
        val protected = PlaybackException("access", null, YTPlayerUtils.ACCESS_RESTRICTED)
        val result = YTPlayerUtils.retryPlaybackResolution(3, 0, WebPlayerPreparation({ null }, { null })) { _, _ ->
            calls++
            Result.failure(protected)
        }
        assertSame(protected, result.exceptionOrNull())
        assertEquals(1, calls)
    }
    @Test
    fun preparationStagesAreVisibleWhilePendingAndMemoHitsDoNotLogAgain() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val token = PoTokenResult("private-visitor", "private-player", "private-stream")
        val preparation = WebPlayerPreparation({
            entered.complete(Unit)
            release.await()
            null
        }, { token })
        val pending = async(start = CoroutineStart.UNDISPATCHED) { preparation.signatureTimestamp() }
        entered.await()
        val started = ShadowLog.getLogsForTag("WebPlayerPreparation").single()
        assertEquals(Log.INFO, started.type)
        assertTrue(started.msg, "stage=prepare_timestamp event=started" in started.msg)
        release.complete(Unit)
        assertNull(pending.await())
        assertSame(token, preparation.poToken("private-visitor"))
        repeat(20) {
            assertNull(preparation.signatureTimestamp())
            assertSame(token, preparation.poToken("private-visitor"))
        }
        val logs = ShadowLog.getLogsForTag("WebPlayerPreparation")
        assertEquals(4, logs.size)
        assertTrue(logs.all { it.type == Log.INFO && it.throwable == null })
        assertTrue(logs.any { "stage=prepare_timestamp event=finished" in it.msg && "outcome=unavailable" in it.msg })
        assertTrue(logs.any { "stage=prepare_po_token event=finished" in it.msg && "outcome=available" in it.msg })
        assertEquals(1, logs.map { Regex("session=\\d+").find(it.msg)!!.value }.distinct().size)
        assertTrue(logs.none { "private-" in it.msg })
    }

    @Test
    fun preparationFailureLogsNoExceptionMessageAndPreservesTheOriginalFailure() = runBlocking {
        val failure = IOException("https://private.test/?token=secret")
        val preparation = WebPlayerPreparation({ throw failure }, { null })
        try {
            preparation.signatureTimestamp()
            fail("Failure must escape")
        } catch (actual: IOException) {
            assertSame(failure, actual)
        }
        val logs = ShadowLog.getLogsForTag("WebPlayerPreparation")
        assertEquals(2, logs.size)
        assertTrue(logs.last().msg, "outcome=failed" in logs.last().msg)
        assertTrue(logs.all { it.type == Log.INFO && it.throwable == null && "private" !in it.msg && "secret" !in it.msg })
    }

    @Test
    fun resolutionLogsBoundedAttemptsAndDistinguishesSessionsWithoutIdentifiers() = runBlocking {
        val preparation = WebPlayerPreparation({ null }, { null })
        var attempts = 0
        val result = YTPlayerUtils.retryPlaybackResolution(3, 0, preparation) { _, state ->
            state.signatureTimestamp()
            state.poToken("private-visitor")
            if (++attempts == 2) Result.success(playback())
            else Result.failure(IOException("https://private.test/?token=secret"))
        }
        assertTrue(result.isSuccess)
        val logs = ShadowLog.getLogsForTag("YTPlayerUtils").filter { "stage=stream_resolution" in it.msg }
        assertEquals(6, logs.size)
        assertTrue(logs.all { it.type == Log.INFO && it.throwable == null })
        assertEquals(2, logs.count { "event=attempt_started" in it.msg })
        assertEquals(2, logs.count { "event=attempt_finished" in it.msg })
        assertTrue(logs.last().msg, "event=finished" in logs.last().msg && "outcome=success" in logs.last().msg)
        val sessions = (logs + ShadowLog.getLogsForTag("WebPlayerPreparation"))
            .map { Regex("session=\\d+").find(it.msg)!!.value }.distinct()
        assertEquals(1, sessions.size)
        val next = WebPlayerPreparation({ null }, { null })
        next.signatureTimestamp()
        assertTrue(sessions.single() != Regex("session=\\d+")
            .find(ShadowLog.getLogsForTag("WebPlayerPreparation").last().msg)!!.value)
        assertTrue(logs.none { "private" in it.msg || "secret" in it.msg || "example.test" in it.msg })
    }

    @Test
    fun callerCancellationIsNotReportedAsResolutionBudgetExpiry() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val preparation = WebPlayerPreparation({ entered.complete(Unit); awaitCancellation() }, { null })
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            YTPlayerUtils.retryPlaybackResolution(3, 0, preparation) { _, state ->
                state.signatureTimestamp()
                Result.success(playback())
            }
        }
        entered.await()
        pending.cancel(CancellationException("private-cancel-reason"))
        try { pending.await(); fail("Cancellation must escape") } catch (_: CancellationException) {}
        val preparationLogs = ShadowLog.getLogsForTag("WebPlayerPreparation")
        assertEquals(2, preparationLogs.size)
        assertTrue(preparationLogs.last().msg, "outcome=cancelled" in preparationLogs.last().msg)
        val logs = ShadowLog.getLogsForTag("YTPlayerUtils").filter { "stage=stream_resolution" in it.msg }
        assertTrue(logs.last().msg, "event=finished" in logs.last().msg && "outcome=cancelled" in logs.last().msg)
        assertTrue((preparationLogs + logs).all { it.type == Log.INFO && it.throwable == null && "private" !in it.msg && "timed_out" !in it.msg })
    }

    @Test
    fun parentTimeoutEscapesWithoutBeingConvertedIntoAResolutionFailure() = runBlocking {
        val preparation = WebPlayerPreparation({ null }, { null })
        try {
            withTimeout(100) {
                YTPlayerUtils.retryPlaybackResolution(3, 0, preparation, timeoutMillis = 5_000) { _, _ ->
                    awaitCancellation()
                }
            }
            fail("Parent timeout must escape")
        } catch (_: TimeoutCancellationException) {}
        val logs = ShadowLog.getLogsForTag("YTPlayerUtils").filter { "stage=stream_resolution" in it.msg }
        assertTrue(logs.last().msg, "event=finished" in logs.last().msg && "outcome=cancelled" in logs.last().msg)
        assertTrue(logs.none { "outcome=timed_out" in it.msg })
    }

    @Test
    fun repeatedOptionalPreparationFixtureMeasuresColdAndWarmCosts() = runBlocking {
        suspend fun measure(memoized: Boolean): Pair<Double, Int> {
            var requests = 0
            fun session() = WebPlayerPreparation(
                { requests++; delay(25); null },
                { requests++; delay(25); null },
            )
            val started = System.nanoTime()
            val result = YTPlayerUtils.retryPlaybackResolution(3, 0, session()) { _, shared ->
                val state = if (memoized) shared else session()
                assertNull(state.signatureTimestamp())
                assertNull(state.poToken("fixture-visitor"))
                Result.failure(IllegalStateException("fixture retry"))
            }
            assertTrue(result.isFailure)
            return (System.nanoTime() - started) / 1_000_000.0 to requests
        }
        val baseline = mutableListOf<Double>()
        val candidate = mutableListOf<Double>()
        repeat(7) { run ->
            val order = if (run % 2 == 0) listOf(false, true) else listOf(true, false)
            for (memoized in order) {
                val (elapsed, requests) = measure(memoized)
                assertEquals(if (memoized) 2 else 6, requests)
                if (memoized) candidate += elapsed else baseline += elapsed
            }
        }
        var warmRequests = 0
        val warm = WebPlayerPreparation({ warmRequests++; null }, { warmRequests++; null })
        warm.signatureTimestamp()
        warm.poToken("fixture-visitor")
        val warmCosts = (1..7).map {
            val started = System.nanoTime()
            repeat(3) { warm.signatureTimestamp(); warm.poToken("fixture-visitor") }
            (System.nanoTime() - started) / 1_000_000.0
        }
        assertEquals(2, warmRequests)
        val baselineMedian = baseline.sorted()[3]
        val candidateMedian = candidate.sorted()[3]
        println("NETWORK_FIXTURE_PERF runs=7 stageDelayMs=25 retryBackoffMs=750 " +
            "baselineRequests=6 candidateRequests=2 baselineMedianMs=$baselineMedian " +
            "candidateMedianMs=$candidateMedian baselineTailMs=${baseline.max()} " +
            "candidateTailMs=${candidate.max()} warmMedianMs=${warmCosts.sorted()[3]} " +
            "warmTailMs=${warmCosts.max()}")
        assertTrue("Memo must reduce median fixture retry cost by at least 5%", candidateMedian < baselineMedian * 0.95)
    }

    @Test
    fun resolutionBudgetReturnsAFiniteFailureAndStopsFurtherAttempts() = runBlocking {
        var attempts = 0
        val preparation = WebPlayerPreparation({ null }, { null })
        val outcome = withTimeout(5_000) {
            YTPlayerUtils.retryPlaybackResolution(3, 0, preparation, timeoutMillis = 25) { _, _ ->
                attempts++
                awaitCancellation()
            }
        }
        assertEquals(true, outcome.isFailure)
        assertTrue(outcome.exceptionOrNull() is IOException)
        assertTrue(outcome.exceptionOrNull()?.cause is TimeoutCancellationException)
        assertEquals(1, attempts)
        val logs = ShadowLog.getLogsForTag("YTPlayerUtils").filter { "stage=stream_resolution" in it.msg }
        assertTrue(logs.last().msg, "event=finished" in logs.last().msg && "outcome=timed_out" in logs.last().msg)
        assertTrue(logs.all { it.type == Log.INFO })
    }

    @Test
    fun retryFlowReusesTheSameTimestampAndTokensAcrossAllAttempts() = runBlocking {
        var timestamps = 0
        var tokens = 0
        val minted = PoTokenResult("visitor", "player-fixture", "stream-fixture")
        val preparation = WebPlayerPreparation({ timestamps++; 20733 }, { tokens++; minted })
        val indices = mutableListOf<Int>()
        val playback = playback()
        val result = YTPlayerUtils.retryPlaybackResolution(3, 2, preparation) { index, state ->
            indices += index
            assertEquals(20733, state.signatureTimestamp())
            assertSame(minted, state.poToken("visitor"))
            if (index == 4) Result.success(playback) else Result.failure(IllegalStateException("retry fixture"))
        }
        assertSame(playback, result.getOrThrow())
        assertEquals(listOf(2, 3, 4), indices)
        assertEquals(1, timestamps)
        assertEquals(1, tokens)
    }

    @Test
    fun retryFlowCachesUnavailableOptionalPreparation() = runBlocking {
        var timestamps = 0
        var tokens = 0
        val preparation = WebPlayerPreparation({ timestamps++; null }, { tokens++; null })
        val result = YTPlayerUtils.retryPlaybackResolution(3, 0, preparation) { _, state ->
            assertNull(state.signatureTimestamp())
            assertNull(state.poToken("visitor"))
            Result.failure(IllegalStateException("retry fixture"))
        }
        assertEquals(false, result.isSuccess)
        assertEquals(1, timestamps)
        assertEquals(1, tokens)
    }

    @Test
    fun cancellationDuringPreparationNeverStartsTokensOrAnotherAttempt() = runBlocking {
        var attempts = 0
        var tokens = 0
        val preparation = WebPlayerPreparation({ throw CancellationException("cancelled") }, { tokens++; null })
        try {
            YTPlayerUtils.retryPlaybackResolution(3, 0, preparation) { _, state ->
                attempts++
                state.signatureTimestamp()
                state.poToken("visitor")
                Result.failure(IllegalStateException())
            }
            fail("Cancellation must escape")
        } catch (_: CancellationException) {
            assertEquals(1, attempts)
            assertEquals(0, tokens)
        }
    }

    @Test
    fun cancelledResultCannotPoisonPreparationForTheNextOwner() = runBlocking {
        supervisorScope {
            var timestamps = 0
            val preparation = WebPlayerPreparation({
                timestamps++
                if (timestamps == 1) { currentCoroutineContext().cancel(); 11111 } else 20733
            }, { null })
            val cancelled = async(start = CoroutineStart.UNDISPATCHED) { preparation.signatureTimestamp() }
            try { cancelled.await(); fail("Cancelled result cannot escape") } catch (_: CancellationException) {}
            assertEquals(20733, preparation.signatureTimestamp())
            assertEquals(20733, preparation.signatureTimestamp())
            assertEquals(2, timestamps)
        }
    }

    @Test
    fun cachedTokensAreNeverPresentedToADifferentVisitor() = runBlocking {
        var tokens = 0
        val minted = PoTokenResult("visitor-one", "player-fixture", "stream-fixture")
        val preparation = WebPlayerPreparation({ null }, { tokens++; minted })
        assertSame(minted, preparation.poToken("visitor-one"))
        assertNull(preparation.poToken("visitor-two"))
        assertSame(minted, preparation.poToken("visitor-one"))
        assertEquals(1, tokens)
    }

    @Test
    fun visitorChangeWhileTokenIsSuspendedCannotPresentTheOldToken() = runBlocking {
        var visitor = "visitor-before"
        var tokens = 0
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val minted = PoTokenResult("visitor-before", "player-fixture", "stream-fixture")
        val preparation = WebPlayerPreparation({ null }, { requestedVisitor ->
            assertEquals("visitor-before", requestedVisitor)
            tokens++
            entered.complete(Unit)
            release.await()
            minted
        })
        val pending = async(start = CoroutineStart.UNDISPATCHED) { preparation.poToken { visitor } }
        entered.await()
        visitor = "visitor-after"
        release.complete(Unit)
        assertNull(pending.await())
        assertNull(preparation.poToken { visitor })
        assertEquals(1, tokens)
    }

    @Test
    fun presentationRejectsTokensIfVisitorChangesAfterPreparation() {
        val minted = PoTokenResult("visitor-before", "player-fixture", "stream-fixture")
        assertSame(minted, minted.forVisitor("visitor-before"))
        assertNull(minted.forVisitor("visitor-after")?.playerRequestPoToken)
        assertNull(minted.forVisitor("visitor-after")?.streamingDataPoToken)
        assertNull(minted.forVisitor(null))
    }

    @Test
    fun cancelledTokenResultIsNotStoredForTheNextOwner() = runBlocking {
        supervisorScope {
            var tokens = 0
            val discarded = PoTokenResult("visitor", "discarded-player", "discarded-stream")
            val fresh = PoTokenResult("visitor", "fresh-player", "fresh-stream")
            val preparation = WebPlayerPreparation({ null }, {
                tokens++
                if (tokens == 1) { currentCoroutineContext().cancel(); discarded } else fresh
            })
            val cancelled = async(start = CoroutineStart.UNDISPATCHED) { preparation.poToken("visitor") }
            try { cancelled.await(); fail("Cancelled result cannot escape") } catch (_: CancellationException) {}
            assertSame(fresh, preparation.poToken("visitor"))
            assertSame(fresh, preparation.poToken("visitor"))
            assertEquals(2, tokens)
        }
    }

    @Test
    fun failedResultWithCancellationNeverRetries() = runBlocking {
        var attempts = 0
        val preparation = WebPlayerPreparation({ null }, { null })
        try {
            YTPlayerUtils.retryPlaybackResolution(3, 0, preparation) { _, _ ->
                attempts++
                Result.failure(CancellationException("cancelled"))
            }
            fail("Cancellation in a Result must escape")
        } catch (_: CancellationException) {
            assertEquals(1, attempts)
        }
    }

    @Test
    fun separateResolutionSessionsDoNotSharePreparation() = runBlocking {
        var requests = 0
        fun session() = WebPlayerPreparation({ requests++; 20732 + requests }, { null })
        val first = session()
        val second = session()
        assertEquals(20733, first.signatureTimestamp())
        assertEquals(20733, first.signatureTimestamp())
        assertEquals(20734, second.signatureTimestamp())
        assertEquals(20734, second.signatureTimestamp())
        assertEquals(2, requests)
    }

    @Test
    fun retiredVrVersionIsAbsentAndRejectionRetainsEveryOtherClientInOrder() {
        val clients = YTPlayerUtils.streamClientsForAttempt(0, null)
        assertEquals(listOf("VISIONOS", "ANDROID_VR", "WEB_REMIX", "TVHTML5", "IOS"), clients.map { it.clientName })
        assertEquals(listOf("1.43.32"), clients.filter { it.clientName == "ANDROID_VR" }.map { it.clientVersion })
        assertEquals(listOf("WEB_REMIX", "TVHTML5", "IOS", "VISIONOS"),
            YTPlayerUtils.streamClientsForAttempt(2, "ANDROID_VR").map { it.clientName })
    }

    private fun playback(): YTPlayerUtils.PlaybackData {
        val format = PlayerResponse.StreamingData.Format(
            itag = 251, url = "https://example.test/audio", mimeType = "audio/webm", bitrate = 128000,
            width = null, height = null, contentLength = 512, quality = "tiny", fps = null,
            qualityLabel = null, averageBitrate = null, audioQuality = null, approxDurationMs = null,
            audioSampleRate = null, audioChannels = null, loudnessDb = null, lastModified = null, signatureCipher = null,
        )
        return YTPlayerUtils.PlaybackData(null, null, null, format, format.url!!, 120, "WEB_REMIX",
            mapOf("User-Agent" to "fixture-client"))
    }
}
