/*
 * Copyright (C) 2026 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils

import android.util.Log
import com.dd3boh.outertune.utils.potoken.PoTokenResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/** Optional web integrity preparation owned by one playback resolution and its retries. */
internal class WebPlayerPreparation(
    private val timestampSource: suspend () -> Int?,
    private val tokenSource: suspend (String?) -> PoTokenResult?,
    private val stageBudgetMillis: Long = 10_000L,
) {
    init { require(stageBudgetMillis > 0) }
    val diagnosticId: Long = nextDiagnosticId.incrementAndGet()
    private val mutex = Mutex()
    private var timestampPrepared = false
    private var timestamp: Int? = null
    private var tokenPrepared = false
    private var tokenVisitorData: String? = null
    private var token: PoTokenResult? = null

    suspend fun signatureTimestamp(): Int? = mutex.withLock {
        currentCoroutineContext().ensureActive()
        if (!timestampPrepared) {
            val result = prepare("prepare_timestamp", timestampSource)
            timestamp = result
            timestampPrepared = true
        }
        timestamp
    }

    suspend fun poToken(visitorData: String?): PoTokenResult? = mutex.withLock {
        currentCoroutineContext().ensureActive()
        if (!tokenPrepared) {
            token = prepare("prepare_po_token") {
                tokenSource(visitorData)?.takeIf { it.visitorData == visitorData }
            }
            tokenVisitorData = visitorData
            tokenPrepared = true
        }
        // A visitor change invalidates presentation, without minting repeatedly in this resolution.
        token.takeIf { tokenVisitorData == visitorData }
    }

    suspend fun poToken(currentVisitorData: () -> String?): PoTokenResult? =
        poToken(currentVisitorData()).forVisitor(currentVisitorData())

    private class Prepared<T>(val result: Result<T?>)

    private suspend fun <T> prepare(stage: String, source: suspend () -> T?): T? {
        val startedAt = System.nanoTime()
        var outcome = "failed"
        Log.i("WebPlayerPreparation", "stage=$stage event=started session=$diagnosticId")
        try {
            val result = withTimeoutOrNull(stageBudgetMillis) {
                Prepared(runCatching { source() }.onFailure { if (it is CancellationException) throw it })
            }
            currentCoroutineContext().ensureActive()
            val value = result?.result?.getOrThrow()
            outcome = when {
                result == null -> "timed_out"
                value == null -> "unavailable"
                else -> "available"
            }
            return value
        } catch (cancelled: CancellationException) {
            outcome = "cancelled"
            throw cancelled
        } finally {
            Log.i("WebPlayerPreparation", "stage=$stage event=finished session=$diagnosticId " +
                "outcome=$outcome elapsedMs=${(System.nanoTime() - startedAt) / 1_000_000}")
        }
    }

    private companion object {
        val nextDiagnosticId = AtomicLong()
    }
}

internal fun PoTokenResult?.forVisitor(visitorData: String?): PoTokenResult? =
    this?.takeIf { it.visitorData == visitorData }
