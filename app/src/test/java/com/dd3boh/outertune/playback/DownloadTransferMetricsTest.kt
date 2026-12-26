package com.dd3boh.outertune.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DownloadTransferMetricsTest {
    @Test
    fun firstByteReportsOnlyNumericRangeAndResetsForReusedSource() {
        val metrics = DownloadTransferMetrics()
        val source = ByteArrayDataSource(byteArrayOf(1))
        val spec = DataSpec.Builder()
            .setUri("https://example.test/audio?token=private-token")
            .setKey("private-track-id")
            .setHttpRequestHeaders(mapOf("Authorization" to "private-auth", "Cookie" to "private-cookie"))
            .setPosition(65_536)
            .setLength(1_024)
            .build()

        metrics.onTransferInitializing(source, spec, true)
        metrics.onTransferStart(source, spec, true)
        metrics.onBytesTransferred(source, spec, true, 512)
        metrics.onBytesTransferred(source, spec, true, 512)
        metrics.onTransferEnd(source, spec, true)
        val resumed = spec.buildUpon().setPosition(66_560).setLength(2_048).build()
        metrics.onTransferInitializing(source, resumed, true)
        metrics.onTransferStart(source, resumed, true)
        metrics.onBytesTransferred(source, resumed, true, 64)
        metrics.onTransferEnd(source, resumed, true)

        val logs = ShadowLog.getLogsForTag("DownloadTransferMetrics").map { it.msg }
        val firstBytes = logs.filter { "event=first_byte" in it }
        assertEquals(2, firstBytes.size)
        assertTrue(firstBytes[0], "session=1 " in firstBytes[0])
        assertTrue(firstBytes[0], "rangeStart=65536 rangeLength=1024" in firstBytes[0])
        assertTrue(firstBytes[1], "session=2 " in firstBytes[1])
        assertTrue(firstBytes[1], "rangeStart=66560 rangeLength=2048" in firstBytes[1])
        for (secret in listOf("example.test", "audio?", "private-token", "private-track-id", "private-auth", "private-cookie", "Authorization", "Cookie")) {
            assertFalse("Leaked $secret", logs.any { secret in it })
        }
        assertTrue(logs.any { "event=closed session=1 bytes=1024 " in it })
    }

    @Test
    fun startWithoutInitializationReportsUnboundedRangeAndLocalTransfersAreIgnored() {
        val metrics = DownloadTransferMetrics()
        val source = ByteArrayDataSource(byteArrayOf(1))
        val spec = DataSpec.Builder().setUri("https://example.test/audio").build()
        metrics.onTransferInitializing(source, spec, false)
        metrics.onTransferStart(source, spec, false)
        metrics.onBytesTransferred(source, spec, false, 1)
        metrics.onTransferEnd(source, spec, false)
        assertTrue(ShadowLog.getLogsForTag("DownloadTransferMetrics").isEmpty())

        metrics.onTransferStart(source, spec, true)
        metrics.onBytesTransferred(source, spec, true, 0)
        assertTrue(ShadowLog.getLogsForTag("DownloadTransferMetrics").isEmpty())
        metrics.onBytesTransferred(source, spec, true, 1)
        val first = ShadowLog.getLogsForTag("DownloadTransferMetrics").single().msg
        assertTrue(first, "event=first_byte session=1 " in first)
        assertTrue(first, "rangeStart=0 rangeLength=${C.LENGTH_UNSET}" in first)
        metrics.onTransferEnd(source, spec, true)
    }
}
