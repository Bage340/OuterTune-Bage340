package com.dd3boh.outertune.ui.menu

import android.app.SearchManager
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.R
import com.dd3boh.outertune.extensions.isInternetConnected
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.SettingsClickToReveal
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.dialog.ListDialog
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.ui.screens.settings.fragments.LyricFormatFrag
import com.dd3boh.outertune.ui.screens.settings.fragments.LyricParserFrag
import com.dd3boh.outertune.ui.screens.settings.fragments.LyricSourceFrag
import com.dd3boh.outertune.viewmodels.LyricsMenuViewModel


import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.dd3boh.outertune.lyrics.LyricsDocumentSource
import com.dd3boh.outertune.lyrics.LyricsMenuSnapshot
import com.dd3boh.outertune.lyrics.StoredLyricsChange
import com.dd3boh.outertune.lyrics.StoredLyricsOutcome
import com.dd3boh.outertune.lyrics.MAX_LYRIC_OFFSET_MS
import com.dd3boh.outertune.lyrics.TrackLyricsPreference
import com.dd3boh.outertune.lyrics.TrackLyricsSource
import com.dd3boh.outertune.lyrics.TrackLyricsTuning
import com.dd3boh.outertune.lyrics.TrackLyricsTuningOutcome
import com.dd3boh.outertune.lyrics.saveTrackLyricsTuning
import com.dd3boh.outertune.utils.dataStore
import org.akanework.gramophone.logic.utils.SemanticLyrics
import com.dd3boh.outertune.lyrics.isUsableStoredLyrics
import com.dd3boh.outertune.lyrics.makeLyricsMenuSnapshot
import com.dd3boh.outertune.lyrics.mutateStoredLyrics
import com.dd3boh.outertune.playback.LyricsDisplayState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LyricsMenu(
    mediaMetadata: MediaMetadata,
    openedDisplay: LyricsDisplayState,
    openedTrackPreference: TrackLyricsPreference?,
    stillCurrent: () -> Boolean,
    onDismiss: () -> Unit,
    viewModel: LyricsMenuViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelSearch() }
    }

    // An opened menu owns exactly one immutable document/version. Read any sidecar on IO, not
    // repeatedly during composition. It is an editor input, never a Room row or deletion target.
    var snapshot by remember { mutableStateOf<LyricsMenuSnapshot?>(null) }
    var outcome by remember { mutableStateOf<StoredLyricsOutcome?>(null) }
    var tuningOutcome by remember { mutableStateOf<TrackLyricsTuningOutcome?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            if (openedDisplay.mediaId != mediaMetadata.id || !stillCurrent()) {
                outcome = StoredLyricsOutcome.STALE
                return@LaunchedEffect
            }
            val row = withContext(Dispatchers.IO) { database.lyrics(mediaMetadata.id).first() }
            if (row != openedDisplay.storedRow || !stillCurrent()) {
                outcome = StoredLyricsOutcome.STALE
                return@LaunchedEffect
            }
            // The player already resolved the exact usable sidecar (including format priority).
            // Never reopen a different file for the editor or mutate the sidecar itself.
            val sidecar = openedDisplay.localDocumentRaw.takeIf { openedDisplay.documentSource == LyricsDocumentSource.LOCAL_FILE }
            if (!stillCurrent()) {
                outcome = StoredLyricsOutcome.STALE
                return@LaunchedEffect
            }
            snapshot = makeLyricsMenuSnapshot(mediaMetadata.id, row, openedDisplay.documentSource, sidecar)
            if (snapshot == null) outcome = StoredLyricsOutcome.STALE
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            outcome = StoredLyricsOutcome.FAILED
        }
    }

    fun commit(target: LyricsMenuSnapshot, change: StoredLyricsChange) {
        if (busy || outcome != null || tuningOutcome != null) return
        if (!stillCurrent()) {
            outcome = StoredLyricsOutcome.STALE
            return
        }
        busy = true
        scope.launch {
            // Playback identity is main-looper-owned; the DB transaction owns the exact stored row.
            val result = mutateStoredLyrics(database, target, change) {
                withContext(Dispatchers.Main.immediate) { stillCurrent() }
            }
            busy = false
            outcome = result
            // The Room-backed player display updates on its own. Never publish speculative text.
        }
    }

    var editTarget by remember { mutableStateOf<LyricsMenuSnapshot?>(null) }
    var deleteTarget by remember { mutableStateOf<LyricsMenuSnapshot?>(null) }
    editTarget?.let { opened ->
        TextFieldDialog(
            onDismiss = { editTarget = null },
            icon = { Icon(imageVector = Icons.Rounded.Edit, contentDescription = null) },
            title = { Text(text = mediaMetadata.title) },
            initialTextFieldValue = TextFieldValue(opened.editorText),
            singleLine = false,
            isInputValid = { it.isUsableStoredLyrics() },
            onDone = { text -> commit(opened, StoredLyricsChange.Save(text)) },
        )
    }

    deleteTarget?.let { opened ->
        DefaultDialog(
            onDismiss = { deleteTarget = null },
            content = {
                Text(
                    text = stringResource(R.string.delete_lyric_confirm, mediaMetadata.title),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            },
            buttons = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(android.R.string.cancel)) }
                TextButton(onClick = {
                    deleteTarget = null
                    commit(opened, StoredLyricsChange.Delete)
                }) { Text(stringResource(android.R.string.ok)) }
            }
        )
    }

    // One result chooser belongs to the exact search generation and captured editor snapshot.
    var showSearchDialog by remember { mutableStateOf(false) }
    var chooserTarget by remember { mutableStateOf<LyricsMenuSnapshot?>(null) }
    var searchToken by remember { mutableStateOf<Long?>(null) }
    val (titleField, onTitleFieldChange) = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(mediaMetadata.title))
    }
    val (artistField, onArtistFieldChange) = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(mediaMetadata.artists.joinToString { it.name }))
    }

    if (showSearchDialog) {
        DefaultDialog(
            onDismiss = { showSearchDialog = false },
            icon = { Icon(imageVector = Icons.Rounded.Search, contentDescription = null) },
            title = { Text(stringResource(R.string.search_lyrics)) },
            buttons = {
                TextButton(onClick = { showSearchDialog = false }) { Text(stringResource(android.R.string.cancel)) }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    showSearchDialog = false
                    if (!stillCurrent()) {
                        outcome = StoredLyricsOutcome.STALE
                    } else {
                        onDismiss()
                        try {
                            context.startActivity(Intent(Intent.ACTION_WEB_SEARCH).apply {
                                putExtra(SearchManager.QUERY, "${artistField.text} ${titleField.text} lyrics")
                            })
                        } catch (_: Exception) { }
                    }
                }) { Text(stringResource(R.string.search_online)) }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    showSearchDialog = false
                    val opened = snapshot
                    if (opened == null || !stillCurrent()) {
                        outcome = StoredLyricsOutcome.STALE
                    } else {
                        chooserTarget = opened
                        searchToken = viewModel.search(mediaMetadata.id, titleField.text, artistField.text, mediaMetadata.duration)
                    }
                }) { Text(stringResource(android.R.string.ok)) }
            }
        ) {
            OutlinedTextField(
                value = titleField, onValueChange = onTitleFieldChange, singleLine = true,
                label = { Text(stringResource(R.string.song_title)) }
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = artistField, onValueChange = onArtistFieldChange, singleLine = true,
                label = { Text(stringResource(R.string.song_artists)) }
            )
        }
    }

    val token = searchToken
    val openedChooser = chooserTarget
    if (token != null && openedChooser != null) {
        val results by viewModel.results.collectAsState()
        val isLoading by viewModel.isLoading.collectAsState()
        val searchError by viewModel.searchError.collectAsState()
        var expandedItemIndex by remember(token) { mutableIntStateOf(-1) }
        ListDialog(onDismiss = {
            viewModel.cancelSearch()
            chooserTarget = null
            searchToken = null
        }) {
            itemsIndexed(results) { index, result ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        val eligible = stillCurrent() && viewModel.acceptsSelection(token, openedChooser.mediaId, result)
                        viewModel.cancelSearch()
                        chooserTarget = null
                        searchToken = null
                        if (eligible) commit(openedChooser, StoredLyricsChange.Save(result.lyrics))
                        else outcome = StoredLyricsOutcome.STALE
                    }.padding(12.dp).animateContentSize()
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(result.lyrics, style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (index == expandedItemIndex) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(result.providerName, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary, maxLines = 1)
                            if (result.lyrics.startsWith("[")) Icon(Icons.Rounded.Sync, null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(start = 4.dp).size(18.dp))
                        }
                    }
                    IconButton(onClick = { expandedItemIndex = if (expandedItemIndex == index) -1 else index }) {
                        Icon(if (expandedItemIndex == index) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                    }
                }
            }
            if (isLoading) item {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) { CircularProgressIndicator() }
            }
            if (!isLoading && results.isEmpty()) item {
                Text(stringResource(lyricsSearchMessage(searchError, context.isInternetConnected())),
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    var showTrackTuning by remember { mutableStateOf(false) }
    val capturedTuning = openedTrackPreference?.takeIf { it.mediaId == mediaMetadata.id }
    if (showTrackTuning && capturedTuning != null) {
        var source by remember(capturedTuning) { mutableStateOf(capturedTuning.tuning.source) }
        var offsetText by remember(capturedTuning) { mutableStateOf(capturedTuning.tuning.offsetMs.toString()) }
        val timed = openedDisplay.lyrics is SemanticLyrics.SyncedLyrics
        val offset = offsetText.toIntOrNull()?.takeIf { it in -MAX_LYRIC_OFFSET_MS..MAX_LYRIC_OFFSET_MS }
        DefaultDialog(
            onDismiss = { showTrackTuning = false },
            title = { Text(stringResource(R.string.lyrics_track_tuning)) },
            buttons = {
                TextButton(onClick = { showTrackTuning = false }) { Text(stringResource(android.R.string.cancel)) }
                TextButton(enabled = offset != null && capturedTuning.canEdit && !busy, onClick = {
                    val desired = TrackLyricsTuning(requireNotNull(offset), source)
                    showTrackTuning = false
                    if (!stillCurrent()) tuningOutcome = TrackLyricsTuningOutcome.STALE else {
                        busy = true
                        scope.launch {
                            val result = saveTrackLyricsTuning(context.dataStore, capturedTuning, desired) {
                                withContext(Dispatchers.Main.immediate) { stillCurrent() }
                            }
                            busy = false
                            tuningOutcome = result
                        }
                    }
                }) { Text(stringResource(android.R.string.ok)) }
            },
        ) {
            Text(mediaMetadata.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 12.dp))
            Text(stringResource(R.string.lyrics_track_source_description), modifier = Modifier.padding(12.dp))
            for (choice in TrackLyricsSource.entries) {
                val name = when (choice) {
                    TrackLyricsSource.GLOBAL -> R.string.lyrics_track_source_global
                    TrackLyricsSource.LOCAL_FIRST -> R.string.lyrics_track_source_local
                    TrackLyricsSource.SAVED_FIRST -> R.string.lyrics_track_source_saved
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { source = choice }.padding(horizontal = 12.dp)) {
                    RadioButton(selected = source == choice, onClick = { source = choice })
                    Text(stringResource(name), modifier = Modifier.padding(start = 8.dp))
                }
            }
            OutlinedTextField(value = offsetText, onValueChange = { offsetText = it },
                label = { Text(stringResource(R.string.lyrics_track_offset_ms)) },
                singleLine = true, enabled = timed, isError = offset == null,
                modifier = Modifier.fillMaxWidth().padding(12.dp))
            Text(stringResource(if (timed) R.string.lyrics_track_offset_description else R.string.lyrics_track_offset_unavailable),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp))
            TextButton(onClick = { offsetText = "0" }) { Text(stringResource(R.string.lyrics_track_offset_reset)) }
        }
    }

    tuningOutcome?.let { result ->
        val message = when (result) {
            TrackLyricsTuningOutcome.SAVED -> R.string.lyrics_track_saved
            TrackLyricsTuningOutcome.UNCHANGED -> R.string.lyrics_mutation_unchanged
            TrackLyricsTuningOutcome.STALE -> R.string.lyrics_mutation_stale
            TrackLyricsTuningOutcome.INVALID -> R.string.lyrics_track_invalid
            TrackLyricsTuningOutcome.LIMIT -> R.string.lyrics_track_limit
            TrackLyricsTuningOutcome.FAILED -> R.string.lyrics_mutation_failed
        }
        DefaultDialog(onDismiss = onDismiss, content = { Text(stringResource(message), modifier = Modifier.padding(18.dp)) },
            buttons = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } })
    }

    var showSettings by remember { mutableStateOf(false) }
    if (showSettings) {
        DefaultDialog(
            onDismiss = { showSettings = false; onDismiss() },
            content = {
                Column {
                    Text(stringResource(R.string.settings), style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 18.dp))
                    PreferenceGroupTitle(title = stringResource(R.string.grp_lyrics_format))
                    LyricFormatFrag()
                    SettingsClickToReveal(stringResource(R.string.more_settings)) {
                        PreferenceGroupTitle(title = stringResource(R.string.grp_lyrics_source)); LyricSourceFrag()
                        PreferenceGroupTitle(title = stringResource(R.string.grp_lyrics_parser)); LyricParserFrag()
                    }
                }
            },
            buttons = {
                TextButton(onClick = { showSettings = false; onDismiss() }) { Text(stringResource(android.R.string.ok)) }
            }
        )
    }

    outcome?.let { result ->
        val message = when (result) {
            StoredLyricsOutcome.SAVED -> if (snapshot?.displaySource == LyricsDocumentSource.LOCAL_FILE)
                R.string.lyrics_mutation_saved_local else R.string.lyrics_mutation_saved
            StoredLyricsOutcome.DELETED -> R.string.lyrics_mutation_deleted
            StoredLyricsOutcome.UNCHANGED -> R.string.lyrics_mutation_unchanged
            StoredLyricsOutcome.STALE -> R.string.lyrics_mutation_stale
            StoredLyricsOutcome.INVALID -> R.string.lyrics_mutation_invalid
            StoredLyricsOutcome.FAILED -> R.string.lyrics_mutation_failed
        }
        DefaultDialog(onDismiss = onDismiss, content = {
            Text(stringResource(message), modifier = Modifier.padding(18.dp))
        }, buttons = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } })
    }

    GridMenu(contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp,
        bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding())) {
        val opened = snapshot
        if (opened == null || busy) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                val source = when (opened.displaySource) {
                    LyricsDocumentSource.LOCAL_FILE -> R.string.lyrics_menu_local_source
                    LyricsDocumentSource.STORED_TEXT -> R.string.lyrics_menu_stored_source
                    else -> R.string.lyrics_menu_no_stored_source
                }
                Text(stringResource(source), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
            val enabled = outcome == null && tuningOutcome == null
            GridMenuItem(icon = Icons.Rounded.Edit, title = R.string.edit, enabled = enabled) { editTarget = opened }
            GridMenuItem(icon = Icons.Rounded.SyncAlt, title = R.string.refetch, enabled = enabled) {
                if (!stillCurrent()) outcome = StoredLyricsOutcome.STALE else {
                    onDismiss(); viewModel.refetchLyrics(mediaMetadata)
                }
            }
            GridMenuItem(icon = Icons.Rounded.Search, title = R.string.search, enabled = enabled) { showSearchDialog = true }
            if (opened.canDelete) {
                GridMenuItem(icon = Icons.Rounded.Delete, title = R.string.delete, enabled = enabled) { deleteTarget = opened }
            }
            GridMenuItem(icon = Icons.Rounded.Sync, title = R.string.lyrics_track_tuning, enabled = enabled && capturedTuning?.canEdit == true) { showTrackTuning = true }
            GridMenuItem(icon = Icons.Rounded.Settings, title = R.string.settings, enabled = enabled) { showSettings = true }
        }
    }
}
