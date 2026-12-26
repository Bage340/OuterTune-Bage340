package com.dd3boh.outertune.playback

import android.content.ContentResolver
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Handler
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import android.widget.Toast.LENGTH_SHORT
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AudioQuality
import com.dd3boh.outertune.constants.AudioQualityKey
import com.dd3boh.outertune.constants.DOWNLOAD_DEBUG
import com.dd3boh.outertune.constants.DownloadExtraPathKey
import com.dd3boh.outertune.constants.DownloadOnWifiOnlyKey
import com.dd3boh.outertune.constants.DownloadParallelismKey
import com.dd3boh.outertune.constants.DownloadPathKey
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.FormatEntity
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.di.AppModule.PlayerCache
import com.dd3boh.outertune.di.DownloadCache
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.lyrics.DownloadedLyricsDiscovery
import com.dd3boh.outertune.lyrics.LyricsHelper
import com.dd3boh.outertune.playback.downloadManager.DownloadDirectoryManagerOt
import com.dd3boh.outertune.playback.downloadManager.DownloadManagerOt
import com.dd3boh.outertune.utils.YTPlayerUtils
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.dlCoroutine
import com.dd3boh.outertune.utils.enumPreference
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.reportException
import com.dd3boh.outertune.utils.scanners.fileFromUri
import com.dd3boh.outertune.utils.scanners.uriListFromString
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.SongItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadUtil @Inject constructor(
    @ApplicationContext private val context: Context,
    val database: MusicDatabase,
    val databaseProvider: DatabaseProvider,
    @DownloadCache val downloadCache: SimpleCache,
    @PlayerCache val playerCache: SimpleCache,
    private val lyricsHelper: LyricsHelper,
) {
    val TAG = DownloadUtil::class.simpleName.toString()

    private val connectivityManager = context.getSystemService<ConnectivityManager>()!!
    private val audioQuality by enumPreference(context, AudioQualityKey, AudioQuality.AUTO)
    private val songUrlCache = StreamUrlCache()
    private val reservedDownloadIds = ConcurrentHashMap.newKeySet<String>()
    private val downloadScope = CoroutineScope(dlCoroutine)
    private val registryMutex = Mutex()
    internal val terminalFailures = DownloadTerminalFailures()
    private val downloadStartObserver = DownloadStartObserver { mediaId ->
        downloadScope.launch {
            try {
                val metadata = database.song(mediaId).first()?.toMediaMetadata()
                if (metadata != null) lyricsHelper.refreshAutomatically(metadata)
                else Log.w(TAG, "Unable to refresh download lyrics: metadata unavailable")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                reportException(error)
            }
        }
    }
    private val dataSourceFactory = trackStreamCacheUse(createDownloadSourceFactory(), playerCache, downloadCache)

    private fun createDownloadSourceFactory(): DataSource.Factory = ResolvingDataSource.Factory(
        CacheDataSource.Factory()
            .setCache(playerCache)
            .setUpstreamDataSourceFactory(
                checkedDownloadHttpFactory(OkHttpDataSource.Factory(
                    OkHttpClient.Builder()
                        .proxy(YouTube.proxy)
                        .addNetworkInterceptor { chain ->
                            val response = chain.proceed(chain.request())
                            if (response.code in RETRYABLE_STREAM_RESPONSE_CODES) {
                                songUrlCache.invalidateUrl(chain.request().url.toString())?.let { rejected ->
                                    Log.w(TAG, "Invalidated rejected ${rejected.clientName} download stream: HTTP ${response.code}")
                                }
                            }
                            response
                        }
                        .build()
                )
                    .setTransferListener(DownloadTransferMetrics()))
            )
    ) { dataSpec ->
        val mediaId = dataSpec.key ?: error("No media id")
        withStreamRepresentationLock(mediaId) {
            val caches = listOf(playerCache, downloadCache)
            val legacyFormat = runBlocking { database.format(mediaId).first() }
            val pinned = cachedStreamRepresentation(mediaId, caches, legacyFormat)
            if (pinned != null) pinStreamRepresentation(mediaId, caches, pinned, legacyFormat, recordContentLength = true)
            val contentLength = playerCache.getContentMetadata(mediaId)
                .get(ContentMetadata.KEY_CONTENT_LENGTH, -1L)
            val cachedRangeLength = requiredCachedStreamLength(dataSpec.length, dataSpec.position, contentLength)
            if (cachedRangeLength != null && playerCache.isCached(mediaId, dataSpec.position, cachedRangeLength)) {
                return@withStreamRepresentationLock dataSpec
            }

            songUrlCache[mediaId]?.let { cachedStream ->
                val representation = cachedStream.representation
                if (representation == null || (pinned != null && !compatibleStreamRepresentations(pinned, representation))) {
                    songUrlCache.invalidate(mediaId)
                } else {
                    pinStreamRepresentation(mediaId, caches, representation, legacyFormat, recordContentLength = true)
                    return@withStreamRepresentationLock dataSpec.withResolvedDownloadStream(cachedStream, pinnedStreamContentLength(playerCache, mediaId).takeIf { it > 0 })
                }
            }

            val playbackData = runBlocking(Dispatchers.IO) {
                YTPlayerUtils.playerResponseForPlaybackWithRetry(
                    mediaId,
                    audioQuality = audioQuality,
                    connectivityManager = connectivityManager,
                    rejectedClient = songUrlCache.rejectedClient(mediaId),
                    requiredItag = pinned?.itag,
                )
            }.getOrThrow()
            val format = playbackData.format
            val representation = CachedStreamRepresentation(format.itag, canonicalStreamMimeType(format.mimeType), format.contentLength)
            pinStreamRepresentation(mediaId, caches, representation, legacyFormat, recordContentLength = true)

            format.contentLength?.let { contentLength ->
                database.query {
                    upsert(
                        FormatEntity(
                            id = mediaId,
                            itag = format.itag,
                            mimeType = format.mimeType.substringBefore(";"),
                            codecs = format.mimeType.substringAfter("codecs=", "").removeSurrounding("\""),
                            bitrate = format.bitrate,
                            sampleRate = format.audioSampleRate,
                            contentLength = contentLength,
                            loudnessDb = playbackData.audioConfig?.loudnessDb,
                            playbackTrackingUrl = playbackData.playbackTracking?.videostatsPlaybackUrl?.baseUrl
                        )
                    )
                }
            }

            val stream = songUrlCache.put(
                mediaId = mediaId,
                // Reuse the validated URL; Media3 supplies the HTTP Range for initial/resumed reads.
                url = playbackData.streamUrl,
                requestHeaders = playbackData.streamHeaders,
                clientName = playbackData.streamClient,
                expiresInSeconds = playbackData.streamExpiresInSeconds,
                representation = representation,
            )
            dataSpec.withResolvedDownloadStream(stream, pinnedStreamContentLength(playerCache, mediaId).takeIf { it > 0 })
        }
    }
    val downloadNotificationHelper = DownloadNotificationHelper(context, ExoDownloadService.CHANNEL_ID)
    val downloadManager: DownloadManager =
        DownloadManager(context, DefaultDownloadIndex(databaseProvider),
            downloadStartFactory(downloadCache, dataSourceFactory, downloadStartObserver)).apply {
            addListener(downloadStartObserver)
            maxParallelDownloads = context.dataStore.get(DownloadParallelismKey, 1).coerceIn(1, 3)
            requirements = downloadRequirements(context.dataStore.get(DownloadOnWifiOnlyKey, true))
            addListener(
                ExoDownloadService.TerminalStateNotificationHelper(
                    context = context,
                    notificationHelper = downloadNotificationHelper,
                    nextNotificationId = ExoDownloadService.NOTIFICATION_ID + 1
                )
            )
        }
    val downloads = MutableStateFlow<Map<String, LocalDateTime>>(emptyMap())
    private val downloadManagementRevision = MutableStateFlow(0L)
    internal val downloadManagementChanges = downloadManagementRevision.asStateFlow()
    private val downloadManagementMutex = Mutex()
    private val downloadManagementOwner by lazy {
        Handler(downloadManager.applicationLooper).asCoroutineDispatcher("download management").immediate
    }

    var localMgr = DownloadDirectoryManagerOt(
        context,
        context.dataStore.get(DownloadPathKey, "").toUri(),
        uriListFromString(context.dataStore.get(DownloadExtraPathKey, ""))
    )
    val downloadMgr = DownloadManagerOt(localMgr)
    var isProcessingDownloads = MutableStateFlow(false)

    fun getDownload(songId: String): Flow<LocalDateTime?> = downloads.map { it[songId] }

    fun isDownloadCompleted(songId: String): Boolean = try {
        downloadManager.downloadIndex.getDownload(songId)?.let { hasCompleteDownloadCache(downloadCache, it) } == true
    } catch (exception: IOException) {
        Log.w(TAG, "Unable to read download state: ${exception.javaClass.simpleName}")
        false
    }

    internal fun boundedOfflinePlayback(songId: String): BoundedDownloadPlayback? = try {
        downloadManager.downloadIndex.getDownload(songId)?.let { boundedDownloadPlayback(downloadCache, it, songId) }
    } catch (_: IOException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: SecurityException) {
        null
    }

    internal fun isBoundedOfflinePlaybackCurrent(proof: BoundedDownloadPlayback): Boolean = try {
        val latest = downloadManager.downloadIndex.getDownload(proof.mediaId)
        latest != null && latest.state == Download.STATE_COMPLETED && isSameIndexedDownload(proof.indexed, latest) &&
            latest.updateTimeMs == proof.indexed.updateTimeMs && latest.contentLength == proof.indexed.contentLength &&
            downloadCache.getContentMetadata(proof.mediaId) == proof.metadata
    } catch (_: IOException) {
        false
    } catch (_: IllegalStateException) {
        false
    } catch (_: SecurityException) {
        false
    }

    fun download(songs: List<MediaMetadata>) {
        val metadata = songs.distinctBy { it.id }.associateBy { it.id }
        queueEligibleDownloads(songs.map { DownloadCandidate(it.id, it.title, isLocal = it.isLocal) }) { id ->
            insert(metadata.getValue(id))
        }
    }

    internal suspend fun downloadedLyricsCandidates(): DownloadedLyricsDiscovery = withContext(Dispatchers.IO) {
        val owner = currentCoroutineContext()
        val ids = linkedSetOf<String>()
        downloadManager.downloadIndex.getDownloads(Download.STATE_COMPLETED).use { cursor ->
            while (true) {
                owner.ensureActive()
                if (!cursor.moveToNext()) break
                val indexed = cursor.download
                if (hasCompleteDownloadCache(downloadCache, indexed)) ids += indexed.request.id
            }
        }
        val storage = localMgr
        val preview = BuildConfig.FLAVOR.startsWith("preview")
        var externalIncomplete = false
        if (preview) {
            // The folder scanner can carry fresh positives from readable roots without
            // treating an inaccessible root as empty. This action never reconciles Room.
            val scan = storage.refreshIndependentPreviewFolders { owner.ensureActive() }
            externalIncomplete = scan == null || !scan.complete || localMgr !== storage
            if (scan != null && localMgr === storage) {
                for (id in scan.verifiedFiles.keys) {
                    owner.ensureActive()
                    ids.add(id)
                }
            }
        } else {
            for (id in storage.getAvailableFiles(useCache = false, checkActive = { owner.ensureActive() }).keys) {
                owner.ensureActive()
                ids.add(id)
            }
        }
        val songs = ArrayList<MediaMetadata>()
        for (id in ids) {
            owner.ensureActive()
            val song = database.song(id).first()?.takeUnless { it.song.isLocal } ?: continue
            songs.add(song.toMediaMetadata())
        }
        DownloadedLyricsDiscovery(songs, externalDiscoveryIncomplete = externalIncomplete)
    }

    internal suspend fun prepareDownloadedLyricsCandidate(song: MediaMetadata): MediaMetadata? =
        withContext(Dispatchers.IO) {
            val owner = currentCoroutineContext()
            owner.ensureActive()
            val indexed = downloadManager.downloadIndex.getDownload(song.id)
            val completeCache = indexed != null && hasCompleteDownloadCache(downloadCache, indexed)
            val storage = localMgr
            val external = try {
                storage.getValidatedFilePathIfExists(song.id)
            } catch (unavailable: IOException) {
                if (!completeCache) throw unavailable
                null
            } catch (unavailable: SecurityException) {
                if (!completeCache) throw unavailable
                null
            }

            owner.ensureActive()
            if (localMgr !== storage) {
                if (!completeCache) throw IOException("Download folders changed during lyrics synchronization")
                return@withContext song.copy(localPath = null)
            }
            if (!completeCache && external == null) return@withContext null
            // Only a freshly validated, directly readable download can identify a
            // disk sidecar. Opaque SAF references still permit media lookup, not raw paths.
            song.copy(localPath = external?.let(::readableLyricsAudioPath))
        }

    private fun readableLyricsAudioPath(uri: Uri): String? {
        return try {
            val file = when (uri.scheme) {
                ContentResolver.SCHEME_FILE -> {
                    val raw = uri.path ?: return null
                    val direct = File(raw)
                    if (direct.isAbsolute) direct else File(URI(uri.toString()))
                }
                ContentResolver.SCHEME_CONTENT -> {
                    // A single document doesn't grant neighboring files. Only map a
                    // validated tree child, and keep the canonical result inside that tree.
                    if (!DocumentsContract.isTreeUri(uri)) return null
                    val authority = uri.authority ?: return null
                    val treeUri = DocumentsContract.buildTreeDocumentUri(authority, DocumentsContract.getTreeDocumentId(uri))
                    val root = fileFromUri(context, treeUri) ?: return null
                    val child = fileFromUri(context, uri) ?: return null
                    child.takeIf { it.path.startsWith(root.path.trimEnd(File.separatorChar) + File.separator) }
                }
                else -> null
            }
            file?.takeIf { it.isAbsolute && it.isFile && it.canRead() }?.absolutePath
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: URISyntaxException) {
            null
        }
    }

    suspend fun isDownloadAvailable(songId: String, refreshExternalIndex: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val indexed = downloadManager.downloadIndex.getDownload(songId)
        if (indexed != null && hasCompleteDownloadCache(downloadCache, indexed)) return@withContext true
        if (!refreshExternalIndex) return@withContext localMgr.getValidatedFilePathIfExists(songId) != null
        // A live readable index entry is sufficient. If the file was moved/remounted, refresh
        // once before enabling Download, without rescanning every directory for a ready track.
        val indexedFile = try {
            localMgr.getValidatedFilePathIfExists(songId)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
        if (indexedFile != null) return@withContext true
        localMgr.getAvailableFiles(false)
        localMgr.getValidatedFilePathIfExists(songId) != null
    }

    suspend fun currentDownloadIndexState(songId: String): Int? = withContext(Dispatchers.IO) {
        downloadManager.downloadIndex.getDownload(songId)?.state
    }

    fun download(song: MediaMetadata) {
        download(listOf(song))
    }

    fun download(song: SongEntity) {
        queueEligibleDownloads(listOf(DownloadCandidate(song.id, song.title, isLocal = song.isLocal))) { insert(song) }
    }

    fun setDownloadParallelism(value: Int) {
        downloadManager.maxParallelDownloads = value.coerceIn(1, 3)
    }

    // Resolve each visible ID once; a configured folder's unavailability cannot prove that
    // an unindexed file does not exist. Established ready files still overrule a missing folder.
    private fun readManagementStorage(): (String) -> DownloadExternalAvailability {
        val directories = localMgr
        val absence = lazy(LazyThreadSafetyMode.NONE) {
            inspectDownloadExternalAvailability {
                directories.ensureDirectoriesReadable()
                false
            }
        }
        return { id ->
            val file = inspectDownloadExternalAvailability { directories.getValidatedFilePathIfExists(id) != null }
            if (file == DownloadExternalAvailability.ABSENT) absence.value else file
        }
    }

    /** Only inspect the displayed candidates, without a rescan or any library/cache writes. */
    internal suspend fun readyOfflinePlaylistIds(candidates: Set<String>): Set<String> = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) return@withContext emptySet()
        val scope = currentCoroutineContext()
        val storage = readManagementStorage()
        val complete = mutableSetOf<String>()
        downloadManager.downloadIndex.getDownloads(Download.STATE_COMPLETED).use { cursor ->
            while (cursor.moveToNext()) {
                scope.ensureActive()
                val entry = cursor.download
                val id = entry.request.id
                if (id in candidates && hasCompleteDownloadCache(downloadCache, entry)) complete += id
            }
        }
        candidates.filterTo(linkedSetOf()) { id ->
            scope.ensureActive()
            id in complete || isOfflineDownloadReady(storage(id), completeInternalCache = false)
        }
    }

    internal suspend fun downloadManagementItems(onlyIds: Set<String>?): List<DownloadManagementItem> {
        // The application thread's snapshot keeps the actual request instance used by Media3.
        // Persisted/index copies cannot be passed to the conditional stop command.
        val current = withContext(downloadManagementOwner) {
            downloadManager.currentDownloads.associateBy { it.request.id }
        }
        return withContext(Dispatchers.IO) {
            val storage = readManagementStorage()
            val indexed = linkedMapOf<String, Download>()
            downloadManager.downloadIndex.getDownloads().use { cursor ->
                while (cursor.moveToNext()) {
                    val entry = cursor.download
                    val id = entry.request.id
                    if (onlyIds == null || id in onlyIds) indexed[id] = entry
                }
            }
            val recorded = database.downloadedOrQueuedSongs().first().associateBy { it.id }
            val relevant = indexed.keys + recorded.keys.filter { onlyIds == null || it in onlyIds }
            relevant.mapNotNull { id ->
                val entry = indexed[id]
                val external = storage(id)
                val localReady = external == DownloadExternalAvailability.AVAILABLE
                val coverage = if (!localReady && entry != null) observeDownloadCacheCoverage(downloadCache, entry)
                    else DownloadCacheCoverage.UNKNOWN
                val status = downloadManagementStatusForStorage(entry?.state, entry?.stopReason ?: 0, external,
                    coverage == DownloadCacheCoverage.COMPLETE)
                    ?: return@mapNotNull null
                val name = recorded[id]?.song?.title
                    ?: entry?.request?.data?.decodeToString()?.takeIf(String::isNotBlank)
                    ?: id
                DownloadManagementItem(
                    id, name, status,
                    if (localReady) null else entry?.bytesDownloaded?.takeIf { it >= 0 },
                    if (localReady) null else entry?.contentLength?.takeIf { it > 0 },
                    if (BuildConfig.FLAVOR.startsWith("preview") && entry != null && isWitnessRequest(id, entry))
                        DownloadCacheSelection(entry) else null,
                    external = external,
                    indexedSnapshot = entry,
                    pauseWitness = current[id]?.takeIf {
                        entry != null && isSameIndexedDownload(entry, it) &&
                            isDownloadManagementActionAllowed(DownloadManagementAction.PAUSE, it.state, it.stopReason)
                    },
                    terminalFailure = if (status == DownloadManagementStatus.FAILED && entry != null) {
                        terminalFailures.get(entry)
                    } else null,
                    finishMissingRange = entry != null && isFinishableDownload(id, entry) &&
                        external == DownloadExternalAvailability.ABSENT && coverage == DownloadCacheCoverage.MISSING,
                    storageEvidence = when {
                        localReady -> DownloadStorageEvidence.VERIFIED_FILE
                        coverage == DownloadCacheCoverage.COMPLETE -> DownloadStorageEvidence.COMPLETE_DOWNLOAD_CACHE
                        entry != null && entry.bytesDownloaded > 0L -> DownloadStorageEvidence.INDEXED_TRANSFER
                        else -> DownloadStorageEvidence.UNKNOWN
                    },
                    downloadedAt = recorded[id]?.song?.dateDownload?.takeIf {
                        status == DownloadManagementStatus.READY && it.isAfter(STATE_DOWNLOADING)
                    },
                    recentUpdateAt = entry?.updateTimeMs?.takeIf { it > 1L }?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDateTime()
                    },
                    durationSeconds = recorded[id]?.song?.duration?.takeIf { it > 0 },
                )
            }.sortedWith(compareBy({ it.status == DownloadManagementStatus.READY }, { it.title }, { it.id }))
        }
    }

    internal suspend fun inspectDownloadCache(id: String, selection: DownloadCacheSelection): DownloadCacheWitness =
        withContext(Dispatchers.IO) {
            if (!BuildConfig.FLAVOR.startsWith("preview")) return@withContext DownloadCacheWitness.Unverified.UNKNOWN
            val index = downloadManager.downloadIndex
            var previousMetadata: ContentMetadata? = null
            inspectCachedDownload(context.filesDir.resolve("download"), readSnapshot = snapshot@{
                val entry = index.getDownload(id) ?: return@snapshot null
                if (!selection.matches(entry) || !isWitnessRequest(id, entry)) return@snapshot null
                val metadata = downloadCache.getContentMetadata(id)
                if (previousMetadata?.let { it != metadata } == true) return@snapshot null
                val total = consistentDownloadCacheEnd(
                    entry.contentLength,
                    metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, -1L),
                    pinnedStreamContentLength(metadata),
                ) ?: return@snapshot null
                val spans = downloadCache.getCachedSpans(id)
                if (downloadCache.getContentMetadata(id) != metadata ||
                    index.getDownload(id)?.let(selection::matches) != true
                ) return@snapshot null
                previousMetadata = metadata
                if (spans.size > DOWNLOAD_WITNESS_MAX_SPANS) {
                    return@snapshot WitnessCacheSnapshot(total, emptyList(), tooManySpans = true)
                }
                WitnessCacheSnapshot(total, spans.map { span ->
                    val file = span.file ?: return@snapshot null
                    if (!span.isCached || span.key != id) return@snapshot null
                    WitnessSpan(span.position, span.length, file, span.lastTouchTimestamp)
                })
            })
        }

    private fun isWitnessRequest(id: String, entry: Download): Boolean {
        val request = entry.request
        return (entry.state == Download.STATE_STOPPED || entry.state == Download.STATE_COMPLETED) &&
            request.id == id && request.customCacheKey == id && request.uri.toString() == id &&
            request.streamKeys.isEmpty() && request.keySetId == null && request.byteRange == null &&
            request.timeRange == null
    }

    private fun isFinishableDownload(id: String, entry: Download): Boolean =
        BuildConfig.FLAVOR.startsWith("preview") && isWitnessRequest(id, entry) &&
            isDownloadManagementActionAllowed(DownloadManagementAction.FINISH, entry.state, entry.stopReason)

    // DownloadIndex owns lifecycle; sample current progress from the same manager without
    // rescanning cache files or starting another worker.
    internal fun downloadManagementActiveBytes(): Map<String, Pair<Long, Long?>> =
        downloadManager.currentDownloads.asSequence()
            .filter { it.state == Download.STATE_DOWNLOADING && it.bytesDownloaded >= 0 }
            .associate { it.request.id to (it.bytesDownloaded to it.contentLength.takeIf { length -> length > 0 }) }

    internal suspend fun manageDownloads(
        action: DownloadManagementAction,
        requested: List<DownloadManagementItem>,
    ): Boolean = withContext(Dispatchers.IO) {
        downloadManagementMutex.withLock {
            var success = true
            val storage = readManagementStorage()
            for (row in requested.distinctBy { it.id }) {
                val id = row.id
                try {
                    // Neither a URI failure nor an old row authorizes network access or changes to
                    // a replacement request. Pause has an additional atomic current-owner check.
                    if (row.action() != action) continue
                    val entry = downloadManager.downloadIndex.getDownload(id) ?: continue
                    if (!isSameIndexedDownload(row.indexedSnapshot, entry) ||
                        !isDownloadManagementActionAllowed(action, entry.state, entry.stopReason) ||
                        !allowsDownloadActionForStorage(action, storage(id))
                    ) continue
                    when (action) {
                        DownloadManagementAction.PAUSE -> {
                            val owner = row.pauseWitness ?: continue
                            withContext(downloadManagementOwner) {
                                downloadManager.setStopReasonIfCurrentActive(owner, DOWNLOAD_MANAGEMENT_PAUSE)
                            }
                        }
                        DownloadManagementAction.RESUME -> {
                            reclaimUnbackedStreamMirror(id, playerCache, downloadCache)
                            DownloadService.sendSetStopReason(
                                context, ExoDownloadService::class.java, id, Download.STOP_REASON_NONE, false,
                            )
                        }
                        DownloadManagementAction.FINISH -> {
                            val shown = row.indexedSnapshot ?: continue
                            if (!DownloadCacheSelection(shown).matches(entry) || !isFinishableDownload(id, entry) ||
                                observeDownloadCacheCoverage(downloadCache, entry) != DownloadCacheCoverage.MISSING
                            ) continue
                            // A readable directory is not proof that this file is absent. Re-scan
                            // the selected directories only for this explicit one-row action.
                            val directories = localMgr
                            val freshExternal = inspectDownloadExternalAvailability {
                                id in directories.getAvailableFiles(useCache = false)
                            }
                            if (freshExternal != DownloadExternalAvailability.ABSENT || directories !== localMgr) continue
                            withContext(downloadManagementOwner) {
                                // The owner rechecks the exact attempt and cache on its own thread
                                // before enqueueing. This never removes the prior bytes.
                                downloadManager.requeueIfCurrentCompleted(entry) { current ->
                                    directories === localMgr && id !in reservedDownloadIds &&
                                        observeDownloadCacheCoverage(downloadCache, current) == DownloadCacheCoverage.MISSING
                                }
                            }
                        }
                        DownloadManagementAction.RETRY -> {
                            if (!reservedDownloadIds.add(id)) continue
                            try {
                                // Reuse the exact request and all actual retained bytes.
                                // An orphaned zero-byte format mirror is not a cache witness.
                                reclaimUnbackedStreamMirror(id, playerCache, downloadCache)
                                songUrlCache.invalidate(id)
                                DownloadService.sendAddDownload(
                                    context, ExoDownloadService::class.java, entry.request, false,
                                )
                            } catch (error: Exception) {
                                reservedDownloadIds.remove(id)
                                throw error
                            }
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Download management dispatch failed: ${error.javaClass.simpleName}")
                    success = false
                }
            }
            success
        }
    }

    fun removeDownloads(mediaIds: List<String>, cancelOnly: Boolean) {
        if (mediaIds.isEmpty()) return
        downloadScope.launch {
            try {
                val states = mutableMapOf<String, Int>()
                downloadManager.downloadIndex.getDownloads().use { cursor ->
                    while (cursor.moveToNext()) states[cursor.download.request.id] = cursor.download.state
                }
                if (!cancelOnly) localMgr.getAvailableFiles(false)
                for (id in planDownloadRemoval(mediaIds, states, cancelOnly)) {
                    try {
                        if (cancelOnly) {
                            // Stopping, rather than removing, also preserves a track that finished
                            // between the index snapshot and service processing this command.
                            DownloadService.sendSetStopReason(
                                context, ExoDownloadService::class.java, id, STOP_REASON_USER_CANCELLED, false,
                            )
                        } else {
                            if (localMgr.getFilePathIfExists(id) != null && !deleteSong(id)) {
                                throw IOException("Unable to remove downloaded file")
                            }
                            DownloadService.sendRemoveDownload(context, ExoDownloadService::class.java, id, false)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.e(TAG, "Unable to remove download $id", error)
                        withContext(Dispatchers.Main) { Toast.makeText(context, R.string.error_unknown, LENGTH_SHORT).show() }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Unable to inspect downloads for removal", error)
                withContext(Dispatchers.Main) { Toast.makeText(context, R.string.error_unknown, LENGTH_SHORT).show() }
            }
        }
    }

    /**
     * Update the network requirement for downloads. Takes effect immediately, including for
     * downloads that are already queued or in progress.
     */
    fun setDownloadRequirements(wifiOnly: Boolean) {
        DownloadService.sendSetRequirements(
            context,
            ExoDownloadService::class.java,
            downloadRequirements(wifiOnly),
            false
        )
    }

    /**
     * Show a hint when a download is requested on a metered network while Wi-Fi only is enabled,
     * since the download is queued silently and only starts once Wi-Fi is available.
     */
    private fun notifyIfWaitingForWifi() {
        if (context.dataStore.get(DownloadOnWifiOnlyKey, true) && connectivityManager.isActiveNetworkMetered) {
            Toast.makeText(context, R.string.download_waiting_for_wifi, LENGTH_SHORT).show()
        }
    }

    private fun queueEligibleDownloads(songs: List<DownloadCandidate>, registerMetadata: MusicDatabase.(String) -> Unit) {
        if (songs.isEmpty()) return
        downloadScope.launch {
            try {
                val localFileIds = localMgr.getAvailableFiles(false).keys
                val recordedDownloads = downloads.value
                val recordedDatabaseIds = database.downloadedOrQueuedSongs().first().mapTo(mutableSetOf()) { it.id }
                val indexedDownloads = mutableMapOf<String, Download>()
                downloadManager.downloadIndex.getDownloads().use { cursor ->
                    while (cursor.moveToNext()) indexedDownloads[cursor.download.request.id] = cursor.download
                }
                val candidates = songs.distinctBy { it.id }.map { song ->
                    val indexed = indexedDownloads[song.id]
                    song.copy(
                        hasLocalFile = song.id in localFileIds,
                        state = indexed?.state,
                        hasCompleteCache = indexed?.state == Download.STATE_COMPLETED &&
                            hasCompleteDownloadCache(downloadCache, indexed),
                        hasRecordedDownload = recordedDownloads[song.id] != null || song.id in recordedDatabaseIds,
                        isReserved = song.id in reservedDownloadIds,
                    )
                }
                val plan = planDownloads(candidates)
                Log.i(TAG, "Download preflight: downloaded=${plan.alreadyDownloaded}, queued=${plan.alreadyQueued}, " +
                    "toQueue=${plan.toQueue.size}, unavailable=${plan.unavailable}")
                if (plan.staleMarkers.isNotEmpty()) {
                    downloads.update { it - plan.staleMarkers }
                    plan.staleMarkers.forEach { database.updateDownloadStatus(it, null) }
                }

                val toQueue = plan.toQueue.filter { reservedDownloadIds.add(it.id) }
                if (toQueue.isNotEmpty()) withContext(Dispatchers.Main) { notifyIfWaitingForWifi() }
                toQueue.forEach { song ->
                    try {
                        database.withTransferTransaction { registerMetadata(song.id) }
                        // Failed downloads must resolve a new stream URL on manual retry.
                        reclaimUnbackedStreamMirror(song.id, playerCache, downloadCache)
                        songUrlCache.invalidate(song.id)
                        val request = DownloadRequest.Builder(song.id, song.id.toUri())
                            .setCustomCacheKey(song.id)
                            .setData(song.title.toByteArray())
                            .build()
                        DownloadService.sendAddDownload(
                            context,
                            ExoDownloadService::class.java,
                            request,
                            false,
                        )
                    } catch (exception: Exception) {
                        reservedDownloadIds.remove(song.id)
                        Log.e(TAG, "Unable to queue download ${song.id}", exception)
                    }
                }
            } catch (exception: Exception) {
                Log.e(TAG, "Unable to inspect downloads before queueing", exception)
            }
        }
    }

    fun resumeDownloadsOnStart() {
        DownloadService.sendResumeDownloads(
            context,
            ExoDownloadService::class.java,
            false
        )
    }


// Deletes from custom dl

    fun delete(song: PlaylistSong) = deleteSong(song.song.id)

    fun delete(song: SongItem) = deleteSong(song.id)

    fun delete(song: Song) = deleteSong(song.song.id)

    fun delete(song: SongEntity) = deleteSong(song.id)

    fun delete(song: MediaMetadata) = deleteSong(song.id)

    private fun deleteSong(id: String): Boolean {
        val deleted = localMgr.deleteFile(id)
        if (!deleted) return false
        downloads.update { map ->
            map.toMutableMap().apply {
                remove(id)
            }
        }

        runBlocking {
            database.song(id).first()?.song?.copy(localPath = null)?.let { database.update(it) }
            database.updateDownloadStatus(id, null)
        }
        return true
    }

    /** Copy verified completed downloads from Media3 without deleting or rewriting their source. */
    internal suspend fun copyVerifiedDownloads(): DownloadCacheCopySummary {
        if (!isProcessingDownloads.compareAndSet(expect = false, update = true)) {
            return DownloadCacheCopySummary(unavailable = true)
        }
        val operation = currentCoroutineContext()
        var copied = 0
        var alreadyExact = 0
        var notCopied = 0
        var conflicts = 0
        var unavailable = false
        try {
            val storage = localMgr
            val directory = storage.mainDir?.uri ?: throw IOException("No copy destination selected")
            val completed = buildList {
                downloadManager.downloadIndex.getDownloads(Download.STATE_COMPLETED).use { cursor ->
                    while (cursor.moveToNext()) add(cursor.download)
                }
            }
            for (download in completed) {
                operation.ensureActive()
                try {
                    val id = download.request.id
                    val title = database.song(id).first()?.title
                    when (copyCachedDownload(
                        downloadCache, download, storage, directory, title,
                        stillCurrent = {
                            val latest = downloadManager.downloadIndex.getDownload(id)
                            storage === localMgr && storage.mainDir?.uri == directory && latest != null &&
                                latest.state == Download.STATE_COMPLETED && isSameIndexedDownload(download, latest) &&
                                latest.updateTimeMs == download.updateTimeMs && latest.contentLength == download.contentLength
                        },
                        checkActive = { operation.ensureActive() },
                    )) {
                        DownloadCacheCopyOutcome.COPIED -> copied++
                        DownloadCacheCopyOutcome.ALREADY_EXACT -> alreadyExact++
                        DownloadCacheCopyOutcome.INCOMPLETE_OR_STALE -> notCopied++
                        DownloadCacheCopyOutcome.DESTINATION_CONFLICT -> {
                            conflicts++
                            notCopied++
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    notCopied++
                    Log.w(TAG, "Verified download copy did not finish: ${error.javaClass.simpleName}")
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            unavailable = true
            Log.w(TAG, "Verified download copy unavailable: ${error.javaClass.simpleName}")
        } finally {
            isProcessingDownloads.value = false
            if (copied > 0) downloadManagementRevision.update { it + 1 }
        }
        return DownloadCacheCopySummary(copied, alreadyExact, notCopied, conflicts, unavailable)
    }

    suspend fun cd() {
        if (BuildConfig.FLAVOR.startsWith("preview")) {
            withContext(dlCoroutine) {
                // Folder selection and registry publication have one order. A previous
                // folder set cannot publish its scan after the new set is installed.
                registryMutex.withLock { applyConfiguredDownloadFolders() }
            }
        } else applyConfiguredDownloadFolders()
    }

    private fun applyConfiguredDownloadFolders() {
        localMgr.doInit(
            context,
            context.dataStore.get(DownloadPathKey, "").toUri(),
            uriListFromString(context.dataStore.get(DownloadExtraPathKey, ""))
        )
    }

    /**
     * Rescan download directory and updates songs
     */
    suspend fun rescanDownloads() { reconcileDownloads() }

    internal suspend fun scanDownloads(): DownloadFolderScanOutcome = reconcileDownloads()

    private suspend fun reconcileDownloads(): DownloadFolderScanOutcome = registryMutex.withLock {
        if (!isProcessingDownloads.compareAndSet(expect = false, update = true)) return@withLock DownloadFolderScanOutcome.BUSY
        try {
            val storage = localMgr
            val preview = BuildConfig.FLAVOR.startsWith("preview")
            val scanContext = currentCoroutineContext()
            // Discovery must finish before stale markers can be cleared.
            val previewScan = if (preview) {
                storage.refreshIndependentPreviewFolders { scanContext.ensureActive() }
                    ?: return@withLock DownloadFolderScanOutcome.BUSY
            } else null
            val externalFiles = previewScan?.verifiedFiles ?: storage.getAvailableFiles(false)
            val externalPaths = if (preview) externalFiles.mapNotNull { (id, uri) ->
                scanContext.ensureActive()
                try {
                    id to externalDownloadReference(uri, fileFromUri(context, uri))
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }.toMap() else externalFiles.mapValues { (_, uri) -> externalDownloadReference(uri, fileFromUri(context, uri)) }
            scanContext.ensureActive()
            if (localMgr !== storage) return@withLock DownloadFolderScanOutcome.BUSY
            val recorded = database.downloadedOrQueuedSongs().first().associateBy { it.id }
            val timeNow = LocalDateTime.now()
            fun verifiedExternalDate(id: String) =
                recorded[id]?.song?.dateDownload?.takeIf { it > STATE_DOWNLOADING } ?: timeNow
            if (previewScan != null && (!previewScan.complete || externalPaths.size != externalFiles.size)) {
                // The inaccessible roots' entries are neither confirmed present nor absent.
                // A healthy root can still establish a fresh ready path; nothing else is removed.
                publishObservedExternalDownloads(
                    database, externalPaths.keys.associateWith(::verifiedExternalDate), externalPaths, downloads,
                )
                return@withLock if (previewScan.readableFolders > 0) DownloadFolderScanOutcome.PARTIAL
                else DownloadFolderScanOutcome.UNAVAILABLE
            }
            val indexed = mutableMapOf<String, Download>()
            downloadManager.downloadIndex.getDownloads().use { cursor ->
                while (cursor.moveToNext()) indexed[cursor.download.request.id] = cursor.download
            }
            val ids = recorded.keys + indexed.keys + externalFiles.keys
            val states = ids.associateWith { id ->
                val externalDate = if (id in externalFiles) verifiedExternalDate(id) else null
                downloadRegistryState(downloadCache, indexed[id], externalDate)
            }
            publishDownloadRegistry(
                database, states, externalPaths,
                recorded.filterValues { it.song.localPath != null }.keys, downloads,
            )
            DownloadFolderScanOutcome.COMPLETE
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            reportException(error)
            DownloadFolderScanOutcome.FAILED
        } finally {
            isProcessingDownloads.value = false
            if (BuildConfig.FLAVOR.startsWith("preview")) downloadManagementRevision.update { it + 1 }
        }
    }

    companion object {
        private const val STOP_REASON_USER_CANCELLED = 1
        private val RETRYABLE_STREAM_RESPONSE_CODES = setOf(403, 404, 410, 416)
        val STATE_DOWNLOADING: LocalDateTime = Instant.ofEpochMilli(1).atZone(ZoneOffset.UTC).toLocalDateTime()
        val STATE_INVALID: LocalDateTime = Instant.ofEpochMilli(0).atZone(ZoneOffset.UTC).toLocalDateTime()

        fun downloadRequirements(wifiOnly: Boolean): Requirements =
            Requirements(if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
    }


    init {
        if (DOWNLOAD_DEBUG) Log.i(TAG, "DownloadUtil init")
        // TODO: make sure db is update when download is queued
        CoroutineScope(dlCoroutine).launch {
            rescanDownloads()
        }

        downloadManager.addListener(
            object : DownloadManager.Listener {
                override fun onInitialized(downloadManager: DownloadManager) {
                    downloadManagementRevision.update { it + 1 }
                }

                override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                    terminalFailures.forget(download.request.id)
                    downloadManagementRevision.update { it + 1 }
                }

                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?
                ) {
                    val reason = terminalFailures.observe(download, finalException)
                    Log.i(TAG, "stage=download_state state=${download.state} paused=${downloadManager.downloadsPaused} " +
                        "requirements=${downloadManager.notMetRequirements} bytes=${download.bytesDownloaded} " +
                        "contentLength=${download.contentLength} stopReason=${download.stopReason} " +
                        "error=${finalException?.javaClass?.simpleName ?: "none"} outcome=${reason?.name ?: "none"}")
                    reservedDownloadIds.remove(download.request.id)
                    downloadManagementRevision.update { it + 1 }
                    downloadScope.launch {
                        registryMutex.withLock {
                            try {
                                val id = download.request.id
                                val current = downloadManager.downloadIndex.getDownload(id)
                                val existing = database.song(id).first()?.song
                                val internalState = downloadRegistryState(downloadCache, current)
                                var externalUnknown = false
                                val external = try {
                                    localMgr.ensureDirectoriesReadable()
                                    if (internalState == null) localMgr.getAvailableFiles(false)[id]
                                    else localMgr.getValidatedFilePathIfExists(id)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    if (internalState == null) throw error
                                    reportException(error)
                                    externalUnknown = true
                                    null
                                }
                                val externalDate = if (external != null ||
                                    (externalUnknown && existing?.localPath != null)) {
                                    existing?.dateDownload?.takeIf { it > STATE_DOWNLOADING }
                                        ?: if (external != null) LocalDateTime.now() else null
                                } else null
                                val state = downloadRegistryState(downloadCache, current, externalDate)
                                database.withTransferTransaction {
                                    if (state == null) {
                                        removeDownloadSong(id)
                                    } else {
                                        if (!externalUnknown && external == null && existing?.localPath != null) {
                                            removeDownloadSong(id)
                                        }
                                        updateDownloadStatus(id, state)
                                    }
                                }
                                downloads.update { map ->
                                    if (state == null) map - id else map + (id to state)
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                reportException(error)
                            }
                        }
                    }
                }
            }
        )
    }
}
