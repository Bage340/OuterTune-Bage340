package com.dd3boh.outertune.utils.cipher

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class CipherWebViewScriptTest {
    @Test
    fun injectedNWrapperPreservesReservedCharactersUntilThePlayerReadsThem() {
        playerEngine("return 'transformed_' + decodeURIComponent(url.substring(url.indexOf('?n=') + 3));").use { engine ->
            assertEquals("transformed_abc+def&suffix", engine.eval("window._nTransformFunc('abc+def&suffix')"))
            assertEquals("signature_abc", engine.eval("window._cipherSigFunc('abc')"))
        }
    }

    @Test
    fun injectedNWrapperThrowsForUnchangedEmptyEnhancedExceptionAndJsFailure() {
        for (body in listOf(
            "return decodeURIComponent(url.substring(url.indexOf('?n=') + 3));",
            "return '';",
            "return 'enhanced_except_fixture';",
            "throw new Error('fixture failure');",
        )) {
            playerEngine(body).use { engine ->
                try {
                    engine.eval("window._nTransformFunc('abc')")
                    fail("Invalid n output must reach onNError, not return the input")
                } catch (error: InvocationTargetException) {
                    org.junit.Assert.assertTrue(error.targetException.javaClass.name.startsWith("org.mozilla.javascript."))
                }
            }
        }
    }

    private fun playerEngine(nBody: String) = RhinoPlayer().apply {
        val fixture = """
            var window = {};
            var _yt_player = {};
            (function(g) {
                g.bo = function(url, flag) { this.get = function(key) { $nBody }; };
                function rb(first, second, input) { return 'signature_' + input; }
            })(_yt_player);
        """.trimIndent()
        eval(CipherWebView.buildInjectedPlayerJs(fixture, PlayerCipherConfig("rb", listOf(2, 3435), "bo")))
    }

    // Rhino is an existing NewPipe runtime dependency, hidden from Android's test compile API.
    private class RhinoPlayer : AutoCloseable {
        private val contextClass = Class.forName("org.mozilla.javascript.Context")
        private val scriptableClass = Class.forName("org.mozilla.javascript.Scriptable")
        private val context = contextClass.getMethod("enter").invoke(null)
        private val scope = contextClass.getMethod("initStandardObjects").invoke(context)

        fun eval(code: String): String {
            val result = contextClass.getMethod("evaluateString", scriptableClass, String::class.java,
                String::class.java, Int::class.javaPrimitiveType, Any::class.java)
                .invoke(context, scope, code, "cipher-fixture", 1, null)
            return contextClass.getMethod("toString", Any::class.java).invoke(null, result) as String
        }

        override fun close() { contextClass.getMethod("exit").invoke(null) }
    }
}
