package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.CONTENT_TYPE_LIST
import com.dd3boh.outertune.constants.ListItemHeight
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.SwipeToQueueKey
import com.dd3boh.outertune.db.entities.Album
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.ui.component.ChipsRow
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.items.AlbumListItem
import com.dd3boh.outertune.ui.component.items.ArtistListItem
import com.dd3boh.outertune.ui.component.items.PlaylistListItem
import com.dd3boh.outertune.ui.component.items.SongListItem
import com.dd3boh.outertune.ui.component.rememberLocalQueueActions
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.LibrarySearchInput
import com.dd3boh.outertune.viewmodels.LibrarySearchPhase
import com.dd3boh.outertune.viewmodels.LocalFilter
import com.dd3boh.outertune.viewmodels.LocalSearchViewModel
import kotlinx.coroutines.flow.drop
import kotlin.math.roundToInt

@Composable
internal fun LocalSearchScreen(
    input: LibrarySearchInput?,
    isInputCurrent: (LibrarySearchInput) -> Boolean,
    navController: NavController,
    onDismiss: () -> Unit,
    viewModel: LocalSearchViewModel = hiltViewModel(),
) {
    if (input == null) return // Closing or switching sources can keep this composition during a crossfade.
    val playerConnection = LocalPlayerConnection.current ?: return
    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val swipeEnabled by rememberPreference(SwipeToQueueKey, true)
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val requested by viewModel.request.collectAsStateWithLifecycle()
    val published by viewModel.result.collectAsStateWithLifecycle()
    val presented = published?.takeIf { it.key.input == input && it.key == requested && isInputCurrent(input) }
    val localQueueActions = rememberLocalQueueActions(presented)
    val lazyListState = rememberLazyListState()
    val snackbarHostState = LocalSnackbarHostState.current
    val queueName = stringResource(R.string.queue_searched_songs_ot)
    val thumb = (ListThumbnailSize.value * density.density).roundToInt()

    DisposableEffect(viewModel, input) {
        onDispose { viewModel.stop(input) }
    }
    LaunchedEffect(input) { if (isInputCurrent(input)) viewModel.submit(input) }
    LaunchedEffect(input, requested.filter) { lazyListState.scrollToItem(0) }
    LaunchedEffect(lazyListState) {
        snapshotFlow { lazyListState.firstVisibleItemScrollOffset }.drop(1).collect {
            keyboardController?.hide()
        }
    }

    Column(
        modifier = Modifier.windowInsetsPadding(
            LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        ),
    ) {
        ChipsRow(
            chips = listOf(
                LocalFilter.ALL to stringResource(R.string.filter_all),
                LocalFilter.SONG to stringResource(R.string.filter_songs),
                LocalFilter.ALBUM to stringResource(R.string.filter_albums),
                LocalFilter.ARTIST to stringResource(R.string.filter_artists),
                LocalFilter.PLAYLIST to stringResource(R.string.filter_playlists),
            ),
            currentValue = requested.filter,
            onValueUpdate = { if (isInputCurrent(input)) viewModel.choose(it) },
        )

        LazyColumn(state = lazyListState, modifier = Modifier.weight(1f)) {
            if (input.text.isNotEmpty()) when (presented?.phase) {
                null, LibrarySearchPhase.IDLE, LibrarySearchPhase.SEARCHING -> item(key = "working") {
                    Row(
                        Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        Text(stringResource(R.string.artist_items_loading))
                    }
                }
                LibrarySearchPhase.FAILED -> {
                    val failed = checkNotNull(presented)
                    item(key = "failed") {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.error_unknown))
                            TextButton(onClick = { if (isInputCurrent(input)) viewModel.retry(failed) }) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                }
                LibrarySearchPhase.READY -> {
                    val current = checkNotNull(presented)
                    val canAct = { isInputCurrent(input) && viewModel.accepts(current) }
                    if (current.items.isEmpty()) item(key = "no_result") {
                        EmptyPlaceholder(
                            icon = Icons.Rounded.Search,
                            text = stringResource(R.string.no_results_found),
                        )
                    }
                    current.items.forEach { (group, hits) ->
                        if (current.key.filter == LocalFilter.ALL) item(key = group) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().height(ListItemHeight)
                                    .clickable { if (canAct()) viewModel.choose(group) }.padding(start = 12.dp, end = 18.dp),
                            ) {
                                Text(
                                    text = stringResource(when (group) {
                                        LocalFilter.SONG -> R.string.filter_songs
                                        LocalFilter.ALBUM -> R.string.filter_albums
                                        LocalFilter.ARTIST -> R.string.filter_artists
                                        LocalFilter.PLAYLIST -> R.string.filter_playlists
                                        LocalFilter.ALL -> error("All is not a result type")
                                    }),
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null)
                            }
                        }
                        items(hits, key = { "${group.name}:${it.id}" }, contentType = { CONTENT_TYPE_LIST }) { item ->
                            fun open(route: String) {
                                if (!canAct()) return
                                onDismiss()
                                navController.navigate(route)
                            }
                            when (item) {
                                is Song -> SongListItem(
                                    song = item,
                                    navController = navController,
                                    snackbarHostState = snackbarHostState,
                                    isActive = item.id == mediaMetadata?.id,
                                    isPlaying = isPlaying,
                                    inSelectMode = false,
                                    isSelected = false,
                                    onSelectedChange = {},
                                    swipeEnabled = swipeEnabled,
                                    thumbnailSize = thumb,
                                    localQueueActions = localQueueActions.takeIf { item.song.isLocal },
                                    isRowActionCurrent = canAct,
                                    onPlay = play@{
                                        if (!canAct()) return@play
                                        val songs = hits.filterIsInstance<Song>()
                                        val exactIndex = songs.indexOfFirst { it.id == item.id }
                                        if (exactIndex < 0) return@play
                                        localQueueActions?.playLibraryMatch("$queueName ${input.text}", songs, exactIndex, canAct)
                                    },
                                )
                                is Album -> AlbumListItem(
                                    album = item,
                                    isActive = item.id == mediaMetadata?.album?.id,
                                    isPlaying = isPlaying,
                                    modifier = Modifier.clickable { open("album/${item.id}") },
                                )
                                is Artist -> ArtistListItem(
                                    artist = item, modifier = Modifier.clickable { open("artist/${item.id}") },
                                )
                                is Playlist -> PlaylistListItem(
                                    playlist = item, modifier = Modifier.clickable { open("local_playlist/${item.id}") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    LazyColumnScrollbar(state = lazyListState)
}
