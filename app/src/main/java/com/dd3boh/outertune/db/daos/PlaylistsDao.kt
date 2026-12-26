package com.dd3boh.outertune.db.daos

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.dd3boh.outertune.constants.PlaylistFilter
import com.dd3boh.outertune.constants.PlaylistSortType
import com.dd3boh.outertune.db.PlaylistLibraryResult
import com.dd3boh.outertune.db.entities.Playlist
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistFolderEntity
import com.dd3boh.outertune.db.entities.PlaylistFolderMutationStatus
import com.dd3boh.outertune.utils.PlaylistFolders
import com.dd3boh.outertune.db.entities.PlaylistSong
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.canReorderLocalOccurrences
import com.dd3boh.outertune.extensions.reversed
import com.zionhuang.innertube.models.PlaylistItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime


/*
 * Logic related to playlists entities and their mapping
 */

@Dao
interface PlaylistsDao {

    @Query("SELECT * FROM playlist_folder ORDER BY path COLLATE NOCASE")
    fun playlistFolders(): Flow<List<PlaylistFolderEntity>>

    @Query("SELECT path FROM playlist_folder")
    fun playlistFolderPaths(): List<String>

    @Query("SELECT * FROM playlist")
    fun playlistEntities(): List<PlaylistEntity>

    @Transaction
    fun removeMissingRemotePlaylistBookmarks(remoteBrowseIds: List<String>): Int {
        val remoteIds = remoteBrowseIds.toHashSet()
        return playlistEntities().filter {
            !it.isLocal && !it.isLocalBookmark && it.bookmarkedAt != null &&
                it.browseId != null && it.browseId !in remoteIds
        }.sumOf { clearRemotePlaylistBookmark(it.id) }
    }

    @Query("""UPDATE playlist SET bookmarkedAt = NULL WHERE id = :playlistId
        AND isLocal = 0 AND isLocalBookmark = 0 AND bookmarkedAt IS NOT NULL""")
    fun clearRemotePlaylistBookmark(playlistId: String): Int

    @Query("""UPDATE playlist SET bookmarkedAt = :bookmarkedAt WHERE id = :playlistId
        AND bookmarkedAt IS NULL AND isLocalBookmark = 0 AND isLocal = 0""")
    fun restoreRemotePlaylistBookmark(playlistId: String, bookmarkedAt: LocalDateTime): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insert(folder: PlaylistFolderEntity)

    @Query("DELETE FROM playlist_folder WHERE path = :path")
    fun deletePlaylistFolderRow(path: String)

    @Query("UPDATE playlist SET path = :path WHERE id = :playlistId")
    fun setPlaylistPath(playlistId: String, path: String): Int

    @Query("UPDATE playlist SET name = :name WHERE id = :playlistId")
    fun renamePlaylist(playlistId: String, name: String)

    fun createPlaylistFolder(parent: String, name: String): Boolean =
        createPlaylistFolderResult(parent, name).accepted

    @Transaction
    fun createPlaylistFolderResult(parent: String, name: String): PlaylistFolderMutationStatus {
        if (!PlaylistFolders.validName(name)) return PlaylistFolderMutationStatus.INVALID
        val base = runCatching { PlaylistFolders.canonical(parent) }.getOrNull()
            ?: return PlaylistFolderMutationStatus.INVALID
        val paths = playlistFolderPaths()
        val actualParent = if (base == PlaylistFolders.ROOT) base else PlaylistFolders.resolve(base, paths)
            ?: return PlaylistFolderMutationStatus.DESTINATION_MISSING
        val path = PlaylistFolders.child(actualParent, name)
        if (PlaylistFolders.resolve(path, paths) != null) return PlaylistFolderMutationStatus.NAME_IN_USE
        insert(PlaylistFolderEntity(path))
        return PlaylistFolderMutationStatus.APPLIED
    }

    @Transaction
    fun movePlaylistToFolder(playlistId: String, destination: String): Boolean {
        val path = PlaylistFolders.canonical(destination)
        val resolvedPath = if (path == PlaylistFolders.ROOT) path
        else PlaylistFolders.resolve(path, playlistFolderPaths()) ?: return false
        return setPlaylistPath(playlistId, resolvedPath) == 1
    }

    fun renamePlaylistFolder(path: String, name: String): Boolean =
        renamePlaylistFolderResult(path, name).accepted

    fun renamePlaylistFolderResult(path: String, name: String): PlaylistFolderMutationStatus {
        val source = runCatching { PlaylistFolders.canonical(path) }.getOrNull()
            ?: return PlaylistFolderMutationStatus.INVALID
        return relocatePlaylistFolderResult(source, PlaylistFolders.parent(source), name)
    }

    fun movePlaylistFolder(path: String, destinationParent: String): Boolean =
        movePlaylistFolderResult(path, destinationParent).accepted

    fun movePlaylistFolderResult(path: String, destinationParent: String): PlaylistFolderMutationStatus {
        val source = runCatching { PlaylistFolders.canonical(path) }.getOrNull()
            ?: return PlaylistFolderMutationStatus.INVALID
        return relocatePlaylistFolderResult(source, destinationParent, PlaylistFolders.name(source))
    }

    fun relocatePlaylistFolder(path: String, destinationParent: String, newName: String): Boolean =
        relocatePlaylistFolderResult(path, destinationParent, newName).accepted

    @Transaction
    fun relocatePlaylistFolderResult(
        path: String,
        destinationParent: String,
        newName: String,
    ): PlaylistFolderMutationStatus {
        if (!PlaylistFolders.validName(newName)) return PlaylistFolderMutationStatus.INVALID
        val requested = runCatching { PlaylistFolders.canonical(path) to PlaylistFolders.canonical(destinationParent) }
            .getOrNull() ?: return PlaylistFolderMutationStatus.INVALID
        val paths = playlistFolderPaths()
        if (requested.first == PlaylistFolders.ROOT) return PlaylistFolderMutationStatus.INVALID
        val actualSource = PlaylistFolders.resolve(requested.first, paths)
            ?: return PlaylistFolderMutationStatus.SOURCE_MISSING
        val actualParent = if (requested.second == PlaylistFolders.ROOT) PlaylistFolders.ROOT
        else PlaylistFolders.resolve(requested.second, paths) ?: return PlaylistFolderMutationStatus.DESTINATION_MISSING
        if (PlaylistFolders.contains(actualSource, actualParent)) return PlaylistFolderMutationStatus.INVALID
        val target = PlaylistFolders.child(actualParent, newName)
        if (PlaylistFolders.same(actualSource, target)) return PlaylistFolderMutationStatus.UNCHANGED
        if (PlaylistFolders.resolve(target, paths) != null) return PlaylistFolderMutationStatus.NAME_IN_USE
        val plan = PlaylistFolders.relocationPlan(actualSource, actualParent, paths, newName)
            ?: return PlaylistFolderMutationStatus.NAME_IN_USE
        val canonicalTarget = plan.getValue(actualSource)
        plan.values.forEach { insert(PlaylistFolderEntity(it)) }
        playlistEntities().filter { PlaylistFolders.contains(actualSource, it.path) }.forEach {
            check(setPlaylistPath(it.id, PlaylistFolders.relocate(it.path, actualSource, canonicalTarget)) == 1)
        }
        plan.keys.sortedByDescending { it.length }.forEach(::deletePlaylistFolderRow)
        return PlaylistFolderMutationStatus.APPLIED
    }

    fun deletePlaylistFolder(path: String): Boolean = deletePlaylistFolderResult(path).accepted

    /** Remove organization only; every playlist in the subtree survives in the parent. */
    @Transaction
    fun deletePlaylistFolderResult(path: String): PlaylistFolderMutationStatus {
        val requested = runCatching { PlaylistFolders.canonical(path) }.getOrNull()
            ?: return PlaylistFolderMutationStatus.INVALID
        if (requested == PlaylistFolders.ROOT) return PlaylistFolderMutationStatus.INVALID
        val paths = playlistFolderPaths()
        val source = PlaylistFolders.resolve(requested, paths) ?: return PlaylistFolderMutationStatus.SOURCE_MISSING
        playlistEntities().filter { PlaylistFolders.contains(source, it.path) }.forEach {
            check(setPlaylistPath(it.id, PlaylistFolders.pathAfterDelete(it.path, source)) == 1)
        }
        paths.filter { PlaylistFolders.contains(source, it) }.forEach(::deletePlaylistFolderRow)
        return PlaylistFolderMutationStatus.APPLIED
    }

    // region Gets
    // Persisted download timestamps 0 and 1 mean invalid and in-progress, not completed.
    @Transaction
    @Query("""
        SELECT 
            p.*, 
            COUNT(psm.playlistId) AS songCount,
            SUM(CASE WHEN s.dateDownload > 1 THEN 1 ELSE 0 END) AS downloadCount
        FROM playlist p
            LEFT JOIN playlist_song_map psm ON p.id = psm.playlistId
            LEFT JOIN song s ON psm.songId = s.id
        WHERE p.id = :playlistId
        GROUP BY p.id
    """)
    fun playlist(playlistId: String): Flow<Playlist?>

    @Transaction
    @Query("""
        SELECT 
            p.*, 
            COUNT(psm.playlistId) AS songCount,
            SUM(CASE WHEN s.dateDownload > 1 THEN 1 ELSE 0 END) AS downloadCount
        FROM playlist p
            LEFT JOIN playlist_song_map psm ON p.id = psm.playlistId
            LEFT JOIN song s ON psm.songId = s.id
        WHERE p.browseId = :browseId
        GROUP BY p.id
    """)
    fun playlistByBrowseId(browseId: String): Flow<Playlist?>

    @Transaction
    @Query("""
        SELECT 
            p.*, 
            COUNT(psm.playlistId) AS songCount,
            SUM(CASE WHEN s.dateDownload > 1 THEN 1 ELSE 0 END) AS downloadCount
        FROM playlist p
            LEFT JOIN playlist_song_map psm ON p.id = psm.playlistId
            LEFT JOIN song s ON psm.songId = s.id
        WHERE name LIKE '%' || :query || '%'
            AND s.inLibrary IS NOT NULL
        GROUP BY p.id
        LIMIT :previewSize
    """)
    fun searchPlaylists(query: String, previewSize: Int = Int.MAX_VALUE): Flow<List<Playlist>>

    @Transaction
    @Query("""
        SELECT
            p.*,
            COUNT(psm.playlistId) AS songCount,
            SUM(CASE WHEN s.dateDownload > 1 THEN 1 ELSE 0 END) AS downloadCount
        FROM playlist p
            LEFT JOIN playlist_song_map psm ON p.id = psm.playlistId
            LEFT JOIN song s ON psm.songId = s.id
        WHERE name LIKE :literalPattern ESCAPE '\'
            AND s.inLibrary IS NOT NULL
        GROUP BY p.id
        LIMIT :previewSize
    """)
    fun searchLibraryPlaylists(literalPattern: String, previewSize: Int = Int.MAX_VALUE): Flow<List<Playlist>>

    @Transaction
    @Query("SELECT * FROM playlist_song_map WHERE playlistId = :playlistId ORDER BY position")
    fun playlistSongs(playlistId: String): Flow<List<PlaylistSong>>

    @Query("""SELECT COUNT(DISTINCT song.id) FROM song
        JOIN playlist_song_map ON song.id = playlist_song_map.songId
        WHERE playlist_song_map.playlistId = :playlistId""")
    fun playlistUniqueSongCount(playlistId: String): Int

    @Query("""UPDATE song SET inLibrary = :date
        WHERE inLibrary IS NULL AND id IN
            (SELECT songId FROM playlist_song_map WHERE playlistId = :playlistId)""")
    fun addUnlistedPlaylistSongsToLibrary(playlistId: String, date: LocalDateTime): Int

    @Transaction
    fun addPlaylistSongsToLibrary(playlistId: String, date: LocalDateTime = LocalDateTime.now()): PlaylistLibraryResult {
        val total = playlistUniqueSongCount(playlistId)
        val added = addUnlistedPlaylistSongsToLibrary(playlistId, date)
        return PlaylistLibraryResult(added = added, alreadyPresent = total - added)
    }

    @Query("SELECT songId from playlist_song_map WHERE playlistId = :playlistId AND songId IN (:songIds)")
    fun playlistDuplicates(playlistId: String, songIds: List<String>,): List<String>

    @Query("SELECT * FROM playlist_song_map WHERE songId = :songId")
    fun songMapsToPlaylist(songId: String): List<PlaylistSongMap>

    @Query("SELECT * FROM playlist_song_map WHERE playlistId = :playlistId AND position >= :from ORDER BY position")
    fun songMapsToPlaylist(playlistId: String, from: Int): List<PlaylistSongMap>

    @Query("""
        SELECT DISTINCT playlistId
        FROM playlist_song_map
        WHERE songId IN (:songs)
    """)
    fun playlistIdBySongs(songs: List<String>): Flow<List<String>>

    @Transaction
    @RawQuery(observedEntities = [PlaylistEntity::class])
    fun _getPlaylists(query: SupportSQLiteQuery): Flow<List<Playlist>>

    // TODO: do i even want an enum for this
    /**
     * Variant
     *
     * 0 -> Use this one (WHERE p.bookmarkedAt IS NOT NULL OR p.isLocal = 1)
     * 1 -> local playlists (WHERE p.isLocal AND p.bookmarkedAt IS NOT NULL)
     * 2 -> editable destinations (source editability does not make an app-only bookmark a target)
     */
    fun playlists(filter: PlaylistFilter, sortType: PlaylistSortType, descending: Boolean, variant: Int = 0, localSongsOnly: Boolean = false): Flow<List<Playlist>> {
        val orderBy = when (sortType) {
            PlaylistSortType.CREATE_DATE -> "p.rowId ASC"
            PlaylistSortType.NAME -> "p.name COLLATE NOCASE ASC"
            PlaylistSortType.SONG_COUNT -> "songCount ASC"
        }

        val having = when (filter) {
            PlaylistFilter.DOWNLOADED -> "HAVING SUM(CASE WHEN s.dateDownload IS NOT NULL THEN 1 ELSE 0 END) > 0"
            else -> ""
        }.let { base ->
            if (!localSongsOnly) base
            else if (base.isEmpty()) "HAVING SUM(CASE WHEN s.isLocal = 0 THEN 1 ELSE 0 END) = 0"
            else "$base AND SUM(CASE WHEN s.isLocal = 0 THEN 1 ELSE 0 END) = 0"
        }

        val where = when (variant) {
            1 -> "WHERE p.isLocal AND p.bookmarkedAt IS NOT NULL"
            2 -> "WHERE p.isEditable AND p.bookmarkedAt IS NOT NULL AND p.isLocalBookmark = 0"
            else -> "WHERE p.bookmarkedAt IS NOT NULL OR p.isLocal = 1"
        }

        val query = SimpleSQLiteQuery("""
            SELECT 
                p.*, 
                COUNT(psm.playlistId) AS songCount,
                SUM(CASE WHEN s.dateDownload > 1 THEN 1 ELSE 0 END) AS downloadCount
            FROM playlist p
                LEFT JOIN playlist_song_map psm ON p.id = psm.playlistId
                LEFT JOIN song s ON psm.songId = s.id
            $where
            GROUP BY p.id
            $having
            ORDER BY $orderBy
        """)

        return _getPlaylists(query).map{ it.reversed(descending) }
    }

    fun playlistInLibraryAsc() = playlists(PlaylistFilter.LIBRARY, PlaylistSortType.CREATE_DATE, false)
    // endregion

    // region Inserts
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(playlist: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(map: PlaylistSongMap)
    // endregion

    // region Updates
    @Update
    fun update(playlist: PlaylistEntity)

    @Update
    fun update(map: PlaylistSongMap)

    fun update(playlistEntity: PlaylistEntity, playlistItem: PlaylistItem) {
        updatePlaylistMetadata(
            id = playlistEntity.id,
            name = playlistItem.title,
            browseId = playlistItem.id,
            isEditable = playlistItem.isEditable,
            thumbnailUrl = playlistItem.thumbnail,
            remoteSongCount = playlistItem.songCountText?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() },
            playEndpointParams = playlistItem.playEndpoint?.params,
            shuffleEndpointParams = playlistItem.shuffleEndpoint?.params,
            radioEndpointParams = playlistItem.radioEndpoint?.params
        )
    }

    @Query("""UPDATE playlist SET name = :name, browseId = :browseId,
        isEditable = :isEditable, thumbnailUrl = :thumbnailUrl, remoteSongCount = :remoteSongCount,
        playEndpointParams = :playEndpointParams, shuffleEndpointParams = :shuffleEndpointParams,
        radioEndpointParams = :radioEndpointParams WHERE id = :id""")
    fun updatePlaylistMetadata(id: String, name: String, browseId: String?, isEditable: Boolean,
        thumbnailUrl: String?, remoteSongCount: Int?, playEndpointParams: String?,
        shuffleEndpointParams: String?, radioEndpointParams: String?)

    @Transaction
    fun addSongToPlaylist(playlist: Playlist, songIds: List<String>) {
        var position = playlist.songCount
        songIds.forEach { id ->
            insert(
                PlaylistSongMap(
                    songId = id,
                    playlistId = playlist.id,
                    position = position++
                )
            )
        }
    }

    @Transaction
    @Query("UPDATE playlist SET isLocal = 1 WHERE id = :playlistId")
    fun playlistDesync(playlistId: String)

    @Transaction
    @Query(
        """
        UPDATE playlist_song_map SET position = 
            CASE 
                WHEN position < :fromPosition THEN position + 1
                WHEN position > :fromPosition THEN position - 1
                ELSE :toPosition
            END 
        WHERE playlistId = :playlistId AND position BETWEEN MIN(:fromPosition, :toPosition) AND MAX(:fromPosition, :toPosition)
    """
    )
    fun move(playlistId: String, fromPosition: Int, toPosition: Int)

    @Query("SELECT * FROM playlist WHERE id = :playlistId AND isLocal = 1 AND isLocalBookmark = 0")
    fun localOccurrenceOrderOwner(playlistId: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_song_map WHERE playlistId = :playlistId ORDER BY position, id")
    fun exactLocalPlaylistOccurrences(playlistId: String): List<PlaylistSongMap>

    @Query("UPDATE playlist_song_map SET position = :position WHERE playlistId = :playlistId AND id = :occurrenceId")
    fun setLocalPlaylistOccurrencePosition(playlistId: String, occurrenceId: Int, position: Int): Int

    /**
     * A local drop commits only on the same playlist and exact set/order of occurrences.
     * Remote/synchronized playlists keep their separate existing write route.
     */
    @Transaction
    fun reorderLocalPlaylistOccurrence(
        owner: PlaylistEntity,
        expected: List<PlaylistSongMap>,
        movedOccurrence: Int,
        destination: Int,
    ): Boolean {
        if (!owner.canReorderLocalOccurrences() || localOccurrenceOrderOwner(owner.id) != owner) return false
        val current = exactLocalPlaylistOccurrences(owner.id)
        if (current != expected || destination !in current.indices) return false
        val from = current.indexOfFirst { it.id == movedOccurrence }
        if (from < 0 || from == destination) return false
        val sorted = current.toMutableList()
        sorted.add(destination, sorted.removeAt(from))
        // Preserve valid sparse positions. Only a deliberate change can resolve legacy ties.
        val distinctSlots = (1 until current.size).all { current[it - 1].position < current[it].position }
        sorted.forEachIndexed { index, occurrence ->
            val position = if (distinctSlots) current[index].position else index
            if (occurrence.position != position) {
                check(setLocalPlaylistOccurrencePosition(owner.id, occurrence.id, position) == 1)
            }
        }
        return true
    }
    // endregion

    // region Deletes
    @Delete
    fun delete(playlist: PlaylistEntity)

    @Query("DELETE FROM playlist WHERE browseId = :browseId")
    fun deletePlaylistById(browseId: String)

    @Query("DELETE FROM playlist_song_map WHERE playlistId = :playlistId")
    fun clearPlaylist(playlistId: String)

    @Delete
    fun delete(playlistSongMap: PlaylistSongMap)
    // endregion
}
