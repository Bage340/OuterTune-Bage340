package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSourcePolicyTest {
    @Test
    fun boundedCompleteBytesCanWinOverAShorterExternalCandidateForTheSameItem() {
        assertTrue(preferBoundedDownloadOverPhysical(8_844, 51_244, 0, -1))
        assertTrue(preferBoundedDownloadOverPhysical(8_844, 51_244, 9_000, 42_244))
    }

    @Test
    fun unknownEqualLongerOrOutOfRangePhysicalComparisonsDoNotReorderPlayback() {
        assertFalse(preferBoundedDownloadOverPhysical(null, 51_244, 0, -1))
        assertFalse(preferBoundedDownloadOverPhysical(0, 51_244, 0, -1))
        assertFalse(preferBoundedDownloadOverPhysical(51_244, 51_244, 0, -1))
        assertFalse(preferBoundedDownloadOverPhysical(70_000, 51_244, 0, -1))
        assertFalse(preferBoundedDownloadOverPhysical(8_844, 51_244, 51_244, -1))
        assertFalse(preferBoundedDownloadOverPhysical(8_844, 51_244, -1, -1))
        assertFalse(preferBoundedDownloadOverPhysical(8_844, 51_244, 9_000, 42_245))
        assertFalse(preferBoundedDownloadOverPhysical(8_844, 51_244, 0, Long.MAX_VALUE))
    }

    @Test
    fun cacheReaderMustKnowItsOwnFiniteEndWithoutContradictoryRepresentationLengths() {
        assertTrue(canUseBoundedDownloadLength(51_244, 51_244, 51_244, -1))
        assertTrue(canUseBoundedDownloadLength(51_244, 51_244, -1, 51_244))
        assertFalse(canUseBoundedDownloadLength(51_244, -1, 51_244, 51_244))
        assertFalse(canUseBoundedDownloadLength(51_244, 51_244, 8_844, -1))
        assertFalse(canUseBoundedDownloadLength(51_244, 51_244, -1, 8_844))
        assertFalse(canUseBoundedDownloadLength(-1, -1, -1, -1))
    }

    @Test
    fun physicalCustomDownloadWinsOverEveryOtherSource() {
        assertEquals(
            PlaybackSourceKind.CUSTOM_DOWNLOAD,
            selectPlaybackSourceKind(
                customDownloadFound = true,
                databaseFileFound = true,
                downloadCacheHit = true,
                playerCacheHit = true,
            )
        )
    }

    @Test
    fun hydratedDatabaseFileWinsOverStaleQueueAndCaches() {
        assertEquals(
            PlaybackSourceKind.DATABASE_FILE,
            selectPlaybackSourceKind(
                customDownloadFound = false,
                databaseFileFound = true,
                downloadCacheHit = true,
                playerCacheHit = true,
            )
        )
    }

    @Test
    fun completedDownloadCacheAvoidsRemoteResolution() {
        assertEquals(
            PlaybackSourceKind.DOWNLOAD_CACHE,
            selectPlaybackSourceKind(
                customDownloadFound = false,
                databaseFileFound = false,
                downloadCacheHit = true,
                playerCacheHit = false,
            )
        )
    }

    @Test
    fun partialDownloadCacheDoesNotAvoidRemoteResolution() {
        assertEquals(
            PlaybackSourceKind.REMOTE,
            selectPlaybackSourceKind(
                customDownloadFound = false,
                databaseFileFound = false,
                downloadCacheHit = false,
                playerCacheHit = false,
            )
        )
    }

    @Test
    fun remoteIsChosenOnlyWhenNoLocalOrCachedSourceExists() {
        assertEquals(
            PlaybackSourceKind.REMOTE,
            selectPlaybackSourceKind(
                customDownloadFound = false,
                databaseFileFound = false,
                downloadCacheHit = false,
                playerCacheHit = false,
            )
        )
    }
}
