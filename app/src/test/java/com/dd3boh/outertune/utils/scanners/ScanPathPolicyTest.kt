package com.dd3boh.outertune.utils.scanners

import androidx.documentfile.provider.DocumentFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ScanPathPolicyTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun directoryBoundaryDoesNotMatchSimilarlyNamedSibling() {
        assertTrue(isWithinScanDirectory("/storage/Music/song.flac", "/storage/Music/"))
        assertTrue(isWithinScanDirectory("/storage/Music", "/storage/Music"))
        assertFalse(isWithinScanDirectory("/storage/Music2/song.flac", "/storage/Music"))
        assertFalse(isWithinScanDirectory("/storage/song.flac", ""))
    }

    @Test
    fun emptyMediaStoreRootsQueryAllMusicWithoutDanglingParenthesis() {
        val query = mediaStoreScanSelection(emptyList())
        assertEquals("is_music != 0", query.selection)
        assertTrue(query.arguments.isEmpty())
    }

    @Test
    fun mediaStorePathsAreBoundAndWildcardsAreLiteral() {
        val query = mediaStoreScanSelection(listOf("/storage/Music_100%", "/storage/O'Brien"))
        assertEquals("is_music != 0 AND (_data LIKE ? ESCAPE '\\' OR _data LIKE ? ESCAPE '\\')", query.selection)
        assertEquals(listOf("/storage/Music\\_100\\%/%", "/storage/O'Brien/%"), query.arguments)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidConfiguredRootCannotBecomeAnUnrestrictedQuery() {
        mediaStoreScanSelection(listOf(""))
    }

    @Test
    fun tagLibWithoutRootsCannotStartButMediaStoreCan() {
        assertFalse(shouldScanLocalFiles(false, " \n "))
        assertTrue(shouldScanLocalFiles(true, ""))
        assertTrue(shouldScanLocalFiles(false, "content://provider/tree/music"))
    }

    @Test(expected = IOException::class)
    fun missingProviderResultAbortsInsteadOfRepresentingAnEmptyLibrary() {
        requireScanResult<List<String>>(null, "music query")
    }

    @Test
    fun successfulEmptyProviderResultRemainsValid() {
        assertTrue(requireScanResult(emptyList<String>(), "music query").isEmpty())
    }

    @Test
    fun emptyScanCannotReconcileAnExistingLocalLibrary() {
        assertFalse(shouldReconcileScan(resultCount = 0, existingLocalSongCount = 1))
        assertTrue(shouldReconcileScan(resultCount = 0, existingLocalSongCount = 0))
        assertTrue(shouldReconcileScan(resultCount = 1, existingLocalSongCount = 3))
    }

    @Test(expected = ScannerAbortException::class)
    fun emptyTagLibEnumerationAbortsBeforeExistingSongsCanBeDisabled() {
        requireSafeReconciliation(
            resultCount = 0,
            existingLocalSongCount = 12,
            source = "TagLib scan",
        )
    }

    @Test
    fun emptySelectedMediaStoreScopeDoesNotTreatOutsideSongsAsMissing() {
        assertTrue(mayFinishEmptyMediaStoreScope(
            0, listOf("/storage/Music/Selected/"), emptyList(),
            sequenceOf("/storage/Music/Elsewhere/keep.flac", "/storage/Music/SelectedSibling/keep.flac"),
        ))
    }

    @Test
    fun emptySelectedMediaStoreScopeWithAnInScopeOrUnlocatedSongStillFailsClosed() {
        val scope = listOf("/storage/Music/Selected")
        assertFalse(mayFinishEmptyMediaStoreScope(0, scope, emptyList(), sequenceOf("/storage/Music/Selected/old.flac")))
        assertFalse(mayFinishEmptyMediaStoreScope(0, scope, emptyList(), sequenceOf(null)))
        assertFalse(mayFinishEmptyMediaStoreScope(0, scope, emptyList(), sequenceOf(" ")))
        assertFalse(mayFinishEmptyMediaStoreScope(0, scope, emptyList(), sequenceOf("content://unresolved")))
    }

    @Test
    fun emptyExcludedFolderDoesNotCountButUnrestrictedIndexStillFailsClosed() {
        val scope = listOf("/storage/Music")
        val excluded = listOf("/storage/Music/Excluded")
        assertTrue(mayFinishEmptyMediaStoreScope(0, scope, excluded, sequenceOf("/storage/Music/Excluded/keep.flac")))
        assertFalse(mayFinishEmptyMediaStoreScope(0, emptyList(), excluded, sequenceOf("/storage/Music/Excluded/keep.flac")))
        assertFalse(mayFinishEmptyMediaStoreScope(1, scope, excluded, emptySequence()))
    }

    @Test
    fun missingSecondMediaStoreRootAbortsBeforeAPartialResultCanReconcile() {
        val availableRoot = temporaryFolder.newFolder("available")
        val unavailableRoot = temporaryFolder.newFolder("unavailable")
        assertTrue(unavailableRoot.delete())

        assertThrows(ScannerAbortException::class.java) {
            requireAvailableScanRoots(
                listOf(DocumentFile.fromFile(availableRoot), DocumentFile.fromFile(unavailableRoot))
            )
        }
    }
}
