package com.dd3boh.outertune.ui.menu

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalNetworkConnected
import com.dd3boh.outertune.R
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.ui.component.items.PlaylistListItem
import com.dd3boh.outertune.ui.dialog.LibraryTransferHost
import com.dd3boh.outertune.ui.dialog.LibraryTransferRequest
import com.dd3boh.outertune.ui.dialog.MovePlaylistDialog
import com.dd3boh.outertune.utils.AppPlaylistBookmarkSelection
import com.dd3boh.outertune.utils.AppPlaylistBookmarkWrite
import com.dd3boh.outertune.utils.appBookmarkSelection
import com.dd3boh.outertune.utils.moveAppPlaylistBookmark
import com.dd3boh.outertune.utils.removeAppPlaylistBookmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Separate link browsing from the implicit loading done by the normal online screen. */
internal fun openAppPlaylistBookmarkSource(navController: NavController, browseId: String) {
    navController.navigate("online_playlist/${Uri.encode(browseId)}")
}

@Composable
internal fun AppPlaylistBookmarkMenu(
    navController: NavController,
    playlist: Playlist,
    onDismiss: () -> Unit,
) {
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val connected = LocalNetworkConnected.current
    val entry = playlist.playlist
    val selection = entry.appBookmarkSelection()
    val browseId = entry.browseId?.takeIf(String::isNotBlank)
    var removing by remember(selection) { mutableStateOf(false) }
    var moving by remember(selection) { mutableStateOf(false) }
    var movingBusy by remember(entry.id) { mutableStateOf(false) }
    var export by remember(entry.id) { mutableStateOf<LibraryTransferRequest?>(null) }

    PlaylistListItem(playlist, subtitle = stringResource(R.string.app_playlist_bookmark_label))
    HorizontalDivider()
    GridMenu(contentPadding = PaddingValues(bottom = 16.dp)) {
        browseId?.let { id ->
            GridMenuItem(icon = Icons.Rounded.Language, title = R.string.app_playlist_bookmark_open, enabled = connected) {
                onDismiss()
                openAppPlaylistBookmarkSource(navController, id)
            }
            GridMenuItem(icon = Icons.Rounded.Share, title = R.string.share) {
                val link = Uri.Builder().scheme("https").authority("music.youtube.com").path("/playlist")
                    .appendQueryParameter("list", id).build().toString()
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, link)
                }, null))
                onDismiss()
            }
        }
        if (playlist.songCount > 0) {
            GridMenuItem(icon = Icons.Rounded.Output, title = R.string.transfer_export_playlist) {
                export = LibraryTransferRequest.ExportPlaylist(entry.id, entry.name)
            }
        }
        if (selection != null) {
            GridMenuItem(icon = Icons.AutoMirrored.Rounded.DriveFileMove, title = R.string.move_to_folder, enabled = !movingBusy) {
                moving = true
            }
            GridMenuItem(icon = Icons.Rounded.PlaylistRemove, title = R.string.app_playlist_bookmark_remove, enabled = !movingBusy) {
                removing = true
            }
        }
    }
    LibraryTransferHost(export) { export = null }
    if (removing && selection != null) {
        RemoveAppPlaylistBookmarkDialog(selection, entry.name, onDismiss = { removing = false }, onRemoved = onDismiss)
    }
    if (moving && selection != null) {
        MovePlaylistDialog(onDismiss = { moving = false }, onMove = { destination ->
            if (!movingBusy) {
                movingBusy = true
                scope.launch {
                    try {
                        val status = database.moveAppPlaylistBookmark(selection, destination)
                        when (status) {
                            AppPlaylistBookmarkWrite.APPLIED -> onDismiss()
                            AppPlaylistBookmarkWrite.NO_LONGER_CURRENT -> Toast.makeText(context, R.string.app_playlist_bookmark_changed, Toast.LENGTH_SHORT).show()
                            AppPlaylistBookmarkWrite.FOLDER_UNAVAILABLE -> Toast.makeText(context, R.string.app_playlist_bookmark_failed, Toast.LENGTH_SHORT).show()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Toast.makeText(context, R.string.app_playlist_bookmark_failed, Toast.LENGTH_SHORT).show()
                    } finally {
                        movingBusy = false
                    }
                }
            }
        })
    }
}

@Composable
internal fun RemoveAppPlaylistBookmarkDialog(
    selection: AppPlaylistBookmarkSelection,
    name: String,
    onDismiss: () -> Unit,
    onRemoved: () -> Unit,
) {
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    var busy by remember(selection) { mutableStateOf(false) }
    var unavailable by remember(selection) { mutableStateOf(false) }
    var failed by remember(selection) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.app_playlist_bookmark_remove)) },
        text = {
            Text(when {
                failed -> stringResource(R.string.app_playlist_bookmark_failed)
                unavailable -> stringResource(R.string.app_playlist_bookmark_changed)
                else -> stringResource(R.string.app_playlist_bookmark_remove_confirm, name)
            })
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(android.R.string.cancel)) }
        },
        confirmButton = {
            TextButton(enabled = !busy && !unavailable, onClick = {
                if (!busy && !unavailable) {
                    busy = true
                    failed = false
                    scope.launch {
                        try {
                            when (database.removeAppPlaylistBookmark(selection)) {
                                AppPlaylistBookmarkWrite.APPLIED -> onRemoved()
                                AppPlaylistBookmarkWrite.NO_LONGER_CURRENT -> unavailable = true
                                AppPlaylistBookmarkWrite.FOLDER_UNAVAILABLE -> failed = true
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            busy = false
                        }
                    }
                }
            }) { Text(stringResource(R.string.app_playlist_bookmark_remove_action)) }
        },
    )
}
