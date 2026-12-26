package com.dd3boh.outertune.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadCacheWitnessTest {
    @get:Rule val folder = TemporaryFolder()

    private fun span(name: String, start: Long, content: String) =
        WitnessSpan(start, content.length.toLong(), folder.newFile(name).apply { writeText(content) })

    @Test
    fun fullCoverageDigestDoesNotDependOnPhysicalSpanSplit() = runBlocking {
        val unsplit = WitnessCacheSnapshot(6, listOf(span("a", 0, "abcdef")))
        val split = WitnessCacheSnapshot(6, listOf(span("c", 2, "cdef"), span("b", 0, "ab")))
        val first = inspectCachedDownload(folder.root, { unsplit }) as DownloadCacheWitness.Coverage
        val second = inspectCachedDownload(folder.root, { split })
        assertTrue(first.complete)
        assertEquals(6L, first.bytes)
        assertEquals(1, first.rangeCount)
        assertEquals(64, first.digest.length)
        assertEquals(first, second)
    }

    @Test
    fun completeLogicalPrefixMatchesSplitSurplusAndIgnoresWhollyTrailingSpans() = runBlocking {
        val reference = WitnessCacheSnapshot(8, listOf(span("exact-bound", 0, "abcdefgh")))
        val head = span("split-bound", 0, "abc")
        val extended = span("physical-bound", 3, "defgh-SURPLUS")
        val outside = span("outside-bound", 20, "unchanged")
        val expected = inspectCachedDownload(folder.root, { reference }, maxBytes = 8)
        val actual = inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(8, listOf(outside, extended, head))
        }, maxBytes = 8)
        assertTrue(expected is DownloadCacheWitness.Coverage && expected.complete)
        assertEquals(expected, actual)
        assertEquals("defgh-SURPLUS", extended.file.readText())
        assertEquals("unchanged", outside.file.readText())
        val outsideNoFile = outside.copy(file = folder.root.resolve("must-not-open-this-outside-span"))
        assertEquals(actual, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(8, listOf(head, extended, outsideNoFile))
        }, maxBytes = 8))
        assertEquals(DownloadCacheWitness.Unverified.UNKNOWN, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(8, listOf(outsideNoFile))
        }))
    }

    @Test
    fun partialFinalSpanDoesNotFillAnInteriorGapOrCountUnverifiedBytes() = runBlocking {
        val head = span("head-bound", 0, "ab")
        val physical = span("large-last-bound", 8, "ijTRAIL")
        val exact = span("trimmed-last-bound", 8, "ij")
        val expected = inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(10, listOf(head, exact))
        }, maxBytes = 4) as DownloadCacheWitness.Coverage
        assertEquals(4L, expected.bytes)
        assertEquals(2, expected.rangeCount)
        assertFalse(expected.complete)
        assertEquals(expected, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(10, listOf(head, physical))
        }, maxBytes = 4))
        assertEquals(DownloadCacheWitness.Unverified.LIMIT, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(10, listOf(head, physical))
        }, maxBytes = 3))
    }

    @Test
    fun mediaEndAndBatchedSpanArithmeticRejectIncompatibleBounds() {
        assertEquals(null, consistentDownloadCacheEnd(8, 8, 9))
        assertEquals(null, consistentDownloadCacheEnd(0, 8, 8))
        assertEquals(8L, consistentDownloadCacheEnd(-1, 8, 8))
        assertEquals(8L, consistentDownloadCacheEnd(8, -1, -1))
        assertEquals(8L, confirmedDownloadSpanLength(8, 0, 10))
        assertEquals(null, confirmedDownloadSpanLength(8, 8, 10))
        assertEquals(null, confirmedDownloadSpanLength(Long.MAX_VALUE, Long.MAX_VALUE - 1, 2))
    }

    @Test
    fun observedFileReplacementInTheClippedSpanDoesNotCertifyTheOldView() = runBlocking {
        val partial = span("changing-last-bound", 4, "efghTRAIL")
        val snapshot = WitnessCacheSnapshot(8, listOf(partial))
        var reads = 0
        assertEquals(DownloadCacheWitness.Unverified.UNSTABLE, inspectCachedDownload(folder.root, {
            if (++reads == 2) partial.file.writeText("efghTRAILchanged")
            snapshot
        }))
        assertEquals("efghTRAILchanged", partial.file.readText())
    }

    @Test
    fun partialDigestIncludesHolesAndPayloadChanges() = runBlocking {
        val a = span("a", 0, "ab")
        val b = span("b", 4, "ef")
        val partial = WitnessCacheSnapshot(6, listOf(a, b))
        val first = inspectCachedDownload(folder.root, { partial }) as DownloadCacheWitness.Coverage
        val moved = inspectCachedDownload(folder.root, {
            partial.copy(spans = listOf(a, b.copy(offset = 3)))
        }) as DownloadCacheWitness.Coverage
        b.file.writeText("cd")
        val modified = inspectCachedDownload(folder.root, { partial }) as DownloadCacheWitness.Coverage
        assertFalse(first.complete)
        assertEquals(4L, first.bytes)
        assertEquals(2, first.rangeCount)
        assertNotEquals(first.digest, moved.digest)
        assertNotEquals(first.digest, modified.digest)
    }

    @Test
    fun missingTruncatedAndChangingFilesFailClosed() = runBlocking {
        val a = span("a", 0, "abc")
        val snapshot = WitnessCacheSnapshot(3, listOf(a))
        var reads = 0
        assertEquals(DownloadCacheWitness.Unverified.UNSTABLE, inspectCachedDownload(folder.root, {
            if (++reads == 2) {
                a.file.writeText("x")
            }
            snapshot
        }))
        assertEquals(DownloadCacheWitness.Unverified.UNSTABLE, inspectCachedDownload(folder.root, { snapshot }))
        assertTrue(a.file.delete())
        assertEquals(DownloadCacheWitness.Unverified.UNSTABLE, inspectCachedDownload(folder.root, { snapshot }))
    }

    @Test
    fun staleAndChangedSnapshotsDoNotReturnDigest() = runBlocking {
        val a = span("a", 0, "abc")
        val snapshot = WitnessCacheSnapshot(3, listOf(a))
        var calls = 0
        assertEquals(DownloadCacheWitness.Unverified.UNKNOWN, inspectCachedDownload(folder.root, { null }))
        assertEquals(DownloadCacheWitness.Unverified.UNSTABLE, inspectCachedDownload(folder.root, {
            if (++calls == 1) snapshot else null
        }))
        calls = 0
        assertEquals(DownloadCacheWitness.Unverified.UNSTABLE, inspectCachedDownload(folder.root, {
            if (++calls == 1) snapshot else snapshot.copy(spans = listOf(a.copy(lastTouch = 1)))
        }))
    }

    @Test
    fun invalidBoundsAndOverlapAreUnknownAndLimitsFailBeforeScanning() = runBlocking {
        val a = span("a", 0, "abc")
        val b = span("b", 2, "de")
        assertEquals(DownloadCacheWitness.Unverified.UNKNOWN, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(5, listOf(a, b))
        }))
        assertEquals(DownloadCacheWitness.Unverified.UNKNOWN, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(Long.MAX_VALUE, listOf(a.copy(offset = Long.MAX_VALUE - 1)))
        }))
        assertEquals(DownloadCacheWitness.Unverified.LIMIT, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(3, listOf(a))
        }, maxBytes = 2))
        assertEquals(DownloadCacheWitness.Unverified.LIMIT, inspectCachedDownload(folder.root, {
            WitnessCacheSnapshot(3, emptyList(), tooManySpans = true)
        }))
    }

    @Test
    fun cancellationDoesNotReturnAResult() = runBlocking {
        val a = span("a", 0, "abc")
        val job = launch {
            val context = currentCoroutineContext()
            try {
                inspectCachedDownload(folder.root, {
                    context.cancel()
                    WitnessCacheSnapshot(3, listOf(a))
                })
                fail("Cancellation must be propagated")
            } catch (_: CancellationException) {
                // There must not be a digest or an error result.
            }
        }
        job.join()
        assertTrue(job.isCancelled)
    }
}
