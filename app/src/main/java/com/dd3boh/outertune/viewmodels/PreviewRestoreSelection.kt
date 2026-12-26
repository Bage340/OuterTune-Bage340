package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.utils.PreparedRestoreArchive
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal sealed interface RestoreReviewStage {
    val request: Long

    data class Reading(override val request: Long) : RestoreReviewStage
    data class Ready(override val request: Long, val archive: PreparedRestoreArchive) : RestoreReviewStage
    data class Unavailable(override val request: Long) : RestoreReviewStage
    data class Applying(override val request: Long) : RestoreReviewStage
}

/** Owns the sole prepared choice. A newer pick or cancellation cannot authorize an old one. */
internal class PreviewRestoreSelection {
    data class Pick(val reading: RestoreReviewStage.Reading, val retired: PreparedRestoreArchive?)
    data class Commit(val applying: RestoreReviewStage.Applying, val archive: PreparedRestoreArchive)

    private val counter = AtomicLong()
    private val mutableStage = MutableStateFlow<RestoreReviewStage?>(null)
    val stage = mutableStage.asStateFlow()

    fun startPick(): Pick? {
        val next = RestoreReviewStage.Reading(counter.incrementAndGet())
        while (true) {
            val current = mutableStage.value
            if (current is RestoreReviewStage.Applying) return null
            if (mutableStage.compareAndSet(current, next)) {
                return Pick(next, (current as? RestoreReviewStage.Ready)?.archive)
            }
        }
    }

    fun isReading(reading: RestoreReviewStage.Reading): Boolean = mutableStage.value === reading

    fun prepared(reading: RestoreReviewStage.Reading, archive: PreparedRestoreArchive): Boolean =
        mutableStage.compareAndSet(reading, RestoreReviewStage.Ready(reading.request, archive))

    fun unavailable(reading: RestoreReviewStage.Reading) {
        mutableStage.compareAndSet(reading, RestoreReviewStage.Unavailable(reading.request))
    }

    fun cancelReading(reading: RestoreReviewStage.Reading) {
        mutableStage.compareAndSet(reading, null)
    }

    fun confirm(request: Long): Commit? {
        val current = mutableStage.value as? RestoreReviewStage.Ready ?: return null
        if (current.request != request) return null
        val applying = RestoreReviewStage.Applying(request)
        return if (mutableStage.compareAndSet(current, applying)) Commit(applying, current.archive) else null
    }

    fun cannotApply(applying: RestoreReviewStage.Applying) {
        mutableStage.compareAndSet(applying, RestoreReviewStage.Unavailable(applying.request))
    }

    fun dismiss(request: Long): PreparedRestoreArchive? {
        while (true) {
            val current = mutableStage.value ?: return null
            if (current.request != request || current is RestoreReviewStage.Applying) return null
            if (mutableStage.compareAndSet(current, null)) return (current as? RestoreReviewStage.Ready)?.archive
        }
    }
}
