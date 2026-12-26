package com.dd3boh.outertune.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.R
import com.dd3boh.outertune.playback.DownloadCacheWitness
import com.dd3boh.outertune.playback.DownloadExternalAvailability
import com.dd3boh.outertune.playback.DownloadManagementAction
import com.dd3boh.outertune.playback.DownloadManagementItem
import com.dd3boh.outertune.playback.DownloadManagementStatus
import com.dd3boh.outertune.playback.DownloadManagementSort
import com.dd3boh.outertune.playback.DownloadStorageEvidence
import com.dd3boh.outertune.playback.sortDownloadManagementRows
import com.dd3boh.outertune.utils.makeTimeString
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.dd3boh.outertune.playback.action
import com.dd3boh.outertune.playback.playlistDownloadCounts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DownloadManagementScreen(
    onBack: () -> Unit,
    playlistEntries: List<String>? = null,
    playlistTitle: String? = null,
) {
    val util = LocalDownloadUtil.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by util.downloadManagementChanges.collectAsState()
    val registry by util.downloads.collectAsState()
    var sort by rememberSaveable { mutableStateOf(DownloadManagementSort.STATUS_TITLE) }
    val playlistIds = remember(playlistEntries) { playlistEntries?.toSet() }
    var rows by remember(playlistIds) { mutableStateOf<List<DownloadManagementItem>>(emptyList()) }
    var loaded by remember(playlistIds) { mutableStateOf(false) }
    var readFailed by remember(playlistIds) { mutableStateOf(false) }
    var dispatchFailed by remember(playlistIds) { mutableStateOf(false) }
    var dispatching by remember(playlistIds) { mutableStateOf(false) }
    var reread by remember(playlistIds) { mutableStateOf(0) }
    var readyOnly by rememberSaveable { mutableStateOf(false) }
    var cacheCheckOpen by remember(playlistIds) { mutableStateOf(false) }
    var cacheCheckResult by remember(playlistIds) { mutableStateOf<DownloadCacheWitness?>(null) }
    var cacheCheckJob by remember { mutableStateOf<Job?>(null) }

    fun closeCacheCheck() {
        cacheCheckJob?.cancel()
        cacheCheckJob = null
        cacheCheckOpen = false
        cacheCheckResult = null
    }

    DisposableEffect(lifecycle, playlistIds) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) closeCacheCheck()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            cacheCheckJob?.cancel()
        }
    }

    if (cacheCheckOpen) {
        val result = cacheCheckResult
        AlertDialog(
            onDismissRequest = ::closeCacheCheck,
            title = { Text(stringResource(R.string.download_cache_check)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (result) {
                        null -> {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.download_cache_checking))
                        }
                        is DownloadCacheWitness.Coverage -> {
                            Text(stringResource(
                                if (result.complete) R.string.download_cache_complete else R.string.download_cache_partial,
                            ))
                            Text(stringResource(
                                R.string.download_cache_witness,
                                result.bytes, result.total, result.rangeCount, result.digest,
                            ))
                        }
                        DownloadCacheWitness.Unverified.UNKNOWN ->
                            Text(stringResource(R.string.download_cache_unknown))
                        DownloadCacheWitness.Unverified.UNSTABLE ->
                            Text(stringResource(R.string.download_cache_unstable))
                        DownloadCacheWitness.Unverified.LIMIT ->
                            Text(stringResource(R.string.download_cache_limit))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = ::closeCacheCheck) {
                    Text(stringResource(if (result == null) android.R.string.cancel else android.R.string.ok))
                }
            },
        )
    }

    LaunchedEffect(util, lifecycle, revision, registry, playlistIds, reread) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                rows = util.downloadManagementItems(playlistIds)
                loaded = true
                readFailed = false
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                rows = emptyList()
                loaded = true
                readFailed = true
            }
        }
    }

    val hasActive = rows.any { it.status == DownloadManagementStatus.ACTIVE }
    var activeBytes by remember(playlistIds) { mutableStateOf<Map<String, Pair<Long, Long?>>>(emptyMap()) }
    LaunchedEffect(util, lifecycle, hasActive, playlistIds) {
        if (!hasActive) {
            activeBytes = emptyMap()
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                activeBytes = util.downloadManagementActiveBytes()
                delay(1_000)
            }
        }
    }

    fun issue(action: DownloadManagementAction, targets: List<DownloadManagementItem>) {
        if (dispatching || targets.isEmpty()) return
        dispatching = true
        dispatchFailed = false
        scope.launch {
            try {
                dispatchFailed = !util.manageDownloads(action, targets)
            } finally {
                dispatching = false
                reread++
            }
        }
    }

    val shown = sortDownloadManagementRows(if (readyOnly) rows.filter { it.status == DownloadManagementStatus.READY } else rows, sort)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(playlistTitle ?: stringResource(R.string.download_management_title)) },
                navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        // The global mini-player and navigation cover the Scaffold's lower edge.
        // Leave extra scroll space so the last Preview witness button remains reachable.
        val extraBottom = if (BuildConfig.FLAVOR.startsWith("preview")) {
            val covered = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom)
                .asPaddingValues().calculateBottomPadding()
            maxOf(covered - padding.calculateBottomPadding(), 0.dp)
        } else 0.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = extraBottom),
        ) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    playlistEntries?.let {
                        val (complete, total) = playlistDownloadCounts(it, rows)
                        if (loaded && !readFailed) Text(stringResource(R.string.download_management_count, complete, total))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !readyOnly,
                            onClick = { readyOnly = false },
                            label = { Text(stringResource(R.string.filter_all)) },
                        )
                        FilterChip(
                            selected = readyOnly,
                            onClick = { readyOnly = true },
                            label = { Text(stringResource(R.string.filter_downloaded)) },
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadManagementSort.entries.forEach { option ->
                            val name = when (option) {
                                DownloadManagementSort.STATUS_TITLE -> R.string.download_sort_status
                                DownloadManagementSort.TITLE -> R.string.download_sort_title
                                DownloadManagementSort.DOWNLOADED_DATE -> R.string.download_sort_downloaded
                                DownloadManagementSort.RECENT_UPDATE -> R.string.download_sort_recent
                                DownloadManagementSort.DURATION -> R.string.download_sort_duration
                            }
                            FilterChip(selected = sort == option, onClick = { sort = option }, label = { Text(stringResource(name)) })
                        }
                    }
                    Text(stringResource(R.string.download_cache_distinction), style = MaterialTheme.typography.bodySmall)
                    if (!readyOnly && !readFailed) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val actions = listOf(
                                DownloadManagementAction.PAUSE to R.string.download_management_pause_all,
                                DownloadManagementAction.RESUME to R.string.download_management_resume_all,
                                DownloadManagementAction.RETRY to R.string.download_management_retry_failed,
                            )
                            actions.forEach { (action, label) ->
                                val targets = rows.filter { it.action() == action }
                                TextButton(enabled = targets.isNotEmpty() && !dispatching, onClick = { issue(action, targets) }) {
                                    Text(stringResource(label))
                                }
                            }
                        }
                    }
                    if (dispatchFailed || readFailed) {
                        Text(stringResource(R.string.error_unknown), color = MaterialTheme.colorScheme.error)
                        if (readFailed) TextButton(onClick = { reread++ }) { Text(stringResource(R.string.retry)) }
                    } else if (!loaded || dispatching) {
                        CircularProgressIndicator()
                    } else if (shown.isEmpty()) {
                        Text(stringResource(R.string.download_management_empty))
                    }
                }
            }
            items(shown, key = { it.id }) { row ->
                val live = if (row.status == DownloadManagementStatus.ACTIVE) activeBytes[row.id] else null
                val bytes = live?.first ?: row.bytes
                val total = live?.second ?: row.totalBytes
                val status = when (row.status) {
                    DownloadManagementStatus.QUEUED -> R.string.download_management_queued
                    DownloadManagementStatus.ACTIVE -> R.string.downloading
                    DownloadManagementStatus.PAUSED -> R.string.download_management_paused
                    DownloadManagementStatus.FAILED -> R.string.download_management_failed
                    DownloadManagementStatus.READY -> R.string.track_downloaded
                    DownloadManagementStatus.STOPPED -> R.string.download_management_stopped
                    DownloadManagementStatus.UNAVAILABLE -> R.string.download_management_unavailable
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(status), style = MaterialTheme.typography.bodyMedium)
                            if (row.status == DownloadManagementStatus.FAILED) row.terminalFailure?.let { failure ->
                                Text(stringResource(failure.message), style = MaterialTheme.typography.bodySmall)
                            }
                            if (row.external == DownloadExternalAvailability.UNKNOWN &&
                                row.status != DownloadManagementStatus.READY && row.status != DownloadManagementStatus.UNAVAILABLE
                            ) {
                                Text(
                                    stringResource(R.string.storage) + ": " +
                                        stringResource(R.string.download_management_unavailable),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        row.action()?.let { action ->
                            val label = when (action) {
                                DownloadManagementAction.PAUSE -> R.string.download_management_pause
                                DownloadManagementAction.RESUME -> R.string.download_management_resume
                                DownloadManagementAction.RETRY -> R.string.retry
                                DownloadManagementAction.FINISH -> R.string.download_management_finish
                            }
                            TextButton(enabled = !dispatching, onClick = { issue(action, listOf(row)) }) {
                                Text(stringResource(label))
                            }
                        }
                    }
                    row.cacheSelection?.let { selection ->
                        TextButton(
                            enabled = !cacheCheckOpen,
                            onClick = {
                                if (!cacheCheckOpen && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                                    cacheCheckOpen = true
                                    cacheCheckResult = null
                                    cacheCheckJob = scope.launch {
                                        cacheCheckResult = util.inspectDownloadCache(row.id, selection)
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(R.string.download_cache_check))
                        }
                    }
                    val storageLabel = when (row.storageEvidence) {
                        DownloadStorageEvidence.VERIFIED_FILE -> R.string.download_storage_file
                        DownloadStorageEvidence.COMPLETE_DOWNLOAD_CACHE -> R.string.download_storage_complete_cache
                        DownloadStorageEvidence.INDEXED_TRANSFER -> R.string.download_storage_indexed_partial
                        DownloadStorageEvidence.UNKNOWN -> R.string.download_storage_unknown
                    }
                    Text(stringResource(storageLabel), style = MaterialTheme.typography.bodySmall)
                    val dateFormat = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT) }
                    when (sort) {
                        DownloadManagementSort.DOWNLOADED_DATE -> Text(row.downloadedAt?.format(dateFormat) ?: stringResource(R.string.download_value_unknown))
                        DownloadManagementSort.RECENT_UPDATE -> Text(row.recentUpdateAt?.format(dateFormat) ?: stringResource(R.string.download_value_unknown))
                        DownloadManagementSort.DURATION -> Text(row.durationSeconds?.let { makeTimeString(it.toLong() * 1000L) } ?: stringResource(R.string.download_value_unknown))
                        else -> Unit
                    }
                    if (bytes != null && (bytes > 0 || total != null)) {
                        val done = Formatter.formatShortFileSize(context, bytes)
                        Text(if (total == null) done else "$done / ${Formatter.formatShortFileSize(context, total)}")
                    }
                    if (row.status == DownloadManagementStatus.ACTIVE && total != null && bytes != null) {
                        LinearProgressIndicator(
                            progress = { (bytes.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
