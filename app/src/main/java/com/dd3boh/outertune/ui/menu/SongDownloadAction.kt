package com.dd3boh.outertune.ui.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.offline.Download
import com.dd3boh.outertune.LocalDownloadUtil
import kotlinx.coroutines.CancellationException
import java.time.LocalDateTime

enum class SongDownloadAction { CHECKING, DOWNLOADED, ACTIVE, DOWNLOAD }

internal suspend fun resolveSongDownloadAction(
    state: Int?,
    isAvailable: suspend () -> Boolean,
): SongDownloadAction {
    if (state in listOf(Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING)) {
        return SongDownloadAction.ACTIVE
    }
    return try {
        if (isAvailable()) SongDownloadAction.DOWNLOADED else SongDownloadAction.DOWNLOAD
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        SongDownloadAction.DOWNLOAD
    }
}

@Composable
internal fun rememberSongDownloadAction(
    mediaId: String,
    downloadDate: LocalDateTime?,
    isLocal: Boolean = false,
): State<SongDownloadAction> {
    val downloadUtil = LocalDownloadUtil.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumeGeneration by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeGeneration++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return key(mediaId, downloadDate, isLocal, resumeGeneration) {
        produceState(SongDownloadAction.CHECKING, downloadUtil) {
            value = if (isLocal) SongDownloadAction.DOWNLOAD else try {
                // Room's date only invalidates the effect; it is not proof of an active
                // transfer or a completed file. A stale active marker must not hide Download.
                resolveSongDownloadAction(downloadUtil.currentDownloadIndexState(mediaId)) {
                    downloadUtil.isDownloadAvailable(mediaId, refreshExternalIndex = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: java.io.IOException) {
                SongDownloadAction.DOWNLOAD
            }
        }
    }
}
