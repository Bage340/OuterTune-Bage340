/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O⁠ute⁠rTu⁠ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.player

import android.content.res.Configuration
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Player.STATE_ENDED
import androidx.media3.common.Timeline
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.CONTENT_TYPE_SONG
import com.dd3boh.outertune.constants.ListItemHeight
import com.dd3boh.outertune.constants.ListThumbnailSize
import com.dd3boh.outertune.constants.LockQueueKey
import com.dd3boh.outertune.constants.PLAYER_DEBUG
import com.dd3boh.outertune.constants.PlayerHorizontalPadding
import com.dd3boh.outertune.constants.SeekIncrement
import com.dd3boh.outertune.constants.SeekIncrementKey
import com.dd3boh.outertune.constants.ShowQueueTitleKey
import com.dd3boh.outertune.extensions.metadata
import com.dd3boh.outertune.extensions.move
import com.dd3boh.outertune.extensions.supportsWideScreen
import com.dd3boh.outertune.extensions.tabMode
import com.dd3boh.outertune.extensions.toggleRepeatMode
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.MultiQueueObject
import com.dd3boh.outertune.playback.PlayerConnection
import com.dd3boh.outertune.ui.component.BottomSheet
import com.dd3boh.outertune.ui.component.BottomSheetState
import com.dd3boh.outertune.ui.component.EmptyPlaceholder
import com.dd3boh.outertune.ui.component.rememberExplicitDropDetector
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.component.SelectHeader
import com.dd3boh.outertune.ui.component.VisibleSelection
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.button.ResizableIconButton
import com.dd3boh.outertune.ui.component.items.MediaMetadataListItem
import com.dd3boh.outertune.ui.menu.PlayerMenu
import com.dd3boh.outertune.ui.menu.QueueMenu
import com.dd3boh.outertune.utils.makeTimeString
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.roundToInt

@Composable
fun QueueSheet(
    state: BottomSheetState,
    onTerminate: () -> Unit,
    playerBottomSheetState: BottomSheetState,
    navController: NavController,
    windowInsets: WindowInsets = WindowInsets.safeDrawing,
    modifier: Modifier = Modifier,
    expandedNoticeHost: (@Composable (Modifier, Modifier) -> Unit)? = null,
) {
    if (PLAYER_DEBUG) Log.v("QueueSheet", "Q-1")
    val haptic = LocalHapticFeedback.current
    BottomSheet(
        state = state,
        background = {
            Box(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceColorAtElevation(NavigationBarDefaults.Elevation))
                    .fillMaxSize()
            )
        },
        modifier = modifier,
        collapsedContent = {
            if (PLAYER_DEBUG) Log.v("QueueSheet", "Q-2")
            val showQueueTitle by rememberPreference(ShowQueueTitleKey, defaultValue = true)
            val queueTitle = if (showQueueTitle) currentQueueTitle(LocalPlayerConnection.current) else null
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        windowInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .clickable {
                        state.expandSoft()
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    }
            ) {
                Icon(
                    imageVector = Icons.Rounded.ExpandLess,
                    tint = MaterialTheme.colorScheme.onSurface,
                    contentDescription = null,
                )
                if (!queueTitle.isNullOrBlank()) {
                    Text(
                        text = queueTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )
                }
            }
        },
    ) {
        NoticeReservedPane(
            modifier = Modifier.fillMaxSize(),
            notice = if (expandedNoticeHost != null) {
                {
                    expandedNoticeHost(
                        Modifier.widthIn(max = 560.dp),
                        Modifier.windowInsetsPadding(windowInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                    )
                }
            } else null,
        ) {
            QueueContent(
                queueState = state,
                onTerminate = onTerminate,
                playerState = playerBottomSheetState,
                navController = navController,
                windowInsets = windowInsets,
            )
        }
    }
}

/**
 * Title of the queue currently loaded in the player, or null when nothing is loaded.
 */
@Composable
private fun currentQueueTitle(playerConnection: PlayerConnection?): String? {
    playerConnection ?: return null
    val queueBoard by playerConnection.queueBoard.collectAsState()
    // `masterIndex` is not observable; queue switches update the player timeline, and renames
    // edit the `masterQueues` list that `getCurrentQueue()` reads below.
    val queueWindows by playerConnection.queueWindows.collectAsState()
    if (queueWindows.isEmpty()) return null
    return queueBoard.getCurrentQueue()?.title
}

@Composable
fun QueueScreen(
    onTerminate: () -> Unit,
    playerBottomSheetState: BottomSheetState,
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
    ) {
        QueueContent(
            onTerminate = onTerminate,
            playerState = playerBottomSheetState,
            navController = navController
        )
    }
}

@Composable
fun BoxScope.QueueContent(
    queueState: BottomSheetState? = null,
    playerState: BottomSheetState,
    onTerminate: () -> Unit,
    navController: NavController,
    windowInsets: WindowInsets = WindowInsets.safeDrawing,
) {
    if (PLAYER_DEBUG) Log.v("QueueContent", "QC-1")
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val qb by playerConnection.queueBoard.collectAsState()

    // preferences
    var lockQueue by rememberPreference(LockQueueKey, defaultValue = false)

    // player
    val currentWindowIndex by playerConnection.currentWindowIndex.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val playbackState by playerConnection.playbackState.collectAsState()

    // player controls
    val shuffleModeEnabled by playerConnection.shuffleModeEnabled.collectAsState()
    val canShuffle by playerConnection.canShuffle.collectAsState()
    val controlsReady by playerConnection.controlsReady.collectAsState()
    val canSkipPrevious by playerConnection.canSkipPrevious.collectAsState()
    val canSkipNext by playerConnection.canSkipNext.collectAsState()
    val repeatMode by playerConnection.repeatMode.collectAsState()
    val seekIncrement by rememberEnumPreference(
        key = SeekIncrementKey,
        defaultValue = SeekIncrement.OFF
    )

    // ui
    val tabMode = context.tabMode()
    val wideScreen = context.supportsWideScreen()
    val landscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE && wideScreen && !tabMode

    val insetsSTE = windowInsets.only(
        WindowInsetsSides.Start + WindowInsetsSides.Top + WindowInsetsSides.End
    )
    val insetsSE = windowInsets.only(WindowInsetsSides.Start + WindowInsetsSides.End)
    val insetsS = windowInsets.only(WindowInsetsSides.Start)
    val insetsE = windowInsets.only(WindowInsetsSides.End)
    val insetsT = windowInsets.only(WindowInsetsSides.Top)


    val queueWindows by playerConnection.queueWindows.collectAsState()

    // multi queue vars
    // A cold attach is not a user-selected detached queue. Only explicit browsing
    // enters that mode, and a replacement board cannot inherit a stale selection.
    var mqExpand by remember(qb) { mutableStateOf(false) }
    var detachedHead by remember(qb) { mutableStateOf(false) }
    var detachedQueue by remember(qb) { mutableStateOf<MultiQueueObject?>(null) }
    val boardReady by playerConnection.service.qbInit.collectAsState()
    var savedDrag by remember(qb) { mutableStateOf<SavedQueueDrag?>(null) }


    val player = playerConnection.player
    val shownBoard = qb
    val shownDetached = detachedHead
    val shownQueue = if (shownDetached) detachedQueue else shownBoard.getCurrentQueue()
    // Read the original timeline indices, even when a window has no display metadata.
    // The existing QueueWindow flow invalidates this snapshot when the real timeline changes.
    val activeRows = remember(player, queueWindows) {
        val timeline = player.currentTimeline
        val window = Timeline.Window()
        (0 until timeline.windowCount).mapNotNull { index ->
            val item = timeline.getWindow(index, window).mediaItem
            val media = item.metadata ?: return@mapNotNull null
            val uid = window.uid ?: return@mapNotNull null
            QueueDisplayRow(index, QueueRowOccurrence(item.mediaId, QueueTimelineOccurrence(uid)), media)
        }
    }
    val detachedRows = if (shownDetached) {
        shownQueue?.getCurrentQueueShuffled().orEmpty().mapIndexed { index, item ->
            QueueDisplayRow(index, QueueRowOccurrence(item.id, QueueDetachedOccurrence(item)), item)
        }
    } else emptyList()
    val canonicalRows = if (shownDetached) detachedRows else activeRows
    // Dragging keeps an isolated temporary order only; the player's real timeline remains authoritative.
    val sortableRows = remember(canonicalRows) { canonicalRows.toMutableStateList() }
    val lazySongsListState = rememberLazyListState()

    var isSearching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val visibleQuery = query.text.takeIf { isSearching }
    val allRows = sortableRows.toList()
    val visibleRows = remember(allRows, visibleQuery) {
        if (visibleQuery.isNullOrBlank()) allRows else allRows.filter { row ->
            row.item.title.contains(visibleQuery, ignoreCase = true) ||
                row.item.artists.fastAny { it.name.contains(visibleQuery, ignoreCase = true) }
        }
    }

    var inSelectMode by remember { mutableStateOf(false) }
    val actionScope = remember(shownBoard, shownQueue?.id, shownDetached, canonicalRows, visibleQuery) { Any() }
    val latestActionScope by rememberUpdatedState(actionScope)
    val actionScopeActive = remember { mutableStateOf(false) }
    DisposableEffect(actionScope) {
        actionScopeActive.value = true
        onDispose {
            actionScopeActive.value = false
            playerConnection.cancelLocalQueue(actionScope)
        }
    }
    val selectedItems = remember(actionScope) { mutableStateListOf<String>() }
    val visibleSelection = remember(visibleRows) { VisibleSelection(visibleRows) { it.key } }
    val searchDescription = stringResource(R.string.search)
    val focusRequester = remember { FocusRequester() }

    val onExitSelectionMode = {
        inSelectMode = false
        selectedItems.clear()
    }
    val onExitQueueSearch = {
        onExitSelectionMode()
        isSearching = false
        query = TextFieldValue()
    }

    LaunchedEffect(isSearching) {
        if (isSearching && (queueState == null || queueState.isExpanded)) focusRequester.requestFocus()
    }
    if (inSelectMode) {
        BackHandler(onBack = onExitSelectionMode)
    } else if (isSearching) {
        BackHandler(onBack = onExitQueueSearch)
    }

    fun isCurrentActionScope(): Boolean {
        if (!actionScopeActive.value || latestActionScope !== actionScope || playerConnection.queueBoard.value !== shownBoard ||
            shownDetached != detachedHead || visibleQuery != query.text.takeIf { isSearching }
        ) return false
        return if (shownDetached) {
            shownQueue != null && detachedQueue === shownQueue && shownBoard.masterQueues.any { it === shownQueue }
        } else {
            shownBoard.getCurrentQueue() === shownQueue
        }
    }

    fun liveRowIndex(row: QueueDisplayRow<MediaMetadata>): Int? {
        return resolveQueueRowIndex(row, isCurrentActionScope()) { index ->
            if (shownDetached) {
                val item = shownQueue?.getCurrentQueueShuffled()?.getOrNull(index) ?: return@resolveQueueRowIndex null
                QueueRowOccurrence(item.id, QueueDetachedOccurrence(item))
            } else {
                val timeline = player.currentTimeline
                if (index !in 0 until timeline.windowCount) return@resolveQueueRowIndex null
                val window = timeline.getWindow(index, Timeline.Window())
                val uid = window.uid ?: return@resolveQueueRowIndex null
                QueueRowOccurrence(window.mediaItem.mediaId, QueueTimelineOccurrence(uid))
            }
        }
    }

    // Searching is read-only with respect to queue structure; a filtered viewport is not a timeline.
    val hasCompleteTimeline = activeRows.size == queueWindows.size
    fun mayEditSongs() = mayEditQueueRows(isSearching, inSelectMode, detachedHead, lockQueue, hasCompleteTimeline)
    var dragInfo by remember { mutableStateOf<QueueDragMove?>(null) }
    val reorderableState = rememberReorderableLazyListState(
        lazyListState = lazySongsListState,
        scrollThresholdPadding = WindowInsets.systemBars.add(
            WindowInsets(top = ListItemHeight, bottom = ListItemHeight)
        ).asPaddingValues()
    ) { from, to ->
        if (mayEditSongs() && isCurrentActionScope() && from.index in sortableRows.indices && to.index in sortableRows.indices) {
            val previous = dragInfo
            if (previous == null || previous.scope === actionScope) {
                dragInfo = QueueDragMove(actionScope, previous?.from ?: from.index, to.index)
                sortableRows.move(from.index, to.index)
            }
        }
    }
    LaunchedEffect(reorderableState.isAnyItemDragging, actionScope) {
        if (!reorderableState.isAnyItemDragging) {
            val move = dragInfo ?: return@LaunchedEffect
            dragInfo = null
            if (move.scope === actionScope && move.from != move.to && mayEditSongs()) {
                val from = canonicalRows.getOrNull(move.from)?.let(::liveRowIndex)
                val to = canonicalRows.getOrNull(move.to)?.let(::liveRowIndex)
                if (from != null && to != null) {
                    shownBoard.moveSong(from, to)
                    player.moveMediaItem(from, to)
                    return@LaunchedEffect
                }
            }
            sortableRows.clear()
            sortableRows.addAll(canonicalRows)
        }
    }

    val committedQueues = if (boardReady) shownBoard.masterQueues.toList() else emptyList()
    val activeSavedQueue = if (boardReady) shownBoard.getCurrentQueue() else null
    fun boardIsLive(): Boolean =
        playerConnection.queueBoard.value === shownBoard && playerConnection.service.qbInit.value

    fun canReorderSavedQueues(): Boolean =
        boardIsLive() && !lockQueue && (landscape || (mqExpand && !isSearching)) &&
            (queueState == null || queueState.isExpanded)

    fun canActOnSavedQueue(card: MultiQueueObject): Boolean =
        boardIsLive() && savedDrag == null && shownBoard.ownsSavedQueueCard(card)

    val visibleSavedQueues = savedDrag?.takeIf {
        canReorderSavedQueues() && shownBoard.ownsSavedQueueOrder(it.order)
    }?.preview ?: committedQueues
    val lazyQueuesListState = rememberLazyListState()
    val reorderableStateEx = rememberReorderableLazyListState(
        lazyListState = lazyQueuesListState,
        scrollThresholdPadding = WindowInsets.systemBars.add(
            WindowInsets(top = ListItemHeight, bottom = ListItemHeight)
        ).asPaddingValues()
    ) move@{ from, to ->
        val drag = savedDrag ?: return@move
        if (!canReorderSavedQueues() || !shownBoard.ownsSavedQueueOrder(drag.order)) return@move
        val fromId = from.key as? Long ?: return@move
        val toId = to.key as? Long ?: return@move
        savedDrag = drag.across(fromId, toId)
    }

    fun finishSavedDrag(ticket: Any, released: Boolean) {
        val drag = savedDrag ?: return
        if (drag.ticket !== ticket) return
        savedDrag = null
        val destination = drag.releasedDestination(ticket, released) ?: return
        if (canReorderSavedQueues()) shownBoard.moveSavedQueue(drag.order, drag.movingId, destination)
    }

    // Helpers
    fun exitDetachHead() {
        detachedHead = false
        detachedQueue = null // detachedQueue should only exist in detached mode
        onExitSelectionMode()
    }

    LaunchedEffect(canonicalRows, isSearching) {
        if (!isSearching) {
            val index = if (shownDetached) shownQueue?.getQueuePosShuffled() else currentWindowIndex
            val renderedIndex = canonicalRows.indexOfFirst { it.originalIndex == index }
            if (renderedIndex >= 0) lazySongsListState.scrollToItem(renderedIndex)
        }
    }

    val queueHeader: @Composable ColumnScope.(Modifier) -> Unit = { modifier ->
        if (PLAYER_DEBUG) Log.v("QueueContent", "QC-mq_a")

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.queues_title),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ResizableIconButton(
                    icon = if (lockQueue) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    onClick = {
                        savedDrag = null
                        lockQueue = !lockQueue
                    },
                )

                if (!landscape) {
                    ResizableIconButton(
                        icon = Icons.Rounded.Close,
                        onClick = {
                            savedDrag = null
                            mqExpand = false
                            exitDetachHead()
                        },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }
        }
    }

    val queueList: @Composable ColumnScope.(PaddingValues) -> Unit = { contentPadding ->
        if (PLAYER_DEBUG) Log.v("QueueContent", "QC-mq_b")
        LaunchedEffect(mqExpand) { // scroll to queue
            val activeIndex = committedQueues.indexOfFirst { it === activeSavedQueue }
            if (mqExpand && activeIndex >= 0) {
                lazyQueuesListState.animateScrollToItem(activeIndex)
                val renderedIndex = canonicalRows.indexOfFirst { it.originalIndex == currentWindowIndex }
                if (renderedIndex >= 0) lazySongsListState.scrollToItem(renderedIndex)
            }
        }

        if (visibleSavedQueues.isEmpty()) {
            Text(text = stringResource(R.string.queues_empty))
        }

        LazyColumn(
            state = lazyQueuesListState,
            contentPadding = contentPadding,
            modifier = if (queueState != null) Modifier.nestedScroll(queueState.preUpPostDownNestedScrollConnection) else Modifier
        ) {
            itemsIndexed(
                items = visibleSavedQueues,
                key = { _, item -> item.id }
            ) { index, mq ->
                val isActiveQueue = mq === activeSavedQueue
                val detector = rememberExplicitDropDetector(
                    onStart = start@{
                        if (!canReorderSavedQueues() || savedDrag != null) return@start null
                        val order = shownBoard.captureSavedQueueOrder(committedQueues, activeSavedQueue) ?: return@start null
                        val drag = SavedQueueDrag.begin(order, mq.id) ?: return@start null
                        savedDrag = drag
                        drag.ticket
                    },
                    onFinish = ::finishSavedDrag,
                )
                ReorderableItem(
                    state = reorderableStateEx,
                    key = mq.id,
                ) {
                    Row( // wrapper
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isActiveQueue) {
                                    MaterialTheme.colorScheme.tertiary.copy(0.3f)
                                } else if (detachedHead && detachedQueue === mq) {
                                    MaterialTheme.colorScheme.tertiary.copy(0.1f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .semantics { selected = isActiveQueue }
                            .combinedClickable(
                                onClick = browse@{
                                    if (!canActOnSavedQueue(mq)) return@browse
                                    // Browsing another saved queue never changes playback.
                                    if (shownBoard.getCurrentQueue() === mq) {
                                        exitDetachHead()
                                    } else {
                                        detachedHead = true
                                        isSearching = false // no searching in detach mode
                                        detachedQueue = mq
                                        onExitSelectionMode()
                                    }
                                },
                                onLongClick = menu@{
                                    if (!canActOnSavedQueue(mq)) return@menu
                                    menuState.show {
                                        QueueMenu(
                                            navController = navController,
                                            mq = mq,
                                            owner = shownBoard,
                                            isTargetLive = { canActOnSavedQueue(mq) },
                                            onDismiss = menuState::dismiss
                                        )
                                    }
                                }
                            )
                    ) {
                        Row( // row contents (wrapper is needed for margin)
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(horizontal = 40.dp, vertical = 8.dp)
                                .fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.weight(1f, false)
                            ) {
                                if (!lockQueue) {
                                    ResizableIconButton(
                                        icon = Icons.Rounded.Close,
                                        onClick = close@{
                                            if (lockQueue || !canActOnSavedQueue(mq)) return@close
                                            val wasActive = shownBoard.getCurrentQueue() === mq
                                            val remainingQueues = shownBoard.deleteQueue(mq)
                                            if (wasActive) shownBoard.setCurrQueue()
                                            exitDetachHead()
                                            if (remainingQueues < 1) {
                                                onTerminate.invoke()
                                            }
                                        },
                                    )
                                }
                                Text(
                                    text = "${index + 1}. ${mq.title}",
                                    maxLines = 1,
                                    overflow = TextOverflow.MiddleEllipsis,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 0.dp)
                                )
                            }

                            if (!lockQueue) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = null,
                                    modifier = Modifier.draggableHandle(dragGestureDetector = detector)
                                )
                            }
                        }
                    }
                }
            }
        }
        LazyColumnScrollbar(
            state = lazyQueuesListState,
        )
    }

    val songHeader: @Composable ColumnScope.(Modifier) -> Unit = { modifier ->
        if (PLAYER_DEBUG) Log.v("QueueContent", "QC-s_a")
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Column {
                Text(
                    text = stringResource(R.string.songs),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // play the detached queue
            if (detachedHead) {
                // Browsing is still non-mutating. Switching preserves the current play/pause
                // intent; the existing Play icon remains the explicit way to start audio.
                TextButton(
                    enabled = controlsReady && detachedQueue?.queue?.isNotEmpty() == true,
                    onClick = {
                        val target = detachedQueue ?: return@TextButton
                        if (!isCurrentActionScope()) return@TextButton
                        playerConnection.supersedePendingQueueStart()
                        if (qb.setCurrQueue(target) != null) exitDetachHead()
                    },
                ) { Text(stringResource(R.string.switch_queue), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                ResizableIconButton(
                    icon = Icons.Rounded.PlayArrow,
                    onClick = {
                        val target = detachedQueue ?: return@ResizableIconButton
                        coroutineScope.launch(Dispatchers.Main) {
                            // A tap after the visible queue changed is stale, not a Play on the new owner.
                            if (!isCurrentActionScope()) return@launch
                            playerConnection.supersedePendingQueueStart()
                            if (qb.setCurrQueue(target) == null) return@launch
                            playerConnection.player.prepare() // else cannot click to play after auto-skip onError stop
                            playerConnection.player.playWhenReady = true
                            exitDetachHead()
                        }
                    }
                )
            } else if (!isSearching) {
                ResizableIconButton(
                    icon = Icons.Rounded.Search,
                    modifier = Modifier.semantics { contentDescription = searchDescription },
                    onClick = {
                        isSearching = true
                    }
                )
            }
        }
    }

    val songList: @Composable ColumnScope.(PaddingValues) -> Unit = { contentPadding ->
        if (PLAYER_DEBUG) Log.v("QueueContent", "QC-s_b")
        LazyColumn(
            state = lazySongsListState,
            contentPadding = contentPadding,
            modifier = if (queueState != null) Modifier.nestedScroll(queueState.preUpPostDownNestedScrollConnection) else Modifier
        ) {
            if (visibleRows.isEmpty()) {
                item {
                    EmptyPlaceholder(
                        icon = Icons.Rounded.MusicNote,
                        text = stringResource(if (isSearching) R.string.no_results_found else R.string.queues_empty),
                        modifier = Modifier.animateItem()
                    )
                }
            }

            val thumbnailSize = (ListThumbnailSize.value * density.density).roundToInt()
            itemsIndexed(
                items = visibleRows,
                key = { _, row -> row.key },
                contentType = { _, _ -> CONTENT_TYPE_SONG }
            ) { _, row ->
                ReorderableItem(
                    state = reorderableState,
                    key = row.key,
                    enabled = mayEditSongs(),
                ) {
                    // A drag started on a removed/replaced occurrence must not attach to its successor.
                    val dismissState = key(actionScope, row.occurrence) {
                        rememberSwipeToDismissBoxState(
                            positionalThreshold = { it },
                            confirmValueChange = { dismissValue ->
                                if (dismissValue == SwipeToDismissBoxValue.Settled || !mayEditSongs()) {
                                    return@rememberSwipeToDismissBoxState false
                                }
                                val index = liveRowIndex(row) ?: return@rememberSwipeToDismissBoxState false
                                if (!shownBoard.removeCurrentQueueSong(index)) return@rememberSwipeToDismissBoxState false
                                player.removeMediaItem(index)
                                sortableRows.remove(row)
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                true
                            }
                        )
                    }

                    val onCheckedChange: (Boolean) -> Unit = onCheckedChange@{ checked ->
                        if (!isCurrentActionScope() || liveRowIndex(row) == null) return@onCheckedChange
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        if (checked) {
                            if (row.key !in selectedItems) selectedItems.add(row.key)
                        } else {
                            selectedItems.remove(row.key)
                        }
                    }

                    val content = @Composable {
                        MediaMetadataListItem(
                            mediaMetadata = row.item,
                            isActive = if (shownDetached) row.originalIndex == shownQueue?.getQueuePosShuffled()
                                else row.originalIndex == currentWindowIndex,
                            isPlaying = isPlaying && !shownDetached,
                            trailingContent = {
                                if (inSelectMode) {
                                    Checkbox(
                                        checked = row.key in selectedItems,
                                        onCheckedChange = onCheckedChange
                                    )
                                } else {
                                    IconButton(
                                        onClick = {
                                            if (liveRowIndex(row) != null) {
                                                menuState.show {
                                                    PlayerMenu(
                                                        mediaMetadata = row.item,
                                                        navController = navController,
                                                        playerBottomSheetState = playerState,
                                                        onDismiss = menuState::dismiss,
                                                    )
                                                }
                                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = null
                                        )
                                    }
                                    if (mayEditSongs()) {
                                        Icon(
                                            imageVector = Icons.Rounded.DragHandle,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .padding(end = 16.dp)
                                                .draggableHandle()
                                        )
                                    }
                                }
                            },
                            isSelected = inSelectMode && row.key in selectedItems,
                            preferredSize = thumbnailSize,
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = click@{
                                        if (inSelectMode) {
                                            onCheckedChange(row.key !in selectedItems)
                                        } else {
                                            if (dragInfo != null) return@click
                                            val index = liveRowIndex(row) ?: return@click
                                            if (!shownDetached && index == player.currentMediaItemIndex) {
                                                playerConnection.togglePlayback()
                                            } else {
                                                playerConnection.playVisibleQueueOccurrence(
                                                    owner = actionScope,
                                                    uiScope = coroutineScope,
                                                    item = row.item,
                                                    isCurrentOccurrence = { liveRowIndex(row) == index },
                                                ) playOccurrence@{
                                                    if (shownDetached) {
                                                        if (shownBoard.setCurrQueue(shownQueue, false, selectedIndex = index) == null) {
                                                            return@playOccurrence
                                                        }
                                                    } else {
                                                        player.seekToDefaultPosition(index)
                                                    }
                                                    player.prepare()
                                                    player.playWhenReady = true
                                                    exitDetachHead()
                                                }
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        if (!inSelectMode && liveRowIndex(row) != null) {
                                            inSelectMode = true
                                            if (row.key !in selectedItems) selectedItems.add(row.key)
                                        }
                                    }
                                )
                        )
                    }

                    if (mayEditSongs()) {
                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {},
                            content = { content() }
                        )
                    } else {
                        content()
                    }
                }
            }
        }
        LazyColumnScrollbar(
            state = lazySongsListState,
        )
    }

    val searchBar: @Composable ColumnScope.() -> Unit = {
        if (PLAYER_DEBUG) Log.v("QueueContent", "QC-searchbar")
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (isSearching && !detachedHead) {
                        onExitQueueSearch()
                    } else {
                        navController.navigateUp()
                    }
                },
                modifier = Modifier.padding(start = 16.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null
                )
            }
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.search),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
            )
        }
    }

    val queueSelectionHeader: @Composable RowScope.() -> Unit = {
        val keys = selectedItems.toList()
        val picked = remember(visibleSelection, keys) { visibleSelection.selectedRows(keys) }
        SelectHeader(
            navController = navController,
            selectedItems = picked.map { it.item },
            totalItemCount = visibleSelection.size,
            onSelectAll = {
                if (isCurrentActionScope()) {
                    selectedItems.clear()
                    selectedItems.addAll(visibleSelection.allKeys())
                }
            },
            onDeselectAll = { selectedItems.clear() },
            menuState = menuState,
            onDismiss = onExitSelectionMode,
            exactSelectionKey = actionScope to picked.map { it.key },
        )
    }

    // queue info + player controls
    val bottomNav: @Composable ColumnScope.() -> Unit = {
        if (PLAYER_DEBUG) Log.v("QueueContent", "QC-nav")

        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .fillMaxWidth()
                .windowInsetsPadding(windowInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.End))
                .clickable {
                    queueState?.collapseSoft()
                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
        ) {
            // queue info
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(24.dp, 12.dp)
            ) {
                // handle selection mode
                if (inSelectMode && !isSearching) {
                    queueSelectionHeader()
                } else {
                    // queue title and show multiqueue button
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(12.dp))
                            .padding(2.dp)
                            .weight(1f)
                            .clickable(enabled = !landscape && !queueWindows.isEmpty()) {
                                savedDrag = null
                                mqExpand = !mqExpand
                                if (mqExpand) {
                                    exitDetachHead()
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                            }
                    ) {
                        Text(
                            text = detachedQueue?.title ?: activeSavedQueue?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                        )
                        ResizableIconButton(
                            icon = if (mqExpand) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            enabled = !landscape && !queueWindows.isEmpty(),
                            onClick = {
                                savedDrag = null
                                mqExpand = !mqExpand
                                if (mqExpand) {
                                    exitDetachHead()
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                            },
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        fun getQueueLength(): Int {
                            return if (!detachedHead) {
                                queueWindows.sumOf { it.mediaItem.metadata!!.duration }
                            } else detachedQueue?.queue?.sumOf { it.duration } ?: 0
                        }

                        fun getQueuePositionStr(): String {
                            return if (!detachedHead) {
                                "${currentWindowIndex + 1} / ${queueWindows.size}"
                            } else {
                                detachedQueue?.let {
                                    "${it.getQueuePosShuffled() + 1} / ${it.getSize()}"
                                } ?: "–/–"
                            }
                        }
                        Text(
                            text = getQueuePositionStr(),
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Text(
                            text = makeTimeString(getQueueLength() * 1000L),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            // player controls
            if (queueState != null) {
                val iconButtonColor = MaterialTheme.colorScheme.onSecondaryContainer
                Row(
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PlayerHorizontalPadding)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        ResizableIconButton(
                            if (shuffleModeEnabled) R.drawable.shuffle_on else R.drawable.shuffle_off,
                            modifier = Modifier
                                .size(32.dp)
                                .padding(4.dp)
                                .align(Alignment.Center),
                            color = iconButtonColor,
                            enabled = !detachedHead && canShuffle,
                            onClick = {
                                playerConnection.triggerShuffle()
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        ResizableIconButton(
                            icon = Icons.Rounded.SkipPrevious,
                            modifier = Modifier
                                .size(32.dp)
                                .align(Alignment.Center),
                            color = iconButtonColor,
                            enabled = !detachedHead && canSkipPrevious,
                            onClick = {
                                playerConnection.skipPrevious()
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                        )
                    }

                    if (seekIncrement != SeekIncrement.OFF) {
                        Box(modifier = Modifier.weight(1f)) {
                            ResizableIconButton(
                                icon = Icons.Rounded.FastRewind,
                                modifier = Modifier
                                    .size(32.dp)
                                    .align(Alignment.Center),
                                onClick = {
                                    playerConnection.player.seekTo(playerConnection.player.currentPosition - seekIncrement.millisec)
                                }
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    Box(modifier = Modifier.weight(1f)) {
                        ResizableIconButton(
                            icon = if (playbackState == STATE_ENDED) Icons.Rounded.Replay else if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            modifier = Modifier
                                .size(36.dp)
                                .align(Alignment.Center),
                            color = iconButtonColor,
                            enabled = !detachedHead && controlsReady,
                            onClick = {
                                playerConnection.togglePlayback()
                                // play/pause is slightly harder haptic
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                        )
                    }

                    Spacer(Modifier.width(8.dp))

                    if (seekIncrement != SeekIncrement.OFF) {
                        Box(modifier = Modifier.weight(1f)) {
                            ResizableIconButton(
                                icon = Icons.Rounded.FastForward,
                                modifier = Modifier
                                    .size(32.dp)
                                    .align(Alignment.Center),
                                onClick = {
                                    playerConnection.player.seekTo(playerConnection.player.currentPosition + seekIncrement.millisec)
                                }
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        ResizableIconButton(
                            icon = Icons.Rounded.SkipNext,
                            modifier = Modifier
                                .size(32.dp)
                                .align(Alignment.Center),
                            color = iconButtonColor,
                            enabled = !detachedHead && canSkipNext,
                            onClick = {
                                playerConnection.skipNext()
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        ResizableIconButton(
                            icon = when (repeatMode) {
                                REPEAT_MODE_OFF -> R.drawable.repeat_off
                                REPEAT_MODE_ALL -> R.drawable.repeat_on
                                REPEAT_MODE_ONE -> R.drawable.repeat_one
                                else -> throw IllegalStateException()
                            },
                            modifier = Modifier
                                .size(32.dp)
                                .padding(4.dp)
                                .align(Alignment.Center),
                            color = iconButtonColor,
                            enabled = !detachedHead,
                            onClick = {
                                playerConnection.player.toggleRepeatMode()
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }


// finally render ui
    if (landscape) {
        Row {
            // song header & song list
            Column(
                modifier = Modifier.fillMaxWidth(0.5f)
            ) {
                songHeader(Modifier.windowInsetsPadding(insetsSTE))
                songList(insetsS.asPaddingValues())
            }

            Spacer(Modifier.width(8.dp))

            // multiqueue list & navbar
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxHeight()
            ) {
                Column(
                    modifier = (if (queueState != null) Modifier.nestedScroll(queueState.preUpPostDownNestedScrollConnection) else Modifier)
                        .fillMaxWidth()
                        .weight(1f, false)
                ) {
                    if (isSearching) {
                        Spacer(Modifier.windowInsetsPadding(insetsT))
                        searchBar()
                        if (inSelectMode) {
                            Row(content = queueSelectionHeader)
                        }
                    } else {
                        queueHeader(Modifier.windowInsetsPadding(insetsSTE))
                        queueList(insetsE.asPaddingValues())
                    }
                }

                // nav bar
                if (!isSearching) {
                    bottomNav()
                }
            }
        }
    } else {
        if (PLAYER_DEBUG) Log.v("QueueContent", "QC-2.1")
        // queue contents
        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxSize()
        ) {
            if (PLAYER_DEBUG) Log.v("QueueContent", "QC-2.2")
            Column(
                modifier = Modifier.weight(1f, false)
            ) {
                if (PLAYER_DEBUG) Log.v("QueueContent", "QC-2.3")
                // multiqueue list
                AnimatedVisibility(
                    visible = isSearching,
                    modifier = Modifier
                        .windowInsetsPadding(insetsT)
                ) {
                    if (PLAYER_DEBUG) Log.v("QueueContent", "QC-2.4a")
                    Spacer(Modifier.windowInsetsPadding(insetsT))
                    searchBar()
                    if (inSelectMode) {
                        Row(content = queueSelectionHeader)
                    }
                }

                AnimatedVisibility(mqExpand && !isSearching) {
                    if (PLAYER_DEBUG) Log.v("QueueContent", "QC-2.4b")
                    // why cant i just put everything in one column???
                    Column {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight(0.4f)
                        ) {
                            queueHeader(Modifier.windowInsetsPadding(insetsSTE))
                            queueList(insetsSE.asPaddingValues())
                        }
                        Spacer(Modifier.height(12.dp))
                        songHeader(Modifier.windowInsetsPadding(insetsSE)) // song header
                    }
                }

                val songListInsets = if (mqExpand) {
                    insetsSE
                } else {
                    insetsSTE
                }
                songList(songListInsets.asPaddingValues()) // song list
            }

            // nav bar
            if (!isSearching) {
                bottomNav()
            }
        }
    }
}
