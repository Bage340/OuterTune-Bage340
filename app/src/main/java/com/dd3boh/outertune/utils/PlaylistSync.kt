package com.dd3boh.outertune.utils

import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.models.toMediaMetadata
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.pages.PlaylistPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

internal suspend fun MusicDatabase.syncPlaylistSnapshot(
    browseId: String,
    playlistId: String,
    fetch: suspend () -> PlaylistPage?,
    canApply: () -> Boolean = { true },
): Boolean = playlistTargetOperations.withTarget(playlistTargetKey(browseId, playlistId)) {
    if (!canApply()) return@withTarget false
    val page = fetch() ?: return@withTarget false
    if (!canApply()) return@withTarget false
    replaceSyncedPlaylist(playlistId, page)
}

/** Called while the fetch/add owner holds playlistTargetOperations; this does not acquire it again. */
internal suspend fun MusicDatabase.replaceSyncedPlaylist(
    playlistId: String,
    page: PlaylistPage,
    acknowledgedSetVideoIds: Set<String> = emptySet(),
): Boolean {
    if (!page.snapshotComplete || page.songsContinuation != null || page.continuation != null) return false
    val songs = page.songs
    val remoteSetVideoIds = songs.map { it.setVideoId }
    if (remoteSetVideoIds.any { it.isNullOrBlank() } || remoteSetVideoIds.distinct().size != songs.size) return false
    if (!remoteSetVideoIds.containsAll(acknowledgedSetVideoIds)) return false
    return try {
        withTransferTransaction {
            val target = playlist(playlistId).first()?.playlist ?: return@withTransferTransaction false
            if (target.isLocal || target.browseId?.removePrefix("VL") != page.playlist.id.removePrefix("VL")) {
                return@withTransferTransaction false
            }
            // Empty remote reads cannot safely prove that a cached playlist was intentionally cleared.
            if (songs.isEmpty() && playlistUniqueSongCount(playlistId) > 0) return@withTransferTransaction false
            val localMemberships = transferPlaylistSongs(playlistId).filter { it.song.song.isLocal }.map { it.map }
            clearPlaylist(playlistId)
            val metadata = songs.map(SongItem::toMediaMetadata).onEach { insert(it) }
            val memberships = metadata.map { song ->
                PlaylistSongMap(songId = song.id, playlistId = playlistId, setVideoId = song.setVideoId)
            }.toMutableList()
            var previousLocalPosition = -1
            localMemberships.forEach { local ->
                val position = maxOf(local.position, previousLocalPosition + 1).coerceIn(0, memberships.size)
                memberships.add(position, local)
                previousLocalPosition = position
            }
            memberships.forEachIndexed { position, membership ->
                insert(membership.copy(id = 0, position = position))
            }
            true
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Exception) {
        false
    }
}
