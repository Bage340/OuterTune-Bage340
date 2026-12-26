package com.dd3boh.outertune.utils

import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.models.MediaMetadata
import com.zionhuang.innertube.models.PlaylistItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal enum class LocalPlaylistBookmarkOutcome { ADDED, ALREADY_PRESENT }

internal data class LocalPlaylistBookmarkResult(
    val playlist: PlaylistEntity,
    val outcome: LocalPlaylistBookmarkOutcome,
)

internal suspend fun <T> MusicDatabase.withPlaylistLibraryReference(
    playlistId: String? = null,
    browseId: String? = null,
    operation: suspend MusicDatabase.(PlaylistEntity?) -> T,
): T = withContext(Dispatchers.IO) {
    require((playlistId != null) != (browseId != null))
    playlistTargetOperations.withTarget(REMOTE_PLAYLIST_LIBRARY_TARGET) {
        withTransferTransaction {
            currentCoroutineContext().ensureActive()
            val matches = playlistEntities().filter {
                if (playlistId != null) it.id == playlistId else it.browseId == browseId
            }
            check(matches.size <= 1) { "Conflicting playlist references" }
            operation(matches.singleOrNull()).also { currentCoroutineContext().ensureActive() }
        }
    }
}

internal suspend fun MusicDatabase.addOnlinePlaylistToLibrary(
    playlist: PlaylistItem,
    songs: List<MediaMetadata> = emptyList(),
): LocalPlaylistBookmarkResult = withContext(Dispatchers.IO) {
    require(playlist.id.isNotBlank() && playlist.id != "LM" && playlist.id != "SE")
    playlistTargetOperations.withTarget(REMOTE_PLAYLIST_LIBRARY_TARGET) {
        withTransferTransaction {
            currentCoroutineContext().ensureActive()
            val matches = playlistEntities().filter { it.browseId == playlist.id }
            check(matches.size <= 1) { "Conflicting playlist references" }
            val existing = matches.singleOrNull()
            if (existing != null) {
                check(!existing.isLocal) { "Local playlist reference cannot be rewritten" }
                if (existing.bookmarkedAt != null && existing.isLocalBookmark) return@withTransferTransaction LocalPlaylistBookmarkResult(
                    existing, LocalPlaylistBookmarkOutcome.ALREADY_PRESENT)
                currentCoroutineContext().ensureActive()
                val updated = existing.copy(
                    bookmarkedAt = existing.bookmarkedAt ?: LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS),
                    isLocalBookmark = true,
                )
                update(updated)
                currentCoroutineContext().ensureActive()
                return@withTransferTransaction LocalPlaylistBookmarkResult(updated, LocalPlaylistBookmarkOutcome.ADDED)
            }
            require(songs.none { it.isLocal })
            val entity = PlaylistEntity(
                name = playlist.title,
                browseId = playlist.id,
                isEditable = playlist.isEditable,
                bookmarkedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS),
                isLocalBookmark = true,
                thumbnailUrl = playlist.thumbnail,
                playEndpointParams = playlist.playEndpoint?.params,
                shuffleEndpointParams = playlist.shuffleEndpoint?.params,
                radioEndpointParams = playlist.radioEndpoint?.params,
            )
            insert(entity)
            songs.forEachIndexed { position, metadata ->
                currentCoroutineContext().ensureActive()
                insert(metadata)
                currentCoroutineContext().ensureActive()
                insert(PlaylistSongMap(playlistId = entity.id, songId = metadata.id, position = position))
            }
            currentCoroutineContext().ensureActive()
            LocalPlaylistBookmarkResult(entity, LocalPlaylistBookmarkOutcome.ADDED)
        }
    }
}
