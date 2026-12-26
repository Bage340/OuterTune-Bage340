package com.dd3boh.outertune.playback

import androidx.media3.common.PlaybackException

/** Only allow the existing Retry button to operate on the exact rendered error and occurrence. */
internal class ExistingPlaybackRetryOwner(
    val error: PlaybackException,
    private val revision: Long,
    private val board: Any,
    private val selectionRevision: Long,
    private val occurrence: PlaybackSeekWindow,
    private val playIntent: Boolean,
) {
    fun permits(errorNow: PlaybackException?, revisionNow: Long, boardNow: Any,
                selectionRevisionNow: Long, occurrenceNow: PlaybackSeekWindow?, playIntentNow: Boolean): Boolean =
        errorNow === error && revisionNow == revision && boardNow === board &&
            selectionRevisionNow == selectionRevision && occurrenceNow == occurrence && playIntentNow == playIntent
}

/** The existing details surface may show/copy only neutral exact machine code, never an exception trace or message. */
internal fun safeExistingPlaybackDetails(error: PlaybackException, versionName: String, versionCode: Int): String =
    "OuterTune $versionName ($versionCode)\nPlayback error code: ${error.errorCode}"
