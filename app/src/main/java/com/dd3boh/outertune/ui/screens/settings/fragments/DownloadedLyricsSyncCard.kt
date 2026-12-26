package com.dd3boh.outertune.ui.screens.settings.fragments

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.R
import com.dd3boh.outertune.lyrics.LyricsSyncOutcome
import com.dd3boh.outertune.lyrics.LyricsSyncPhase
import com.dd3boh.outertune.lyrics.LyricsSyncProgress
import com.dd3boh.outertune.ui.component.PreferenceEntry

@Composable
fun DownloadedLyricsSyncCard(progress: LyricsSyncProgress, onStart: () -> Unit, onCancel: () -> Unit) {
    val running = progress.phase == LyricsSyncPhase.DISCOVERING || progress.phase == LyricsSyncPhase.RUNNING
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        PreferenceEntry(
            title = { Text(stringResource(R.string.lyrics_sync_downloads)) },
            description = stringResource(R.string.lyrics_sync_downloads_description),
            icon = { Icon(Icons.Rounded.Sync, contentDescription = null) },
            isEnabled = !running,
            onClick = onStart,
        )
        if (progress.phase != LyricsSyncPhase.IDLE) {
            val status = when (progress.phase) {
                LyricsSyncPhase.DISCOVERING -> stringResource(R.string.lyrics_sync_discovering)
                LyricsSyncPhase.RUNNING -> stringResource(R.string.lyrics_sync_running, progress.processed, progress.total)
                LyricsSyncPhase.COMPLETED -> stringResource(R.string.lyrics_sync_completed, progress.processed, progress.total)
                LyricsSyncPhase.PARTIAL -> stringResource(R.string.lyrics_sync_partial, progress.processed, progress.total)
                LyricsSyncPhase.CANCELLED -> stringResource(R.string.lyrics_sync_cancelled, progress.processed, progress.total)
                LyricsSyncPhase.FAILED -> stringResource(R.string.lyrics_sync_discovery_failed)
                LyricsSyncPhase.IDLE -> ""
            }
            Text(status, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite })
            if (progress.externalDiscoveryIncomplete && (running || progress.phase == LyricsSyncPhase.CANCELLED)) {
                Text(stringResource(R.string.dl_rescan_partial), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            progress.unconfirmedTitle?.let { title ->
                Text(stringResource(R.string.lyrics_sync_result_unconfirmed, title),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (running) {
                if (progress.phase == LyricsSyncPhase.RUNNING && progress.total > 0) {
                    LinearProgressIndicator(progress = { progress.processed.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                }
                progress.currentTitle?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
            if (progress.total > 0) {
                Text(stringResource(R.string.lyrics_sync_counts,
                    progress.counts[LyricsSyncOutcome.UPDATED] ?: 0,
                    progress.counts[LyricsSyncOutcome.UNCHANGED] ?: 0,
                    progress.counts[LyricsSyncOutcome.PRESERVED] ?: 0,
                    progress.counts[LyricsSyncOutcome.UNAVAILABLE] ?: 0,
                    progress.counts[LyricsSyncOutcome.SKIPPED] ?: 0,
                    progress.counts[LyricsSyncOutcome.FAILED] ?: 0),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            if (running) {
                TextButton(onClick = onCancel, modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        }
    }
}
