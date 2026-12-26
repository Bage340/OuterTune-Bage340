package com.dd3boh.outertune.utils

import androidx.media3.common.PlaybackException
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamProbeTest {
    private fun accepted(code: Int, bytes: String, type: String, range: String? = null): Boolean {
        val builder = Response.Builder().protocol(Protocol.HTTP_1_1)
            .request(Request.Builder().url("https://fixture.invalid/").build())
            .code(code).message("fixture").body(bytes.toResponseBody())
            .header("Content-Type", type)
        if (range != null) builder.header("Content-Range", range)
        return builder.build().use { YTPlayerUtils.validateProbe(it).isSuccessful }
    }

    @Test fun noContentIsNotAPlayableStream() = assertFalse(accepted(204, "", "audio/webm"))
    @Test fun emptyResponseIsNotAPlayableStream() = assertFalse(accepted(200, "", "audio/mp4"))
    @Test fun successfulHtmlPageIsNotAStream() = assertFalse(accepted(200, "<html/>", "text/html"))
    @Test fun wrongRangeIsNotAStreamStart() = assertFalse(accepted(206, "a", "audio/webm", "bytes 8-8/9"))
    @Test fun validOneByteProbeAndFullResponseAreAccepted() {
        assertTrue(accepted(206, "a", "audio/webm", "bytes 0-0/5"))
        assertTrue(accepted(200, "a", "application/octet-stream"))
        assertFalse(accepted(403, "", "text/plain"))
    }

    @Test fun transportTimeoutIsNotAPlayabilityRefusal() {
        val diagnostics = listOf(
            YTPlayerUtils.StreamClientDiagnostic("A", "SKIPPED", "login", false, false, null),
            YTPlayerUtils.StreamClientDiagnostic("B", "REQUEST_ERROR", "SocketTimeoutException", false, false, null),
        )
        assertEquals(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            YTPlayerUtils.streamResolutionFailure(diagnostics).errorCode)
        assertEquals(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            YTPlayerUtils.streamResolutionFailure(diagnostics + diagnostics.last().copy(reason = "SocketException")).errorCode)
    }

    @Test fun explicitRestrictionsNeverOverrideMixedFormatOrNetworkEvidence() {
        val restricted = YTPlayerUtils.StreamClientDiagnostic("A", "LOGIN_REQUIRED", null, false, false, null)
        val unavailable = restricted.copy(status = "OK", reason = "pinned representation unavailable")
        val network = restricted.copy(status = "REQUEST_ERROR", reason = "UnknownHostException")
        fun code(vararg rows: YTPlayerUtils.StreamClientDiagnostic) =
            YTPlayerUtils.streamResolutionFailure(rows.toList()).errorCode
        assertEquals(YTPlayerUtils.ACCESS_RESTRICTED, code(restricted))
        assertEquals(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, code(network))
        assertEquals(PlaybackException.ERROR_CODE_REMOTE_ERROR, code(restricted, unavailable))
        assertEquals(PlaybackException.ERROR_CODE_REMOTE_ERROR, code(network, restricted))
        assertEquals(PlaybackException.ERROR_CODE_REMOTE_ERROR, code())
    }
}
