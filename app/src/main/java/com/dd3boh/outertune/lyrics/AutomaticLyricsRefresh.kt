package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class AutomaticLyricsRefresh(
    parallelism: Int = 2,
    private val capacity: Int = 128,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    enum class Outcome { FOUND, NOT_FOUND, FAILED, SKIPPED, GUARDED }

    private data class Resolution(val result: RemoteLyricsResult?, val outcome: Outcome)

    data class Key(
        val mediaId: String,
        val title: String,
        val artists: String,
        val duration: Int,
        val providerSignature: String,
        val albumTitle: String? = null,
        val isLocal: Boolean = false,
        val localPath: String? = null,
    )

    private data class Attempt(
        val completedAt: Long? = null,
        val cooldown: Long = 0,
        val outcome: CompletableDeferred<Resolution> = CompletableDeferred(),
    )

    private val permits = Semaphore(parallelism)
    private val attempts = LinkedHashMap<Key, Attempt>()

    init {
        require(capacity > 0)
    }

    suspend fun run(
        key: Key,
        awaitExisting: Boolean = false,
        retainGuarded: Boolean = true,
        fetch: suspend () -> RemoteLyricsResult?,
    ): RemoteLyricsResult? = execute(key, awaitExisting, retainGuarded, fetch).result

    suspend fun summarize(
        key: Key,
        retainGuarded: Boolean = true,
        fetch: suspend () -> RemoteLyricsResult?,
    ): Outcome = execute(key, awaitExisting = true, retainGuarded = retainGuarded, fetch = fetch).outcome

    private suspend fun execute(
        key: Key,
        awaitExisting: Boolean,
        retainGuarded: Boolean,
        fetch: suspend () -> RemoteLyricsResult?,
    ): Resolution {
        val attempt = Attempt()
        var existing: Attempt? = null
        val admitted = synchronized(attempts) {
            val previous = attempts[key]
            existing = previous
            val now = clock()
            if (previous != null && (previous.completedAt == null ||
                    now >= previous.completedAt && now - previous.completedAt < previous.cooldown)) {
                false
            } else {
                if (key !in attempts && attempts.size >= capacity) {
                    attempts.entries.firstOrNull { it.value.completedAt != null }?.key?.let(attempts::remove)
                }
                if (key !in attempts && attempts.size >= capacity) false else {
                    attempts.remove(key)
                    attempts[key] = attempt
                    true
                }
            }
        }
        if (!admitted) {
            if (!awaitExisting) return Resolution(null, Outcome.GUARDED)
            val previous = existing ?: return Resolution(RemoteLyricsResult.Indeterminate, Outcome.FAILED)
            return previous.outcome.await()
        }
        var completed = false
        var cooldown = PREFERRED_FAILURE_RETRY_MS
        var result: RemoteLyricsResult? = RemoteLyricsResult.Indeterminate
        try {
            result = permits.withPermit { fetch() }
            cooldown = when (result) {
                is RemoteLyricsResult.Found -> when (result.preferredFailure) {
                    LyricsFailureKind.RATE_LIMIT -> 60L * 60 * 1000
                    null -> 30_000L
                    else -> PREFERRED_FAILURE_RETRY_MS
                }
                RemoteLyricsResult.Indeterminate -> PREFERRED_FAILURE_RETRY_MS
                else -> 30_000L
            }
            completed = true
            return resolution(result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            completed = true
            throw failure
        } finally {
            synchronized(attempts) {
                attempts.remove(key)
                // A local-source/custody guard is not a request attempt. It must not delay a
                // newly legitimate automatic lookup after the preferred file or policy changes.
                if (completed && (retainGuarded || result != null)) {
                    attempts[key] = Attempt(clock(), cooldown, attempt.outcome)
                }
            }
            val retained = resolution(if (!completed) RemoteLyricsResult.Indeterminate else result)
            attempt.outcome.complete(retained.copy(result = retained.result.takeUnless { it is RemoteLyricsResult.Found }))
        }
    }

    private fun resolution(result: RemoteLyricsResult?): Resolution = Resolution(result, when (result) {
        is RemoteLyricsResult.Found -> Outcome.FOUND
        RemoteLyricsResult.DefinitiveNotFound -> Outcome.NOT_FOUND
        RemoteLyricsResult.Indeterminate -> Outcome.FAILED
        RemoteLyricsResult.Skipped -> Outcome.SKIPPED
        null -> Outcome.GUARDED
    })
}

internal fun canAutomaticallyRefreshLyrics(existing: LyricsEntity?): Boolean =
    existing == null || existing.lyrics == LYRICS_NOT_FOUND ||
        (!existing.provider.isNullOrBlank() && existing.lastCheckedAt != null &&
            !existing.providerSignature.isNullOrBlank())
