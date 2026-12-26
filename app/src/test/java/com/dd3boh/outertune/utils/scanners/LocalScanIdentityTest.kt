package com.dd3boh.outertune.utils.scanners

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalScanIdentityTest {
    @get:Rule val folder = TemporaryFolder()

    private data class Entry(
        val id: String,
        val path: String?,
        val title: String = "Shared title",
        val artist: String = "Shared artist",
    )

    private val a = Entry("saved-a", "/Music/A/shared.wav")
    private val b = Entry("new-b", "/Music/B/shared.wav")
    private val c = Entry("new-c", "/Music/C/shared.wav")

    private fun plan(
        discoveries: List<Entry>,
        stored: List<Entry> = listOf(a),
        strict: Boolean = false,
        relocate: Boolean = true,
        presence: (String) -> ScanFilePresence = { ScanFilePresence.UNKNOWN },
        checkpoint: () -> Unit = {},
    ): List<ScanIdentityWrite<Entry, Entry>> {
        fun sameTags(first: Entry, second: Entry): Boolean =
            first.title == second.title && first.artist == second.artist
        return planScanIdentityWrites(
            discoveries, stored, Entry::path, Entry::path, Entry::title, Entry::title,
            ::sameTags, ::sameTags, strict, relocate, presence, checkpoint,
        )
    }

    @Test
    fun occupiedStoredPathCannotBeReboundByQuickDelta() {
        val writes = plan(listOf(b), presence = { path ->
            assertEquals(a.path, path)
            ScanFilePresence.PRESENT
        })
        assertTrue(writes.isEmpty())
    }

    @Test
    fun fullScanReservesExactMatchEvenWhenCopyArrivesFirst() {
        val discoveredA = a.copy(id = "fresh-a")
        for (discovered in listOf(listOf(b, discoveredA), listOf(discoveredA, b))) {
            val writes = plan(discovered, presence = { error("An exact scanned path is already positive") })
            assertEquals(listOf(ScanIdentityWrite(discoveredA, a)), writes)
        }
    }

    @Test
    fun looseScanKeepsBothEstablishedExactIdsAndOneDiscoveryPerPath() {
        val oldB = b.copy(id = "saved-b")
        val duplicateHistoricalA = a.copy(id = "old-duplicate-id")
        val writes = plan(listOf(b, a, b.copy(id = "duplicate-observation")), listOf(a, duplicateHistoricalA, oldB))
        assertEquals(listOf(ScanIdentityWrite(b, oldB), ScanIdentityWrite(a, a)), writes)
    }

    @Test
    fun strictPathsAdmitDistinctAudioAndNeverAskToRelocateAnOldRow() {
        val writes = plan(listOf(b, a), strict = true, presence = { error("strict mode never probes metadata matches") })
        assertEquals(listOf(ScanIdentityWrite(b, null), ScanIdentityWrite(a, a)), writes)
    }

    @Test
    fun uniqueProvedMissingScopedPathKeepsSavedIdentityDuringMove() {
        val inspected = mutableListOf<String>()
        val writes = plan(listOf(b), presence = { path ->
            inspected.add(path)
            ScanFilePresence.MISSING
        })
        assertEquals(listOf(a.path), inspected)
        assertEquals(listOf(ScanIdentityWrite(b, a, relocates = true)), writes)
    }

    @Test
    fun unknownScopeOrProviderAbsenceNeverTransfersAnExistingId() {
        val unknown = plan(listOf(b), presence = { ScanFilePresence.UNKNOWN }).single()
        val providerMissing = plan(listOf(b), relocate = false, presence = { ScanFilePresence.MISSING }).single()
        for (write in listOf(unknown, providerMissing)) {
            assertEquals(b, write.discovery)
            assertNull(write.existing)
            assertFalse(write.relocates)
        }
    }

    @Test
    fun ambiguousOldOrNewCandidatesCannotTransferSavedLinks() {
        val missing: (String) -> ScanFilePresence = { ScanFilePresence.MISSING }
        val alsoOld = a.copy(id = "also-old", path = "/Music/old/other.wav")
        for (writes in listOf(
            plan(listOf(b, c), presence = missing),
            plan(listOf(b), stored = listOf(a, alsoOld), presence = missing),
            plan(listOf(b), stored = listOf(a, a.copy(id = "same-path-other-tags", artist = "Another artist")), presence = missing),
        )) {
            assertEquals(listOf(ScanIdentityWrite(b, null)), writes)
        }
    }

    @Test
    fun anExistingSongOfTheSameTitleButDifferentArtistDoesNotHideTheNewFile() {
        val writes = plan(listOf(b), stored = listOf(a.copy(artist = "Different artist")),
            presence = { error("metadata predicates must qualify the candidate") })
        assertEquals(listOf(ScanIdentityWrite(b, null)), writes)
    }

    @Test
    fun cancellationDuringPlanningStopsBeforeWritesCanEscape() {
        var callbacks = 0
        assertThrows(IllegalStateException::class.java) {
            plan(listOf(b, c), checkpoint = {
                if (++callbacks == 4) error("canceled")
            })
        }
        assertEquals(4, callbacks)
    }

    @Test
    fun absenceRequiresAReadableParentAndANamedAbsoluteChild() {
        val parent = folder.newFolder("permitted")
        val existing = File(parent, "Owned.wav").also { it.writeBytes(byteArrayOf(1)) }
        val removed = File(parent, "Removed.wav")
        val unavailable = File(parent, "unavailable/Missing.wav")
        val throughParent = File(parent, "../NotInPermitted.wav")
        assertEquals(ScanFilePresence.PRESENT, observeScanFile(existing.absolutePath, checkMissing = false))
        assertEquals(ScanFilePresence.PRESENT, observeScanFile(existing.absolutePath))
        assertEquals(ScanFilePresence.MISSING, observeScanFile(removed.absolutePath))
        assertEquals(ScanFilePresence.UNKNOWN, observeScanFile(removed.absolutePath, checkMissing = false))
        assertEquals(ScanFilePresence.UNKNOWN, observeScanFile(unavailable.absolutePath))
        assertEquals(ScanFilePresence.UNKNOWN, observeScanFile(throughParent.absolutePath))
        assertEquals(ScanFilePresence.UNKNOWN, observeScanFile("relative.wav"))
    }
}
