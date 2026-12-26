package com.dd3boh.outertune.lyrics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class LyricsSyncController(
    private val scope: CoroutineScope,
    private val sync: DownloadedLyricsSync,
) {
    private val lock = Any()
    private var job: Job? = null
    private val mutableProgress = MutableStateFlow(LyricsSyncProgress())
    val progress = mutableProgress.asStateFlow()

    fun start(): Boolean = synchronized(lock) {
        if (job?.isCompleted == false) return false
        mutableProgress.value = LyricsSyncProgress(phase = LyricsSyncPhase.DISCOVERING)
        val next = scope.launch(start = CoroutineStart.LAZY) {
            sync.run { mutableProgress.value = it }
        }
        job = next
        next.invokeOnCompletion { cause ->
            synchronized(lock) {
                if (job === next && cause is CancellationException) {
                    mutableProgress.value = mutableProgress.value.copy(phase = LyricsSyncPhase.CANCELLED, currentTitle = null)
                }
            }
        }
        next.start()
        true
    }

    fun onScreenDisposed(changingConfiguration: Boolean) {
        if (!changingConfiguration) cancel()
    }

    fun cancel() = synchronized(lock) { job?.cancel() }
}
