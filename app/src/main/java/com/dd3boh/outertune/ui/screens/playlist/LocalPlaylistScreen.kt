package com.dd3boh.outertune.ui.screens.playlist

import android.widget.Toast

import android.util.Log
import com.dd3boh.outertune.constants.UI_DEBUG
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastSumBy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalNetworkConnected
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.LocalSyncUtils
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AlbumCornerRadius
import com.dd3boh.outertune.constants.AlbumThumbnailSize
import com.dd3boh.outertune.constants.CONTENT_TYPE_HEADER
import com.dd3boh.outertune.constants.CONTENT_TYPE_SONG
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.PlaylistEditLockKey
import com.dd3boh.outertune.constants.PlaylistSongSortDescendingKey
import com.dd3boh.outertune.constants.PlaylistSongSortType
import com.dd3boh.outertune.constants.PlaylistSongSortTypeKey
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.SyncMode
import com.dd3boh.outertune.constants.YtmSyncModeKey
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.canReorderLocalOccurrences
import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.AutoResizeText
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.FloatingFooter
import com.dd3boh.outertune.ui.component.FontSizeRange
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.ScrollToTopManager
import com.dd3boh.outertune.ui.component.SelectHeader
import com.dd3boh.outertune.ui.component.SortHeader
import com.dd3boh.outertune.ui.component.VisibleSelection
import com.dd3boh.outertune.ui.component.VisibleSelectionScope
import com.dd3boh.outertune.ui.component.playlistOccurrenceKey
import com.dd3boh.outertune.ui.component.rememberExplicitDropDetector
import com.dd3boh.outertune.ui.component.rememberVisibleSelectionKeys
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.PlaylistThumbnail
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.ui.screens.DownloadManagementScreen
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.ui.utils.getNSongsString
import com.dd3boh.outertune.utils.getDownloadState
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.syncCoroutine
import com.dd3boh.outertune.viewmodels.LocalPlaylistViewModel
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.roundToInt
import java.time.LocalDateTime

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun LocalPlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: LocalPlaylistViewModel = hiltViewModel(),
) {
    if (UI_DEBUG) Log.v("LocalPlaylistScreen", "P_RC-1")
    val playlistWithSongs by viewModel.playlistWithSongs.collectAsState()
    val reference = playlistWithSongs.first?.takeIf { it.playlist.isLocalBookmark }
    if (reference != null) {
        AppPlaylistBookmarkScreen(navController, reference, playlistWithSongs.second)
        return
    }
    val context = LocalContext.current
    val downloadUtil = LocalDownloadUtil.current
    val density = LocalDensity.current
    val menuState = LocalMenuState.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val snackbarHostState = LocalSnackbarHostState.current

    var showDownloadManagement by rememberSaveable { mutableStateOf(false) }
    val playlistForDownloads = playlistWithSongs.first
    if (showDownloadManagement && playlistForDownloads != null) {
        Dialog(
            onDismissRequest = { showDownloadManagement = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            DownloadManagementScreen(
                onBack = { showDownloadManagement = false },
                playlistEntries = playlistWithSongs.second.map { it.song.id },
                playlistTitle = playlistForDownloads.playlist.name,
            )
        }
    }

    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val mutableSongs = remember { mutableStateListOf<PlaylistSong>() }

    val (sortType, onSortTypeChange) = rememberEnumPreference(PlaylistSongSortTypeKey, PlaylistSongSortType.CUSTOM)
    val (sortDescending, onSortDescendingChange) = rememberPreference(PlaylistSongSortDescendingKey, true)
    var locked by rememberPreference(PlaylistEditLockKey, defaultValue = false)
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val syncMode by rememberEnumPreference(key = YtmSyncModeKey, defaultValue = SyncMode.RW)

    val orderOwner = playlistWithSongs.first?.playlist
    val isLocalPlaylist = orderOwner?.isLocal == true
    val canReorderLocally = orderOwner?.canReorderLocalOccurrences() == true
    var localDrag by remember(viewModel) { mutableStateOf<LocalPlaylistOccurrenceDrag?>(null) }
    var pendingLocalDrop by remember(viewModel) { mutableStateOf<LocalPlaylistOccurrenceDrag?>(null) }

    // search
    var isSearching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue())
    }
    var searchQuery by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue())
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(isSearching) {
        if (isSearching) {
            focusRequester.requestFocus()
        }
    }

    if (!isLocalPlaylist) {
        // Keep the existing behavior for synchronized playlists.
        LaunchedEffect(query) {
            snapshotFlow { searchQuery }.debounce { 300L }.collectLatest {
                if (searchQuery.text != query.text) {
                    searchQuery = query

                    if (searchQuery.text.isNotEmpty()) {
                        mutableSongs.clear()
                        mutableSongs.addAll(playlistWithSongs.second.filter { it.matchesPlaylistQuery(searchQuery.text) })
                    }
                }
            }
        }
    }

    var inSelectMode by rememberSaveable { mutableStateOf(false) }
    fun canUseLocalOrder(): Boolean = canReorderLocally && !locked && !isSearching && !inSelectMode &&
        sortType == PlaylistSongSortType.CUSTOM

    fun ownsCurrentLocalOrder(drag: LocalPlaylistOccurrenceDrag): Boolean {
        val (current, songs) = viewModel.playlistWithSongs.value
        return canUseLocalOrder() && drag.matches(current?.playlist, songs)
    }

    val committedSongs = playlistWithSongs.second
    val canShowLocalOrder = canUseLocalOrder()
    LaunchedEffect(orderOwner, committedSongs, canShowLocalOrder) {
        val drag = localDrag ?: return@LaunchedEffect
        if (!canShowLocalOrder || !drag.matches(orderOwner, committedSongs)) localDrag = null
    }
    val localPreview = (localDrag ?: pendingLocalDrop)?.takeIf {
        canUseLocalOrder() && it.matches(orderOwner, committedSongs)
    }?.preview
    val displayedSongs = if (isLocalPlaylist) {
        if (isSearching) {
            val searchText = query.text
            remember(committedSongs, searchText) {
                if (searchText.isBlank()) committedSongs else committedSongs.filter { it.matchesPlaylistQuery(searchText) }
            }
        } else localPreview ?: committedSongs
    } else {
        mutableSongs.toList()
    }
    val selectionScope = VisibleSelectionScope(viewModel.playlistId, query.text.takeIf { isSearching })
    val localSelection = rememberVisibleSelectionKeys(selectionScope)
    val legacySelection = rememberSaveable(
        saver = listSaver<MutableList<String>, String>(
            save = { it.toList() },
            restore = { it.toMutableStateList() }
        )
    ) { mutableStateListOf() }
    val selection = if (isLocalPlaylist) localSelection else legacySelection
    val visibleSelection = remember(displayedSongs) {
        VisibleSelection(displayedSongs) { playlistOccurrenceKey(it.map.id) }
    }
    val onExitSelectionMode = {
        inSelectMode = false
        selection.clear()
    }
    val onExitSearch = {
        if (isLocalPlaylist) onExitSelectionMode()
        isSearching = false
        query = TextFieldValue()
    }
    if (inSelectMode) {
        BackHandler(onBack = onExitSelectionMode)
    } else if (isSearching) {
        BackHandler(onBack = onExitSearch)
    }

    val editable: Boolean =
        isLocalPlaylist || (playlistWithSongs.first?.playlist?.isEditable == true && syncMode == SyncMode.RW)

    LaunchedEffect(playlistWithSongs.second, isSearching, isLocalPlaylist) {
        if (!isSearching && !isLocalPlaylist) {
            mutableSongs.apply {
                clear()
                addAll(playlistWithSongs.second)
            }
        }
    }

    var showEditDialog by remember {
        mutableStateOf(false)
    }

    if (showEditDialog) {
        playlistWithSongs.first?.playlist?.let { playlistEntity ->
            TextFieldDialog(
                icon = { Icon(imageVector = Icons.Rounded.Edit, contentDescription = null) },
                title = { Text(text = stringResource(R.string.edit_playlist)) },
                onDismiss = { showEditDialog = false },
                initialTextFieldValue = TextFieldValue(playlistEntity.name, TextRange(playlistEntity.name.length)),
                onDone = { name ->
                    database.query {
                        renamePlaylist(playlistEntity.id, name)
                    }

                    viewModel.viewModelScope.launch(syncCoroutine) {
                        playlistEntity.browseId?.let { YouTube.renamePlaylist(it, name) }
                    }
                }
            )
        }
    }

    var showRemoveDownloadDialog by remember {
        mutableStateOf(false)
    }

    if (showRemoveDownloadDialog) {
        DefaultDialog(
            onDismiss = { showRemoveDownloadDialog = false },
            content = {
                Text(
                    text = stringResource(R.string.remove_download_playlist_confirm, playlistWithSongs.first?.playlist!!.name),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            },
            buttons = {
                TextButton(
                    onClick = { showRemoveDownloadDialog = false }
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }

                TextButton(
                    onClick = {
                        showRemoveDownloadDialog = false
                        downloadUtil.removeDownloads(playlistWithSongs.second.filterNot { it.song.song.isLocal }.map { it.song.id }, cancelOnly = false)
                    }
                ) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        )
    }

    var showDeletePlaylistDialog by remember {
        mutableStateOf(false)
    }

    if (showDeletePlaylistDialog) {
        DefaultDialog(
            onDismiss = { showDeletePlaylistDialog = false },
            content = {
                Text(
                    text = stringResource(R.string.delete_playlist_confirm, playlistWithSongs.first?.playlist!!.name),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            },
            buttons = {
                TextButton(
                    onClick = {
                        showDeletePlaylistDialog = false
                    }
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }

                TextButton(
                    onClick = {
                        showDeletePlaylistDialog = false
                        database.query {
                            playlistWithSongs.first?.let { delete(it.playlist) }
                        }

                        viewModel.viewModelScope.launch(Dispatchers.IO) {
                            playlistWithSongs.first?.playlist?.browseId?.let { YouTube.deletePlaylist(it) }
                        }

                        navController.popBackStack()
                    }
                ) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        )
    }

    val headerItems = 2
    val lazyListState = rememberLazyListState()
    var dragInfo by remember {
        mutableStateOf<Pair<Int, Int>?>(null)
    }
    val reorderMutex = remember(viewModel.playlistId) { Mutex() }
    val reorderableState = rememberReorderableLazyListState(
        lazyListState = lazyListState,
//        scrollThresholdPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    ) move@{ from, to ->
        if (isLocalPlaylist) {
            val drag = localDrag ?: return@move
            if (!ownsCurrentLocalOrder(drag)) return@move
            val fromId = from.key as? Int ?: return@move
            val toId = to.key as? Int ?: return@move
            localDrag = drag.across(fromId, toId)
        } else if (to.index >= headerItems && from.index >= headerItems) {
            val currentDragInfo = dragInfo
            dragInfo = if (currentDragInfo == null) {
                (from.index - headerItems) to (to.index - headerItems)
            } else {
                currentDragInfo.first to (to.index - headerItems)
            }

            mutableSongs.move(from.index - headerItems, to.index - headerItems)
        }
    }

    fun finishLocalDrag(ticket: Any, released: Boolean) {
        val drag = localDrag ?: return
        if (drag.ticket !== ticket) return
        localDrag = null
        val destination = drag.releasedDestination(ticket, released) ?: return
        if (!ownsCurrentLocalOrder(drag)) return
        pendingLocalDrop = drag
        viewModel.viewModelScope.launch {
            try {
                val applied = withContext(Dispatchers.IO) {
                    database.reorderLocalPlaylistOccurrence(drag.owner, drag.originalOccurrences, drag.movingId, destination)
                }
                if (applied) {
                    // Show the accepted order until the canonical Room projection arrives, without replaying the write.
                    withTimeoutOrNull(1_500) {
                        viewModel.playlistWithSongs.first { (current, rows) -> !drag.matches(current?.playlist, rows) }
                    }
                } else {
                    Toast.makeText(context, R.string.local_playlist_order_changed, Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("LocalPlaylist", "Could not apply the local playlist order", error)
                Toast.makeText(context, R.string.error_unknown, Toast.LENGTH_SHORT).show()
            } finally {
                if (pendingLocalDrop?.ticket === ticket) pendingLocalDrop = null
            }
        }
    }

    LaunchedEffect(reorderableState.isAnyItemDragging, isLocalPlaylist) {
        if (isLocalPlaylist) {
            dragInfo = null
        } else if (!reorderableState.isAnyItemDragging) {
            dragInfo?.let { (from, to) ->
                dragInfo = null
                val remotePlaylistId = playlistWithSongs.first?.playlist
                    ?.takeIf { !it.isLocal }?.browseId
                viewModel.viewModelScope.launch(Dispatchers.IO) {
                    try {
                        reorderMutex.withLock {
                            val playlistSongMap = database.withTransferTransaction {
                                val originalOrder = songMapsToPlaylist(viewModel.playlistId, 0)
                                require(from in originalOrder.indices && to in originalOrder.indices)
                                move(viewModel.playlistId, from, to)
                                originalOrder
                            }
                            if (remotePlaylistId == null || from == to) return@withLock
                            var fromIndex = from //- headerItems
                            val toIndex = to //- headerItems

                            var successorIndex = if (fromIndex > toIndex) toIndex else toIndex + 1

                            /*
                            * Because of how YouTube Music handles playlist changes, you necessarily need to
                            * have the SetVideoId of the successor when trying to move a song inside of a
                            * playlist.
                            * For this reason, if we are trying to move a song to the last element of a playlist,
                            * we need to first move it as penultimate and then move the last element before it.
                            */
                            if (successorIndex >= playlistSongMap.size) {
                                playlistSongMap[fromIndex].setVideoId?.let { setVideoId ->
                                    playlistSongMap[toIndex].setVideoId?.let { successorSetVideoId ->
                                        YouTube.moveSongPlaylist(remotePlaylistId, setVideoId, successorSetVideoId).getOrThrow()
                                    }
                                }

                                successorIndex = fromIndex
                                fromIndex = toIndex
                            }

                            playlistSongMap[fromIndex].setVideoId?.let { setVideoId ->
                                playlistSongMap[successorIndex].setVideoId?.let { successorSetVideoId ->
                                    YouTube.moveSongPlaylist(remotePlaylistId, setVideoId, successorSetVideoId).getOrThrow()
                                }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        reportException(error)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, R.string.error_unknown, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }

    val showTopBarTitle by remember {
        derivedStateOf {
            lazyListState.firstVisibleItemIndex > 0
        }
    }
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        if (UI_DEBUG) Log.v("LocalPlaylistScreen", "P_RC-2.1")
        ScrollToTopManager(navController, lazyListState)
        LazyColumn(
            state = lazyListState,
            contentPadding = LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime).asPaddingValues(),
            modifier = Modifier.padding(bottom = if (inSelectMode) 64.dp else 0.dp)
        ) {
            if (UI_DEBUG) Log.v("LocalPlaylistScreen", "P_RC-2.2")
            playlistWithSongs.first?.let { playlist ->
                if (playlist.songCount == 0) {
                    item {
                        EmptyPlaceholder(
                            icon = Icons.Rounded.MusicNote,
                            text = stringResource(R.string.playlist_is_empty),
                            modifier = Modifier.animateItem()
                        )
                    }
                } else {
                    // playlist header
                    if (!isSearching) {
                        item(
                            key = "playlist header",
                            contentType = CONTENT_TYPE_HEADER
                        ) {
                            LocalPlaylistHeader(
                                playlist = playlist,
                                songs =  playlistWithSongs.second,
                                onShowEditDialog = { showEditDialog = true },
                                onShowRemoveDownloadDialog = { showRemoveDownloadDialog = true },
                                snackbarHostState = snackbarHostState,
                                modifier = Modifier // .animateItem()
                            )
                        }
                    }

                    item(
                        key = "action header",
                        contentType = CONTENT_TYPE_HEADER
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp)
                        ) {
                            SortHeader(
                                sortType = sortType,
                                sortDescending = sortDescending,
                                onSortTypeChange = {
                                    localDrag = null
                                    onSortTypeChange(it)
                                },
                                onSortDescendingChange = {
                                    localDrag = null
                                    onSortDescendingChange(it)
                                },
                                sortTypeText = { sortType ->
                                    when (sortType) {
                                        PlaylistSongSortType.CUSTOM -> R.string.sort_by_custom
                                        PlaylistSongSortType.NAME -> R.string.sort_by_name
                                        PlaylistSongSortType.ARTIST -> R.string.sort_by_artist
                                        PlaylistSongSortType.ADDED_DATE -> R.string.sort_by_create_date
                                        PlaylistSongSortType.MODIFIED_DATE -> R.string.sort_by_date_modified
                                        PlaylistSongSortType.RELEASE_DATE -> R.string.sort_by_date_released
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )

                            if (editable && !(inSelectMode || isSearching)) {
                                IconButton(
                                    onClick = {
                                        localDrag = null
                                        locked = !locked
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                        contentDescription = null
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // songs
            val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
            itemsIndexed(
                items = displayedSongs,
                key = { _, song -> song.map.id },
                contentType = { _, song -> CONTENT_TYPE_SONG },
            ) { index, song ->
                ReorderableItem(
                    state = reorderableState,
                    key = song.map.id,
                    enabled = editable
                ) {
                    val selectionKey = if (isLocalPlaylist) playlistOccurrenceKey(song.map.id) else song.song.id
                    val localHandle = if (canUseLocalOrder()) {
                        val detector = rememberExplicitDropDetector(
                            onStart = start@{
                                if (!canUseLocalOrder() || localDrag != null || pendingLocalDrop != null) return@start null
                                val drag = LocalPlaylistOccurrenceDrag.begin(orderOwner, committedSongs, song.map.id)
                                    ?: return@start null
                                if (!ownsCurrentLocalOrder(drag)) return@start null
                                localDrag = drag
                                drag.ticket
                            },
                            onFinish = ::finishLocalDrag,
                        )
                        Modifier.draggableHandle(enabled = pendingLocalDrop == null, dragGestureDetector = detector)
                    } else null
                    SongListItem(
                        song = song.song,
                        thumbnailSize = thumbnailSize,
                        playlistSong = song,
                        playlist =  playlistWithSongs.first,
                        navController = navController,
                        snackbarHostState = snackbarHostState,

                        isActive = song.song.id == mediaMetadata?.id,
                        isPlaying = isPlaying,
                        swipeEnabled = swipeEnabled,
                        onSelectedChange = {
                            localDrag = null
                            inSelectMode = true
                            if (it) {
                                if (!isLocalPlaylist || selectionKey !in selection) selection.add(selectionKey)
                            } else {
                                selection.remove(selectionKey)
                            }
                        },
                        inSelectMode = inSelectMode,
                        isSelected = selectionKey in selection,

                        onPlay = play@{
                            if (isLocalPlaylist && (localDrag != null || pendingLocalDrop != null)) return@play
                            playerConnection.playQueue(
                                ListQueue(
                                    title =  playlistWithSongs.first!!.playlist.name,
                                    items = displayedSongs.map { it.song.toMediaMetadata() },
                                    startIndex = index,
                                    playlistId =  playlistWithSongs.first?.playlist?.browseId,
                                    protectSavedQueues = isLocalPlaylist
                                )
                            )
                        },
                        dragHandleModifier = if (isLocalPlaylist) localHandle else {
                            if (sortType == PlaylistSongSortType.CUSTOM && !locked && !isSearching && editable) {
                                Modifier.draggableHandle()
                            } else null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background),
                    )
                }
            }
        }

        LazyColumnScrollbar(
            state = lazyListState,
        )

        TopAppBar(
            title = {
                if (isSearching) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.search),
                                style = MaterialTheme.typography.titleLarge
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleLarge,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                } else if (showTopBarTitle) {
                    Text( playlistWithSongs.first?.playlist?.name.orEmpty())
                }
            },
            actions = {
                if (!isSearching) {
                    if (playlistForDownloads != null && playlistWithSongs.second.any { !it.song.song.isLocal }) {
                        IconButton(onClick = { showDownloadManagement = true }) {
                            Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.download_management_title))
                        }
                    }
                    IconButton(
                        onClick = {
                            localDrag = null
                            isSearching = true
                        }
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null
                        )
                    }
                }
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        localDrag = null
                        if (isSearching) {
                            onExitSearch()
                        } else {
                            navController.navigateUp()
                        }
                    },
                    onLongClick = {
                        if (!isSearching) {
                            localDrag = null
                            navController.backToMain()
                        }
                    }
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null
                    )
                }
            },
//            windowInsets = TopBarInsets,
            scrollBehavior = scrollBehavior
        )

        FloatingFooter(inSelectMode) {
            val selectedLocalRows = if (isLocalPlaylist) {
                val keys = localSelection.toList()
                remember(visibleSelection, keys) { visibleSelection.selectedRows(keys) }
            } else {
                emptyList()
            }
            val songsForMenu = if (isLocalPlaylist) {
                selectedLocalRows.map { it.song }
            } else {
                legacySelection.mapNotNull { id ->
                    playlistWithSongs.second.find { it.song.id == id }?.song
                }
            }
            SelectHeader(
                navController = navController,
                selectedItems = songsForMenu.map { it.toMediaMetadata() },
                totalItemCount = if (isLocalPlaylist) visibleSelection.size else playlistWithSongs.second.size,
                onSelectAll = {
                    selection.clear()
                    selection.addAll(
                        if (isLocalPlaylist) visibleSelection.allKeys() else playlistWithSongs.second.map { it.song.id }
                    )
                },
                onDeselectAll = { selection.clear() },
                menuState = menuState,
                onDismiss = onExitSelectionMode,
                exactSelectionKey = if (isLocalPlaylist) {
                    selectionScope to selectedLocalRows.map { playlistOccurrenceKey(it.map.id) }
                } else null,
            )
        }
    }
}

private fun PlaylistSong.matchesPlaylistQuery(query: String): Boolean =
    song.song.title.contains(query, ignoreCase = true) ||
        song.artists.fastAny { it.name.contains(query, ignoreCase = true) }


@Composable
fun LocalPlaylistHeader(
    playlist: Playlist,
    songs: List<PlaylistSong>,
    onShowEditDialog: () -> Unit,
    onShowRemoveDownloadDialog: () -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier,
) {
    if (UI_DEBUG) Log.v("LocalPlaylistScreen", "P_H_RC-1")
    val playerConnection = LocalPlayerConnection.current ?: return
    val context = LocalContext.current
    val resources = LocalResources.current
    val database = LocalDatabase.current
    val isNetworkConnected = LocalNetworkConnected.current
    val scope = rememberCoroutineScope()
    val syncUtils = LocalSyncUtils.current

    val playlistLength = remember(songs) {
        songs.fastSumBy { it.song.song.duration }
    }

    val downloadUtil = LocalDownloadUtil.current
    var downloadDates by remember {
        mutableStateOf(emptyList<LocalDateTime?>())
    }
    val downloadState = getDownloadState(downloadDates)
    val cancelDownloadLabel = stringResource(android.R.string.cancel)

    LaunchedEffect(songs) {
        val remoteSongs = songs.filterNot { it.song.song.isLocal }
        downloadDates = emptyList()
        if (remoteSongs.isEmpty()) return@LaunchedEffect
        downloadUtil.downloads.collect { downloads ->
            downloadDates = remoteSongs.map { downloads[it.song.id] }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.padding(12.dp)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            PlaylistThumbnail(
                playlist = playlist.playlist,
                thumbnails = playlist.thumbnails,
                size = AlbumThumbnailSize,
                shape = RoundedCornerShape(AlbumCornerRadius),
                iconPadding = AlbumThumbnailSize / 16,
                iconTint = LocalContentColor.current.copy(alpha = 0.8f),
            )

            Column(
                verticalArrangement = Arrangement.Center,
            ) {
                AutoResizeText(
                    text = playlist.playlist.name,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSizeRange = FontSizeRange(16.sp, 22.sp)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (playlist.downloadCount > 0) {
                        Icon(
                            imageVector = Icons.Rounded.OfflinePin,
                            contentDescription = null,
                            modifier = Modifier
                                .size(18.dp)
                                .padding(end = 2.dp)
                        )
                    }

                    Text(
                        text = getNSongsString(songs.size, playlist.downloadCount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Normal
                    )
                }

                Text(
                    text = makeTimeString(playlistLength * 1000L),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Normal
                )

                Row {
                    IconButton(
                        onClick = onShowEditDialog
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null
                        )
                    }

                    if (playlist.playlist.browseId != null) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val synced = syncUtils.syncPlaylist(playlist.playlist.browseId, playlist.id)
                                    snackbarHostState.showSnackbar(
                                        message = resources.getString(if (synced) R.string.playlist_synced else R.string.error_unknown),
                                        withDismissAction = true
                                    )
                                }
                            },
                            enabled = isNetworkConnected
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = null
                            )
                        }
                    }

                    if (songs.any { !it.song.song.isLocal }) {
                        when (downloadState) {
                            Download.STATE_COMPLETED -> {
                                IconButton(
                                    onClick = onShowRemoveDownloadDialog
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OfflinePin,
                                        contentDescription = null
                                    )
                                }
                            }

                            Download.STATE_QUEUED, Download.STATE_DOWNLOADING -> {
                                if (downloadDates.any { getDownloadState(it) == Download.STATE_STOPPED }) {
                                    IconButton(
                                        onClick = {
                                            downloadUtil.download(songs.map { it.song.toMediaMetadata() })
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = stringResource(R.string.action_download),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        downloadUtil.removeDownloads(songs.filterNot { it.song.song.isLocal }.map { it.song.id }, cancelOnly = true)
                                    }
                                ) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(24.dp)
                                            .semantics { contentDescription = cancelDownloadLabel }
                                    )
                                }
                            }

                            else -> {
                                IconButton(
                                    onClick = {
                                        downloadUtil.download(songs.map { it.song.toMediaMetadata() })
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                playerConnection.enqueueEnd(
                                    items = songs.map { it.song.toMediaItem() }
                                )
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null
                            )
                        }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    playerConnection.playQueue(
                        ListQueue(
                            title = playlist.playlist.name,
                            items = songs.map { it.song.toMediaMetadata() }.toList(),
                            protectSavedQueues = playlist.playlist.isLocal
                        )
                    )
                },
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.play))
            }

            OutlinedButton(
                onClick = {
                    playerConnection.playQueue(
                        ListQueue(
                            title = playlist.playlist.name,
                            items = songs.map { it.song.toMediaMetadata() },
                            startShuffled = true,
                            protectSavedQueues = playlist.playlist.isLocal,
                        )
                    )
                },
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.shuffle))
            }
        }
    }
}
