/*
 * Copyright (C) 2026 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils.cipher

import android.util.Log
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.YouTubeClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Fetches YouTube's base player.js and its 8-hex hash.
 *
 * The hash is read from an embed page, and the base.js URL is built as the `player_ias` / `en_US`
 * variant that the bundled cipher configs match. Other variants (such as the embed page's own
 * `player_embed` jsUrl) do not work with those configs, so the path is fixed rather than read from
 * `jsUrl`. The player.js is the same across videos for a given rollout, so the last fetched (hash,
 * code) pair is cached and reused; call [invalidate] to drop the cache when the player may have
 * rotated.
 */
object PlayerJsFetcher {

    private const val TAG = "PlayerJsFetcher"

    private val client = OkHttpClient.Builder()
        .proxy(YouTube.proxy)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val mutex = Mutex()

    @Volatile
    private var cached: Pair<String, String>? = null // hash to playerJs

    private val hashRegex = Regex("""/s/player/([0-9a-fA-F]{8})/""")

    internal data class PlayerJs(val hash: String, val code: String, val fromCache: Boolean)

    /**
     * Returns the player.js for the current web player, fetching it if not cached.
     *
     * @param videoId only used to load an embed page the current player hash is read from
     * @param forceRefresh fetch again even if a value is cached
     * @return the player.js (and whether it came from the cache), or null if it could not be fetched
     */
    internal suspend fun getPlayerJs(videoId: String, forceRefresh: Boolean = false): PlayerJs? =
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            if (!forceRefresh) {
                cached?.let { return PlayerJs(it.first, it.second, fromCache = true) }
            }
            val result = runCatching { fetch(videoId) }.getOrElse {
                if (it is CancellationException) throw it
                Log.e(TAG, "stage=player_js outcome=failed error=${it.javaClass.simpleName}")
                null
            }
            if (result != null) {
                cached = result
            }
            result?.let { PlayerJs(it.first, it.second, fromCache = false) }
        }

    fun invalidate() {
        cached = null
    }

    /** A fallback timestamp belongs only to the player observed for this request/cache entry. */
    internal suspend fun getSignatureTimestamp(
        videoId: String,
        fetchPlayer: suspend (String) -> PlayerJs? = { getPlayerJs(it) },
        configForHash: (String) -> PlayerCipherConfig? = PlayerCipherConfigStore::get,
    ): Int? {
        currentCoroutineContext().ensureActive()
        val player = fetchPlayer(videoId) ?: return null
        currentCoroutineContext().ensureActive()
        return configForHash(player.hash)?.signatureTimestamp
    }

    private suspend fun fetch(videoId: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        val hash = fetchPlayerHash(videoId) ?: run {
            Log.e(TAG, "stage=player_hash outcome=unavailable")
            return@withContext null
        }
        val url = "https://www.youtube.com/s/player/$hash/player_ias.vflset/en_US/base.js"
        currentCoroutineContext().ensureActive()
        val startedAt = System.nanoTime()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", YouTubeClient.USER_AGENT_WEB)
            .build()
        client.newCall(request).awaitResponse { response ->
            if (!response.isSuccessful) {
                Log.e(TAG, "player.js fetch failed: HTTP ${response.code}")
                return@awaitResponse null
            }
            val code = response.body?.string() ?: return@awaitResponse null
            Log.d(TAG, "stage=player_js outcome=fetched elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000}")
            hash to code
        }
    }

    private suspend fun fetchPlayerHash(videoId: String): String? {
        currentCoroutineContext().ensureActive()
        val startedAt = System.nanoTime()
        val request = Request.Builder()
            .url("https://www.youtube.com/embed/$videoId")
            .header("User-Agent", YouTubeClient.USER_AGENT_WEB)
            .build()
        return client.newCall(request).awaitResponse { response ->
            if (!response.isSuccessful) {
                Log.e(TAG, "embed page fetch failed: HTTP ${response.code}")
                return@awaitResponse null
            }
            val body = response.body?.string() ?: return@awaitResponse null
            val hash = hashRegex.find(body)?.groupValues?.get(1)
            Log.d(TAG, "stage=player_hash elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000} success=${hash != null}")
            hash
        }
    }
}

/** Owns the call and response until the callback completes; cancellation aborts body reads too. */
internal suspend fun <T> Call.awaitResponse(consume: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        if (!continuation.isActive) return@suspendCancellableCoroutine
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val value = response.use {
                        if (!continuation.isActive) return
                        consume(it)
                    }
                    if (continuation.isActive) continuation.resume(value)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }
