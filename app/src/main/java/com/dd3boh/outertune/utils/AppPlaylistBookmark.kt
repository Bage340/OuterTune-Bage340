package com.dd3boh.outertune.utils

import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import java.time.LocalDateTime

internal enum class PlaylistLibraryEntryKind { APP_BOOKMARK, STORED_PLAYLIST, ONLINE_PLAYLIST }

internal fun PlaylistEntity.libraryEntryKind(storedSongCount: Int): PlaylistLibraryEntryKind = when {
    isLocalBookmark -> PlaylistLibraryEntryKind.APP_BOOKMARK
    isEditable || isLocal || browseId == null || storedSongCount != 0 -> PlaylistLibraryEntryKind.STORED_PLAYLIST
    else -> PlaylistLibraryEntryKind.ONLINE_PLAYLIST
}

/** A confirmation reviews one visible local bookmark, not an editable source ID. */
internal data class AppPlaylistBookmarkSelection(
    val id: String,
    val browseId: String?,
    val bookmarkedAt: LocalDateTime,
)

internal fun PlaylistEntity.appBookmarkSelection(): AppPlaylistBookmarkSelection? =
    bookmarkedAt?.takeIf { isLocalBookmark && !isLocal }?.let { AppPlaylistBookmarkSelection(id, browseId, it) }

internal enum class AppPlaylistBookmarkWrite { APPLIED, NO_LONGER_CURRENT, FOLDER_UNAVAILABLE }

/** Keep the playlist row, cached occurrence map and shared song records. No sync work is scheduled. */
internal suspend fun MusicDatabase.removeAppPlaylistBookmark(
    selection: AppPlaylistBookmarkSelection,
): AppPlaylistBookmarkWrite = withPlaylistLibraryReference(playlistId = selection.id) { current ->
    if (current == null || current.appBookmarkSelection() != selection) {
        AppPlaylistBookmarkWrite.NO_LONGER_CURRENT
    } else {
        update(current.copy(bookmarkedAt = null))
        AppPlaylistBookmarkWrite.APPLIED
    }
}

internal suspend fun MusicDatabase.moveAppPlaylistBookmark(
    selection: AppPlaylistBookmarkSelection,
    destination: String,
): AppPlaylistBookmarkWrite = withPlaylistLibraryReference(playlistId = selection.id) { current ->
    when {
        current == null || current.appBookmarkSelection() != selection -> AppPlaylistBookmarkWrite.NO_LONGER_CURRENT
        !movePlaylistToFolder(current.id, destination) -> AppPlaylistBookmarkWrite.FOLDER_UNAVAILABLE
        else -> AppPlaylistBookmarkWrite.APPLIED
    }
}
