/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package com.dd3boh.outertune.viewmodels

import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.constants.AlbumFilter
import com.dd3boh.outertune.constants.AlbumFilterKey
import com.dd3boh.outertune.constants.AlbumSortDescendingKey
import com.dd3boh.outertune.constants.AlbumSortType
import com.dd3boh.outertune.constants.AlbumSortTypeKey
import com.dd3boh.outertune.constants.ArtistFilter
import com.dd3boh.outertune.constants.ArtistFilterKey
import com.dd3boh.outertune.constants.ArtistSongSortDescendingKey
import com.dd3boh.outertune.constants.ArtistSongSortType
import com.dd3boh.outertune.constants.ArtistSongSortTypeKey
import com.dd3boh.outertune.constants.ArtistSortDescendingKey
import com.dd3boh.outertune.constants.ArtistSortType
import com.dd3boh.outertune.constants.ArtistSortTypeKey
import com.dd3boh.outertune.constants.FolderSongSortType
import com.dd3boh.outertune.constants.LibrarySortDescendingKey
import com.dd3boh.outertune.constants.LibrarySortType
import com.dd3boh.outertune.constants.LibrarySortTypeKey
import com.dd3boh.outertune.constants.LocalAlbumSortDescendingKey
import com.dd3boh.outertune.constants.LocalAlbumSortTypeKey
import com.dd3boh.outertune.constants.LocalArtistSortDescendingKey
import com.dd3boh.outertune.constants.LocalArtistSortTypeKey
import com.dd3boh.outertune.constants.LocalPlaylistSortDescendingKey
import com.dd3boh.outertune.constants.LocalPlaylistSortTypeKey
import com.dd3boh.outertune.constants.LocalSongSortDescendingKey
import com.dd3boh.outertune.constants.LocalSongSortTypeKey
import com.dd3boh.outertune.constants.PlaylistFilter
import com.dd3boh.outertune.constants.PlaylistFilterKey
import com.dd3boh.outertune.constants.PlaylistSortDescendingKey
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.constants.PlaylistSortTypeKey
import com.dd3boh.outertune.constants.SongFilter
import com.dd3boh.outertune.constants.SongFilterKey
import com.dd3boh.outertune.constants.SongSortDescendingKey
import com.dd3boh.outertune.constants.SongSortType
import com.dd3boh.outertune.constants.SongSortTypeKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Album
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistFolderEntity
import com.dd3boh.outertune.db.entities.PlaylistFolderMutationStatus
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.extensions.toEnum
import com.dd3boh.outertune.models.DirectoryTree
import com.dd3boh.outertune.ui.utils.STORAGE_ROOT
import com.dd3boh.outertune.ui.utils.cacheDirectoryTree
import com.dd3boh.outertune.ui.utils.getDirectoryTree
import com.dd3boh.outertune.utils.SyncUtils
import com.dd3boh.outertune.utils.PlaylistFolders
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.numberToAlpha
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.scanners.LocalMediaScanner.Companion.refreshLocal
import com.zionhuang.innertube.YouTube
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import javax.inject.Inject

@HiltViewModel
class LibrarySongsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val database: MusicDatabase,
    private val syncUtils: SyncUtils,
) : ViewModel() {
    val allSongs = getSyncedSongs(context, database)
    val isSyncingRemoteLikedSongs = syncUtils.isSyncingRemoteLikedSongs
    val isSyncingRemoteSongs = syncUtils.isSyncingRemoteSongs

    fun syncLibrarySongs(bypassCd: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { syncUtils.syncRemoteSongs(bypassCd) }
    }

    fun syncLikedSongs(bypassCd: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { syncUtils.syncRemoteLikedSongs(bypassCd) }
    }

    private fun getSyncedSongs(context: Context, database: MusicDatabase): StateFlow<List<Song>?> {

        return context.dataStore.data
            .map {
                Triple(
                    it[SongFilterKey].toEnum(SongFilter.LIKED),
                    it[SongSortTypeKey].toEnum(SongSortType.CREATE_DATE),
                    (it[SongSortDescendingKey] != false)
                )
            }
            .distinctUntilChanged()
            .flatMapLatest { (filter, sortType, descending) ->
                when (filter) {
                    SongFilter.LIBRARY -> database.songs(sortType, descending)
                    SongFilter.LIKED -> database.likedSongs(sortType, descending)
                    SongFilter.DOWNLOADED -> database.downloadSongs(sortType, descending)
                }
            }.stateIn(viewModelScope, SharingStarted.Lazily, null)
    }
}

@HiltViewModel
class LocalLibraryViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val database: MusicDatabase,
) : ViewModel() {
    val localSongs: StateFlow<List<Song>?> = combine(
        database.allLocalSongsFlow(),
        context.dataStore.data
            .map {
                it[LocalSongSortTypeKey].toEnum(FolderSongSortType.TRACK_NUMBER) to
                        (it[LocalSongSortDescendingKey] == true)
            }
            .distinctUntilChanged()
    ) { songs, (sortType, descending) ->
        sortLocalSongs(songs, sortType, descending)
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    val localAlbums: StateFlow<List<Album>?> = context.dataStore.data
        .map {
            it[LocalAlbumSortTypeKey].toEnum(AlbumSortType.CREATE_DATE) to (it[LocalAlbumSortDescendingKey] ?: true)
        }
        .distinctUntilChanged()
        .flatMapLatest { (sortType, descending) ->
            database.albums(AlbumFilter.LIBRARY, sortType, descending, localOnly = true)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val localArtists: StateFlow<List<Artist>?> = context.dataStore.data
        .map {
            it[LocalArtistSortTypeKey].toEnum(ArtistSortType.CREATE_DATE) to (it[LocalArtistSortDescendingKey] ?: true)
        }
        .distinctUntilChanged()
        .flatMapLatest { (sortType, descending) ->
            combine(
                database.artists(ArtistFilter.LIBRARY, sortType, descending, localOnly = true),
                database.localArtistThumbnails(),
            ) { artists, thumbnails ->
                val thumbnailByArtist = thumbnails
                    .filter { it.thumbnailUrl != null }
                    .associate { it.artistId to it.thumbnailUrl }
                artists.map { artist ->
                    val fallback = thumbnailByArtist[artist.id]
                    if (artist.artist.isLocal && artist.artist.thumbnailUrl == null && fallback != null) {
                        artist.copy(artist = artist.artist.copy(thumbnailUrl = fallback))
                    } else {
                        artist
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val localPlaylists: StateFlow<List<Playlist>?> = context.dataStore.data
        .map {
            it[LocalPlaylistSortTypeKey].toEnum(PlaylistSortType.CREATE_DATE) to (it[LocalPlaylistSortDescendingKey] ?: true)
        }
        .distinctUntilChanged()
        .flatMapLatest { (sortType, descending) ->
            database.playlists(PlaylistFilter.LIBRARY, sortType, descending, variant = 0, localSongsOnly = true)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    suspend fun search(query: String): List<Song> = if (query.isBlank()) emptyList() else withContext(Dispatchers.IO) {
        database.searchSongsAllLocal(query).first()
    }

    private fun sortLocalSongs(
        songs: List<Song>,
        sortType: FolderSongSortType,
        descending: Boolean,
    ): List<Song> {
        val sorted = songs.sortedBy {
            when (sortType) {
                FolderSongSortType.CREATE_DATE -> numberToAlpha(it.song.inLibrary?.toEpochSecond(ZoneOffset.UTC) ?: -1L)
                FolderSongSortType.MODIFIED_DATE -> numberToAlpha(it.song.getDateModifiedLong() ?: -1L)
                FolderSongSortType.RELEASE_DATE -> numberToAlpha(it.song.getDateLong() ?: -1L)
                FolderSongSortType.NAME -> it.song.title.lowercase()
                FolderSongSortType.ARTIST -> it.artists.joinToString { artist -> artist.name }.lowercase()
                FolderSongSortType.PLAY_COUNT -> numberToAlpha((it.playCount?.sumOf { pc -> pc.count })?.toLong() ?: 0L)
                FolderSongSortType.TRACK_NUMBER -> numberToAlpha(it.song.trackNumber?.toLong() ?: Long.MAX_VALUE)
            }
        }
        return if (descending) sorted.reversed() else sorted
    }
}

@HiltViewModel
class LibraryFoldersViewModel @Inject constructor(
    @ApplicationContext val context: Context,
    private val database: MusicDatabase,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    val TAG = LibraryFoldersViewModel::class.simpleName.toString()
    val path = savedStateHandle.get<String>("path")?.let {
        // Navigation decodes the path argument. Retain the old separator encoding for restored routes.
        if (it.startsWith('/')) it else it.replace(';', '/')
    } ?: STORAGE_ROOT

    val localSongDirectoryTree: MutableStateFlow<DirectoryTree> = MutableStateFlow(getDirectoryTree(path))
    val localSongDtSongCount = MutableStateFlow(0)

    var uiInit = false
    var lastLocalScan = 0L

    /**
     * Trigger a scan of local directory
     */
    suspend fun getLocalSongs(dir: String? = null) {
        Log.d(TAG, "Loading folders page: ${dir ?: path}")
        val dt = refreshLocal(database, dir ?: path)
        dt.isSkeleton = false
        cacheDirectoryTree(dt)
        localSongDirectoryTree.value = dt
    }

    /**
     * Get total number of songs in directory
     */
    suspend fun getSongCount(dir: String? = null) {
        Log.d(TAG, "Loading folder song count: ${dir ?: path}")
        localSongDtSongCount.value = database.localSongCountInPath(dir ?: path).first()
    }

    suspend fun searchInDir(query: String): List<Song> = if (query.isBlank()) emptyList() else withContext(Dispatchers.IO) {
        database.searchSongsAllLocalInDir(path, query).first()
    }
}

@HiltViewModel
class LibraryArtistsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    database: MusicDatabase,
    private val syncUtils: SyncUtils,
) : ViewModel() {
    val isSyncingRemoteArtists = syncUtils.isSyncingRemoteArtists

    val allArtists = context.dataStore.data
        .map {
            Triple(
                it[ArtistFilterKey].toEnum(ArtistFilter.LIKED),
                it[ArtistSortTypeKey].toEnum(ArtistSortType.CREATE_DATE),
                it[ArtistSortDescendingKey] ?: true
            )
        }
        .distinctUntilChanged()
        .flatMapLatest { (filter, sortType, descending) ->
            database.artists(filter, sortType, descending)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    fun syncArtists(bypassCd: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { syncUtils.syncRemoteArtists(bypassCd) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            allArtists.collect { artists ->
                artists
                    ?.map { it.artist }
                    ?.filter {
                        !it.isLocal && it.isYouTubeArtist && (it.thumbnailUrl == null || Duration.between(
                            it.lastUpdateTime,
                            LocalDateTime.now()
                        ) > Duration.ofDays(10))
                    }
                    ?.forEach { artist ->
                        YouTube.artist(artist.id).onSuccess { artistPage ->
                            database.query {
                                update(artist, artistPage)
                            }
                        }
                    }
            }
        }
    }
}

@HiltViewModel
class LibraryAlbumsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    database: MusicDatabase,
    private val syncUtils: SyncUtils,
) : ViewModel() {
    val isSyncingRemoteAlbums = syncUtils.isSyncingRemoteAlbums

    val allAlbums = context.dataStore.data
        .map {
            Triple(
                it[AlbumFilterKey].toEnum(AlbumFilter.LIKED),
                it[AlbumSortTypeKey].toEnum(AlbumSortType.CREATE_DATE),
                it[AlbumSortDescendingKey] ?: true
            )
        }
        .distinctUntilChanged()
        .flatMapLatest { (filter, sortType, descending) ->
            database.albums(filter, sortType, descending)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    fun syncAlbums(bypassCd: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { syncUtils.syncRemoteAlbums(bypassCd) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            allAlbums.collect { albums ->
                albums
                    ?.filter {
                        !it.album.isLocal && it.album.songCount == 0
                    }?.forEach { album ->
                        YouTube.album(album.id).onSuccess { albumPage ->
                            database.query {
                                update(album.album, albumPage)
                            }
                        }.onFailure {
                            reportException(it)
                            if (it.message?.contains("NOT_FOUND") == true) {
                                database.query {
                                    delete(album.album)
                                }
                            }
                        }
                    }
            }
        }
    }
}

@HiltViewModel
class LibraryPlaylistsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val database: MusicDatabase,
    private val syncUtils: SyncUtils,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    val isSyncingRemotePlaylists = syncUtils.isSyncingRemotePlaylists

    val allPlaylists = context.dataStore.data
        .map {
            Triple(
                it[PlaylistFilterKey].toEnum(PlaylistFilter.LIBRARY),
                it[PlaylistSortTypeKey].toEnum(PlaylistSortType.CREATE_DATE),
                it[PlaylistSortDescendingKey] ?: true
            )
        }
        .distinctUntilChanged()
        .flatMapLatest { (filter, sortType, descending) ->
            database.playlists(filter, sortType, descending)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    private val currentPath = savedStateHandle.getStateFlow(CURRENT_PATH_KEY, PlaylistFolders.ROOT)
    private val folderMutationLock = Mutex()
    private val _folderNotice = MutableStateFlow<PlaylistFolderNotice?>(null)
    internal val folderNotice: StateFlow<PlaylistFolderNotice?> = _folderNotice
    private var nextFolderNoticeId = 0L

    val folderPage = combine(allPlaylists, database.playlistFolders(), currentPath) { playlists, folders, request ->
        if (playlists == null) return@combine null
        val paths = folders.map(PlaylistFolderEntity::path)
        val resolved = PlaylistFolders.existingPage(request, paths)
        val contents = PlaylistFolders.contents(
            parent = resolved,
            playlistPaths = playlists.map { it.playlist.path },
            folderPaths = paths,
        )
        PlaylistFolderPage(
            path = resolved,
            playlists = contents.playlistIndexes.map(playlists::get),
            folders = contents.folderPaths,
            request = request,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun navigateTo(path: String) {
        savedStateHandle[CURRENT_PATH_KEY] = PlaylistFolders.canonical(path)
    }

    fun navigateUp() = navigateTo(PlaylistFolders.parent(folderPage.value?.path ?: currentPath.value))

    internal fun repairPlaylistFolderPage(page: PlaylistFolderPage) {
        if (currentPath.value == page.request && page.path != page.request && folderPage.value == page) {
            navigateTo(page.path)
        }
    }

    internal fun acknowledgeFolderNotice(id: Long) {
        if (_folderNotice.value?.id == id) _folderNotice.value = null
    }

    fun createFolder(origin: String, name: String) = mutateFolder(origin, PlaylistFolderAction.CREATE) {
        database.createPlaylistFolderResult(origin, name)
    }

    fun renameFolder(origin: String, path: String, name: String) = mutateFolder(origin, PlaylistFolderAction.RENAME) {
        database.renamePlaylistFolderResult(path, name)
    }

    fun moveFolder(origin: String, path: String, destinationParent: String) =
        mutateFolder(origin, PlaylistFolderAction.MOVE) {
            database.movePlaylistFolderResult(path, destinationParent)
        }

    fun deleteFolder(origin: String, path: String) = mutateFolder(origin, PlaylistFolderAction.REMOVE) {
        database.deletePlaylistFolderResult(path)
    }

    private fun mutateFolder(
        origin: String,
        action: PlaylistFolderAction,
        mutation: () -> PlaylistFolderMutationStatus,
    ) {
        fun ownsOrigin(): Boolean {
            val current = folderPage.value
            return PlaylistFolders.ownsPage(origin, current?.path, current?.request, currentPath.value)
        }
        // Capture the form's owner now and validate it once more before the serial transaction starts.
        val submittedHere = ownsOrigin()
        val id = ++nextFolderNoticeId
        viewModelScope.launch {
            folderMutationLock.withLock {
                val status = if (!submittedHere || !ownsOrigin()) PlaylistFolderMutationStatus.STALE_PAGE
                else try {
                    withContext(Dispatchers.IO) { mutation() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e("PlaylistFolders", "Could not apply a virtual folder action", error)
                    PlaylistFolderMutationStatus.FAILED
                }
                _folderNotice.value = PlaylistFolderNotice(id, action, status)
            }
        }
    }

    fun syncPlaylists(bypassCd: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { syncUtils.syncRemotePlaylists(bypassCd) }
    }

    companion object {
        private const val CURRENT_PATH_KEY = "playlistFolderPath"
    }
}

internal enum class PlaylistFolderAction { CREATE, RENAME, MOVE, REMOVE }

internal data class PlaylistFolderNotice(
    val id: Long,
    val action: PlaylistFolderAction,
    val status: PlaylistFolderMutationStatus,
)

data class PlaylistFolderPage(
    val path: String,
    val playlists: List<Playlist>,
    val folders: List<String>,
    val request: String,
) {
    val canNavigateUp: Boolean
        get() = path != PlaylistFolders.ROOT
}

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel @Inject constructor(
    @ApplicationContext context: Context,
    database: MusicDatabase,
    private val syncUtils: SyncUtils
) : ViewModel() {

    val isSyncingRemoteLikedSongs = syncUtils.isSyncingRemoteLikedSongs
    val isSyncingRemoteSongs = syncUtils.isSyncingRemoteSongs
    val isSyncingRemoteAlbums = syncUtils.isSyncingRemoteAlbums
    val isSyncingRemoteArtists = syncUtils.isSyncingRemoteArtists
    val isSyncingRemotePlaylists = syncUtils.isSyncingRemotePlaylists

    var artists = database.artistsBookmarkedAsc().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    var albums = database.albumsLikedAsc().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    var playlists = database.playlistInLibraryAsc().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val allItems = context.dataStore.data
        .map {
            it[LibrarySortTypeKey].toEnum(LibrarySortType.CREATE_DATE) to (it[LibrarySortDescendingKey] != false)
        }
        .distinctUntilChanged()
        .flatMapLatest { (sortType, descending) ->
            combine(artists, albums, playlists) { artists, albums, playlists ->
                val items = artists + albums + playlists
                items.sortedBy { item ->
                    when (sortType) {
                        LibrarySortType.CREATE_DATE -> when (item) {
                            is Album -> item.album.bookmarkedAt
                            is Artist -> item.artist.bookmarkedAt
                            is Playlist -> item.playlist.bookmarkedAt
                            else -> LocalDateTime.now()
                        }

                        else -> when (item) {
                            is Album -> item.album.title.lowercase()
                            is Artist -> item.artist.name.lowercase()
                            is Playlist -> item.playlist.name.lowercase()
                            else -> ""
                        }
                    }.toString()
                }.let { if (descending) it.reversed() else it }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun syncAll(bypassCd: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { syncUtils.tryAutoSync(bypassCd) }
    }
}

@HiltViewModel
class ArtistSongsViewModel @Inject constructor(
    @ApplicationContext context: Context,
    database: MusicDatabase,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    internal val artistId = checkNotNull(savedStateHandle.get<String>("artistId"))
    val artist = database.artist(artistId)
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val songs = context.dataStore.data
        .map {
            it[ArtistSongSortTypeKey].toEnum(ArtistSongSortType.CREATE_DATE) to (it[ArtistSongSortDescendingKey]
                ?: true)
        }
        .distinctUntilChanged()
        .flatMapLatest { (sortType, descending) ->
            database.artistSongs(artistId, sortType, descending)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
}
