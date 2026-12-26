package com.dd3boh.outertune.viewmodels

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.constants.SongSortDescendingKey
import com.dd3boh.outertune.constants.SongSortType
import com.dd3boh.outertune.constants.SongSortTypeKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.extensions.toEnum
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.utils.dataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

internal data class OfflineDownloadPlaylist(
    val ready: List<Song>,
    val unavailableCount: Int,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AutoPlaylistViewModel @Inject constructor(
    @ApplicationContext context: Context,
    database: MusicDatabase,
    savedStateHandle: SavedStateHandle,
    private val downloadUtil: DownloadUtil,
) : ViewModel() {
    val playlistId = savedStateHandle.get<String>("playlistId")!!
    internal val verifyOfflineDownloads = playlistId == "downloaded" && BuildConfig.FLAVOR.startsWith("preview")
    private val offlineRefresh = MutableStateFlow(0L)

    val thumbnail: StateFlow<ImageVector> = MutableStateFlow(
        when (playlistId) {
            "liked" -> Icons.Rounded.Favorite
            "downloaded" -> Icons.Rounded.CloudDownload
            else -> Icons.AutoMirrored.Rounded.QueueMusic
        }
    ).asStateFlow()

    private val registeredSongs = context.dataStore.data
        .map {
            it[SongSortTypeKey].toEnum(SongSortType.CREATE_DATE) to (it[SongSortDescendingKey] ?: true)
        }
        .distinctUntilChanged()
        .flatMapLatest { (sortType, descending) ->
            when (playlistId) {
                "liked" -> database.likedSongs(sortType, descending)
                "downloaded" -> database.downloadSongs(sortType, descending)
                else -> MutableStateFlow(emptyList())
            }
        }

    val songs: StateFlow<List<Song>> = if (verifyOfflineDownloads) MutableStateFlow(emptyList<Song>()).asStateFlow()
    else registeredSongs.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    internal val offlineDownloads: StateFlow<OfflineDownloadPlaylist?> = if (verifyOfflineDownloads) {
        combine(registeredSongs, downloadUtil.downloadManagementChanges, offlineRefresh) { rows, _, _ -> rows }
            .mapLatest { rows ->
                val readyIds = readOfflineIds(rows.mapTo(linkedSetOf()) { it.id })
                val ready = rows.filter { it.id in readyIds.orEmpty() }
                OfflineDownloadPlaylist(ready, unavailableCount = rows.size - ready.size)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0, replayExpirationMillis = 0), null)
    } else MutableStateFlow<OfflineDownloadPlaylist?>(null).asStateFlow()

    internal fun refreshOfflineDownloads() {
        offlineRefresh.update { it + 1 }
    }

    internal suspend fun readOfflineIds(candidates: Set<String>): Set<String>? = try {
        downloadUtil.readyOfflinePlaylistIds(candidates)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // A temporary read error is not an empty library and never authorizes an action.
        null
    }
}
