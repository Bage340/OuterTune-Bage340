package com.dd3boh.outertune.ui.screens.playlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalNetworkConnected
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.ui.menu.AppPlaylistBookmarkMenu
import com.dd3boh.outertune.ui.menu.RemoveAppPlaylistBookmarkDialog
import com.dd3boh.outertune.ui.menu.openAppPlaylistBookmarkSource
import com.dd3boh.outertune.utils.appBookmarkSelection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppPlaylistBookmarkScreen(
    navController: NavController,
    playlist: Playlist,
    snapshot: List<PlaylistSong>,
) {
    val entry = playlist.playlist
    val selection = entry.appBookmarkSelection()
    val browseId = entry.browseId?.takeIf(String::isNotBlank)
    val connected = LocalNetworkConnected.current
    val menu = LocalMenuState.current
    var confirmRemove by remember(selection) { mutableStateOf(false) }
    val insets = LocalPlayerAwareWindowInsets.current
    LazyColumn(
        modifier = Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Top)),
        contentPadding = insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom).asPaddingValues(),
    ) {
        item {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(if (entry.bookmarkedAt != null) R.string.app_playlist_bookmark_label
                        else R.string.app_playlist_bookmark_not_saved),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(stringResource(R.string.app_playlist_bookmark_explanation))
                Text(if (snapshot.isEmpty()) stringResource(R.string.app_playlist_bookmark_empty)
                    else stringResource(R.string.app_playlist_bookmark_snapshot, snapshot.size))
                if (browseId != null) {
                    TextButton(onClick = { openAppPlaylistBookmarkSource(navController, browseId) }, enabled = connected) {
                        Text(stringResource(R.string.app_playlist_bookmark_open))
                    }
                    if (!connected) Text(stringResource(R.string.app_playlist_bookmark_offline))
                }
                if (selection != null) {
                    TextButton(onClick = { confirmRemove = true }) {
                        Text(stringResource(R.string.app_playlist_bookmark_remove))
                    }
                }
            }
        }
        // Room supplies occurrence order; use map identity so duplicate tracks remain separate.
        items(snapshot, key = { it.map.id }) { row ->
            val artists = row.song.artists.joinToString { it.name }
            ListItem(
                headlineContent = { Text(row.song.song.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = if (artists.isNotEmpty()) {
                    { Text(artists, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } else null,
            )
        }
    }
    TopAppBar(
        title = { Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        windowInsets = TopBarInsets,
        navigationIcon = {
            IconButton(onClick = { navController.navigateUp() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.app_playlist_bookmark_back))
            }
        },
        actions = {
            IconButton(onClick = { menu.show {
                AppPlaylistBookmarkMenu(navController, playlist, onDismiss = menu::dismiss)
            } }) {
                Icon(Icons.Rounded.MoreVert, stringResource(R.string.app_playlist_bookmark_options))
            }
        },
    )
    if (confirmRemove && selection != null) {
        RemoveAppPlaylistBookmarkDialog(selection, entry.name, onDismiss = { confirmRemove = false }, onRemoved = {
            confirmRemove = false
            navController.navigateUp()
        })
    }
}
