package com.dd3boh.outertune.utils

import com.dd3boh.outertune.db.MusicDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal suspend fun MusicDatabase.loadDuplicateReviewSnapshot(
    maxTracks: Int = MAX_DUPLICATE_REVIEW_TRACKS,
): List<DuplicateReviewTrack> = withContext(Dispatchers.IO) {
    require(maxTracks in 1..MAX_DUPLICATE_REVIEW_TRACKS)
    withTransferTransaction {
        currentCoroutineContext().ensureActive()
        val songs = duplicateReviewSongs(maxTracks + 1)
        require(songs.size <= maxTracks) { "Duplicate review track budget exceeded" }
        val credits = HashMap<String, MutableList<DuplicateReviewArtist>>()
        var remainingCredits = MAX_DUPLICATE_REVIEW_CREDITS
        songs.map { it.id }.chunked(900).forEach { ids ->
            currentCoroutineContext().ensureActive()
            val rows = duplicateReviewCredits(ids, remainingCredits + 1)
            require(rows.size <= remainingCredits) { "Duplicate review credit budget exceeded" }
            remainingCredits -= rows.size
            rows.forEach { row ->
                currentCoroutineContext().ensureActive()
                val artists = credits.getOrPut(row.songId) { ArrayList() }
                require(artists.size < MAX_DUPLICATE_REVIEW_CREDITS_PER_TRACK) { "Duplicate review per-track credit budget exceeded" }
                artists += DuplicateReviewArtist(row.artistId, row.name)
            }
        }
        songs.map { song ->
            currentCoroutineContext().ensureActive()
            DuplicateReviewTrack(song.id, song.title, credits[song.id]?.toList().orEmpty(),
                song.duration, song.isLocal, song.localPath)
        }
    }
}
