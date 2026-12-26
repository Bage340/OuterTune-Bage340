package com.dd3boh.outertune.ui.screens.playlist

import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.canReorderLocalOccurrences
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/** A displayed order is only tentative until the original snapshot is accepted by Room. */
internal class LocalPlaylistOccurrenceDrag private constructor(
    val owner: PlaylistEntity,
    val originalOccurrences: List<PlaylistSongMap>,
    val movingId: Int,
    val ticket: Any,
    val preview: PersistentList<PlaylistSong>,
    private val sourceIndex: Int,
) {
    fun matches(currentOwner: PlaylistEntity?, canonicalRows: List<PlaylistSong>): Boolean =
        currentOwner == owner && originalOccurrences.size == canonicalRows.size &&
            originalOccurrences.indices.all { originalOccurrences[it] == canonicalRows[it].map }

    fun across(fromId: Int, toId: Int): LocalPlaylistOccurrenceDrag {
        if (fromId != movingId || toId == movingId) return this
        val from = preview.indexOfFirst { it.map.id == movingId }
        val to = preview.indexOfFirst { it.map.id == toId }
        if (from < 0 || to < 0) return this
        val next = preview.removeAt(from).add(to, preview[from])
        return LocalPlaylistOccurrenceDrag(owner, originalOccurrences, movingId, ticket, next, sourceIndex)
    }

    fun releasedDestination(endingTicket: Any, released: Boolean): Int? =
        if (ticket !== endingTicket || !released) null
        else preview.indexOfFirst { it.map.id == movingId }.takeIf { it >= 0 && it != sourceIndex }

    companion object {
        fun begin(owner: PlaylistEntity?, rows: List<PlaylistSong>, movingId: Int): LocalPlaylistOccurrenceDrag? {
            val localOwner = owner?.takeIf { it.canReorderLocalOccurrences() } ?: return null
            if (rows.size < 2) return null
            val start = rows.indexOfFirst { it.map.id == movingId }
            if (start < 0 || rows.any { it.map.playlistId != localOwner.id }) return null
            return LocalPlaylistOccurrenceDrag(localOwner, rows.map { it.map }, movingId, Any(), rows.toPersistentList(), start)
        }
    }
}
