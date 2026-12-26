package com.dd3boh.outertune

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavController
import com.dd3boh.outertune.constants.AUTO_SCAN_COOLDOWN
import com.dd3boh.outertune.constants.AutomaticScannerKey
import com.dd3boh.outertune.constants.ExcludedScanPathsKey
import com.dd3boh.outertune.constants.LastLocalScanKey
import com.dd3boh.outertune.constants.LastVersionKey
import com.dd3boh.outertune.constants.LocalLibraryEnableKey
import com.dd3boh.outertune.constants.OOBE_VERSION
import com.dd3boh.outertune.constants.OobeStatusKey
import com.dd3boh.outertune.constants.SCANNER_OWNER_LM
import com.dd3boh.outertune.constants.ScanPathsKey
import com.dd3boh.outertune.constants.ScannerImpl
import com.dd3boh.outertune.constants.ScannerImplKey
import com.dd3boh.outertune.constants.ScannerMatchCriteria
import com.dd3boh.outertune.constants.ScannerSensitivityKey
import com.dd3boh.outertune.constants.ScannerStrictExtKey
import com.dd3boh.outertune.constants.ScannerStrictFilePathsKey
import com.dd3boh.outertune.constants.UpdateAvailableKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.DownloadUtil
import com.dd3boh.outertune.playback.ExactLinkQueueFailure
import com.dd3boh.outertune.playback.PlayerConnection
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.ui.utils.MEDIA_PERMISSION_LEVEL
import com.dd3boh.outertune.ui.utils.clearDtCache
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.enumPreference
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.scanners.LocalMediaScanner
import com.dd3boh.outertune.utils.scanners.LocalMediaScanner.Companion.destroyScanner
import com.dd3boh.outertune.utils.scanners.LocalMediaScanner.Companion.scannerState
import com.dd3boh.outertune.utils.scanners.ScannerAbortException
import com.dd3boh.outertune.utils.scanners.StartupLocalScanDecision
import com.dd3boh.outertune.utils.scanners.startupLocalScanDecision
import com.dd3boh.outertune.utils.scanners.uriListFromString
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.response.ExactMusicLinkMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.ConnectException

internal fun updatedStartupLastLocalScan(
    previousTimestamp: Long,
    scanTimestamp: Long,
    localLibraryEnabled: Boolean,
    localScanSucceeded: Boolean,
): Long = if (!localLibraryEnabled || localScanSucceeded) scanTimestamp else previousTimestamp

private val musicLinkHosts = setOf("music.youtube.com", "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be")
private val musicLinkId = Regex("[A-Za-z0-9_-]{11}")

internal fun isMusicLink(uri: Uri): Boolean =
    uri.scheme in setOf("https", "http") && uri.host?.lowercase() in musicLinkHosts

internal suspend fun resolveExactMusicLink(
    videoId: String,
    budgetMillis: Long = 12_000,
    fetch: suspend () -> Result<ExactMusicLinkMetadata>,
): Result<ExactMusicLinkMetadata> {
    if (!musicLinkId.matches(videoId)) return Result.success(ExactMusicLinkMetadata.InvalidLink)
    return withTimeoutOrNull(budgetMillis) {
        fetch().also { currentCoroutineContext().ensureActive() }.map { response ->
            // Treat a disagreement at the app boundary as incomplete, rather than playing a substitute.
            if (response is ExactMusicLinkMetadata.Found && response.song.id != videoId) {
                ExactMusicLinkMetadata.Incomplete
            } else {
                response
            }
        }
    } ?: Result.failure(SocketTimeoutException("Music link metadata timed out"))
}

internal suspend fun deliverCurrentMusicLink(
    videoId: String,
    isCurrent: () -> Boolean,
    fetch: suspend () -> Result<ExactMusicLinkMetadata>,
    deliver: suspend (Result<ExactMusicLinkMetadata>) -> Unit,
) {
    if (!isCurrent()) return
    val result = resolveExactMusicLink(videoId, fetch = fetch)
    currentCoroutineContext().ensureActive()
    if (isCurrent()) deliver(result)
}

private fun musicLinkStatus(result: ExactMusicLinkMetadata): String = when (result) {
    is ExactMusicLinkMetadata.Found -> "exact_metadata"
    ExactMusicLinkMetadata.NotFound -> "exact_not_found"
    ExactMusicLinkMetadata.Unavailable -> "catalog_unavailable"
    ExactMusicLinkMetadata.Incomplete -> "incomplete_metadata"
    ExactMusicLinkMetadata.InvalidLink -> "invalid_link"
}

/** Directly navigate to a known YouTube page. */
internal fun youtubeNavigator(
    context: Context,
    navController: NavController,
    coroutineScope: CoroutineScope,
    playerConnection: PlayerConnection?,
    snackbarHostState: SnackbarHostState,
    uri: Uri,
    exactMusicLinkNotice: ExactMusicLinkNoticeState? = null,
    isCurrent: () -> Boolean = { true },
): Boolean {
    if (!isMusicLink(uri) || !isCurrent()) return false
    // Any newly admitted ordinary link retires a prior Preview result.
    exactMusicLinkNotice?.dismiss()
    when (val path = uri.pathSegments.firstOrNull()) {
        "playlist" -> uri.getQueryParameter("list")?.let { playlistId ->
            if (playlistId.startsWith("OLAK5uy_")) {
                coroutineScope.launch {
                    YouTube.albumSongs(playlistId).onSuccess { songs ->
                        if (!isCurrent()) return@onSuccess
                        songs.firstOrNull()?.album?.id?.let { browseId ->
                            navController.navigate("album/$browseId")
                        }
                    }.onFailure {
                        reportException(it)
                    }
                }
            } else {
                navController.navigate("online_playlist/$playlistId")
            }
        }

        "channel", "c" -> uri.lastPathSegment?.let { artistId ->
            navController.navigate("artist/$artistId")
        }

        else -> when {
            path == "watch" -> uri.getQueryParameter("v")
            uri.host == "youtu.be" -> path
            else -> return false
        }?.let { videoId ->
            val playlistId = uri.getQueryParameter("list")
            val requestCurrent = playerConnection?.beginExactMusicLink()
            val linkIsCurrent = { isCurrent() && requestCurrent?.invoke() != false }
            val publishNotice = exactMusicLinkNotice?.begin()

            suspend fun showExactLinkFailure(
                failure: ExactMusicLinkNotice,
                withDismissAction: Boolean = false,
            ) {
                if (publishNotice != null) {
                    if (linkIsCurrent()) publishNotice(failure)
                } else {
                    // Stable keeps its existing finite, shared notice behavior.
                    snackbarHostState.showSnackbar(
                        message = context.getString(failure.stableMessage),
                        withDismissAction = withDismissAction,
                        duration = SnackbarDuration.Long,
                    )
                }
            }

            val work = coroutineScope.launch(start = CoroutineStart.LAZY) {
                deliverCurrentMusicLink(
                    videoId = videoId,
                    isCurrent = linkIsCurrent,
                    fetch = { withContext(Dispatchers.IO) { YouTube.exactMusicLinkMetadata(videoId, playlistId) } },
                ) { resolved ->
                    resolved.onSuccess { result ->
                        // Only categorical metadata decisions, not URLs, IDs, display strings or remote bodies.
                        Log.i("MusicLink", "metadata_result=${musicLinkStatus(result)}")
                        val message = when (result) {
                            is ExactMusicLinkMetadata.Found -> if (playerConnection == null) {
                                ExactMusicLinkNotice.PLAYER_NOT_READY
                            } else {
                                playerConnection.playExactLinkedTrack(result.song.toMediaMetadata(), linkIsCurrent) { failure ->
                                    val reason = when (failure) {
                                        ExactLinkQueueFailure.CAPACITY -> ExactMusicLinkNotice.QUEUE_FULL
                                        ExactLinkQueueFailure.NOT_READY -> ExactMusicLinkNotice.PLAYER_NOT_READY
                                    }
                                    if (linkIsCurrent()) coroutineScope.launch {
                                        if (linkIsCurrent()) showExactLinkFailure(reason)
                                    }
                                }
                                null
                            }
                            ExactMusicLinkMetadata.NotFound -> ExactMusicLinkNotice.NOT_FOUND
                            ExactMusicLinkMetadata.Unavailable -> ExactMusicLinkNotice.CATALOG_UNAVAILABLE
                            ExactMusicLinkMetadata.Incomplete -> ExactMusicLinkNotice.INCOMPLETE
                            ExactMusicLinkMetadata.InvalidLink -> ExactMusicLinkNotice.INVALID
                        }
                        if (message != null) showExactLinkFailure(message, withDismissAction = true)
                    }.onFailure {
                        if (it is CancellationException) throw it
                        val (message, phase) = when (it) {
                            is SocketTimeoutException -> ExactMusicLinkNotice.TIMEOUT to "timeout"
                            is UnknownHostException, is ConnectException -> ExactMusicLinkNotice.CONNECTION to "connection"
                            else -> ExactMusicLinkNotice.REQUEST_FAILED to "request_failed"
                        }
                        Log.w("MusicLink", "metadata_result=$phase")
                        showExactLinkFailure(message)
                    }
                }
            }
            playerConnection?.trackExactMusicLink(work, linkIsCurrent)
            work.start()
        }
    }

    return true
}

suspend fun scanInit(
    context: Context,
    database: MusicDatabase,
    downloadUtil: DownloadUtil,
    coroutineScope: CoroutineScope,
    playerConnection: PlayerConnection?,
    snackbarHostState: SnackbarHostState
) {
    val MAIN_TAG = "MainOtActivity"
    val oobeStatus = context.dataStore.get(OobeStatusKey, defaultValue = 0)
    val localLibEnable = context.dataStore.get(LocalLibraryEnableKey, defaultValue = true)
    val ds = context.dataStore.data.first()[ScannerSensitivityKey]
//        .map { it[SkipSilenceKey] ?: false }
    // auto scanner
    val scannerSensitivity by enumPreference(
        context = context,
        key = ScannerSensitivityKey,
        defaultValue = ScannerMatchCriteria.LEVEL_2
    )
    val scannerImpl by enumPreference(
        context = context,
        key = ScannerImplKey,
        defaultValue = ScannerImpl.TAGLIB
    )
    val scanPaths = context.dataStore.get(ScanPathsKey, defaultValue = "")
    val excludedScanPaths = context.dataStore.get(ExcludedScanPathsKey, defaultValue = "")
    val strictExtensions = context.dataStore.get(ScannerStrictExtKey, defaultValue = false)
    val strictFilePaths = context.dataStore.get(ScannerStrictFilePathsKey, defaultValue = false)
    val autoScan = context.dataStore.get(AutomaticScannerKey, defaultValue = true)
    val lastLocalScan = context.dataStore.get(LastLocalScanKey, 0L)

    // updater
    val updateAvailable = context.dataStore.get(
        UpdateAvailableKey,
        defaultValue = false
    )
    val lastVer = context.dataStore.get(LastVersionKey, defaultValue = "0.0.0")

    if (!autoScan || oobeStatus < OOBE_VERSION) {
        Log.i(MAIN_TAG, "Automatic scan is disabled, and/or user has not passed OOBE")
        return
    }
    val timeNow = LocalDateTime.now().toInstant(ZoneOffset.UTC).toEpochMilli()
    if (lastLocalScan + AUTO_SCAN_COOLDOWN > timeNow) {
        Log.i(MAIN_TAG, "Aborting automatic scan. Not enough time has passed since the last scan")
        downloadUtil.resumeDownloadsOnStart()
        return
    }
    Log.i(MAIN_TAG, "Starting local media and downloads auto scan")
    coroutineScope.launch {
        snackbarHostState.showSnackbar(
            message = context.getString(R.string.scanner_auto_start),
            withDismissAction = true,
            duration = SnackbarDuration.Short
        )
    }


    // scan download folders
    downloadUtil.scanDownloads()
    downloadUtil.resumeDownloadsOnStart()
    if (!localLibEnable) {
        context.dataStore.edit { settings ->
            settings[LastLocalScanKey] = updatedStartupLastLocalScan(
                previousTimestamp = lastLocalScan,
                scanTimestamp = timeNow,
                localLibraryEnabled = localLibEnable,
                localScanSucceeded = false,
            )
        }
        playerConnection?.service?.initQueue()
        Log.i(MAIN_TAG, "Downloads scan completed. Local media is disabled.")
    }


    // Decide the local lane before requesting access, interrupting playback or acquiring a scanner.
    val localDecision = startupLocalScanDecision(
        localLibraryEnabled = localLibEnable,
        usesMediaStore = scannerImpl == ScannerImpl.MEDIASTORE,
        configuredScanPaths = scanPaths,
        scannerIdle = { scannerState.value <= 0 },
        hasMediaPermission = { context.checkSelfPermission(MEDIA_PERMISSION_LEVEL) == PackageManager.PERMISSION_GRANTED },
    )
    when (localDecision) {
        StartupLocalScanDecision.DISABLED -> Unit
        StartupLocalScanDecision.NO_TAGLIB_ROOTS -> Log.i(MAIN_TAG, "Local automatic scan skipped: no TagLib folder selected")
        StartupLocalScanDecision.BUSY -> Log.w(MAIN_TAG, "Cannot perform local media scan, scanner is in use")
        StartupLocalScanDecision.NEEDS_PERMISSION -> {
            (context as MainActivity).permissionLauncher.launch(MEDIA_PERMISSION_LEVEL)
            Log.w(MAIN_TAG, "Not enough permission to perform local media scan")
        }
        StartupLocalScanDecision.READY -> {
            // equivalent to (quick scan)
            var localScanSucceeded = false
            var scannerAcquired = false
            try {
                withContext(Dispatchers.Main) {
                    playerConnection?.player?.pause()
                }
                val scanner = LocalMediaScanner.getScanner(
                    context, scannerImpl, SCANNER_OWNER_LM
                )
                scannerAcquired = true
                if (scannerImpl == ScannerImpl.MEDIASTORE) {
                    scanner.fullMediaStoreSync(
                        database = database,
                        scanPaths = uriListFromString(scanPaths),
                        excludedScanPaths = uriListFromString(excludedScanPaths),
                        matchCriteria = scannerSensitivity,
                        strictFileNames = strictExtensions,
                        strictFilePaths = strictFilePaths,
                        refreshExisting = false,
                    )
                } else {
                    val uris = scanner.scanLocal(scanPaths, excludedScanPaths)
                    scanner.quickSync(database, uris, scannerSensitivity, strictExtensions, strictFilePaths)
                }
                localScanSucceeded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: ScannerAbortException) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        message = "${context.getString(R.string.scanner_scan_fail)}: ${e.message}",
                        withDismissAction = true,
                        duration = SnackbarDuration.Short
                    )
                }
            } catch (e: Exception) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        message = "${context.getString(R.string.scanner_scan_fail)}: ${e.message}",
                        withDismissAction = true,
                        duration = SnackbarDuration.Short
                    )
                }
                reportException(e)
            } finally {
                clearDtCache()
                if (scannerAcquired) destroyScanner(SCANNER_OWNER_LM)
            }

            val updatedTimestamp = updatedStartupLastLocalScan(
                previousTimestamp = lastLocalScan,
                scanTimestamp = timeNow,
                localLibraryEnabled = localLibEnable,
                localScanSucceeded = localScanSucceeded,
            )
            if (updatedTimestamp != lastLocalScan) {
                context.dataStore.edit { settings ->
                    settings[LastLocalScanKey] = updatedTimestamp
                }
            }
            if (localScanSucceeded) {
                // post scan actions
                playerConnection?.service?.initQueue()
                Log.i(MAIN_TAG, "Local media and downloads scan completed")
            } else {
                Log.w(MAIN_TAG, "Local media scan aborted; preserving the previous scan state")
            }
        }
    }

    Log.i(MAIN_TAG, "Local media and downloads auto scan complete")
    coroutineScope.launch {
        snackbarHostState.showSnackbar(
            message = context.getString(R.string.scanner_auto_end),
            withDismissAction = true,
            duration = SnackbarDuration.Short
        )
    }

}
