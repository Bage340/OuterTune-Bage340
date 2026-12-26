/*
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils.scanners

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.util.fastDistinctBy
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastMapNotNull
import androidx.datastore.preferences.core.edit
import androidx.documentfile.provider.DocumentFile
import androidx.documentfile.provider.TreeDocumentFileOt
import com.dd3boh.outertune.constants.SCANNER_DEBUG
import com.dd3boh.outertune.constants.SYNC_SCANNER
import com.dd3boh.outertune.constants.ScannerImpl
import com.dd3boh.outertune.constants.ScannerImplKey
import com.dd3boh.outertune.constants.ScannerM3uMatchCriteria
import com.dd3boh.outertune.constants.ScannerMatchCriteria
import com.dd3boh.outertune.constants.scannerWhitelistExts
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.AlbumEntity
import com.dd3boh.outertune.db.entities.Artist
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.FormatEntity
import com.dd3boh.outertune.db.entities.GenreEntity
import com.dd3boh.outertune.db.entities.Song
import com.dd3boh.outertune.db.entities.SongAlbumMap
import com.dd3boh.outertune.db.entities.SongArtistMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.db.entities.SongGenreMap
import com.dd3boh.outertune.models.CulmSongs
import com.dd3boh.outertune.models.DirectoryTree
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.SongTempData
import com.dd3boh.outertune.models.toMediaMetadata
import com.dd3boh.outertune.ui.utils.ARTIST_SEPARATORS
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.lmScannerCoroutine
import com.dd3boh.outertune.utils.reportException
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.ArtistItem
import com.zionhuang.innertube.models.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class LocalMediaScanner(context: Context, scannerImpl: ScannerImpl) {
    // Hold the application context to avoid leaking an Activity/Service through the static scanner instance
    val context: Context = context.applicationContext
    private val TAG = LocalMediaScanner::class.simpleName.toString()
    private var advancedScannerImpl: MetadataScanner = when (scannerImpl) {
        // FFMPEG_EXT is a legacy stored value; it is migrated to TAGLIB in getScanner().
        ScannerImpl.TAGLIB, ScannerImpl.FFMPEG_EXT -> TagLibScanner()
        ScannerImpl.MEDIASTORE -> MediaStoreExtractor() // advanced extraction disabled
    }
    private var scanRoots: List<DocumentFile>? = null
    private var scanRootPaths: List<String> = emptyList()
    private var excludedRootPaths: List<String> = emptyList()

    private fun setScanCoverage(included: List<Uri>, excluded: List<Uri>) {
        scanRoots = included.map { uri ->
            documentFileFromUri(context, uri)
                ?: throw ScannerAbortException("Could not access selected scan directory: $uri")
        }
        requireScanCoverage()
        scanRootPaths = included.map { uri ->
            absoluteFilePathFromUri(context, uri)
                ?: throw ScannerAbortException("Could not access selected scan directory: $uri")
        }
        excludedRootPaths = excluded.map { uri ->
            absoluteFilePathFromUri(context, uri)
                ?: throw ScannerAbortException("Could not access excluded scan directory: $uri")
        }
    }

    private fun requireScanCoverage() {
        scanRoots?.let(::requireAvailableScanRoots)
        if (scannerRequestCancel) throw ScannerAbortException("Scanner canceled")
    }

    init {
        Log.i(
            TAG,
            "Creating scanner instance with scannerImpl:  ${advancedScannerImpl.javaClass.name}, requested: $scannerImpl"
        )
    }

    /** Parsed local tag IDs are ephemeral. Keep an established same-name local mapping on
     * refresh; otherwise use a deterministic exact scoped match, never a substring or remote ID.
     * All callers are inside the existing scanner transaction. No historic rows are merged.
     */
    private fun MusicDatabase.resolveLocalScanArtists(
        parsed: List<ArtistEntity>, previous: List<ArtistEntity> = emptyList(),
    ): List<ArtistEntity> {
        val retained = HashSet<String>()
        return parsed.mapNotNull { tag ->
            val name = tag.name.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val prior = previous.firstOrNull {
                it.isLocal && it.id !in retained && it.name.equals(name, ignoreCase = true)
            }
            val existing = prior ?: artistByScopedName(name, isLocal = true)
            val resolved = existing ?: run {
                var id = tag.id
                var inserted: ArtistEntity? = null
                for (attempt in 0 until 16) {
                    val candidate = tag.copy(id = id, name = name, isLocal = true)
                    if (artistById(id) == null) {
                        insert(candidate)
                        // Room persists the timestamp at millisecond precision. Verify identity,
                        // not the parser's pre-conversion nanosecond value.
                        inserted = artistById(id)?.takeIf { it.isLocal && it.name == name }
                        if (inserted != null) break
                    }
                    id = ArtistEntity.generateArtistId()
                }
                inserted ?: throw ScannerAbortException("Could not allocate a local artist identity")
            }
            retained.add(resolved.id)
            resolved
        }.distinctBy { it.id }
    }

    suspend fun advancedScan(
        uri: Uri,
    ): SongTempData {
        val file = fileFromUri(context, uri) ?: throw IOException("Could not access file")
        return advancedScan(file)
    }

    /**
     * Compiles a song with all it's necessary metadata. Unlike MediaStore,
     * this also supports multiple artists, multiple genres (TBD), and a few extra details (TBD).
     */
    suspend fun advancedScan(
        file: File,
    ): SongTempData {
        val path = file.absolutePath
        try {
            currentCoroutineContext().ensureActive()
            if (!file.exists()) throw IOException("File not found")

            val metadata = advancedScannerImpl.getAllMetadataFromFile(file)
            currentCoroutineContext().ensureActive()
            return metadata
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (SCANNER_DEBUG) {
                Log.w(TAG, "ERROR READING METADATA: ${e.message} for: $path")
                e.printStackTrace()
            }
            throw InvalidAudioFileException("Failed to read complete audio metadata for: $path", e)
        }

    }


    /**
     * Scan the given scan paths for songs given a list of paths to scan for.
     * This will replace all data in the database for a given song.
     *
     * @param scanPaths List of whitelist paths to scan under. This assumes
     * the current directory is /storage/emulated/0/ a.k.a, /sdcard.
     * For example, to scan under Music and Documents/songs --> ("Music", Documents/songs)
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun scanLocal(
        scanPaths: String,
        excludedScanPaths: String,
    ): List<Uri> {
        if (!shouldScanLocalFiles(usesMediaStore = false, configuredScanPaths = scanPaths)) {
            throw ScannerAbortException(TAGLIB_SCAN_ROOT_REQUIRED)
        }
        val songs = ArrayList<Uri>()
        Log.i(TAG, "------------ SCAN: Starting Full Scanner ------------")
        scannerState.value = 1
        scannerProgressProbe.value = 0
        scannerProgressTotal.value = 0
        scannerProgressCurrent.value = -1

        try {
            val scanPaths = uriListFromString(scanPaths)
            val excludedScanPaths = uriListFromString(excludedScanPaths)
            setScanCoverage(scanPaths, excludedScanPaths)

            getScanFiles(scanPaths, excludedScanPaths, context).forEach { uri ->
                if (SCANNER_DEBUG)
                    Log.v(TAG, "PATH: $uri")

                songs.add(uri)
            }
        } finally {
            scannerState.value = 0
        }
        Log.i(TAG, "------------ SCAN: Finished Full Scanner ------------")
        return songs.toList()
    }

    /**
     * Only a covered, readable parent can establish that a previous path has gone.
     * Raw discovery positives also include known paths omitted from the metadata delta.
     */
    private fun observeExistingPath(
        path: String,
        discoveredPaths: Set<String>,
        checkMissing: Boolean,
        allowUnscopedPaths: Boolean = false,
    ): ScanFilePresence {
        if (path in discoveredPaths) return ScanFilePresence.PRESENT
        val covered = if (scanRootPaths.isEmpty()) allowUnscopedPaths else
            scanRootPaths.any { isWithinScanDirectory(path, it) }
        if (!covered || excludedRootPaths.any { isWithinScanDirectory(path, it) }) {
            return ScanFilePresence.UNKNOWN
        }
        return observeScanFile(path, checkMissing = checkMissing)
    }

    /**
     * Update the Database with local files
     *
     * @param database
     * @param newSongs
     * @param matchStrength How lax should the scanner be
     * @param strictFileNames Whether to consider file names
     * @param refreshExisting Setting this this to true will updated existing songs
     * with new information, else existing song's data will not be touched, regardless
     * whether it was actually changed on disk
     *
     * Inserts a song if not found
     * Updates a song information depending on if refreshExisting value
     */
    suspend fun syncDB(
        database: MusicDatabase,
        newSongs: java.util.ArrayList<SongTempData>,
        matchStrength: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
        refreshExisting: Boolean = false,
        noDisable: Boolean = false
    ) {
        database.withScannerTransaction {
            requireScanCoverage()
            syncDBInTransaction(
                database = database,
                newSongs = newSongs,
                matchStrength = matchStrength,
                strictFileNames = strictFileNames,
                strictFilePaths = strictFilePaths,
                refreshExisting = refreshExisting,
                noDisable = noDisable,
                allowScopedRelocation = scanRootPaths.isNotEmpty(),
                allowUnscopedPaths = true,
            )
            requireScanCoverage()
        }
    }

    private suspend fun syncDBInTransaction(
        database: MusicDatabase,
        newSongs: java.util.ArrayList<SongTempData>,
        matchStrength: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
        refreshExisting: Boolean = false,
        noDisable: Boolean = false,
        retainMetadataForPaths: Set<String> = emptySet(),
        discoveredPaths: Set<String> = newSongs.asSequence().mapNotNull { it.song.song.localPath }.toSet(),
        allowScopedRelocation: Boolean = false,
        allowUnscopedPaths: Boolean = false,
    ) {
        if (scannerState.value > 0) {
            Log.i(TAG, "------------ SYNC: Scanner in use. Aborting Local Library Sync ------------")
            return
        }
        Log.i(TAG, "------------ SYNC: Starting Local Library Sync ------------")
        scannerState.value = 3
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0
        val scanContext = currentCoroutineContext()
        fun requireActiveWrite() {
            scanContext.ensureActive()
            if (scannerRequestCancel) {
                throw ScannerAbortException("Scanner canceled during Local Library Sync")
            }
        }

        val writes = planScanIdentityWrites(
            discoveries = newSongs,
            existing = database.allLocalDbSongs(),
            discoveryPath = { it.song.song.localPath },
            existingPath = { it.song.localPath },
            discoveryTitle = { it.song.title },
            existingTitle = { it.title },
            matchesStoredMetadata = { discovery, stored ->
                compareSong(stored, discovery.song, matchStrength, strictFileNames)
            },
            matchesOtherDiscovery = { discovery, other ->
                compareSong(discovery.song, other.song, matchStrength, strictFileNames)
            },
            strictFilePaths = strictFilePaths,
            allowRelocation = allowScopedRelocation,
            observePath = { path ->
                observeExistingPath(path, discoveredPaths, allowScopedRelocation, allowUnscopedPaths)
            },
            checkpoint = ::requireActiveWrite,
        )
        scannerProgressTotal.value = writes.size
        Log.d(TAG, "Paths to reconcile: ${newSongs.size}. Planned writes: ${writes.size}")
        val progressStep = when {
            writes.size < 200 -> 30
            writes.size < 800 -> 70
            else -> 140
        }

        var processed = 0
        writes.forEach { write ->
            requireActiveWrite()
            val song = write.discovery
            if (++processed % progressStep == 0) scannerProgressCurrent.value = processed

            // Recheck both ends for a relocation because storage can change after discovery.
            val matched = if (!write.relocates) write.existing else {
                val destination = checkNotNull(song.song.song.localPath)
                if (observeScanFile(destination, checkMissing = false) != ScanFilePresence.PRESENT) return@forEach
                val source = checkNotNull(write.existing?.song?.localPath)
                when (observeExistingPath(source, discoveredPaths, checkMissing = true)) {
                    ScanFilePresence.PRESENT -> return@forEach // Loose duplicate, still no path change.
                    ScanFilePresence.UNKNOWN -> null // Preserve the saved path/ID; this is a separate row.
                    ScanFilePresence.MISSING -> write.existing
                }
            }

            if (matched != null) {
                if (SCANNER_DEBUG)
                    Log.v(TAG, "Found in database, updating song: ${song.song.title} rescan = $refreshExisting")

                val oldSong = matched.song
                val scanned = song.song.song
                val preserveMetadata = scanned.localPath?.let(retainMetadataForPaths::contains) == true
                val refreshMetadata = refreshExisting && !preserveMetadata
                val songToUpdate = oldSong.copy(
                    title = if (refreshMetadata) scanned.title else oldSong.title,
                    duration = if (refreshMetadata) scanned.duration else oldSong.duration,
                    thumbnailUrl = if (refreshMetadata) scanned.thumbnailUrl else oldSong.thumbnailUrl,
                    inLibrary = oldSong.inLibrary ?: scanned.inLibrary,
                    localPath = scanned.localPath,
                    trackNumber = if (refreshMetadata) scanned.trackNumber else oldSong.trackNumber,
                    discNumber = if (refreshMetadata) scanned.discNumber else oldSong.discNumber,
                    albumId = if (refreshMetadata) scanned.albumId else oldSong.albumId,
                    albumName = if (refreshMetadata) scanned.albumName else oldSong.albumName,
                    year = if (refreshMetadata) scanned.year else oldSong.year,
                    date = if (refreshMetadata) scanned.date else oldSong.date,
                    dateModified = if (refreshMetadata) scanned.dateModified else oldSong.dateModified,
                )

                // don't run if we will update these values in rescan anyways
                // always ensure inLibrary and local path values are valid
                if (!refreshMetadata && (oldSong.inLibrary == null || oldSong.localPath == null)) {
                    with(database) {
                        update(songToUpdate)

                        // update format
                        if (!preserveMetadata && song.format != null) {
                            upsert(song.format.copy(id = songToUpdate.id))
                        }
                    }
                }


                if (!refreshMetadata) {
                    if (oldSong.localPath != songToUpdate.localPath && oldSong.inLibrary != null) {
                        // An admitted relocation only changes the path of the existing row.
                        database.updateLocalSongPath(songToUpdate.id, songToUpdate.inLibrary, songToUpdate.localPath)
                    }
                    return@forEach
                }
                // below is only for when rescan is enabled

                val genreToDo = ArrayList<Pair<GenreEntity?, GenreEntity>>()
                var albumToDo: Pair<AlbumEntity?, AlbumEntity>? = null

                // update artists and genre
                with(database) {
                    val previousAlbumMaps = songAlbumMaps(oldSong.id)
                    val previousAlbum = oldSong.albumId?.let(::albumById)
                    // get any existing matches
                    val artistsToDo = resolveLocalScanArtists(song.song.artists, matched.artists)
                    song.song.genre?.forEachIndexed { index, it ->
                        val dbGenre = localGenreByNameFuzzy(it.title).firstOrNull()
                        genreToDo.add(Pair(dbGenre, it))
                    }

                    song.song.album?.let {
                        // A rescan must retain an existing same-title album identity,
                        // even when another local album has that title.
                        val retainedAlbum = previousAlbum?.takeIf { album ->
                            album.isLocal && album.title == it.title
                        }
                        albumToDo = Pair(retainedAlbum ?: albumsByName(it.title, isLocal = true), it)
                    }

                    // update song
                    update(
                        songToUpdate.copy(
                            albumId = albumToDo?.first?.id ?: albumToDo?.second?.id,
                            albumName = albumToDo?.first?.title ?: albumToDo?.second?.title
                        )
                    )
                    if (song.format != null) {
                        upsert(song.format.copy(id = songToUpdate.id))
                    }

                    // destroy existing artist links
                    unlinkSongArtists(songToUpdate.id)
                    unlinkSongAlbums(songToUpdate.id)
                    unlinkSongGenres(songToUpdate.id)

                    artistsToDo.forEachIndexed { index, artist ->
                        insert(SongArtistMap(songToUpdate.id, artist.id, index))
                    }

                    genreToDo.forEachIndexed { index, item ->
                        if (item.first == null) {
                            // genre does not exist in db, add it then link it
                            insert(item.second)
                            insert(SongGenreMap(songToUpdate.id, item.second.id, index))
                        } else {
                            // genre does exist in db, link to it
                            insert(SongGenreMap(songToUpdate.id, item.first!!.id, index))
                        }
                    }

                    albumToDo?.let { album ->
                        val targetAlbum = album.first ?: album.second.also { insert(it) }
                        val index = previousAlbumMaps.firstOrNull { it.albumId == targetAlbum.id }?.index
                            ?: nextAlbumSongIndex(targetAlbum.id)
                        insert(SongAlbumMap(songToUpdate.id, targetAlbum.id, index))
                        updateLocalAlbumTotals(targetAlbum.id)
                    }
                    // Retagging can also remove a song from its previous album.
                    previousAlbumMaps.map { it.albumId }.distinct().forEach(::updateLocalAlbumTotals)
                }
            } else { // new song
                if (SCANNER_DEBUG)
                    Log.v(TAG, "NOT found in database, adding song: ${song.song.title}")

                with(database) {
                    val metadata = song.song.toMediaMetadata()
                    val artists = resolveLocalScanArtists(song.song.artists).map {
                        MediaMetadata.Artist(it.id, it.name, isLocal = true)
                    }
                    insert(metadata.copy(artists = artists))
                    song.format?.let {
                        upsert(it.copy(id = song.song.id))
                    }
                }
            }
        }

        scannerProgressCurrent.value = scannerProgressTotal.value
        // do not delete songs from database automatically, we just disable them
        if (!noDisable) {
            finalize(database)
            disableSongsByPath(discoveredPaths, database, allowUnscopedPaths = allowUnscopedPaths)
        }
        currentCoroutineContext().ensureActive()
        scannerState.value = 0
        Log.i(TAG, "------------ SYNC: Finished Local Library Sync ------------")
    }

    /**
     * A faster scanner implementation that adds new songs to the database,
     * and does not touch older songs entries (apart from removing
     * inacessable songs from libaray).
     *
     * No remote artist lookup is done
     *
     * WARNING: cachedDirectoryTree is not refreshed and may lead to inconsistencies.
     * It is highly recommend to rebuild the tree after scanner operation
     *
     * @param newSongs List of songs. This is expecting a barebones DirectoryTree
     * (only paths are necessary), thus you may use the output of refreshLocal().toList()
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun quickSync(
        database: MusicDatabase,
        newSongs: List<Uri>,
        matchCriteria: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
    ) {
        Log.i(TAG, "------------ SYNC: Starting Quick (additive delta) Library Sync ------------")
        Log.d(TAG, "Entries to process: ${newSongs.size}")
        scannerState.value = 2
        scannerProgressTotal.value = newSongs.size
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0

        Log.d(TAG, "Scanning for files...")
        // Keep observed known paths even though only new/disabled paths need metadata.
        val allSongs = database.allLocalSongs().fastMapNotNull { it.song.localPath }.toSet()
        val converted = newSongs.mapTo(LinkedHashSet()) { uri ->
            fileFromUri(context, uri)?.absolutePath
                ?: throw ScannerAbortException("Could not access scanned file: $uri")
        }
        requireSafeReconciliation(
            resultCount = converted.size,
            existingLocalSongCount = allSongs.size,
            source = "TagLib scan",
        )
        val delta = converted.filterNot(allSongs::contains)
        Log.d(TAG, "Songs found: ${delta.size}")
        val mod = if (newSongs.size < 20) {
            2
        } else if (newSongs.size < 50) {
            8
        } else {
            20
        }

        val finalSongs = ArrayList<SongTempData>()
        val scannerJobs = ArrayList<Deferred<SongTempData?>>()

        // Get song basic metadata
        delta.forEach { s ->
            if (scannerRequestCancel) {
                Log.i(TAG, "WARNING: Requested to cancel. Aborting.")
                throw ScannerAbortException("Scanner canceled during Quick (additive delta) Library Sync")
            }

            if (SCANNER_DEBUG) {
                Log.v(TAG, "PATH: $s")
            }

            if (!SYNC_SCANNER) {
                // use async scanner
                runBlocking {
                    scannerJobs.add(
                        async(lmScannerCoroutine) {
                            var ret: SongTempData?
                            if (scannerRequestCancel) {
                                Log.i(TAG, "WARNING: Canceling advanced scanner job.")
                                throw ScannerAbortException("")
                            }
                            try {
                                ret = advancedScan(File(s))
                                scannerProgressProbe.value++
                                if (SCANNER_DEBUG && scannerProgressProbe.value % mod == 0) {
                                    Log.d(
                                        TAG,
                                        "------------ SCAN: Full Scanner: ${scannerProgressProbe.value} discovered ------------"
                                    )
                                }
                                if (scannerProgressProbe.value % mod == 0) {
                                    scannerProgressCurrent.value = scannerProgressProbe.value
                                }
                            } catch (e: InvalidAudioFileException) {
                                ret = null
                            }
                            ret
                        }
                    )
                }
            } else {
                if (scannerRequestCancel) {
                    Log.i(TAG, "WARNING: Requested to cancel. Aborting.")
                    throw ScannerAbortException("Scanner canceled during Quick (additive delta) Library Sync")
                }
                // force synchronous scanning of songs. Do not catch errors
                finalSongs.add(advancedScan(File(s)))
                scannerProgressProbe.value++
                if (SCANNER_DEBUG && scannerProgressProbe.value % 5 == 0) {
                    Log.d(
                        TAG,
                        "------------ SCAN: Full Scanner: ${scannerProgressProbe.value} discovered ------------"
                    )
                }
                if (scannerProgressProbe.value % 5 == 0) {
                    scannerProgressCurrent.value = scannerProgressProbe.value
                }
            }
        }

        if (!SYNC_SCANNER) {
            // use async scanner
            scannerJobs.awaitAll()
        }

        // add to finished list
        scannerJobs.forEach {
            val song = it.getCompleted()
            song?.song?.let { finalSongs.add(song) }
        }

        database.withScannerTransaction {
            requireScanCoverage()
            if (finalSongs.isNotEmpty()) {
                scannerState.value = 0
                syncDBInTransaction(
                    database,
                    finalSongs,
                    matchCriteria,
                    strictFileNames,
                    strictFilePaths,
                    noDisable = true,
                    discoveredPaths = converted,
                    allowScopedRelocation = scanRootPaths.isNotEmpty(),
                    allowUnscopedPaths = true,
                )
                scannerState.value = 2
            } else {
                Log.i(TAG, "Not syncing, no valid songs found!")
            }

            scannerProgressCurrent.value = scannerProgressProbe.value
            // we handle disabling songs here instead
            scannerState.value = 3
            disableSongsByPath(converted, database, allowUnscopedPaths = true)
            finalize(database)
            currentCoroutineContext().ensureActive()
            requireScanCoverage()
        }

        scannerState.value = 0
        Log.i(TAG, "------------ SYNC: Finished Quick (additive delta) Library Sync ------------")
    }


    /**
     * Run a full scan and ful database update. This will update all song data in the
     * database of all songs, and also disable inacessable songs
     *
     * No remote artist lookup is done
     *
     * WARNING: cachedDirectoryTree is not refreshed and may lead to inconsistencies.
     * It is highly recommend to rebuild the tree after scanner operation
     *
     * @param newSongs List of songs. This is expecting a barebones DirectoryTree
     * (only paths are necessary), thus you may use the output of refreshLocal().toList()
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun fullSync(
        database: MusicDatabase,
        newSongs: List<Uri>,
        matchCriteria: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
    ) {
        Log.i(TAG, "------------ SYNC: Starting FULL Library Sync ------------")
        Log.d(TAG, "Entries to process: ${newSongs.size}")
        scannerState.value = 2
        scannerProgressTotal.value = newSongs.size
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0
        val mod = if (newSongs.size < 20) {
            2
        } else if (newSongs.size < 50) {
            8
        } else {
            20
        }

        val finalSongs = ArrayList<SongTempData>()
        val scannerJobs = ArrayList<Deferred<SongTempData?>>()

        // Get song basic metadata
        newSongs.forEach { uri ->
            if (scannerRequestCancel) {
                Log.i(TAG, "WARNING: Requested to cancel. Aborting.")
                throw ScannerAbortException("Scanner canceled during FULL Library Sync")
            }

            if (SCANNER_DEBUG)
                Log.d(TAG, "PATH: $uri")

            if (!SYNC_SCANNER) {
                // use async scanner
                runBlocking {
                    scannerJobs.add(
                        async(lmScannerCoroutine) {
                            if (scannerRequestCancel) {
                                Log.i(TAG, "WARNING: Canceling advanced scanner job.")
                                throw ScannerAbortException("")
                            }
                            try {
                                val ret = advancedScan(uri)
                                scannerProgressProbe.value++
                                if (SCANNER_DEBUG && scannerProgressProbe.value % mod == 0) {
                                    Log.d(
                                        TAG,
                                        "------------ SCAN: Full Scanner: ${scannerProgressProbe.value} discovered ------------"
                                    )
                                }
                                if (scannerProgressProbe.value % mod == 0) {
                                    scannerProgressCurrent.value = scannerProgressProbe.value
                                }
                                ret
                            } catch (e: InvalidAudioFileException) {
                                throw ScannerAbortException("Could not scan audio file: $uri", e)
                            }
                        }
                    )
                }
            } else {
                // force synchronous scanning of songs. Do not catch errors
                finalSongs.add(advancedScan(uri))
            }
        }

        if (!SYNC_SCANNER) {
            // use async scanner
            scannerJobs.awaitAll()
        }

        // add to finished list
        scannerJobs.forEach {
            val song = it.getCompleted()
            song?.song?.let { finalSongs.add(song) }
        }

        scannerProgressCurrent.value = scannerProgressProbe.value
        if (finalSongs.isNotEmpty()) {
            /**
             * TODO: Delete all local format entity before scan
             */
            scannerState.value = 0
            syncDB(database, finalSongs, matchCriteria, strictFileNames, strictFilePaths, refreshExisting = true)
            scannerState.value = 2
        } else {
            Log.i(TAG, "Not syncing, no valid songs found!")
        }

        scannerState.value = 0
        Log.i(TAG, "------------ SYNC: Finished Quick (additive delta) Library Sync ------------")
    }


    /**
     * Run a full scan and ful database update. This will update all song data in the
     * database of all songs, and also disable inacessable songs
     *
     * No remote artist lookup is done
     *
     * WARNING: cachedDirectoryTree is not refreshed and may lead to inconsistencies.
     * It is highly recommend to rebuild the tree after scanner operation
     *
     * @param newSongs List of songs. This is expecting a barebones DirectoryTree
     * (only paths are necessary), thus you may use the output of refreshLocal().toList()
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal suspend fun fullMediaStoreSync(
        database: MusicDatabase,
        scanPaths: List<Uri>,
        excludedScanPaths: List<Uri>,
        matchCriteria: ScannerMatchCriteria,
        strictFileNames: Boolean,
        strictFilePaths: Boolean,
        refreshExisting: Boolean,
    ): MediaStoreScanSummary {
        Log.i(
            TAG,
            "------------ SYNC: Starting MediaStore FULL Library Sync, refreshExisting = $refreshExisting ------------"
        )
        scannerState.value = 2
        scannerProgressCurrent.value = 0
        scannerProgressProbe.value = 0

        val projection = arrayListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
                if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 15) {
                    add(MediaStore.Audio.Media.BITS_PER_SAMPLE)
                }
                add(MediaStore.Audio.Media.GENRE)
                add(MediaStore.Audio.Media.CD_TRACK_NUMBER)
//                add(MediaStore.Audio.Media.WRITER)
                add(MediaStore.Audio.Media.DISC_NUMBER)
            }
        }

        val mediaStoreSongs = ArrayList<SongTempData>()
        val retainMetadataForPaths = mutableSetOf<String>()

        val contentResolver: ContentResolver = context.contentResolver
        setScanCoverage(scanPaths, excludedScanPaths)
        val scanRootPaths = scanPaths.map { scanPath ->
            absoluteFilePathFromUri(context, scanPath)
                ?: throw ScannerAbortException("Could not access selected scan directory: $scanPath")
        }
        val excludedScanRootPaths = excludedScanPaths.map { scanPath ->
            absoluteFilePathFromUri(context, scanPath)
                ?: throw ScannerAbortException("Could not access excluded scan directory: $scanPath")
        }
        val scanSelection = try {
            mediaStoreScanSelection(scanRootPaths)
        } catch (e: IllegalArgumentException) {
            throw ScannerAbortException("Invalid MediaStore scan directory", e)
        }

        // Query for audio files
        val cursor = try {
            requireScanResult(
                contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection.toTypedArray(),
                    scanSelection.selection,
                    scanSelection.arguments.toTypedArray(),
                    null
                ),
                "MediaStore audio query"
            )
        } catch (e: ScannerAbortException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ScannerAbortException("Unable to query MediaStore audio", e)
        }
        try {
            cursor.use { cursor ->
            // Columns indices
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val yearColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val dateModifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)

            var bitrateColumn: Int? = null
            var bitsPerSampleColumn: Int? = null
            var genreColumn: Int? = null
            var trackNumberColumn: Int? = null
            var discNumberColumn: Int? = null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                bitrateColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.BITRATE)
                if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 15) {
                    bitsPerSampleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.BITS_PER_SAMPLE)
                }
                genreColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.GENRE)
                trackNumberColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.CD_TRACK_NUMBER)
                discNumberColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISC_NUMBER)
            }

            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (scannerRequestCancel) throw ScannerAbortException("Scanner canceled during MediaStore discovery")
                val id = SongEntity.generateSongId()
                val name = cursor.getString(nameColumn)
                val taggedTitle = cursor.getString(titleColumn)
                val duration = cursor.getInt(durationColumn) / 1000
                val artist = cursor.getString(artistColumn)
                val album = cursor.getString(albumColumn)
                val rawYear = cursor.getString(yearColumn)
                val rawDateModified = cursor.getString(dateModifiedColumn)
                // A row without an identifiable path cannot prove that reconciliation is complete.
                val path = cursor.getString(pathColumn)?.takeIf { it.isNotBlank() }
                    ?: throw ScannerAbortException("MediaStore returned an audio row without a path")
                val mime = cursor.getString(mimeColumn)?.takeIf { it.isNotBlank() }
                val size = cursor.getLong(sizeColumn)
                if (excludedScanRootPaths.any { excludedPath ->
                        isWithinScanDirectory(path, excludedPath)
                    }) continue

                // extra stream info
                var bitrate: Int? = null
                var bitsPerSample: Int? = null
                var genre: String? = null
                var trackNumber: Int? = null
                var discNumber: Int? = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bitrate = cursor.getInt(bitrateColumn!!)
                    if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 15) {
                        bitsPerSample = cursor.getInt(bitsPerSampleColumn!!)
                    }
                    genre = cursor.getString(genreColumn!!)
                    trackNumber = cursor.getInt(trackNumberColumn!!)
                    discNumber = cursor.getInt(discNumberColumn!!)
                }

                if (SCANNER_DEBUG)
                    Log.d(TAG, "ID: $id, Name: $name, ARTIST: $artist, PATH: $path")

                val fileName = name?.takeIf { it.isNotBlank() } ?: File(path).name
                val title = taggedTitle?.takeIf { it.isNotBlank() }
                    ?: fileName.substringBeforeLast('.').ifBlank { fileName }
                if (refreshExisting && (taggedTitle.isNullOrBlank() || artist.isNullOrBlank() || mime == null)) {
                    // Incomplete provider metadata must not replace known tags or relationships.
                    retainMetadataForPaths.add(path)
                }

                val year = rawYear?.toIntOrNull()
                var dateModified: LocalDateTime? = null

                try {
                    rawDateModified?.toLongOrNull()?.let {
                        dateModified = LocalDateTime.ofInstant(Instant.ofEpochSecond(it), ZoneOffset.UTC)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                val artistList = ArrayList<ArtistEntity>()
                val genresList = ArrayList<GenreEntity>()


                artist?.split(ARTIST_SEPARATORS)?.filter { it.isNotBlank() }?.forEach { artistVal ->
                    artistList.add(ArtistEntity(ArtistEntity.generateArtistId(), artistVal, isLocal = true))
                }

                genre?.split(ARTIST_SEPARATORS)?.forEach { genreVal ->
                    genresList.add(GenreEntity(GenreEntity.generateGenreId(), genreVal, isLocal = true))
                }
                val albumID = AlbumEntity.generateAlbumId()
                val albumEntity = if (album != null) AlbumEntity(
                    id = albumID,
                    title = album,
                    thumbnailUrl = path,
                    songCount = 1,
                    duration = duration,
                    isLocal = true
                ) else null

                mediaStoreSongs.add(
                    SongTempData(
                        Song(
                            song = SongEntity(
                                id = id,
                                title = title,
                                duration = duration,
                                thumbnailUrl = path,
                                inLibrary = LocalDateTime.now(),
                                isLocal = true,
                                localPath = path,
                                trackNumber = trackNumber,
                                discNumber = discNumber,
                                albumId = albumID, // this is replaced later anwyays
                                albumName = album,
                                year = year,
                                dateModified = dateModified,
                            ),
                            artists = artistList,
                            // album not working
                            album = albumEntity,
                            genre = genresList
                        ),
                        mime?.let {
                            FormatEntity(
                                id = id,
                                itag = -1,
                                mimeType = it,
                                codecs = it.substringAfter('/'),
                                bitrate = bitrate ?: -1,
                                sampleRate = null,
                                bitsPerSample = bitsPerSample,
                                contentLength = size,
                                loudnessDb = null,
                            )
                        }
                    )
                )
            }
            }
        } catch (e: ScannerAbortException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ScannerAbortException("Unable to read MediaStore audio", e)
        }

        val existingLocalSongs = database.allLocalSongs()
        if (mayFinishEmptyMediaStoreScope(
                mediaStoreSongs.size, scanRootPaths, excludedScanRootPaths,
                existingLocalSongs.asSequence().map { it.song.localPath },
            )
        ) {
            currentCoroutineContext().ensureActive()
            requireScanCoverage()
            scannerProgressCurrent.value = 0
            scannerProgressTotal.value = 0
            scannerState.value = 0
            Log.i(TAG, "Selected MediaStore scope has no indexed songs; no library changes")
            return MediaStoreScanSummary(indexedEntries = 0, newLibraryRows = 0)
        }
        requireSafeReconciliation(mediaStoreSongs.size, existingLocalSongs.size, "MediaStore")
        val discoveredPaths = mediaStoreSongs.asSequence().mapNotNull { it.song.song.localPath }.toSet()
        val finalSongs = if (!refreshExisting) {
            val allSongs = existingLocalSongs.fastMapNotNull { it.song.localPath }.toSet()
            ArrayList(mediaStoreSongs.filterNot { it.song.song.localPath in allSongs })
        } else {
            mediaStoreSongs
        }

        scannerProgressCurrent.value = finalSongs.size
        val summary = database.withMediaStoreScanSummary(mediaStoreSongs.size) {
            requireScanCoverage()
            if (finalSongs.isNotEmpty()) {
                /**
                 * TODO: Delete all local format entity before scan
                 */
                scannerState.value = 0
                syncDBInTransaction(
                    database,
                    finalSongs,
                    matchCriteria,
                    strictFileNames,
                    strictFilePaths,
                    refreshExisting = refreshExisting,
                    noDisable = true,
                    retainMetadataForPaths = retainMetadataForPaths,
                    // Indexed positives include unchanged paths omitted from the metadata delta.
                    // An absent index row never authorizes relocation.
                    discoveredPaths = discoveredPaths,
                )

            } else {
                Log.i(TAG, "Not syncing, no valid songs found!")
            }
            // we handle disabling songs here instead
            scannerState.value = 3
            // An unrestricted index query cannot prove that every stored volume is available.
            if (scanPaths.isNotEmpty()) {
                disableSongsByPath(discoveredPaths, database)
            }
            finalize(database)
            currentCoroutineContext().ensureActive()
            requireScanCoverage()
        }
        scannerState.value = 0


        scannerState.value = 0
        Log.i(TAG, "------------ SYNC: Finished MediaStore FULL Library Sync ------------")
        return summary
    }

    private suspend fun disableSongsByPath(
        discoveredPaths: Set<String>,
        database: MusicDatabase,
        allowUnscopedPaths: Boolean = false,
    ) {
        Log.i(TAG, "Disabling proved missing local paths; observed: ${discoveredPaths.size}")
        val scanContext = currentCoroutineContext()
        for (song in database.allLocalSongs()) {
            scanContext.ensureActive()
            if (scannerRequestCancel) {
                throw ScannerAbortException("Scanner canceled while disabling missing local songs")
            }
            val path = song.song.localPath ?: continue
            if (observeExistingPath(path, discoveredPaths, checkMissing = true, allowUnscopedPaths = allowUnscopedPaths) ==
                ScanFilePresence.MISSING
            ) {
                if (SCANNER_DEBUG) Log.v(TAG, "Disabling song $path")
                database.disableLocalSong(song.song.id)
            }
        }
    }

    /** Reconcile local artist references without merging or deleting stored song IDs. */
    private suspend fun finalize(database: MusicDatabase) {
        Log.i(TAG, "Start finalize (database cleanup job)")

        // Existing IDs may own distinct likes, history, or playlist links even when their paths match.

        // remove duplicated local artists
        val dbArtists: MutableList<Artist> = database.localArtistsByName().toMutableList()
        while (dbArtists.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (scannerRequestCancel) {
                throw ScannerAbortException("Scanner canceled during local database cleanup")
            }
            // gather same artists (precondition: artists are ordered by name
            val tmp = ArrayList<Artist>()
            val oldestArtist: Artist = dbArtists.removeAt(0)
            tmp.add(oldestArtist)
            while (dbArtists.isNotEmpty() && dbArtists.first().title == tmp.first().title) {
                tmp.add(dbArtists.removeAt(0))
            }

            if (tmp.size > 1) {
                // merge all duplicate artists into the oldest one
                tmp.removeAt(0)
                tmp.sortBy { it.artist.bookmarkedAt }
                tmp.forEach { swapArtistsImmediately(it.artist, oldestArtist.artist, database) }
            }
        }

        // Existing same-title albums may own distinct bookmarks and song identities.
        // New local inserts reuse an existing album; scanning must not merge saved rows.

        // remove duplicated genres
        val dbGenres: MutableList<GenreEntity> = database.allLocalGenresByName().toMutableList()
        while (dbGenres.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (scannerRequestCancel) {
                throw ScannerAbortException("Scanner canceled during local database cleanup")
            }
            // gather same artists (precondition: artists are ordered by name
            val tmp = ArrayList<GenreEntity>()
            val oldestGenre: GenreEntity = dbGenres.removeAt(0)
            tmp.add(oldestGenre)
            while (dbGenres.isNotEmpty() && dbGenres.first().title == tmp.first().title) {
                tmp.add(dbGenres.removeAt(0))
            }

            if (tmp.size > 1) {
                // merge all duplicate artists into the oldest one
                tmp.removeAt(0)
                tmp.sortBy { it.bookmarkedAt }
                tmp.forEach { swapGenresImmediately(it, oldestGenre, database) }
            }
        }

        Log.i(TAG, "Finished finalize (duplicate removal) job")
    }


    companion object {
        // do not put any thing that should adhere to the scanner lock in here
        const val TAG = "LocalMediaScanner"

        private var ownerId = -1
        private var localScanner: LocalMediaScanner? = null
        private val scannerOwnerLock = Any()


        @Volatile var scannerRequestCancel = false

        /**
         * -1: Inactive
         * 0: Idle
         * 1: Discovering (Crawling files)
         * 2: Scanning (Extract metadata and checking playability
         * 3: Syncing (Update database)
         * 4: Scan finished
         * 5: Ytm artist linking
         */
        var scannerState = MutableStateFlow(-1)
        var scannerProgressTotal = MutableStateFlow(-1)
        var scannerProgressCurrent = MutableStateFlow(-1)
        var scannerProgressProbe = MutableStateFlow(-1)


        /**
         * ==========================
         * Scanner management
         * ==========================
         */

        /**
         * Trust me bro, it should never be null
         */
        fun getScanner(context: Context, scannerImpl: ScannerImpl, owner: Int): LocalMediaScanner =
            synchronized(scannerOwnerLock) {
                if (localScanner != null) {
                    throw ScannerAbortException("A local media scan is already in progress")
                }
                // migrate the legacy FFMPEG_EXT preference to TAGLIB (TagLib is always available)
                if (scannerImpl == ScannerImpl.FFMPEG_EXT) {
                    CoroutineScope(lmScannerCoroutine).launch {
                        context.dataStore.edit { settings ->
                            settings[ScannerImplKey] = ScannerImpl.TAGLIB.toString()
                        }
                    }
                }
                localScanner = LocalMediaScanner(context, scannerImpl)
                scannerProgressTotal.value = 0
                scannerProgressCurrent.value = -1
                scannerProgressProbe.value = 0
                ownerId = owner
                localScanner!!
            }

        suspend fun destroyScanner(owner: Int) {
            synchronized(scannerOwnerLock) {
                if (owner != ownerId && ownerId != -1) {
                    Log.w(TAG, "Scanner instance can only be destroyed by the owner. Aborting. Check your ownerId.")
                    return
                }
                ownerId = -1
                localScanner = null
                scannerState.value = -1
                scannerRequestCancel = false
                scannerProgressTotal.value = -1
                scannerProgressCurrent.value = -1
                scannerProgressProbe.value = -1

                Log.i(TAG, "Scanner instance destroyed")
            }
        }


        /**
         * ==========================
         * Scanner extra scan utils
         * ==========================
         */


        /**
         * Build a list of files to scan, taking in exclusions into account. Exclusions
         * will override inclusions. All subdirectories will also be affected.
         *
         * Every configured tree must resolve to a filesystem path before traversal begins.
         */
        fun getScanFiles(scanPaths: List<Uri>, excludedScanPaths: List<Uri>, context: Context): List<Uri> {
            if (scanPaths.isEmpty()) {
                throw ScannerAbortException(TAGLIB_SCAN_ROOT_REQUIRED)
            }
            val scanRootPaths = scanPaths.map { scanPath ->
                absoluteFilePathFromUri(context, scanPath)
                    ?: throw ScannerAbortException("Could not access selected scan directory: $scanPath")
            }
            val excludedScanRootPaths = excludedScanPaths.map { scanPath ->
                absoluteFilePathFromUri(context, scanPath)
                    ?: throw ScannerAbortException("Could not access excluded scan directory: $scanPath")
            }
            val allSongs = ArrayList<Uri>()
            val resultingPaths =
                scanPaths.zip(scanRootPaths).filterNot { (_, includedPath) ->
                    excludedScanRootPaths.any { excludedPath ->
                        isWithinScanDirectory(includedPath, excludedPath)
                    }
                }

            resultingPaths.forEach { (path, _) ->
                try {
                    val file = documentFileFromUri(context, path)
                    if (file == null || !file.exists() || !file.isDirectory) {
                        throw ScannerAbortException("Could not read selected scan directory: $path")
                    }
                    val songsHere = ArrayList<DocumentFile>()
                    scanDfRecursive(file, songsHere, failFast = true) {
                        // Allow: audio mime, or certain audio exts
                        // Disallow: x-mpegurl (m3u)
                        val mime = it.type ?: return@scanDfRecursive false
                        if (!mime.startsWith("audio")) {
                            if (it.name?.substringAfterLast('.') !in scannerWhitelistExts) {
                                return@scanDfRecursive false
                            }
                        }
                        if (mime == "audio/x-mpegurl") {
                            return@scanDfRecursive false
                        }

                        return@scanDfRecursive true
                    }

                    allSongs.addAll(songsHere.fastFilter { includedFile ->
                        val includedPath = fileFromUri(context, includedFile.uri)?.absolutePath
                            ?: throw ScannerAbortException("Could not access scanned file: ${includedFile.uri}")
                        excludedScanRootPaths.none { excludedPath ->
                            isWithinScanDirectory(includedPath, excludedPath)
                        }
                    }.map { it.uri })
                } catch (e: ScannerAbortException) {
                    throw e
                } catch (e: Exception) {
                    throw ScannerAbortException("Could not read selected scan directory: $path", e)
                }
            }

            return allSongs.fastDistinctBy { it.toString() }
        }

        fun scanDfRecursive(
            dir: DocumentFile,
            result: ArrayList<DocumentFile>,
            scanHidden: Boolean = false,
            failFast: Boolean = false,
            checkActive: (() -> Unit)? = null,
            validator: ((DocumentFile) -> Boolean)? = null,
        ): DocumentFile? {
            checkActive?.invoke()
            if (scannerRequestCancel) throw ScannerAbortException("Scanner canceled during file discovery")
            val files = dir.listFilesForScan(failFast)
            for (file in files) {
                checkActive?.invoke()
                if (scannerRequestCancel) throw ScannerAbortException("Scanner canceled during file discovery")
                if (!scanHidden && file.name?.startsWith(".") == true) continue
                if (file.isDirectory && (scanHidden || !file.listFilesForScan(failFast).any { it.name == ".nomedia" })) {
                    // look into subdirs
                    scanDfRecursive(file, result, scanHidden, failFast, checkActive, validator)
                } else {
                    // add if file matches
                    if (validator == null || validator(file)) {
                        result.add(file)
                        scannerProgressProbe.value++
                        if (scannerProgressProbe.value % 20 == 0) {
                            scannerProgressTotal.value = scannerProgressProbe.value
                        }
                    }
                }
            }
            return null
        }

        private fun DocumentFile.listFilesForScan(failFast: Boolean): Array<DocumentFile> {
            return if (failFast && this is TreeDocumentFileOt) listFilesOrThrow() else listFiles()
        }

        /**
         * Quickly rebuild a skeleton directory tree of local files based on the database
         *
         * Notes:
         * If files move around, that's on you to re run the scanner.
         * If the metadata changes, that's also on you to re run the scanner.
         *
         * @param scanPaths List of whitelist paths to scan under. This assumes
         * the current directory is /storage/emulated/0/ a.k.a, /sdcard.
         * For example, to scan under Music and Documents/songs --> ("Music", Documents/songs)
         * @param filter Raw file path
         */
        suspend fun refreshLocal(
            database: MusicDatabase,
            filter: String
        ): DirectoryTree {
            val newDirectoryStructure = DirectoryTree(filter.trimEnd { it == '/' }, CulmSongs(0))

            // get songs from db
            val existingSongs: List<Song> = database.localSongsInDirShallow(filter)

            Log.i(TAG, "------------ SCAN: Starting Quick Directory Rebuild ------------")

            // Build directory tree with existing files
            existingSongs.forEach { s ->
                val path = s.song.localPath ?: return@forEach
                val filterPath =
                    (if (path.startsWith(filter)) path.substringAfter(filter) else path).trimStart { it == '/' }
                newDirectoryStructure.insert(filterPath, s)
            }

            Log.i(TAG, "------------ SCAN: Finished Quick Directory Rebuild ------------")
            return newDirectoryStructure.androidStorageWorkaround()
        }


        /**
         * ==========================
         * Scanner helpers
         * ==========================
         */


        /**
         * Check if artists are the same
         *
         *  Both null == same artists
         *  Either null == different artists
         */
        fun compareArtist(a: List<ArtistEntity>, b: List<ArtistEntity>): Boolean {
            if (a.isEmpty() && b.isEmpty()) {
                return true
            } else if (a.isEmpty() || b.isEmpty()) {
                return false
            }

            // compare entries
            if (a.size != b.size) {
                return false
            }
            val matchingArtists = a.filter { artist ->
                b.any { it.name.equals(artist.name, false) }
            }

            return matchingArtists.size == a.size
        }

        /**
         * Check if albums are the same
         *
         *  Both null == same albums
         *  Either null == different albums
         */
        fun compareAlbum(a: AlbumEntity?, b: AlbumEntity?): Boolean {
            if (a == null && b == null) return true
            if (a == null || b == null) return false

            return a.title.equals(b.title, false)
        }

        /**
         * Check the similarity of a song
         *
         * @param a
         * @param b
         * @param matchStrength How lax should the scanner be
         */
        fun compareM3uSong(
            a: Song,
            b: Song,
            matchStrength: ScannerM3uMatchCriteria = ScannerM3uMatchCriteria.LEVEL_1,
        ): Boolean {
            val matchStrength = when (matchStrength) {
                ScannerM3uMatchCriteria.LEVEL_1 -> ScannerMatchCriteria.LEVEL_1
                ScannerM3uMatchCriteria.LEVEL_2 -> ScannerMatchCriteria.LEVEL_2
                else -> ScannerMatchCriteria.LEVEL_1
            }
            return compareSong(a, b, matchStrength)
        }

        /**
         * Check the similarity of a song
         *
         * @param a
         * @param b
         * @param matchStrength How lax should the scanner be
         * @param strictFileNames Whether to consider file names
         */
        fun compareSong(
            a: Song,
            b: Song,
            matchStrength: ScannerMatchCriteria = ScannerMatchCriteria.LEVEL_2,
            strictFileNames: Boolean = false,
            strictFilePaths: Boolean = false,
        ): Boolean {
            /**
             * Compare file paths
             *
             * I draw the "user error" line here
             */
            fun closeEnough(): Boolean {
                return a.song.localPath == b.song.localPath
            }
            if (strictFilePaths) {
                return closeEnough()
            }
            // if match file names
            if (strictFileNames &&
                (a.song.localPath?.substringAfterLast('/') !=
                        b.song.localPath?.substringAfterLast('/'))
            ) {
                return false
            }

            // compare songs based on scanner strength
            return when (matchStrength) {
                ScannerMatchCriteria.LEVEL_1 -> a.song.title == b.song.title
                ScannerMatchCriteria.LEVEL_2 -> closeEnough() || (a.song.title == b.song.title &&
                        compareArtist(a.artists, b.artists))

                ScannerMatchCriteria.LEVEL_3 -> closeEnough() || (a.song.title == b.song.title &&
                        compareArtist(a.artists, b.artists) && compareAlbum(a.album, b.album))
            }
        }

        /**
         * Search for an artist on YouTube Music.
         */
        suspend fun youtubeSongLookup(query: String, songUrl: String?): List<MediaMetadata> {
            val ytmResult = ArrayList<MediaMetadata>()

            var exactSong: SongItem? = null
            if (songUrl != null) {
                runCatching {
                    YouTube.queue(listOf(songUrl.substringAfter("/watch?v=").substringBefore("&")))
                }.onSuccess {
                    exactSong = it.getOrNull()?.firstOrNull()
                }.onFailure {
                    reportException(it)
                }
            }

            // prefer song from url
            if (exactSong != null) {
                ytmResult.add(exactSong.toMediaMetadata())
                if (SCANNER_DEBUG)
                    Log.v(TAG, "Found exact song: ${exactSong.title} [${exactSong.id}]")
                return ytmResult
            }
            YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).onSuccess { result ->

                val foundSong = result.items.filter {
                    // TODO: might want to implement proper matching to remove outlandish results
                    it is SongItem
                }
                ytmResult.addAll(foundSong.map { (it as SongItem).toMediaMetadata() })

                if (SCANNER_DEBUG)
                    Log.v(TAG, "Remote song: ${foundSong.firstOrNull()?.title} [${foundSong.firstOrNull()?.id}]")
            }.onFailure {
                throw Exception("Failed to search on YouTube Music: ${it.message}")
            }

            return ytmResult
        }

        /**
         * Search for an artist on YouTube Music.
         *
         * If no artist is found, create one locally
         */
        suspend fun youtubeArtistLookup(query: String): ArtistEntity? {
            var ytmResult: ArtistEntity? = null

            // hit up YouTube for artist
            YouTube.search(query, YouTube.SearchFilter.FILTER_ARTIST).onSuccess { result ->

                val foundArtist = result.items.filter { it is ArtistItem }.firstOrNull {
                    // TODO: might want to implement smarter matching
                    it.title.equals(query, true)
                } as ArtistItem? ?: throw Exception("Failed to search: Artist not found on YouTube Music")
                ytmResult = ArtistEntity(
                    foundArtist.id,
                    foundArtist.title,
                    foundArtist.thumbnail,
                    foundArtist.channelId
                )

                if (SCANNER_DEBUG)
                    Log.v(TAG, "Found remote artist:  ${foundArtist.title} [${foundArtist.id}]")
            }.onFailure {
                throw Exception("Failed to search on YouTube Music")
            }

            return ytmResult
        }

        /**
         * Swap all participation(s) with old artist to use new artist
         *
         * p.s. This is here instead of DatabaseDao because it won't compile there because
         * "oooga boooga error in generated code"
         */
        fun swapArtists(old: ArtistEntity, new: ArtistEntity, database: MusicDatabase) {
            database.transaction {
                swapArtistsImmediately(old, new, this)
            }
        }

        fun swapAlbums(old: AlbumEntity, new: AlbumEntity, database: MusicDatabase) {
            database.transaction {
                swapAlbumsImmediately(old, new, this)
            }
        }

        fun swapGenres(old: GenreEntity, new: GenreEntity, database: MusicDatabase) {
            database.transaction {
                swapGenresImmediately(old, new, this)
            }
        }

        private fun swapArtistsImmediately(old: ArtistEntity, new: ArtistEntity, database: MusicDatabase) {
            with(database) {
                if (artistById(old.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent old artist in database with id: ${old.id}"))
                    return
                }
                if (artistById(new.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent new artist in database with id: ${new.id}"))
                    return
                }

                updateSongArtistMap(old.id, new.id)
                updateAlbumArtistMap(old.id, new.id)
                safeDeleteArtist(old.id)
            }
        }

        private fun swapAlbumsImmediately(old: AlbumEntity, new: AlbumEntity, database: MusicDatabase) {
            with(database) {
                if (albumById(old.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent old album in database with id: ${old.id}"))
                    return
                }
                if (albumById(new.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent new album in database with id: ${new.id}"))
                    return
                }

                updateSongAlbumMap(old.id, new.id)
                safeDeleteAlbum(old.id)
            }
        }

        private fun swapGenresImmediately(old: GenreEntity, new: GenreEntity, database: MusicDatabase) {
            with(database) {
                if (genreById(old.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent old album in database with id: ${old.id}"))
                    return
                }
                if (genreById(new.id) == null) {
                    reportException(Exception("Attempting to swap with non-existent new album in database with id: ${new.id}"))
                    return
                }

                updateSongGenreMap(old.id, new.id)
                safeDeleteGenre(old.id)
            }
        }
    }
}

class InvalidAudioFileException(message: String, cause: Throwable? = null) : Exception(message, cause)
class ScannerAbortException(message: String, cause: Throwable? = null) : Exception(message, cause)
class ScannerCriticalFailureException(message: String) : Throwable(message)
