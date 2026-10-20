package com.dd3boh.outertune.utils

import android.app.Application
import com.zionhuang.innertube.models.response.PlayerResponse
import com.dd3boh.outertune.utils.cipher.SignatureCipherManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class StreamUrlResolutionTest {
    @Test
    fun directUrlWithoutNBypassesExtractorAndJavaScript() = runBlocking {
        val direct = "https://example.test/audio?itag=251&range=128-255"
        assertEquals(direct, YTPlayerUtils.findUrlOrNull(format(direct), "test", newPipe = { _, _ ->
            fail("Plain direct URL requires no extractor or JS fetch")
            Result.failure(IllegalStateException())
        }))
    }

    @Test
    fun cancelledExtractorDoesNotStartCipherFallback() = runBlocking {
        try {
            YTPlayerUtils.findUrlOrNull(format(null, "cipher"), "test",
                newPipe = { _, _ -> Result.failure(CancellationException("cancelled")) },
                signatureFallback = { _, _ -> fail("Cancellation cannot start more work"); null },
            )
            fail("Cancellation must escape")
        } catch (_: CancellationException) {
            // Expected coroutine cancellation.
        }
    }

    @Test
    fun directUrlWithNUsesWebViewFallbackAfterExtractorFailure() = runBlocking {
        val original = "https://example.test/audio?itag=251&n=abc&range=128-255"
        val result = YTPlayerUtils.findUrlOrNull(format(original), "test",
            newPipe = { _, _ -> Result.failure(IllegalStateException("extractor failed")) },
            signatureFallback = { _, _ -> fail("Direct URLs have no cipher signature"); null },
            directFallback = { url, id -> SignatureCipherManager.transformNParam(url, id) { "transformed" } },
        )
        assertEquals("https://example.test/audio?itag=251&n=transformed&range=128-255", result)
    }

    @Test
    fun extractorSuccessWithUnchangedOrErrorNStillNeedsFallback() = runBlocking {
        val original = "https://example.test/audio?itag=251&n=abc"
        for (output in listOf(original, "https://example.test/audio?itag=251&n=enhanced_except_test")) {
            val result = YTPlayerUtils.findUrlOrNull(format(original), "test",
                newPipe = { _, _ -> Result.success(output) },
                directFallback = { url, id -> SignatureCipherManager.transformNParam(url, id) { "valid" } },
            )
            assertEquals("https://example.test/audio?itag=251&n=valid", result)
        }
    }

    private fun format(url: String?, cipher: String? = null) = PlayerResponse.StreamingData.Format(
        itag = 251, url = url, mimeType = "audio/webm", bitrate = 128000,
        width = null, height = null, contentLength = 512, quality = "tiny", fps = null,
        qualityLabel = null, averageBitrate = null, audioQuality = null, approxDurationMs = null,
        audioSampleRate = null, audioChannels = null, loudnessDb = null, lastModified = null, signatureCipher = cipher,
    )
}
