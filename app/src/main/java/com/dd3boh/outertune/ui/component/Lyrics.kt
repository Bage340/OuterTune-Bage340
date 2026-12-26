/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.component

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.LyricClickable
import com.dd3boh.outertune.constants.LyricFontSizeKey
import com.dd3boh.outertune.constants.LyricKaraokeEnable
import com.dd3boh.outertune.constants.LyricUpdateSpeed
import com.dd3boh.outertune.constants.LyricsPosition
import com.dd3boh.outertune.constants.LyricsTextPositionKey
import com.dd3boh.outertune.constants.ShowLyricsKey
import com.dd3boh.outertune.constants.Speed
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.uninitializedLyric
import com.dd3boh.outertune.lyrics.LyricsFetchStatus
import com.dd3boh.outertune.lyrics.lyricClockPosition
import com.dd3boh.outertune.lyrics.lyricTapPlaybackPosition
import com.dd3boh.outertune.viewmodels.LyricsMenuViewModel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.dd3boh.outertune.extensions.isPowerSaver
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.component.shimmer.ShimmerHost
import com.dd3boh.outertune.ui.component.shimmer.TextPlaceholder
import com.dd3boh.outertune.ui.menu.LyricsMenu
import com.dd3boh.outertune.ui.player.KeepScreenOnRequest
import com.dd3boh.outertune.ui.player.KeepScreenOnRequestEffect
import com.dd3boh.outertune.ui.utils.fadingEdge
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.akanework.gramophone.logic.utils.SemanticLyrics
import org.akanework.gramophone.logic.utils.SemanticLyrics.LyricLine
import kotlin.time.Duration.Companion.seconds

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun Lyrics(
    sliderPositionProvider: () -> Long?,
    modifier: Modifier = Modifier,
    keepScreenOn: Boolean = true,
    positionUpdatesEnabled: Boolean = true,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current
    val density = LocalDensity.current
    val (showLyrics, onShowLyricsChange) = rememberPreference(ShowLyricsKey, false)

    KeepScreenOnRequestEffect(
        request = KeepScreenOnRequest.LYRICS,
        active = keepScreenOn,
    )
    val landscapeOffset = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val lyricsTextPosition by rememberEnumPreference(LyricsTextPositionKey, LyricsPosition.CENTER)
    val lyricsFontSize by rememberPreference(LyricFontSizeKey, 20)

    val lyricsClickable by rememberPreference(LyricClickable, true)
    val lyricsFancy by rememberPreference(LyricKaraokeEnable, false)
    val lyricsUpdateSpeed by rememberEnumPreference(LyricUpdateSpeed, Speed.MEDIUM)

    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val playerSeekEvent by playerConnection.seekEvents.collectAsState()
    val renderedWindow = playerSeekEvent.window
    val latestSliderPosition by rememberUpdatedState(sliderPositionProvider)

    // The Room-backed current display owns the visible text; editors never publish speculative text.
    val displayState by playerConnection.currentLyricsDisplay.collectAsState()
    val trackPreference by playerConnection.currentLyricsTrackPreference.collectAsState()
    val exactTrackPreference = trackPreference?.takeIf { it.mediaId == mediaMetadata?.id }
    val lyricOffsetMs = exactTrackPreference?.tuning?.offsetMs ?: 0
    val playerLyrics = displayState.lyrics.takeIf { displayState.mediaId == mediaMetadata?.id }
    val fetchStatus = if (displayState.mediaId == mediaMetadata?.id) displayState.status else LyricsFetchStatus.IDLE
    val refreshingLyrics = displayState.mediaId == mediaMetadata?.id && displayState.refreshing
    val refreshFailed = displayState.mediaId == mediaMetadata?.id && displayState.refreshFailed
    val lyricsMenuViewModel: LyricsMenuViewModel = hiltViewModel()
    val lyricsModel = playerLyrics

    val syncedText = (lyricsModel as? SemanticLyrics.SyncedLyrics)?.text
    val isSynced = syncedText != null
    val lines = remember(lyricsModel) {
        // The visible list, its selected line, and the delayed scroll must refer to
        // the same document snapshot, including when a paused track's text is edited.
        syncedText ?: lyricsModel?.let { model ->
            listOf(
                LyricLine(
                    model.unsyncedText.joinToString(separator = "\n") { it.first }, 0uL, 0uL,
                    null, null, false
                )
            )
        }.orEmpty()
    }
    val lyricRefreshRate = if (lyricsFancy &&
        (lyricsModel as? SemanticLyrics.SyncedLyrics)?.text?.fastAny { it.words != null } == true
    ) lyricsUpdateSpeed.toLrcRefreshMillis() else Speed.SLOW.toLrcRefreshMillis()

    val textColor = MaterialTheme.colorScheme.secondary
    val prevTextColor = MaterialTheme.colorScheme.primary

    val observedMediaId = mediaMetadata?.id
    val viewportWindow = renderedWindow?.takeIf { it.mediaId == observedMediaId }
    var currentLineIndex by remember(playerConnection, viewportWindow, observedMediaId, lyricsModel) {
        mutableIntStateOf(-1)
    }
    // The highlighted row may lag during a player seek, but not across different lyrics.
    var deferredCurrentLineIndex by remember(playerConnection, viewportWindow, observedMediaId, lyricsModel) {
        mutableIntStateOf(-1)
    }

    // Reading is an interaction with one displayed document in one playback occurrence.
    var lastPreviewTime by remember(playerConnection, viewportWindow, observedMediaId, lyricsModel) {
        mutableLongStateOf(0L)
    }
    var thumbDragging by remember(playerConnection, viewportWindow, observedMediaId, lyricsModel) {
        mutableStateOf(false)
    }
    fun holdManualViewport() {
        lastPreviewTime = SystemClock.elapsedRealtime().coerceAtLeast(1L)
    }

    var isSeeking by remember(playerConnection, viewportWindow, observedMediaId, lyricsModel) {
        mutableStateOf(false)
    }
    var currentPos by remember(playerConnection, viewportWindow, observedMediaId, lyricsModel) { mutableLongStateOf(0L) }

    LaunchedEffect(playerConnection, viewportWindow, observedMediaId, lyricsModel, lyricOffsetMs, lyricRefreshRate, positionUpdatesEnabled) {
        if (!positionUpdatesEnabled || observedMediaId == null || syncedText.isNullOrEmpty()) return@LaunchedEffect

        fun updateActiveLine(): Boolean {
            val positionSnapshot = playerConnection.currentSeekSnapshot()
            val preview = latestSliderPosition()
            val position = positionSnapshot.lyricsPosition(observedMediaId, preview)
            if (position == null) {
                isSeeking = false
                currentLineIndex = -1
                currentPos = 0
                return false
            }
            isSeeking = preview != null
            val lyricPosition = lyricClockPosition(position, lyricOffsetMs)
            currentLineIndex = findCurrentLineIndex(syncedText, lyricPosition)
            currentPos = lyricPosition
            return positionSnapshot.playing
        }

        launch {
            // Preview is an ephemeral gesture, including when playback is paused.
            snapshotFlow { latestSliderPosition() }.collect { updateActiveLine() }
        }
        // Item switches and actual Media3 seeks update the visible document even while paused.
        playerConnection.seekEvents.collectLatest {
            if (!updateActiveLine()) return@collectLatest
            while (isActive) {
                delay(lyricRefreshRate)
                if (!updateActiveLine()) break
            }
        }
    }

    LaunchedEffect(isSeeking, lastPreviewTime, thumbDragging) {
        if (thumbDragging) return@LaunchedEffect
        if (isSeeking) {
            lastPreviewTime = 0L
        } else if (lastPreviewTime != 0L) {
            delay(LyricsPreviewTime)
            lastPreviewTime = 0L
        }
    }

    val lazyListState = key(playerConnection, viewportWindow, observedMediaId, lyricsModel) { rememberLazyListState() }

    LaunchedEffect(lazyListState, currentLineIndex, lastPreviewTime, thumbDragging, isSeeking, landscapeOffset, density) {
        if (!isSynced) return@LaunchedEffect
        val index = currentLineIndex
        val extraLines = lyricsScrollLineBreaks(lines, index)
        if (extraLines == null) {
            deferredCurrentLineIndex = -1
            return@LaunchedEffect
        }
        deferredCurrentLineIndex = index
        val follow = lyricsFollowMode(thumbDragging, lastPreviewTime, isSeeking)
        if (follow == LyricsFollowMode.HOLD) return@LaunchedEffect
        val offset = with(density) {
            // Landscape sits higher by default.
            val perLine = if (landscapeOffset) 16.dp else 20.dp
            36.dp.toPx().toInt() + perLine.toPx().toInt() * extraLines
        }
        if (follow == LyricsFollowMode.SNAP) lazyListState.scrollToItem(index, offset)
        else lazyListState.animateScrollToItem(index, offset)
    }

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = 12.dp)
    ) {
        LazyColumn(
            state = lazyListState,
            contentPadding = WindowInsets.systemBars
                .only(WindowInsetsSides.Top)
                .add(WindowInsets(top = maxHeight / 2, bottom = maxHeight / 2))
                .asPaddingValues(),
            modifier = Modifier
                .fadingEdge(vertical = 64.dp)
                .nestedScroll(remember(lazyListState) {
                    object : NestedScrollConnection {
                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource
                        ): Offset {
                            if (source == NestedScrollSource.UserInput && (consumed.y != 0f || available.y != 0f)) {
                                holdManualViewport()
                            }
                            return super.onPostScroll(consumed, available, source)
                        }

                        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                            if (consumed.y != 0f || available.y != 0f) holdManualViewport()
                            return super.onPostFling(consumed, available)
                        }
                    }
                })
        ) {
            val displayedCurrentLineIndex = if (isSeeking) deferredCurrentLineIndex else currentLineIndex

            if ((lyricsModel == null || lyricsModel == uninitializedLyric) && fetchStatus == LyricsFetchStatus.LOADING) {
                item {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(12.dp).semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    ) {
                        CircularProgressIndicator(color = textColor)
                        Text(
                            text = stringResource(R.string.lyrics_loading_now),
                            color = textColor,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    ShimmerHost {
                        repeat(10) {
                            Box(
                                contentAlignment = when (lyricsTextPosition) {
                                    LyricsPosition.LEFT -> Alignment.CenterStart
                                    LyricsPosition.CENTER -> Alignment.Center
                                    LyricsPosition.RIGHT -> Alignment.CenterEnd
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 4.dp)
                            ) {
                                TextPlaceholder()
                            }
                        }
                    }
                }
            } else if (lyricsModel != null && lyricsModel != uninitializedLyric) {
                val maxW = maxWidth - 48.dp
                itemsIndexed(
                    items = lines
                ) { index, item ->
                    var lyricFontSizeAdjusted = lyricsFontSize
                    if (item.speaker?.isBackground == true) {
                        lyricFontSizeAdjusted = (lyricFontSizeAdjusted * 0.75).toInt()
                    }
                    if (item.isTranslated) {
                        lyricFontSizeAdjusted = (lyricFontSizeAdjusted * 0.75).toInt()
                    }

                    Column(
                        horizontalAlignment = when (lyricsTextPosition) {
                            LyricsPosition.LEFT -> Alignment.Start
                            LyricsPosition.CENTER -> Alignment.CenterHorizontally
                            LyricsPosition.RIGHT -> Alignment.End
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 24.dp,
                                top = if (item.isTranslated) 0.dp else 8.dp,
                                end = 24.dp,
                                bottom = if (item.isTranslated) 16.dp else 8.dp,
                            )
                            // we allow clicking on blank lyrics, ignore item.isClickable
                            .clickable(enabled = isSynced && lyricsClickable && positionUpdatesEnabled) {
                                val owner = renderedWindow ?: return@clickable
                                val target = lyricTapPlaybackPosition(item.start, lyricOffsetMs) ?: return@clickable
                                if (owner.mediaId != observedMediaId || !playerConnection.seekFromUi(owner, target)) {
                                    return@clickable
                                }
                                lastPreviewTime = 0L
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                    ) {
                        if (currentPos >= 0L && currentPos.toULong() in item.start..item.end + 100.toULong() && lyricsFancy
                            && item.words != null && !context.isPowerSaver()
                        ) { // word by word
                            // now do eye bleach to make lyric line babies
                            val style = LocalTextStyle.current.copy(
                                fontSize = lyricsFontSize.sp,
                                color = textColor,
                                fontWeight = FontWeight.Bold
                            )
                            val rawSplitLines = splitTextToLines(item.text, style, maxW)
                            val lyricLines = ArrayList<LyricLine>()
                            if (rawSplitLines.size > 1) {
                                var from = 0
                                for (i in rawSplitLines) {
                                    val to = from + i.split(' ').size
                                    val words = item.words.subList(from, to.coerceIn(from, item.words.size))
                                    lyricLines.add(
                                        item.copy(
                                            text = i,
                                            start = words.first().timeRange.start,
                                            end = words.last().timeRange.endInclusive,
                                            words = words
                                        )
                                    )
                                    from = to
                                }
                            } else {
                                lyricLines.add(item)
                            }


                            lyricLines.forEach {
                                HorizontalReveal(
                                    progress = calculateLineProgress(it, currentPos),
                                    modifier = Modifier
                                ) {
                                    Text(
                                        text = it.text,
                                        fontSize = lyricFontSizeAdjusted.sp,
                                        color = textColor,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }


                        } else { // regular
                            val isConsumed = currentPos >= 0L && currentPos.toULong() > (item.end + 100.toULong())
                            val isHighlighted =
                                ((index == displayedCurrentLineIndex || (index == displayedCurrentLineIndex + 1 && item.isTranslated)))
                            Text(
                                text = item.text,
                                fontSize = lyricFontSizeAdjusted.sp,
                                color = if (isConsumed && !isHighlighted) prevTextColor else textColor,
                                textAlign = when (lyricsTextPosition) {
                                    LyricsPosition.LEFT -> TextAlign.Left
                                    LyricsPosition.CENTER -> TextAlign.Center
                                    LyricsPosition.RIGHT -> TextAlign.Right
                                },
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.alpha(
                                    if (!isSynced || isHighlighted) {
                                        1f
                                    } else if (isConsumed) {
                                        0.6f
                                    } else {
                                        0.5f
                                    }
                                )
                            )
                        }
                    }
                }
            }
        }

        if (lyricsModel != null && lyricsModel != uninitializedLyric && lines.isNotEmpty()) {
            key(lazyListState) {
                LyricsScrollBar(
                    state = lazyListState,
                    itemCount = lines.size,
                    onDragChanged = { active ->
                        thumbDragging = active
                        holdManualViewport()
                    },
                    onManualMove = ::holdManualViewport,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 12.dp, bottom = 72.dp),
                )
            }
        }

        if (refreshingLyrics || refreshFailed) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                },
            ) {
                if (refreshingLyrics) {
                    LinearProgressIndicator(color = textColor)
                    Text(
                        text = stringResource(R.string.lyrics_refreshing_now),
                        color = textColor,
                        style = MaterialTheme.typography.labelMedium,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.lyrics_load_failed),
                        color = textColor,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    TextButton(onClick = { mediaMetadata?.let(lyricsMenuViewModel::refetchLyrics) }) {
                        Text(stringResource(R.string.retry), color = textColor)
                    }
                }
            }
        }

        if ((lyricsModel == null || lyricsModel == uninitializedLyric) && fetchStatus == LyricsFetchStatus.FAILED) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.lyrics_load_failed),
                    fontSize = lyricsFontSize.sp,
                    color = textColor,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = { mediaMetadata?.let(lyricsMenuViewModel::refetchLyrics) }) {
                    Text(stringResource(R.string.retry), color = textColor)
                }
            }
        } else if ((lyricsModel == null || lyricsModel == uninitializedLyric) &&
            fetchStatus == LyricsFetchStatus.PROVIDERS_DISABLED
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(12.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                },
            ) {
                Text(stringResource(R.string.grp_lyrics_source), color = textColor)
                Text(stringResource(R.string.off), color = textColor, style = MaterialTheme.typography.labelMedium)
            }
        } else if (fetchStatus != LyricsFetchStatus.LOADING && (lyricsModel == uninitializedLyric ||
                (lyricsModel == null && fetchStatus == LyricsFetchStatus.NOT_FOUND))) {
            Text(
                text = stringResource(R.string.lyrics_not_found),
                fontSize = lyricsFontSize.sp,
                color = textColor,
                textAlign = when (lyricsTextPosition) {
                    LyricsPosition.LEFT -> TextAlign.Left
                    LyricsPosition.CENTER -> TextAlign.Center
                    LyricsPosition.RIGHT -> TextAlign.Right
                },
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
            )
        }

        mediaMetadata?.let { mediaMetadata ->
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp)
            ) {
                IconButton(
                    onClick = { onShowLyricsChange(false) }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = textColor
                    )
                }
                IconButton(
                    onClick = {
                        // Capture one opened document and exact playback occurrence. A late dialog
                        // cannot reinterpret a new track or a sidecar as a different saved row.
                        val openedMedia = mediaMetadata
                        val openedDisplay = displayState
                        val openedTrackPreference = exactTrackPreference
                        val openedOccurrence = playerConnection.currentSeekSnapshot().window
                        menuState.show {
                            LyricsMenu(
                                viewModel = lyricsMenuViewModel,
                                mediaMetadata = openedMedia,
                                openedDisplay = openedDisplay,
                                openedTrackPreference = openedTrackPreference,
                                stillCurrent = { playerConnection.ownsLyricsDocument(openedMedia.id, openedOccurrence) },
                                onDismiss = menuState::dismiss,
                            )
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.lyrics_menu_actions),
                        tint = textColor
                    )
                }
            }
        }
    }
}

@Composable
fun HorizontalReveal(
    progress: Float,
    modifier: Modifier = Modifier,
    backgroundAlpha: Float = 0.5f,
    rtl: Boolean = false,
    content: @Composable () -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 100, easing = LinearEasing)
    )

    Box(modifier = modifier.padding(start = 1.dp)) {
        Box(modifier = Modifier.alpha(backgroundAlpha)) {
            content()
        }

        Box(
            modifier = Modifier
                .graphicsLayer {
                    clip = true
                    shape = RectangleShape
                }
                .drawWithContent {
                    val clipWidth = size.width * animatedProgress
                    val left = if (!rtl) 0f else size.width - clipWidth
                    val right = if (!rtl) clipWidth else size.width
                    clipRect(left, 0f, right, size.height) {
                        this@drawWithContent.drawContent()
                    }
                }
        ) {
            content()
        }
    }
}

@Composable
fun splitTextToLines(
    text: String,
    style: TextStyle,
    maxWidth: Dp
): List<String> {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    val words = text.split(" ")
    val lines = mutableListOf<String>()
    var currentLine = ""

    for (word in words) {
        val tentativeLine = if (currentLine.isEmpty()) word else "$currentLine $word"
        val tentativeWidth = with(density) {
            textMeasurer.measure(
                tentativeLine, style,
            ).size.width.toDp()
        }

        if (tentativeWidth < maxWidth) {
            currentLine = tentativeLine
        } else {
            lines.add(currentLine)
            currentLine = word
        }
    }

    if (currentLine.isNotEmpty()) {
        lines.add(currentLine)
    }

    return lines
}

/**
 * Get current position in lyric line list
 */
fun findCurrentLineIndex(lines: List<LyricLine>, position: Long): Int {
    if (lines.isEmpty() || position < 0L) return -1
    for (index in lines.indices) {
        if (lines[index].start > position.toULong()) {
            return if (index > 0 && lines[index - 1].isTranslated) index - 2 else index - 1
        }
    }
    return if (lines[lines.lastIndex].isTranslated) lines.lastIndex - 1 else lines.lastIndex
}

/** A delayed scroll may no longer refer to an existing row of the visible document. */
internal fun lyricsScrollLineBreaks(lines: List<LyricLine>, index: Int): Int? =
    lines.getOrNull(index)?.text?.count { it == '\n' }

/**
 * Get current position in lyric line. Used for word by word lyrics
 */
fun calculateLineProgress(line: LyricLine, currentPositionMs: Long): Float {
    val words = line.words
    val startMs = line.start.toLong()
    val endMs = line.end.toLong()

    // by line if no words are available
    if (words.isNullOrEmpty()) {
        return when {
            currentPositionMs < startMs -> 0f
            currentPositionMs > endMs -> 1f // add buffer so lyric line animation completes
            else -> (currentPositionMs - startMs).toFloat() / (endMs - startMs).toFloat()
        }
    }

    // progress based on words
    val currentMs = currentPositionMs.toULong()
    var completedWords = 0
    var partialProgress = 0f

    return when {
        currentPositionMs < startMs -> 0f
        currentPositionMs > endMs -> 1f // add buffer so lyric line animation completes
        else -> {
            for (i in words.indices) {
                val word = words[i]
                val start = word.timeRange.first
                val end = word.timeRange.last

                if (currentMs < start) {
                    break // we're before this word
                } else if (currentMs in word.timeRange) {
                    val wordDuration = (end - start).coerceAtLeast(1u).toFloat()
                    partialProgress = (currentMs - start).toFloat() / wordDuration
                    completedWords = i
                    break
                } else {
                    completedWords++
                }
            }

            val totalWords = words.size.toFloat()
            var progress = (completedWords + partialProgress) / totalWords
            progress.coerceIn(0f, 1f)
        }
    }
}

const val animateScrollDuration = 300L
val LyricsPreviewTime = 7.seconds
