package com.dd3boh.outertune.playback

import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A source check, not a decoder: never treats a directory, empty file or missing path as audio. */
internal fun isReadableLocalAudioFile(path: String?): Boolean = path?.takeUnless(String::isBlank)?.let {
    try {
        File(it).let { file -> file.isFile && file.canRead() && file.length() > 0 }
    } catch (_: SecurityException) {
        false
    }
} ?: false

internal enum class LocalQueueRejection { SELECTED_FILE_UNAVAILABLE, NO_READABLE_FILES, CHECK_FAILED }

internal sealed interface LocalQueuePlan {
    data class Ready(val items: List<MediaMetadata>, val startIndex: Int) : LocalQueuePlan
    data class Rejected(val reason: LocalQueueRejection) : LocalQueuePlan
}

/** Preserve the requested occurrence, not merely its media id, and share only this request's stat results. */
internal suspend fun planLocalSongs(
    source: List<Song>,
    requestedIndex: Int? = null,
    includeCatalogEntries: Boolean = false,
): LocalQueuePlan = planLocalQueue(
    source = source,
    requestedIndex = requestedIndex,
    localPath = { song -> song.song.localPath.takeIf { song.song.isLocal } },
    toMediaMetadata = Song::toMediaMetadata,
    retainCatalogEntry = { includeCatalogEntries && !it.song.isLocal },
)

internal suspend fun <T> planLocalQueue(
    source: List<T>,
    requestedIndex: Int? = null,
    localPath: (T) -> String?,
    toMediaMetadata: (T) -> MediaMetadata,
    isReadable: (String?) -> Boolean = ::isReadableLocalAudioFile,
    retainCatalogEntry: (T) -> Boolean = { false },
): LocalQueuePlan {
    val context = currentCoroutineContext()
    val readableByPath = HashMap<String, Boolean>()
    fun canPlay(item: T): Boolean {
        context.ensureActive()
        // A Library result may contain an existing catalog item; its normal source is unchanged.
        if (retainCatalogEntry(item)) return true
        val path = localPath(item)?.takeUnless(String::isBlank) ?: return false
        return readableByPath.getOrPut(path) { isReadable(path) }
    }
    if (requestedIndex != null && source.getOrNull(requestedIndex)?.let(::canPlay) != true) {
        return LocalQueuePlan.Rejected(LocalQueueRejection.SELECTED_FILE_UNAVAILABLE)
    }

    val eligible = ArrayList<MediaMetadata>()
    var mappedIndex = 0
    source.forEachIndexed { index, item ->
        if (canPlay(item)) {
            if (index == requestedIndex) mappedIndex = eligible.size
            eligible.add(toMediaMetadata(item))
        }
    }
    if (eligible.isEmpty()) return LocalQueuePlan.Rejected(LocalQueueRejection.NO_READABLE_FILES)
    return LocalQueuePlan.Ready(eligible, mappedIndex)
}

/** Cancels stale local preparations; MusicService/QueueBoard remain the only playback owners. */
internal class LocalQueuePreflight(private val io: CoroutineDispatcher = Dispatchers.IO) {
    private data class Pending(val owner: Any, val token: Any, val job: Job)
    private val lock = Any()
    private var pending: Pending? = null

    /** A later transport action can invalidate an uncommitted local request without touching the service. */
    fun cancel(owner: Any? = null): Boolean {
        val previous = synchronized(lock) {
            val current = pending
            if (current == null || (owner != null && current.owner !== owner)) return false
            pending = null
            current.job
        }
        previous.cancel()
        return true
    }

    fun <T> request(
        owner: Any,
        scope: CoroutineScope,
        prepare: suspend () -> T,
        isCurrent: () -> Boolean,
        apply: (T) -> Unit,
    ) {
        val token = Any()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val plan = withContext(io) { prepare() }
                synchronized(lock) {
                    if (pending?.token !== token || !isCurrent()) return@launch
                    pending = null
                    apply(plan)
                }
            } finally {
                synchronized(lock) {
                    if (pending?.token === token) pending = null
                }
            }
        }
        val superseded = synchronized(lock) {
            val previous = pending
            pending = Pending(owner, token, job)
            previous?.job
        }
        superseded?.cancel()
        job.start()
    }
}
