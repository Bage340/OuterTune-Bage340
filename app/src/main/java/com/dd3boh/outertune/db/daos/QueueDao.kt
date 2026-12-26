package com.dd3boh.outertune.db.daos

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.dd3boh.outertune.db.entities.QueueEntity
import com.dd3boh.outertune.db.entities.QueueSong
import com.dd3boh.outertune.db.entities.QueueSongMap
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.models.toMediaMetadata
import kotlinx.coroutines.flow.Flow

@Dao
interface QueueDao {

    // region Gets
    @Query("SELECT * from queue ORDER BY `index`")
    fun getAllQueues(): Flow<List<QueueEntity>>

    @Transaction
    @Query("SELECT song.*, queue_song_map.shuffledIndex from queue_song_map JOIN song ON queue_song_map.songId = song.id WHERE queueId = :queueId ORDER BY `index`")
    fun getQueueSongs(queueId: Long): Flow<List<QueueSong>>

    @Query("SELECT * from queue ORDER BY `index`")
    suspend fun readQueueEntities(): List<QueueEntity>

    @Transaction
    @Query("SELECT song.*, queue_song_map.shuffledIndex from queue_song_map JOIN song ON queue_song_map.songId = song.id WHERE queueId = :queueId ORDER BY `index`")
    suspend fun readQueueMembers(queueId: Long): List<QueueSong>

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM queue_song_map
            JOIN queue ON queue.id = queue_song_map.queueId
            JOIN song ON song.id = queue_song_map.songId
        )
    """)
    suspend fun hasResumableQueue(): Boolean

    @Transaction
    suspend fun readQueue(): List<MultiQueueObject> {
        val resultQueues = ArrayList<MultiQueueObject>()
        val queues = readQueueEntities()

        queues.forEach { queue ->
            val shuffledSongs = readQueueMembers(queue.id)
            if (shuffledSongs.isEmpty()) return@forEach
            resultQueues.add(
                MultiQueueObject(
                    id = queue.id,
                    title = queue.title,
                    queue = shuffledSongs.map {
                        val s = it.song.toMediaMetadata()
                        s.shuffleIndex = it.shuffledIndex
                        s
                    }.toMutableList(),
                    shuffled = queue.shuffled,
                    queuePos = queue.queuePos,
                    lastSongPos = queue.lastSongPos,
                    index = queue.index,
                    playlistId = queue.playlistId,
                    isActive = queue.isActive,
                ).also { it.repairShuffleOrder() }
            )
        }

        return resultQueues
    }

    @Transaction
    suspend fun getResumptionQueue(): MultiQueueObject? {
        val queues = readQueueEntities()
        val preferred = queues.lastOrNull { it.isActive } ?: queues.lastOrNull() ?: return null
        val candidates = listOf(preferred) + queues.asReversed().filter { it.id != preferred.id }
        for (queue in candidates) {
            val songs = readQueueMembers(queue.id)
            if (songs.isNotEmpty()) return MultiQueueObject(
                id = queue.id, title = queue.title,
                queue = songs.map { song -> song.song.toMediaMetadata().copy(shuffleIndex = song.shuffledIndex) }.toMutableList(),
                shuffled = queue.shuffled, queuePos = queue.queuePos, lastSongPos = queue.lastSongPos,
                index = queue.index, playlistId = queue.playlistId, isActive = queue.isActive,
            ).also { it.repairShuffleOrder() }
        }
        return null
    }
    // endregion

    // region Inserts
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(queue: QueueEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(queueSong: QueueSongMap)
    // endregion

    // region Updates
    @Update
    fun update(queue: QueueEntity)

    @Transaction
    fun updateQueue(mq: MultiQueueObject) {
        update(
            QueueEntity(
                id = mq.id,
                title = mq.title,
                shuffled = mq.shuffled,
                queuePos = mq.queuePos,
                lastSongPos = mq.lastSongPos,
                index = mq.index,
                playlistId = mq.playlistId,
                isActive = mq.isActive,
            )
        )
    }

    @Transaction
    fun updateAllQueues(mqs: List<MultiQueueObject>) {
        val queues = mqs.toList()
        queues.forEachIndexed { index, q -> q.index = index }
        nukeAliens(queues.map { it.id })
        queues.forEach { updateQueue(it) }
    }

    // endregion

    // region Deletes
    @Delete
    fun delete(mq: QueueEntity)

    @Query("DELETE FROM queue")
    fun deleteAllQueues()

    @Query("DELETE FROM queue_song_map WHERE queueId = :id")
    fun deleteAllQueueSongs(id: Long)

    @Query("DELETE FROM queue WHERE id = :id")
    fun deleteQueue(id: Long)

    @Query("DELETE FROM queue WHERE id NOT IN (:ids)")
    fun nukeAliens(ids: List<Long>)
    // endregion
}
