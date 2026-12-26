package com.dd3boh.outertune.utils

import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.pages.PlaylistPage
import com.zionhuang.innertube.utils.completed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

internal enum class LocalPlaylistCopyPhase { IDLE, LOADING, SAVING, COMPLETED }

internal class LocalPlaylistCopyRequest(
    private val database: MusicDatabase,
    private val sourceId: String,
    name: String,
    folderPath: String = PlaylistFolders.ROOT,
    private val targetId: String = PlaylistEntity.generatePlaylistId(),
    private val loadSnapshot: suspend (String) -> PlaylistPage = {
        YouTube.playlist(it).completed(MAX_LOCAL_PLAYLIST_COPY_TRACKS).getOrThrow()
    },
) {
    private val name = name.trim()
    private val folderPath = PlaylistFolders.canonical(folderPath)
    private var snapshot: PlaylistPage? = null
    private var commitAttempted = false
    private var resolvedPath: String? = null
    private val mutablePhase = MutableStateFlow(LocalPlaylistCopyPhase.IDLE)
    val phase = mutablePhase.asStateFlow()

    init {
        require(sourceId.isNotBlank() && this.name.isNotBlank() && targetId.isNotBlank())
    }

    suspend fun execute(): PlaylistEntity = withContext(Dispatchers.IO) {
        playlistTargetOperations.withTarget(playlistTargetKey(null, targetId), wait = false) {
            try {
                mutablePhase.value = LocalPlaylistCopyPhase.IDLE
                currentCoroutineContext().ensureActive()
                val existing = database.withTransferTransaction {
                    val current = playlistEntities().singleOrNull { it.id == targetId }
                        ?: return@withTransferTransaction null
                    val savedSnapshot = snapshot
                    require(commitAttempted && savedSnapshot != null) { "Copy target already exists" }
                    check(current.isLocal && current.isEditable && current.browseId == null &&
                        !current.isLocalBookmark && current.bookmarkedAt != null && current.name == name &&
                        current.path == resolvedPath && current.thumbnailUrl == savedSnapshot.playlist.thumbnail)
                    val maps = transferPlaylistSongs(targetId).map { it.map }
                    check(maps.map { it.songId } == savedSnapshot.songs.map { it.id } &&
                        maps.map { it.position } == savedSnapshot.songs.indices.toList() &&
                        maps.all { it.setVideoId == null }) { "Copy target changed; check the library" }
                    current
                }
                if (existing != null) {
                    mutablePhase.value = LocalPlaylistCopyPhase.COMPLETED
                    currentCoroutineContext().ensureActive()
                    return@withTarget existing
                }
                val complete = snapshot ?: run {
                    mutablePhase.value = LocalPlaylistCopyPhase.LOADING
                    val loaded = loadSnapshot(sourceId)
                    currentCoroutineContext().ensureActive()
                    require(loaded.snapshotComplete && loaded.songsContinuation == null && loaded.continuation == null)
                    require(loaded.playlist.id.removePrefix("VL") == sourceId.removePrefix("VL"))
                    require(loaded.songs.size <= MAX_LOCAL_PLAYLIST_COPY_TRACKS && loaded.songs.all { it.id.isNotBlank() })
                    loaded.copy(songs = loaded.songs.toList()).also { snapshot = it }
                }
                val destination = if (folderPath == PlaylistFolders.ROOT) folderPath
                    else requireNotNull(PlaylistFolders.resolve(folderPath, database.playlistFolderPaths()))
                resolvedPath = destination
                mutablePhase.value = LocalPlaylistCopyPhase.SAVING
                currentCoroutineContext().ensureActive()
                commitAttempted = true
                val target = database.copyOnlinePlaylistLocally(complete, name, destination, targetId)
                mutablePhase.value = LocalPlaylistCopyPhase.COMPLETED
                currentCoroutineContext().ensureActive()
                target
            } finally {
                if (mutablePhase.value != LocalPlaylistCopyPhase.COMPLETED) {
                    mutablePhase.value = LocalPlaylistCopyPhase.IDLE
                }
            }
        }
    }
}
