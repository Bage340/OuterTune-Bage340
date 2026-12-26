package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.lyrics.DownloadedLyricsSync
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.lyrics.LyricsSyncController
import com.dd3boh.outertune.playback.DownloadUtil
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import javax.inject.Inject

@HiltViewModel
class LyricsSyncViewModel @Inject constructor(downloadUtil: DownloadUtil, lyricsHelper: LyricsHelper) : ViewModel() {
    private val controller = LyricsSyncController(
        CoroutineScope(viewModelScope.coroutineContext + Dispatchers.IO),
        DownloadedLyricsSync(downloadUtil::downloadedLyricsCandidates,
            downloadUtil::prepareDownloadedLyricsCandidate, lyricsHelper::synchronizeDownloadedLyrics),
    )
    val progress = controller.progress

    fun start() { controller.start() }

    fun cancel() { controller.cancel() }

    fun onScreenDisposed(changingConfiguration: Boolean) { controller.onScreenDisposed(changingConfiguration) }
}
