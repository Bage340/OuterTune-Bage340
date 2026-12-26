package com.dd3boh.outertune.transfer

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Only a standalone export via Kreate 2.3.0's ExportDatabaseActivity, scoped by the
 * donor to one active profile. Format reference (schema 36, Song and exporter):
 * knighthat/Kreate@37e724decaaffb66a7ecdfdc7946d314c8593334, GPL-3.0.
 * A fresh projection, not a donor restore or a reader for all-profile ZIPs.
 */
internal object KreateProfileRead {
    private data class Column(val name: String, val type: String, val required: Boolean, val key: Int)

    private val projection = mapOf(
        "songs" to listOf(
            Column("id", "TEXT", true, 1), Column("title", "TEXT", true, 0),
            Column("artists", "TEXT", false, 0), Column("duration", "TEXT", false, 0),
            Column("thumbnail_url", "TEXT", false, 0), Column("liked_at", "INTEGER", false, 0),
            Column("total_playtime", "INTEGER", true, 0), Column("is_explicit", "INTEGER", true, 0),
            Column("is_local", "INTEGER", true, 0),
        ),
        "playlists" to listOf(
            Column("name", "TEXT", true, 0), Column("browse_id", "TEXT", false, 0),
            Column("editable", "INTEGER", true, 0), Column("youtube", "INTEGER", true, 0),
            Column("id", "INTEGER", true, 1), Column("is_pinned", "INTEGER", true, 0),
            Column("is_monthly", "INTEGER", true, 0),
        ),
        "song_playlist_map" to listOf(
            Column("song_id", "TEXT", true, 1), Column("playlist_id", "INTEGER", true, 2),
            Column("position", "INTEGER", true, 0), Column("set_video_id", "TEXT", false, 0),
        ),
    )
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private const val localLists =
        "p.youtube=0 AND p.is_monthly=0 AND (p.browse_id IS NULL OR p.browse_id='')"

    suspend fun read(db: SQLiteDatabase, bytes: ByteArray, duration: (String?) -> Int?): TransferDocument {
        if (!db.isReadOnly) fail()
        db.rawQuery("PRAGMA trusted_schema=OFF", null).use { it.moveToFirst() }
        for ((table, columns) in projection) {
            db.rawQuery("SELECT type,sql FROM sqlite_master WHERE name = ?", arrayOf(table)).use {
                if (!it.moveToFirst() || it.getString(0) != "table" ||
                    !it.getString(1).trimStart().startsWith("CREATE TABLE", ignoreCase = true) ||
                    it.moveToNext()
                ) fail()
            }
            db.rawQuery("PRAGMA table_xinfo($table)", null).use { cursor ->
                for (column in columns) {
                    if (!cursor.moveToNext() || cursor.columnCount < 7 || cursor.getInt(6) != 0 ||
                        cursor.getString(1) != column.name || cursor.getString(2) != column.type ||
                        cursor.getInt(3) != (if (column.required) 1 else 0) || cursor.getInt(5) != column.key
                    ) fail()
                }
                if (cursor.moveToNext()) fail()
            }
        }
        val pageBytes = db.rawQuery("PRAGMA page_size", null).use {
            if (!it.moveToFirst()) fail()
            it.getLong(0)
        }
        db.rawQuery("PRAGMA page_count", null).use {
            if (!it.moveToFirst() || pageBytes !in 512L..65_536L ||
                it.getLong(0) != bytes.size.toLong() / pageBytes || bytes.size.toLong() % pageBytes != 0L
            ) fail()
        }
        db.rawQuery("PRAGMA quick_check(1)", null).use {
            if (!it.moveToFirst() || it.getString(0) != "ok" || it.moveToNext()) fail()
        }
        currentCoroutineContext().ensureActive()

        // Integer playlist IDs start over in each profile, and the standalone file does not
        // identify its owning profile. Scope them to exact selected file bytes, not a name.
        val snapshot = sha256(bytes)
        val zone = ZoneId.systemDefault()
        val tracks = linkedMapOf<String, TransferTrack>()
        db.rawQuery(
            "SELECT s.id,s.title,s.artists,s.duration,s.liked_at,s.is_local FROM songs s " +
                "WHERE s.liked_at>0 OR EXISTS (SELECT 1 FROM song_playlist_map m " +
                "JOIN playlists p ON p.id=m.playlist_id WHERE m.song_id=s.id AND $localLists) " +
                "ORDER BY s.id LIMIT " + (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (tracks.size >= TransferLimits.MAX_TRACKS ||
                    cursor.getType(5) != Cursor.FIELD_TYPE_INTEGER || cursor.getLong(5) !in 0L..1L ||
                    (!cursor.isNull(4) && cursor.getType(4) != Cursor.FIELD_TYPE_INTEGER)
                ) fail()
                val rawId = cursor.getString(0)
                val portable = cursor.getLong(5) == 0L && videoId.matches(rawId)
                val liked = cursor.getLong(4).takeIf { it in 1L..4_102_444_800_000L }
                val track = TransferTrack(
                    source = if (portable) TrackSource.YOUTUBE else TrackSource.LOCAL,
                    stableId = if (portable) rawId else "unresolved-" +
                        sha256("kreate36\u0000$snapshot\u0000$rawId".toByteArray()),
                    title = cursor.getString(1),
                    artists = listOfNotNull(cursor.getString(2)?.takeIf(String::isNotBlank)),
                    durationSeconds = duration(cursor.getString(3)),
                    liked = liked != null,
                    originalLikedDate = liked?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) },
                )
                if (tracks.put(rawId, track) != null) fail()
            }
        }
        val library = tracks.values.filter(TransferTrack::liked)
        val playlists = linkedMapOf<Long, String>()
        db.rawQuery(
            "SELECT p.id,p.name FROM playlists p WHERE $localLists ORDER BY p.id LIMIT " +
                (TransferLimits.MAX_PLAYLISTS + 1), null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val id = cursor.getLong(0)
                if (id <= 0L || playlists.size >= TransferLimits.MAX_PLAYLISTS ||
                    playlists.put(id, cursor.getString(1)) != null
                ) fail()
            }
        }
        val memberships = mutableMapOf<Long, MutableList<TransferTrack>>()
        val lastPosition = mutableMapOf<Long, Long>()
        var count = library.size
        db.rawQuery(
            "SELECT m.playlist_id,m.song_id,m.position FROM song_playlist_map m " +
                "JOIN playlists p ON p.id=m.playlist_id WHERE $localLists " +
                "ORDER BY m.playlist_id,m.position,m.song_id LIMIT " + (TransferLimits.MAX_TRACKS + 1), null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val id = cursor.getLong(0)
                val position = cursor.getLong(2)
                if (++count > TransferLimits.MAX_TRACKS || id !in playlists ||
                    cursor.getType(2) != Cursor.FIELD_TYPE_INTEGER || position < 0 ||
                    position <= (lastPosition.put(id, position) ?: -1L)
                ) fail()
                // The exact donor primary key (song_id,playlist_id) admits one occurrence.
                val song = tracks[cursor.getString(1)] ?: fail()
                memberships.getOrPut(id) { mutableListOf() }.add(song)
            }
        }
        return TransferDocument(library, playlists.map { (id, name) ->
            TransferPlaylist("foreign-" + sha256("kreate36\u0000$snapshot\u0000$id".toByteArray()), name, memberships[id].orEmpty())
        }).also(TransferValidation::validate)
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    private fun fail(): Nothing = throw TransferException("Unsupported or damaged foreign library backup")
}
