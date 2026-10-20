/*
 * Copyright (C) 2026 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils.cipher

import android.net.Uri
import android.util.Log
import com.dd3boh.outertune.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable

/**
 * Deobfuscates a `signatureCipher` stream URL by running the player's own signature function in a
 * WebView loaded with the full player.js (see [CipherWebView]). Used as a fallback when NewPipe
 * cannot deobfuscate the signature for the current player.
 *
 * Both the signature and the `n` throttling parameter are handled.
 */
object SignatureCipherManager {

    internal sealed interface NTransformOutcome {
        data object Absent : NTransformOutcome
        data class Transformed(val url: String) : NTransformOutcome
        data object Failed : NTransformOutcome
    }

    private const val TAG = "SignatureCipherManager"
    private val nParamRegex = Regex("[?&]n=([^&#]*)")

    private val mutex = Mutex()
    private var webView: CipherWebView? = null
    private var webViewHash: String? = null

    /**
     * Parses [signatureCipher] (its s / sp / url fields) and deobfuscates the signature for the
     * current player.
     *
     * @param videoId the video the cipher belongs to
     * @return the full stream URL with the signature appended, or null on failure
     */
    suspend fun deobfuscateStreamUrl(signatureCipher: String, videoId: String): String? = mutex.withLock {
        currentCoroutineContext().ensureActive()
        val params = parseQuery(signatureCipher)
        val obfuscatedSig = params["s"]
        val sigParam = params["sp"] ?: "signature"
        val baseUrl = params["url"]
        if (obfuscatedSig == null || baseUrl == null) {
            Log.e(TAG, "stage=cipher_parse signaturePresent=${obfuscatedSig != null} urlPresent=${baseUrl != null}")
            return@withLock null
        }

        resolveStreamUrl(baseUrl, obfuscatedSig, sigParam, videoId)
    }

    /** Direct URLs can still carry n and need the same player transform as cipher URLs. */
    suspend fun transformDirectStreamUrl(url: String, videoId: String): String? {
        currentCoroutineContext().ensureActive()
        if (!hasNParam(url)) return url
        return mutex.withLock { resolveStreamUrl(url, null, "signature", videoId) }
    }

    internal suspend fun resolveStreamUrl(
        baseUrl: String,
        obfuscatedSig: String?,
        sigParam: String,
        videoId: String,
        fetchPlayer: suspend (String, Boolean) -> PlayerJsFetcher.PlayerJs? = PlayerJsFetcher::getPlayerJs,
        configForHash: (String) -> PlayerCipherConfig? = PlayerCipherConfigStore::get,
        getCipher: suspend (PlayerJsFetcher.PlayerJs, PlayerCipherConfig) -> CipherFunctions = { player, config ->
            getOrCreateWebView(player.hash, player.code, config)
        },
        reset: suspend () -> Unit = { PlayerJsFetcher.invalidate(); closeWebView() },
        retire: suspend () -> Unit = { closeWebView() },
    ): String? {
        for (attempt in 0..1) {
            currentCoroutineContext().ensureActive()
            val forceRefresh = attempt > 0
            val player = fetchPlayer(videoId, forceRefresh) ?: run {
                Log.e(TAG, "stage=cipher_player outcome=unavailable")
                return null
            }
            currentCoroutineContext().ensureActive()
            val config = configForHash(player.hash)
            if (config == null) {
                if (attempt == 0 && player.fromCache) {
                    Log.w(TAG, "stage=cipher_config outcome=unknown_cached_player playerHash=${player.hash} refresh=true")
                    reset()
                    continue
                }
                Log.w(TAG, "stage=cipher_config outcome=unknown_player playerHash=${player.hash}")
                return null
            }
            val startedAt = System.nanoTime()
            val finalUrl = try {
                val cipher = getCipher(player, config)
                val deobfuscatedSig = obfuscatedSig?.let { cipher.deobfuscateSignature(it) }
                if (deobfuscatedSig != null && deobfuscatedSig.isBlank()) {
                    throw CipherException("empty signature result")
                }
                val urlWithN = transformNParam(baseUrl, videoId, cipher::transformNParam)
                    ?: throw CipherException("n transform failed")
                if (deobfuscatedSig == null) urlWithN else {
                    val separator = if ("?" in urlWithN) "&" else "?"
                    "$urlWithN$separator${Uri.encode(sigParam)}=${Uri.encode(deobfuscatedSig)}"
                }
            } catch (e: CancellationException) {
                // A cancelled window must not deliver a late callback to the next resolution.
                withContext(NonCancellable) { closeWebView() }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "stage=cipher outcome=failed refresh=$forceRefresh error=${e.javaClass.simpleName}")
                null
            }
            Log.d(TAG, "stage=cipher elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000} " +
                "success=${finalUrl != null} refresh=$forceRefresh signatureRequired=${obfuscatedSig != null}")
            if (finalUrl != null) {
                return finalUrl
            }
            // Retire failed windows even after the final attempt; keep the freshly fetched JS.
            withContext(NonCancellable) {
                if (attempt == 0) reset() else retire()
            }
            currentCoroutineContext().ensureActive()
            if (attempt > 0) break
        }
        return null
    }

    /**
     * Transforms the `n` throttling parameter in [url] using the player's n-transform.
     *
     * @return [url] if n is absent, the transformed URL on success, or null on failure.
     */
    internal suspend fun transformNParam(
        url: String,
        videoId: String,
        transform: suspend (String) -> String,
    ): String? = when (val outcome = transformNParamOutcome(url, transform)) {
        NTransformOutcome.Absent -> url
        is NTransformOutcome.Transformed -> outcome.url
        NTransformOutcome.Failed -> null
    }

    private suspend fun transformNParamOutcome(
        url: String,
        transform: suspend (String) -> String,
    ): NTransformOutcome {
        currentCoroutineContext().ensureActive()
        val match = nParamRegex.find(url) ?: return NTransformOutcome.Absent
        val encoded = match.groupValues[1]
        val original = Uri.decode(encoded)
        if (original.isEmpty() || nParamRegex.findAll(url).count() != 1) return NTransformOutcome.Failed
        return try {
            val transformed = transform(original)
            if (!isValidNTransform(original, transformed)) {
                Log.w(TAG, "stage=n_transform outcome=failed")
                NTransformOutcome.Failed
            } else {
                val leadChar = url[match.range.first]
                val prefix = url.substring(0, match.range.first)
                val suffix = url.substring(match.range.last + 1)
                Log.d(TAG, "stage=n_transform outcome=transformed")
                NTransformOutcome.Transformed("$prefix${leadChar}n=${Uri.encode(transformed)}$suffix")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "stage=n_transform outcome=failed error=${e.javaClass.simpleName}")
            NTransformOutcome.Failed
        }
    }

    internal fun hasNParam(url: String): Boolean = nParamRegex.containsMatchIn(url)

    internal fun hasValidNTransform(originalUrl: String?, transformedUrl: String): Boolean {
        val source = originalUrl ?: return true
        val originalMatch = nParamRegex.find(source) ?: return true
        if (nParamRegex.findAll(source).count() != 1 || nParamRegex.findAll(transformedUrl).count() != 1) return false
        val transformedMatch = nParamRegex.find(transformedUrl) ?: return false
        return isValidNTransform(Uri.decode(originalMatch.groupValues[1]), Uri.decode(transformedMatch.groupValues[1]))
    }

    private fun isValidNTransform(original: String, transformed: String): Boolean =
        original.isNotEmpty() && transformed.isNotEmpty() && transformed != original &&
            !transformed.startsWith("enhanced_except_")

    private suspend fun getOrCreateWebView(
        playerHash: String,
        playerJs: String,
        config: PlayerCipherConfig,
    ): CipherWebView {
        webView?.let { existing ->
            if (webViewHash == playerHash) return existing
            closeWebView()
        }
        val created = CipherWebView.create(App.instance, playerJs, config)
        webView = created
        webViewHash = playerHash
        return created
    }

    private suspend fun closeWebView() {
        webView?.let { existing -> withContext(Dispatchers.Main) { existing.close() } }
        webView = null
        webViewHash = null
    }

    private fun parseQuery(query: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (pair in query.split("&")) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = Uri.decode(pair.substring(0, idx))
                result[key] = Uri.decode(pair.substring(idx + 1))
            }
        }
        return result
    }
}
