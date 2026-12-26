package com.dd3boh.outertune.lyrics

import android.app.Application
import org.akanework.gramophone.logic.utils.LrcUtils
import org.akanework.gramophone.logic.utils.SemanticLyrics
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocalDocumentSourceConsistencyTest {
    @get:Rule val folder = TemporaryFolder()
    private val opts = LrcUtils.LrcParserOptions(false, true, null)
    private val ownSrt = "1\n00:00:01,000 --> 00:00:02,000\nOwn SRT display control\n\n2\n00:00:03,000 --> 00:00:04,000\nOwn SRT second control\n"
    private val ownLrc = "[00:00.00]Own LRC editor decoy\n[00:05.00]Own LRC later control"

    @Test fun rawEditorInputMustBeTheSameUsableSidecarThatThePlayerRenders() {
        val audio = folder.newFile("owned-none.wav")
        val lrc = File(audio.parentFile, "owned-none.lrc").apply { writeText(ownLrc) }
        val srt = File(audio.parentFile, "owned-none.srt").apply { writeText(ownSrt) }
        val visible = LrcUtils.loadAndParseLyricsFile(audio, null, opts) as SemanticLyrics.SyncedLyrics
        assertTrue("Actual higher-priority SRT source", visible.text.any { it.text == "Own SRT display control" })
        assertEquals("Editor must copy exactly the displayed SRT, not the other LRC file", ownSrt, LrcUtils.loadLyricsFile(audio))
        assertEquals(ownLrc, lrc.readText()); assertEquals(ownSrt, srt.readText())
    }
    @Test fun chosenRawAndParsedDocumentRemainOneFormatAndFallbackNeverChoosesInvalidRaw() {
        val audio=folder.newFile("second-none.wav")
        File(audio.parentFile,"second-none.ttml").writeText("<invalid/>")
        val srt=File(audio.parentFile,"second-none.srt").apply { writeText(ownSrt) }
        val lrc=File(audio.parentFile,"second-none.lrc").apply { writeText(ownLrc) }
        val doc=requireNotNull(LrcUtils.loadLocalLyricsDocument(audio,null,opts))
        assertEquals(LrcUtils.LyricFormat.SRT,doc.format);assertEquals(ownSrt,doc.raw)
        assertTrue((doc.parsed as SemanticLyrics.SyncedLyrics).text.any { it.text=="Own SRT display control" })
        srt.writeText("  ")
        val fallback=requireNotNull(LrcUtils.loadLocalLyricsDocument(audio,null,opts))
        assertEquals(LrcUtils.LyricFormat.LRC,fallback.format);assertEquals(ownLrc,fallback.raw)
        assertEquals(ownLrc,lrc.readText());assertEquals("<invalid/>",File(audio.parentFile,"second-none.ttml").readText())
    }

}
