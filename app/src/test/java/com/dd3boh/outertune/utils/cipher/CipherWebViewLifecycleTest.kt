package com.dd3boh.outertune.utils.cipher

import android.app.Application
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CipherWebViewLifecycleTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun cancelledInitializationDestroysItsViewAndIgnoresLateCallbacks() = runBlocking {
        val native = WebView(context)
        val cipher = CipherWebView(native)
        val pending = async(start = CoroutineStart.UNDISPATCHED) { cipher.loadAndAwait(context.cacheDir) }
        pending.cancelAndJoin()
        assertTrue("Cancelled initialization must release the native WebView", shadowOf(native).wasDestroyCalled())
        cipher.onReady()
        cipher.onReady()
        cipher.onLoadError("late fixture error")
        cipher.close()
    }

    @Test
    fun loadFailureDestroysTheViewAndLateReadyCannotResumeIt() = runBlocking {
        supervisorScope {
            val native = WebView(context)
            val cipher = CipherWebView(native)
            val pending = async(start = CoroutineStart.UNDISPATCHED) { cipher.loadAndAwait(context.cacheDir) }
            cipher.onLoadError("fixture failure")
            try {
                pending.await()
                fail("Load failure must escape")
            } catch (_: CipherException) {
                assertTrue("Failed initialization must release the native WebView", shadowOf(native).wasDestroyCalled())
            }
            cipher.onReady()
        }
    }

    @Test
    fun readyCallbackIsConsumedExactlyOnce() = runBlocking {
        val native = WebView(context)
        val cipher = CipherWebView(native)
        val pending = async(start = CoroutineStart.UNDISPATCHED) { cipher.loadAndAwait(context.cacheDir) }
        cipher.onReady()
        assertSame(cipher, pending.await())
        cipher.onReady()
        cipher.onLoadError("late fixture error")
        cipher.close()
        assertTrue(shadowOf(native).wasDestroyCalled())
    }
}
