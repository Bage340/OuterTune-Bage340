package com.dd3boh.outertune.playback

internal enum class ExactLinkQueueFailure(val logCode: String) {
    CAPACITY("capacity"),
    NOT_READY("player_not_ready"),
}
