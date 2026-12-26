package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Album
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.db.entities.LocalItem
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

internal data class LibrarySearchResult(
    val key: LibrarySearchRequest,
    val phase: LibrarySearchPhase,
    val items: Map<LocalFilter, List<LocalItem>> = emptyMap(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LocalSearchViewModel @Inject constructor(
    private val database: MusicDatabase,
) : ViewModel() {
    private val session = LibrarySearchSession()
    internal val request = session.request
    internal val result = request.flatMapLatest(::lookup)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null)

    internal fun submit(input: LibrarySearchInput) = session.submit(input)
    internal fun stop(input: LibrarySearchInput) = session.stop(input)
    internal fun choose(filter: LocalFilter) = session.choose(filter)

    internal fun accepts(result: LibrarySearchResult): Boolean =
        result.phase == LibrarySearchPhase.READY && session.accepts(result.key) && this.result.value === result

    internal fun retry(failed: LibrarySearchResult) {
        if (failed.phase == LibrarySearchPhase.FAILED && result.value === failed) session.retry(failed.key)
    }

    private fun lookup(request: LibrarySearchRequest): Flow<LibrarySearchResult?> {
        val text = request.input?.text
        if (text.isNullOrEmpty()) return flowOf(LibrarySearchResult(request, LibrarySearchPhase.IDLE))
        return flow {
            emit(LibrarySearchResult(request, LibrarySearchPhase.SEARCHING))
            delay(DEBOUNCE_MS)
            val literal = literalLibraryPattern(text)
            val rows = when (request.filter) {
                LocalFilter.ALL -> combine(
                    database.searchLibrarySongs(literal, PREVIEW_SIZE),
                    database.searchLibraryAlbums(literal, PREVIEW_SIZE),
                    database.searchLibraryArtists(literal, PREVIEW_SIZE),
                    database.searchLibraryArtistSongs(literal, PREVIEW_SIZE),
                    database.searchLibraryPlaylists(literal, PREVIEW_SIZE),
                ) { songs, albums, artists, artistSongs, playlists ->
                    songs + albums + artists + artistSongs + playlists
                }
                LocalFilter.SONG -> combine(
                    database.searchLibrarySongs(literal),
                    database.searchLibraryArtistSongs(literal),
                ) { songs, artistSongs -> songs + artistSongs }
                LocalFilter.ALBUM -> database.searchLibraryAlbums(literal)
                LocalFilter.ARTIST -> database.searchLibraryArtists(literal)
                LocalFilter.PLAYLIST -> database.searchLibraryPlaylists(literal)
            }
            emitAll(rows.map { matches ->
                LibrarySearchResult(
                    request, LibrarySearchPhase.READY,
                    distinctLibraryRows(matches, group = ::libraryRowType, id = { it.id }),
                )
            })
        }.catch { emit(LibrarySearchResult(request, LibrarySearchPhase.FAILED)) }
    }

    private fun libraryRowType(item: LocalItem): LocalFilter = when (item) {
        is Song -> LocalFilter.SONG
        is Album -> LocalFilter.ALBUM
        is Artist -> LocalFilter.ARTIST
        is Playlist -> LocalFilter.PLAYLIST
    }

    private companion object {
        const val PREVIEW_SIZE = 3
        const val DEBOUNCE_MS = 300L
    }
}
