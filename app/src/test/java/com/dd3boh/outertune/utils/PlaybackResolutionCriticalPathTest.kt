package com.dd3boh.outertune.utils

import android.app.Application
import android.net.ConnectivityManager
import com.dd3boh.outertune.constants.AudioQuality
import com.zionhuang.innertube.models.ResponseContext
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.YouTubeClient
import com.zionhuang.innertube.models.response.PlayerResponse
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.serialization.json.Json

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlaybackResolutionCriticalPathTest {
    private val exactId = "fixture0101"
    private val url = "https://audio.fixture.invalid/one"
    private val connectivity: ConnectivityManager
        get() = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)

    private fun response(id: String = exactId, title: String? = "Exact audio", expirySeconds: Int = 600) = PlayerResponse(
        responseContext = ResponseContext(null, null),
        playabilityStatus = PlayerResponse.PlayabilityStatus("OK", null),
        playerConfig = null,
        streamingData = PlayerResponse.StreamingData(null, listOf(
            PlayerResponse.StreamingData.Format(
                itag = 251, url = url, mimeType = "audio/webm", bitrate = 128_000,
                width = null, height = null, contentLength = 100L, quality = "medium",
                fps = null, qualityLabel = null, averageBitrate = null, audioQuality = "AUDIO_QUALITY_MEDIUM",
                approxDurationMs = "5000", audioSampleRate = 48_000, audioChannels = 2,
                loudnessDb = null, lastModified = null, signatureCipher = null,
            ),
        ), expirySeconds),
        videoDetails = PlayerResponse.VideoDetails(id, title = title),
        playbackTracking = null,
    )

    @Test
    fun availableFirstExactStreamDoesNotWaitForUselessWebPreparationOrMetadata() = runBlocking {
        val events = mutableListOf<String>()
        val preparation = WebPlayerPreparation(
            timestampSource = { events += "timestamp"; delay(65); null },
            tokenSource = { events += "token"; delay(42); null },
            stageBudgetMillis = 1_000,
        )
        val transport = YTPlayerUtils.PlaybackResolutionTransport(
            requestPlayer = { mediaId, _, client, stamp, pot ->
                assertEquals(exactId, mediaId)
                events += client.clientName
                if (client == YouTubeClient.WEB_REMIX) {
                    delay(76)
                    Result.failure(SocketTimeoutException("controlled web metadata stall"))
                } else {
                    assertEquals(null, stamp)
                    assertEquals(null, pot)
                    Result.success(response())
                }
            },
            probe = { mediaUrl, headers ->
                assertEquals(url, mediaUrl)
                assertEquals(YouTubeClient.VISIONOS.userAgent, headers.entries
                    .single { it.key.equals("user-agent", ignoreCase = true) }.value)
                events += "validated first byte"
                YTPlayerUtils.StreamValidationResult(206)
            },
        )
        val started = System.nanoTime()
        val r = YTPlayerUtils.playerResponseForPlaybackAttempt(exactId, null, AudioQuality.HIGH,
            connectivity, 0, null, 251, preparation, transport).getOrThrow()
        println("controlled critical path elapsedMs=${(System.nanoTime() - started) / 1_000_000} stages=$events")
        assertEquals(YouTubeClient.VISIONOS.clientName, r.streamClient)
        assertEquals(251, r.format.itag)
        assertEquals(exactId, r.videoDetails?.videoId)
        assertEquals(listOf(YouTubeClient.VISIONOS.clientName, "validated first byte"), events)
    }

    @Test fun anExplicitMismatchedRecordingIsNeverProbedOrUsedAsMetadata() = runBlocking {
        val requests = mutableListOf<String>()
        var probes = 0
        val p = WebPlayerPreparation({ error("non-web must not prepare timestamp") }, { error("non-web must not prepare token") })
        val io = YTPlayerUtils.PlaybackResolutionTransport(
            { id, _, client, _, _ ->
                assertEquals(exactId, id)
                requests += client.clientName
                Result.success(if (requests.size == 1) response("fixture0102") else response(title = null))
            },
            { _, _ -> probes++; YTPlayerUtils.StreamValidationResult(206) },
        )
        val data = YTPlayerUtils.playerResponseForPlaybackAttempt(exactId, null, AudioQuality.HIGH, connectivity,
            0, null, 251, p, io).getOrThrow()
        assertEquals(listOf(YouTubeClient.VISIONOS.clientName, YouTubeClient.ANDROID_VR_1_43_32.clientName), requests)
        assertEquals(1, probes)
        assertEquals(exactId, data.videoDetails?.videoId)
        assertNull(data.videoDetails?.title)
    }

    @Test fun failedOptionalWebPreparationDoesNotPoisonALegitimateWebResponse() = runBlocking {
        val events = mutableListOf<String>()
        val p = WebPlayerPreparation({ events += "timestamp"; throw SocketTimeoutException("controlled") }, { null })
        val webIndex = YTPlayerUtils.streamClientsForAttempt(0, null).indexOf(YouTubeClient.WEB_REMIX)
        assertTrue(webIndex >= 0)
        val io = YTPlayerUtils.PlaybackResolutionTransport(
            { id, _, client, stamp, pot ->
                assertEquals(exactId, id)
                assertNull(stamp)
                assertNull(pot)
                events += client.clientName
                Result.success(response())
            },
            { _, _ -> events += "probe"; YTPlayerUtils.StreamValidationResult(206) },
        )
        assertTrue(YTPlayerUtils.playerResponseForPlaybackAttempt(exactId, null, AudioQuality.HIGH, connectivity,
            webIndex, null, null, p, io).isSuccess)
        assertEquals(listOf("timestamp", "WEB_REMIX", "probe"), events)
    }

    @Test fun cancelledTransportDoesNotFallThroughToAnotherClientOrAProbe() = runBlocking {
        var sends = 0
        var probed = false
        val p = WebPlayerPreparation({ null }, { null })
        val io = YTPlayerUtils.PlaybackResolutionTransport(
            { _, _, _, _, _ -> sends++; throw CancellationException("controlled cancellation") },
            { _, _ -> probed = true; YTPlayerUtils.StreamValidationResult(206) },
        )
        val result = runCatching { YTPlayerUtils.playerResponseForPlaybackAttempt(exactId, null, AudioQuality.HIGH,
            connectivity, 0, null, null, p, io) }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(1, sends)
        assertFalse(probed)
    }

    @Test fun lifetimeNeverTreatsUnknownExpiredOrAmbiguousUrlAsFresh() {
        fun ttl(advertised: Int?, suffix: String, age: Long = 0) =
            YTPlayerUtils.validatedStreamLifetime(advertised, (url + suffix).toHttpUrl(), 1_000, age)
        assertEquals(89, ttl(null, "?expire=1089"))
        assertEquals(40, ttl(42, "?expire=1089", 2))
        assertNull(ttl(null, ""))
        assertNull(ttl(500, "?expire=999"))
        assertNull(ttl(0, "?expire=1100"))
        assertNull(ttl(500, "?expire=1100&expire=1101"))
        assertNull(ttl(null, "?expire=not-a-date"))
        assertNull(ttl(null, "?expire=9223372036854775807"))
    }

    @Test fun missingExpiryDecodesWithoutInventingAValidityPeriod() {
        val response = Json.decodeFromString<PlayerResponse.StreamingData>("""{"formats":null,"adaptiveFormats":[]}""")
        assertNull(response.expiresInSeconds)
    }

    @Test fun stalePlaybackContextCannotPublishAnOtherwiseValidStream() = runBlocking {
        val original = YouTube.useLoginForBrowse
        val p = WebPlayerPreparation({ null }, { null })
        try {
            val io = YTPlayerUtils.PlaybackResolutionTransport(
                { _, _, _, _, _ -> Result.success(response()) },
                { _, _ ->
                    YouTube.useLoginForBrowse = !original
                    YTPlayerUtils.StreamValidationResult(206)
                },
            )
            val result = YTPlayerUtils.playerResponseForPlaybackAttempt(exactId, null, AudioQuality.HIGH, connectivity,
                0, null, 251, p, io)
            assertTrue(result.isFailure)
            assertEquals("Playback context changed", result.exceptionOrNull()?.message)
        } finally {
            YouTube.useLoginForBrowse = original
        }
    }
}
