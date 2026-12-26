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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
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
    private var retired = false
    private var savedOrderRevision = 0L
    internal var selectionRevision = 0L
        private set
    var detachedHead = false
    private var queueSaveDepth = 0
    private var suppressedQueueSaves = 0
    private var queueSaveRequested = false
    private val changedQueueMembers = mutableSetOf<Long>()

    init {
        masterQueues.clear()
        if (maxQueues < 1) {
            maxQueues = 1
        }
        val activeId = queues.lastOrNull { it.isActive }?.id ?: queues.lastOrNull()?.id
        val retained = queues.takeLast(maxQueues).mapTo(mutableSetOf()) { it.id }
        if (activeId != null && activeId !in retained) {
            retained.remove(queues.firstOrNull { it.id in retained }?.id)
            retained.add(activeId)
        }
        masterQueues.addAll(queues.filter { it.id in retained })
        masterQueues.forEach { it.repairShuffleOrder() }
        masterIndex = masterQueues.indexOfFirst { it.id == activeId }
        markActiveQueue()
    }

    internal fun retire() {
        retired = true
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

    private fun markActiveQueue() {
        masterQueues.fastForEachIndexed { index, queue -> queue.isActive = index == masterIndex }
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
        if (retired) return
        if (index < 0 || index >= masterQueues.size) {
            Log.w(TAG, "Bubble up index out of bounds")
            return
        }

        val item = masterQueues[index]
        savedOrderRevision++
        masterQueues.remove(item)
        masterQueues.add(item)
        masterIndex = masterQueues.size - 1
        markActiveQueue()

        regenerateIndexes()
        if (saveToDb) saveAllQueues(masterQueues)
    }

    private data class ExactLinkSlot(val title: String, val existing: MultiQueueObject? = null)

    private fun findExactLinkSlot(item: MediaMetadata): ExactLinkSlot? {
        if (retired || item.isLocal || item.title.isBlank()) return null
        val title = item.title.trim()
        var firstFree: String? = null
        for (ordinal in 1..(masterQueues.size + 1)) {
            val candidate = if (ordinal == 1) title else "$title ($ordinal)"
            val existing = masterQueues.firstOrNull { it.title.trim().equals(candidate, ignoreCase = true) }
            if (existing == null) {
                if (firstFree == null) firstFree = candidate
            } else if (existing.queue.singleOrNull()?.let { !it.isLocal && it.id == item.id } == true) {
                return ExactLinkSlot(candidate, existing)
            }
        }
        return firstFree?.takeIf { masterQueues.size < maxQueues }?.let { ExactLinkSlot(it) }
    }

    internal fun canStageExactLinkedTrack(item: MediaMetadata): Boolean = findExactLinkSlot(item) != null

    private data class LocalSelectionSlot(val title: String, val existing: MultiQueueObject? = null)

    /** Local library/filter/playlist entry owns an exact ordered list, not a mutable display title. */
    private fun findLocalSelectionSlot(title: String, items: List<MediaMetadata>, selected: Int, shuffled: Boolean): LocalSelectionSlot? {
        if (retired || selected !in items.indices || title.isBlank()) return null
        val base = title.trim()
        val identity = items.map { Triple(it.id, it.isLocal, it.localPath) }
        var firstFree: String? = null
        for (ordinal in 1..(masterQueues.size + 1)) {
            val name = if (ordinal == 1) base else "$base ($ordinal)"
            val matches = masterQueues.filter { it.title.trim().equals(name, ignoreCase = true) }
            if (matches.isEmpty()) {
                if (firstFree == null) firstFree = name
            } else if (matches.size == 1) {
                val candidate = matches.single()
                if (candidate.playlistId == null && candidate.shuffled == shuffled &&
                    candidate.queue.map { Triple(it.id, it.isLocal, it.localPath) } == identity)
                    return LocalSelectionSlot(candidate.title, candidate)
            }
        }
        return firstFree?.takeIf { masterQueues.size < maxQueues }?.let { LocalSelectionSlot(it) }
    }

    internal fun canStageLocalSelection(title: String, items: List<MediaMetadata>, selected: Int, shuffled: Boolean): Boolean =
        findLocalSelectionSlot(title, items, selected, shuffled) != null

    /** Staging alone never activates, replaces or evicts. The service commits selection/shuffle explicitly. */
    internal fun stageLocalSelection(title: String, items: List<MediaMetadata>, selected: Int, shuffled: Boolean): MultiQueueObject? {
        val slot = findLocalSelectionSlot(title, items, selected, shuffled) ?: return null
        return slot.existing ?: addQueue(slot.title, items, shuffled = false, delta = false, startIndex = selected)
    }

    /** Stage an exact watch link without replacing or evicting any existing queue. */
    internal fun addExactLinkedTrack(item: MediaMetadata): MultiQueueObject? {
        val slot = findExactLinkSlot(item) ?: return null
        syncCurrentPosition()
        return slot.existing ?: addQueue(slot.title, listOf(item))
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
        if (retired) return@batchQueueSaves null
        if (QUEUE_DEBUG)
            Log.d(
                TAG,
                "Adding to queue \"$title\". medialist size = ${mediaList.size}. forceInsert/replace/delta/startIndex = $forceInsert/$replace/$delta/$startIndex"
            )

        val incoming = mediaList.filterNotNull()
        if (incoming.isEmpty()) {
            return@batchQueueSaves null
        }
        val selectedIndex = mediaList.take(startIndex.coerceIn(0, mediaList.lastIndex))
            .count { it != null }.coerceAtMost(incoming.lastIndex)

        val match = masterQueues.firstOrNull { it.title == title } // look for matching queue. Title is uid
        if (match != null) { // found an existing queue
            // Titles ending in "+​" (u200B) signify a extension queue
            val anyExts = masterQueues.firstOrNull { it.title == match.title + " +\u200B" }
            if (replace) { // force replace
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: Replacing all queue items")

                match.replaceAll(incoming.mapIndexed { index, song -> song.copy(shuffleIndex = index) })
                match.queuePos = selectedIndex
                match.lastSongPos = C.TIME_UNSET
                if (shuffled) {
                    shuffle(match, false, true)
                    match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                }

                match.playlistId = continuationEndpoint

                saveQueueSongs(match)
                return@batchQueueSaves match
            }

            // Only an identical ordered occurrence list can use the requested raw index directly.
            val sameOccurrences = match.queue.map { it.id } == incoming.map { it.id }
            if (sameOccurrences && !forceInsert) { // jump to song, don't add
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: jump only")
                if (match.queuePos != selectedIndex) match.lastSongPos = C.TIME_UNSET
                match.queuePos = selectedIndex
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

                // add only the songs that are not already in the queue
                val additions = incoming.filter { song -> match.queue.none { song.id == it.id } }
                    .mapIndexed { index, song -> song.copy(shuffleIndex = match.queue.size + index) }
                match.queue.addAll(additions)

                // find the song in existing queue song, track the index to jump to
                val selected = incoming[selectedIndex]
                val occurrence = incoming.take(selectedIndex).count { it.id == selected.id }
                val rawIndex = match.queue.indexOfFirst { it === selected }.takeIf { it >= 0 }
                    ?: match.queue.indices.filter { match.queue[it].id == selected.id }.getOrNull(occurrence)
                if (rawIndex != null) {
                    if (match.queuePos != rawIndex) match.lastSongPos = C.TIME_UNSET
                    match.queuePos = rawIndex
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
                    if (retired) return@batchQueueSaves null
                    if (shuffled) {
                        shuffle(anyExts, false, true)
                        anyExts.queuePos = anyExts.queue.indexOf(anyExts.queue.find { it.shuffleIndex == 0 })
                        anyExts.playlistId = continuationEndpoint
                    }
                } else {
                    saveQueueSongs(match)
                    addSongsToQueue(match, Int.MAX_VALUE, mediaList.filterNotNull(), saveToDb = false)
                    if (retired) return@batchQueueSaves null
                    if (shuffled) {
                        shuffle(match, false, true)
                        match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                        match.playlistId = continuationEndpoint
                    }
                }

                // rewrite queue
                val target = anyExts ?: match
                target.playlistId = continuationEndpoint
                saveQueueSongs(target)

                return@batchQueueSaves target
            } else { // make new extension queue
                if (QUEUE_DEBUG)
                    Log.d(TAG, "Adding to queue: extension queue rename + extension queue additive")
                // add items to existing queue unconditionally
                saveQueueSongs(match)
                addSongsToQueue(match, Int.MAX_VALUE, mediaList.filterNotNull(), saveToDb = false)
                if (retired) return@batchQueueSaves null
                if (shuffled) {
                    shuffle(match, false, true)
                    match.queuePos = match.queue.indexOf(match.queue.find { it.shuffleIndex == 0 })
                }

                savedOrderRevision++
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
            val q = ArrayList(incoming.mapIndexed { index, song -> song.copy(shuffleIndex = index) })

            val newQueue = MultiQueueObject(
                queueId,
                title,
                q,
                false,
                selectedIndex,
                -1,
                masterQueues.size,
                continuationEndpoint
            )
            savedOrderRevision++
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
        item: MultiQueueObject,
        pos: Int,
        mediaList: List<MediaMetadata>,
        saveToDb: Boolean = true,
    ): Unit = batchQueueSaves(publish = saveToDb) {
        if (retired) return@batchQueueSaves
        val q = masterQueues.firstOrNull { it.id == item.id } ?: return@batchQueueSaves
        if (mediaList.isEmpty()) return@batchQueueSaves
        val items = mediaList.map { it.copy() }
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
        items.fastForEachIndexed { index, s ->
            s.shuffleIndex = listPos + index
        }

        if (q.shuffled) {
            q.queue.addAll(items)
        } else {
            q.queue.addAll(listPos, items)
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
        if (retired) return false
        val queue = masterQueues.firstOrNull { it.id == item.id } ?: return false
        val displayed = queue.getCurrentQueueShuffled().toMutableList()
        if (index !in displayed.indices) return false
        val current = queue.getCurrentSong()
        val removed = displayed.removeAt(index)
        val rawIndex = queue.queue.indexOfFirst { it === removed }
        if (rawIndex < 0) return false
        queue.queue.removeAt(rawIndex)
        displayed.fastForEachIndexed { order, song -> song.shuffleIndex = order }
        val selected = if (current === removed) {
            queue.lastSongPos = C.TIME_UNSET
            displayed.getOrNull(index.coerceAtMost(displayed.lastIndex))
        } else current
        queue.queuePos = queue.queue.indexOfFirst { it === selected }
        saveQueueSongs(queue)
        return true
    }

    /**
     * Deletes a queue
     *
     * @param item
     */
    fun deleteQueue(item: MultiQueueObject): Int {
        if (retired) return masterQueues.size
        if (QUEUE_DEBUG)
            Log.d(TAG, "DELETING QUEUE ${item.title}")

        val currentId = getCurrentQueue()?.id
        val match = masterQueues.firstOrNull { it.id == item.id }
        if (match != null) {
            savedOrderRevision++
            masterQueues.remove(match)
            masterIndex = masterQueues.indexOfFirst { it.id == currentId }
                .takeIf { it >= 0 } ?: masterQueues.lastIndex
            regenerateIndexes()
            markActiveQueue()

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
        if (retired) return C.INDEX_UNSET
        val item = masterQueues.getOrNull(index) ?: return C.INDEX_UNSET
        item.validateQueuePos()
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
        if (retired) return C.INDEX_UNSET
        val item = masterQueues.getOrNull(index) ?: return C.INDEX_UNSET
        item.validateQueuePos()
        if (item.queue.isEmpty()) return C.INDEX_UNSET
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

    /** Main-thread view of the exact cards and current selection that began a gesture. */
    internal class SavedQueueOrder internal constructor(
        internal val owner: QueueBoard,
        internal val orderRevision: Long,
        internal val selectionRevision: Long,
        internal val active: MultiQueueObject?,
        val cards: List<MultiQueueObject>,
    )

    internal fun ownsSavedQueueCard(card: MultiQueueObject): Boolean =
        !retired && masterQueues.any { it === card }

    internal fun captureSavedQueueOrder(
        visible: List<MultiQueueObject>,
        visibleActive: MultiQueueObject?,
    ): SavedQueueOrder? {
        val cards = masterQueues.toList()
        if (retired || visibleActive !== cards.getOrNull(masterIndex) || !sameSavedQueueCards(visible, cards)) return null
        return SavedQueueOrder(this, savedOrderRevision, selectionRevision, visibleActive, cards)
    }

    internal fun ownsSavedQueueOrder(order: SavedQueueOrder): Boolean =
        !retired && order.owner === this && order.orderRevision == savedOrderRevision &&
            order.selectionRevision == selectionRevision && order.active === masterQueues.getOrNull(masterIndex) &&
            sameSavedQueueCards(order.cards, masterQueues.toList())

    private fun sameSavedQueueCards(a: List<MultiQueueObject>, b: List<MultiQueueObject>): Boolean =
        a.size == b.size && a.indices.all { a[it] === b[it] }

    /** Persist only a completed move on the captured board, without reloading playback or rewriting members. */
    internal fun moveSavedQueue(order: SavedQueueOrder, movingId: Long, destination: Int): Boolean {
        if (!ownsSavedQueueOrder(order)) return false
        val from = order.cards.indexOfFirst { it.id == movingId }
        if (from < 0 || destination !in order.cards.indices || from == destination) return false
        val next = order.cards.toMutableList().apply { move(from, destination) }
        val active = order.active
        val nextActiveIndex = next.indexOfFirst { it === active }
        Snapshot.withMutableSnapshot {
            savedOrderRevision++
            masterIndex = nextActiveIndex
            masterQueues.clear()
            masterQueues.addAll(next)
            regenerateIndexes()
            markActiveQueue()
        }
        // Order changes only affect queue metadata; preserve the existing occurrence rows.
        saveAllQueues(masterQueues)
        return true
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
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return queue.queuePos
        val current = queue.getCurrentSong()
        items.move(fromIndex, toIndex)
        items.fastForEachIndexed { index, song -> song.shuffleIndex = index }
        queue.queuePos = queue.queue.indexOfFirst { it === current }
        saveQueueSongs(queue)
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
    fun getMasterIndex() = if (retired) C.INDEX_UNSET else masterIndex

    /**
     * Attach a UI to the committed board on the application thread. Do not select/bubble
     * a queue, prepare media, or replace a selection already made by a controller.
     * The same occurrence/permutation and position validation serve system resumption.
     */
    internal fun restoreForControls(): Boolean {
        if (retired) return false
        if (player.mediaItemCount != 0) return player.currentMediaItem != null
        val queue = getCurrentQueue() ?: return false
        val restored = playbackResumptionItems(player, queue)
        if (retired || getCurrentQueue() !== queue || player.mediaItemCount != 0 ||
            restored.startIndex !in restored.mediaItems.indices
        ) return false
        player.playWhenReady = false
        player.setMediaItems(restored.mediaItems, restored.startIndex, restored.startPositionMs)
        return !retired && player.currentMediaItem != null
    }

    /**
     * Retrieve the current queue
     *
     * @return Queue object (entire object)
     */
    fun getCurrentQueue(): MultiQueueObject? {
        if (retired) return null
        try {
            return masterQueues[masterIndex]
        } catch (e: IndexOutOfBoundsException) {
            masterIndex = masterQueues.size - 1 // reset var if invalid
            markActiveQueue()
            return null
        }
    }

    fun renameQueue(queue: MultiQueueObject, newName: String) {
        if (retired) return
        if (newName.isBlank() || masterQueues.any { it.id != queue.id && it.title == newName }) return
        val oldIndex = masterQueues.indexOfFirst { it.id == queue.id }
        if (oldIndex >= 0 && masterQueues[oldIndex].title != newName) {
            savedOrderRevision++
            val q = masterQueues.removeAt(oldIndex)
            masterQueues.add(oldIndex, q.copy(title = newName))
            saveQueue()

            if (QUEUE_DEBUG)
                Log.d(TAG, "Renamed queue from \"${queue.title}\" to \"$newName\"")
        }
    }

    internal fun resolvePreloadTitle(queueId: Long, expectedTitle: String?, suggestedTitle: String?): String? {
        if (retired) return null
        val queue = masterQueues.firstOrNull { it.id == queueId } ?: return null
        if (queue.title == expectedTitle && suggestedTitle != null) renameQueue(queue, suggestedTitle)
        return masterQueues.firstOrNull { it.id == queueId }?.title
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
        if (retired) return null
        return try {
            val q = masterQueues[index]
            setCurrQueue(q, shouldResume)
            return q.takeUnless { retired }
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
        return q.takeUnless { retired }
    }

    /**
     * Load a queue into the media player. This should ran exclusively on the main thread.
     *
     * @param item Queue object
     * @param shouldResume Set to true for the player should resume playing at the current song's last save position or
     * false to start from the beginning.
     * @return New current position tracker
     */
    fun setCurrQueue(item: MultiQueueObject?, shouldResume: Boolean = true, selectedIndex: Int? = null): Int? = batchQueueSaves {
        if (retired) return@batchQueueSaves null
        val canonical = if (item == null) null else masterQueues.firstOrNull { it.id == item.id } ?: return@batchQueueSaves null
        if (selectedIndex != null) {
            val source = item ?: return@batchQueueSaves null
            val target = canonical ?: return@batchQueueSaves null
            if (selectedIndex !in source.queue.indices) return@batchQueueSaves null
            val sourceIndex = if (source.shuffled) {
                source.queue.indexOfFirst { it.shuffleIndex == selectedIndex }
            } else selectedIndex
            val selected = source.queue.getOrNull(sourceIndex) ?: return@batchQueueSaves null
            val rawIndex = if (source.queue.map { it.id } == target.queue.map { it.id }) sourceIndex else {
                val matches = target.queue.indices.filter { target.queue[it] === selected }
                matches.singleOrNull() ?: return@batchQueueSaves null
            }
            if (rawIndex !in target.queue.indices) return@batchQueueSaves null
            syncCurrentPosition()
            if (target.queuePos != rawIndex) target.lastSongPos = C.TIME_UNSET
            target.queuePos = rawIndex
        } else if (canonical !== getCurrentQueue()) {
            syncCurrentPosition()
        }
        loadCurrentQueue(canonical, shouldResume)
    }

    private fun loadCurrentQueue(item: MultiQueueObject?, shouldResume: Boolean): Int? {
        selectionRevision++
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
        val lastSongPos = if (shouldResume) item.resumptionPositionMs() else C.TIME_UNSET
        val realQueuePos = item.queuePos
        masterIndex = masterQueues.indexOf(item)
        markActiveQueue()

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
                && player.currentMetadata === mediaItems[queuePos]
        if (seamlessSupported) {
            Log.d(TAG, "Trying seamless queue switch. Is first song?: ${queuePos == 0}")
            val playerIndex = player.currentMediaItemIndex

            if (queuePos == 0) {
                val playerItemCount = player.mediaItemCount
                // player.player.replaceMediaItems seems to stop playback so we
                // remove all songs except the currently playing one and then add the list of new items
                if (playerIndex < playerItemCount - 1) {
                    player.removeMediaItems(playerIndex + 1, playerItemCount)
                    if (retired) return null
                }
                if (playerIndex > 0) {
                    player.removeMediaItems(0, playerIndex)
                    if (retired) return null
                }
                // add all songs except the first one since it is already present and playing
                player.addMediaItems(mediaItems.drop(1).map { it.toMediaItem() })
            } else {
                // replace items up to current playing, then replace items after current
                player.replaceMediaItems(
                    0, playerIndex,
                    mediaItems.subList(0, queuePos).map { it.toMediaItem() })
                if (retired) return null
                player.replaceMediaItems(
                    queuePos + 1, Int.MAX_VALUE,
                    mediaItems.subList(queuePos + 1, mediaItems.size).map { it.toMediaItem() })
            }
        } else {
            Log.d(TAG, "Seamless is not supported. Loading songs in directly")
            player.setMediaItems(mediaItems.map { it.toMediaItem() }, queuePos, lastSongPos)
        }

        if (retired) return null
        bubbleUp(item)
        if (player.shuffleModeEnabled != item.shuffled) {
            player.shuffleModeEnabled = item.shuffled
        }
        return if (retired) null else queuePos
    }

    /**
     * Update the current position index of the current queue
     *
     * @param index
     */
    internal fun syncCurrentPosition() {
        val queue = getCurrentQueue() ?: return
        val item = player.currentMediaItem ?: return
        if (player.mediaItemCount != queue.queue.size) return
        val index = player.currentMediaItemIndex
        if (index !in queue.queue.indices) return
        val rawIndex = if (queue.shuffled) queue.queue.indexOfFirst { it.shuffleIndex == index } else index
        if (queue.queue.getOrNull(rawIndex)?.id != item.mediaId) return
        val position = player.queueResumePositionMs()
        if (position < 0 || (queue.queuePos == rawIndex && queue.lastSongPos == position)) return
        queue.queuePos = rawIndex
        queue.lastSongPos = position
        saveQueue()
    }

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
        if (retired || suppressedQueueSaves > 0) return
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
                if (!retired) persist(masterQueues, members)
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
