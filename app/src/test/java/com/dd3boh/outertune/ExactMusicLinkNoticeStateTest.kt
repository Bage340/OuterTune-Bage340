package com.dd3boh.outertune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ExactMusicLinkNoticeStateTest {
    @Test
    fun eachTypedResultStaysVisibleUntilExplicitDismissal() {
        val state = ExactMusicLinkNoticeState()
        for (cause in ExactMusicLinkNotice.entries) {
            val callback = state.begin()
            assertNull(state.visible)
            callback(cause)
            assertEquals(cause, state.visible)
            assertEquals(cause.name, state.savedCategory())
            assertEquals(cause, state.visible)
            state.dismiss()
            assertNull(state.visible)
            assertNull(state.savedCategory())
        }
    }

    @Test
    fun aNewRequestClearsVisibleFailureAndRejectsLateOlderResults() {
        val state = ExactMusicLinkNoticeState()
        val previous = state.begin()
        previous(ExactMusicLinkNotice.CATALOG_UNAVAILABLE)
        val current = state.begin()
        assertNull(state.visible)
        previous(ExactMusicLinkNotice.TIMEOUT)
        assertNull(state.visible)
        current(ExactMusicLinkNotice.INCOMPLETE)
        assertEquals(ExactMusicLinkNotice.INCOMPLETE, state.visible)
        previous(ExactMusicLinkNotice.INVALID)
        assertEquals(ExactMusicLinkNotice.INCOMPLETE, state.visible)
    }

    @Test
    fun explicitDismissalRejectsCallbacksFromThatRequest() {
        val state = ExactMusicLinkNoticeState()
        val callback = state.begin()
        callback(ExactMusicLinkNotice.CONNECTION)
        state.dismiss()
        callback(ExactMusicLinkNotice.NOT_FOUND)
        assertNull(state.visible)
    }

    @Test
    fun unknownRequestFailureAndTypedCatalogOutcomeHaveDifferentPreviewMessages() {
        assertNotEquals(ExactMusicLinkNotice.REQUEST_FAILED.message, ExactMusicLinkNotice.INCOMPLETE.message)
        assertNotEquals(ExactMusicLinkNotice.REQUEST_FAILED.message, ExactMusicLinkNotice.CATALOG_UNAVAILABLE.message)
        assertNotEquals(ExactMusicLinkNotice.CONNECTION.message, ExactMusicLinkNotice.TIMEOUT.message)
        assertEquals(ExactMusicLinkNotice.INCOMPLETE.stableMessage, ExactMusicLinkNotice.REQUEST_FAILED.stableMessage)
    }

    @Test
    fun restorationPreservesOnlyKnownCategoryAndNoRequest() {
        for (cause in ExactMusicLinkNotice.entries) {
            val state = ExactMusicLinkNoticeState()
            state.begin()(cause)
            val restored = ExactMusicLinkNoticeState.restore(state.savedCategory())
            assertEquals(cause, restored.visible)
            restored.dismiss()
            assertNull(restored.visible)
        }
        assertNull(ExactMusicLinkNoticeState.restore(null).visible)
        assertNull(ExactMusicLinkNoticeState.restore("not-a-category").visible)
    }
}
