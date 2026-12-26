package com.dd3boh.outertune.utils

import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.models.toMediaMetadata
import com.zionhuang.innertube.pages.PlaylistPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal const val MAX_LOCAL_PLAYLIST_COPY_TRACKS = 10_000

internal suspend fun MusicDatabase.copyOnlinePlaylistLocally(
    snapshot: PlaylistPage,
    name: String,
    folderPath: String = PlaylistFolders.ROOT,
    targetId: String = PlaylistEntity.generatePlaylistId(),
): PlaylistEntity = withContext(Dispatchers.IO) {
    require(snapshot.snapshotComplete && snapshot.songsContinuation == null && snapshot.continuation == null)
    require(snapshot.playlist.id.isNotBlank() && name.isNotBlank() && targetId.isNotBlank())
    require(snapshot.songs.size <= MAX_LOCAL_PLAYLIST_COPY_TRACKS && snapshot.songs.all { it.id.isNotBlank() })
    val canonicalPath = PlaylistFolders.canonical(folderPath)
    withTransferTransaction {
        currentCoroutineContext().ensureActive()
        val path = if (canonicalPath == PlaylistFolders.ROOT) canonicalPath
            else requireNotNull(PlaylistFolders.resolve(canonicalPath, playlistFolderPaths()))
        require(playlistEntities().none { it.id == targetId })
        snapshot.songs.map { it.id }.distinct().chunked(900).forEach { ids ->
            currentCoroutineContext().ensureActive()
            require(transferSongEntities(ids).none { it.isLocal })
        }
        val target = PlaylistEntity(
            id = targetId,
            name = name.trim(),
            bookmarkedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS),
            thumbnailUrl = snapshot.playlist.thumbnail,
            isEditable = true,
            isLocal = true,
            path = path,
        )
        insert(target)
        check(playlistEntities().singleOrNull { it.id == target.id } == target)
        snapshot.songs.forEachIndexed { position, song ->
            currentCoroutineContext().ensureActive()
            insert(song.toMediaMetadata())
            currentCoroutineContext().ensureActive()
            insert(PlaylistSongMap(playlistId = target.id, songId = song.id, position = position))
        }
        currentCoroutineContext().ensureActive()
        target
    }
}
