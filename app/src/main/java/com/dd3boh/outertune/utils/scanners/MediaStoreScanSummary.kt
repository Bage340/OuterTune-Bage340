package com.dd3boh.outertune.utils.scanners

import com.dd3boh.outertune.db.MusicDatabase

internal data class MediaStoreScanSummary(val indexedEntries: Int, val newLibraryRows: Int) {
    init { require(newLibraryRows in 0..indexedEntries) }
}

/**
 * Measure the committed delta inside the existing scanner transaction; planned
 * writes, older rows and rows whose insert was ignored are not new tracks.
 */
internal suspend fun MusicDatabase.withMediaStoreScanSummary(
    indexedEntries: Int,
    reconcile: suspend MusicDatabase.() -> Unit,
): MediaStoreScanSummary = withScannerTransaction {
    val before = storedLocalSongCountForScanner()
    reconcile()
    MediaStoreScanSummary(indexedEntries, storedLocalSongCountForScanner() - before)
}
