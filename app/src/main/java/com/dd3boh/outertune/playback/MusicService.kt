/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.net.ConnectivityManager
import android.os.Binder
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.content.getSystemService
import androidx.datastore.preferences.core.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY
import androidx.media3.common.Player.EVENT_TIMELINE_CHANGED
import androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
import androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Player.STATE_IDLE
import androidx.media3.common.Timeline
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlaybackStats
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioOffloadSupportProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.CommandButton
import androidx.media3.session.CommandButton.ICON_UNDEFINED
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.dd3boh.outertune.MainActivity
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AudioDecoderKey
import com.dd3boh.outertune.constants.AudioGaplessOffloadKey
import com.dd3boh.outertune.constants.AudioNormalizationKey
import com.dd3boh.outertune.constants.AudioOffloadKey
import com.dd3boh.outertune.constants.AudioQuality
import com.dd3boh.outertune.constants.AudioQualityKey
import com.dd3boh.outertune.constants.AutoLoadMoreKey
import com.dd3boh.outertune.constants.DEFAULT_AUDIO_DECODER
import com.dd3boh.outertune.constants.ENABLE_FFMETADATAEX
import com.dd3boh.outertune.constants.EnableLyricsPrefetchKey
import com.dd3boh.outertune.constants.IgnoreAudioFocusKey
import com.dd3boh.outertune.constants.KeepAliveKey
import com.dd3boh.outertune.constants.LyricsPrefetchCountKey
import com.dd3boh.outertune.constants.MAX_PLAYER_CONSECUTIVE_ERR
import com.dd3boh.outertune.constants.MaxQueuesKey
import com.dd3boh.outertune.constants.MediaSessionConstants.CommandToggleLike
import com.dd3boh.outertune.constants.MediaSessionConstants.CommandToggleRepeatMode
import com.dd3boh.outertune.constants.MediaSessionConstants.CommandToggleShuffle
import com.dd3boh.outertune.constants.MediaSessionConstants.CommandToggleStartRadio
import com.dd3boh.outertune.constants.PauseRemoteListenHistoryKey
import com.dd3boh.outertune.constants.PersistentQueueKey
import com.dd3boh.outertune.constants.PlayerVolumeKey
import com.dd3boh.outertune.constants.RepeatModeKey
import com.dd3boh.outertune.constants.SERVICE_DEBUG
import com.dd3boh.outertune.constants.ShowLyricsKey
import com.dd3boh.outertune.constants.SkipOnErrorKey
import com.dd3boh.outertune.constants.SkipSilenceKey
import com.dd3boh.outertune.constants.DEFAULT_STOP_MUSIC_ON_TASK_CLEAR
import com.dd3boh.outertune.constants.StopMusicOnTaskClearKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.FormatEntity
import com.dd3boh.outertune.db.entities.RelatedSongMap
import com.dd3boh.outertune.di.AppModule.PlayerCache
import com.dd3boh.outertune.di.DownloadCache
import com.dd3boh.outertune.extensions.SilentHandler
import com.dd3boh.outertune.extensions.collect
import com.dd3boh.outertune.extensions.collectLatest
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.extensions.findNextMediaItemById
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.extensions.setOffloadEnabled
import com.dd3boh.outertune.lyrics.LyricsFetchRole
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.models.HybridCacheDataSinkFactory
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.playback.queues.Queue
import com.dd3boh.outertune.playback.queues.YouTubeQueue
import com.dd3boh.outertune.utils.CoilBitmapLoader
import com.dd3boh.outertune.utils.NetworkConnectivityObserver
import com.dd3boh.outertune.utils.SyncUtils
import com.dd3boh.outertune.utils.YTPlayerUtils
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.enumPreference
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.playerCoroutine
import com.dd3boh.outertune.utils.reportException
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.WatchEndpoint
import dagger.hilt.android.AndroidEntryPoint
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.min
import kotlin.math.pow

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@AndroidEntryPoint
class MusicService : MediaLibraryService(),
    Player.Listener,
    PlaybackStatsListener.IdentifiedCallback {
    val TAG = MusicService::class.simpleName.toString()

    @Inject
    lateinit var database: MusicDatabase

    @Inject
    internal lateinit var listeningCompletionWriter: ListeningCompletionWriter

    private var retiringHistoryGeneration: Long? = null
    private var prefixStatsListener: PlaybackStatsListener? = null
    private var prefixSamples: Job? = null
    private val activeListeningPrefixes = ActiveListeningPrefixes(
        open = { database.openListeningPrefix(database.listeningHistoryGeneration(), it) },
        write = { ticket, sample -> listeningCompletionWriter.sample(ticket, sample) },
        abandon = { database.abandonListeningPrefix(it) },
    )

    private val queueSaverDelegate = lazy {
        QueueSaveCoordinator(write = { it.persist(database) }, onFailure = ::reportException)
    }
    internal val queueSaver: QueueSaveCoordinator by queueSaverDelegate
    private val queueInitializer = QueueInitializationCoordinator()
    private val explicitListeningExits = ExplicitListeningExits()

    // Parent of every service coroutine scope. Cancelled once in onDestroy() so no scope outlives the
    // service. Each scope owns a SupervisorJob child of this so a failure in one coroutine neither
    // cancels its siblings nor the whole service.
    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(SupervisorJob(serviceJob) + Dispatchers.Main)
    private val offloadScope = CoroutineScope(SupervisorJob(serviceJob) + playerCoroutine)

    // Scope for the per-request playQueue() coroutine. Uses the Main dispatcher because it mutates the
    // player, which must run on the application thread; the SupervisorJob binds it to the service lifecycle.
    private val queueLoadScope = CoroutineScope(SupervisorJob(serviceJob) + Dispatchers.Main)
    private var queueLoadJob: Job? = null
    private val queueActivation = QueueActivationOwnership()
    private var radioLoadJob: Job? = null
    private var pendingRadioStart: (() -> Unit)? = null
    private val repeatReshuffler = DeferredQueueReshuffle(CoroutineScope(scope.coroutineContext + SilentHandler))

    // Critical player components
    @Inject
    lateinit var downloadUtil: DownloadUtil

    @Inject
    lateinit var lyricsHelper: LyricsHelper

    private val listeningStartObserver = ListeningStartObserver { metadata ->
        offloadScope.launch {
            try {
                lyricsHelper.refreshAutomatically(metadata)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                reportException(error)
            }
        }
    }

    @Inject
    lateinit var mediaLibrarySessionCallback: MediaLibrarySessionCallback

    private val binder = MusicBinder()
    private lateinit var connectivityManager: ConnectivityManager

    val qbInit = MutableStateFlow(false)
    var queueBoard = MutableStateFlow(QueueBoard(this, maxQueues = 1))
    var queuePlaylistId: String? = null

    @Inject
    @PlayerCache
    lateinit var playerCache: SimpleCache

    @Inject
    @DownloadCache
    lateinit var downloadCache: SimpleCache

    lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaLibrarySession

    // Player components
    @Inject
    lateinit var syncUtils: SyncUtils

    lateinit var connectivityObserver: NetworkConnectivityObserver
    val waitingForNetworkConnection = MutableStateFlow(false)
    private val isNetworkConnected = MutableStateFlow(true)
    private val verifyPlaybackReconnectIntent = BuildConfig.FLAVOR.startsWith("preview")
    private val playbackNetworkRecovery = PlaybackNetworkRecovery()

    lateinit var sleepTimer: SleepTimer

    // Player vars
    val currentMediaMetadata = MutableStateFlow<MediaMetadata?>(null)

    private val currentSong = currentMediaMetadata.flatMapLatest { mediaMetadata ->
        database.song(mediaMetadata?.id)
    }.stateIn(offloadScope, SharingStarted.Lazily, null)

    private val currentFormat = currentMediaMetadata.flatMapLatest { mediaMetadata ->
        database.format(mediaMetadata?.id)
    }

    private val normalizeFactor = MutableStateFlow(1f)

    private val audioDecoder = dataStore.get(AudioDecoderKey, DEFAULT_AUDIO_DECODER)
    private val isGaplessOffloadAllowed = dataStore.get(AudioGaplessOffloadKey, false)
    val playerVolume = MutableStateFlow(dataStore.get(PlayerVolumeKey, 1f).coerceIn(0f, 1f))

    private var isAudioEffectSessionOpened = false

    var consecutivePlaybackErr = 0

    // Current song plus upcoming songs to fetch lyrics for, read synchronously from the player on each
    // track transition. A data class so the StateFlow deduplicates identical updates.
    private data class LyricsFetchTargets(
        val current: MediaMetadata?,
        val upcoming: List<MediaMetadata>,
    )

    private val lyricsFetchTargets = MutableStateFlow(LyricsFetchTargets(null, emptyList()))
    /** Shared atomically by data source callbacks and playback error recovery. */
    private val songUrlCache = StreamUrlCache()

    /** Refresh attempts per media id, so a song that cannot play at all stops retrying. */
    private val streamRefreshes = HashMap<String, Int>()
    internal val playbackNetworkWitness = PlaybackNetworkWitness(SystemClock::elapsedRealtime)
    // Set on the player application looper, from Media3's current (not loading) period.
    private var witnessPeriod: androidx.media3.exoplayer.source.MediaSource.MediaPeriodId? = null

    internal fun startPlaybackNetworkWitness() {
        val period = witnessPeriod?.takeIf { id ->
            !id.isAd && player.currentPeriodIndex in 0 until player.currentTimeline.periodCount &&
                id.periodUid == player.currentTimeline.getUidOfPeriod(player.currentPeriodIndex)
        }
        playbackNetworkWitness.start(player.currentMediaItem?.mediaId, period?.windowSequenceNumber)
    }

    override fun onCreate() {
        if (SERVICE_DEBUG) Log.i(TAG, "Starting MusicService")
        super.onCreate()

        val playbackHttp = OkHttpDataSource.Factory(OkHttpClient.Builder().proxy(YouTube.proxy).build())
        val playbackMediaSources = if (BuildConfig.FLAVOR.startsWith("preview")) {
            playbackWitnessMediaSourceFactory { windowSequence ->
                createDataSourceFactory(playbackHttp, windowSequence).createDataSource()
            }
        } else {
            DefaultMediaSourceFactory(createDataSourceFactory(playbackHttp, null))
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(playbackMediaSources)
            .setRenderersFactory(createRenderersFactory(isGaplessOffloadAllowed))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), !dataStore.get(IgnoreAudioFocusKey, false)
            )
            .setSeekBackIncrementMs(5000)
            .setSeekForwardIncrementMs(5000)
            .build()
            .apply {
                // listeners
                addListener(this@MusicService)
                addListener(listeningStartObserver)
                sleepTimer = SleepTimer(scope, this)
                sleepTimer.onFinish = { this@MusicService.pauseAllPlayersAndStopSelf() }
                addListener(sleepTimer)
                if (BuildConfig.FLAVOR.startsWith("preview")) addAnalyticsListener(object : AnalyticsListener {
                    override fun onEvents(player: Player, events: AnalyticsListener.Events) {
                        if (events.size() == 0) return
                        val event = if (events.contains(AnalyticsListener.EVENT_MEDIA_ITEM_TRANSITION))
                            AnalyticsListener.EVENT_MEDIA_ITEM_TRANSITION else events[events.size() - 1]
                        val current = events.getEventTime(event).currentMediaPeriodId
                        if (current?.windowSequenceNumber != witnessPeriod?.windowSequenceNumber)
                            playbackNetworkWitness.clear()
                        witnessPeriod = current
                    }
                })
                val historyListener = PlaybackStatsListener(false,
                    if (BuildConfig.LISTENING_COMMITTED_PREFIX) this@MusicService
                    else PlaybackStatsListener.Callback { eventTime, stats -> onPlaybackStatsReady(eventTime, stats) },
                )
                if (BuildConfig.LISTENING_COMMITTED_PREFIX) prefixStatsListener = historyListener
                addAnalyticsListener(OrderedPlaybackStats(historyListener, explicitListeningExits::record,
                    listeningHistoryPrivacyFence::analyticsRetimed,
                ))

                // misc
                setOffloadEnabled(dataStore.get(AudioOffloadKey, false))
            }

        mediaLibrarySessionCallback.apply {
            service = this@MusicService
            toggleLike = ::toggleLike
            toggleStartRadio = ::toggleStartRadio
            toggleLibrary = ::toggleLibrary
        }

        mediaSession = MediaLibrarySession.Builder(this, player, mediaLibrarySessionCallback)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            // TODO: do i even want to have smaller art for media notification
            .setBitmapLoader(CoilBitmapLoader(this))
            .build()

        player.repeatMode = dataStore.get(RepeatModeKey, REPEAT_MODE_OFF)

        connectivityManager = getSystemService()!!

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(
                this@MusicService,
                { NOTIFICATION_ID },
                CHANNEL_ID,
                R.string.music_player
            )
                .apply {
                    setSmallIcon(R.drawable.small_icon)
                }
        )

        // Media3 owns the notification controller for an explicitly registered session.
        // Its direct session token must not bind this service back to itself.
        addSession(mediaSession)

        currentSong.collect(scope) {
            updateNotification()
        }

        // lateinit tasks
        offloadScope.launch {
            if (SERVICE_DEBUG) Log.i(TAG, "Launching MusicService offloadScope tasks")
            initQueue(forceReload = false)

            combine(playerVolume, normalizeFactor, sleepTimer.fadeFactor) { playerVolume, normalizeFactor, fadeFactor ->
                playerVolume * normalizeFactor * fadeFactor
            }.collectLatest(scope) {
                withContext(Dispatchers.Main) {
                    player.volume = it
                }
            }

            playerVolume.debounce(1000).collect(scope) { volume ->
                dataStore.edit { settings ->
                    settings[PlayerVolumeKey] = volume
                }
            }

            dataStore.data
                .map { it[SkipSilenceKey] ?: false }
                .distinctUntilChanged()
                .collectLatest(scope) {
                    withContext(Dispatchers.Main) {
                        player.skipSilenceEnabled = it
                    }
                }

            dataStore.data
                .map { it[IgnoreAudioFocusKey] ?: false }
                .distinctUntilChanged()
                .collectLatest(scope) { ignoreAudioFocus ->
                    withContext(Dispatchers.Main) {
                        player.setAudioAttributes(player.audioAttributes, !ignoreAudioFocus)
                    }
                }

            combine(
                currentFormat,
                dataStore.data
                    .map { it[AudioNormalizationKey] ?: true }
                    .distinctUntilChanged()
            ) { format, normalizeAudio ->
                format to normalizeAudio
            }.collectLatest(scope) { (format, normalizeAudio) ->
                normalizeFactor.value = if (normalizeAudio && format?.loudnessDb != null) {
                    min(10f.pow(-format.loudnessDb.toFloat() / 20), 1f)
                } else {
                    1f
                }
            }

            // Fetch lyrics for the current song and prefetch the upcoming ones in a single coroutine so
            // they never run concurrently: the current fetch (only while lyrics display is on) completes
            // before prefetch starts. collectLatest restarts on a song change or a lyrics-display toggle,
            // cancelling any fetch in flight; already-fetched songs are skipped by the DB check.
            combine(
                dataStore.data.map { it[ShowLyricsKey] ?: false }.distinctUntilChanged(),
                lyricsFetchTargets
            ) { showLyrics, targets -> showLyrics to targets }
                .collectLatest(offloadScope) { (showLyrics, targets) ->
                    val current = targets.current
                    if (showLyrics && current != null && lyricsHelper.shouldFetch(current.id)) {
                        lyricsHelper.fetchAndStoreRemote(current, LyricsFetchRole.CURRENT)
                    }
                    // Read prefetch settings and connectivity after the current-song fetch so their changes
                    // do not cancel it. Changes take effect on the next lyricsFetchTargets emission.
                    if (dataStore.get(EnableLyricsPrefetchKey, true) && isNetworkConnected.value) {
                        val count = dataStore.get(LyricsPrefetchCountKey, 3)
                        targets.upcoming.take(count).forEach { mediaMetadata ->
                            if (!currentCoroutineContext().isActive) return@forEach
                            if (lyricsHelper.shouldFetch(mediaMetadata.id)) {
                                lyricsHelper.fetchAndStoreRemote(mediaMetadata, LyricsFetchRole.PREFETCH)
                            }
                        }
                    }
                }


            // network connectivity
            try {
                connectivityObserver.unregister()
            } catch (e: UninitializedPropertyAccessException) {
                // lol
            }
            connectivityObserver = NetworkConnectivityObserver(this@MusicService)

            offloadScope.launch {
                connectivityObserver.networkStatus.collect { isConnected ->
                    if (verifyPlaybackReconnectIntent) {
                        withContext(Dispatchers.Main.immediate) {
                            val wasConnected = isNetworkConnected.value
                            isNetworkConnected.value = isConnected
                            if (!wasConnected && isConnected) {
                                val shouldPrepare = playbackNetworkRecovery.reconnected(
                                    player.networkRecoveryWindowUid(), player.playWhenReady, player.playbackState == STATE_IDLE,
                                )
                                waitingForNetworkConnection.value = false
                                if (shouldPrepare) player.prepare()
                            }
                        }
                    } else {
                        isNetworkConnected.value = isConnected
                        if (isConnected && waitingForNetworkConnection.value) {
                            waitingForNetworkConnection.value = false
                            withContext(Dispatchers.Main) {
                                player.prepare()
                                player.play()
                            }
                        }
                    }
                }
            }
        }
    }


// Library functions

    private suspend fun recoverSong(mediaId: String, playbackData: YTPlayerUtils.PlaybackData? = null) {
        val song = database.song(mediaId).first()
        val mediaMetadata = withContext(Dispatchers.Main) {
            player.findNextMediaItemById(mediaId)?.metadata
        } ?: return
        val duration = song?.song?.duration?.takeIf { it != -1 }
            ?: mediaMetadata.duration.takeIf { it != -1 }
            ?: (playbackData?.videoDetails ?: YTPlayerUtils.playerResponseForMetadata(mediaId)
                .getOrNull()?.videoDetails)?.lengthSeconds?.toInt()
            ?: -1
        database.query {
            if (song == null) insert(mediaMetadata.copy(duration = duration))
            else if (song.song.duration == -1) update(song.song.copy(duration = duration))
        }
        if (!database.hasRelatedSongs(mediaId)) {
            val relatedEndpoint = YouTube.next(WatchEndpoint(videoId = mediaId)).getOrNull()?.relatedEndpoint ?: return
            val relatedPage = YouTube.related(relatedEndpoint).getOrNull() ?: return
            database.query {
                relatedPage.songs
                    .map(SongItem::toMediaMetadata)
                    .onEach(::insert)
                    .map {
                        RelatedSongMap(
                            songId = mediaId,
                            relatedSongId = it.id
                        )
                    }
                    .forEach(::insert)
            }
        }
    }

    fun toggleLibrary() {
        database.query {
            currentSong.value?.let {
                update(it.song.toggleLibrary())
            }
        }
    }

    fun toggleLike() {
        database.query {
            currentSong.value?.let {
                val song = it.song.toggleLike()
                update(song)

                if (!song.isLocal) {
                    syncUtils.likeSong(song)
                }
            }
        }
    }

    fun toggleStartRadio() {
        val mediaMetadata = player.currentMetadata ?: return
        playQueue(YouTubeQueue.radio(mediaMetadata), isRadio = true)
    }


// Queue

    /**
     * Play a queue.
     *
     * @param queue Queue to play.
     * @param playWhenReady
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @param replace Replace media items instead of the underlying logic
     * @param title Title override for the queue. If this value us unspecified, this method takes the value from queue.
     * If both are unspecified, the title will default to "Queue".
     */
    fun playQueue(
        queue: Queue,
        playWhenReady: Boolean = true,
        shouldResume: Boolean = false,
        replace: Boolean = false,
        isRadio: Boolean = false,
        title: String? = null
    ) = startQueue(queue, playWhenReady, shouldResume, replace, isRadio, title)

    internal fun playExactLinkedTrack(item: MediaMetadata, isCurrent: () -> Boolean, reject: (ExactLinkQueueFailure) -> Unit) {
        if (!isCurrent()) return
        val exactLink = ExactLinkRequest(isCurrent, reject)
        if (qbInit.value && !queueBoard.value.canStageExactLinkedTrack(item)) {
            // Refusing a full board should not cancel unrelated in-flight queue work.
            exactLink.report(ExactLinkQueueFailure.CAPACITY)
            return
        }
        startQueue(queue = ListQueue(title = item.title, items = listOf(item)), exactLink = exactLink)
    }

    private class ExactLinkRequest(val isCurrent: () -> Boolean, val reject: (ExactLinkQueueFailure) -> Unit) {
        fun report(failure: ExactLinkQueueFailure) {
            if (!isCurrent()) return
            Log.w("MusicLink", "queue_result=${failure.logCode}")
            reject(failure)
        }
    }

    /** An explicit action on the current player supersedes a still-resolving queue. Main looper only. */
    internal fun cancelPendingQueueActivation() {
        queueActivation.invalidate()
        queueLoadJob?.cancel()
        queueLoadJob = null
    }

    /** Check known list capacity before superseding an unrelated pending operation. */
    internal fun admitProtectedLocalQueue(queue: Queue, title: String?): Boolean {
        if (queue !is ListQueue || !queue.protectSavedQueues || !qbInit.value) return true
        val name = title ?: queue.title ?: getString(R.string.queue)
        if (queueBoard.value.canStageLocalSelection(name,queue.items,queue.startIndex.coerceAtLeast(0),queue.startShuffled)) return true
        Toast.makeText(this,R.string.local_selection_queue_capacity,Toast.LENGTH_SHORT).show()
        return false
    }

    private fun acceptQueueActivation(
        board: QueueBoard,
        target: MultiQueueObject,
        playlistId: String?,
        shouldResume: Boolean,
        selectedIndex: Int? = null,
    ): Boolean {
        val priorPlaylist = queuePlaylistId
        queuePlaylistId = playlistId // publish before the player's timeline callback
        if (board.setCurrQueue(target, shouldResume, selectedIndex) != null) return true
        queuePlaylistId = priorPlaylist
        return false
    }

    private fun startQueue(
        queue: Queue,
        playWhenReady: Boolean = true,
        shouldResume: Boolean = false,
        replace: Boolean = false,
        isRadio: Boolean = false,
        title: String? = null,
        exactLink: ExactLinkRequest? = null,
    ) {
        // The size of an in-memory list is already known; an empty user selection owns no activation.
        if (queue is ListQueue && queue.items.isEmpty()) return
        if (!admitProtectedLocalQueue(queue,title)) return
        var queueTitle = title
        var ownedPreload: MultiQueueObject? = null
        val preloadItem = queue.preloadItem
        val request = queueActivation.issue()
        queueLoadJob?.cancel()
        queueLoadJob = queueLoadScope.launch {
            if (SERVICE_DEBUG) Log.d(TAG, "playQueue: Resolving additional queue data...")
            try {
                if (!queueActivation.isCurrent(request) || exactLink?.isCurrent?.invoke() == false) return@launch
                if (!initQueue(forceReload = false)) {
                    exactLink?.report(ExactLinkQueueFailure.NOT_READY)
                    return@launch
                }
                if (!queueActivation.isCurrent(request)) return@launch
                val board = queueBoard.value
                if (preloadItem != null) {
                    board.syncCurrentPosition()
                    val prepared = board.addQueue(
                        queueTitle ?: "Radio\u2060temp",
                        listOf(preloadItem),
                        shuffled = queue.startShuffled,
                        replace = replace,
                        continuationEndpoint = null // fulfilled later on after initial status
                    ) ?: return@launch
                    if (!acceptQueueActivation(board, prepared, queue.playlistId, shouldResume = true)) return@launch
                    ownedPreload = prepared
                }

                val selection = board.selectionRevision
                val preloadTitle = ownedPreload?.title
                val initialStatus = withContext(Dispatchers.IO) { queue.getInitialStatus() }
                if (!queueActivation.isCurrent(request) ||
                    !qbInit.value || queueBoard.value !== board || board.selectionRevision != selection
                ) return@launch
                if (exactLink != null) {
                    if (!exactLink.isCurrent()) return@launch
                    val linkedItem = initialStatus.items.singleOrNull() ?: return@launch
                    val selected = board.addExactLinkedTrack(linkedItem)
                    if (selected == null) {
                        exactLink.report(ExactLinkQueueFailure.CAPACITY)
                        return@launch
                    }
                    if (!acceptQueueActivation(board, selected, queue.playlistId, shouldResume = false)) {
                        exactLink.report(ExactLinkQueueFailure.NOT_READY)
                        return@launch
                    }
                    player.prepare()
                    player.playWhenReady = true
                    return@launch
                }
                val preloaded = ownedPreload
                val ownsActivePreload = preloaded != null && board.getCurrentQueue() === preloaded
                when (queueActivationChoice(initialStatus.items.isNotEmpty(), ownsActivePreload)) {
                    QueueActivationChoice.KEEP_CURRENT_INTENT -> return@launch
                    QueueActivationChoice.USE_OWNED_PRELOAD -> {
                        player.prepare()
                        player.playWhenReady = playWhenReady
                        return@launch
                    }
                    QueueActivationChoice.USE_RESOLVED_ITEMS -> Unit
                }

                // Preserve an explicit override and never retitle an unrelated queue.
                if (preloaded != null) {
                    queueTitle = board.resolvePreloadTitle(preloaded.id, preloadTitle,
                        if (title == null) initialStatus.title else null) ?: return@launch
                } else if ((title == null) && initialStatus.title != null) {
                    queueTitle = initialStatus.title
                }

                val items = ArrayList<MediaMetadata>()
                if (SERVICE_DEBUG) Log.d(TAG, "playQueue: Queue initial status item count: ${initialStatus.items.size}")
                if (preloadItem != null) {
                    items.add(preloadItem)
                    items.addAll(initialStatus.items.subList(1, initialStatus.items.size))
                } else {
                    items.addAll(initialStatus.items)
                }
                val selected = initialStatus.mediaItemIndex.coerceAtLeast(0)
                if (queue is ListQueue && queue.protectSavedQueues && preloadItem == null && !isRadio) {
                    val name = queueTitle ?: getString(R.string.queue)
                    // Recheck at commit; capacity may change during asynchronous initialization.
                    val target = board.stageLocalSelection(name,items,selected,queue.startShuffled)
                    if (target == null) {
                        Toast.makeText(this@MusicService,R.string.local_selection_queue_capacity,Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    board.syncCurrentPosition()
                    if (queue.startShuffled) board.shuffle(target,preserveCurrent = false)
                    if (!acceptQueueActivation(board,target,queue.playlistId,shouldResume,
                            selectedIndex = selected.takeUnless { queue.startShuffled })) return@launch
                } else {
                    board.syncCurrentPosition()
                    val target = board.addQueue(
                        queueTitle ?: getString(R.string.queue),
                        items,
                        shuffled = queue.startShuffled,
                        startIndex = selected,
                        replace = replace || preloadItem != null,
                        continuationEndpoint = if (isRadio) items.takeLast(4).shuffled().first().id else null
                    ) ?: return@launch
                    if (!acceptQueueActivation(board, target, queue.playlistId, shouldResume)) return@launch
                }

                player.prepare()
                player.playWhenReady = playWhenReady
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (exactLink != null) {
                    exactLink.report(ExactLinkQueueFailure.NOT_READY)
                } else {
                    reportException(e)
                    Toast.makeText(this@MusicService, terminalMediaSourceFailure(e)?.message ?: R.string.error_unknown, Toast.LENGTH_LONG).show()
                }
            }

            if (SERVICE_DEBUG) Log.d(TAG, "playQueue: Queue additional data resolution complete")
        }
    }

    /**
     * Add items to queue, right after current playing item
     */
    fun enqueueNext(items: List<MediaItem>) {
        scope.launch {
            if (!qbInit.value) {

                // when enqueuing next when player isn't active, play as a new song
                if (items.isNotEmpty()) {
                    playQueue(
                        ListQueue(
                            title = items.first().mediaMetadata.title.toString(),
                            items = items.mapNotNull { it.metadata }
                        )
                    )
                }
            } else {
                // enqueue next
                queueBoard.value.getCurrentQueue()?.let {
                    queueBoard.value.addSongsToQueue(it, player.currentMediaItemIndex + 1, items.mapNotNull { it.metadata })
                }
            }
        }
    }

    /**
     * Add items to end of current queue
     */
    fun enqueueEnd(items: List<MediaItem>) {
        queueBoard.value.enqueueEnd(items.mapNotNull { it.metadata })
    }

    fun triggerShuffle() {
        queueBoard.value.syncCurrentPosition()
        val oldIndex = player.currentMediaItemIndex
        queueBoard.value.setCurrQueuePosIndex(oldIndex)
        val currentQueue = queueBoard.value.getCurrentQueue() ?: return

        // shuffle and update player playlist
        if (!currentQueue.shuffled) {
            queueBoard.value.shuffleCurrent()
        } else {
            queueBoard.value.unShuffleCurrent()
        }
        queueBoard.value.setCurrQueue()

        updateNotification()
    }

    suspend fun initQueue(forceReload: Boolean = true): Boolean = queueInitializer.initialize(
        shouldLoad = { forceReload || !qbInit.value },
        isActive = { serviceJob.isActive },
        flush = { queueSaver.flush() },
        load = {
            withContext(Dispatchers.IO) {
                val persistQueue = dataStore.get(PersistentQueueKey, true)
                QueueRestoreSnapshot(
                    if (persistQueue) database.readQueue() else emptyList(),
                    dataStore.get(MaxQueuesKey, 19),
                )
            }
        },
        commit = { revision, snapshot ->
            withContext(Dispatchers.Main.immediate) {
                if (!currentCoroutineContext().isActive || !serviceJob.isActive || queueSaver.revision != revision) {
                    false
                } else {
                    val previous = queueBoard.value
                    repeatReshuffler.invalidate()
                    radioLoadJob?.cancel()
                    pendingRadioStart = null
                    val replacement = QueueBoard(this@MusicService, previous.masterQueues,
                        snapshot.queues.toMutableList(), snapshot.maxQueues)
                    previous.retire()
                    queueBoard.value = replacement
                    qbInit.value = true
                    true
                }
            }
        },
    )

    fun deInitQueue() {
        if (SERVICE_DEBUG) Log.i(TAG, "+deInitQueue()")
        repeatReshuffler.invalidate()
        queueLoadJob?.cancel()
        radioLoadJob?.cancel()
        pendingRadioStart = null
        // A service-only bind/dismiss can have a persisted board without a timeline.
        // Its default player position must never erase the last real checkpoint.
        val pos = player.currentMediaItem?.let { player.queueResumePositionMs() }
        if (qbInit.value && dataStore.get(PersistentQueueKey, true)) {
            queueSaver.enqueue(queueBoard.value.getAllQueues(), currentPosition = pos)
        }
        if (queueSaverDelegate.isInitialized()) {
            runBlocking(Dispatchers.IO) { queueSaver.flush() }
        }
        // do not replace the object. Can lead to entire queue being deleted even though it is supposed to be saved already
        qbInit.value = false
        if (SERVICE_DEBUG) Log.i(TAG, "-deInitQueue()")
    }


// Audio playback

    private fun openAudioEffectSession() {
        if (isAudioEffectSessionOpened) return
        isAudioEffectSessionOpened = true
        sendBroadcast(
            Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            }
        )
    }

    private fun closeAudioEffectSession() {
        if (!isAudioEffectSessionOpened) return
        isAudioEffectSessionOpened = false
        sendBroadcast(
            Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            }
        )
    }

    private fun createCacheDataSource(
        http: DataSource.Factory, windowSequence: Long?,
    ): DataSource.Factory = playbackCacheDataSourceFactory(
        downloadCache = downloadCache,
        playerCache = playerCache,
        upstreamFactory = DefaultDataSource.Factory(
            this,
            if (windowSequence == null) http else DataSource.Factory {
                PlaybackWitnessHttpSource(http.createDataSource(), windowSequence, playbackNetworkWitness)
            },
        ),
        streamResolver = { dataSpec -> resolveRemotePlaybackDataSpec(dataSpec) },
        playerSinkFactory = HybridCacheDataSinkFactory(playerCache) { dataSpec ->
            queueBoard.value.getCurrentQueue()?.findSong(dataSpec.key ?: "")?.isLocal != true
        },
    )

    private fun createDataSourceFactory(http: DataSource.Factory, windowSequence: Long?): DataSource.Factory {
        val ordinaryPlayback = ResolvingDataSource.Factory(createCacheDataSource(http, windowSequence)) { dataSpec ->
            val mediaId = dataSpec.key ?: error("No media id")
            if (SERVICE_DEBUG) Log.d(TAG, "PLAYING: song id = $mediaId")

            // Playlist queue metadata can be stale and omit localPath. Prefer the physical
            // downloaded file and then the DB copy before falling back to queue metadata.
            val downloadedUri = downloadUtil.localMgr.getFilePathIfExists(mediaId)
            val queueSong = queueBoard.value.getCurrentQueue()?.findSong(mediaId)
            val dbSong = runBlocking { database.song(mediaId).first()?.toMediaMetadata() }

            val localDataSpec = resolveLocalPlaybackDataSpec(dataSpec, contentResolver, dbSong, queueSong)
            val isLocal = isLocalPlayback(mediaId, dbSong, queueSong)

            val isDownload = downloadUtil.isDownloadCompleted(mediaId) &&
                downloadCache.isCached(
                    mediaId,
                    dataSpec.position,
                    if (dataSpec.length >= 0) dataSpec.length else 1,
                )
            val isCache = playerCache.isCached(mediaId, dataSpec.position, CHUNK_LENGTH)
            when (
                selectPlaybackSourceKind(
                    customDownloadFound = downloadedUri != null,
                    databaseFileFound = localDataSpec != null,
                    downloadCacheHit = isDownload,
                    playerCacheHit = isCache,
                    isLocal = isLocal,
                )
            ) {
                PlaybackSourceKind.CUSTOM_DOWNLOAD -> {
                    if (SERVICE_DEBUG) Log.d(TAG, "PLAYING: custom downloaded song (direct lookup)")
                    return@Factory dataSpec.withUri(checkNotNull(downloadedUri))
                }

                PlaybackSourceKind.DATABASE_FILE -> {
                    if (SERVICE_DEBUG) Log.d(TAG, "PLAYING: DB local audio")
                    val resolved = checkNotNull(localDataSpec)
                    val physicalPath = resolved.uri.takeIf { it.scheme == "file" }?.path
                    if (dbSong?.isLocal == true && physicalPath != null && dbSong.localPath != physicalPath) {
                        database.query { restoreLocalSongPath(mediaId, physicalPath, dbSong.localPath) }
                    }
                    return@Factory resolved
                }

                PlaybackSourceKind.MISSING_LOCAL -> throw PlaybackException(
                    "Local audio file is missing or inaccessible. Check media permission and rescan the music folder.\n" +
                        "mediaId=$mediaId, dbLocalPath=${dbSong?.localPath}, " +
                        "queueLocalPath=${queueSong?.localPath}, originalPath=${dbSong?.thumbnailUrl}",
                    null,
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                )

                PlaybackSourceKind.DOWNLOAD_CACHE -> {
                    if (SERVICE_DEBUG) Log.d(TAG, "PLAYING: completed download cache")
                    return@Factory dataSpec
                }

                PlaybackSourceKind.PLAYER_CACHE -> {
                    if (SERVICE_DEBUG) Log.d(TAG, "PLAYING: player cache")
                    offloadScope.launch { recoverSong(mediaId) }
                }

                PlaybackSourceKind.REMOTE -> Unit
            }

            withStreamRepresentationLock(mediaId) {
                val caches = listOf(playerCache, downloadCache)
                val legacyFormat = runBlocking { database.format(mediaId).first() }
                cachedStreamRepresentation(mediaId, caches, legacyFormat)?.let {
                    pinStreamRepresentation(mediaId, caches, it, legacyFormat)
                }
            }
            dataSpec
        }
        val ordinary = trackStreamCacheUse(ordinaryPlayback, playerCache, downloadCache, recoverBeforePlayback = true)
        // The Preview progressive factory allocates one DataSource for each Media3 period.
        // Leave Stable and unattributable source types on their existing playback path.
        return if (BuildConfig.FLAVOR.startsWith("preview") && windowSequence != null) {
            pinFirstPlaybackSourceFactory(ordinary, ::boundedDownloadInsteadOfShortPhysicalSource)
        } else ordinary
    }

    private fun boundedDownloadInsteadOfShortPhysicalSource(dataSpec: DataSpec): DataSource? {
        val mediaId = dataSpec.key ?: return null
        if (dataSpec.uri.scheme != null) return null
        val queueSong = queueBoard.value.getCurrentQueue()?.findSong(mediaId)
        if (isLocalPlayback(mediaId, null, queueSong)) return null
        val proof = downloadUtil.boundedOfflinePlayback(mediaId) ?: return null
        val dbSong = runBlocking { database.song(mediaId).first()?.toMediaMetadata() }
        if (isLocalPlayback(mediaId, dbSong, queueSong)) return null
        val physical = downloadUtil.localMgr.getFilePathIfExists(mediaId)
            ?: findLocalPlaybackUri(contentResolver, dbSong, queueSong)
            ?: return null
        if (!preferBoundedDownloadOverPhysical(physicalPlaybackLength(contentResolver, physical),
                proof.length, dataSpec.position, dataSpec.length)) return null

        // A later seek rechecks the same attempt. If the cache lost a span, this reader
        // fails instead of stitching in data from another file, another cache, or online.
        val readonly = CacheDataSource.Factory().setCache(downloadCache)
            .setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null)
        val guarded = DataSource.Factory {
            val reader = readonly.createDataSource()
            object : DataSource by reader {
                override fun open(dataSpec: DataSpec): Long {
                    if (dataSpec.key != proof.mediaId || !downloadUtil.isBoundedOfflinePlaybackCurrent(proof)) {
                        throw IOException("The selected offline download is no longer current")
                    }
                    return reader.open(dataSpec)
                }
            }
        }
        return trackStreamCacheUse(guarded, playerCache, downloadCache).createDataSource()
    }

    private fun resolveRemotePlaybackDataSpec(dataSpec: DataSpec): DataSpec {
        val mediaId = dataSpec.key ?: error("No media id")
        if (dataSpec.uri.scheme != null) return dataSpec
        return withStreamRepresentationLock(mediaId) {
            val caches = listOf(playerCache, downloadCache)
            val legacyFormat = runBlocking { database.format(mediaId).first() }
            val pinned = cachedStreamRepresentation(mediaId, caches, legacyFormat)
            val queueSong = queueBoard.value.getCurrentQueue()?.findSong(mediaId)
            val dbSong = runBlocking { database.song(mediaId).first()?.toMediaMetadata() }
            val downloadedUri = downloadUtil.localMgr.getFilePathIfExists(mediaId)
            val localDataSpec = resolveLocalPlaybackDataSpec(dataSpec, contentResolver, dbSong, queueSong)
            val isDownload = downloadUtil.isDownloadCompleted(mediaId)
            songUrlCache[mediaId]?.let { cachedStream ->
                val representation = cachedStream.representation
                if (representation == null || (pinned != null && !compatibleStreamRepresentations(pinned, representation))) {
                    songUrlCache.invalidate(mediaId)
                } else {
                    pinStreamRepresentation(mediaId, caches, representation, legacyFormat)
                    if (SERVICE_DEBUG) Log.d(TAG, "PLAYING: remote song (temp cache)")
                    offloadScope.launch { recoverSong(mediaId) }
                    return@withStreamRepresentationLock dataSpec.withResolvedStream(cachedStream)
                }
            }

            if (SERVICE_DEBUG) Log.d(TAG, "PLAYING: remote song (online fetch)")

            val playbackData = runBlocking(Dispatchers.IO) {
                val audioQuality by enumPreference(this@MusicService, AudioQualityKey, AudioQuality.AUTO)
                YTPlayerUtils.playerResponseForPlaybackWithRetry(
                    mediaId,
                    audioQuality = audioQuality,
                    connectivityManager = connectivityManager,
                    rejectedClient = songUrlCache.rejectedClient(mediaId),
                    requiredItag = pinned?.itag,
                )
            }.getOrElse { throwable ->
                val sourceDiagnostics = buildString {
                    append("pinned=").append(pinned != null)
                    append(", queueMatch=").append(queueSong != null)
                    append(", databaseMatch=").append(dbSong != null)
                    append(", localReferenceAccessible=").append(localDataSpec != null)
                    append(", customDownloadFound=").append(downloadedUri != null)
                    append(", downloadCacheHit=").append(isDownload)
                }
                Log.e(TAG, "Playback source resolution failed: $sourceDiagnostics, kind=${throwable.javaClass.simpleName}")
                when (throwable) {
                    is PlaybackException -> throw PlaybackException(
                        "${throwable.message}\n$sourceDiagnostics",
                        throwable,
                        throwable.errorCode,
                    )

                    is ConnectException, is UnknownHostException -> {
                        throw PlaybackException(
                            getString(R.string.error_no_internet),
                            throwable,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                        )
                    }

                    is SocketTimeoutException -> {
                        throw PlaybackException(
                            getString(R.string.error_timeout),
                            throwable,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                        )
                    }

                    else -> throw PlaybackException(
                        getString(R.string.error_unknown),
                        throwable,
                        PlaybackException.ERROR_CODE_REMOTE_ERROR
                    )
                }
            }
            val format = playbackData.format
            val representation = CachedStreamRepresentation(format.itag, canonicalStreamMimeType(format.mimeType), format.contentLength)
            pinStreamRepresentation(mediaId, caches, representation, legacyFormat)

            format.contentLength?.let { contentLength ->
                database.query {
                    upsert(
                        FormatEntity(
                            id = mediaId,
                            itag = format.itag,
                            mimeType = format.mimeType.substringBefore(";"),
                            codecs = format.mimeType.substringAfter("codecs=", "")
                                .removeSurrounding("\""),
                            bitrate = format.bitrate,
                            sampleRate = format.audioSampleRate,
                            contentLength = contentLength,
                            loudnessDb = playbackData.audioConfig?.loudnessDb,
                            playbackTrackingUrl = playbackData.playbackTracking?.videostatsPlaybackUrl?.baseUrl,
                        )
                    )
                }
            }
            offloadScope.launch { recoverSong(mediaId, playbackData) }

            val stream = songUrlCache.put(
                mediaId = mediaId,
                url = playbackData.streamUrl,
                requestHeaders = playbackData.streamHeaders,
                clientName = playbackData.streamClient,
                expiresInSeconds = playbackData.streamExpiresInSeconds,
                representation = representation,
            )
            return@withStreamRepresentationLock dataSpec.withResolvedStream(stream)
        }
    }

    private fun createRenderersFactory(gaplessOffloadAllowed: Boolean): DefaultRenderersFactory {
        if (ENABLE_FFMETADATAEX) {
            return object : NextRenderersFactory(this@MusicService) {
                override fun buildAudioSink(
                    context: Context,
                    pcmEncodingRestrictionLifted: Boolean,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink? {
                    return DefaultAudioSink.Builder(this@MusicService)
                        .setPcmEncodingRestrictionLifted(pcmEncodingRestrictionLifted)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessorChain(
                            DefaultAudioSink.DefaultAudioProcessorChain(
                                emptyArray(),
                                SilenceSkippingAudioProcessor(),
                                SonicAudioProcessor()
                            )
                        )
                        .setAudioOffloadSupportProvider(
                            MyAudioOffloadSupportProvider(
                                DefaultAudioOffloadSupportProvider(context),
                                !gaplessOffloadAllowed
                            )
                        )
                        .build()
                }
            }
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(audioDecoder)
        } else {
            return object : DefaultRenderersFactory(this) {
                override fun buildAudioSink(
                    context: Context,
                    pcmEncodingRestrictionLifted: Boolean,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink? {
                    return DefaultAudioSink.Builder(this@MusicService)
                        .setPcmEncodingRestrictionLifted(pcmEncodingRestrictionLifted)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessorChain(
                            DefaultAudioSink.DefaultAudioProcessorChain(
                                emptyArray(),
                                SilenceSkippingAudioProcessor(),
                                SonicAudioProcessor()
                            )
                        )
                        .setAudioOffloadSupportProvider(
                            MyAudioOffloadSupportProvider(
                                DefaultAudioOffloadSupportProvider(context),
                                !gaplessOffloadAllowed
                            )
                        )
                        .build()
                }
            }
        }
    }


// Misc

    fun updateNotification() {
        mediaSession.setCustomLayout(
            listOf(
                CommandButton.Builder(ICON_UNDEFINED)
                    .setDisplayName(getString(if (queueBoard.value.getCurrentQueue()?.shuffled == true) R.string.action_shuffle_off else R.string.action_shuffle_on))
                    .setSessionCommand(CommandToggleShuffle)
                    .setCustomIconResId(if (player.shuffleModeEnabled) R.drawable.shuffle_on else R.drawable.shuffle_off)
                    .build(),
                CommandButton.Builder(ICON_UNDEFINED)
                    .setDisplayName(
                        getString(
                            when (player.repeatMode) {
                                REPEAT_MODE_OFF -> R.string.repeat_mode_off
                                REPEAT_MODE_ONE -> R.string.repeat_mode_one
                                REPEAT_MODE_ALL -> R.string.repeat_mode_all
                                else -> throw IllegalStateException()
                            }
                        )
                    )
                    .setCustomIconResId(
                        when (player.repeatMode) {
                            REPEAT_MODE_OFF -> R.drawable.repeat_off
                            REPEAT_MODE_ONE -> R.drawable.repeat_one
                            REPEAT_MODE_ALL -> R.drawable.repeat_on
                            else -> throw IllegalStateException()
                        }
                    )
                    .setSessionCommand(CommandToggleRepeatMode)
                    .build(),
                CommandButton.Builder(if (currentSong.value?.song?.liked == true) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                    .setDisplayName(getString(if (currentSong.value?.song?.liked == true) R.string.action_remove_like else R.string.action_like))
                    .setSessionCommand(CommandToggleLike)
                    .setEnabled(currentSong.value != null)
                    .build(),
                CommandButton.Builder(CommandButton.ICON_RADIO)
                    .setDisplayName(getString(R.string.start_radio))
                    .setSessionCommand(CommandToggleStartRadio)
                    .setEnabled(currentSong.value != null)
                    .build()
            )
        )
    }

    private fun clearPlaybackReconnectWait() {
        if (!verifyPlaybackReconnectIntent) return
        playbackNetworkRecovery.clear()
        waitingForNetworkConnection.value = false
    }

    private fun waitOnNetworkError() {
        waitingForNetworkConnection.value = true
        Toast.makeText(this@MusicService, getString(R.string.wait_to_reconnect), Toast.LENGTH_LONG).show()
    }

    fun skipOnError() {
        // A delayed error while the user is paused is not a new Play/Next command.
        // Keep the exact occurrence, position and pause intent; do not prepare a source.
        if (!player.playWhenReady) return
        /**
         * Auto skip to the next media item on error.
         *
         * To prevent a "runaway diesel engine" scenario, force the user to take action after
         * too many errors come up too quickly. Pause to show player "stopped" state
         */
        consecutivePlaybackErr += 2
        val nextWindowIndex = player.nextMediaItemIndex

        if (consecutivePlaybackErr <= MAX_PLAYER_CONSECUTIVE_ERR && nextWindowIndex != C.INDEX_UNSET) {
            player.seekTo(nextWindowIndex, C.TIME_UNSET)
            player.prepare()
            player.play()

            Toast.makeText(this@MusicService, getString(R.string.err_play_next_on_error), Toast.LENGTH_SHORT).show()
            return
        }

        player.pause()
        Toast.makeText(this@MusicService, getString(R.string.err_stop_on_too_many_errors), Toast.LENGTH_LONG).show()
        consecutivePlaybackErr = 0
    }

    /**
     * Drops the refused stream url for [mediaId] and re-prepares so it resolves again, skipping the
     * client that just failed.
     *
     * @return true if a retry was started, false once the song has used up its attempts
     */
    private fun refreshStreamAndRetry(mediaId: String): Boolean {
        val attempts = streamRefreshes.getOrDefault(mediaId, 0)
        if (attempts >= MAX_STREAM_REFRESHES) {
            Log.w(TAG, "stream for $mediaId still refused after $attempts refreshes, giving up")
            return false
        }
        streamRefreshes[mediaId] = attempts + 1

        val failedStream = songUrlCache.invalidateForRetry(mediaId)
        if (failedStream?.clientName == "WEB_REMIX") {
            YTPlayerUtils.markWebRemixFailed(mediaId)
        }
        Log.w(TAG, "stream for $mediaId refused on ${failedStream?.clientName}, resolving again")

        player.prepare()
        return true
    }

    fun stopOnError() {
        player.pause()
        Toast.makeText(this@MusicService, getString(R.string.err_stop_on_error), Toast.LENGTH_LONG).show()
    }

    /**
     * Read the current song and the upcoming queue entries from the player and publish them for the
     * lyrics fetch coroutine. Called on each track transition; the player is read synchronously here
     * because onMediaItemTransition runs before currentMediaMetadata is updated in onEvents.
     */
    private fun updateLyricsFetchTargets() {
        val mediaItemCount = player.mediaItemCount
        val currentIndex = player.currentMediaItemIndex
        if (currentIndex !in 0 until mediaItemCount) {
            lyricsFetchTargets.value = LyricsFetchTargets(null, emptyList())
            return
        }
        val current = player.getMediaItemAt(currentIndex).metadata
        val upcoming = ((currentIndex + 1) until mediaItemCount)
            .mapNotNull { player.getMediaItemAt(it).metadata }
        lyricsFetchTargets.value = LyricsFetchTargets(current, upcoming)
    }


// Player overrides

    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)

        val sourceFailure = if (verifyPlaybackReconnectIntent) terminalMediaSourceFailure(error) else null
        if (verifyPlaybackReconnectIntent) {
            if (playbackNetworkRecovery.defer(
                    sourceFailure, isNetworkConnected.value, player.networkRecoveryWindowUid(), player.playWhenReady,
                )
            ) {
                waitOnNetworkError()
                return
            }
            waitingForNetworkConnection.value = false
        } else {
            val isConnectionError = (error.cause?.cause as? PlaybackException)?.errorCode ==
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            if (!isNetworkConnected.value || isConnectionError) {
                waitOnNetworkError()
                return
            }
        }

        // googlevideo hands out urls that pass validation and are then refused partway through the
        // track, so the player is the first thing that learns a client's url is no good. Report it
        // back and resolve again against a different client rather than dropping the song.
        val responseCode = (error.cause as? InvalidResponseCodeException)?.responseCode
        val mediaId = player.currentMediaItem?.mediaId
        if (responseCode in RETRYABLE_STREAM_RESPONSE_CODES && mediaId != null &&
            (!verifyPlaybackReconnectIntent || (isNetworkConnected.value && sourceFailure != MediaSourceFailure.RESTRICTED)) &&
            refreshStreamAndRetry(mediaId)
        ) {
            return
        }

        if (dataStore.get(SkipOnErrorKey, false)) {
            skipOnError()
        } else {
            stopOnError()
        }

        Toast.makeText(
            this@MusicService,
            getString(playbackErrorMessageResource(error)),
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (BuildConfig.LISTENING_COMMITTED_PREFIX) updatePrefixSampling(isPlaying)
        if (!isPlaying) {
            queueBoard.value.syncCurrentPosition()
        } else {
            val deferred = pendingRadioStart
            pendingRadioStart = null
            deferred?.invoke()
        }
        super.onIsPlayingChanged(isPlaying)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        super.onMediaItemTransition(mediaItem, reason)
        clearPlaybackReconnectWait()
        playbackNetworkWitness.clear()
        witnessPeriod = null
        repeatReshuffler.invalidate()
        radioLoadJob?.cancel()
        // +2 when and error happens, and -1 when transition. Thus when error, number increments by 1, else doesn't change
        if (consecutivePlaybackErr > 0) {
            consecutivePlaybackErr--
        }

        updateLyricsFetchTargets()
        // A song that got playing again starts with a full budget next time it comes round.
        mediaItem?.mediaId?.let { streamRefreshes.remove(it) }

        if (player.isPlaying && reason == MEDIA_ITEM_TRANSITION_REASON_SEEK) {
            player.prepare()
            player.play()
        }

        // A restored IDLE timeline must not make a radio request just by opening the UI.
        // On first actual playback the item may be unchanged, so defer (and revalidate)
        // that one request rather than waiting for another transition that may never come.
        pendingRadioStart = null
        val board = queueBoard.value
        val q = board.getCurrentQueue()
        val playlistId = q?.playlistId
        if (q != null && playlistId != null && q.getSize() > 1 &&
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
            player.mediaItemCount - player.currentMediaItemIndex <= 5 && dataStore.get(AutoLoadMoreKey, true)
        ) {
            val selection = board.selectionRevision
            val songCount = q.getSize()
            val index = player.currentMediaItemIndex
            fun current() = qbInit.value && queueBoard.value === board && board.getCurrentQueue() === q &&
                board.selectionRevision == selection && q.playlistId == playlistId && q.getSize() == songCount &&
                player.currentMediaItemIndex == index && player.playbackState != STATE_IDLE
            val request: () -> Unit = {
                if (current() && dataStore.get(AutoLoadMoreKey, true)) {
                    radioLoadJob = scope.launch(SilentHandler) {
                        if (!current()) return@launch
                        val items = YouTubeQueue(WatchEndpoint(playlistId, null)).nextPage()
                        if (!current()) return@launch
                        q.playlistId = items.takeLast(4).randomOrNull()?.id ?: return@launch
                        board.enqueueEnd(items.drop(1))
                    }
                }
            }
            if (player.playbackState == STATE_IDLE) pendingRadioStart = request else request()
        }

        queueBoard.value.syncCurrentPosition()

        // reshuffle queue when shuffle AND repeat all are enabled
        // no, when repeat mode is on, player does not "STATE_ENDED"
        if (player.currentMediaItemIndex == player.mediaItemCount - 1 &&
            (reason == MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == MEDIA_ITEM_TRANSITION_REASON_SEEK) &&
            player.shuffleModeEnabled && player.repeatMode == REPEAT_MODE_ALL
        ) {
            val board = queueBoard.value
            val queue = board.getCurrentQueue()
            val index = player.currentMediaItemIndex
            if (queue != null) repeatReshuffler.request(isCurrent = {
                qbInit.value && queueBoard.value === board && board.getCurrentQueue() === queue &&
                    player.shuffleModeEnabled && player.repeatMode == REPEAT_MODE_ALL &&
                    player.currentMediaItemIndex == index && index == player.mediaItemCount - 1
            }) {
                board.shuffleCurrent(player.mediaItemCount > 2)
                board.setCurrQueue()
            }
        }

        updateNotification() // also updates when queue changes
    }

    override fun onPlaybackStateChanged(@Player.State playbackState: Int) {
        if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) clearPlaybackReconnectWait()
        if (playbackState == STATE_IDLE || playbackState == Player.STATE_ENDED) repeatReshuffler.invalidate()
        if (playbackState == STATE_IDLE) {
            queuePlaylistId = null
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
            val isBufferingOrReady =
                player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY
            if (isBufferingOrReady && player.playWhenReady) {
                openAudioEffectSession()
            } else {
                closeAudioEffectSession()
                if (!player.playWhenReady) {
                    waitingForNetworkConnection.value = false
                }
            }
        }
        if (events.containsAny(EVENT_TIMELINE_CHANGED, EVENT_POSITION_DISCONTINUITY)) {
            currentMediaMetadata.value = player.currentMetadata
        }
        if (events.contains(EVENT_POSITION_DISCONTINUITY)) {
            queueBoard.value.syncCurrentPosition()
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        super.onPlayWhenReadyChanged(playWhenReady, reason)
        if (!playWhenReady) {
            clearPlaybackReconnectWait()
            repeatReshuffler.invalidate()
        }
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        super.onPositionDiscontinuity(oldPosition, newPosition, reason)
        if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
            repeatReshuffler.invalidate()
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        super.onTimelineChanged(timeline, reason)
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
            playbackNetworkWitness.clear()
            witnessPeriod = null
            repeatReshuffler.invalidate()
            radioLoadJob?.cancel()
        }
    }

    private fun updatePrefixSampling(isPlaying: Boolean) {
        if (!isPlaying) {
            prefixSamples?.cancel()
            prefixSamples = null
            return
        }
        if (retiringHistoryGeneration != null || prefixSamples?.isActive == true) return
        prefixSamples = scope.launch {
            while (isActive) {
                delay(ActiveListeningPrefixes.SAMPLE_INTERVAL_MS)
                if (!player.isPlaying) break
                val active = prefixStatsListener?.activeSessionSnapshot ?: continue
                if (active.startEventTime.mediaPeriodId?.isAd == true) continue
                val window = playbackStatsWindow(active.startEventTime) ?: continue
                activeListeningPrefixes.sample(active.sessionId, window.mediaItem.mediaId,
                    active.startEventTime.realtimeMs, active.playbackStats.totalPlayTimeMs,
                    System.currentTimeMillis(), ZoneId.systemDefault())
            }
        }
    }

    override fun onIdentifiedPlaybackSessionActive(sessionId: String, activationEventTime: AnalyticsListener.EventTime) {
        if (retiringHistoryGeneration != null || activationEventTime.mediaPeriodId?.isAd == true) return
        val window = playbackStatsWindow(activationEventTime) ?: return
        activeListeningPrefixes.activate(sessionId, window.mediaItem.mediaId, activationEventTime.realtimeMs)
    }

    override fun onIdentifiedPlaybackStatsReady(
        sessionId: String, startEventTime: AnalyticsListener.EventTime, playbackStats: PlaybackStats,
    ) {
        val window = playbackStatsWindow(startEventTime)
        val occurrence = activeListeningPrefixes.complete(sessionId, window?.mediaItem?.mediaId) ?: return
        if (window != null) acceptCompletedPlaybackStats(startEventTime, playbackStats, window, occurrence)
    }

    override fun onPlaybackStatsReady(eventTime: AnalyticsListener.EventTime, playbackStats: PlaybackStats) {
        val window = playbackStatsWindow(eventTime) ?: return
        acceptCompletedPlaybackStats(eventTime, playbackStats, window, null)
    }

    private fun acceptCompletedPlaybackStats(
        eventTime: AnalyticsListener.EventTime, playbackStats: PlaybackStats, window: Timeline.Window,
        occurrence: ActiveListeningPrefixes.Occurrence?,
    ) {
        val mediaItem = window.mediaItem
        val explicitExit = explicitListeningExits.take(window.uid)
        val retiring = retiringHistoryGeneration
        val endedAtEpochMs = System.currentTimeMillis()
        val accepted = listeningCompletionWriter.submit(
            measuredListeningFromPlaybackStats(
                eventTime, playbackStats, window, occurrence, explicitExit, endedAtEpochMs,
                generationFallback = { retiring ?: database.listeningHistoryGeneration() },
            ),
            occurrence?.ticket,
        )
        // Release can deliver the final local measurement after the service scope is cancelled.
        // Do not start a remote history request for that path.
        if (retiring != null) return
        offloadScope.launch {
            val completion = accepted.await() ?: return@launch
            if (completion.countsAsHistory) {
                // TODO: support playlist id
                val hasPhysicalFile = mediaItem.metadata?.localPath?.let(::File)?.exists() == true ||
                    downloadUtil.localMgr.getFilePathIfExists(mediaItem.mediaId) != null
                val isCompletedDownload = downloadUtil.isDownloadCompleted(mediaItem.mediaId)
                val ytHist = mediaItem.metadata?.isLocal != true &&
                    !hasPhysicalFile &&
                    !isCompletedDownload &&
                    !dataStore.get(PauseRemoteListenHistoryKey, false)
                if (SERVICE_DEBUG) Log.d(TAG, "Trying to register remote history: $ytHist")
                if (ytHist) {
                    val metaResult = YTPlayerUtils.playerResponseForMetadata(mediaItem.mediaId, null)
                    val response = metaResult.getOrNull()
                    if (SERVICE_DEBUG) Log.d(
                        TAG,
                        "History meta: success=${metaResult.isSuccess}" +
                            (metaResult.exceptionOrNull()?.let { " err=${it.javaClass.simpleName}" } ?: "") +
                            " playability=${response?.playabilityStatus?.status}" +
                            " hasTracking=${response?.playbackTracking != null}" +
                            " hasVideostats=${response?.playbackTracking?.videostatsPlaybackUrl != null}" +
                            " loggedIn=${YouTube.cookie != null}"
                    )
                    val playbackUrl = response?.takeIf { it.videoDetails?.videoId == mediaItem.mediaId }
                        ?.playbackTracking?.videostatsPlaybackUrl?.baseUrl
                    playbackUrl?.let {
                        YouTube.registerPlayback(null, playbackUrl)
                            .onFailure { Log.w(TAG, "History registration failed: ${it.javaClass.simpleName}") }
                    }
                }
            }
        }
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        repeatReshuffler.invalidate()
        updateNotification()
        offloadScope.launch {
            dataStore.edit { settings ->
                settings[RepeatModeKey] = repeatMode
            }
        }
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        repeatReshuffler.invalidate()
        val q = queueBoard.value.getCurrentQueue()
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(player.mediaItemCount))
        if (q == null || q.shuffled == shuffleModeEnabled) return
        triggerShuffle()
    }


    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) {
        // FG keep alive
        if (player.isPlaying || !dataStore.get(KeepAliveKey, false)) {
            super.onUpdateNotification(session, startInForegroundRequired)
        }
    }

    fun startSleepTimer(minute: Int, fadeEnabled: Boolean, fadeDurationSeconds: Int) {
        sleepTimer.fadeEnabled = fadeEnabled
        sleepTimer.fadeDurationMs = fadeDurationSeconds * 1000L
        sleepTimer.start(minute)
    }

    override fun onDestroy() {
        playbackNetworkWitness.clear()
        if (SERVICE_DEBUG) Log.i(TAG, "Terminating MusicService.")
        if (::mediaLibrarySessionCallback.isInitialized) mediaLibrarySessionCallback.cancelPendingRequests()
        if (::database.isInitialized) retiringHistoryGeneration = database.listeningHistoryGeneration()
        serviceJob.cancel()
        // Unregister before deInitQueue: cancelling the collector leaves the ConnectivityManager
        // callback registered. isInitialized guards a teardown before onCreate's async init assigned it.
        if (::connectivityObserver.isInitialized) {
            connectivityObserver.unregister()
        }
        // deInitQueue reads player.currentPosition, so it must run before the player is released.
        try {
            deInitQueue()
        } catch (error: Exception) {
            reportException(error)
        } finally {
            queueBoard.value.retire()
        }
        if (queueSaverDelegate.isInitialized()) {
            runBlocking(Dispatchers.IO) {
                try { queueSaver.close() } catch (error: Exception) { reportException(error) }
            }
        }

        mediaSession.player.stop()
        mediaSession.release()
        mediaSession.player.release()
        activeListeningPrefixes.retire()
        prefixStatsListener = null
        super.onDestroy()
        if (SERVICE_DEBUG) Log.i(TAG, "Terminated MusicService.")
    }

    override fun onBind(intent: Intent?) = super.onBind(intent) ?: binder

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (SERVICE_DEBUG) Log.i(TAG, "onTaskRemoved called")
        if (dataStore.get(StopMusicOnTaskClearKey, DEFAULT_STOP_MUSIC_ON_TASK_CLEAR) && !dataStore.get(KeepAliveKey, false)) {
            if (SERVICE_DEBUG) Log.i(TAG, "onTaskRemoved kill")
            pauseAllPlayersAndStopSelf()
        } else {
            if (SERVICE_DEBUG) Log.i(TAG, "onTaskRemoved def")
            super.onTaskRemoved(rootIntent)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = mediaSession

    inner class MusicBinder : Binder() {
        val service: MusicService
            get() = this@MusicService
    }

    companion object {
        const val ROOT = "root"
        const val SONG = "song"
        const val ARTIST = "artist"
        const val ALBUM = "album"
        const val PLAYLIST = "playlist"
        const val SEARCH = "search"

        const val CHANNEL_ID = "music_channel_01"
        const val CHANNEL_NAME = "fgs_workaround"
        const val NOTIFICATION_ID = 888
        const val ERROR_CODE_NO_STREAM = 1000001
        const val CHUNK_LENGTH = 512 * 1024L

        /** Stream url resolutions allowed per song before a refused stream is treated as fatal. */
        const val MAX_STREAM_REFRESHES = 5
        private val RETRYABLE_STREAM_RESPONSE_CODES = setOf(403, 404, 410, 416)

        const val COMMAND_GET_BINDER = "GET_BINDER"
    }
}

class MyAudioOffloadSupportProvider(
    private val default: DefaultAudioOffloadSupportProvider,
    private val disableGaplessOffload: Boolean
) : DefaultAudioSink.AudioOffloadSupportProvider by default {
    override fun getAudioOffloadSupport(
        format: Format,
        audioAttributes: AudioAttributes
    ): AudioOffloadSupport {
        val defaultResult = default.getAudioOffloadSupport(format, audioAttributes)
        val audioOffloadSupport = AudioOffloadSupport.Builder()
        return audioOffloadSupport
            .setIsFormatSupported(defaultResult.isFormatSupported)
            .setIsGaplessSupported(defaultResult.isGaplessSupported && !disableGaplessOffload)
            .setIsSpeedChangeSupported(defaultResult.isSpeedChangeSupported)
            .build()
    }
}
