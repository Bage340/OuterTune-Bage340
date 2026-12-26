package com.zionhuang.innertube.models.response

import kotlinx.serialization.Serializable

@Serializable
data class EditPlaylistResponse(
    val status: String? = null,
    val playlistEditResults: List<PlaylistEditResult>? = null,
) {
    fun confirmedAdditions(requestedVideoIds: List<String>): List<PlaylistAddedVideo> {
        check(status == "STATUS_SUCCEEDED") { "Playlist edit was not confirmed" }
        val additions = checkNotNull(playlistEditResults) { "Playlist edit acknowledgement is missing" }
            .map { checkNotNull(it.playlistEditVideoAddedResultData) { "Playlist addition acknowledgement is missing" } }
        check(additions.size == requestedVideoIds.size) { "Playlist addition acknowledgement count differs" }
        check(additions.map { it.videoId } == requestedVideoIds) { "Playlist addition acknowledgement order differs" }
        check(additions.all { !it.setVideoId.isNullOrBlank() }) { "Playlist membership identity is missing" }
        check(additions.map { it.setVideoId }.distinct().size == additions.size) { "Playlist membership identities are repeated" }
        return additions.map { PlaylistAddedVideo(checkNotNull(it.videoId), checkNotNull(it.setVideoId)) }
    }
}

@Serializable
data class PlaylistEditResult(val playlistEditVideoAddedResultData: PlaylistAddedVideoData? = null)

@Serializable
data class PlaylistAddedVideoData(val videoId: String? = null, val setVideoId: String? = null)

data class PlaylistAddedVideo(val videoId: String, val setVideoId: String)
