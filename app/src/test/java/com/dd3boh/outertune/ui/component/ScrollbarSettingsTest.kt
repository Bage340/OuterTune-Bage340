package com.dd3boh.outertune.ui.component

import my.nanihadesuka.compose.ScrollbarSettings
import my.nanihadesuka.compose.ScrollbarSelectionActionable
import my.nanihadesuka.compose.ScrollbarSelectionMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollbarSettingsTest {
    @Test fun contentWithoutOverflowDoesNotInterceptEdgeButtons() {
        val configured = ScrollbarSettings.Default.copy(enabled = true, hideDelayMillis = 4321)

        assertEquals(configured.copy(enabled = false), scrollbarSettingsForContent(configured, false, false))
    }

    @Test fun forwardOverflowOnlySelectsVisibleScrollbar() {
        val configured = ScrollbarSettings.Default.copy(enabled = true)

        assertEquals(configured.copy(selectionActionable = ScrollbarSelectionActionable.WhenVisible),
            scrollbarSettingsForContent(configured, false, true))
    }

    @Test fun backwardOverflowOnlySelectsVisibleScrollbarAtEndOfContent() {
        val configured = ScrollbarSettings.Default.copy(enabled = true)

        assertEquals(configured.copy(selectionActionable = ScrollbarSelectionActionable.WhenVisible),
            scrollbarSettingsForContent(configured, true, false))
    }

    @Test fun scrollableContentPreservesDisabledSelectionAndOtherSettings() {
        val configured = ScrollbarSettings.Default.copy(enabled = true,
            selectionMode = ScrollbarSelectionMode.Disabled, hideDelayMillis = 4321)

        assertEquals(configured.copy(selectionActionable = ScrollbarSelectionActionable.WhenVisible),
            scrollbarSettingsForContent(configured, true, true))
    }

    @Test fun scrollingContentDoesNotEnableExplicitlyDisabledScrollbar() {
        val configured = ScrollbarSettings.Default.copy(enabled = false)

        assertEquals(configured, scrollbarSettingsForContent(configured, true, true))
    }
}
