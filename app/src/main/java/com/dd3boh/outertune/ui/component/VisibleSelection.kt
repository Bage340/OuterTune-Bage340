package com.dd3boh.outertune.ui.component

internal data class VisibleSelectionScope(val owner: String, val query: String?)

// A return to the same query still creates a different request; old completions are not current.
internal class VisibleRowsRequest(val scope: VisibleSelectionScope)

internal class VisibleRowsResult<T>(private val request: VisibleRowsRequest, private val rows: List<T>) {
    fun rowsFor(activeRequest: VisibleRowsRequest): List<T> =
        if (request === activeRequest) rows else emptyList()
}

internal class VisibleSelection<T>(private val rows: List<T>, private val keyOf: (T) -> String) {
    val size: Int get() = rows.size

    fun allKeys(): List<String> = rows.map(keyOf)

    fun selectedRows(keys: Collection<String>): List<T> {
        if (keys.isEmpty() || rows.isEmpty()) return emptyList()
        val wanted = keys.toHashSet()
        return rows.filter { keyOf(it) in wanted }
    }
}

internal fun playlistOccurrenceKey(entryId: Int): String = "entry:$entryId"
