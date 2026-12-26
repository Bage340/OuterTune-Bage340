package com.dd3boh.outertune.ui.menu

import androidx.annotation.StringRes
import com.dd3boh.outertune.R
import com.dd3boh.outertune.lyrics.LyricsFailureKind
import com.dd3boh.outertune.lyrics.ManualLyricsSearchError

@StringRes
internal fun lyricsSearchMessage(error: ManualLyricsSearchError?, isOnline: Boolean): Int = when {
    !isOnline -> R.string.error_no_internet
    error == null -> R.string.lyrics_not_found
    error == ManualLyricsSearchError.Timeout -> R.string.error_timeout
    error is ManualLyricsSearchError.Provider -> when (error.kind) {
        LyricsFailureKind.TRANSIENT -> R.string.lyrics_search_network_error
        LyricsFailureKind.AUTH -> R.string.lyrics_search_auth_error
        LyricsFailureKind.RATE_LIMIT -> R.string.lyrics_search_rate_limit_error
        LyricsFailureKind.PARSE -> R.string.lyrics_search_parse_error
        LyricsFailureKind.INTERNAL -> R.string.lyrics_load_failed
    }
    else -> R.string.lyrics_load_failed
}
