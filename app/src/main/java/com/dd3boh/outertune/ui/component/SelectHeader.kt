/*
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.component

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.R
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.menu.MenuState
import com.dd3boh.outertune.ui.menu.SelectionMediaMetadataMenu

@Composable
fun RowScope.SelectHeader(
    navController: NavController,
    selectedItems: List<MediaMetadata>,
    totalItemCount: Int,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    menuState: MenuState,
    onDismiss: () -> Unit = {},
    offlineQueueGate: OfflineQueueGate? = null,
    onRemoveFromHistory: (() -> Unit)? = null,
    // Opt in with an immutable owner/query/ordered-row key on exact local selection surfaces.
    exactSelectionKey: Any? = null,
) {
    val context = LocalContext.current
    val exact = exactSelectionKey != null
    val latestKey = rememberUpdatedState(exactSelectionKey)
    val headerActive = remember { mutableStateOf(true) }
    DisposableEffect(Unit) {
        headerActive.value = true
        onDispose { headerActive.value = false }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 2.dp, bottom = 3.dp)
    ) {
        Text(
            text = "${selectedItems.size}/${context.resources.getQuantityString(R.plurals.n_selected, totalItemCount, totalItemCount)}",
            modifier = Modifier
                .padding(start = 8.dp)
                .weight(1f, false)
        )

        // option menu
        IconButton(
            enabled = !exact || selectedItems.isNotEmpty(),
            onClick = {
                if (exact && (selectedItems.isEmpty() || latestKey.value != exactSelectionKey)) return@IconButton
                menuState.show {
                    if (exact && (!headerActive.value || latestKey.value != exactSelectionKey)) {
                        // Do not retain actionable content (or pending dialogs) for an obsolete selection.
                        LaunchedEffect(Unit) { menuState.dismiss() }
                    } else {
                        SelectionMediaMetadataMenu(
                            navController = navController,
                            selection = selectedItems,
                            onDismiss = menuState::dismiss,
                            clearAction = onDeselectAll,
                            onRemoveFromHistory = onRemoveFromHistory,
                            offlineQueueGate = offlineQueueGate
                        )
                    }
                }
            }
        ) {
            Icon(
                Icons.Rounded.MoreVert,
                contentDescription = if (exact) stringResource(R.string.options) else null,
                tint = LocalContentColor.current
            )
        }

        // select/deselect all
        val canSelectMore = selectedItems.size < totalItemCount

        IconButton(
            enabled = !exact || totalItemCount > 0,
            onClick = if (canSelectMore) onSelectAll else onDeselectAll
        ) {
            Icon(
                imageVector = if (canSelectMore) Icons.Rounded.SelectAll else Icons.Rounded.Deselect,
                contentDescription = if (exact) stringResource(
                    if (canSelectMore) R.string.select_all_visible else R.string.clear_selection
                ) else null,
                tint = LocalContentColor.current
            )
        }

        // close selection mode
        IconButton(
            onClick = onDismiss,
        ) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = if (exact) stringResource(R.string.close_selection) else null
            )
        }
    }
}
