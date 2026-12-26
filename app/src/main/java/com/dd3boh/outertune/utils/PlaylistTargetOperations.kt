package com.dd3boh.outertune.utils

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex

internal class PlaylistTargetBusyException : IllegalStateException("Playlist operation is already running")

internal const val REMOTE_PLAYLIST_LIBRARY_TARGET = "library:remote"

internal fun playlistTargetKey(browseId: String?, playlistId: String): String =
    browseId?.let { "remote:${it.removePrefix("VL")}" } ?: "local:$playlistId"

internal class PlaylistTargetOperations {
    private class Entry(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val targets = mutableMapOf<String, Entry>()

    suspend fun <T> withTarget(target: String, wait: Boolean = true, operation: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        val entry = synchronized(targets) { targets.getOrPut(target) { Entry() }.also { it.users++ } }
        var locked = false
        try {
            if (wait) entry.mutex.lock()
            else if (!entry.mutex.tryLock()) throw PlaylistTargetBusyException()
            locked = true
            return operation()
        } finally {
            if (locked) entry.mutex.unlock()
            synchronized(targets) {
                entry.users--
                if (entry.users == 0) targets.remove(target)
            }
        }
    }
}

internal val playlistTargetOperations = PlaylistTargetOperations()
