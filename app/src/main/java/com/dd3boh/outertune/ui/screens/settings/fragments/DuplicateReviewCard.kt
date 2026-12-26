package com.dd3boh.outertune.ui.screens.settings.fragments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dd3boh.outertune.R
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.utils.DuplicateReviewPhase
import com.dd3boh.outertune.utils.DuplicateReviewPresentation
import com.dd3boh.outertune.utils.DuplicateReviewReason
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.viewmodels.DuplicateReviewViewModel

@Composable
internal fun DuplicateReviewCard(viewModel: DuplicateReviewViewModel) {
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val running = progress.phase == DuplicateReviewPhase.DISCOVERING || progress.phase == DuplicateReviewPhase.REVIEWING

    LaunchedEffect(progress.failure) { progress.failure?.let(::reportException) }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        PreferenceEntry(
            title = { Text(stringResource(R.string.duplicate_review_title)) },
            description = stringResource(R.string.duplicate_review_description),
            icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            isEnabled = !running,
            onClick = viewModel::start,
        )
        if (progress.phase != DuplicateReviewPhase.IDLE) {
            val status = when (progress.phase) {
                DuplicateReviewPhase.DISCOVERING -> R.string.duplicate_review_discovering
                DuplicateReviewPhase.REVIEWING -> R.string.duplicate_review_running
                DuplicateReviewPhase.COMPLETED -> R.string.duplicate_review_completed
                DuplicateReviewPhase.CANCELLED -> if (progress.accepted != null) R.string.duplicate_review_cancelled
                    else R.string.duplicate_review_cancelled_no_result
                DuplicateReviewPhase.FAILED -> R.string.duplicate_review_failed
                DuplicateReviewPhase.IDLE -> R.string.duplicate_review_title
            }
            Text(stringResource(status), modifier = Modifier.padding(16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (running) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            TextButton(onClick = viewModel::cancel, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(android.R.string.cancel))
            }
        }
        if (progress.accepted != null) {
            TextButton(onClick = viewModel::openResults, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.duplicate_review_last_result))
            }
        }
    }
    if (progress.resultsOpen) {
        progress.accepted?.let { presentation ->
            DuplicateReviewResults(
                presentation = presentation,
                expandedGroupId = progress.expandedGroupId,
                onToggleGroup = { viewModel.toggleGroup(presentation, it) },
                onDismiss = viewModel::dismissResults,
            )
        }
    }
}

@Composable
private fun DuplicateReviewResults(
    presentation: DuplicateReviewPresentation,
    expandedGroupId: String?,
    onToggleGroup: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val result = presentation.result
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.duplicate_review_title)) },
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                item(key = "summary") {
                    Text(stringResource(R.string.duplicate_review_summary, result.reviewedTrackCount,
                        result.metadataUnreviewableTrackCount, result.groups.size + result.omittedGroupCount))
                }
                item(key = "read-only") {
                    Text(stringResource(R.string.duplicate_review_description), modifier = Modifier.padding(vertical = 8.dp))
                }
                if (result.omittedGroupCount > 0) {
                    item(key = "bounded") {
                        Text(stringResource(R.string.duplicate_review_group_limit, result.groups.size,
                            result.groups.size + result.omittedGroupCount))
                    }
                }
                if (result.groups.isEmpty()) {
                    item(key = "empty") { Text(stringResource(R.string.duplicate_review_empty)) }
                }
                result.groups.forEach { group ->
                    val open = expandedGroupId == group.id
                    item(key = "group:${group.id}") {
                        val expansion = stringResource(if (open) R.string.duplicate_review_expanded else R.string.duplicate_review_collapsed)
                        val first = presentation.tracksById[group.songIds.first()]
                        Column(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { onToggleGroup(group.id) }
                            .semantics { stateDescription = expansion }.padding(vertical = 12.dp)) {
                            Text(first?.title?.takeIf { it.isNotBlank() } ?: group.songIds.first(),
                                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(if (group.reason == DuplicateReviewReason.STORED_LOCAL_REFERENCE)
                                R.string.duplicate_review_stored_reference else R.string.duplicate_review_metadata))
                            Text(stringResource(R.string.duplicate_review_members, group.songIds.size, group.totalMemberCount))
                            Text(if (group.minDurationSeconds != null && group.maxDurationSeconds != null)
                                stringResource(R.string.duplicate_review_duration, group.minDurationSeconds, group.maxDurationSeconds)
                                else stringResource(R.string.duplicate_review_duration_unknown))
                        }
                    }
                    if (open) {
                        items(group.songIds, key = { "member:${group.id}:$it" }) { identity ->
                            val track = presentation.tracksById[identity]
                            Column(modifier = Modifier.padding(start = 12.dp, bottom = 12.dp)) {
                                Text(track?.title?.takeIf { it.isNotBlank() } ?: identity,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                track?.artists?.takeIf { it.isNotEmpty() }?.let { artists ->
                                    Text(artists.joinToString { it.name }, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Text(identity, style = MaterialTheme.typography.bodySmall)
                                track?.storedLocalPath?.takeIf { track.isLocal }?.let { path ->
                                    Text(path, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    item(key = "separator:${group.id}") { HorizontalDivider() }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}
