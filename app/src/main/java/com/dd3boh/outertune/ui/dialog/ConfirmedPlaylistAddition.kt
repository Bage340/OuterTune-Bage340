package com.dd3boh.outertune.ui.dialog

import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.utils.replaceSyncedPlaylist
import com.dd3boh.outertune.utils.PlaylistTargetBusyException
import com.dd3boh.outertune.utils.PlaylistTargetOperations
import com.dd3boh.outertune.utils.playlistTargetOperations
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.response.PlaylistAddedVideo
import com.zionhuang.innertube.utils.completed
import com.dd3boh.outertune.utils.playlistTargetKey
import kotlinx.coroutines.flow.first
import com.zionhuang.innertube.MAX_PLAYLIST_ADD_ACTIONS
import com.zionhuang.innertube.pages.PlaylistPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal data class PlaylistAdditionProgress(val completed: Int, val total: Int, val reconciling: Boolean = false)

internal typealias PlaylistAdditionTargetBusyException = PlaylistTargetBusyException

internal class PlaylistAdditionReconciliationException(cause: Throwable? = null) :
    IllegalStateException("Playlist changes could not be reconciled", cause)

internal class PlaylistAdditionCoordinator(private val targets: PlaylistTargetOperations = PlaylistTargetOperations()) {
    suspend fun <T> withTarget(target: String, operation: suspend () -> T): T =
        targets.withTarget(target, wait = false, operation = operation)
}

private val playlistAdditions = PlaylistAdditionCoordinator(playlistTargetOperations)

internal suspend fun MusicDatabase.reconcilePlaylistAddition(
    playlistId: String,
    page: PlaylistPage,
    acknowledgedSetVideoIds: Set<String> = emptySet(),
): Boolean = replaceSyncedPlaylist(playlistId, page, acknowledgedSetVideoIds)

internal suspend fun addConfirmedPlaylistSongs(
    songIds: List<String>,
    duplicatesToSkip: Set<String> = emptySet(),
    remoteAdd: suspend (List<String>) -> Unit,
    localAdd: suspend (List<String>) -> Unit,
    targetKey: String? = null,
    needsRemote: (String) -> Boolean = { true },
    reconcile: (suspend () -> Boolean)? = null,
    reconcileAfterSuccess: Boolean = false,
    onProgress: suspend (PlaylistAdditionProgress) -> Unit = {},
) {
    val effectiveIds = songIds.filterNot { it in duplicatesToSkip }
    if (effectiveIds.isEmpty()) return
    val operation: suspend () -> Unit = {
        var remoteMayHaveChanged = false
        var completed = 0
        var finalReadbackStarted = false
        try {
            onProgress(PlaylistAdditionProgress(completed, effectiveIds.size))
            for (chunk in effectiveIds.chunked(MAX_PLAYLIST_ADD_ACTIONS)) {
                currentCoroutineContext().ensureActive()
                if (chunk.any(needsRemote)) {
                    // Once the request starts, a timeout/cancellation cannot prove it was not applied.
                    remoteMayHaveChanged = true
                    remoteAdd(chunk)
                }
                // Acknowledged chunks are persisted before another mutation can be sent.
                localAdd(chunk)
                completed += chunk.size
                onProgress(PlaylistAdditionProgress(completed, effectiveIds.size))
            }
            if (remoteMayHaveChanged && reconcileAfterSuccess && reconcile != null) {
                finalReadbackStarted = true
                onProgress(PlaylistAdditionProgress(completed, effectiveIds.size, reconciling = true))
                val reconciled = withTimeout(30_000) { reconcile() }
                if (!reconciled) {
                    throw PlaylistAdditionReconciliationException()
                }
            }
        } catch (failure: Exception) {
            if (finalReadbackStarted && (failure !is CancellationException ||
                    failure is TimeoutCancellationException && currentCoroutineContext().isActive)) {
                if (failure is PlaylistAdditionReconciliationException) throw failure
                throw PlaylistAdditionReconciliationException(failure)
            }
            if (remoteMayHaveChanged && reconcile != null) {
                val readFailure = try {
                    withContext(NonCancellable) {
                        withTimeout(30_000) {
                            onProgress(PlaylistAdditionProgress(completed, effectiveIds.size, reconciling = true))
                            check(reconcile()) { "Playlist reconciliation did not produce a complete snapshot" }
                        }
                    }
                    null
                } catch (error: Exception) {
                    error
                }
                if (readFailure != null) {
                    if (failure is CancellationException) failure.addSuppressed(readFailure)
                    else throw PlaylistAdditionReconciliationException(failure).apply { addSuppressed(readFailure) }
                }
            }
            throw failure
        }
    }
    if (targetKey == null) operation() else playlistAdditions.withTarget(targetKey, operation)
}

internal suspend fun MusicDatabase.addConfirmedPlaylistSongs(
    playlist: PlaylistEntity,
    ids: List<String>,
    skip: Set<String> = emptySet(),
    remoteAdd: suspend (String, List<String>) -> List<PlaylistAddedVideo> = { browseId, songIds ->
        YouTube.addToPlaylist(browseId, songIds).getOrThrow()
    },
    fetchSnapshot: suspend (String) -> PlaylistPage = { YouTube.playlist(it).completed().getOrThrow() },
    onProgress: suspend (PlaylistAdditionProgress) -> Unit = {},
) {
    check(!playlist.isLocalBookmark) { "An app-only bookmark is not a playlist addition target" }
    val database = this
    val songsById = ids.distinct().chunked(500)
        .flatMap(database::transferSongEntities).associateBy { it.id }
    check(ids.all { it in songsById }) { "Some selected songs are missing" }
    check(ids.all { it.isNotBlank() }) { "A selected song has no identity" }
    val browseId = if (playlist.isLocal) null else checkNotNull(playlist.browseId).removePrefix("VL")
    check(browseId == null || browseId.isNotBlank()) { "The target playlist has no remote identity" }
    suspend fun checkedTarget() = checkNotNull(database.playlist(playlist.id).first()).also { current ->
        check(current.playlist.isEditable && !current.playlist.isLocalBookmark) { "The target playlist is no longer editable" }
        check(current.playlist.isLocal == (browseId == null)) { "The target playlist changed" }
        check(browseId == null || current.playlist.browseId?.removePrefix("VL") == browseId) { "The target playlist changed" }
    }
    checkedTarget()
    fun needsRemote(id: String) = browseId != null && !songsById.getValue(id).isLocal
    var acknowledged = ArrayDeque<PlaylistAddedVideo>()
    val seenSetVideoIds = database.transferPlaylistSongs(playlist.id).mapNotNull { it.map.setVideoId }.toMutableSet()
    val addedSetVideoIds = mutableSetOf<String>()
    addConfirmedPlaylistSongs(ids, skip,
        remoteAdd = { effectiveIds ->
            checkedTarget()
            val remoteIds = effectiveIds.filter(::needsRemote)
            val additions = remoteAdd(checkNotNull(browseId), remoteIds)
            check(additions.none { it.setVideoId in seenSetVideoIds }) { "A playlist membership acknowledgement was reused" }
            addedSetVideoIds += additions.map { it.setVideoId }
            seenSetVideoIds += addedSetVideoIds
            acknowledged = ArrayDeque(additions)
        },
        localAdd = { effectiveIds ->
            database.withTransferTransaction {
                val currentPlaylist = checkedTarget()
                var position = currentPlaylist.songCount
                effectiveIds.forEach { id ->
                    val setVideoId = if (needsRemote(id)) {
                        val added = acknowledged.removeFirst()
                        check(added.videoId == id) { "Confirmed playlist addition does not match the selected song" }
                        added.setVideoId
                    } else null
                    insert(PlaylistSongMap(songId = id, playlistId = playlist.id, position = position++, setVideoId = setVideoId))
                }
                check(acknowledged.isEmpty()) { "Unused playlist addition acknowledgements" }
            }
        },
        targetKey = playlistTargetKey(browseId, playlist.id),
        needsRemote = ::needsRemote,
        reconcile = if (browseId == null) null else {
            {
                val page = fetchSnapshot(browseId)
                database.reconcilePlaylistAddition(playlist.id, page, addedSetVideoIds)
            }
        },
        reconcileAfterSuccess = true,
        onProgress = onProgress,
    )
}

internal suspend fun MusicDatabase.preparePlaylistAddition(page: PlaylistPage): List<String> {
    check(page.snapshotComplete && page.songsContinuation == null && page.continuation == null) { "Incomplete source playlist" }
    val memberships = page.songs.map { it.setVideoId }
    check(page.songs.all { it.id.isNotBlank() } && memberships.all { !it.isNullOrBlank() }) { "Source playlist identity is missing" }
    check(memberships.distinct().size == memberships.size) { "Source playlist membership is repeated" }
    val songs = page.songs.map { it.toMediaMetadata() }
    withTransferTransaction { songs.forEach(::insert) }
    return songs.map { it.id }
}
