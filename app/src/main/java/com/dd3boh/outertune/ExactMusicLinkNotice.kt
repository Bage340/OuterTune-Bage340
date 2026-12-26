package com.dd3boh.outertune

import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties

@get:StringRes
internal val ExactMusicLinkNotice.message: Int
    get() = when (this) {
        ExactMusicLinkNotice.INVALID -> R.string.music_link_invalid
        ExactMusicLinkNotice.NOT_FOUND -> R.string.music_link_exact_not_found
        ExactMusicLinkNotice.CATALOG_UNAVAILABLE -> R.string.music_link_catalog_unavailable
        ExactMusicLinkNotice.INCOMPLETE -> R.string.music_link_incomplete_metadata
        ExactMusicLinkNotice.PLAYER_NOT_READY -> R.string.music_link_player_not_ready
        ExactMusicLinkNotice.QUEUE_FULL -> R.string.music_link_queue_full
        ExactMusicLinkNotice.TIMEOUT -> R.string.music_link_timeout
        ExactMusicLinkNotice.CONNECTION -> R.string.music_link_connection_failed
        ExactMusicLinkNotice.REQUEST_FAILED -> R.string.music_link_request_failed
    }

@get:StringRes
internal val ExactMusicLinkNotice.stableMessage: Int
    get() = when (this) {
        ExactMusicLinkNotice.TIMEOUT -> R.string.error_timeout
        ExactMusicLinkNotice.CONNECTION -> R.string.error_no_internet
        ExactMusicLinkNotice.REQUEST_FAILED -> R.string.music_link_incomplete_metadata
        else -> message
    }

internal val ExactMusicLinkNoticeSaver = Saver<ExactMusicLinkNoticeState, String>(
    save = { it.savedCategory() },
    restore = { ExactMusicLinkNoticeState.restore(it) },
)

internal val LocalExactMusicLinkNotice =
    staticCompositionLocalOf<ExactMusicLinkNoticeState?> { null }

@Composable
internal fun ExactMusicLinkNoticeDialog(state: ExactMusicLinkNoticeState) {
    val result by state.visibleFlow.collectAsState()
    val visible = result ?: return
    AlertDialog(
        onDismissRequest = state::dismiss,
        text = { Text(stringResource(visible.message)) },
        confirmButton = {
            TextButton(onClick = state::dismiss) { Text(stringResource(android.R.string.ok)) }
        },
        properties = DialogProperties(dismissOnClickOutside = false),
    )
}
