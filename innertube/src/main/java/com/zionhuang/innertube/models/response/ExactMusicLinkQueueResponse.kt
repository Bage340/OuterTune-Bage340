package com.zionhuang.innertube.models.response

import com.zionhuang.innertube.models.Album
import com.zionhuang.innertube.models.Artist
import com.zionhuang.innertube.models.Badges
import com.zionhuang.innertube.models.Runs
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.oddElements
import com.zionhuang.innertube.models.splitBySeparator
import com.zionhuang.innertube.utils.parseTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** A result about the linked catalog record, never about whether its audio is playable. */
sealed interface ExactMusicLinkMetadata {
    data class Found(val song: SongItem) : ExactMusicLinkMetadata
    data object NotFound : ExactMusicLinkMetadata
    data object Unavailable : ExactMusicLinkMetadata
    data object Incomplete : ExactMusicLinkMetadata
    data object InvalidLink : ExactMusicLinkMetadata
}

/** A narrow projection of the existing queue response for a single explicit watch link. */
@Serializable
internal data class ExactMusicLinkQueueResponse(val queueDatas: List<Entry>? = null) {
    @Serializable
    data class Entry(val content: Content? = null)

    @Serializable
    data class Content(val playlistPanelVideoRenderer: Record? = null)

    @Serializable
    data class Record(
        val videoId: String? = null,
        val title: Runs? = null,
        val lengthText: Runs? = null,
        val longBylineText: Runs? = null,
        val shortBylineText: Runs? = null,
        val thumbnail: Artwork? = null,
        val badges: List<Badges>? = null,
        val unplayableText: JsonElement? = null,
        val isPlayable: Boolean? = null,
        val navigationEndpoint: Navigation? = null,
    ) {
        val watchId: String? get() = navigationEndpoint?.watchEndpoint?.videoId
        val explicitlyUnavailable: Boolean
            get() = isPlayable == false || (unplayableText != null && unplayableText != JsonNull)

        fun asExactSong(id: String): SongItem? {
            val name = title?.runs.orEmpty().joinToString("") { it.text }.trim().takeIf { it.isNotEmpty() }
                ?: return null
            val longByline = longBylineText?.runs?.splitBySeparator().orEmpty()
            val byline = longByline.firstOrNull().orEmpty().ifEmpty {
                shortBylineText?.runs?.splitBySeparator()?.firstOrNull().orEmpty()
            }
            val artists = byline.oddElements().mapNotNull { run ->
                run.text.trim().takeIf { it.isNotEmpty() }?.let {
                    Artist(name = it, id = run.navigationEndpoint?.browseEndpoint?.browseId)
                }
            }
            val album = longByline.getOrNull(1)?.firstOrNull()?.let { run ->
                run.navigationEndpoint?.browseEndpoint?.browseId?.let { Album(name = run.text, id = it) }
            }
            val duration = lengthText?.runs?.firstOrNull()?.text?.parseTime()?.takeIf { it > 0 }
            val thumbnail = thumbnail?.thumbnails?.lastOrNull { !it.url.isNullOrBlank() }?.url.orEmpty()
            // Incomplete display fields are not a denial. Require the exact ordinary watch target
            // when relaxing the old completeness rule; never create a target from the request.
            if ((artists.isEmpty() || duration == null || thumbnail.isEmpty()) && watchId != id) return null
            return SongItem(
                id = id, title = name, artists = artists, album = album, duration = duration,
                thumbnail = thumbnail,
                explicit = badges.orEmpty().any { it.musicInlineBadgeRenderer?.icon?.iconType == "MUSIC_EXPLICIT_BADGE" },
            )
        }
    }

    @Serializable
    data class Navigation(val watchEndpoint: Watch? = null)

    @Serializable
    data class Watch(val videoId: String? = null)

    @Serializable
    data class Artwork(val thumbnails: List<Image> = emptyList())

    @Serializable
    data class Image(val url: String? = null)

    fun selectExact(videoId: String): ExactMusicLinkMetadata {
        if (!validExactMusicLinkId(videoId)) return ExactMusicLinkMetadata.InvalidLink
        val entries = queueDatas ?: return ExactMusicLinkMetadata.Incomplete
        if (entries.isEmpty()) return ExactMusicLinkMetadata.NotFound
        val records = entries.mapNotNull { it.content?.playlistPanelVideoRenderer }
        val exact = records.filter { it.videoId == videoId }
        if (exact.any { it.explicitlyUnavailable }) return ExactMusicLinkMetadata.Unavailable
        // A contradictory ordinary watch target or an exact target without recording identity
        // is not a substitute. Retain the current player rather than acting on ambiguous data.
        if (exact.any { it.watchId != null && it.watchId != videoId } ||
            records.any { it.watchId == videoId && it.videoId != videoId }
        ) return ExactMusicLinkMetadata.Incomplete
        if (exact.isEmpty()) {
            return if (records.none { it.videoId?.let(::validExactMusicLinkId) == true }) {
                ExactMusicLinkMetadata.Incomplete
            } else {
                ExactMusicLinkMetadata.NotFound
            }
        }
        return exact.firstNotNullOfOrNull { it.asExactSong(videoId) }
            ?.let { ExactMusicLinkMetadata.Found(it) } ?: ExactMusicLinkMetadata.Incomplete
    }
}

private val exactMusicLinkId = Regex("[A-Za-z0-9_-]{11}")

internal fun validExactMusicLinkId(id: String): Boolean = exactMusicLinkId.matches(id)
