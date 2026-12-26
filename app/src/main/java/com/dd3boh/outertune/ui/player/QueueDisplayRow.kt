package com.dd3boh.outertune.ui.player

internal sealed interface QueueOccurrenceIdentity

internal data class QueueTimelineOccurrence(val uid: Any) : QueueOccurrenceIdentity

internal class QueueDetachedOccurrence(private val item: Any) : QueueOccurrenceIdentity {
    override fun equals(other: Any?): Boolean = other is QueueDetachedOccurrence && item === other.item
    override fun hashCode(): Int = System.identityHashCode(item)
}

internal data class QueueRowOccurrence(val mediaId: String, val identity: QueueOccurrenceIdentity)

internal data class QueueDisplayRow<T>(val originalIndex: Int, val occurrence: QueueRowOccurrence, val item: T) {
    // Compose needs a saveable key. The action scope and live UID, not this UI index alone, authorize row actions.
    val key: String get() = "queue-window:$originalIndex"
}

internal data class QueueDragMove(val scope: Any, val from: Int, val to: Int)

internal fun resolveQueueRowIndex(
    row: QueueDisplayRow<*>,
    ownerAndViewCurrent: Boolean,
    liveOccurrenceAt: (Int) -> QueueRowOccurrence?,
): Int? =
    row.originalIndex.takeIf { ownerAndViewCurrent && it >= 0 && liveOccurrenceAt(it) == row.occurrence }

internal fun mayEditQueueRows(
    searching: Boolean,
    selecting: Boolean,
    detached: Boolean,
    locked: Boolean,
    completeTimeline: Boolean,
): Boolean = !searching && !selecting && !detached && !locked && completeTimeline
