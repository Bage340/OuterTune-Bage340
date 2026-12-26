package com.dd3boh.outertune.ui.menu

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Output
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.models.DirectoryTree
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.ui.component.LocalQueueActions
import com.dd3boh.outertune.ui.component.items.SongFolderItem
import com.dd3boh.outertune.ui.dialog.AddToPlaylistDialog
import com.dd3boh.outertune.ui.dialog.AddToQueueDialog
import com.dd3boh.outertune.ui.dialog.LocalLibraryExport
import com.dd3boh.outertune.utils.joinByBullet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Composable
fun FolderMenu(
    folder: DirectoryTree,
    navController: NavController,
    onDismiss: () -> Unit,
    localQueueActions: LocalQueueActions?,
) {
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val queueBoard by playerConnection.queueBoard.collectAsState()
    val export = LocalLibraryExport.current
    val folderPath = folder.getFullSquashedDir()
    val folderName = folderPath.trimEnd('/').substringAfterLast('/')

    var subDirSongCount by remember(folderPath) { mutableStateOf<Int?>(null) }
    LaunchedEffect(folderPath) {
        subDirSongCount = withContext(Dispatchers.IO) { database.localSongCountInPath(folderPath).first() }
    }

    var showChooseQueueDialog by rememberSaveable(folderPath) { mutableStateOf(false) }
    var showChoosePlaylistDialog by rememberSaveable(folderPath) { mutableStateOf(false) }
    var manualFolderSongs by remember(folderPath) { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(folderPath, showChooseQueueDialog, showChoosePlaylistDialog) {
        if (showChooseQueueDialog || showChoosePlaylistDialog) {
            manualFolderSongs = withContext(Dispatchers.IO) { database.localSongsInDirDeep(folderPath) }
            if (manualFolderSongs.isNullOrEmpty()) {
                showChooseQueueDialog = false
                showChoosePlaylistDialog = false
            }
        }
    }

    // folder info
    SongFolderItem(
        folderTitle = folder.getSquashedDir(),
        modifier = Modifier,
        subtitle = subDirSongCount?.let { joinByBullet(pluralStringResource(R.plurals.n_song, it, it), folder.parent) }
            ?: folder.parent,
    )

    HorizontalDivider()

    // options
    GridMenu(
        contentPadding = PaddingValues(
            start = 8.dp,
            top = 8.dp,
            end = 8.dp,
            bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
        )
    ) {
        if ((subDirSongCount ?: 0) <= 0) return@GridMenu
        GridMenuItem(
            icon = Icons.Rounded.PlayArrow,
            title = R.string.play
        ) {
            onDismiss()
            localQueueActions?.play(title = folderName) {
                database.localSongsInDirDeep(folderPath)
            }
        }
        GridMenuItem(
            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
            title = R.string.play_next
        ) {
            onDismiss()
            localQueueActions?.playNext { database.localSongsInDirDeep(folderPath) }
        }
        GridMenuItem(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            title = R.string.add_to_queue
        ) {
            if (!showChooseQueueDialog) manualFolderSongs = null
            showChoosePlaylistDialog = false
            showChooseQueueDialog = true
        }
        GridMenuItem(
            icon = Icons.Rounded.Shuffle,
            title = R.string.shuffle
        ) {
            onDismiss()
            localQueueActions?.play(title = folderName, shuffled = true) {
                database.localSongsInDirDeep(folderPath)
            }
        }
        GridMenuItem(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            title = R.string.add_to_playlist
        ) {
            if (!showChoosePlaylistDialog) manualFolderSongs = null
            showChooseQueueDialog = false
            showChoosePlaylistDialog = true
        }
        GridMenuItem(
            icon = Icons.Rounded.Output,
            title = R.string.m3u_export
        ) {
            export.offerFolderM3u(folderPath, folderName)
            onDismiss()
        }
    }

    /**
     * ---------------------------
     * Dialogs
     * ---------------------------
     */

    val selectedRows = manualFolderSongs.orEmpty()
    if (showChooseQueueDialog && selectedRows.isNotEmpty()) {
        AddToQueueDialog(
            onAdd = { queueName ->
                val q = queueBoard.addQueue(
                    queueName, selectedRows.map { it.toMediaMetadata() },
                    forceInsert = true, delta = false
                )
                q?.let {
                    queueBoard.setCurrQueue(it)
                }
            },
            onDismiss = {
                showChooseQueueDialog = false
            }
        )
    }

    if (showChoosePlaylistDialog && selectedRows.isNotEmpty()) {
        AddToPlaylistDialog(
            navController = navController,
            songIds = selectedRows.map { it.id },
            onDismiss = { showChoosePlaylistDialog = false }
        )
    }
}
