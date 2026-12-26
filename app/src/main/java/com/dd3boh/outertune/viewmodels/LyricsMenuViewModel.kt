package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.constants.LYRIC_FETCH_TIMEOUT
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.lyrics.LyricsFetchRole
import com.dd3boh.outertune.lyrics.LyricsFetchStatus
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.lyrics.LyricsResult
import com.dd3boh.outertune.lyrics.ManualLyricsSearchError
import com.dd3boh.outertune.lyrics.ManualLyricsSearchOutcome
import com.dd3boh.outertune.lyrics.classifyLyricsFailure
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.utils.reportException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@HiltViewModel
class LyricsMenuViewModel internal constructor(
    private val lyricsHelper: LyricsHelper,
    val database: MusicDatabase,
    private val searchLyrics: suspend (String, String, String, Int, (LyricsResult) -> Unit) -> ManualLyricsSearchOutcome,
    private val searchTimeoutMs: Long,
) : ViewModel() {
    @Inject constructor(lyricsHelper: LyricsHelper, database: MusicDatabase) : this(
        lyricsHelper, database,
        lyricsHelper::getAllLyrics, LYRIC_FETCH_TIMEOUT,
    )
    private var job: Job? = null
    private val searchLock = Any()
    private var searchGeneration = 0L
    private var activeSearchMediaId: String? = null
    private var refreshJob: Job? = null
    private var refreshingMediaId: String? = null
    val results = MutableStateFlow(emptyList<LyricsResult>())
    val isLoading = MutableStateFlow(false)
    val searchError = MutableStateFlow<ManualLyricsSearchError?>(null)

    fun search(mediaId: String, title: String, artist: String, duration: Int): Long = synchronized(searchLock) {
        val generation = ++searchGeneration
        activeSearchMediaId = mediaId
        job?.cancel()
        isLoading.value = true
        results.value = emptyList()
        searchError.value = null
        job = viewModelScope.launch(Dispatchers.IO) {
            var error: ManualLyricsSearchError? = null
            try {
                val outcome = withTimeoutOrNull(searchTimeoutMs) {
                    searchLyrics(mediaId, title, artist, duration) { result ->
                        synchronized(searchLock) {
                            if (generation == searchGeneration) results.update { it + result }
                        }
                    }
                }
                error = if (outcome == null) ManualLyricsSearchError.Timeout else outcome.error
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = ManualLyricsSearchError.Provider(classifyLyricsFailure(e))
                reportException(e)
            } finally {
                synchronized(searchLock) {
                    if (generation == searchGeneration) {
                        searchError.value = error
                        isLoading.value = false
                    }
                }
            }
        }
        generation
    }

    /** Only an actual result in the exact still-active manual search may be chosen. */
    internal fun acceptsSelection(generation: Long, mediaId: String, result: LyricsResult): Boolean = synchronized(searchLock) {
        generation == searchGeneration && activeSearchMediaId == mediaId && result in results.value
    }

    fun cancelSearch() = synchronized(searchLock) {
        searchGeneration++
        activeSearchMediaId = null
        job?.cancel()
        job = null
        isLoading.value = false
        searchError.value = null
    }

    fun refetchLyrics(mediaMetadata: MediaMetadata) {
        val mediaId = mediaMetadata.id
        if ((refreshingMediaId == mediaId && refreshJob?.isActive == true) ||
            lyricsHelper.fetchStates.value[mediaId]?.status == LyricsFetchStatus.LOADING
        ) return
        refreshJob?.cancel()
        refreshingMediaId = mediaId
        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(LYRIC_FETCH_TIMEOUT) {
                    // Keep the existing row until its replacement is ready so cancellation does not discard usable lyrics.
                    lyricsHelper.fetchAndStoreRemote(mediaMetadata, LyricsFetchRole.MANUAL, forceRefresh = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
            }
        }
    }
}
