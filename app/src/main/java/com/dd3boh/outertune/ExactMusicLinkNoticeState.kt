package com.dd3boh.outertune

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-facing, typed exact-link result; never retain an external identifier,
 * exception, response body, account state or playback data.
 */
internal enum class ExactMusicLinkNotice {
    INVALID,
    NOT_FOUND,
    CATALOG_UNAVAILABLE,
    INCOMPLETE,
    PLAYER_NOT_READY,
    QUEUE_FULL,
    TIMEOUT,
    CONNECTION,
    REQUEST_FAILED,
}

internal class ExactMusicLinkNoticeState(
    initial: ExactMusicLinkNotice? = null,
) {
    private val currentNotice = MutableStateFlow(initial)
    val visibleFlow = currentNotice.asStateFlow()
    val visible: ExactMusicLinkNotice?
        get() = currentNotice.value

    private var currentRequest: Any? = null

    /** Main-thread, one ticket per normal exact-link request. No timers or replay. */
    fun begin(): (ExactMusicLinkNotice) -> Unit {
        val request = Any()
        currentRequest = request
        currentNotice.value = null
        return { result ->
            if (currentRequest === request) currentNotice.value = result
        }
    }

    /** Back/OK are explicit; a late completion must not reopen the dismissed notice. */
    fun dismiss() {
        currentRequest = null
        currentNotice.value = null
    }

    fun savedCategory(): String? = visible?.name

    companion object {
        fun restore(savedCategory: String?): ExactMusicLinkNoticeState =
            ExactMusicLinkNoticeState(
                ExactMusicLinkNotice.entries.firstOrNull { it.name == savedCategory },
            )
    }
}
