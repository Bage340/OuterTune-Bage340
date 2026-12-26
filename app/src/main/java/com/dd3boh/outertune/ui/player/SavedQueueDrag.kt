package com.dd3boh.outertune.ui.player

import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.playback.QueueBoard

/** The UI can preview moves, but the canonical board still owns the original order until release. */
internal class SavedQueueDrag private constructor(
    val order: QueueBoard.SavedQueueOrder,
    val movingId: Long,
    val ticket: Any,
    val preview: List<MultiQueueObject>,
    private val sourceIndex: Int,
) {
    fun across(fromId: Long, toId: Long): SavedQueueDrag {
        if (fromId != movingId || toId == movingId) return this
        val from = preview.indexOfFirst { it.id == movingId }
        val to = preview.indexOfFirst { it.id == toId }
        if (from < 0 || to < 0) return this
        val next = preview.toMutableList().apply { move(from, to) }
        return SavedQueueDrag(order, movingId, ticket, next, sourceIndex)
    }

    fun releasedDestination(endingTicket: Any, released: Boolean): Int? =
        if (ticket !== endingTicket || !released) null
        else preview.indexOfFirst { it.id == movingId }.takeIf { it >= 0 && it != sourceIndex }

    companion object {
        fun begin(order: QueueBoard.SavedQueueOrder, movingId: Long): SavedQueueDrag? {
            val source = order.cards.indexOfFirst { it.id == movingId }
            if (source < 0 || order.cards.size <= 1) return null
            return SavedQueueDrag(order, movingId, Any(), order.cards, source)
        }
    }
}
