package com.dd3boh.outertune.ui.screens.settings.fragments

import android.os.SystemClock
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.InnerTubeCookieKey
import com.dd3boh.outertune.constants.PauseListenHistoryKey
import com.dd3boh.outertune.constants.PauseRemoteListenHistoryKey
import com.dd3boh.outertune.constants.PauseSearchHistoryKey
import com.dd3boh.outertune.playback.listeningHistoryPrivacyFence
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.rememberPreference
import com.zionhuang.innertube.utils.parseCookieString
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ColumnScope.ListenHistoryFrag() {
    val database = LocalDatabase.current
    val context = LocalContext.current

    val (pauseListenHistory, onPauseListenHistoryChange) = rememberPreference(
        key = PauseListenHistoryKey,
        defaultValue = false
    )
    val (pauseRemoteListenHistory, onPauseRemoteListenHistoryChange) = rememberPreference(
        key = PauseRemoteListenHistoryKey,
        defaultValue = false
    )

    val innerTubeCookie by rememberPreference(InnerTubeCookieKey, "")
    val isLoggedIn = remember(innerTubeCookie) {
        "SAPISID" in parseCookieString(innerTubeCookie)
    }

    var showClearListenHistoryDialog by remember { mutableStateOf(false) }
    var clearingHistory by remember { mutableStateOf(false) }
    var clearHistoryFailed by remember { mutableStateOf(false) }
    var changingPause by remember { mutableStateOf(false) }
    var changePauseFailed by remember { mutableStateOf(false) }
    val historyScope = rememberCoroutineScope()

    SwitchPreference(
        title = { Text(stringResource(R.string.pause_listen_history)) },
        icon = { Icon(Icons.Rounded.History, null) },
        checked = pauseListenHistory,
        isEnabled = !changingPause,
        onCheckedChange = { paused ->
            if (!changingPause && paused != pauseListenHistory) {
                listeningHistoryPrivacyFence.invalidateAt(SystemClock.elapsedRealtime())
                if (!BuildConfig.LISTENING_COMMITTED_PREFIX) {
                    onPauseListenHistoryChange(paused)
                } else {
                    // Fence in the caller, before the next asynchronously delivered sample.
                    val change = database.beginListeningPrivacyChange()
                    changePauseFailed = change == null
                    if (change != null) {
                        changingPause = true
                        historyScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            val saved = withContext(NonCancellable) {
                                if (!change.revoked.await()) return@withContext false
                                try {
                                    context.dataStore.edit { it[PauseListenHistoryKey] = paused }
                                    database.confirmListeningPrivacyChange(change)
                                    true
                                } catch (_: Exception) {
                                    // Keep admission closed; the persisted switch cannot be reported as changed.
                                    false
                                }
                            }
                            changingPause = false
                            changePauseFailed = !saved
                        }
                    }
                }
            }
        },
    )
    if (changePauseFailed) Text(
        text = stringResource(R.string.error_unknown),
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
    )
    SwitchPreference(
        title = { Text(stringResource(R.string.pause_remote_listen_history)) },
        icon = { Icon(Icons.Rounded.History, null) },
        checked = pauseRemoteListenHistory,
        onCheckedChange = onPauseRemoteListenHistoryChange,
        isEnabled = !pauseListenHistory && isLoggedIn
    )
    PreferenceEntry(
        title = { Text(stringResource(R.string.clear_listen_history)) },
        icon = { Icon(Icons.Rounded.ClearAll, null) },
        onClick = {
            clearHistoryFailed = false
            showClearListenHistoryDialog = true
        }
    )

    /**
     * ---------------------------
     * Dialogs
     * ---------------------------
     */
    if (showClearListenHistoryDialog) {
        DefaultDialog(
            onDismiss = { if (!clearingHistory) showClearListenHistoryDialog = false },
            content = {
                Text(
                    text = stringResource(R.string.clear_listen_history_confirm),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
                if (clearHistoryFailed) Text(
                    text = stringResource(R.string.error_unknown),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )
            },
            buttons = {
                TextButton(
                    enabled = !clearingHistory,
                    onClick = { showClearListenHistoryDialog = false }
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }

                TextButton(
                    enabled = !clearingHistory,
                    onClick = {
                        clearHistoryFailed = false
                        clearingHistory = true
                        // A still-active Media3 occurrence can finish after the Clear and
                        // see the new Room generation. Exclude its pre-Clear total as well.
                        listeningHistoryPrivacyFence.invalidateAt(SystemClock.elapsedRealtime())
                        val receipt = database.clearListeningHistoryInOrder()
                        historyScope.launch {
                            val cleared = receipt.await()
                            clearingHistory = false
                            clearHistoryFailed = !cleared
                            if (cleared) showClearListenHistoryDialog = false
                        }
                    }
                ) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        )
    }
}

@Composable
fun ColumnScope.SearchHistoryFrag() {
    val database = LocalDatabase.current

    val (pauseSearchHistory, onPauseSearchHistoryChange) = rememberPreference(
        key = PauseSearchHistoryKey,
        defaultValue = false
    )

    var showClearSearchHistoryDialog by remember {
        mutableStateOf(false)
    }

    SwitchPreference(
        title = { Text(stringResource(R.string.pause_search_history)) },
        icon = { Icon(Icons.AutoMirrored.Rounded.ManageSearch, null) },
        checked = pauseSearchHistory,
        onCheckedChange = onPauseSearchHistoryChange
    )
    PreferenceEntry(
        title = { Text(stringResource(R.string.clear_search_history)) },
        icon = { Icon(Icons.Rounded.ClearAll, null) },
        onClick = { showClearSearchHistoryDialog = true }
    )

    /**
     * ---------------------------
     * Dialogs
     * ---------------------------
     */


    if (showClearSearchHistoryDialog) {
        DefaultDialog(
            onDismiss = { showClearSearchHistoryDialog = false },
            content = {
                Text(
                    text = stringResource(R.string.clear_search_history_confirm),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            },
            buttons = {
                TextButton(
                    onClick = { showClearSearchHistoryDialog = false }
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }

                TextButton(
                    onClick = {
                        showClearSearchHistoryDialog = false
                        database.query {
                            clearSearchHistory()
                        }
                    }
                ) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        )
    }
}
