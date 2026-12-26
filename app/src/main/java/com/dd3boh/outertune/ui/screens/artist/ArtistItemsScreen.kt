package com.dd3boh.outertune.ui.screens.artist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.GridThumbnailHeight
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.component.FloatingFooter
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.LazyVerticalGridScrollbar
import com.dd3boh.outertune.ui.component.SelectHeader
import com.dd3boh.outertune.ui.component.SwipeToQueueBox
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.items.YouTubeGridItem
import com.dd3boh.outertune.ui.component.items.YouTubeListItem
import com.dd3boh.outertune.ui.component.shimmer.ListItemPlaceHolder
import com.dd3boh.outertune.ui.component.shimmer.ShimmerHost
import com.dd3boh.outertune.ui.menu.YouTubeAlbumMenu
import com.dd3boh.outertune.ui.menu.YouTubeArtistMenu
import com.dd3boh.outertune.ui.menu.YouTubePlaylistMenu
import com.dd3boh.outertune.ui.menu.YouTubeSongMenu
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.ArtistItemsViewModel
import com.dd3boh.outertune.viewmodels.ArtistItemsLoadPhase
import com.dd3boh.outertune.viewmodels.ArtistItemsLoadState
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.AlbumItem
import com.zionhuang.innertube.models.ArtistItem
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ArtistItemsScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: ArtistItemsViewModel = hiltViewModel(),
) {
    val haptic = LocalHapticFeedback.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val songsLabel = stringResource(R.string.songs)

    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)

    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

    val lazyListState = rememberLazyListState()
    val lazyGridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()

    val title by viewModel.title.collectAsState()
    val itemsPage by viewModel.itemsPage.collectAsState()
    val loadState by viewModel.loadState.collectAsState()
    val shownGeneration by viewModel.shownContextGeneration.collectAsState()
    val currentGeneration by YouTube.artistCatalogContextGeneration.collectAsState()
    val isCurrentContext = shownGeneration == currentGeneration
    val currentSongs = remember(itemsPage) { itemsPage?.items.orEmpty().filterIsInstance<SongItem>() }
    val hasOnlySongs = currentSongs.isNotEmpty() && currentSongs.size == itemsPage?.items?.size
    val songIndex: Map<String, SongItem> by remember(itemsPage) {
        derivedStateOf {
            itemsPage?.items
                ?.filterIsInstance<SongItem>()
                ?.associateBy { it.id }
                .orEmpty()
        }
    }

    var inSelectMode by rememberSaveable { mutableStateOf(false) }
    val selection = rememberSaveable(
        saver = listSaver<MutableList<String>, String>(
            save = { it.toList() },
            restore = { it.toMutableStateList() }
        )
    ) { mutableStateListOf() }
    val onExitSelectionMode = {
        inSelectMode = false
        selection.clear()
    }
    if (inSelectMode) {
        BackHandler(onBack = onExitSelectionMode)
    }
    LaunchedEffect(isCurrentContext) {
        if (!isCurrentContext) onExitSelectionMode()
    }

    val snackbarHostState = LocalSnackbarHostState.current

    LaunchedEffect(lazyListState) {
        snapshotFlow {
            lazyListState.layoutInfo.visibleItemsInfo.any { it.key == "loading" }
        }.collect { shouldLoadMore ->
            if (!shouldLoadMore) return@collect
            viewModel.loadMore()
        }
    }

    LaunchedEffect(lazyGridState) {
        snapshotFlow {
            lazyGridState.layoutInfo.visibleItemsInfo.any { it.key == "loading" }
        }.collect { shouldLoadMore ->
            if (!shouldLoadMore) return@collect
            viewModel.loadMore()
        }
    }

    if (itemsPage == null && loadState.phase == ArtistItemsLoadPhase.LOADING) {
        ShimmerHost(
            modifier = Modifier.windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
        ) {
            repeat(8) {
                ListItemPlaceHolder()
            }
        }
    }

    if (hasOnlySongs) {
        LazyColumn(
            state = lazyListState,
            contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
            modifier = Modifier.padding(bottom = if (inSelectMode) 64.dp else 0.dp)
        ) {
            if ((loadState.initial || loadState.phase == ArtistItemsLoadPhase.EMPTY) &&
                (itemsPage != null || loadState.phase != ArtistItemsLoadPhase.LOADING)) {
                item(key = "initial_status") {
                    ArtistItemsLoadNotice(loadState, itemsPage?.items?.size ?: 0, viewModel::retry, viewModel::loadMore)
                }
            }
            if (itemsPage != null) {
                item(key = "catalog_scope") {
                    Text(
                        stringResource(R.string.artist_items_scope_notice),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            itemsIndexed(
                items = currentSongs,
                key = { _, item -> item.id }
            ) { index, song ->
                val onCheckedChange: (Boolean) -> Unit = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    if (it) {
                        selection.add(song.id)
                    } else {
                        selection.remove(song.id)
                    }
                }

                val content: @Composable () -> Unit = {
                    YouTubeListItem(
                        item = song,
                        isActive = mediaMetadata?.id == song.id,
                        isPlaying = isPlaying,
                        trailingContent = {
                            if (inSelectMode) {
                                Checkbox(
                                    enabled = isCurrentContext,
                                    checked = song.id in selection,
                                    onCheckedChange = onCheckedChange
                                )
                            } else {
                                IconButton(
                                    enabled = isCurrentContext,
                                    onClick = {
                                        menuState.show {
                                            YouTubeSongMenu(
                                                song = song,
                                                navController = navController,
                                                onDismiss = menuState::dismiss
                                            )
                                        }
                                    }
                                ) {
                                    Icon(
                                        Icons.Rounded.MoreVert,
                                        contentDescription = null
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .combinedClickable(
                                enabled = isCurrentContext,
                                onClick = {
                                    if (inSelectMode) {
                                        onCheckedChange(song.id !in selection)
                                    } else if (song.id == mediaMetadata?.id) {
                                        playerConnection.player.togglePlayPause()
                                    } else {
                                        playerConnection.playQueue(
                                            ListQueue(
                                                title = song.artists.firstOrNull()?.name?.let { "$songsLabel: $it" } ?: songsLabel,
                                                items = currentSongs.map { it.toMediaMetadata() },
                                                startIndex = index
                                            )
                                        )
                                    }
                                },
                                onLongClick = {
                                    if (!inSelectMode) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        inSelectMode = true
                                        onCheckedChange(true)
                                    }
                                }
                            )
                    )
                }

                SwipeToQueueBox(
                    item = song.toMediaItem(),
                    swipeEnabled = swipeEnabled && isCurrentContext,
                    snackbarHostState = snackbarHostState,
                    content = { content() },
                )
            }

            if (!loadState.initial && (itemsPage?.continuation != null || loadState.canRetry)) {
                item(key = if (loadState.phase == ArtistItemsLoadPhase.READY || loadState.phase == ArtistItemsLoadPhase.LOADING_MORE) "loading" else "continuation_status") {
                    ArtistItemsLoadNotice(loadState, itemsPage?.items?.size ?: 0, viewModel::retry, viewModel::loadMore)
                }
            }
        }
        LazyColumnScrollbar(
            state = lazyListState,
        )
    } else {
        LazyVerticalGrid(
            state = lazyGridState,
            columns = GridCells.Adaptive(minSize = GridThumbnailHeight + 24.dp),
            contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
        ) {
            if ((loadState.initial || loadState.phase == ArtistItemsLoadPhase.EMPTY) &&
                (itemsPage != null || loadState.phase != ArtistItemsLoadPhase.LOADING)) {
                item(key = "initial_status", span = { GridItemSpan(maxLineSpan) }) {
                    ArtistItemsLoadNotice(loadState, itemsPage?.items?.size ?: 0, viewModel::retry, viewModel::loadMore)
                }
            }
            if (itemsPage != null) {
                item(key = "catalog_scope", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.artist_items_scope_notice),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            itemsIndexed(
                items = itemsPage?.items.orEmpty(),
                key = { _, item -> item.id }
            ) { _, item ->
                Column(Modifier.animateItem()) {
                    YouTubeGridItem(
                        item = item,
                        isActive = when (item) {
                            is SongItem -> mediaMetadata?.id == item.id
                            is AlbumItem -> mediaMetadata?.album?.id == item.id
                            else -> false
                        },
                        isPlaying = isPlaying,
                        fillMaxWidth = true,
                        coroutineScope = coroutineScope,
                        modifier = Modifier
                            .combinedClickable(
                                enabled = isCurrentContext,
                                onClick = {
                                    when (item) {
                                        is SongItem -> playerConnection.playQueue(
                                            ListQueue(
                                                title = item.artists.firstOrNull()?.name?.let { "$songsLabel: $it" } ?: songsLabel,
                                                items = currentSongs.map { it.toMediaMetadata() },
                                                startIndex = currentSongs.indexOfFirst { it.id == item.id }
                                            )
                                        )
                                        is AlbumItem -> navController.navigate("album/${item.id}")
                                        is ArtistItem -> navController.navigate("artist/${item.id}")
                                        is PlaylistItem -> navController.navigate("online_playlist/${item.id}")
                                    }
                                },
                                onLongClick = {
                                    menuState.show {
                                        when (item) {
                                            is SongItem -> YouTubeSongMenu(
                                                song = item,
                                                navController = navController,
                                                onDismiss = menuState::dismiss
                                            )

                                            is AlbumItem -> YouTubeAlbumMenu(
                                                albumItem = item,
                                                navController = navController,
                                                onDismiss = menuState::dismiss
                                            )

                                            is ArtistItem -> YouTubeArtistMenu(
                                                artist = item,
                                                onDismiss = menuState::dismiss
                                            )

                                            is PlaylistItem -> YouTubePlaylistMenu(
                                                navController = navController,
                                                playlist = item,
                                                coroutineScope = coroutineScope,
                                                onDismiss = menuState::dismiss
                                            )
                                        }
                                    }
                                }
                            )
                    )
                }
            }

            if (!loadState.initial && (itemsPage?.continuation != null || loadState.canRetry)) {
                item(key = if (loadState.phase == ArtistItemsLoadPhase.READY || loadState.phase == ArtistItemsLoadPhase.LOADING_MORE) "loading" else "continuation_status", span = { GridItemSpan(maxLineSpan) }) {
                    ArtistItemsLoadNotice(loadState, itemsPage?.items?.size ?: 0, viewModel::retry, viewModel::loadMore)
                }
            }
        }
        LazyVerticalGridScrollbar(
            state = lazyGridState,
        )
    }

    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(
                onClick = navController::navigateUp,
                onLongClick = navController::backToMain
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null
                )
            }
        },
        windowInsets = TopBarInsets,
        scrollBehavior = scrollBehavior
    )

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        FloatingFooter(inSelectMode && isCurrentContext) {
            SelectHeader(
                navController = navController,
                selectedItems = selection.mapNotNull { songId ->
                    songIndex[songId]
                }.map { it.toMediaMetadata() },
                totalItemCount = selection.size,
                onSelectAll = {
                    selection.clear()
                    selection.addAll(currentSongs.map { it.id })
                },
                onDeselectAll = { selection.clear() },
                menuState = menuState,
                onDismiss = onExitSelectionMode
            )
        }
    }
}

@Composable
private fun ArtistItemsLoadNotice(
    state: ArtistItemsLoadState,
    loadedCount: Int,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        if (loadedCount > 0) {
            Text(stringResource(R.string.artist_items_loaded_count, loadedCount), style = MaterialTheme.typography.labelMedium)
        }
        val message = when (state.phase) {
            ArtistItemsLoadPhase.ERROR -> if (state.initial) R.string.artist_items_error_initial else R.string.artist_items_error_more
            ArtistItemsLoadPhase.PARTIAL -> if (state.initial) R.string.artist_items_partial_initial else R.string.artist_items_partial_more
            ArtistItemsLoadPhase.EMPTY -> R.string.artist_items_empty
            ArtistItemsLoadPhase.LIMIT -> R.string.artist_items_limit
            ArtistItemsLoadPhase.LOADING, ArtistItemsLoadPhase.LOADING_MORE -> R.string.artist_items_loading
            ArtistItemsLoadPhase.OUTDATED -> R.string.artist_items_context_changed
            ArtistItemsLoadPhase.READY -> null
        }
        if (message != null) {
            Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
        }
        when {
            state.canRetry -> TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            state.phase == ArtistItemsLoadPhase.READY -> TextButton(onClick = onLoadMore) { Text(stringResource(R.string.artist_items_load_more)) }
            state.phase == ArtistItemsLoadPhase.LOADING || state.phase == ArtistItemsLoadPhase.LOADING_MORE -> CircularProgressIndicator()
        }
    }
}
