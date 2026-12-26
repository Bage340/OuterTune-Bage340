package com.dd3boh.outertune.transfer

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.os.Build
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

internal object ForeignLibraryImport {
    // Format reference: MetrolistGroup/Metrolist 2408778d, GPL-3.0, BackupFormat.kt.
    // Fresh read-only adapter; not the donor restore implementation.
    private val sqlite = "SQLite format 3\u0000".toByteArray()
    private enum class Family(
        val label: String, val version: Int, val identity: String?, val wallDates: Boolean,
        val legacyInnerTune: Boolean = false, val nativeViFamily: Boolean = false,
    ) {
        OUTERTUNE("OuterTune schema 24", 24, "60f17cdf813784b22a3938f4141b4ba7", true),
        // GPL-3.0 format references: yuuichi-s/AsterTune@20ef3f2 (Room 23 JSON and BackupRestoreViewModel),
        // ItzSkyeYT/InterTune@67b8e7e (Room 27 JSON and BackupWriter). No restore code reused.
        ASTERTUNE("AsterTune schema 23", 23, "836919488e5757d9cd74c597b006469e", true),
        INTERTUNE("InterTune schema 27", 27, "97db64b5931f5806e29cedc562515673", true),
        // GPL-3.0 format references: z-huang/InnerTune@bfba5ec, Malopieds/InnerTune@d696dd0,
        // Room 12/14 JSON, BackupRestoreViewModel and Converters respectively.
        INNERTUNE("InnerTune schema 12", 12, "8db3d5731dbcc716a90427d4dde63c66", true, true),
        MALOPIEDS("InnerTune (Malopieds) schema 14", 14, "8d828b8d2d5ddc5730c653d29c853ff0", true, true),
        // GPL-3.0 references: vfsfitvnm/ViMusic@6e83b8b and fast4x/RiMusic@9d1fdbf:
        // Room JSON 23/27, Android settings' checkpointed SQLite export, and service PlaybackStats.
        VIMUSIC("ViMusic schema 23", 23, "205c24811149a247279bcbfdc2d6c396", false, nativeViFamily = true),
        RIMUSIC("RiMusic Android schema 27", 27, "2cc96339f3c4d18e5f5475a3975033c5", false, nativeViFamily = true),
        // GPL-3.0: maxrave-dev/SimpMusic@04b39c5 Android backupNative and core@1670c8c Room 34.
        SIMPMUSIC("SimpMusic Android schema 34", 34, "04bf6ccc3ae79d18766762b85033b991", false),
        METROLIST("Metrolist Android format 2 / schema 69", 69, null, false),
        KREATE("Kreate 2.3.0 / profile schema 36", 36, "ea5fa3984c255a9dd567e5e6726ee696", false),
        // GPL-3.0 format only: rukamori/ArchiveTune@210a0f4; identity from the stock FOSS native SAF export.
        ARCHIVETUNE("ArchiveTune FOSS 16.1.0 / schema 41", 41, "39648c9c87925705caf2946d1585735a", true),
    }

    private data class Archive(
        val databaseVersion: Int?,
        val hasAsterArchive: Boolean,
        val simpLibrary: Boolean,
        val archiveTunePair: Boolean,
        val metrolistVersionDefaulted: Boolean,
    )

    private val archiveTuneMembers = setOf("song.db", "song.db-wal")
    private val allowedArchiveNames = archiveTuneMembers + setOf(
        "Music Database", "backup.json", "settings.json", "settings.preferences_pb", "missing_song_archive.json",
    )
    private val archiveTuneProjection = mapOf(        "song" to listOf("id", "title", "titleOverride", "duration", "thumbnailUrl", "albumId", "albumName", "albumArtist", "trackNumber", "discNumber", "explicit", "year", "date", "dateModified", "liked", "likedDate", "totalPlayTime", "inLibrary", "dateDownload", "isMusicVideo", "isPodcast", "isLocal"),
        "playlist" to listOf("id", "name", "browseId", "createdAt", "lastUpdateTime", "isEditable", "bookmarkedAt", "remoteSongCount", "playEndpointParams", "thumbnailUrl", "shuffleEndpointParams", "radioEndpointParams", "customOrder", "isLocal", "isAutoSync", "songSortType", "songSortDescending", "isHidden"),
        "playlist_song_map" to listOf("id", "playlistId", "songId", "position", "setVideoId"),
        "song_artist_map" to listOf("songId", "artistId", "position"),
        "artist" to listOf("id", "name", "thumbnailUrl", "channelId", "lastUpdateTime", "bookmarkedAt", "blockedAt", "isLocal"),
        "room_master_table" to listOf("id", "identity_hash"),
    )
    private const val maxDatabase = 64 * 1024 * 1024
    private const val maxManifest = 16 * 1024
    private const val metrolistRoom69Identity = "1bec83ca2ed6d6a123d06586bbac8e08"
    private val videoId = Regex("[A-Za-z0-9_-]{11}")

    private fun isZip(bytes: ByteArray) = bytes.size >= 4 &&
        bytes[0] == 80.toByte() && bytes[1] == 75.toByte() &&
        bytes[2] == 3.toByte() && bytes[3] == 4.toByte()

    fun recognizes(bytes: ByteArray): Boolean = isZip(bytes) || bytes.take(sqlite.size).toByteArray().contentEquals(sqlite)

    data class Source(
        val label: String, val document: TransferDocument, val history: List<ForeignHistoryRow>,
        val manual: ForeignManualRead = ForeignManualRead(),
    )

    suspend fun read(bytes: ByteArray, cache: File): Source {
        if (bytes.size > TransferLimits.MAX_BYTES || !recognizes(bytes)) fail()
        val file = File.createTempFile("outertune-transfer-", ".db", cache)
        val wal = File(file.path + "-wal")
        val shm = File(file.path + "-shm")
        try {
            val archive = if (isZip(bytes)) unpack(bytes, file, wal) else {
                file.writeBytes(bytes)
                null
            }
            val header = ByteArray(sqlite.size)
            DataInputStream(file.inputStream()).use { it.readFully(header) }
            if (!header.contentEquals(sqlite)) fail()
            val archiveTunePages = if (archive?.archiveTunePair == true) {
                // Older Android SQLite versions cannot reliably open this paired WAL read-only.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) fail()
                ArchiveTuneLibraryWal.committedPageCount(file, wal, maxDatabase)
            } else null
            return SQLiteDatabase.openDatabase(
                file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            ).use { database ->
                // Keep all queries read-only and use fixed names, never SQL from the backup.
                database.rawQuery("PRAGMA query_only=ON", null).use { it.moveToFirst() }
                if (archiveTunePages != null) {
                    if (!database.isReadOnly) fail()
                    database.rawQuery("PRAGMA trusted_schema=OFF", null).use { it.moveToFirst() }
                    requireArchiveTuneProjection(database)
                    database.rawQuery("PRAGMA page_count", null).use {
                        if (!it.moveToFirst() || it.getInt(0) != archiveTunePages) fail()
                    }
                    database.rawQuery("PRAGMA quick_check(1)", null).use {
                        if (!it.moveToFirst() || it.getString(0) != "ok") fail()
                    }
                }
                val version = database.rawQuery("PRAGMA user_version", null).use {
                    if (!it.moveToFirst()) fail()
                    it.getInt(0)
                }
                val family = when {
                    archive?.databaseVersion == null -> {
                        requireTable(database, "room_master_table")
                        val room = database.rawQuery("SELECT identity_hash FROM room_master_table WHERE id=42", null).use {
                            if (!it.moveToFirst()) fail()
                            it.getString(0)
                        }
                        Family.entries.singleOrNull { it.version == version && it.identity != null && it.identity == room }
                            ?.takeIf { archive?.hasAsterArchive != true || it == Family.ASTERTUNE }
                            ?.takeIf { (!it.nativeViFamily && it != Family.KREATE) || archive == null }
                            ?.takeIf { (it == Family.SIMPMUSIC) == (archive?.simpLibrary == true) }
                            ?.takeIf { (it == Family.ARCHIVETUNE) == (archive?.archiveTunePair == true) }
                            ?: fail()
                    }
                    archive?.databaseVersion == 69 && version == 69 && !archive.hasAsterArchive && !archive.simpLibrary -> {
                        if (archive.metrolistVersionDefaulted && !isExactMetrolistRoom69(database)) fail()
                        Family.METROLIST
                    }
                    else -> fail()
                }
                when {
                    family.nativeViFamily -> extractNativeVi(database, family)
                    family == Family.SIMPMUSIC -> Source(family.label, extractSimpMusic(database), emptyList())
                    family == Family.KREATE -> Source(family.label, KreateProfileRead.read(database, bytes, ::displayedDuration), emptyList())
                    else -> Source(
                        family.label, extract(database, family),
                        history = if (family == Family.OUTERTUNE) readHistory(database) else emptyList(),
                        manual = if (family == Family.METROLIST) readMetrolistManual(database) else ForeignManualRead(),
                    )
                }
            }
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (failure: TransferException) {
            throw failure
        } catch (_: Exception) {
            fail()
        } finally {
            // Delete only the transient names paired with this unique app-private scratch file.
            file.delete()
            wal.delete()
            shm.delete()
        }
    }

    private suspend fun unpack(bytes: ByteArray, file: File, wal: File): Archive {
        fun u16(position: Int) = (bytes[position].toInt() and 255) or
            ((bytes[position + 1].toInt() and 255) shl 8)
        fun u32(position: Int) = u16(position).toLong() + (u16(position + 2).toLong() shl 16)
        val end = if (bytes.size >= 22) (bytes.size - 22 downTo maxOf(0, bytes.size - 65_557)).firstOrNull {
            u32(it) == 0x06054b50L && it + 22 + u16(it + 20) == bytes.size
        } ?: fail() else fail()
        val entryCount = u16(end + 10)
        if (u16(end + 4) != 0 || u16(end + 6) != 0 || u16(end + 8) != entryCount ||
            entryCount !in 1..4 || u32(end + 12) + u32(end + 16) != end.toLong() || u32(end + 12) == 0L
        ) fail()
        var manifest: Int? = null
        var metrolistVersionDefaulted = false
        var total = 0
        val names = HashSet<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (entry.isDirectory || name !in allowedArchiveNames || !names.add(name)) fail()
                // WAL only survives the exact ArchiveTune pair check below; SHM/journal never accepted.
                val limit = when (name) {
                    "song.db", "Music Database", "song.db-wal" -> maxDatabase
                    "backup.json" -> maxManifest
                    else -> TransferLimits.MAX_BYTES
                }
                val buffer = ByteArray(8192)
                var count = 0
                val sink: OutputStream? = when (name) {
                    "song.db", "Music Database" -> file.outputStream()
                    "song.db-wal" -> wal.outputStream()
                    "backup.json" -> ByteArrayOutputStream()
                    else -> null // Never parse or retain foreign settings.
                }
                try {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = zip.read(buffer)
                        if (size == -1) break
                        count += size
                        total += size
                        if (count > limit || total > maxDatabase || size == 0) fail()
                        sink?.write(buffer, 0, size)
                    }
                    if (name == "backup.json") {
                        val value = Json.parseToJsonElement((sink as ByteArrayOutputStream).toString("UTF-8")) as? JsonObject
                            ?: fail()
                        if ((value["platform"] as? JsonPrimitive)?.content != "ANDROID") fail()
                        manifest = (value["databaseVersion"] as? JsonPrimitive)?.intOrNull ?: fail()
                        if ("formatVersion" !in value) {
                            // v14.1.0 BackupManifest defaults to 2; its native encoder omits
                            // the default. Admit only the observed Android envelope and Room identity.
                            if (value.keys != setOf("platform", "databaseVersion") || manifest != 69) fail()
                            metrolistVersionDefaulted = true
                        } else if ((value["formatVersion"] as? JsonPrimitive)?.intOrNull != 2) fail()
                    }
                } finally {
                    sink?.close()
                }
            }
        }
        val simpLibrary = "Music Database" in names
        if (names.size != entryCount ||
            (if (simpLibrary) names.any { it != "Music Database" && it != "settings.preferences_pb" } else "song.db" !in names)
        ) fail()
        val archiveTunePair = names == archiveTuneMembers
        if ("song.db-wal" in names && !archiveTunePair) fail()
        if (metrolistVersionDefaulted &&
            (names - "settings.json") != setOf("backup.json", "song.db")
        ) fail()
        return Archive(manifest, "missing_song_archive.json" in names, simpLibrary, archiveTunePair, metrolistVersionDefaulted)
    }

    private fun requireArchiveTuneProjection(db: SQLiteDatabase) {
        for ((table, expected) in archiveTuneProjection) {
            requireTable(db, table)
            db.rawQuery("PRAGMA table_xinfo($table)", null).use { cursor ->
                val columns = buildList {
                    while (cursor.moveToNext()) {
                        if (cursor.columnCount < 7 || cursor.getInt(6) != 0) fail()
                        if (size >= expected.size) fail()
                        add(cursor.getString(1))
                    }
                }
                if (columns != expected) fail()
            }
        }
    }

    private fun requireTable(db: SQLiteDatabase, name: String) {
        db.rawQuery("SELECT type, sql FROM sqlite_master WHERE name = ?", arrayOf(name)).use {
            if (!it.moveToFirst() || it.getString(0) != "table" ||
                !it.getString(1).trimStart().startsWith("CREATE TABLE", ignoreCase = true)
            ) fail()
        }
    }

    private fun isExactMetrolistRoom69(db: SQLiteDatabase): Boolean {
        requireTable(db, "room_master_table")
        return db.rawQuery("SELECT identity_hash FROM room_master_table WHERE id=42", null).use {
            it.moveToFirst() && it.getString(0) == metrolistRoom69Identity && !it.moveToNext()
        }
    }

    /**
     * Only the separate active user field in the exact Android Metrolist v14.1.0 Room69.
     * Format reference: MetrolistGroup/Metrolist@411fe60, GPL-3.0 source (LyricsEntity,
     * LyricsRepository and editor); no provider fallback and no donor restore code.
     */
    private suspend fun readMetrolistManual(db: SQLiteDatabase): ForeignManualRead {
        try {
            if (!isExactMetrolistRoom69(db)) return ForeignManualRead()
            requireTable(db, "lyrics")
            val hasActiveText = db.rawQuery("PRAGMA table_xinfo(lyrics)", null).use {
                var found = false
                while (it.moveToNext()) {
                    if (it.columnCount >= 7 && it.getInt(6) == 0 && it.getString(1) == "userLyrics" &&
                        it.getString(2).equals("TEXT", ignoreCase = true)
                    ) found = true
                }
                found
            }
            if (!hasActiveText) return ForeignManualRead()
            val active = db.rawQuery("SELECT count(*) FROM lyrics WHERE userLyrics IS NOT NULL", null).use {
                if (!it.moveToFirst()) return ForeignManualRead()
                it.getInt(0)
            }
            if (active == 0 || active > 750) return ForeignManualRead(examined = active)
            var chars = 0
            val rows = mutableListOf<ForeignManualLyric>()
            db.rawQuery(
                "SELECT l.id, CASE WHEN length(l.userLyrics)<=CAST(? AS INTEGER) AND s.isLocal=0 THEN l.userLyrics END " +
                    "FROM lyrics l LEFT JOIN song s ON s.id=l.id " +
                    "WHERE l.userLyrics IS NOT NULL ORDER BY l.id LIMIT 751",
                arrayOf(MetrolistManualText.maxChars.toString()),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    if (cursor.isNull(1)) continue
                    val id = cursor.getString(0)
                    if (!videoId.matches(id)) continue
                    val field = cursor.getString(1)
                    chars += field.length
                    if (chars > 2 * 1024 * 1024) return ForeignManualRead(examined = active)
                    val lyrics = MetrolistManualText.parse(field) ?: continue
                    rows.add(ForeignManualLyric(id, lyrics))
                }
            }
            return ForeignManualRead(rows, active)
        } catch (_: TransferException) {
            // A missing/unrecognized optional table does not invalidate the verified library adapter.
            return ForeignManualRead()
        } catch (_: SQLiteException) {
            return ForeignManualRead()
        }
    }

    private suspend fun extract(db: SQLiteDatabase, family: Family): TransferDocument {
        for (table in listOf("song", "playlist", "playlist_song_map", "song_artist_map", "artist")) requireTable(db, table)
        val artists = mutableMapOf<String, MutableList<String>>()
        var artistChars = 0
        db.rawQuery(
            "SELECT m.songId, a.name FROM song_artist_map m JOIN artist a ON a.id=m.artistId " +
                "ORDER BY m.songId, m.position LIMIT " + (TransferLimits.MAX_TRACKS * 32 + 1), null,
        ).use { cursor ->
            var rowCount = 0
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++rowCount > TransferLimits.MAX_TRACKS * 32) fail()
                val values = artists.getOrPut(cursor.getString(0)) { mutableListOf() }
                if (values.size >= 32) fail()
                val name = cursor.getString(1)
                TransferValidation.field(name, "Artist", allowEmpty = false)
                artistChars += name.length
                if (artistChars > TransferLimits.MAX_BYTES) fail()
                values.add(name)
            }
        }
        val songs = linkedMapOf<String, TransferTrack>()
        val verifiedDates = family.wallDates
        val localProjection = if (family.legacyInnerTune) "0" else "isLocal"
        val likedDateProjection = if (family.legacyInnerTune) "NULL" else "likedDate"
        val dateProjection = if (verifiedDates) ", $likedDateProjection, inLibrary" else ""
        val archiveTune = family == Family.ARCHIVETUNE
        val songFilter = if (archiveTune) "WHERE isPodcast=0 " else ""
        db.rawQuery(
            "SELECT id, title, duration, albumName, liked, inLibrary IS NOT NULL, $localProjection$dateProjection FROM song " +
                songFilter + "ORDER BY id LIMIT " + (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            var scanned = 0
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++scanned > TransferLimits.MAX_TRACKS) fail()
                val id = cursor.getString(0)
                val isLocal = cursor.getInt(6) != 0
                if (!isLocal && !videoId.matches(id)) continue
                val track = TransferTrack(
                    if (isLocal) TrackSource.LOCAL else TrackSource.YOUTUBE,
                    id, cursor.getString(1), artists[id].orEmpty(), cursor.getString(3),
                    cursor.getLong(2).takeIf { it in 0..86400 }?.toInt(),
                    localUri = null, // A foreign path does not prove access; never resolve it automatically.
                    liked = cursor.getInt(4) != 0, inLibrary = cursor.getInt(5) != 0,
                    originalLikedDate = if (verifiedDates && !cursor.isNull(7)) recordedWallDate(cursor.getLong(7)) else null,
                    originalLibraryDate = if (verifiedDates && !cursor.isNull(8)) recordedWallDate(cursor.getLong(8)) else null,
                )
                if (songs.put(id, track) != null) fail()
            }
        }
        val bookmarkProjection = if (family.legacyInnerTune) "0" else "bookmarkedAt IS NOT NULL"
        val playlistDetails = linkedMapOf<String, Pair<String, Boolean>>()
        val playlistFilter = if (archiveTune) "WHERE isHidden=0 " else ""
        db.rawQuery(
            "SELECT id, name, $bookmarkProjection FROM playlist " + playlistFilter +
                "ORDER BY id LIMIT " + (TransferLimits.MAX_PLAYLISTS + 1),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (playlistDetails.size >= TransferLimits.MAX_PLAYLISTS) fail()
                if (playlistDetails.put(cursor.getString(0), cursor.getString(1) to (cursor.getInt(2) != 0)) != null) fail()
            }
        }
        val library = songs.values.filter { it.inLibrary || it.liked }
        val memberships = mutableMapOf<String, MutableList<TransferTrack>>()
        val orderedMemberships = if (archiveTune) {
            "SELECT m.playlistId, m.songId, m.position, m.id FROM playlist_song_map m " +
                "JOIN playlist p ON p.id=m.playlistId WHERE p.isHidden=0 ORDER BY m.playlistId,m.position,m.id LIMIT "
        } else "SELECT playlistId, songId, position, id FROM playlist_song_map ORDER BY playlistId, position, id LIMIT "
        db.rawQuery(orderedMemberships + (TransferLimits.MAX_TRACKS + 1), null).use { cursor ->
            var rows = 0
            var total = library.size
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++rows > TransferLimits.MAX_TRACKS) fail()
                val sourceId = cursor.getString(0)
                if (sourceId !in playlistDetails) fail()
                val song = songs[cursor.getString(1)] ?: continue
                if (++total > TransferLimits.MAX_TRACKS) fail()
                memberships.getOrPut(sourceId) { mutableListOf() }.add(song)
            }
        }
        val playlists = playlistDetails.map { (id, value) ->
            // No foreign browseId/ownership, even if the donor playlist was synchronized.
            val safeId = MessageDigest.getInstance("SHA-256")
                .digest((family.label + "\u0000" + id).toByteArray()).joinToString("") { "%02x".format(it) }
            TransferPlaylist("foreign-" + safeId, value.first, memberships[id].orEmpty(), bookmarked = value.second)
        }
        return TransferDocument(library, playlists).also(TransferValidation::validate)
    }

    private suspend fun extractSimpMusic(db: SQLiteDatabase): TransferDocument {
        for (table in listOf("song", "local_playlist", "pair_song_local_playlist")) requireTable(db, table)
        val songs = linkedMapOf<String, TransferTrack>()
        db.rawQuery(
            "SELECT videoId,title,artistName,albumName,durationSeconds,liked FROM song ORDER BY videoId LIMIT " +
                (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            var scanned = 0
            var artistChars = 0
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++scanned > TransferLimits.MAX_TRACKS) fail()
                val id = cursor.getString(0)
                if (!videoId.matches(id)) continue
                val artists = cursor.getString(2)?.let { raw ->
                    if (raw.length > TransferLimits.MAX_LINE_CHARS) fail()
                    val array = Json.parseToJsonElement(raw) as? JsonArray ?: fail()
                    if (array.size > 32) fail()
                    array.map { value ->
                        val artist = (value as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: fail()
                        TransferValidation.field(artist, "Artist", allowEmpty = false)
                        artistChars += artist.length
                        if (artistChars > TransferLimits.MAX_BYTES) fail()
                        artist
                    }
                }.orEmpty()
                if (songs.put(id, TransferTrack(
                        TrackSource.YOUTUBE, id, cursor.getString(1), artists, cursor.getString(3),
                        if (cursor.isNull(4)) null else cursor.getLong(4).takeIf { it in 0L..86400L }?.toInt(),
                        liked = cursor.getInt(5) == 1,
                    )) != null
                ) fail()
            }
        }
        val library = songs.values.filter(TransferTrack::liked)
        val details = linkedMapOf<Long, String>()
        db.rawQuery("SELECT id,title FROM local_playlist ORDER BY id LIMIT " + (TransferLimits.MAX_PLAYLISTS + 1), null)
            .use { cursor ->
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    if (details.size >= TransferLimits.MAX_PLAYLISTS) fail()
                    if (details.put(cursor.getLong(0), cursor.getString(1)) != null) fail()
                }
            }
        val memberships = mutableMapOf<Long, MutableList<TransferTrack>>()
        db.rawQuery(
            "SELECT playlistId,songId FROM pair_song_local_playlist ORDER BY playlistId,position,id LIMIT " +
                (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            var scanned = 0
            var total = library.size
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++scanned > TransferLimits.MAX_TRACKS) fail()
                val list = cursor.getLong(0)
                if (list !in details) fail()
                val song = songs[cursor.getString(1)] ?: continue
                if (++total > TransferLimits.MAX_TRACKS) fail()
                memberships.getOrPut(list) { mutableListOf() }.add(song)
            }
        }
        val playlists = details.map { (id, name) ->
            TransferPlaylist("foreign-" + sha256("simpmusic-v34\u0000$id"), name, memberships[id].orEmpty())
        }
        return TransferDocument(library, playlists).also(TransferValidation::validate)
    }

    private suspend fun extractNativeVi(db: SQLiteDatabase, family: Family): Source {
        for (table in listOf("Song", "Playlist", "SongPlaylistMap", "Event")) requireTable(db, table)
        val zone = java.time.ZoneId.systemDefault()
        val songs = linkedMapOf<String, TransferTrack>()
        db.rawQuery(
            "SELECT id,title,artistsText,durationText,likedAt FROM Song ORDER BY id LIMIT " +
                (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            var scanned = 0
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++scanned > TransferLimits.MAX_TRACKS) fail()
                val id = cursor.getString(0)
                if (!videoId.matches(id)) continue // Holds no proven MediaStore/SAF identity.
                val likedEpoch = cursor.getLong(4).takeIf { it in 1L..4_102_444_800_000L }
                val artist = cursor.getString(2)?.takeIf(String::isNotBlank)
                if (artist != null) TransferValidation.field(artist, "Artist", allowEmpty = false)
                val track = TransferTrack(
                    TrackSource.YOUTUBE, id, cursor.getString(1), listOfNotNull(artist),
                    durationSeconds = displayedDuration(cursor.getString(3)),
                    liked = likedEpoch != null, // RiMusic's negative dislike sentinel must never become like.
                    originalLikedDate = likedEpoch?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) },
                )
                if (songs.put(id, track) != null) fail()
            }
        }
        val library = songs.values.filter(TransferTrack::liked)
        val details = linkedMapOf<Long, String>()
        db.rawQuery("SELECT id,name FROM Playlist ORDER BY id LIMIT " + (TransferLimits.MAX_PLAYLISTS + 1), null)
            .use { cursor ->
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    if (details.size >= TransferLimits.MAX_PLAYLISTS) fail()
                    if (details.put(cursor.getLong(0), cursor.getString(1)) != null) fail()
                }
            }
        val memberships = mutableMapOf<Long, MutableList<TransferTrack>>()
        db.rawQuery(
            "SELECT playlistId,songId FROM SongPlaylistMap ORDER BY playlistId,position,songId LIMIT " +
                (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            var scanned = 0
            var total = library.size
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++scanned > TransferLimits.MAX_TRACKS) fail()
                val id = cursor.getLong(0)
                if (id !in details) fail()
                val song = songs[cursor.getString(1)] ?: continue
                if (++total > TransferLimits.MAX_TRACKS) fail()
                memberships.getOrPut(id) { mutableListOf() }.add(song)
            }
        }
        val namespace = if (family == Family.VIMUSIC) "vimusic-v23" else "rimusic-v27"
        val playlists = details.map { (id, name) ->
            TransferPlaylist("foreign-" + sha256("$namespace\u0000$id"), name, memberships[id].orEmpty())
        }
        val events = ArrayList<ForeignHistoryRow>()
        db.rawQuery(
            "SELECT id,songId,timestamp,playTime FROM Event ORDER BY id LIMIT " + (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            var scanned = 0
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++scanned > TransferLimits.MAX_TRACKS) fail()
                val id = cursor.getLong(0)
                val song = cursor.getString(1)
                val epoch = cursor.getLong(2)
                val duration = cursor.getLong(3)
                if (song !in songs || id <= 0L || epoch !in 1L..4_102_444_800_000L || duration !in 1L..86_400_000L) continue
                val local = LocalDateTime.ofInstant(Instant.ofEpochMilli(epoch), zone)
                val wallEncoding = local.toInstant(ZoneOffset.UTC).toEpochMilli()
                events.add(ForeignHistoryRow(
                    song, wallEncoding, duration, "foreign:$namespace:" + sha256("$id:$song:$epoch:$duration"),
                    endedAtEpochMs = epoch,
                ))
            }
        }
        return Source(family.label, TransferDocument(library, playlists).also(TransferValidation::validate), events)
    }

    private val durationPattern = Regex("[0-9]{1,4}:[0-5][0-9](?::[0-5][0-9])?")
    private fun displayedDuration(text: String?): Int? {
        if (text == null || !durationPattern.matches(text)) return null
        return text.split(':').fold(0) { total, part -> 60 * total + part.toInt() }.takeIf { it in 0..86400 }
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun recordedWallDate(encoded: Long): LocalDateTime? =
        encoded.takeIf { it in 0L..4_102_444_800_000L }
            ?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneOffset.UTC) }

    private suspend fun readHistory(db: SQLiteDatabase): List<ForeignHistoryRow> {
        requireTable(db, "event")
        val results = ArrayList<ForeignHistoryRow>()
        db.rawQuery(
            "SELECT e.id,e.songId,e.timestamp,e.playTime,s.isLocal FROM event e JOIN song s ON s.id=e.songId " +
                "ORDER BY e.id LIMIT " + (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            var scanned = 0
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (++scanned > TransferLimits.MAX_TRACKS) fail()
                val event = cursor.getLong(0)
                val song = cursor.getString(1)
                val time = cursor.getLong(2)
                val watched = cursor.getLong(3)
                if (cursor.getInt(4) != 0 || !videoId.matches(song) || event <= 0 ||
                    time !in 0L..4_102_444_800_000L || watched !in 1L..86_400_000L ||
                    cursor.isNull(2) || cursor.isNull(3)
                ) continue
                val key = MessageDigest.getInstance("SHA-256")
                    .digest("outertune-v24:$event:$song:$time:$watched".toByteArray())
                    .joinToString("") { "%02x".format(it) }
                results.add(ForeignHistoryRow(song, time, watched, "foreign:outertune-v24:$key"))
            }
        }
        return results
    }

    private fun fail(): Nothing = throw TransferException("Unsupported or damaged foreign library backup")
}
