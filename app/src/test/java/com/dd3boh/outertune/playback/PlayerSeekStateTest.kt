package com.dd3boh.outertune.playback

import com.dd3boh.outertune.ui.player.PlayerScrubUi
import org.junit.Assert.*
import org.junit.Test

class PlayerSeekStateTest {
    private val first = PlaybackSeekWindow(1, "same", 0, "A")
    private val next = PlaybackSeekWindow(2, "same", 1, "B")
    private fun frame(window: PlaybackSeekWindow? = first, at: Long = 500, duration: Long = 12_000,
        playing: Boolean = false, seekable: Boolean = true) = PlaybackSeekSnapshot(window, at, duration, playing, seekable)

    @Test fun livePausedPreviewDoesNotOverwriteTheCommittedPosition() {
        val paused = frame()
        val draft = PlaybackSeekDrag.begin(first, paused, 5_000)
        assertEquals(5_000L, draft.preview(first))
        assertEquals(500L, paused.positionMs)
        assertFalse(paused.playing)
        assertEquals(PlaybackSeekRequest(first, 5_000), draft.release(paused))
    }

    @Test fun staleRepeatInTheSameSlotCannotBeRetargetedBySuccessivePointerMotion() {
        val newerRepeat = first.copy(generation = first.generation + 1)
        val stale = PlaybackSeekDrag.begin(first, frame(), 5_000).update(newerRepeat, frame(newerRepeat), 8_000)
        assertNull(stale.preview(newerRepeat))
        assertNull(stale.release(frame(newerRepeat)))
    }

    @Test fun anotherOccurrenceOfTheSameRecordingGetsNoPreviewOrSeekFromTheOldOne() {
        val stale = PlaybackSeekDrag.begin(first, frame(), 7_000)
        assertNull(stale.preview(next))
        assertNull(stale.release(frame(next)))
        assertEquals(PlaybackSeekRequest(next, 2_500), PlaybackSeekDrag.begin(next, frame(next), 2_500).release(frame(next)))
    }

    @Test fun aDelayedBeginningFromAnOldCompositionCannotAttachToTheNewWindow() {
        val rejected = PlaybackSeekDrag.begin(first, frame(next), 7_000)
        assertNull(rejected.preview(next))
        assertNull(rejected.update(next, frame(next), 7_500).release(frame(next)))
    }

    @Test fun retargetedTimelineSameSlotAndIdMustStillRejectTheOldDraft() {
        val replaced = first.copy(timelineUid = "other window")
        val draft = PlaybackSeekDrag.begin(first, frame(), 4000)
        assertNull(draft.release(frame(replaced)))
    }

    @Test fun durationChangesClampOnlyTheLiveCommitAndDoNotAlterPlayState() {
        val draft = PlaybackSeekDrag.begin(first, frame(), 15_000)
        assertEquals(12_000L, draft.preview(first))
        val shorter = frame(duration = 8_000, playing = false)
        assertEquals(PlaybackSeekRequest(first, 8_000), draft.release(shorter))
        assertFalse(shorter.playing)
    }

    @Test fun unknownDurationNonSeekableAndVanishedMediaAreNotRequests() {
        assertNull(PlaybackSeekDrag.begin(first, frame(duration = -1), 8_000).release(frame(duration = -1)))
        val valid = PlaybackSeekDrag.begin(first, frame(), 8_000)
        assertNull(valid.release(frame(seekable = false)))
        assertNull(valid.release(frame(window = null)))
    }

    @Test fun rapidDuplicateFinishConsumesTheActualUiGestureOnlyOnce() {
        val owner = PlayerScrubUi()
        owner.move(first, frame(), 5_884)
        assertEquals(5_884L, owner.preview(first))
        assertEquals(PlaybackSeekRequest(first, 5_884), owner.release(frame()))
        assertNull(owner.release(frame()))
        assertNull(owner.preview(first))
        owner.move(first, frame(), 7_000)
        owner.clear()
        assertNull(owner.release(frame()))
    }

    @Test fun consumingTwoPauseEventsPrefersTheConfirmedCurrentPositionWhenPreviewEnds() {
        val before = frame(at = 305)
        val after = frame(at = 5_884)
        assertEquals(305L, before.lyricsPosition("same", null))
        assertEquals(5_884L, before.lyricsPosition("same", 5_884))
        assertEquals(5_884L, after.lyricsPosition("same", null))
        assertFalse(before.playing)
        assertFalse(after.playing)
        assertNull(after.lyricsPosition("a previous or not-yet-loaded document", 5_884))
        assertNull(frame(window = null).lyricsPosition("same", null))
    }

    @Test
    fun coldRestoredLocalDurationPaintsARealFractionButCannotSeek() {
        val idle = PlaybackSeekSnapshot(first, 5_884, -1, false, false,
            idleWithoutPlayIntent = true, retainedLocal = RetainedLocalProgress(first, 14_000))
        val readout = idle.progressReadout(idle.positionMs, previewMs = 7_000)
        assertEquals(PlaybackProgressReadout(14_000L, 5_884, 5_884, false), readout)
        assertNull(idle.seekTarget(9_000))
    }

    @Test
    fun sameSongNewOccurrenceCannotBorrowThePreviousDisplayDuration() {
        val another = first.copy(generation = first.generation + 1)
        val idle = PlaybackSeekSnapshot(another, 5_884, -1, false, true,
            idleWithoutPlayIntent = true, retainedLocal = RetainedLocalProgress(first, 14_000))
        assertEquals(PlaybackProgressReadout(null, 5_884, 0, false), idle.progressReadout(5_884, null))
        assertNull(idle.seekTarget(9_000))
    }

    @Test
    fun genuinePlayerDurationOverridesRetainedMetadataAndReceivesRealDrag() {
        val ready = PlaybackSeekSnapshot(first, 6350, 14_205, true, true,
            idleWithoutPlayIntent = false, retainedLocal = RetainedLocalProgress(first, 14_000))
        assertEquals(PlaybackProgressReadout(14_205L, 12_000, 12_000, true), ready.progressReadout(6_350, 12_000))
        assertEquals(12_000L, ready.seekTarget(12_000))
    }

    @Test
    fun fallbackCannotInventDurationDuringPlayIntentOrAfterConflictingMetadata() {
        val idle = PlaybackSeekSnapshot(first, 16_000, -1, false, false,
            idleWithoutPlayIntent = true, retainedLocal = RetainedLocalProgress(first, 14_000))
        assertEquals(PlaybackProgressReadout(null, 16_000, 0, false), idle.progressReadout(16_000, 2_000))
        val playIntent = idle.copy(positionMs = 5_884, idleWithoutPlayIntent = false)
        assertEquals(PlaybackProgressReadout(null, 5_884, 0, false), playIntent.progressReadout(5_884, null))
        val unknownLocal = idle.copy(positionMs = 5884, retainedLocal = null)
        assertEquals(PlaybackProgressReadout(null, 5_884, 0, false), unknownLocal.progressReadout(5_884, null))
    }

}
