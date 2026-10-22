/*
 * Copyright (C) 2025 O⁠ute⁠rTu⁠ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.playback

import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.util.fastFirst
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEachIndexed
import androidx.media3.common.C
import androidx.media3.common.Player
import com.dd3boh.outertune.constants.PersistentQueueKey
import com.dd3boh.outertune.constants.QUEUE_DEBUG
import com.dd3boh.outertune.db.entities.QueueEntity
import com.dd3boh.outertune.extensions.currentMetadata
import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.extensions.toMediaItem
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.max
import kotlin.math.min


/**
 * Multiple queues manager. Methods will not automatically (re)load queues into the player unless
 * otherwise explicitly stated.
 */
class QueueBoard internal constructor(
    private val playback: () -> Player,
    val masterQueues: SnapshotStateList<MultiQueueObject> = mutableStateListOf(),
    queues: MutableList<MultiQueueObject> = ArrayList(),
    private var maxQueues: Int,
    private val persist: (List<MultiQueueObject>, Set<Long>) -> Unit,
) {
    constructor(
        player: MusicService,
        masterQueues: SnapshotStateList<MultiQueueObject> = mutableStateListOf(),
        queues: MutableList<MultiQueueObject> = ArrayList(),
        maxQueues: Int,
    ) : this({ player.player }, masterQueues, queues, maxQueues, { board, members ->
        if (player.dataStore.get(PersistentQueueKey, true)) player.queueSaver.enqueue(board, members)
    })

    private val player: Player get() = playback()
    private val TAG = QueueBoard::class.simpleName.toString()

    private var masterIndex: Int // current queue index
    var detachedHead = false
    private var queueSaveDepth = 0
    private var suppressedQueueSaves = 0
    private var queueSaveRequested = false
    private val changedQueueMembers = mutableSetOf<Long>()

    init {
        masterQueues.clear()
        if (maxQueues < 0) {
            maxQueues = 1
        }
        if (!queues.isEmpty()) {
            masterQueues.addAll(queues.subList((queues.size - maxQueues).coerceAtLeast(0), queues.size))
        }
        masterIndex = masterQueues.size - 1
    }

    /**
     * ========================
     * Data structure management
     * ========================
     */


    /**
     * Regenerate indexes of queues to reflect their position
     */
    private fun regenerateIndexes() {
        masterQueues.fastForEachIndexed { index, q -> q.index = index }
    }

    /**
     * Push this queue to top of the master queue list, and track set this as current queue
     *
     * @param item
     */
    private fun bubbleUp(item: MultiQueueObject, saveToDb: Boolean = true) = bubbleUp(masterQueues.indexOf(item), saveToDb)

    /**
     * Push this queue at index to top of the master queue list, and track set this as current queue.
     *
     * @param index
     */
    private fun bubbleUp(index: Int, saveToDb: Boolean = true) {
        if (index < 0 || index >= masterQueues.size) {
            Log.w(TAG, "Bubble up index out of bounds")
            return
        }

        val item = masterQueues[index]
        masterQueues.remove(item)
        masterQueues.add(item)
        masterIndex = masterQueues.size - 1

        regenerateIndexes()
        if (saveToDb) saveAllQueues(masterQueues)
    }

    /**
     * Add a new queue to the QueueBoard, or add to a queue if it exists.
     *
     * Depending on the circumstances, there can be varying behaviour.
     * 1. Queue does not exist: Queue is added as a new queue.
     * 2. Queue exists, and the contents are a perfect match (by songID): Current position (queuePos)
     *      index is updated. Queue itself is not modified.
     * 3. Queue exists, contents are different:
     *      delta is true: Extra items are added to the old queue. Current position is updated.
     *      delta is false: Items are added to the end of the queue, see 4.
     * 4. Items are purely added into the queue: Current position is NOT updated.
     *      When delta is false, this is "add mode". A new "+" suffix queue is spawned if it doesn't
     *      exist, and items are added to the end of the queue. We want queues with titles to represent
     *      the source (title), while the "+" suffix denotes a custom user queue where "anything goes".
     *
     * or add songs to queue it exists (and forceInsert is not true).
     *
     * @param title Title (id) of the queue
     * @param mediaList List of items to add
     * @param player Player object
     * @param shuffled Whether to load a shuffled queue into the player
     * @param forceInsert When mediaList contains one item, force an insert instead of jumping to an
     *      item if it exists
     * @param replace Replace all items in the queue. This overrides forceInsert, delta
     * @param delta Takes not effect if forceInsert is false. Setting this to true will add only new
     *      songs, false will add all songs
     * @param continuationEndpoint An endpoint and continuation separated with \n if this is a queue that supports
     *      continuation, else null
     * @param startIndex Index/position to instantiate the new queue with. This value takes no effect
     * if the queue already exists
     *
     * @return Boolean whether a full reload of player items should be done. In some cases it may be possible to enqueue
     *      without interrupting playback. Currently this is only supported when adding to extension queues
     */
    fun addQueue(
        title: String,
        mediaList: List<MediaMetadata?>,
        shuffled: Boolean = false,
        forceInsert: Boolean = false,
        replace: Boolean = false,
        delta: Boolean = true,
        continuationEndpoint: String? = null,
        startIndex: Int = 0
    ): MultiQueueObject? = batchQueueSaves {
        if (QUEUE_DEBUG)
            Log.d(
                TAG,
                "Adding to queue \"$title\". medialist size = ${mediaList.size}. forceInsert/replace/delta/startIndex = $forceInsert/$replace/$delta/$startIndex"
            )

        if (mediaList.isEmpty()) {
            return@batchQueueSaves null
        }

        val match = masterQueues.firstOrNull { it.title == title } // look for matching queue. Title is uid
        if (match != null) { // found an existing queue
            // Titles ending in "+​" (u200B) signify a extension queue
            val anyExts = masterQueues.firstOrNull { it.title == match.title + " +\u200B" }
            if (replace) { // force replace
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: Replacing all queue items")

                mediaList.fastForEachIndexed { index, s ->
                    s?.shuffleIndex = index
                }

                match.replaceAll(mediaList.filterNotNull())
                match.queuePos = startIndex
                if (shuffled) {
                    shuffle(match, false, true)
                    match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                }

                match.playlistId = continuationEndpoint

                saveQueueSongs(match)
                return@batchQueueSaves match
            }

            // don't add songs to the queue if it's just one EXISTING song AND the new medialist is a subset of what we have
            // UNLESS forced to
            val containsAll = mediaList.all { s -> match.queue.any { s?.id == it.id } } // if is subset
            if (containsAll && match.getSize() == mediaList.size && !forceInsert) { // jump to song, don't add
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: jump only")
                // find the song in existing queue song, track the index to jump to
                val findSong = match.queue.firstOrNull { it.id == mediaList[startIndex]?.id }
                if (findSong != null) {
                    match.queuePos = match.queue.indexOf(findSong)
                    // no need update index in db, onMediaItemTransition() has alread done it
                }
                if (shuffled) {
                    shuffle(match, false, true)
                    match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                }

                match.playlistId = continuationEndpoint

                if (shuffled) saveQueueSongs(match) else saveQueue()
                return@batchQueueSaves match
            } else if (delta) {
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: delta additive")

                mediaList.fastForEachIndexed { index, s ->
                    s?.shuffleIndex = index
                }

                // add only the songs that are not already in the queue
                match.queue.addAll(mediaList.filter { s -> match.queue.none { s?.id == it.id } }.filterNotNull())

                // find the song in existing queue song, track the index to jump to
                val findSong = match.queue.firstOrNull { it.id == mediaList[startIndex]?.id }
                if (findSong != null) {
                    match.queuePos = match.queue.indexOf(findSong) // track the index we jumped to
                }
                if (shuffled) {
                    shuffle(match, false, true)
                    match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                }

                match.playlistId = continuationEndpoint

                saveQueueSongs(match)
                return@batchQueueSaves match
            } else if (match.title.endsWith("+\u200B") || anyExts != null) { // this queue is an already an extension queue
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: extension queue additive")
                // add items to existing queue unconditionally
                if (anyExts != null) {
                    saveQueueSongs(anyExts)
                    addSongsToQueue(anyExts, Int.MAX_VALUE, mediaList.filterNotNull(), saveToDb = false)
                    if (shuffled) {
                        shuffle(anyExts, false, true)
                        anyExts.queuePos = anyExts.queue.indexOf(anyExts.queue.find { it.shuffleIndex == 0 })
                        anyExts.playlistId = continuationEndpoint
                    }
                } else {
                    saveQueueSongs(match)
                    addSongsToQueue(match, Int.MAX_VALUE, mediaList.filterNotNull(), saveToDb = false)
                    if (shuffled) {
                        shuffle(match, false, true)
                        match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                        match.playlistId = continuationEndpoint
                    }
                }

                match.playlistId = continuationEndpoint

                // rewrite queue
                saveQueueSongs(anyExts ?: match)

                return@batchQueueSaves match
            } else { // make new extension queue
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: extension queue rename + extension queue additive")
                // add items to existing queue unconditionally
                saveQueueSongs(match)
                addSongsToQueue(match, Int.MAX_VALUE, mediaList.filterNotNull(), saveToDb = false)
                if (shuffled) {
                    shuffle(match, false, true)
                    match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                }

                match.title = "${match.title} +\u200B"
                match.playlistId = continuationEndpoint

                // rewrite queue
                saveQueueSongs(match)

                return@batchQueueSaves match
            }
        } else {
            // add entirely new queue
            // Precondition(s): radio queues never include local songs
            val queueId = QueueEntity.generateQueueId(masterQueues.mapTo(mutableSetOf()) { it.id })
            if (masterQueues.size >= maxQueues) {
                deleteQueue(masterQueues.first())
            }
            val q = ArrayList(mediaList.filterNotNull())
            q.fastForEachIndexed { index, s ->
                s?.shuffleIndex = index
            }

            val newQueue = MultiQueueObject(
                queueId,
                title,
                q,
                false,
                startIndex,
                -1,
                masterQueues.size,
                continuationEndpoint
            )
            masterQueues.add(newQueue)
            if (shuffled) {
                shuffle(masterQueues.size - 1, false, true)
                newQueue.queuePos = newQueue.queue.indexOf(newQueue.queue.find { it.shuffleIndex == 0 })
            }

            saveQueueSongs(newQueue)
            return@batchQueueSaves newQueue
        }
    }


    /**
     * Add songs to end of CURRENT QUEUE & update it in the player
     */
    fun enqueueEnd(mediaList: List<MediaMetadata>) {
        getCurrentQueue()?.let {
            addSongsToQueue(it, Int.MAX_VALUE, mediaList)
        }
    }

    /**
     * Add songs to queue object & update it in the player, given an index to insert at
     */
    fun addSongsToQueue(
        q: MultiQueueObject,
        pos: Int,
        mediaList: List<MediaMetadata>,
        saveToDb: Boolean = true,
    ): Unit = batchQueueSaves(publish = saveToDb) {
        val listPos = if (pos < 0) {
            0
        } else if (pos > q.getSize()) {
            q.getSize()
        } else {
            pos
        }

        Log.d(TAG, "Inserting at position: $listPos")

        // assign new indexes to items affected by inserted items
        if (q.shuffled) {
            val songsAfter = q.getCurrentQueueShuffled()
            songsAfter.subList(listPos, songsAfter.size).forEach {
                it.shuffleIndex += mediaList.size
            }
        }

        // add new items
        mediaList.fastForEachIndexed { index, s ->
            s.shuffleIndex = listPos + index
        }

        if (q.shuffled) {
            q.queue.addAll(mediaList)
        } else {
            q.queue.addAll(listPos, mediaList)
        }

        if (!q.shuffled && q.queuePos >= listPos) {
            q.queuePos += mediaList.size
        }

        if (saveToDb) {
            saveQueueSongs(q)
        }
        setCurrQueue(q, false)

    }

    /**
     * Removes song from the current queue
     *
     * @param index Index of item
     */
    fun removeCurrentQueueSong(index: Int): Boolean {
        val q = getCurrentQueue()
        if (q == null) {
            return false
        }
        return removeSong(q, index)
    }


    /**
     * Removes song from the queue
     *
     * @param item Queue
     * @param index Index of item
     */
    fun removeSong(item: MultiQueueObject, index: Int): Boolean {
        var ret = false
        val currentMediaItemIndex = player.currentMediaItemIndex
        var newQueuePos = item.getQueuePosShuffled()

        if (item.shuffled) {
            Log.d(TAG, "Trying remove song at index: $index")
            val s = item.queue.find { it.shuffleIndex == index }
            if (s != null) {
                ret = item.queue.remove(s)
                Log.d(TAG, "Removing song: ${s.title}, $ret")
            }
        } else {
            item.queue.removeAt(index)
            ret = true
        }
        item.getCurrentQueueShuffled().fastForEachIndexed { index, s -> s.shuffleIndex = index }

        // update current position only if the move will affect it
        if (index < currentMediaItemIndex) {
            newQueuePos--
        } else if (index == currentMediaItemIndex) {
            newQueuePos++
        } else {
            // no need to adjust
        }

        if (newQueuePos >= item.getSize()) {
            newQueuePos = item.getSize() - 1
        } else if (newQueuePos < 0) {
            newQueuePos = 0
        }
        item.queuePos = newQueuePos

        saveQueueSongs(item)
        return ret
    }

    /**
     * Deletes a queue
     *
     * @param item
     */
    fun deleteQueue(item: MultiQueueObject): Int {
        if (QUEUE_DEBUG)
            Log.d(TAG, "DELETING QUEUE ${item.title}")

        val match = masterQueues.firstOrNull { it.title == item.title }
        if (match != null) {
            masterQueues.remove(match)
            if (masterQueues.isNotEmpty()) {
                masterIndex -= 1
            } else {
                masterIndex = -1
            }

            saveAllQueues(masterQueues)
        } else {
            Log.w(TAG, "Cannot find queue to delete: ${item.title}")
        }

        return masterQueues.size
    }


    /**
     * Un-shuffles current queue
     *
     * @return New current position tracker
     */
    fun unShuffleCurrent() = unShuffle(masterIndex)

    /**
     * Un-shuffles a queue
     *
     * @return New current position tracker
     */
    fun unShuffle(index: Int): Int {
        val item = masterQueues[index]
        if (item.shuffled) {
            if (QUEUE_DEBUG)
                Log.d(TAG, "Un-shuffling queue ${item.title}")

            item.shuffled = false
        }
        saveQueueSongs(item)
        bubbleUp(item)
        return item.queuePos
    }

    /**
     * Shuffles current queue
     */
    fun shuffleCurrent(preserveCurrent: Boolean = true, bypassSaveToDb: Boolean = false) =
        shuffle(masterIndex, preserveCurrent, bypassSaveToDb)


    /**
     * Shuffles a queue
     *
     * If shuffle is enabled, it will pull from the shuffled queue, if shuffle is not enabled, it pulls from the
     * un-shuffled queue
     *
     * @param index
     * @param preserveCurrent True will push the currently playing song to the top of the queue. False will
     *      fully shuffle everything.
     * @param bypassSaveToDb By default, the queue will be saved after shuffling. In some cases it may be necessary
     *      to avoid this behaviour
     *
     * @return New current position tracker
     */
    fun shuffle(
        q: MultiQueueObject,
        preserveCurrent: Boolean = true,
        bypassSaveToDb: Boolean = false
    ) = shuffle(masterQueues.indexOf(q), preserveCurrent, bypassSaveToDb)

    /**
     * Shuffles a queue
     *
     * If shuffle is enabled, it will pull from the shuffled queue, if shuffle is not enabled, it pulls from the
     * un-shuffled queue
     *
     * @param index
     * @param preserveCurrent True will push the currently playing song to the top of the queue. False will
     *      fully shuffle everything.
     * @param bypassSaveToDb By default, the queue will be saved after shuffling. In some cases it may be necessary
     *      to avoid this behaviour
     *
     * @return New current position tracker
     */
    fun shuffle(
        index: Int,
        preserveCurrent: Boolean = true,
        bypassSaveToDb: Boolean = false
    ): Int {
        if (index <= -1) {
            return 0
        }

        val item = masterQueues[index]
        if (QUEUE_DEBUG)
            Log.d(TAG, "Shuffling queue ${item.title}")

        val currentSong = item.queue[item.queuePos]

        // shuffle & push the current song to top if requested to
        shuffleInPlace(item.queue)
        if (preserveCurrent) {
            val s2 = item.queue.find { it.shuffleIndex == 0 }
            if (s2 != null && currentSong != s2) {
                currentSong.shuffleIndex = s2.shuffleIndex.also { s2.shuffleIndex = currentSong.shuffleIndex }
            }
            item.queuePos = item.queue.indexOf(currentSong)
        } else {
            item.queuePos = item.queue.indexOf(item.queue.fastFirstOrNull { it.shuffleIndex == 0 })
            item.lastSongPos = C.TIME_UNSET
        }

        item.shuffled = true

        bubbleUp(item, saveToDb = false)
        if (!bypassSaveToDb) {
            saveQueueSongs(item)
        }
        return item.queuePos
    }

    /**
     * Move a queue in masterQueues
     *
     * @param fromIndex Song to move
     * @param toIndex Destination
     *
     * @return New current position tracker
     */
    fun move(fromIndex: Int, toIndex: Int) {
        // update current position only if the move will affect it
        if (masterIndex >= min(fromIndex, toIndex) && masterIndex <= max(fromIndex, toIndex)) {
            if (fromIndex == masterIndex) {
                masterIndex = toIndex
            } else if (masterIndex == toIndex) {
                if (masterIndex < fromIndex) {
                    masterIndex++
                } else {
                    masterIndex--
                }
            } else if (toIndex > masterIndex) {
                masterIndex--
            } else {
                masterIndex++
            }
        }

        masterQueues.move(fromIndex, toIndex)
        regenerateIndexes()
        saveAllQueues(masterQueues)
    }


    /**
     * Move a song in the current queue
     *
     * @param fromIndex Song to move
     * @param toIndex Destination
     * @param currentMediaItemIndex Index of now playing song
     *
     * @return New current position tracker
     */
    fun moveSong(fromIndex: Int, toIndex: Int) =
        getCurrentQueue()?.let { moveSong(it, fromIndex, toIndex) }

    /**
     * Move a song, given a queue.
     *
     * @param queue Queue to operate on
     * @param fromIndex Song to move
     * @param toIndex Destination
     *
     * @return New current position tracker
     */
    private fun moveSong(
        queue: MultiQueueObject,
        fromIndex: Int,
        toIndex: Int,
    ): Int {
        val items = queue.getCurrentQueueShuffled()
        var newQueuePos = queue.getQueuePosShuffled()
        val currentMediaItemIndex = player.currentMediaItemIndex

        // update current position only if the move will affect it
        if (currentMediaItemIndex >= min(fromIndex, toIndex) && currentMediaItemIndex <= max(fromIndex, toIndex)) {
            if (fromIndex == currentMediaItemIndex) {
                newQueuePos = toIndex
            } else if (currentMediaItemIndex == toIndex) {
                if (currentMediaItemIndex < fromIndex) {
                    newQueuePos++
                } else {
                    newQueuePos--
                }
            } else if (toIndex > currentMediaItemIndex) {
                newQueuePos--
            } else {
                newQueuePos++
            }
        }
        queue.queuePos = newQueuePos

        // I like to move it move it
        if (queue.shuffled) {
            items.move(fromIndex, toIndex)
            items.fastForEachIndexed { index, s ->
                // items is a copy of queue.queue, assume all objects will exist *once* only
                queue.queue.find { it == s }?.shuffleIndex = index
            }
        } else {
            queue.queue.move(fromIndex, toIndex)
        }
        queue.getCurrentQueueShuffled().fastForEachIndexed { index, s -> s.shuffleIndex = index }

        saveQueueSongs(queue)

        if (QUEUE_DEBUG)
            Log.d(TAG, "Moved item from $currentMediaItemIndex to ${queue.queuePos}")
        return queue.queuePos
    }


    /**
     * =================
     * Player management
     * =================
     */

    /**
     * Get all copy of all queues
     */
    fun getAllQueues() = masterQueues.toImmutableList()


    /**
     * Get the index of the current queue
     */
    fun getMasterIndex() = masterIndex

    /**
     * Retrieve the current queue
     *
     * @return Queue object (entire object)
     */
    fun getCurrentQueue(): MultiQueueObject? {
        try {
            return masterQueues[masterIndex]
        } catch (e: IndexOutOfBoundsException) {
            masterIndex = masterQueues.size - 1 // reset var if invalid
            return null
        }
    }

    fun renameQueue(queue: MultiQueueObject, newName: String) {
        val found = masterQueues.any { it == queue }
        if (found && queue.title != newName) {
            val oldIndex = masterQueues.indexOf(queue)
            val q = masterQueues.removeAt(oldIndex)
            masterQueues.add(oldIndex, q.copy(title = newName))
            saveQueue()

            if (QUEUE_DEBUG)
                Log.d(TAG, "Renamed queue from \"${queue.title}\" to \"$newName\"")
        }
    }

    /**
     * Load a queue into the media player
     *
     * @param index Index of queue
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @return New current position tracker
     */
    fun setCurrQueue(index: Int, shouldResume: Boolean = true): MultiQueueObject? {
        return try {
            val q = masterQueues[index]
            setCurrQueue(q, shouldResume)
            return q
        } catch (e: IndexOutOfBoundsException) {
            null
        }
    }

    /**
     * Load the current queue into the media player
     *
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @return New current position tracker
     */
    fun setCurrQueue(shouldResume: Boolean = true): MultiQueueObject? {
        val q = getCurrentQueue()
        setCurrQueue(q, shouldResume)
        return q
    }

    /**
     * Load a queue into the media player. This should ran exclusively on the main thread.
     *
     * @param item Queue object
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @return New current position tracker
     */
    fun setCurrQueue(item: MultiQueueObject?, shouldResume: Boolean = true): Int? {
        Log.d(
            TAG,
            "Loading queue ${item?.title ?: "null"} into player. Shuffle state = ${item?.shuffled}"
        )

        if (item == null || item.queue.isEmpty()) {
            player.setMediaItems(ArrayList())
            return null
        }

        // I have no idea why this value gets reset to 0 by the end... but ig this works
        val queuePos = item.getQueuePosShuffled()
        val lastSongPos = if (shouldResume) item.lastSongPos else C.TIME_UNSET
        val realQueuePos = item.queuePos
        masterIndex = masterQueues.indexOf(item)

        val mediaItems: MutableList<MediaMetadata> = item.getCurrentQueueShuffled()

        Log.d(
            TAG, "Setting current queue. in bounds: ${queuePos >= 0 && queuePos < mediaItems.size}, " +
                    "queuePos: $queuePos, real queuePos: ${realQueuePos}, lastSongPos: $lastSongPos" +
                    "ids: ${player.currentMetadata?.id}, ${mediaItems[queuePos].id}"
        )
        /**
         * current playing == jump target, do seamlessly
         */
        val seamlessSupported = (queuePos < mediaItems.size)
                && player.currentMetadata?.id == mediaItems[queuePos].id
        if (seamlessSupported) {
            Log.d(TAG, "Trying seamless queue switch. Is first song?: ${queuePos == 0}")
            val playerIndex = player.currentMediaItemIndex

            if (queuePos == 0) {
                val playerItemCount = player.mediaItemCount
                // player.player.replaceMediaItems seems to stop playback so we
                // remove all songs except the currently playing one and then add the list of new items
                if (playerIndex < playerItemCount - 1) {
                    player.removeMediaItems(playerIndex + 1, playerItemCount)
                }
                if (playerIndex > 0) {
                    player.removeMediaItems(0, playerIndex)
                }
                // add all songs except the first one since it is already present and playing
                player.addMediaItems(mediaItems.drop(1).map { it.toMediaItem() })
            } else {
                // replace items up to current playing, then replace items after current
                player.replaceMediaItems(
                    0, playerIndex,
                    mediaItems.subList(0, queuePos).map { it.toMediaItem() })
                player.replaceMediaItems(
                    queuePos + 1, Int.MAX_VALUE,
                    mediaItems.subList(queuePos + 1, mediaItems.size).map { it.toMediaItem() })
            }
        } else {
            Log.d(TAG, "Seamless is not supported. Loading songs in directly")
            player.setMediaItems(mediaItems.map { it.toMediaItem() }, queuePos, lastSongPos)
        }

        bubbleUp(item)
        if (player.shuffleModeEnabled != item.shuffled) {
            player.shuffleModeEnabled = item.shuffled
        }
        return queuePos
    }

    /**
     * Update the current position index of the current queue
     *
     * @param index
     */
    fun setCurrQueuePosIndex(index: Int) {
        getCurrentQueue()?.let {
            it.setCurrentQueuePos(index)
            saveQueue()
        }
    }


    /**
     * ========================
     * Database sync management
     * ========================
     */

    private fun saveQueueSongs(mq: MultiQueueObject) {
        requestQueueSave(masterQueues, setOf(mq.id))
    }

    private fun saveQueue() = saveAllQueues(masterQueues)

    private fun saveAllQueues(mq: MutableList<MultiQueueObject>) {
        requestQueueSave(mq, emptySet())
    }

    private fun requestQueueSave(queues: List<MultiQueueObject>, members: Set<Long>) {
        if (suppressedQueueSaves > 0) return
        if (queueSaveDepth == 0) {
            persist(queues, members)
        } else {
            queueSaveRequested = true
            changedQueueMembers.addAll(members)
        }
    }

    private inline fun <Result> batchQueueSaves(publish: Boolean = true, action: () -> Result): Result {
        queueSaveDepth++
        if (!publish) suppressedQueueSaves++
        try {
            return action()
        } finally {
            if (!publish) suppressedQueueSaves--
            queueSaveDepth--
            if (queueSaveDepth == 0 && queueSaveRequested) {
                val members = changedQueueMembers.toSet()
                changedQueueMembers.clear()
                queueSaveRequested = false
                persist(masterQueues, members)
            }
        }
    }

    companion object {

        fun shuffleInPlace(list: List<MediaMetadata>) {
            val rng = (0..(list.size - 1)).shuffled()

            list.forEachIndexed { index, s ->
                s.shuffleIndex = rng[index]
            }
        }
    }

}
