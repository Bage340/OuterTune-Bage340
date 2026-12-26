package com.dd3boh.outertune.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

internal const val MAX_DUPLICATE_REVIEW_TRACKS = 100_000
internal const val MAX_DUPLICATE_REVIEW_CREDITS = 300_000
internal const val MAX_DUPLICATE_REVIEW_CREDITS_PER_TRACK = 100
private const val MAX_DUPLICATE_REVIEW_GROUPS = 1_000
private const val MAX_DUPLICATE_REVIEW_MEMBERS = 100
private const val DUPLICATE_DURATION_SPAN_SECONDS = 2
private val metadataWhitespace = Regex("[\\s\\p{Z}]+")

internal data class DuplicateReviewArtist(val id: String?, val name: String)

internal data class DuplicateReviewTrack(
    val id: String,
    val title: String,
    val artists: List<DuplicateReviewArtist>,
    val durationSeconds: Int,
    val isLocal: Boolean,
    val storedLocalPath: String?,
)

internal enum class DuplicateReviewReason { STORED_LOCAL_REFERENCE, METADATA_SIMILARITY }

internal data class DuplicateReviewGroup(
    val id: String,
    val reason: DuplicateReviewReason,
    val songIds: List<String>,
    val totalMemberCount: Int,
    val minDurationSeconds: Int?,
    val maxDurationSeconds: Int?,
)

internal data class DuplicateReviewResult(
    val groups: List<DuplicateReviewGroup>,
    val reviewedTrackCount: Int,
    val metadataUnreviewableTrackCount: Int,
    val omittedGroupCount: Int,
)

private data class ReviewTrack(
    val id: String,
    val title: String,
    val credits: String?,
    val duration: Int,
    val isLocal: Boolean,
    val path: String?,
)

private fun normalizeReviewMetadata(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(metadataWhitespace, " ").trim()

internal suspend fun reviewDuplicateTrackCandidates(
    tracks: List<DuplicateReviewTrack>,
    maxGroups: Int = MAX_DUPLICATE_REVIEW_GROUPS,
    maxMembersPerGroup: Int = MAX_DUPLICATE_REVIEW_MEMBERS,
): DuplicateReviewResult = withContext(Dispatchers.Default) {
    require(tracks.size <= MAX_DUPLICATE_REVIEW_TRACKS)
    require(maxGroups in 1..MAX_DUPLICATE_REVIEW_GROUPS && maxMembersPerGroup in 2..MAX_DUPLICATE_REVIEW_MEMBERS)
    currentCoroutineContext().ensureActive()
    val unique = LinkedHashMap<String, ReviewTrack>()
    var creditCount = 0L
    tracks.forEach { track ->
        currentCoroutineContext().ensureActive()
        require(track.id.isNotBlank() && track.artists.size <= MAX_DUPLICATE_REVIEW_CREDITS_PER_TRACK)
        creditCount += track.artists.size
        require(creditCount <= MAX_DUPLICATE_REVIEW_CREDITS)
        val credits = track.artists.map { artist ->
            artist.id?.takeIf { it.isNotBlank() }?.let { "id:$it" }
                ?: normalizeReviewMetadata(artist.name).takeIf { it.isNotEmpty() }?.let { "name:$it" }
        }
        val creditKey = if (credits.isEmpty() || credits.any { it == null }) null
            else credits.filterNotNull().distinct().sorted().joinToString("") { "${it.length}:$it" }
        val normalized = ReviewTrack(track.id, normalizeReviewMetadata(track.title), creditKey,
            track.durationSeconds, track.isLocal, track.storedLocalPath)
        val previous = unique.putIfAbsent(track.id, normalized)
        require(previous == null || previous == normalized) { "Conflicting review rows for one song identity" }
    }
    val groups = ArrayList<DuplicateReviewGroup>()
    var omitted = 0
    val reviewContext = currentCoroutineContext()
    fun emit(reason: DuplicateReviewReason, members: List<ReviewTrack>) {
        if (members.size < 2) return
        if (groups.size == maxGroups) {
            omitted++
            return
        }
        val ids = members.map { it.id }.sorted()
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(reason.name.toByteArray())
        ids.forEach { identity ->
            reviewContext.ensureActive()
            val bytes = identity.toByteArray()
            digest.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
            digest.update(bytes)
        }
        val knownDurations = members.asSequence().map { it.duration }.filter { it > 0 }
        groups += DuplicateReviewGroup(digest.digest().joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }, reason, ids.take(maxMembersPerGroup), members.size, knownDurations.minOrNull(), knownDurations.maxOrNull())
    }
    val pathGroups = unique.values.filter { it.isLocal && !it.path.isNullOrBlank() }.groupBy { it.path!! }
    pathGroups.toSortedMap().values.forEach { members ->
        currentCoroutineContext().ensureActive()
        emit(DuplicateReviewReason.STORED_LOCAL_REFERENCE, members)
    }
    val reviewable = unique.values.filter { it.title.isNotEmpty() && it.credits != null && it.duration > 0 }
    val metadataGroups = reviewable.groupBy { it.title to it.credits!! }
    metadataGroups.entries.sortedWith(compareBy({ it.key.first }, { it.key.second })).forEach { entry ->
        currentCoroutineContext().ensureActive()
        val ordered = entry.value.sortedWith(compareBy(ReviewTrack::duration, ReviewTrack::id))
        var cluster = ArrayList<ReviewTrack>()
        ordered.forEach { track ->
            currentCoroutineContext().ensureActive()
            if (cluster.isNotEmpty() && track.duration.toLong() - cluster.first().duration > DUPLICATE_DURATION_SPAN_SECONDS) {
                emit(DuplicateReviewReason.METADATA_SIMILARITY, cluster)
                cluster = ArrayList()
            }
            cluster += track
        }
        emit(DuplicateReviewReason.METADATA_SIMILARITY, cluster)
    }
    currentCoroutineContext().ensureActive()
    DuplicateReviewResult(groups, unique.size, unique.size - reviewable.size, omitted)
}
