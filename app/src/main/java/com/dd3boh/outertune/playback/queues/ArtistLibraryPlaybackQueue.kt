package com.dd3boh.outertune.playback.queues

import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.toMediaMetadata

/** A tap in an artist's library songs is a local list intent, not an online radio request. */
internal fun artistLibraryPlaybackQueue(
    artistId: String,
    libraryArtistName: String?,
    songs: List<Song>,
    selectedSongId: String,
): ListQueue? {
    // Resolve the stable row against the same snapshot used for the queue. A removed row is not a tap on its replacement.
    val startIndex = songs.indexOfFirst { it.id == selectedSongId }
    if (startIndex < 0) return null
    val title = libraryArtistName?.takeIf { it.isNotBlank() }
        ?: songs[startIndex].artists.firstOrNull { it.id == artistId && it.name.isNotBlank() }?.name
    return ListQueue(title = title, items = songs.map { it.toMediaMetadata() }, startIndex = startIndex)
}
