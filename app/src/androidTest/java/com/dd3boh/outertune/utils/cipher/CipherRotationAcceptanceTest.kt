package com.dd3boh.outertune.utils.cipher

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CipherRotationAcceptanceTest {
    private val url = "https://example.invalid/audio?itag=251&n=abc%2Bdef&range=128-255"

    @After
    fun retireWindow() = runBlocking<Unit> {
        try {
            SignatureCipherManager.resolveStreamUrl(
                url, "fixture", "sig", "fixture",
                fetchPlayer = { _, _ -> player("21090930", "A") },
                getCipher = { _, _ -> throw CancellationException("Retire test-owned native window") },
            )
        } catch (_: CancellationException) {
            assertNotNull(PlayerCipherConfigStore.get("21090930"))
        }
    }

    @Test
    fun nativeWebViewRotatesHashAndUsesEachMatchingSignatureAndNTransform() = runBlocking {
        withTimeout(45_000) {
            for ((hash, prefix) in listOf("21090930" to "A", "ec429320" to "B")) {
                val result = SignatureCipherManager.resolveStreamUrl(
                    url, "signature", "sig", "fixture",
                    fetchPlayer = { _, _ -> player(hash, prefix) },
                )
                assertTransformed(result, prefix)
            }
        }
    }

    @Test
    fun failedNativeNTransformRefreshesOnceAndReplacesTheOldWindow() = runBlocking {
        withTimeout(45_000) {
            val refreshes = mutableListOf<Boolean>()
            val result = SignatureCipherManager.resolveStreamUrl(
                url, "signature", "sig", "fixture",
                fetchPlayer = { _, refresh ->
                    refreshes += refresh
                    if (refresh) player("ec429320", "B") else player("21090930", "A", unchangedN = true)
                },
            )
            assertEquals(listOf(false, true), refreshes)
            assertTransformed(result, "B")
        }
    }

    private fun player(hash: String, prefix: String, unchangedN: Boolean = false): PlayerJsFetcher.PlayerJs {
        val config = requireNotNull(PlayerCipherConfigStore.get(hash))
        val nResult = if (unchangedN) "value" else "'$prefix-' + value"
        val script = """
            var _yt_player = {};
            (function(g) {
                function ${config.sigFuncName}(first, second, signature) { return '$prefix-' + signature; }
                g.${config.nClass} = function(url) {
                    this.get = function() {
                        var value = decodeURIComponent(url.split('?n=')[1]);
                        return $nResult;
                    };
                };
            })(_yt_player);
        """.trimIndent()
        return PlayerJsFetcher.PlayerJs(hash, script, true)
    }

    private fun assertTransformed(result: String?, prefix: String) {
        assertNotNull(result)
        val transformed = Uri.parse(result)
        assertEquals("$prefix-signature", transformed.getQueryParameter("sig"))
        assertEquals("$prefix-abc+def", transformed.getQueryParameter("n"))
        assertEquals("251", transformed.getQueryParameter("itag"))
        assertEquals("128-255", transformed.getQueryParameter("range"))
    }
}
