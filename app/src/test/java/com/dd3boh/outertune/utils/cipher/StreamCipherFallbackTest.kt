package com.dd3boh.outertune.utils.cipher

import android.app.Application
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class StreamCipherFallbackTest {
    private val url = "https://example.test/audio?itag=251&n=abc%2Bdef&range=128-255"

    @Test
    fun failedNTransformNeverReturnsAThrottledUrl() = runBlocking {
        for (output in listOf("", "abc+def", "enhanced_except_test")) {
            assertNull(SignatureCipherManager.transformNParam(url, "test") { output })
        }
        assertNull(SignatureCipherManager.transformNParam(url, "test") { throw CipherException("failure") })
    }

    @Test
    fun transformedNPreservesRepresentationAndRange() = runBlocking {
        assertEquals(
            "https://example.test/audio?itag=251&n=decoded%2Bvalue&range=128-255",
            SignatureCipherManager.transformNParam(url, "test") {
                assertEquals("abc+def", it)
                "decoded+value"
            },
        )
    }

    @Test
    fun absentNNeedsNoJavaScript() = runBlocking {
        val direct = "https://example.test/audio?itag=251&range=128-255"
        assertEquals(direct, SignatureCipherManager.transformNParam(direct, "test") {
            fail("No n means no JS work")
            "unused"
        })
    }

    @Test
    fun emptyNIsFailureWithoutJavaScript() = runBlocking {
        assertNull(SignatureCipherManager.transformNParam("https://example.test/audio?n=&itag=251", "test") {
            fail("Empty n cannot be transformed")
            "unused"
        })
    }

    @Test
    fun cancellationEscapesNTransform() = runBlocking {
        try {
            SignatureCipherManager.transformNParam(url, "test") { throw CancellationException("cancelled") }
            fail("Cancellation must escape")
        } catch (_: CancellationException) {
            // Cancellation is control flow, never a fallback URL.
        }
    }

    @Test
    fun signatureAndNFailureRefetchOnceAndCannotSilentlySucceed() = runBlocking {
        val refreshes = mutableListOf<Boolean>()
        var resets = 0
        val result = SignatureCipherManager.resolveStreamUrl(
            url, "obfuscated", "sig", "test",
            fetchPlayer = { _, refresh ->
                refreshes += refresh
                PlayerJsFetcher.PlayerJs("5203c085", "fixture", !refresh)
            },
            configForHash = { PlayerCipherConfig("rb", listOf(2, 3435), "bo") },
            getCipher = { _, _ -> object : CipherFunctions {
                override suspend fun deobfuscateSignature(obfuscatedSig: String) = "valid-signature"
                override suspend fun transformNParam(n: String) = n
            } },
            reset = { resets++ },
        )
        assertNull(result)
        assertEquals(listOf(false, true), refreshes)
        assertEquals(1, resets)
    }

    @Test
    fun finalFailureRetiresTheFreshNativeWindowWithoutAnotherFetch() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val windows = mutableListOf<Pair<WebView, CipherWebView>>()
        val refreshes = mutableListOf<Boolean>()
        val result = SignatureCipherManager.resolveStreamUrl(
            url, "obfuscated", "sig", "test",
            fetchPlayer = { _, refresh ->
                refreshes += refresh
                PlayerJsFetcher.PlayerJs("5203c085", "fixture", !refresh)
            },
            configForHash = { PlayerCipherConfig("rb", listOf(2, 3435), "bo") },
            getCipher = { _, _ ->
                val native = WebView(context)
                windows += native to CipherWebView(native)
                object : CipherFunctions {
                    override suspend fun deobfuscateSignature(obfuscatedSig: String) = "valid-signature"
                    override suspend fun transformNParam(n: String): String = throw CipherException("fixture timeout")
                }
            },
            reset = { windows.last().second.close() },
            retire = { windows.last().second.close() },
        )
        assertNull(result)
        assertEquals(listOf(false, true), refreshes)
        assertEquals(2, windows.size)
        assertTrue("Final failure must destroy the freshly cached window", shadowOf(windows.last().first).wasDestroyCalled())
        assertTrue(shadowOf(windows.first().first).wasDestroyCalled())
        windows.last().second.onNResult("late fixture result")
    }

    @Test
    fun refreshCanRecoverNWhileKeepingTheSignatureAndRange() = runBlocking {
        var fresh = false
        val result = SignatureCipherManager.resolveStreamUrl(
            url, "obfuscated", "sig", "test",
            fetchPlayer = { _, refresh ->
                fresh = refresh
                PlayerJsFetcher.PlayerJs("5203c085", "fixture", !refresh)
            },
            configForHash = { PlayerCipherConfig("rb", listOf(2, 3435), "bo") },
            getCipher = { _, _ -> object : CipherFunctions {
                override suspend fun deobfuscateSignature(obfuscatedSig: String) = "valid+signature"
                override suspend fun transformNParam(n: String) = if (fresh) "fresh+n" else n
            } },
            reset = {},
        )
        assertEquals("https://example.test/audio?itag=251&n=fresh%2Bn&range=128-255&sig=valid%2Bsignature", result)
    }

    @Test
    fun cancellationCannotRefetchPlayerJavaScript() = runBlocking {
        var requests = 0
        try {
            SignatureCipherManager.resolveStreamUrl(
                url, "obfuscated", "sig", "test",
                fetchPlayer = { _, _ -> requests++; PlayerJsFetcher.PlayerJs("5203c085", "fixture", true) },
                configForHash = { PlayerCipherConfig("rb", listOf(2, 3435), "bo") },
                getCipher = { _, _ -> throw CancellationException("cancelled") },
                reset = { fail("Cancellation cannot reset and refetch") },
            )
            fail("Cancellation must escape")
        } catch (_: CancellationException) {
            assertEquals(1, requests)
        }
    }
}
