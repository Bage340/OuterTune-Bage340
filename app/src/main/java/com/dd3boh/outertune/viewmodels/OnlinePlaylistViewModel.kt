package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.utils.reportException
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

@HiltViewModel
class OnlinePlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    database: MusicDatabase
) : ViewModel() {
    private val playlistId = savedStateHandle.get<String>("playlistId")!!

    val playlist = MutableStateFlow<PlaylistItem?>(null)
    val playlistSongs = MutableStateFlow<List<SongItem>>(emptyList())
    var continuation: String? = null
    private val continuationMutex = Mutex()
    private val consumedContinuations = mutableSetOf<String>()
    val dbPlaylist = database.playlistByBrowseId(playlistId)
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    val isLoading = MutableStateFlow(false)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            isLoading.value = true
            YouTube.playlist(playlistId)
                .onSuccess { playlistPage ->
                    playlist.value = playlistPage.playlist
                    playlistSongs.value = playlistPage.songs
                    continuation = playlistPage.songsContinuation
                }.onFailure {
                    reportException(it)
                }
            isLoading.value = false
        }
    }

    fun loadMoreSongs() {
        continuation?.let {
            viewModelScope.launch(Dispatchers.IO) {
                isLoading.value = true
                try {
                    getContinuation(it)
                } finally {
                    isLoading.value = false
                }
            }
        }
    }

    fun loadRemainingSongs() {
        viewModelScope.launch(Dispatchers.IO) {
            isLoading.value = true
            try {
                while (true) {
                    val token = continuation ?: break
                    if (!getContinuation(token)) break
                }
            } finally {
                isLoading.value = false
            }
        }
    }

    suspend fun getContinuation(continuation: String): Boolean = continuationMutex.withLock {
        if (continuation != this.continuation || continuation in consumedContinuations) return@withLock false
        val continuationPage = YouTube.playlistContinuation(continuation).getOrElse { e ->
            if (e is CancellationException) throw e
            reportException(e)
            return@withLock false
        }
        val next = continuationPage.continuation
        if (!continuationPage.snapshotComplete || next != null &&
            (next.isBlank() || next == continuation || next in consumedContinuations)) {
            reportException(IllegalStateException("Incomplete or repeated playlist continuation"))
            return@withLock false
        }
        playlistSongs.value = playlistSongs.value + continuationPage.songs
        consumedContinuations += continuation
        this.continuation = continuationPage.continuation
        true
    }
}
