package com.dd3boh.outertune.utils.cipher

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okhttp3.OkHttpClient
import okio.Timeout
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnedHttpCallCancellationTest {
    @Test
    fun cancellingTheOwnerCancelsItsCallAndNeverStartsTheNextRequest() = runBlocking {
        val embedCall = PendingCall()
        val scriptCall = PendingCall()
        val owner = launch(start = CoroutineStart.UNDISPATCHED) {
            embedCall.awaitResponse { it.code }
            scriptCall.awaitResponse { it.code }
        }
        assertTrue(embedCall.isExecuted())
        owner.cancelAndJoin()
        assertTrue(embedCall.isCanceled())
        assertFalse(scriptCall.isExecuted())
    }

    @Test
    fun aLateResponseAfterCancellationIsClosedWithoutReadingIt() = runBlocking {
        val pending = PendingCall()
        var reads = 0
        val owner = launch(start = CoroutineStart.UNDISPATCHED) {
            pending.awaitResponse { reads++; it.body.string() }
        }
        owner.cancelAndJoin()
        var closed = false
        val source = object : ForwardingSource(Buffer().writeByte(1)) {
            override fun close() { closed = true; super.close() }
        }.buffer()
        val body = object : okhttp3.ResponseBody() {
            override fun contentType(): okhttp3.MediaType? = null
            override fun contentLength(): Long = 1
            override fun source(): BufferedSource = source
        }
        pending.callback!!.onResponse(pending, Response.Builder()
            .request(pending.request()).protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200).message("OK").body(body).build())
        assertEquals(0, reads)
        assertTrue("Cancelled response must be closed", closed)
    }

    private class PendingCall : Call by OkHttpClient().newCall(
        Request.Builder().url("https://example.test/player").build()
    ) {
        var callback: Callback? = null
        private var cancelled = false
        override fun request(): Request = Request.Builder().url("https://example.test/player").build()
        override fun execute(): Response = error("Only asynchronous calls are owned")
        override fun enqueue(responseCallback: Callback) { callback = responseCallback }
        override fun cancel() { cancelled = true }
        override fun isExecuted(): Boolean = callback != null
        override fun isCanceled(): Boolean = cancelled
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = PendingCall()
    }
}
