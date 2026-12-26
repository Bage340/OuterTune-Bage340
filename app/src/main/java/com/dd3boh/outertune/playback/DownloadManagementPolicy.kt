package com.dd3boh.outertune.playback

import androidx.media3.exoplayer.offline.Download
import java.io.IOException
import java.time.LocalDateTime

// Separate from the existing cancel/retain-partial reason. Resume All never resumes
// a cancelled download or a download stopped by another backend policy.
internal const val DOWNLOAD_MANAGEMENT_PAUSE = 2

internal enum class DownloadManagementStatus { QUEUED, ACTIVE, PAUSED, FAILED, READY, STOPPED, UNAVAILABLE }
internal enum class DownloadManagementAction { PAUSE, RESUME, RETRY, FINISH }

internal enum class DownloadExternalAvailability { AVAILABLE, ABSENT, UNKNOWN }

internal fun isOfflineDownloadReady(external: DownloadExternalAvailability, completeInternalCache: Boolean): Boolean =
    external == DownloadExternalAvailability.AVAILABLE || completeInternalCache

/** Limit an action to what the user saw, in the same order, and keep an explicit selection exact. */
internal fun <T> verifiedOfflineSelection(
    visible: List<T>,
    readyIds: Set<String>,
    id: (T) -> String,
    requiredId: String? = null,
): List<T> {
    val selected = visible.filter { id(it) in readyIds }
    return if (requiredId == null || selected.any { id(it) == requiredId }) selected else emptyList()
}

internal fun inspectDownloadExternalAvailability(readVerifiedFile: () -> Boolean): DownloadExternalAvailability =
    try {
        if (readVerifiedFile()) DownloadExternalAvailability.AVAILABLE else DownloadExternalAvailability.ABSENT
    } catch (_: IOException) {
        DownloadExternalAvailability.UNKNOWN
    } catch (_: SecurityException) {
        DownloadExternalAvailability.UNKNOWN
    }

internal fun downloadManagementStatusForStorage(
    backendState: Int?,
    stopReason: Int,
    external: DownloadExternalAvailability,
    completeInternalCache: Boolean,
): DownloadManagementStatus? {
    val ready = isOfflineDownloadReady(external, completeInternalCache)
    val backend = downloadManagementStatus(backendState, stopReason, ready)
    // An external read failure is not a transition of a current internal transfer. Do not
    // show an unknown external file as ready, or resurrect an item being removed/restarted.
    return backend ?: if (external == DownloadExternalAvailability.UNKNOWN && backendState == null) {
        DownloadManagementStatus.UNAVAILABLE
    } else null
}

internal enum class DownloadStorageEvidence { VERIFIED_FILE, COMPLETE_DOWNLOAD_CACHE, INDEXED_TRANSFER, UNKNOWN }
internal enum class DownloadManagementSort { STATUS_TITLE, TITLE, DOWNLOADED_DATE, RECENT_UPDATE, DURATION }

internal data class DownloadManagementItem(
    val id: String,
    val title: String,
    val status: DownloadManagementStatus,
    val bytes: Long?,
    val totalBytes: Long?,
    val cacheSelection: DownloadCacheSelection? = null,
    val external: DownloadExternalAvailability = DownloadExternalAvailability.ABSENT,
    val indexedSnapshot: Download? = null,
    val pauseWitness: Download? = null,
    val terminalFailure: MediaSourceFailure? = null,
    val finishMissingRange: Boolean = false,
    val storageEvidence: DownloadStorageEvidence = DownloadStorageEvidence.UNKNOWN,
    val downloadedAt: LocalDateTime? = null,
    val recentUpdateAt: LocalDateTime? = null,
    val durationSeconds: Int? = null,
)

internal fun sortDownloadManagementRows(rows: List<DownloadManagementItem>, sort: DownloadManagementSort): List<DownloadManagementItem> {
    val tie = compareBy<DownloadManagementItem>({ it.title.lowercase(java.util.Locale.ROOT) }, { it.id })
    val comparator = when (sort) {
        DownloadManagementSort.STATUS_TITLE -> compareBy<DownloadManagementItem>({ it.status == DownloadManagementStatus.READY }, { it.title }, { it.id })
        DownloadManagementSort.TITLE -> tie
        DownloadManagementSort.DOWNLOADED_DATE -> compareBy<DownloadManagementItem> { it.downloadedAt == null }.thenByDescending { it.downloadedAt }.then(tie)
        DownloadManagementSort.RECENT_UPDATE -> compareBy<DownloadManagementItem> { it.recentUpdateAt == null }.thenByDescending { it.recentUpdateAt }.then(tie)
        DownloadManagementSort.DURATION -> compareBy<DownloadManagementItem> { it.durationSeconds == null }.thenByDescending { it.durationSeconds }.then(tie)
    }
    return rows.sortedWith(comparator)
}

internal fun downloadManagementStatus(
    backendState: Int?,
    stopReason: Int,
    verifiedAvailable: Boolean,
): DownloadManagementStatus? = when {
    verifiedAvailable -> DownloadManagementStatus.READY
    backendState == Download.STATE_QUEUED -> DownloadManagementStatus.QUEUED
    backendState == Download.STATE_DOWNLOADING -> DownloadManagementStatus.ACTIVE
    backendState == Download.STATE_STOPPED && stopReason == DOWNLOAD_MANAGEMENT_PAUSE -> DownloadManagementStatus.PAUSED
    backendState == Download.STATE_STOPPED -> DownloadManagementStatus.STOPPED
    backendState == Download.STATE_FAILED -> DownloadManagementStatus.FAILED
    backendState == Download.STATE_COMPLETED -> DownloadManagementStatus.UNAVAILABLE
    else -> null // Removal/restart are not actionable; never infer readiness from state alone.
}

internal fun isDownloadManagementActionAllowed(
    action: DownloadManagementAction,
    state: Int,
    stopReason: Int,
): Boolean = when (action) {
    DownloadManagementAction.PAUSE -> stopReason == Download.STOP_REASON_NONE &&
        (state == Download.STATE_QUEUED || state == Download.STATE_DOWNLOADING)
    DownloadManagementAction.RESUME -> state == Download.STATE_STOPPED && stopReason == DOWNLOAD_MANAGEMENT_PAUSE
    DownloadManagementAction.RETRY -> state == Download.STATE_FAILED && stopReason == Download.STOP_REASON_NONE
    DownloadManagementAction.FINISH -> state == Download.STATE_COMPLETED && stopReason == Download.STOP_REASON_NONE
}

internal fun allowsDownloadActionForStorage(
    action: DownloadManagementAction,
    external: DownloadExternalAvailability,
): Boolean = when (external) {
    DownloadExternalAvailability.AVAILABLE -> false
    DownloadExternalAvailability.ABSENT -> true
    DownloadExternalAvailability.UNKNOWN -> action == DownloadManagementAction.PAUSE
}

internal fun isSameIndexedDownload(expected: Download?, latest: Download): Boolean =
    expected != null && expected.startTimeMs == latest.startTimeMs && expected.request == latest.request

internal fun DownloadManagementItem.action(): DownloadManagementAction? = when (status) {
    DownloadManagementStatus.QUEUED, DownloadManagementStatus.ACTIVE ->
        DownloadManagementAction.PAUSE.takeIf { pauseWitness != null }
    DownloadManagementStatus.PAUSED -> DownloadManagementAction.RESUME
    DownloadManagementStatus.FAILED -> DownloadManagementAction.RETRY
    DownloadManagementStatus.UNAVAILABLE -> DownloadManagementAction.FINISH.takeIf { finishMissingRange }
    else -> null
}?.takeIf { indexedSnapshot != null && allowsDownloadActionForStorage(it, external) }

internal fun playlistDownloadCounts(entries: List<String>, rows: List<DownloadManagementItem>): Pair<Int, Int> {
    val readyIds = rows.filter { it.status == DownloadManagementStatus.READY }.mapTo(hashSetOf()) { it.id }
    return entries.count { it in readyIds } to entries.size
}
