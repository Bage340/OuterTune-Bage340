package com.dd3boh.outertune.viewmodels

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.constants.ArtistSongSortType
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.utils.reportException
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.pages.ArtistPage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val CATALOG_CHOICE = "artistCatalogChoice"

private sealed interface ArtistRecord {
    data object Loading : ArtistRecord
    data class Ready(val artist: Artist?) : ArtistRecord
}

private val WhileArtistVisible = SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0)

@HiltViewModel
class ArtistViewModel @Inject constructor(
    database: MusicDatabase,
    private val savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val artistId = checkNotNull(savedStateHandle.get<String>("artistId"))
    private val artistRecord = database.artist(artistId)
        .map<Artist?, ArtistRecord> { ArtistRecord.Ready(it) }
        .stateIn(viewModelScope, WhileArtistVisible, ArtistRecord.Loading)
    val libraryArtist = artistRecord.map { (it as? ArtistRecord.Ready)?.artist }
        .stateIn(viewModelScope, WhileArtistVisible, null)
    val librarySongs = database.artistSongs(artistId, ArtistSongSortType.CREATE_DATE, descending = true)
        .stateIn(viewModelScope, WhileArtistVisible, emptyList())
    val libraryAlbums = database.artistAlbumsPreview(artistId)
        .stateIn(viewModelScope, WhileArtistVisible, emptyList())

    private var choice = savedStateHandle.get<String>(CATALOG_CHOICE)?.let { saved ->
        ArtistCatalogChoice.entries.firstOrNull { it.name == saved }
    } ?: ArtistCatalogChoice.AUTO
    internal val artistCatalogContext = YouTube.artistCatalogContextGeneration
    private val catalog = ArtistCatalogController<ArtistPage>(
        artistId = artistId,
        scope = viewModelScope,
        initialChoice = choice,
        currentBrowseGeneration = { artistCatalogContext.value },
        load = { id, epoch -> YouTube.artist(id, expectedArtistContext = epoch) },
        onFailure = ::reportException,
    )
    internal val catalogPresentation = catalog.presentation
    private var visibleGeneration = 0L

    internal suspend fun collectVisibleCatalog() {
        val token = ++visibleGeneration
        // Don't admit a request from a previous visibility/network snapshot at re-entry.
        catalog.updateEnvironment(ArtistCatalogEnvironment())
        catalog.setVisible(true)
        try {
            val remoteIdentity = isRemoteArtistCatalogId(artistId)
            val network = if (remoteIdentity) artistValidatedNetwork(context) else flowOf(false)
            val generation: Flow<Long?> = if (remoteIdentity) artistCatalogContext else flowOf(null)
            combine(artistRecord, librarySongs, libraryAlbums, network, generation) { row, songs, albums, validated, epoch ->
                val ready = row as? ArtistRecord.Ready
                ArtistCatalogEnvironment(
                    artistRead = ready != null,
                    databaseArtistIsLocal = ready?.artist?.artist?.isLocal,
                    hasLibraryContent = ready?.artist != null || songs.isNotEmpty() || albums.isNotEmpty(),
                    validatedNetwork = validated,
                    browseContextGeneration = epoch,
                )
            }.distinctUntilChanged().collect {
                if (visibleGeneration == token) catalog.updateEnvironment(it)
            }
        } finally {
            if (visibleGeneration == token) catalog.setVisible(false)
        }
    }

    internal fun useLibrary(value: Boolean) {
        choice = if (value) ArtistCatalogChoice.LIBRARY else ArtistCatalogChoice.ONLINE
        savedStateHandle[CATALOG_CHOICE] = choice.name
        catalog.select(choice)
    }

    internal fun retryCatalog() = catalog.retry()

    internal fun permitsRemoteAction(page: ArtistPage): Boolean = catalog.permitsRemoteAction(page)
}

/** Screen-lifetime observation of the validated default route; this issues no probe. */
private fun artistValidatedNetwork(context: Context): Flow<Boolean> = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    if (manager == null) {
        trySend(false)
        close()
        return@callbackFlow
    }
    fun validated(caps: NetworkCapabilities?) =
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    var current = manager.activeNetwork
    trySend(validated(current?.let(manager::getNetworkCapabilities)))
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (network != current) {
                current = network
                trySend(false)
            }
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (network == current) trySend(validated(caps))
        }

        override fun onLost(network: Network) {
            if (network == current) {
                current = null
                trySend(false)
            }
        }
    }
    try {
        manager.registerDefaultNetworkCallback(callback)
    } catch (_: SecurityException) {
        trySend(false)
        close()
        return@callbackFlow
    }
    awaitClose { manager.unregisterNetworkCallback(callback) }
}.distinctUntilChanged()
