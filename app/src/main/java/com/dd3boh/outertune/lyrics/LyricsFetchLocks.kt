package com.dd3boh.outertune.lyrics

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class LyricsFetchLocks {
    private class Entry(val mutex: Mutex = Mutex(), var callers: Int = 0)

    private val entries = HashMap<String, Entry>()

    val retainedKeys: Int
        get() = synchronized(entries) { entries.size }

    suspend fun <Result> withLock(mediaId: String, block: suspend () -> Result): Result {
        val entry = synchronized(entries) {
            entries.getOrPut(mediaId) { Entry() }.also { it.callers++ }
        }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(entries) {
                entry.callers--
                if (entry.callers == 0) entries.remove(mediaId)
            }
        }
    }
}
