/*
 * Copyright (C) 2026 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.utils.cipher

import android.content.Context
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Runs YouTube's signature deobfuscation function inside the full player.js.
 *
 * Players obfuscate the signature with a multi-purpose function that depends on the player's
 * internal helpers, so it cannot be extracted and run in isolation. We load the whole player.js
 * into a WebView and inject a wrapper, inside the player's IIFE so the function is in scope; the
 * function name and constants come from [PlayerCipherConfig].
 *
 * Modeled on [com.dd3boh.outertune.utils.potoken.PoTokenWebView] for the WebView/coroutine bridge.
 */
internal interface CipherFunctions {
    suspend fun deobfuscateSignature(obfuscatedSig: String): String
    suspend fun transformNParam(n: String): String
}

internal class CipherWebView(
    private val webView: WebView,
) : CipherFunctions {
    private val initContinuation = AtomicReference<CancellableContinuation<CipherWebView>?>(null)
    private val sigContinuation = AtomicReference<CancellableContinuation<String>?>(null)
    private val nContinuation = AtomicReference<CancellableContinuation<String>?>(null)
    private val closed = AtomicBoolean(false)

    init {
        val settings = webView.settings
        @Suppress("SetJavaScriptEnabled")
        settings.javaScriptEnabled = true
        settings.allowFileAccess = true
        // Deprecated in API 30, but required to run the local file:// player.js with no replacement.
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = true
        settings.blockNetworkLoads = true // player.js is loaded from a local file

        webView.addJavascriptInterface(this, JS_INTERFACE)
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    Log.e(TAG, "stage=cipher_js outcome=console_error")
                }
                return super.onConsoleMessage(m)
            }
        }
    }

    private fun load(cacheDir: File) {
        webView.loadDataWithBaseURL(
            "file://${cacheDir.absolutePath}/",
            buildHtml(),
            "text/html",
            "utf-8",
            null,
        )
    }

    /** Called on the main thread; owns the supplied native view during initialization. */
    internal suspend fun loadAndAwait(cacheDir: File): CipherWebView = try {
        withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                initContinuation.set(cont)
                cont.invokeOnCancellation { initContinuation.compareAndSet(cont, null) }
                if (cont.isActive) load(cacheDir)
            }
        } ?: throw CipherException("player.js load timed out after $LOAD_TIMEOUT_MS ms")
    } catch (error: Exception) {
        close()
        throw error
    }

    private fun buildHtml(): String = """<!DOCTYPE html>
<html><head><script>
function deobfuscateSig(sig) {
    try {
        var f = window._cipherSigFunc;
        if (typeof f !== 'function') { $JS_INTERFACE.onSigError('sig function not available'); return; }
        var r = f(sig);
        if (r === undefined || r === null) { $JS_INTERFACE.onSigError('sig function returned null'); return; }
        $JS_INTERFACE.onSigResult(String(r));
    } catch (e) { $JS_INTERFACE.onSigError(e + '\n' + (e.stack || '')); }
}
function transformN(n) {
    try {
        var f = window._nTransformFunc;
        if (typeof f !== 'function') { $JS_INTERFACE.onNError('n function not available'); return; }
        var r = f(n);
        if (r === undefined || r === null) { $JS_INTERFACE.onNError('n function returned null'); return; }
        $JS_INTERFACE.onNResult(String(r));
    } catch (e) { $JS_INTERFACE.onNError(e + '\n' + (e.stack || '')); }
}
</script>
<script src="player.js"
    onload="$JS_INTERFACE.onReady()"
    onerror="$JS_INTERFACE.onLoadError('failed to load player.js')">
</script></head><body></body></html>"""

    @JavascriptInterface
    fun onReady() {
        initContinuation.getAndSet(null)?.let { continuation ->
            if (continuation.isActive) {
                Log.d(TAG, "stage=cipher_js outcome=ready")
                continuation.resume(this)
            }
        }
    }

    @JavascriptInterface
    fun onLoadError(error: String) {
        initContinuation.getAndSet(null)?.let {
            if (it.isActive) {
                Log.e(TAG, "stage=cipher_js outcome=load_failed")
                it.resumeWithException(CipherException("player.js load failed"))
            }
        }
    }

    @JavascriptInterface
    fun onSigResult(result: String) {
        sigContinuation.getAndSet(null)?.let { if (it.isActive) it.resume(result) }
    }

    @JavascriptInterface
    fun onSigError(error: String) {
        sigContinuation.getAndSet(null)?.let {
            if (it.isActive) {
                Log.e(TAG, "stage=cipher_js outcome=signature_failed")
                it.resumeWithException(CipherException("sig deobfuscation failed"))
            }
        }
    }

    @JavascriptInterface
    fun onNResult(result: String) {
        nContinuation.getAndSet(null)?.let { if (it.isActive) it.resume(result) }
    }

    @JavascriptInterface
    fun onNError(error: String) {
        nContinuation.getAndSet(null)?.let {
            if (it.isActive) {
                Log.e(TAG, "stage=cipher_js outcome=n_failed")
                it.resumeWithException(CipherException("n transform failed"))
            }
        }
    }

    /**
     * Deobfuscates [obfuscatedSig] by running the player's signature function.
     *
     * @return the deobfuscated signature
     */
    override suspend fun deobfuscateSignature(obfuscatedSig: String): String = withContext(Dispatchers.Main) {
        if (closed.get()) throw CipherException("cipher is closed")
        withTimeoutOrNull(CALL_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                sigContinuation.set(cont)
                cont.invokeOnCancellation { sigContinuation.compareAndSet(cont, null) }
                if (cont.isActive) webView.evaluateJavascript("deobfuscateSig('${escapeJsString(obfuscatedSig)}')", null)
            }
        } ?: throw CipherException("sig deobfuscation timed out after $CALL_TIMEOUT_MS ms")
    }

    /**
     * Applies the player's n-transform to the throttling parameter [n].
     *
     * @return the transformed value; invalid results are rejected by SignatureCipherManager
     */
    override suspend fun transformNParam(n: String): String = withContext(Dispatchers.Main) {
        if (closed.get()) throw CipherException("cipher is closed")
        withTimeoutOrNull(CALL_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                nContinuation.set(cont)
                cont.invokeOnCancellation { nContinuation.compareAndSet(cont, null) }
                if (cont.isActive) webView.evaluateJavascript("transformN('${escapeJsString(n)}')", null)
            }
        } ?: throw CipherException("n transform timed out after $CALL_TIMEOUT_MS ms")
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        val reason = CancellationException("cipher closed")
        initContinuation.getAndSet(null)?.cancel(reason)
        sigContinuation.getAndSet(null)?.cancel(reason)
        nContinuation.getAndSet(null)?.cancel(reason)
        try {
            webView.stopLoading()
            webView.clearHistory()
            webView.clearCache(true)
            webView.loadUrl("about:blank")
            webView.onPause()
            webView.removeAllViews()
        } finally {
            webView.destroy()
        }
    }

    private fun escapeJsString(s: String): String =
        s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n").replace("\r", "\\r")

    companion object {
        private const val TAG = "CipherWebView"
        private const val JS_INTERFACE = "CipherBridge"

        // Upper bounds so a WebView/JS bridge callback that never fires cannot hang playback (and,
        // since callers serialize on a mutex, cannot block later deobfuscation either).
        private const val LOAD_TIMEOUT_MS = 10_000L
        private const val CALL_TIMEOUT_MS = 10_000L

        // Prefix of the googlevideo URL the n value is appended to before the n-transform reads it back.
        private const val N_PROBE_URL = "https://x.googlevideo.com/videoplayback?n="

        /** Suspends until the player.js has loaded and the cipher functions are ready. */
        suspend fun create(
            context: Context,
            playerJs: String,
            config: PlayerCipherConfig,
        ): CipherWebView {
            // The injected player.js can be a couple of megabytes; build and write it off the main
            // thread, leaving only the WebView load below on the main thread.
            val cacheDir = withContext(Dispatchers.IO) {
                File(context.cacheDir, "cipher").apply { mkdirs() }.also { dir ->
                    File(dir, "player.js").writeText(buildInjectedPlayerJs(playerJs, config))
                }
            }
            var created: CipherWebView? = null
            return try {
                withContext(Dispatchers.Main) {
                    CipherWebView(WebView(context)).also { created = it }.loadAndAwait(cacheDir)
                }
            } catch (error: Exception) {
                // Cancellation can discard a completed result while returning to the caller's dispatcher.
                withContext(NonCancellable + Dispatchers.Main) { created?.close() }
                throw error
            }
        }

        // Injects the signature and n-transform wrappers into the player.js, inside the player's
        // IIFE so the player's own functions are in scope, and returns the modified source.
        internal fun buildInjectedPlayerJs(playerJs: String, config: PlayerCipherConfig): String {
            val argsStr = config.sigConstantArgs.joinToString(", ")
            val sigWrapper = """
                window._cipherSigFunc = function(sig) {
                    try { return ${config.sigFuncName}($argsStr, sig); } catch (e) { return null; }
                };
            """.trimIndent()
            // n-transform: build a googlevideo URL carrying the n value and read it back through the
            // player's URL class, which applies the n-transform on read.
            val nWrapper = """
                window._nTransformFunc = function(n) {
                    var u = new g.${config.nClass}('$N_PROBE_URL' + encodeURIComponent(n), true);
                    var t = u.get('n');
                    if (!t || t === n || String(t).indexOf('enhanced_except_') === 0) {
                        throw new Error('n transform failed');
                    }
                    return t;
                };
            """.trimIndent()
            val wrapper = "; $sigWrapper $nWrapper"

            val injected = playerJs.replaceFirst("})(_yt_player);", "$wrapper })(_yt_player);")
            return if (injected == playerJs) {
                Log.w(TAG, "IIFE injection point not found, appending wrapper (sig may be out of scope)")
                "$playerJs\n$wrapper"
            } else {
                injected
            }
        }
    }
}

class CipherException(message: String) : Exception(message)
