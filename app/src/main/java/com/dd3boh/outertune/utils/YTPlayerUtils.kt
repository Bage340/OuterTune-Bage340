/*
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils

import android.net.ConnectivityManager
import android.net.Uri
import android.util.Log
import androidx.media3.common.PlaybackException
import com.dd3boh.outertune.constants.AudioQuality
import com.dd3boh.outertune.playback.NoConfirmedAudioStream
import com.dd3boh.outertune.utils.cipher.SignatureCipherManager
import com.dd3boh.outertune.utils.cipher.PlayerJsFetcher
import com.dd3boh.outertune.utils.cipher.awaitResponse
import com.dd3boh.outertune.utils.potoken.PoTokenGenerator
import com.dd3boh.outertune.utils.potoken.PoTokenResult
import com.zionhuang.innertube.NewPipeUtils
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.YouTubeClient
import com.zionhuang.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_43_32
import com.zionhuang.innertube.models.YouTubeClient.Companion.ANDROID_VR_NO_AUTH
import com.zionhuang.innertube.models.YouTubeClient.Companion.IOS
import com.zionhuang.innertube.models.YouTubeClient.Companion.ORIGIN_YOUTUBE_MUSIC
import com.zionhuang.innertube.models.YouTubeClient.Companion.REFERER_YOUTUBE_MUSIC
import com.zionhuang.innertube.models.YouTubeClient.Companion.TVHTML5
import com.zionhuang.innertube.models.YouTubeClient.Companion.VISIONOS
import com.zionhuang.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.zionhuang.innertube.models.response.PlayerResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap

object YTPlayerUtils {

    private const val TAG = "YTPlayerUtils"
    // A single slow player response must not use a third of the entire fallback budget.
    // This is a read timeout; existing clients, authentication and validation remain unchanged.
    private const val PLAYER_RESPONSE_BUDGET_MS = 12_000L
    private const val CDN_PROBE_BUDGET_MS = 8_000L

    private val URL_DIAGNOSTIC_PATTERN = Regex("""(?i)\bhttps?://\S+""")
    private val SECRET_DIAGNOSTIC_PATTERN =
        Regex("""(?i)\b(cookie|authorization|(?:po)?token|sig(?:nature)?)\s*[:=]\s*[^\s,|]+""")

    private val httpClient = OkHttpClient.Builder()
        .proxy(YouTube.proxy)
        .callTimeout(CDN_PROBE_BUDGET_MS, TimeUnit.MILLISECONDS)
        .build()

    private val poTokenGenerator = PoTokenGenerator()

    /**
     * How long a video keeps skipping WEB_REMIX after one of its streams was rejected. Long enough
     * to get past the rejection, short enough that a transient CDN failure does not pin the video to
     * a lower-quality client for the rest of the session.
     */
    private const val WEB_REMIX_FAILURE_TTL_MS = 5 * 60 * 1000L

    /** videoId -> when its WEB_REMIX stream was last rejected mid-playback. */
    private val webRemixFailures = ConcurrentHashMap<String, Long>()

    /**
     * Records that [videoId]'s WEB_REMIX stream url was refused while playing. Such a url passes
     * [validateStatus] and only fails later, so the resolver cannot tell it apart on its own; the
     * player has to report it back for the next resolution to move on to another client.
     */
    fun markWebRemixFailed(videoId: String) {
        webRemixFailures[videoId] = System.currentTimeMillis()
    }

    private fun hasRecentWebRemixFailure(videoId: String): Boolean {
        val failedAt = webRemixFailures[videoId] ?: return false
        if ((System.currentTimeMillis() - failedAt) !in 0 until WEB_REMIX_FAILURE_TTL_MS) {
            webRemixFailures.remove(videoId, failedAt)
            return false
        }
        return true
    }

    /**
     * Existing stream client order. Adapted from AsterTune's lazy resolver (GPL-3.0,
     * yuuichi-s/AsterTune@09e5ae0a665cf58d0530435bb84878a5973dd57b):
     * ask only an eligible client, and keep metadata coupled to the validated source.
     * Keep our strict probe, cancellation, headers, pin and failure classification instead
     * of the donor's last-client exemption or abort on the first I/O error.
     */
    private val STREAM_CLIENTS: Array<YouTubeClient> = arrayOf(
        // First on purpose: its urls play a track through, while the others get cut off partway.
        VISIONOS,
        ANDROID_VR_1_43_32,
        WEB_REMIX,
        TVHTML5,
        IOS,
        // ANDROID stays out: its player request answers 400. Measured 2026-08-19.
    )


    data class PlaybackData(
        val audioConfig: PlayerResponse.PlayerConfig.AudioConfig?,
        val videoDetails: PlayerResponse.VideoDetails?,
        val playbackTracking: PlayerResponse.PlaybackTracking?,
        val format: PlayerResponse.StreamingData.Format,
        val streamUrl: String,
        val streamExpiresInSeconds: Int,
        /** Client that produced [streamUrl], so the player can report it back if the url is refused. */
        val streamClient: String,
        /**
         * Headers the media request has to carry. googlevideo issues a url on behalf of a specific
         * client and expects the fetch to look like it came from that client; a request with the
         * http library's own defaults is served briefly and then refused.
         */
        val streamHeaders: Map<String, String>,
    )

    internal data class StreamClientDiagnostic(
        val clientName: String,
        val status: String?,
        val reason: String?,
        val hasAudioFormat: Boolean,
        val hasStreamUrl: Boolean,
        val validationHttpCode: Int?,
        val validationError: String? = null,
    )

    internal data class StreamValidationResult(
        val httpCode: Int? = null,
        val errorType: String? = null,
    ) {
        val isSuccessful: Boolean
            get() = (httpCode == 200 || httpCode == 206) && errorType == null
    }

    private data class ResolvedStream(
        val playerResponse: PlayerResponse,
        val format: PlayerResponse.StreamingData.Format,
        val url: String,
        val expiresInSeconds: Int,
        val clientName: String,
        val headers: Map<String, String>,
    )

    internal fun diagnosticsSummary(diagnostics: List<StreamClientDiagnostic>): String =
        diagnostics.joinToString(" | ") { diagnostic ->
            val validation = listOfNotNull(
                diagnostic.validationHttpCode?.let { "HTTP $it" },
                diagnostic.validationError?.let(::sanitizeDiagnostic),
            ).joinToString(":").ifEmpty { "-" }
            "${diagnostic.clientName}:status=${sanitizeDiagnostic(diagnostic.status)}," +
                "reason=${sanitizeDiagnostic(diagnostic.reason)}," +
                "audio=${diagnostic.hasAudioFormat},url=${diagnostic.hasStreamUrl}," +
                "validate=$validation"
        }

    private fun sanitizeDiagnostic(value: String?): String = value
        ?.replace('\n', ' ')
        ?.replace('\r', ' ')
        ?.replace(URL_DIAGNOSTIC_PATTERN, "[redacted-url]")
        ?.replace(SECRET_DIAGNOSTIC_PATTERN) { match ->
            "${match.groupValues[1]}=[redacted]"
        }
        ?.take(120)
        ?.ifBlank { "-" }
        ?: "-"

    /** Identifies a media request as coming from the client the stream url was issued for. */
    private fun YouTubeClient.streamHeaders(): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        put("Accept", "*/*")
        put("Accept-Language", "en-US,en;q=0.9")
        when (clientName) {
            "WEB_REMIX" -> {
                put("Referer", REFERER_YOUTUBE_MUSIC)
                put("Origin", ORIGIN_YOUTUBE_MUSIC)
            }

            "WEB_CREATOR" -> {
                put("Referer", "https://studio.youtube.com/")
                put("Origin", "https://studio.youtube.com")
            }

            else -> {
                put("Referer", "https://www.youtube.com/")
                put("Origin", "https://www.youtube.com")
            }
        }
    }

    /**
     * Custom player response intended to use for playback.
     * Metadata like audioConfig and videoDetails are from [MAIN_CLIENT].
     * Format & stream can be from [MAIN_CLIENT] or [STREAM_CLIENTS].
     */
    suspend fun playerResponseForPlayback(
        videoId: String,
        playlistId: String? = null,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        clientStartIndex: Int = 0,
        rejectedClient: String? = null,
        requiredItag: Int? = null,
    ): Result<PlaybackData> {
        val generation = YouTube.artistCatalogContextGeneration.value
        return retryPlaybackResolution(1, clientStartIndex, createWebPreparation(videoId)) { index, preparation ->
            playerResponseForPlaybackAttempt(videoId, playlistId, audioQuality, connectivityManager, index,
                rejectedClient, requiredItag, preparation, expectedGeneration = generation)
        }
    }

    private fun createWebPreparation(videoId: String) = WebPlayerPreparation(
        timestampSource = { getSignatureTimestampOrNull(videoId) },
        tokenSource = { getWebClientPoTokenOrNull(videoId, it) },
    )

    internal class PlaybackResolutionTransport(
        val requestPlayer: suspend (String, String?, YouTubeClient, Int?, String?) -> Result<PlayerResponse>,
        val probe: suspend (String, Map<String, String>) -> StreamValidationResult,
    )

    private fun playbackTransport(generation: Long) = PlaybackResolutionTransport(
        { id, playlist, client, stamp, pot -> YouTube.player(id, playlist, client, stamp, pot, generation) },
        ::validateStatus,
    )

    private class PlaybackContextChanged : IOException("Playback context changed")

    private fun requireCurrentPlaybackContext(generation: Long) {
        if (YouTube.artistCatalogContextGeneration.value != generation) throw PlaybackContextChanged()
    }

    private suspend fun <T> optionalPlaybackPreparation(name: String, load: suspend () -> T?): T? =
        try {
            load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "stage=optional_preparation type=$name outcome=${failure.javaClass.simpleName}")
            null
        }

    internal suspend fun playerResponseForPlaybackAttempt(
        videoId: String,
        playlistId: String?,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        clientStartIndex: Int,
        rejectedClient: String?,
        requiredItag: Int?,
        preparation: WebPlayerPreparation,
        transport: PlaybackResolutionTransport? = null,
        expectedGeneration: Long = YouTube.artistCatalogContextGeneration.value,
    ): Result<PlaybackData> = runCatching {
        Log.d(TAG, "stage=stream_resolution event=requested")
        val source = transport ?: playbackTransport(expectedGeneration)
        requireCurrentPlaybackContext(expectedGeneration)
        val isLoggedIn = YouTube.cookie != null && !YouTube.dataSyncId.isNullOrBlank()
        val visitor = YouTube.visitorData
        Log.d(TAG, "stage=stream_context isLoggedIn: $isLoggedIn")

        val diagnostics = mutableListOf<StreamClientDiagnostic>()
        var resolvedStream: ResolvedStream? = null
        val orderedClients = streamClientsForAttempt(clientStartIndex, rejectedClient)

        for ((clientIndex, client) in orderedClients.withIndex()) {
            Log.d(TAG, "Trying stream client ${clientIndex + 1}/${orderedClients.size}: ${client.clientName}")

            if (client.loginRequired && !isLoggedIn) {
                diagnostics += StreamClientDiagnostic(
                    clientName = client.clientName,
                    status = "SKIPPED",
                    reason = "login context unavailable",
                    hasAudioFormat = false,
                    hasStreamUrl = false,
                    validationHttpCode = null,
                )
                continue
            }
            if (client.clientName == "WEB_REMIX" && hasRecentWebRemixFailure(videoId)) {
                Log.d(TAG, "skipping WEB_REMIX after a rejected stream")
                diagnostics += StreamClientDiagnostic(
                    clientName = client.clientName,
                    status = "SKIPPED",
                    reason = "recent stream rejection",
                    hasAudioFormat = false,
                    hasStreamUrl = false,
                    validationHttpCode = null,
                )
                continue
            }

            requireCurrentPlaybackContext(expectedGeneration)
            // Existing preparation is single-use per video and resolution; its WebView owner
            // already bounds/cancels work (AsterTune reference 379205178a374b267d5ae5af0bb43e2c9dffbe2d).
            val signatureTimestamp = if (client.useSignatureTimestamp) {
                optionalPlaybackPreparation("timestamp") { preparation.signatureTimestamp() }
            } else null
            val webToken = if (client.useWebPoTokens && visitor != null) {
                optionalPlaybackPreparation("web_token") { preparation.poToken(visitor) }.forVisitor(visitor)
            } else null
            requireCurrentPlaybackContext(expectedGeneration)
            val playerResult = playerResponseWithinBudget(client.clientName) {
                source.requestPlayer(videoId, playlistId, client, signatureTimestamp, webToken?.playerRequestPoToken)
            }
            currentCoroutineContext().ensureActive()
            requireCurrentPlaybackContext(expectedGeneration)
            playerResult.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            val streamPlayerResponse = playerResult.getOrNull()
            if (streamPlayerResponse == null) {
                val errorType = playerResult.exceptionOrNull()?.javaClass?.simpleName ?: "unknown error"
                Log.w(TAG, "[${client.clientName}] player request failed: $errorType")
                diagnostics += StreamClientDiagnostic(
                    clientName = client.clientName,
                    status = "REQUEST_ERROR",
                    reason = errorType,
                    hasAudioFormat = false,
                    hasStreamUrl = false,
                    validationHttpCode = null,
                )
                continue
            }

            Log.d(TAG, "stream client: ${client.clientName}, " +
                    "playabilityStatus: ${streamPlayerResponse.playabilityStatus.let {
                        it.status + (it.reason?.let { " - ${sanitizeDiagnostic(it)}" } ?: "")
                    }}")

            val playabilityStatus = streamPlayerResponse.playabilityStatus
            if (playabilityStatus.status != "OK") {
                diagnostics += StreamClientDiagnostic(
                    clientName = client.clientName,
                    status = playabilityStatus.status,
                    reason = playabilityStatus.reason,
                    hasAudioFormat = false,
                    hasStreamUrl = false,
                    validationHttpCode = null,
                )
                continue
            }

            if (streamPlayerResponse.videoDetails?.videoId?.let { it != videoId } == true) {
                diagnostics += StreamClientDiagnostic(
                    client.clientName, "IDENTITY_MISMATCH", "provider returned a different recording",
                    hasAudioFormat = false, hasStreamUrl = false, validationHttpCode = null,
                )
                continue
            }

            val available = findFormats(streamPlayerResponse, audioQuality, connectivityManager)
            val formats = formatsForPinnedItag(available, requiredItag)
            val providerExpiry = streamPlayerResponse.streamingData?.expiresInSeconds
            val responseAt = System.nanoTime()
            if (formats.isEmpty() || (providerExpiry != null && providerExpiry <= 0)) {
                diagnostics += StreamClientDiagnostic(
                    clientName = client.clientName,
                    status = playabilityStatus.status,
                    reason = when {
                        available.isEmpty() -> "no audio format"
                        formats.isEmpty() -> "pinned representation unavailable"
                        else -> "expired stream"
                    },
                    hasAudioFormat = available.isNotEmpty(),
                    hasStreamUrl = false,
                    validationHttpCode = null,
                )
                continue
            }

            val streamHeaders = client.streamHeaders()
            var builtAnyUrl = false
            var lastValidation: StreamValidationResult? = null
            for (format in formats) {
                currentCoroutineContext().ensureActive()
                requireCurrentPlaybackContext(expectedGeneration)
                var streamUrl = findUrlOrNull(format, videoId) ?: continue
                val parsed = streamUrl.toHttpUrlOrNull() ?: continue
                if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) continue
                fun lifetime(): Int? = validatedStreamLifetime(providerExpiry, parsed,
                    System.currentTimeMillis() / 1000L, (System.nanoTime() - responseAt) / 1_000_000_000L)
                if (lifetime() == null) continue
                builtAnyUrl = true
                val webStreamingPot = webToken?.streamingDataPoToken
                if (webStreamingPot != null && parsed.encodedQuery != null) {
                    streamUrl += "&pot=$webStreamingPot"
                }
                requireCurrentPlaybackContext(expectedGeneration)
                val validation = source.probe(streamUrl, streamHeaders)
                currentCoroutineContext().ensureActive()
                requireCurrentPlaybackContext(expectedGeneration)
                lastValidation = validation
                val lifetime = lifetime()
                if (validation.isSuccessful && lifetime != null) {
                    resolvedStream = ResolvedStream(
                        playerResponse = streamPlayerResponse,
                        format = format,
                        url = streamUrl,
                        expiresInSeconds = lifetime,
                        clientName = client.clientName,
                        headers = streamHeaders,
                    )
                    break
                }
            }

            diagnostics += StreamClientDiagnostic(
                clientName = client.clientName,
                status = playabilityStatus.status,
                reason = when {
                    !builtAnyUrl -> "stream URL unavailable"
                    resolvedStream == null -> "stream validation failed"
                    else -> playabilityStatus.reason
                },
                hasAudioFormat = true,
                hasStreamUrl = builtAnyUrl,
                validationHttpCode = lastValidation?.httpCode,
                validationError = lastValidation?.errorType,
            )
            if (resolvedStream != null) break
        }

        val selected = resolvedStream ?: run {
            Log.e(TAG, "no validated stream: ${diagnosticsSummary(diagnostics)}")
            throw streamResolutionFailure(diagnostics)
        }
        requireCurrentPlaybackContext(expectedGeneration)
        val metadataResponse = selected.playerResponse
        val exactDetails = metadataResponse.videoDetails?.takeIf { it.videoId == videoId }
        Log.i(TAG, "resolved ${selected.clientName} itag=${selected.format.itag}")

        PlaybackData(
            audioConfig = metadataResponse.playerConfig?.audioConfig,
            videoDetails = exactDetails,
            playbackTracking = metadataResponse.playbackTracking.takeIf { exactDetails != null },
            format = selected.format,
            streamUrl = selected.url,
            streamExpiresInSeconds = selected.expiresInSeconds,
            streamClient = selected.clientName,
            streamHeaders = selected.headers,
        )
    }.onFailure { if (it is CancellationException) throw it }

    /**
     * A missing JSON expiry must not drop an otherwise usable response. Accept only a positive
     * provider lifetime or a single valid absolute expiry from the original HTTPS URL.
     * When both exist take the stricter lifetime; never invent a fallback TTL or rewrite the URL.
     */
    internal fun validatedStreamLifetime(
        advertisedSeconds: Int?,
        url: okhttp3.HttpUrl,
        nowEpochSeconds: Long,
        responseAgeSeconds: Long = 0,
    ): Int? {
        val advertised = advertisedSeconds?.toLong()?.minus(responseAgeSeconds.coerceAtLeast(0))
        if (advertised != null && advertised <= 0) return null
        val expiries = url.queryParameterValues("expire")
        val fromUrl = if (expiries.isEmpty()) null else {
            val expiry = expiries.singleOrNull()?.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
                ?.toLongOrNull() ?: return null
            if (nowEpochSeconds <= 0 || expiry <= nowEpochSeconds) return null
            expiry - nowEpochSeconds
        }
        return listOfNotNull(advertised, fromUrl).minOrNull()?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
    }

    internal suspend fun <T> playerResponseWithinBudget(
        clientName: String,
        budgetMs: Long = PLAYER_RESPONSE_BUDGET_MS,
        request: suspend () -> Result<T>,
    ): Result<T> {
        require(budgetMs > 0)
        val start = System.nanoTime()
        val result = withTimeoutOrNull(budgetMs) {
            request().also { currentCoroutineContext().ensureActive() }
        } ?: Result.failure(SocketTimeoutException("Player response timed out"))
        Log.i(TAG, "stage=player_response client=$clientName elapsedMs=${(System.nanoTime() - start) / 1_000_000} " +
            "outcome=${result.fold({ "received" }, { it.javaClass.simpleName })}")
        return result
    }

    /**
     * Retries transient player-resolution failures a few times. YouTube can briefly answer
     * "Video unavailable" for a valid track; downloads should not become permanently failed
     * because of one such response.
     */
    suspend fun playerResponseForPlaybackWithRetry(
        videoId: String,
        playlistId: String? = null,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        attempts: Int = 3,
        rejectedClient: String? = null,
        requiredItag: Int? = null,
    ): Result<PlaybackData> {
        require(attempts > 0) { "attempts must be positive" }
        val startIndex = STREAM_CLIENTS.indexOfFirst { it.clientName == rejectedClient } + 1
        val generation = YouTube.artistCatalogContextGeneration.value
        return retryPlaybackResolution(attempts, startIndex, createWebPreparation(videoId)) { clientIndex, preparation ->
            playerResponseForPlaybackAttempt(
                videoId, playlistId, audioQuality, connectivityManager, clientIndex,
                rejectedClient, requiredItag, preparation, expectedGeneration = generation,
            )
        }
    }

    internal suspend fun retryPlaybackResolution(
        attempts: Int,
        startIndex: Int,
        preparation: WebPlayerPreparation,
        timeoutMillis: Long = 90_000,
        resolve: suspend (Int, WebPlayerPreparation) -> Result<PlaybackData>,
    ): Result<PlaybackData> {
        require(attempts > 0) { "attempts must be positive" }
        require(timeoutMillis > 0) { "timeoutMillis must be positive" }
        currentCoroutineContext().ensureActive()
        val resolutionStartedAt = System.nanoTime()
        var outcome = "failed"
        Log.i(TAG, "stage=stream_resolution event=started session=${preparation.diagnosticId} " +
            "attemptLimit=$attempts budgetMs=$timeoutMillis")
        return try {
            val resolved = withTimeout(timeoutMillis) {
                var result: Result<PlaybackData>? = null
                for (attempt in 1..attempts) {
                    currentCoroutineContext().ensureActive()
                    if (attempt > 1) {
                        kotlinx.coroutines.delay(250L * (attempt - 1))
                    }
                    val startedAt = System.nanoTime()
                    Log.i(TAG, "stage=stream_resolution event=attempt_started session=${preparation.diagnosticId} " +
                        "attempt=$attempt/$attempts")
                    result = resolve(startIndex + attempt - 1, preparation)
                    currentCoroutineContext().ensureActive()
                    result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                    Log.i(
                        TAG,
                        "stage=stream_resolution event=attempt_finished session=${preparation.diagnosticId} " +
                            "success=${result.isSuccess} attempt=$attempt/$attempts " +
                            "elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000}"
                    )
                    if (result.isSuccess || result.exceptionOrNull() is PlaybackContextChanged ||
                        (result.exceptionOrNull() as? PlaybackException)?.errorCode == ACCESS_RESTRICTED) {
                        // An explicit restriction agreed by all attempted clients is not a transient URL failure.
                        return@withTimeout result
                    }
                }
                checkNotNull(result)
            }
            outcome = if (resolved.isSuccess) "success" else "failed"
            resolved
        } catch (timeout: TimeoutCancellationException) {
            outcome = "cancelled"
            currentCoroutineContext().ensureActive()
            outcome = "timed_out"
            Result.failure(java.net.SocketTimeoutException("Stream resolution timed out").apply { initCause(timeout) })
        } catch (cancelled: CancellationException) {
            outcome = "cancelled"
            throw cancelled
        } finally {
            Log.i(TAG, "stage=stream_resolution event=finished session=${preparation.diagnosticId} " +
                "outcome=$outcome elapsedMs=${(System.nanoTime() - resolutionStartedAt) / 1_000_000}")
        }
    }

    internal fun streamClientsForAttempt(startIndex: Int, rejectedClient: String?): List<YouTubeClient> {
        val normalizedStartIndex = Math.floorMod(startIndex, STREAM_CLIENTS.size)
        return STREAM_CLIENTS.indices.map { offset ->
            STREAM_CLIENTS[(normalizedStartIndex + offset) % STREAM_CLIENTS.size]
        }.filterNot { it.clientName == rejectedClient }
    }

    /**
     * Fetches a WEB_REMIX player response for non-streaming data, including
     * video metadata and playback tracking.
     *
     * Streaming URLs from this response are not guaranteed to be playable.
     */
    suspend fun playerResponseForMetadata(
        videoId: String,
        playlistId: String? = null,
    ): Result<PlayerResponse> {
        // WEB_REMIX provides the playback tracking URL required for history registration.
        // Include the web player integrity fields because omitting the player PoToken may
        // cause the request to return UNPLAYABLE.
        val signatureTimestamp = getSignatureTimestampOrNull(videoId)
        val webPoToken = getWebClientPoTokenOrNull(videoId, YouTube.visitorData)
        return YouTube.player(videoId, playlistId, WEB_REMIX, signatureTimestamp,
            webPoToken.forVisitor(YouTube.visitorData)?.playerRequestPoToken)
    }

    private fun findFormats(
        playerResponse: PlayerResponse,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
    ): List<PlayerResponse.StreamingData.Format> =
        playerResponse.streamingData?.adaptiveFormats
            ?.filter { it.isAudio }
            ?.sortedByDescending {
                it.bitrate * when (audioQuality) {
                    AudioQuality.AUTO -> if (connectivityManager.isActiveNetworkMetered) -1 else 1
                    AudioQuality.HIGH -> 1
                    AudioQuality.LOW -> -1
                } + (if (it.mimeType.startsWith("audio/webm")) 10240 else 0) // prefer opus stream
            }
            .orEmpty()

    internal fun formatsForPinnedItag(
        formats: List<PlayerResponse.StreamingData.Format>,
        requiredItag: Int?,
    ): List<PlayerResponse.StreamingData.Format> =
        if (requiredItag == null) formats else formats.filter { it.itag == requiredItag }

    internal const val ACCESS_RESTRICTED = 1_000_002

    internal fun streamResolutionFailure(diagnostics: List<StreamClientDiagnostic>): PlaybackException {
        // A client we never contacted cannot establish a login/network requirement. Mixed
        // responses must not label a transient failure as a restriction on this recording.
        val attempted = diagnostics.filterNot { it.status == "SKIPPED" }
        val transport = attempted.map {
            if (it.status == "REQUEST_ERROR") it.reason else it.validationError
        }
        val timeouts = setOf("SocketTimeoutException", "HttpRequestTimeoutException", "ConnectTimeoutException")
        val connectionErrors = setOf("UnknownHostException", "ConnectException", "NoRouteToHostException", "SocketException")
        val code = when {
            attempted.isEmpty() -> PlaybackException.ERROR_CODE_REMOTE_ERROR
            transport.all { it in timeouts || it in connectionErrors } && transport.any { it in timeouts } ->
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            transport.all { it in connectionErrors } -> PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            attempted.all { it.status == "LOGIN_REQUIRED" || it.status == "AGE_CHECK_REQUIRED" ||
                it.status == "CONTENT_CHECK_REQUIRED" } -> ACCESS_RESTRICTED
            else -> PlaybackException.ERROR_CODE_REMOTE_ERROR
        }
        val description = "No validated stream: ${diagnosticsSummary(diagnostics)}"
        return if (code == PlaybackException.ERROR_CODE_REMOTE_ERROR) NoConfirmedAudioStream(description)
            else PlaybackException(description, null, code)
    }

    private val firstByteRange = Regex("bytes 0-0/(?:[1-9][0-9]*|\\*)", RegexOption.IGNORE_CASE)

    /** Validate the same ranged GET, not a second request. A 2xx page or an empty body
     * must not be cached as playable. A server ignoring Range may return a full 200. */
    internal fun validateProbe(response: okhttp3.Response): StreamValidationResult {
        val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val reason = when {
            response.code != 200 && response.code != 206 -> "unexpected status"
            type.startsWith("text/") || type == "application/json" || type.endsWith("+json") ||
                type == "application/xml" || type.endsWith("+xml") -> "non-media response"
            response.code == 206 && !firstByteRange.matches(response.header("Content-Range").orEmpty().trim()) ->
                "invalid first-byte range"
            response.body?.source()?.request(1) != true -> "empty response"
            else -> null
        }
        return StreamValidationResult(response.code, reason)
    }

    /**
     * Checks if the stream url returns a successful status.
     * If this returns true the url is likely to work.
     * If this returns false the url might cause an error during playback.
     */
    private suspend fun validateStatus(url: String, headers: Map<String, String>): StreamValidationResult {
        currentCoroutineContext().ensureActive()
        val startedAt = System.nanoTime()
        try {
            // googlevideo often rejects HEAD with 403 even when the stream plays; validate with a
            // tiny ranged GET instead, which is how the player actually fetches the media.
            val requestBuilder = okhttp3.Request.Builder()
                .header("Range", "bytes=0-0")
                .url(url)
            headers.forEach { (name, value) -> requestBuilder.header(name, value) }
            return httpClient.newCall(requestBuilder.build()).awaitResponse { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "stream validation failed: HTTP ${response.code}")
                }
                Log.d(TAG, "stage=stream_validation elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000} http=${response.code}")
                validateProbe(response)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "stream validation failed: ${e.javaClass.simpleName}")
            return StreamValidationResult(errorType = e.javaClass.simpleName)
        }
    }

    // Reports exceptions; returns null on failure.
    private suspend fun getSignatureTimestampOrNull(
        videoId: String
    ): Int? {
        currentCoroutineContext().ensureActive()
        val startedAt = System.nanoTime()
        val result = NewPipeUtils.getSignatureTimestamp(videoId)
        currentCoroutineContext().ensureActive()
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        result.getOrNull()?.let {
            Log.d(TAG, "stage=signature_timestamp source=extractor elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000}")
            return it
        }
        val fallback = PlayerJsFetcher.getSignatureTimestamp(videoId)
        Log.d(TAG, "stage=signature_timestamp source=observed_player success=${fallback != null} " +
            "elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000}")
        return fallback
    }

    /**
     * Resolves the playable stream URL for the given audio [format].
     *
     * @param videoId the id of the video [format] belongs to
     * @return the stream URL, or null if it could not be resolved; any error is reported, not thrown
     */
    internal suspend fun findUrlOrNull(
        format: PlayerResponse.StreamingData.Format,
        videoId: String,
        newPipe: suspend (PlayerResponse.StreamingData.Format, String) -> Result<String> = { source, id -> NewPipeUtils.getStreamUrl(source, id) },
        signatureFallback: suspend (String, String) -> String? = SignatureCipherManager::deobfuscateStreamUrl,
        directFallback: suspend (String, String) -> String? = SignatureCipherManager::transformDirectStreamUrl,
    ): String? {
        currentCoroutineContext().ensureActive()
        val directUrl = format.url
        val signatureCipher = format.signatureCipher
        val originalUrl = directUrl ?: signatureCipher?.let {
            Uri.parse("https://cipher.invalid/?$it").getQueryParameter("url")
        }
        directUrl?.let { if (!SignatureCipherManager.hasNParam(it)) return it }
        val startedAt = System.nanoTime()
        val npResult = newPipe(format, videoId)
        currentCoroutineContext().ensureActive()
        npResult.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        npResult.getOrNull()?.let {
            if (SignatureCipherManager.hasValidNTransform(originalUrl, it)) {
                Log.d(TAG, "stage=stream_cipher source=extractor elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000}")
                return it
            }
        }

        // fallback for cipher formats: deobfuscate in a WebView (see SignatureCipherManager)
        val url = when {
            directUrl != null -> directFallback(directUrl, videoId)
            signatureCipher != null -> signatureFallback(signatureCipher, videoId)
            else -> null
        }
        Log.d(TAG, "stage=stream_cipher source=webview success=${url != null} " +
            "elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000}")
        return url
    }

    // Reports exceptions; returns null on failure.
    private suspend fun getWebClientPoTokenOrNull(videoId: String, visitorData: String?): PoTokenResult? {
        if (visitorData == null) {
            Log.d(TAG, "visitorData is null")
            return null
        }
        try {
            return poTokenGenerator.getWebClientPoToken(videoId, visitorData)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Web preparation failed: ${e.javaClass.simpleName}")
        }
        return null
    }
}
