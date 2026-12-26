package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ExistingPlaybackRetryScopeTest {
    private val error = PlaybackException("synthetic-private-error-marker", IllegalStateException("synthetic-private-cause"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)

    @Test fun displayedAndCopiedDetailsUseOnlyVersionAndNumericCode() {
        val report = safeExistingPlaybackDetails(error, "0.11.1", 93)
        assertTrue(report.contains("93"))
        assertTrue(report.contains(error.errorCode.toString()))
        assertFalse(report.contains("synthetic-private"))
        assertFalse(report.contains("IllegalStateException"))
    }

    @Test fun renderedRetryCannotClaimOtherOccurrenceBoardGenerationOrIntent() {
        val board = Any()
        val window = PlaybackSeekWindow(1L,"A",0,Any())
        val owner = ExistingPlaybackRetryOwner(error, 7L, board, 4L, window, false)
        assertTrue(owner.permits(error,7L,board,4L,window,false))
        assertFalse(owner.permits(error,8L,board,4L,window,false))
        assertFalse(owner.permits(error,7L,board,5L,window,false))
        assertFalse(owner.permits(error,7L,Any(),4L,window,false))
        assertFalse(owner.permits(error,7L,board,4L,window.copy(generation=2L,index=2),false))
        assertFalse(owner.permits(error,7L,board,4L,window,true))
        assertFalse(owner.permits(null,7L,board,4L,window,false))
        assertFalse(owner.permits(PlaybackException("other",null,error.errorCode),7L,board,4L,window,false))
    }
}
