package com.dd3boh.outertune.ui.dialog

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dd3boh.outertune.R
import com.dd3boh.outertune.transfer.LibraryExportTarget
import com.dd3boh.outertune.transfer.LibraryImportState
import com.dd3boh.outertune.transfer.StagedTransfer
import com.dd3boh.outertune.transfer.TransferDisposition
import com.dd3boh.outertune.transfer.TransferDocument
import com.dd3boh.outertune.transfer.safeTransferFileName
import com.dd3boh.outertune.viewmodels.LibraryImportViewModel

sealed interface LibraryTransferRequest {
    data class ExportPlaylist(val id: String, val name: String) : LibraryTransferRequest
    data class ExportDocument(val document: TransferDocument, val name: String) : LibraryTransferRequest
    data object ExportLibrary : LibraryTransferRequest
    data object Import : LibraryTransferRequest
}

/** Export keeps its existing activity owner. Only real import surfaces request a scoped owner. */
@Composable
fun LibraryTransferHost(
    request: LibraryTransferRequest?,
    importScope: String? = null,
    onRequestConsumed: () -> Unit,
) {
    val export = LocalLibraryExport.current
    val importer = if (importScope != null) hiltViewModel<LibraryImportViewModel>(key = importScope) else null
    LaunchedEffect(request, importer) {
        when (request) {
            is LibraryTransferRequest.ExportPlaylist -> {
                export.offer(LibraryExportTarget.Playlist(request.id, request.name.safeTransferFileName()))
                onRequestConsumed()
            }
            is LibraryTransferRequest.ExportDocument -> {
                export.offer(LibraryExportTarget.Document(request.document, request.name.safeTransferFileName()))
                onRequestConsumed()
            }
            LibraryTransferRequest.ExportLibrary -> {
                export.offer(LibraryExportTarget.Library)
                onRequestConsumed()
            }
            LibraryTransferRequest.Import -> {
                onRequestConsumed()
                importer?.requestPicker()
            }
            null -> Unit
        }
    }
    if (importer != null) ImportReviewSurface(importer)
}

@Composable
private fun ImportReviewSurface(model: LibraryImportViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current.libraryImportActivity()
    DisposableEffect(model, activity) {
        onDispose { model.onScreenDisposed(activity?.isChangingConfigurations == true) }
    }
    when (val phase = state) {
        LibraryImportState.Idle -> Unit
        is LibraryImportState.Pick -> key(phase.ticket) {
            // A stable registration for this ticket survives a configuration change but can never
            // deliver an old result to a later request. The ViewModel records the one launch.
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                model.pickerResult(phase.ticket, uri)
            }
            LaunchedEffect(phase.ticket) {
                if (model.markPickerLaunched(phase.ticket)) {
                    try {
                        picker.launch(arrayOf("*/*"))
                    } catch (_: IllegalStateException) {
                        model.pickerLaunchFailed(phase.ticket)
                    } catch (_: android.content.ActivityNotFoundException) {
                        model.pickerLaunchFailed(phase.ticket)
                    }
                }
            }
        }
        is LibraryImportState.Read, is LibraryImportState.Write -> {
            val cancellable = phase is LibraryImportState.Read
            AlertDialog(
                onDismissRequest = { if (cancellable) model.dismiss() },
                title = { Text(stringResource(R.string.transfer_in_progress)) },
                text = { CircularProgressIndicator() },
                confirmButton = {},
                dismissButton = {
                    if (cancellable) TextButton(onClick = model::dismiss) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
        is LibraryImportState.Review -> ImportDocumentReview(phase, model)
        is LibraryImportState.Result -> ImportDocumentResult(phase, onDismiss = model::dismiss)
        is LibraryImportState.Failed -> AlertDialog(
            onDismissRequest = model::dismiss,
            title = { Text(stringResource(R.string.transfer_failed)) },
            text = { Text(phase.detail ?: stringResource(R.string.transfer_failed)) },
            confirmButton = { TextButton(onClick = model::dismiss) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

@Composable
private fun ImportDocumentReview(phase: LibraryImportState.Review, model: LibraryImportViewModel) {
    val original = phase.original
    val choice = phase.choices
    val preview = remember(original, choice) { choice.select(original) }
    val counts = remember(preview.staged) { preview.staged.reviewCounts() }
    AlertDialog(
        onDismissRequest = model::dismiss,
        title = { Text(stringResource(R.string.transfer_import_preview_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                original.foreignSource?.let { label ->
                    val scopeRes = if (original.manualExamined > 0) R.string.transfer_foreign_scope_manual
                        else R.string.transfer_foreign_scope
                    Text(stringResource(scopeRes, label))
                    ForeignImportOption(stringResource(R.string.transfer_foreign_tracks), choice.tracks) {
                        model.change(phase.consent, choice.copy(tracks = it))
                    }
                    ForeignImportOption(stringResource(R.string.transfer_foreign_playlists), choice.playlists) {
                        model.change(phase.consent, choice.copy(playlists = it))
                    }
                    if (original.foreignHistory.isNotEmpty()) {
                        ForeignImportOption(stringResource(R.string.transfer_foreign_history), choice.history) {
                            model.change(phase.consent, choice.copy(history = it))
                        }
                        val history = preview.reviewHistory()
                        Text(stringResource(
                            R.string.transfer_foreign_history_review, history.found, history.available,
                            history.alreadyImported, history.missingTrack, history.repeated,
                        ))
                    }
                    if (original.manualExamined > 0) {
                        val (eligible, skipped) = preview.manualPreviewCounts()
                        ForeignImportOption(stringResource(R.string.transfer_foreign_manual, eligible, skipped), choice.manualLyrics) {
                            model.change(phase.consent, choice.copy(manualLyrics = it))
                        }
                    }
                }
                Text(
                    stringResource(R.string.transfer_import_preview_counts, preview.document.playlists.size,
                        counts.total, counts.new, counts.existing, counts.unresolved, counts.duplicate, 0),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                if (preview.document.playlists.any { !it.isLocal }) {
                    Text(stringResource(R.string.transfer_import_link_scope))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = choice.hasScope, onClick = { model.confirm(phase.consent) }) {
                Text(stringResource(R.string.transfer_import_confirm))
            }
        },
        dismissButton = { TextButton(onClick = model::dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun ImportDocumentResult(phase: LibraryImportState.Result, onDismiss: () -> Unit) {
    val result = phase.result
    val resources = LocalResources.current
    val message = buildString {
        append(resources.getString(R.string.transfer_imported, result.createdSongs, result.addedPlaylistEntries))
        if (result.createdPlaylists > 0 || result.reusedPlaylists > 0) {
            append('\n')
            append(resources.getString(R.string.transfer_import_playlist_result,
                result.createdPlaylists, result.reusedPlaylists - result.unchangedReferencedPlaylists,
                result.unchangedReferencedPlaylists))
        }
        if (phase.choices.history) {
            append('\n')
            append(resources.getString(R.string.listen_history))
            append(": ")
            append(result.importedListeningEvents)
            if (result.skippedReviewedListeningEvents > 0) {
                append('\n')
                append(resources.getString(R.string.transfer_foreign_history_changed, result.skippedReviewedListeningEvents))
            }
        }
        if (phase.choices.manualLyrics) {
            append('\n')
            append(resources.getString(R.string.transfer_foreign_manual_result, result.importedManualLyrics, result.skippedManualLyrics))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.transfer_foreign_result_title)) },
        text = { Text(message, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}

private data class ReviewCounts(val total: Int, val new: Int, val existing: Int, val unresolved: Int, val duplicate: Int)

private fun StagedTransfer.reviewCounts(): ReviewCounts {
    var created = 0
    var existing = 0
    var unresolved = 0
    var duplicate = 0
    fun consume(disposition: TransferDisposition) {
        when (disposition) {
            TransferDisposition.CREATE -> created++
            TransferDisposition.EXISTING -> existing++
            TransferDisposition.UNRESOLVED -> unresolved++
            TransferDisposition.DUPLICATE -> duplicate++
        }
    }
    for (track in library) consume(track.disposition)
    for (playlist in playlists) for (track in playlist.tracks) consume(track.disposition)
    return ReviewCounts(created + existing + unresolved + duplicate, created, existing, unresolved, duplicate)
}

@Composable
private fun ForeignImportOption(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Text(label, modifier = Modifier.padding(end = 4.dp))
    }
}

private fun Context.libraryImportActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        val base = context.baseContext ?: return null
        if (base === context) return null
        context = base
    }
    return context as? Activity
}
