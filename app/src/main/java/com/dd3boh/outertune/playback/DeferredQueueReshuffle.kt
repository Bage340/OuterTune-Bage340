package com.dd3boh.outertune.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class DeferredQueueReshuffle(
    private val scope: CoroutineScope,
    private val awaitPlayerEvents: suspend () -> Unit = { delay(200) },
) {
    private var generation = 0L
    private var pending: Job? = null

    fun invalidate() {
        generation++
        pending?.cancel()
        pending = null
    }

    fun request(isCurrent: () -> Boolean, reshuffle: () -> Unit) {
        invalidate()
        val ticket = generation
        pending = scope.launch {
            try {
                awaitPlayerEvents()
                if (ticket == generation && isCurrent()) reshuffle()
            } finally {
                if (ticket == generation) pending = null
            }
        }
    }
}
