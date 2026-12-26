package com.dd3boh.outertune.ui.player

import androidx.compose.ui.unit.Constraints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerNoticeLayoutTest {
    @Test
    fun onlyARealWidePhoneLandscapePlayerCanMoveTheRootHost() {
        assertTrue(usesPhoneLandscapePlayer(landscape = true, tabletMode = false, wideEnough = true))
        assertFalse(usesPhoneLandscapePlayer(landscape = false, tabletMode = false, wideEnough = true))
        assertFalse(usesPhoneLandscapePlayer(landscape = true, tabletMode = true, wideEnough = true))
        assertFalse(usesPhoneLandscapePlayer(landscape = true, tabletMode = false, wideEnough = false))
    }

    @Test
    fun playerHostUsesBodyPresenceRatherThanFinalAnimationAnchor() {
        assertTrue(useExpandedPlayerNotice(landscapePlayer = true, hasSheetPlayer = true, playerBodyShown = true))
        assertFalse(useExpandedPlayerNotice(landscapePlayer = true, hasSheetPlayer = false, playerBodyShown = true))
        assertFalse(useExpandedPlayerNotice(landscapePlayer = true, hasSheetPlayer = true, playerBodyShown = false))
        assertFalse(useExpandedPlayerNotice(landscapePlayer = false, hasSheetPlayer = true, playerBodyShown = true))
    }

    @Test
    fun onlyTheQueueWithAComposedBodyOwnsTheNotice() {
        assertEquals(ExpandedNoticeOutlet.MEDIA, expandedNoticeOutlet(queueSheetEnabled = true, queueBodyShown = false))
        assertEquals(ExpandedNoticeOutlet.QUEUE, expandedNoticeOutlet(queueSheetEnabled = true, queueBodyShown = true))
        assertEquals(ExpandedNoticeOutlet.MEDIA, expandedNoticeOutlet(queueSheetEnabled = false, queueBodyShown = true))
    }

    @Test
    fun emptyNoticeKeepsOriginalMediaConstraints() {
        val window = Constraints(minWidth = 250, maxWidth = 250, minHeight = 80, maxHeight = 500)
        assertEquals(window, reserveNoticeHeight(window, 0))
    }

    @Test
    fun actualWrappedNoticeHeightIsReservedInsteadOfOverlayingMediaOrQueue() {
        val window = Constraints(minWidth = 250, maxWidth = 250, minHeight = 80, maxHeight = 500)
        assertEquals(Constraints(250, 250, 12, 432), reserveNoticeHeight(window, 68))
        assertEquals(Constraints(250, 250, 0, 352), reserveNoticeHeight(window, 148))
    }

    @Test
    fun veryShortOrUnboundedPanesCannotGainNegativeHeight() {
        assertEquals(Constraints(180, 180, 0, 0), reserveNoticeHeight(Constraints(180, 180, 58, 60), 96))
        assertEquals(Constraints(180, 180, 20, Constraints.Infinity),
            reserveNoticeHeight(Constraints(180, 180, 50, Constraints.Infinity), 30))
    }
}
