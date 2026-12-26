package com.dd3boh.outertune.transfer

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class ForeignHistoryReview(
    val found: Int,
    val available: Int,
    val alreadyImported: Int,
    val missingTrack: Int,
    val repeated: Int,
) {
    companion object {
        val Empty = ForeignHistoryReview(0, 0, 0, 0, 0)
    }
}

/** A bounded snapshot of the history rows and track categories the user can actually review. */
class ForeignHistoryAuthority private constructor(
    private val rows: List<ForeignHistoryRow>,
    private val admission: ByteArray,
    private val counts: IntArray,
    private val alreadyImported: Int,
    private val repeated: Int,
) {
    internal fun review(library: Boolean, playlists: Boolean): ForeignHistoryReview {
        val available = counts[ExistingTrack] +
            (if (library) counts[LibraryTrack] else 0) +
            (if (playlists) counts[PlaylistTrack] else 0) +
            (if (library || playlists) counts[EitherCategory] else 0)
        return ForeignHistoryReview(rows.size, available, alreadyImported, rows.size - available - alreadyImported - repeated, repeated)
    }

    internal fun selected(library: Boolean, playlists: Boolean): List<ForeignHistoryRow> {
        val mode = (if (library) LibraryTrack else 0) or (if (playlists) PlaylistTrack else 0)
        return buildList {
            rows.forEachIndexed { index, row ->
                val flags = admission[index].toInt()
                if (flags == ExistingTrack || (flags > 0 && (flags and mode) != 0)) add(row)
            }
        }
    }

    internal companion object {
        private const val Excluded = -1
        private const val MissingTrack = 0
        private const val LibraryTrack = 1
        private const val PlaylistTrack = 2
        private const val EitherCategory = 3
        private const val ExistingTrack = 4

        internal suspend fun capture(
            rows: List<ForeignHistoryRow>,
            existingTracks: Set<String>,
            conflictingLocalIds: Set<String>,
            existingEventKeys: Set<String>,
            reviewed: StagedTransfer,
        ): ForeignHistoryAuthority {
            val owner = currentCoroutineContext()
            val needed = rows.asSequence().mapTo(HashSet()) { it.songId }
            fun eligibleIds(tracks: Sequence<StagedTrack>) = tracks.filter { row ->
                owner.ensureActive()
                // A duplicate occurrence in this full review can become the first occurrence
                // when the user turns off the other category. Keep both category routes.
                row.track.source == TrackSource.YOUTUBE && row.track.stableId in needed &&
                    row.disposition != TransferDisposition.UNRESOLVED
            }.mapTo(HashSet()) { it.track.stableId }
            val library = eligibleIds(reviewed.library.asSequence())
            val playlists = eligibleIds(reviewed.playlists.asSequence().flatMap { it.tracks.asSequence() })
            val admission = ByteArray(rows.size)
            val counts = IntArray(ExistingTrack + 1)
            val observed = HashSet<String>()
            var prior = 0
            var repeated = 0
            rows.forEachIndexed { index, row ->
                owner.ensureActive()
                val mode = when {
                    !observed.add(row.sourceKey) -> { repeated++; Excluded }
                    row.sourceKey in existingEventKeys -> { prior++; Excluded }
                    row.songId in conflictingLocalIds -> MissingTrack
                    row.songId in existingTracks -> ExistingTrack
                    else -> (if (row.songId in library) LibraryTrack else 0) or
                        (if (row.songId in playlists) PlaylistTrack else 0)
                }
                admission[index] = mode.toByte()
                if (mode >= 0) counts[mode]++
            }
            return ForeignHistoryAuthority(rows, admission, counts, prior, repeated)
        }
    }
}
