package com.dd3boh.outertune.ui.screens.artist

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistTitleChromeTest {
    @Test
    fun expandedHeroSuppliesTheOnlyReadableTitle() {
        assertTrue(artistHeaderOwnsTitle(686f, 355f, 312f, atListStart = true))
        assertTrue(artistHeaderOwnsTitle(550f, 312f, 312f, atListStart = false))
    }

    @Test
    fun visibleFirstItemSliverCannotHideTheToolbarName() {
        // Native API 33: position 0, scroll 673, whole header 686, so only 13 pixels remain.
        assertFalse(artistHeaderOwnsTitle(13f, 355f, 312f, atListStart = false))
    }

    @Test
    fun visibleButOccludedHeadlineDoesNotOwnTheTitle() {
        assertFalse(artistHeaderOwnsTitle(430f, 280f, 312f, atListStart = false))
        assertFalse(artistHeaderOwnsTitle(null, 355f, 312f, atListStart = false))
    }

    @Test
    fun unmeasuredAtTopIsTransparentButUnknownScrolledHeaderNeverHidesName() {
        assertTrue(artistHeaderOwnsTitle(null, Float.NaN, 312f, atListStart = true))
        assertFalse(artistHeaderOwnsTitle(430f, Float.NaN, 312f, atListStart = false))
    }
}
