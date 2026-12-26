package com.dd3boh.outertune.playback

import android.app.Application
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlaybackPinnedSourceTest {
    private val first = DataSpec.Builder().setUri("owned-witness").setKey("owned-witness").build()

    @Test
    fun firstPhysicalOrOrdinarySelectionCannotChangeOnASeek() {
        val ordinary = Source()
        val bounded = Source()
        var choices = 0
        var shouldPrefer = false
        val selected = pinFirstPlaybackSourceFactory(DataSource.Factory { ordinary }) {
            choices++
            bounded.takeIf { shouldPrefer }
        }.createDataSource()
        assertEquals(55L, selected.open(first)); selected.close()
        shouldPrefer = true
        assertEquals(55L, selected.open(first.subrange(12))); selected.close()
        assertEquals(1, choices)
        assertEquals(listOf(0L, 12L), ordinary.offsets)
        assertEquals(emptyList<Long>(), bounded.offsets)
    }

    @Test
    fun aLostBoundedAttemptCannotSlipIntoOrdinaryPlaybackDuringTheSamePeriod() {
        val ordinary = Source()
        val bounded = Source()
        var choices = 0
        val selected = pinFirstPlaybackSourceFactory(DataSource.Factory { ordinary }) {
            choices++
            bounded
        }.createDataSource()
        assertEquals(55L, selected.open(first)); selected.close()
        bounded.retired = true
        assertThrows(IOException::class.java) { selected.open(first.subrange(12)) }; selected.close()
        assertEquals(1, choices)
        assertEquals(listOf(0L, 12L), bounded.offsets)
        assertEquals(emptyList<Long>(), ordinary.offsets)
    }

    private class Source : DataSource {
        val offsets = mutableListOf<Long>()
        var retired = false
        override fun open(dataSpec: DataSpec): Long {
            offsets += dataSpec.position
            if (retired) throw IOException("Owned fixture became unavailable")
            return 55
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = -1
        override fun getUri(): Uri? = null
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun close() = Unit
    }
}
