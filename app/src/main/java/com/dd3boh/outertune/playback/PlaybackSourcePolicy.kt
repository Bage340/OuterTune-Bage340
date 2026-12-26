package com.dd3boh.outertune.playback

internal enum class PlaybackSourceKind {
    CUSTOM_DOWNLOAD,
    DATABASE_FILE,
    DOWNLOAD_CACHE,
    PLAYER_CACHE,
    MISSING_LOCAL,
    REMOTE,
}

/** A shorter file is not proof of corruption, but a bounded full source can play instead. */
internal fun preferBoundedDownloadOverPhysical(physicalBytes: Long?, cacheBytes: Long, position: Long, length: Long): Boolean =
    physicalBytes != null && physicalBytes > 0 && physicalBytes < cacheBytes && position in 0 until cacheBytes &&
        (length == -1L || (length > 0L && length <= cacheBytes - position))

internal fun selectPlaybackSourceKind(
    customDownloadFound: Boolean,
    databaseFileFound: Boolean,
    downloadCacheHit: Boolean,
    playerCacheHit: Boolean,
    isLocal: Boolean = false,
): PlaybackSourceKind = when {
    customDownloadFound -> PlaybackSourceKind.CUSTOM_DOWNLOAD
    databaseFileFound -> PlaybackSourceKind.DATABASE_FILE
    isLocal -> PlaybackSourceKind.MISSING_LOCAL
    downloadCacheHit -> PlaybackSourceKind.DOWNLOAD_CACHE
    playerCacheHit -> PlaybackSourceKind.PLAYER_CACHE
    else -> PlaybackSourceKind.REMOTE
}
