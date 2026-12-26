package com.dd3boh.outertune.playback

import android.system.ErrnoException
import android.system.OsConstants
import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.R
import com.dd3boh.outertune.utils.YTPlayerUtils
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.CancellationException

internal enum class MediaSourceFailure(@StringRes val message: Int) {
    TIMEOUT(R.string.media_source_failure_timeout),
    CONNECTION(R.string.media_source_failure_connection),
    RESTRICTED(R.string.media_source_failure_restricted),
    HTTP_RESPONSE(R.string.media_source_failure_http_response),
    STORAGE_FULL(R.string.media_source_failure_storage_full),
    NO_CONFIRMED_STREAM(R.string.media_source_failure_no_stream),
}

/** The resolver completed without a validated stream. A generic REMOTE_ERROR has no such proof. */
internal class NoConfirmedAudioStream(message: String) :
    PlaybackException(message, null, PlaybackException.ERROR_CODE_REMOTE_ERROR)

internal fun terminalMediaSourceFailure(error: Throwable?): MediaSourceFailure? {
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var cause = error
    var specific: MediaSourceFailure? = null
    var noConfirmedStream = false
    var httpResponse = false
    while (cause != null && visited.add(cause)) {
        if (cause is CancellationException) return null
        if (cause is NoConfirmedAudioStream) noConfirmedStream = true
        // HTTP status is a typed response, not an offline condition or evidence of why access failed.
        // Never parse URLs, bodies or status text; keep the existing Stable behavior.
        if (cause is HttpDataSource.InvalidResponseCodeException ||
            (cause is PlaybackException && cause.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        ) httpResponse = true
        // Read typed causes only. Exception texts can contain private URLs or response details.
        if (specific == null) {
            specific = when (cause) {
                is PlaybackException -> when (cause.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> MediaSourceFailure.TIMEOUT
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> MediaSourceFailure.CONNECTION
                    YTPlayerUtils.ACCESS_RESTRICTED -> MediaSourceFailure.RESTRICTED
                    else -> null
                }
                // Only an actual OS ENOSPC cause proves storage is full; never parse
                // exception text (which may contain private paths or source details).
                is ErrnoException -> if (cause.errno == OsConstants.ENOSPC) MediaSourceFailure.STORAGE_FULL else null
                is SocketTimeoutException -> MediaSourceFailure.TIMEOUT
                is UnknownHostException, is SocketException -> MediaSourceFailure.CONNECTION
                else -> null
            }
        }
        cause = cause.cause
    }
    return specific ?: MediaSourceFailure.HTTP_RESPONSE.takeIf {
        httpResponse && BuildConfig.FLAVOR.startsWith("preview")
    } ?: MediaSourceFailure.NO_CONFIRMED_STREAM.takeIf { noConfirmedStream }
}

@StringRes
fun playbackErrorMessageResource(error: PlaybackException): Int =
    terminalMediaSourceFailure(error)?.message ?: R.string.error_unknown
