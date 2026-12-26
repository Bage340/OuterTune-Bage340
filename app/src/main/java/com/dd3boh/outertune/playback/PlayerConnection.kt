/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O​u​t​er​Tu​ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.playback

import android.util.Log
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
import androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Timeline
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.uninitializedLyric
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.extensions.getCurrentQueueIndex
import com.dd3boh.outertune.extensions.getQueueWindows
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.extensions.shouldShowPauseButton
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.lyrics.LyricsDocumentSource
import com.dd3boh.outertune.lyrics.LyricsFetchStatus
import com.dd3boh.outertune.lyrics.lyricsDisplayStatus
import com.dd3boh.outertune.lyrics.lyricsFetchForDisplay
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.playback.queues.Queue
import com.dd3boh.outertune.utils.reportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.akanework.gramophone.logic.utils.LrcUtils
import org.akanework.gramophone.logic.utils.SemanticLyrics

data class LyricsDisplayState(
    val mediaId: String? = null,
    val lyrics: SemanticLyrics? = null,
    val status: LyricsFetchStatus = LyricsFetchStatus.IDLE,
    val refreshing: Boolean = false,
    val refreshFailed: Boolean = false,
    val documentSource: LyricsDocumentSource = LyricsDocumentSource.NONE,
    val storedRow: LyricsEntity? = null,
    val localDocumentRaw: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerConnection(
    binder: MediaControllerViewModel,
    val database: MusicDatabase,
) : Player.Listener {
    val TAG = PlayerConnection::class.simpleName.toString()

    val service = binder.getService()!!
    val queueBoard = service.queueBoard
    val player = service.player
    private var seekOccurrenceGeneration = 0L
    private val seekTimelineWindow = Timeline.Window()
    private val mutableSeekEvents = MutableStateFlow(currentSeekSnapshot())
    internal val seekEvents = mutableSeekEvents.asStateFlow()
    private val scope = CoroutineScope(
        binder.viewModelScope.coroutineContext + SupervisorJob(binder.viewModelScope.coroutineContext[Job])
    )
    private var attachJob: Job? = null
    private var disposed = false
    private val mutableExistingRetryRevision = MutableStateFlow(0L)
    internal val existingRetryRevision = mutableExistingRetryRevision.asStateFlow()
    private fun retireExistingRetry() { mutableExistingRetryRevision.value++ }
    private val localQueuePreflight = LocalQueuePreflight()
    private val savedLocalStartOwner = Any()
    private val localResumeRejections = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    internal val localResumeRejected = localResumeRejections.asSharedFlow()

    val playbackState = MutableStateFlow(player.playbackState)
    private val playWhenReady = MutableStateFlow(player.playWhenReady)
    val isPlaying = combine(playbackState, playWhenReady) { playbackState, playWhenReady ->
        shouldShowPauseButton(playbackState, playWhenReady)
    }.stateIn(scope, SharingStarted.Lazily, shouldShowPauseButton(player.playbackState, player.playWhenReady))
    val waitingForNetworkConnection: StateFlow<Boolean> = service.waitingForNetworkConnection.asStateFlow()
    val mediaMetadata = MutableStateFlow(player.currentMetadata)
    val currentSong = mediaMetadata.flatMapLatest {
        database.song(it?.id)
    }
    // Fetching is Service-driven. Observe both persisted lyrics and ephemeral completion/failure.
    val currentLyricsDisplay = mediaMetadata.flatMapLatest { mediaMetadata ->
        if (mediaMetadata != null) {
            // Ephemeral status must not re-read local files; a changed document or
            // preferred source cancels any in-flight parse of the previous choice.
            val helper = service.lyricsHelper
            val parsed = combine(database.lyrics(mediaMetadata.id), helper.localPreference(mediaMetadata.id)) { row, local -> row to local }
                .mapLatest { (row, prefLocal) -> resolveLyrics(mediaMetadata, row, prefLocal) }
            combine(parsed, helper.fetchStates) { resolved, states ->
                val lyrics = resolved.lyrics
                val usable = lyrics != null && lyrics != uninitializedLyric
                val absent = resolved.definitiveAbsence
                val fetch = lyricsFetchForDisplay(states[mediaMetadata.id], resolved.preferredLocal)
                LyricsDisplayState(
                    mediaMetadata.id,
                    lyrics,
                    lyricsDisplayStatus(usable, absent, fetch),
                    refreshing = usable && fetch == LyricsFetchStatus.LOADING,
                    refreshFailed = usable && fetch == LyricsFetchStatus.FAILED,
                    documentSource = resolved.source,
                    storedRow = resolved.storedRow,
                    localDocumentRaw = resolved.localDocumentRaw,
                )
            }
        } else {
            flowOf(LyricsDisplayState())
        }
    }.stateIn(scope, SharingStarted.Lazily, LyricsDisplayState())
    val currentLyrics: Flow<SemanticLyrics?> = currentLyricsDisplay.map { it.lyrics }
    internal val currentLyricsTrackPreference = mediaMetadata.flatMapLatest { media ->
        if (media == null) flowOf(null) else service.lyricsHelper.trackPreference(media.id).map { it as com.dd3boh.outertune.lyrics.TrackLyricsPreference? }
    }.stateIn(scope, SharingStarted.Lazily, null)

    private data class ResolvedLyrics(
        val lyrics: SemanticLyrics?,
        val definitiveAbsence: Boolean,
        val preferredLocal: Boolean,
        val source: LyricsDocumentSource,
        val storedRow: LyricsEntity?,
        val localDocumentRaw: String?,
    )

    /** Same usable-sidecar rules as automatic refresh; a remote-first fallback is not the final source. */
    private suspend fun resolveLyrics(
        mediaMetadata: MediaMetadata,
        dbLyrics: LyricsEntity?,
        prefLocal: Boolean,
    ): ResolvedLyrics = withContext(Dispatchers.IO) {
        val lyricsHelper = service.lyricsHelper
        val parserOptions = lyricsHelper.getParserOptions()
        val absent = dbLyrics?.lyrics == LYRICS_NOT_FOUND
        val localDocument = if (prefLocal || dbLyrics == null || absent) {
            lyricsHelper.getLocalDocument(mediaMetadata, parserOptions)
        } else null
        val localLyrics = localDocument?.parsed
        val preferredLocal = prefLocal && localLyrics != null
        val lyrics = when {
            preferredLocal || dbLyrics == null -> localLyrics
            absent -> localLyrics ?: uninitializedLyric
            else -> LrcUtils.parseLyrics(dbLyrics.lyrics, null, parserOptions, null)
        }
        val source = when {
            preferredLocal || ((dbLyrics == null || absent) && localLyrics != null) -> LyricsDocumentSource.LOCAL_FILE
            absent -> LyricsDocumentSource.NEGATIVE_CACHE
            dbLyrics != null && lyrics != null && lyrics != uninitializedLyric -> LyricsDocumentSource.STORED_TEXT
            else -> LyricsDocumentSource.NONE
        }
        ResolvedLyrics(lyrics, absent, preferredLocal, source, dbLyrics, localDocument?.raw?.takeIf { source == LyricsDocumentSource.LOCAL_FILE })
    }

    private val currentMediaItemIndex = MutableStateFlow(-1)

    val queueWindows = MutableStateFlow<List<Timeline.Window>>(emptyList())

    var queuePlaylistId = MutableStateFlow<String?>(null)
    val currentWindowIndex = MutableStateFlow(-1)

    val shuffleModeEnabled = MutableStateFlow(false)
    val repeatMode = MutableStateFlow(REPEAT_MODE_OFF)

    val controlsReady = MutableStateFlow(false)
    val canShuffle = MutableStateFlow(false)
    val canSkipPrevious = MutableStateFlow(false)
    val canSkipNext = MutableStateFlow(false)

    val error = MutableStateFlow<PlaybackException?>(null)

    init {
        player.addListener(this)

        playbackState.value = player.playbackState
        playWhenReady.value = player.playWhenReady
        queuePlaylistId.value = service.queuePlaylistId
        queueWindows.value = player.getQueueWindows()
        currentWindowIndex.value = player.getCurrentQueueIndex()
        currentMediaItemIndex.value = player.currentMediaItemIndex
        shuffleModeEnabled.value = player.shuffleModeEnabled
        repeatMode.value = player.repeatMode

        updateCanSkipPreviousAndNext()
        attachJob = scope.launch {
            try {
                // One serialized board load, not a second DB metadata read. Until it commits,
                // controls remain disabled; a late completion cannot rewind a live timeline.
                if (!service.initQueue(forceReload = false) || !service.qbInit.value) return@launch
                queueBoard.value.restoreForControls()
                mediaMetadata.value = player.currentMetadata
                updateCanSkipPreviousAndNext()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                reportException(failure)
            }
        }
    }

    /** Prepare only local file candidates off-main; normal service playback is the commit boundary. */
    internal fun <T> requestLocalQueue(
        owner: Any,
        uiScope: CoroutineScope,
        prepare: suspend () -> T,
        apply: (T) -> Unit,
    ) {
        retireExistingRetry()
        val board = queueBoard.value
        val selection = board.selectionRevision
        val occurrence = currentSeekSnapshot().window
        val playIntent = player.playWhenReady
        localQueuePreflight.request(owner, uiScope, prepare, isCurrent = {
            queueBoard.value === board && board.selectionRevision == selection &&
                currentSeekSnapshot().window == occurrence && player.playWhenReady == playIntent
        }, apply = apply)
    }

    internal fun cancelLocalQueue(owner: Any) {
        retireExistingRetry()
        localQueuePreflight.cancel(owner)
    }

    internal fun supersedePendingQueueStart() {
        retireExistingRetry()
        localQueuePreflight.cancel()
        service.cancelPendingQueueActivation()
    }

    fun playQueue(
        queue: Queue,
        shouldResume: Boolean = false,
        replace: Boolean = true,
        isRadio: Boolean = false,
        title: String? = null
    ) {
        if (queue is ListQueue && queue.items.isEmpty()) return
        if (!service.admitProtectedLocalQueue(queue,title)) return
        retireExistingRetry()
        localQueuePreflight.cancel()
        service.playQueue(
            queue = queue,
            shouldResume = shouldResume,
            replace = replace,
            title = title,
            isRadio = isRadio
        )
    }

    private var exactMusicLinkGeneration = 0L
    private var exactMusicLinkJob: Job? = null

    /** The next ordinary link cancels and supersedes in-flight metadata from a previous link. */
    internal fun beginExactMusicLink(): () -> Boolean {
        retireExistingRetry()
        val generation = ++exactMusicLinkGeneration
        exactMusicLinkJob?.cancel()
        exactMusicLinkJob = null
        return { generation == exactMusicLinkGeneration }
    }

    internal fun trackExactMusicLink(job: Job, isCurrent: () -> Boolean) {
        if (isCurrent()) exactMusicLinkJob = job else job.cancel()
    }

    internal fun playExactLinkedTrack(item: MediaMetadata, isCurrent: () -> Boolean, reject: (ExactLinkQueueFailure) -> Unit) {
        retireExistingRetry()
        service.playExactLinkedTrack(item, isCurrent, reject)
    }

    /**
     * Add item to queue, right after current playing item
     */
    fun enqueueNext(item: MediaItem) = enqueueNext(listOf(item))

    /**
     * Add items to queue, right after current playing item
     */
    fun enqueueNext(items: List<MediaItem>) {
        retireExistingRetry()
        localQueuePreflight.cancel()
        service.enqueueNext(items)
    }

    /**
     * Add item to end of current queue
     */
    fun enqueueEnd(item: MediaItem) = enqueueEnd(listOf(item))

    /**
     * Add items to end of current queue
     */
    fun enqueueEnd(items: List<MediaItem>) {
        retireExistingRetry()
        localQueuePreflight.cancel()
        service.enqueueEnd(items)
    }

    fun toggleLike() {
        service.toggleLike()
    }

    fun toggleLibrary() {
        service.toggleLibrary()
    }

    /** Main-looper owner identity for an opened lyric dialog, including A-B-A occurrences. */
    internal fun ownsLyricsDocument(mediaId: String, occurrence: PlaybackSeekWindow?): Boolean =
        !disposed && occurrence != null && occurrence.mediaId == mediaId && mediaMetadata.value?.id == mediaId &&
            currentSeekSnapshot().window == occurrence

    /** Main-looper snapshot of the existing Player; preview gestures never own the media clock. */
    internal fun currentSeekSnapshot(): PlaybackSeekSnapshot {
        val item = player.currentMediaItem
        val index = player.currentMediaItemIndex
        val timeline = player.currentTimeline
        val window = if (item != null && index in 0 until timeline.windowCount) {
            PlaybackSeekWindow(seekOccurrenceGeneration, item.mediaId, index, timeline.getWindow(index, seekTimelineWindow).uid)
        } else null
        val duration = player.duration
        val playing = player.isPlaying
        val coldIdle = player.playbackState == Player.STATE_IDLE && !player.playWhenReady
        // Never read a file, prepare media, or obtain metadata merely to fill the paused UI.
        val retained = if (coldIdle && duration <= 0L && window != null) {
            item?.metadata?.takeIf {
                it.id == window.mediaId && it.isLocal && !it.localPath.isNullOrBlank() && it.duration > 0
            }?.let { RetainedLocalProgress(window, it.duration.toLong() * 1_000L) }
        } else null
        return PlaybackSeekSnapshot(window, player.currentPosition, duration, playing,
            window != null && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && player.isCurrentMediaItemSeekable,
            idleWithoutPlayIntent = coldIdle, retainedLocal = retained)
    }

    /** Never issue a late seek to a different occurrence, and never turn a seek into Play. */
    internal fun seekFromUi(expected: PlaybackSeekWindow, positionMs: Long): Boolean {
        val live = currentSeekSnapshot()
        if (live.window != expected) return false
        val target = live.seekTarget(positionMs) ?: return false
        supersedePendingQueueStart()
        player.seekTo(target)
        return true
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYER_ERROR)) {
            retireExistingRetry()
        }
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_AVAILABLE_COMMANDS_CHANGED)) {
            mutableSeekEvents.value = currentSeekSnapshot()
        }
    }

    override fun onPlaybackStateChanged(state: Int) {
        playbackState.value = state
        error.value = player.playerError
    }

    override fun onPlayWhenReadyChanged(newPlayWhenReady: Boolean, reason: Int) {
        playWhenReady.value = newPlayWhenReady
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        seekOccurrenceGeneration++
        mediaMetadata.value = mediaItem?.metadata
        currentMediaItemIndex.value = player.currentMediaItemIndex
        currentWindowIndex.value = player.getCurrentQueueIndex()
        updateCanSkipPreviousAndNext()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        queueWindows.value = player.getQueueWindows()
        queuePlaylistId.value = service.queuePlaylistId
        currentMediaItemIndex.value = player.currentMediaItemIndex
        currentWindowIndex.value = player.getCurrentQueueIndex()
        updateCanSkipPreviousAndNext()
    }

    /**
     * Shuffles the queue
     */
    fun triggerShuffle() {
        if (!canShuffle.value || !service.qbInit.value) return
        supersedePendingQueueStart()
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        updateCanSkipPreviousAndNext()
    }

    fun skipNext() {
        retireExistingRetry()
        localQueuePreflight.cancel()
        if (service.qbInit.value && player.canStepQueue(forward = true)) {
            service.cancelPendingQueueActivation()
            player.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        retireExistingRetry()
        localQueuePreflight.cancel()
        if (service.qbInit.value && player.canStepQueue(forward = false)) {
            service.cancelPendingQueueActivation()
            player.seekToPreviousMediaItem()
        }
    }

    fun togglePlayback() {
        val cancelledPendingStart = localQueuePreflight.cancel(savedLocalStartOwner)
        localQueuePreflight.cancel()
        if (!service.qbInit.value) return
        val item = player.currentMediaItem ?: return
        val state = player.playbackState
        service.cancelPendingQueueActivation()
        if (cancelledPendingStart && !shouldShowPauseButton(state, player.playWhenReady)) return

        val metadata = item.metadata
        if (metadata?.isLocal != true || (state != Player.STATE_IDLE && state != Player.STATE_ENDED)) {
            player.togglePlayPause()
            return
        }

        // Live Pause/resume is immediate. Check only a new open of the saved local occurrence.
        requestLocalQueue(savedLocalStartOwner, scope, prepare = {
            localOccurrenceUnavailable(item.mediaId, metadata)
        }) { unavailable ->
            if (player.playbackState == state) {
                if (unavailable) localResumeRejections.tryEmit(Unit) else player.togglePlayPause()
            }
        }
    }

    /**
     * A direct tap on another saved Queue occurrence should reject a known missing local WAV
     * before changing the current queue or Play intent. Actual provider/unknown files retain
     * the existing playback source behavior. The caller rechecks its exact row at commit.
     */
    internal fun playVisibleQueueOccurrence(
        owner: Any,
        uiScope: CoroutineScope,
        item: MediaMetadata,
        isCurrentOccurrence: () -> Boolean,
        play: () -> Unit,
    ) {
        if (!isCurrentOccurrence()) return
        supersedePendingQueueStart()
        if (!item.isLocal) {
            play()
            return
        }
        requestLocalQueue(owner, uiScope, prepare = {
            localOccurrenceUnavailable(item.id, item)
        }) { unavailable ->
            if (isCurrentOccurrence()) {
                if (unavailable) localResumeRejections.tryEmit(Unit) else play()
            }
        }
    }

    private suspend fun localOccurrenceUnavailable(mediaId: String, item: MediaMetadata): Boolean =
        try {
            isKnownLocalResumeUnavailable(database.song(mediaId).first()?.toMediaMetadata(), item)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false // Unknown; the normal player is still the source of truth.
        }

    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
        updateCanSkipPreviousAndNext()
    }

    override fun onShuffleModeEnabledChanged(enabled: Boolean) {
        shuffleModeEnabled.value = enabled
        updateCanSkipPreviousAndNext()
    }

    override fun onRepeatModeChanged(mode: Int) {
        repeatMode.value = mode
        updateCanSkipPreviousAndNext()
    }

    override fun onPlayerErrorChanged(playbackError: PlaybackException?) {
        retireExistingRetry()
        if (playbackError != null) {
            reportException(playbackError)
        }
        error.value = playbackError
    }

    internal fun captureExistingRetry(rendered: PlaybackException): ExistingPlaybackRetryOwner? {
        if (disposed || error.value !== rendered || player.playerError !== rendered) return null
        val window = currentSeekSnapshot().window ?: return null
        val board = queueBoard.value
        return ExistingPlaybackRetryOwner(rendered, existingRetryRevision.value, board,
            board.selectionRevision, window, player.playWhenReady)
    }

    internal fun retryExistingRenderedError(owner: ExistingPlaybackRetryOwner) {
        if (disposed || error.value !== owner.error) return
        val board = queueBoard.value
        if (!owner.permits(player.playerError, existingRetryRevision.value, board, board.selectionRevision,
                currentSeekSnapshot().window, player.playWhenReady)) return
        supersedePendingQueueStart()
        // Preserve the existing explicit playback intent. Never start a different/paused occurrence.
        player.prepare()
    }

    private fun updateCanSkipPreviousAndNext() {
        val ready = service.qbInit.value && player.currentMediaItem != null
        controlsReady.value = ready
        canShuffle.value = ready && player.mediaItemCount > 1 &&
            player.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE)
        canSkipPrevious.value = ready && player.canStepQueue(forward = false)
        canSkipNext.value = ready && player.canStepQueue(forward = true)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        localQueuePreflight.cancel()
        beginExactMusicLink()
        attachJob?.cancel()
        attachJob = null
        scope.cancel()
        player.removeListener(this)
    }

    fun softKillPlayer() {
        retireExistingRetry()
        localQueuePreflight.cancel()
        Log.i(TAG, "Stopping player and uninitializing queue")
        attachJob?.cancel()
        player.pause()
        service.deInitQueue()
        player.clearMediaItems()
        updateCanSkipPreviousAndNext()
    }
}

internal fun Player.canStepQueue(forward: Boolean): Boolean {
    if (mediaItemCount < 2 || currentMediaItem == null) return false
    val target = if (forward) nextMediaItemIndex else previousMediaItemIndex
    val command = if (forward) COMMAND_SEEK_TO_NEXT_MEDIA_ITEM else COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
    return target in 0 until mediaItemCount && target != currentMediaItemIndex && isCommandAvailable(command)
}
