package com.dd3boh.outertune.ui.dialog

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dd3boh.outertune.R
import com.dd3boh.outertune.transfer.LibraryExportState
import com.dd3boh.outertune.transfer.LibraryExportTarget
import com.dd3boh.outertune.transfer.LibraryExportTask
import com.dd3boh.outertune.transfer.TransferFormat
import com.dd3boh.outertune.viewmodels.LibraryExportNotice
import com.dd3boh.outertune.viewmodels.LibraryExportViewModel

internal val LocalLibraryExport = staticCompositionLocalOf<LibraryExportViewModel> {
    error("Library export requires its activity host")
}

/** Activity-level UI for an operation that can outlive the menu it was opened from. */
@Composable
internal fun LibraryExportHost(onLaunch: (LibraryExportTask) -> Unit) {
    val model = LocalLibraryExport.current
    val state by model.state.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current

    when (val current = state) {
        is LibraryExportState.Choosing -> if (current.target is LibraryExportTarget.FolderM3u) {
            // The folder action already explicitly chose M3U; use the existing activity launcher.
            LaunchedEffect(model, current.target) { model.choose(TransferFormat.M3U8)?.let(onLaunch) }
        } else AlertDialog(
            onDismissRequest = model::dismissChoice,
            title = { Text(stringResource(R.string.transfer_choose_format)) },
            text = {
                Column {
                    for (format in TransferFormat.entries) {
                        if (current.target.supports(format)) {
                            TextButton(onClick = { model.choose(format)?.let(onLaunch) }) {
                                Text(format.name)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = model::dismissChoice) { Text(stringResource(android.R.string.cancel)) }
            },
        )
        is LibraryExportState.Writing -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.transfer_in_progress)) },
            text = { CircularProgressIndicator() },
            confirmButton = {},
        )
        LibraryExportState.Idle, is LibraryExportState.Waiting, is LibraryExportState.Orphaned -> Unit
    }

    val warning = when (notice) {
        LibraryExportNotice.FAILED -> R.string.transfer_failed to R.string.transfer_export_failed_detail
        LibraryExportNotice.UNVERIFIED -> R.string.transfer_export_unverified to R.string.transfer_export_unverified_detail
        LibraryExportNotice.DIFFERENT -> R.string.transfer_export_different to R.string.transfer_export_different_detail
        LibraryExportNotice.VERIFIED, null -> null
    }
    if (warning != null) {
        AlertDialog(
            onDismissRequest = model::dismissNotice,
            title = { Text(stringResource(warning.first)) },
            text = { Text(stringResource(warning.second)) },
            confirmButton = {
                TextButton(onClick = model::dismissNotice) { Text(stringResource(android.R.string.ok)) }
            },
        )
    }

    LaunchedEffect(notice) {
        if (notice == LibraryExportNotice.VERIFIED) {
            Toast.makeText(context.applicationContext, R.string.transfer_exported, Toast.LENGTH_LONG).show()
            model.dismissNotice()
        }
    }
}
