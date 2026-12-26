package com.dd3boh.outertune.ui.menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.DataSyncIdKey
import com.dd3boh.outertune.extensions.isUserLoggedIn
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.utils.LocalPlaylistCopyPhase
import com.dd3boh.outertune.utils.LocalPlaylistCopyRequest
import com.dd3boh.outertune.utils.SynchronizedCopyPrivacy
import com.dd3boh.outertune.utils.SynchronizedCopyUnresolved
import com.dd3boh.outertune.utils.SynchronizedPlaylistCopyJournal
import com.dd3boh.outertune.utils.SynchronizedPlaylistCopyRequest
import com.dd3boh.outertune.utils.copyIdentityDigest
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import com.zionhuang.innertube.models.PlaylistItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

internal data class OnlinePlaylistCopyAction(
    val visible: Boolean,
    val enabled: Boolean,
    val onClick: () -> Unit,
    val syncVisible: Boolean,
    val onSyncClick: () -> Unit,
)

private enum class CopyNotice { FAILED, CANCELLED, COMPLETED, UNRESOLVED }

@Composable
internal fun rememberOnlinePlaylistCopyAction(
    playlist: PlaylistItem,
    onCopied: () -> Unit,
): OnlinePlaylistCopyAction {
    val database = LocalDatabase.current
    val context = LocalContext.current.applicationContext
    fun accountTag(): String? = context.dataStore.get(DataSyncIdKey, "").trim()
        .takeIf { it.isNotBlank() && context.isUserLoggedIn() }?.let { copyIdentityDigest(it) }
    var canSync by remember(context, playlist.id) { mutableStateOf(false) }
    LaunchedEffect(context, playlist.id) {
        canSync = withContext(Dispatchers.IO) { accountTag() != null }
    }
    val scope = rememberCoroutineScope()
    var showName by remember(playlist.id) { mutableStateOf(false) }
    var request by remember(playlist.id) { mutableStateOf<LocalPlaylistCopyRequest?>(null) }
    var syncRequest by remember(playlist.id) { mutableStateOf<SynchronizedPlaylistCopyRequest?>(null) }
    var synchronized by remember(playlist.id) { mutableStateOf(false) }
    var privacy by remember(playlist.id) { mutableStateOf<SynchronizedCopyPrivacy?>(null) }
    var job by remember(playlist.id) { mutableStateOf<Job?>(null) }
    var busy by remember(playlist.id) { mutableStateOf(false) }
    var notice by remember(playlist.id) { mutableStateOf<CopyNotice?>(null) }
    val phase = syncRequest?.phase?.collectAsState()?.value ?: request?.phase?.collectAsState()?.value
        ?: LocalPlaylistCopyPhase.IDLE
    val progress = syncRequest?.progress?.collectAsState()?.value
    val visible = playlist.id.isNotBlank() && playlist.id != "LM" && playlist.id != "SE"

    DisposableEffect(playlist.id) {
        onDispose { job?.cancel() }
    }

    fun start(checkOnly: Boolean = false) {
        val local = request
        val remote = syncRequest
        if (local == null && remote == null) return
        if (busy) return
        busy = true
        notice = null
        job = scope.launch {
            try {
                withTimeout(120_000) {
                    if (remote != null) remote.execute(checkOnly) else checkNotNull(local).execute()
                }
                notice = CopyNotice.COMPLETED
            } catch (timeout: TimeoutCancellationException) {
                notice = if (remote != null) CopyNotice.UNRESOLVED else CopyNotice.FAILED
            } catch (cancelled: CancellationException) {
                if (scope.isActive) notice = if (remote != null) CopyNotice.UNRESOLVED else CopyNotice.CANCELLED
                throw cancelled
            } catch (_: SynchronizedCopyUnresolved) {
                notice = CopyNotice.UNRESOLVED
            } catch (failure: Exception) {
                if (remote == null) reportException(failure)
                notice = if (remote != null) CopyNotice.UNRESOLVED else CopyNotice.FAILED
            } finally {
                busy = false
            }
        }
    }

    if (showName) {
        TextFieldDialog(
            title = { Text(stringResource(if (synchronized) R.string.copy_playlist_synchronized else R.string.copy_playlist_locally)) },
            initialTextFieldValue = TextFieldValue(playlist.title),
            isInputValid = { it.isNotBlank() && (!synchronized || privacy != null) },
            onDismiss = { showName = false },
            onDone = { name ->
                if (name.isNotBlank() && !busy) {
                    if (synchronized) {
                        val choice = privacy
                        if (choice != null) {
                            request = null
                            syncRequest = SynchronizedPlaylistCopyRequest(
                                database, playlist.id, name, choice,
                                SynchronizedPlaylistCopyJournal(File(context.noBackupFilesDir, "playlist-copy"), playlist.id),
                                accountTag = { accountTag() },
                            )
                            start()
                        }
                    } else {
                        syncRequest = null
                        request = LocalPlaylistCopyRequest(database, playlist.id, name)
                        start()
                    }
                }
            },
            extraContent = {
                Column(
                    Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(if (synchronized)
                        R.string.copy_playlist_sync_description else R.string.copy_playlist_local_description))
                    if (synchronized) {
                        for (choice in SynchronizedCopyPrivacy.entries) {
                            FilterChip(
                                selected = privacy == choice,
                                onClick = { privacy = choice },
                                label = { Text(stringResource(when (choice) {
                                    SynchronizedCopyPrivacy.PRIVATE -> R.string.copy_playlist_privacy_private
                                    SynchronizedCopyPrivacy.UNLISTED -> R.string.copy_playlist_privacy_unlisted
                                    SynchronizedCopyPrivacy.PUBLIC -> R.string.copy_playlist_privacy_public
                                })) },
                            )
                        }
                    }
                }
            },
        )
    }

    if (busy) {
        AlertDialog(
            onDismissRequest = { job?.cancel() },
            title = { Text(stringResource(if (syncRequest != null)
                R.string.copy_playlist_synchronized else R.string.copy_playlist_locally)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text(stringResource(if (phase == LocalPlaylistCopyPhase.SAVING)
                        R.string.copy_playlist_saving else R.string.copy_playlist_loading))
                    progress?.let { Text("${it.completed} / ${it.total}") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { job?.cancel() }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }

    notice?.let { currentNotice ->
        val completed = currentNotice == CopyNotice.COMPLETED
        fun dismiss() {
            notice = null
            request = null
            syncRequest = null
            if (completed) onCopied()
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(if (syncRequest != null)
                R.string.copy_playlist_synchronized else R.string.copy_playlist_locally)) },
            text = { Text(stringResource(when (currentNotice) {
                CopyNotice.COMPLETED -> R.string.copy_playlist_completed
                CopyNotice.CANCELLED -> R.string.copy_playlist_cancelled
                CopyNotice.FAILED -> R.string.copy_playlist_failed
                CopyNotice.UNRESOLVED -> R.string.copy_playlist_sync_unresolved
            })) },
            confirmButton = {
                if (completed) {
                    TextButton(onClick = ::dismiss) { Text(stringResource(android.R.string.ok)) }
                } else if (currentNotice == CopyNotice.UNRESOLVED) {
                    TextButton(onClick = { start(checkOnly = true) }) { Text(stringResource(R.string.copy_playlist_sync_check)) }
                } else {
                    TextButton(onClick = { start() }) { Text(stringResource(R.string.retry)) }
                }
            },
            dismissButton = {
                if (!completed) {
                    TextButton(onClick = ::dismiss) { Text(stringResource(android.R.string.cancel)) }
                }
            },
        )
    }

    fun choose(remote: Boolean) {
        if (!busy && notice == null && (!remote || canSync)) {
            synchronized = remote
            privacy = null
            showName = true
        }
    }

    return OnlinePlaylistCopyAction(
        visible = visible,
        enabled = visible && !busy && !showName && notice == null,
        onClick = { choose(false) },
        syncVisible = visible && canSync,
        onSyncClick = { choose(true) },
    )
}
