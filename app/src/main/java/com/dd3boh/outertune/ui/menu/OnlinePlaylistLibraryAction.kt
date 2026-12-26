package com.dd3boh.outertune.ui.menu

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.R
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.utils.addOnlinePlaylistToLibrary
import com.dd3boh.outertune.utils.reportException
import com.zionhuang.innertube.models.PlaylistItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal data class OnlinePlaylistLibraryAction(
    val visible: Boolean,
    val busy: Boolean,
    val added: Boolean,
    val onClick: () -> Unit,
) {
    val enabled: Boolean get() = visible && !busy && !added
    @get:StringRes
    val title: Int get() = when {
        busy -> R.string.adding_to_app_library
        added -> R.string.in_app_library
        else -> R.string.add_to_app_library
    }
}

@Composable
internal fun rememberOnlinePlaylistLibraryAction(
    playlist: PlaylistItem,
    existing: PlaylistEntity?,
): OnlinePlaylistLibraryAction {
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    var busy by remember(playlist.id) { mutableStateOf(false) }
    var failed by remember(playlist.id) { mutableStateOf(false) }
    val visible = playlist.id.isNotBlank() && playlist.id != "LM" && playlist.id != "SE"
    val added = existing?.isLocalBookmark == true && existing.bookmarkedAt != null

    if (failed) {
        AlertDialog(
            onDismissRequest = { failed = false },
            text = { Text(stringResource(R.string.app_playlist_library_failed)) },
            confirmButton = {
                TextButton(onClick = { failed = false }) { Text(stringResource(android.R.string.ok)) }
            },
        )
    }

    return OnlinePlaylistLibraryAction(visible, busy, added) {
        if (!busy && !added && visible) {
            busy = true
            scope.launch {
                try {
                    withTimeout(15_000) { database.addOnlinePlaylistToLibrary(playlist) }
                } catch (timeout: TimeoutCancellationException) {
                    failed = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    reportException(failure)
                    failed = true
                } finally {
                    busy = false
                }
            }
        }
    }
}

@Composable
internal fun OnlinePlaylistLibraryButton(action: OnlinePlaylistLibraryAction) {
    if (!action.visible) return
    val description = stringResource(action.title)
    IconButton(onClick = action.onClick, enabled = action.enabled,
        modifier = Modifier.semantics { contentDescription = description }) {
        if (action.busy) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                painter = painterResource(if (action.added) R.drawable.library_add_check else R.drawable.library_music),
                contentDescription = null,
            )
        }
    }
}
