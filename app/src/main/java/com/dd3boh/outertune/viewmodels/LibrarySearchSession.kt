package com.dd3boh.outertune.viewmodels

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.dd3boh.outertune.utils.literalLikePattern

/** The external query owner is the particular open Library search, not its retained view model. */
internal data class LibrarySearchInput(val text: String, val owner: Any, val revision: Long)

internal data class LibrarySearchRequest(
    val input: LibrarySearchInput? = null,
    val filter: LocalFilter = LocalFilter.ALL,
    val retryRevision: Long = 0,
)

enum class LocalFilter { ALL, SONG, ALBUM, ARTIST, PLAYLIST }

internal enum class LibrarySearchPhase { IDLE, SEARCHING, READY, FAILED }

/** This helper gates only the local Library search; other DAO glyph/wildcard contracts remain unchanged. */
internal fun literalLibraryPattern(query: String): String = literalLikePattern(query)

internal fun <T> distinctLibraryRows(rows: List<T>, group: (T) -> LocalFilter, id: (T) -> String):
    Map<LocalFilter, List<T>> = rows.distinctBy { group(it) to id(it) }.groupBy(group)

internal class LibrarySearchSession {
    private val current = MutableStateFlow(LibrarySearchRequest())
    val request = current.asStateFlow()

    fun submit(input: LibrarySearchInput) {
        current.update { if (it.input == input) it else it.copy(input = input, retryRevision = 0) }
    }

    fun stop(input: LibrarySearchInput) {
        current.update { if (it.input == input) it.copy(input = null, retryRevision = 0) else it }
    }

    fun choose(filter: LocalFilter) {
        current.update { if (it.filter == filter) it else it.copy(filter = filter, retryRevision = 0) }
    }

    fun retry(old: LibrarySearchRequest) {
        current.update {
            if (it == old && it.input?.text?.isNotEmpty() == true) it.copy(retryRevision = it.retryRevision + 1) else it
        }
    }

    fun accepts(answer: LibrarySearchRequest): Boolean = answer.input != null && current.value == answer
}
