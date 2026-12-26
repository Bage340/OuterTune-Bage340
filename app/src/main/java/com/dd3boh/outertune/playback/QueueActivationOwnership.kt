package com.dd3boh.outertune.playback

/** Main-looper ticket: an older result cannot start playback after the user's latest intent. */
internal class QueueActivationOwnership {
    private var current = 0L
    fun issue(): Long = ++current
    fun invalidate() { current++ }
    fun isCurrent(ticket: Long): Boolean = current == ticket
}

internal enum class QueueActivationChoice {
    KEEP_CURRENT_INTENT,
    USE_OWNED_PRELOAD,
    USE_RESOLVED_ITEMS,
}

internal fun queueActivationChoice(hasResolvedItems: Boolean, ownsActivePreload: Boolean): QueueActivationChoice =
    when {
        hasResolvedItems -> QueueActivationChoice.USE_RESOLVED_ITEMS
        ownsActivePreload -> QueueActivationChoice.USE_OWNED_PRELOAD
        else -> QueueActivationChoice.KEEP_CURRENT_INTENT
    }
