package com.dd3boh.outertune.transfer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class VerifiedLibraryExportTest {
    private val payload = ByteArray(59_923) { index -> (index * 37 + (index ushr 3)).toByte() }

    @Test
    fun closesTheOnlyWriteBeforeOpeningTheSameContentsOnceAndUsesSmallChunks() = runBlocking {
        val output = BoundedBuffer()
        var writes = 0
        var reads = 0
        var readClosed = false
        val result = writeAndVerifyLibraryExport(
            bytes = payload,
            openOutput = { writes++; output },
            openReadback = {
                assertTrue(output.wasClosed)
                reads++
                object : ByteArrayInputStream(output.toByteArray()) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                        super.read(buffer, offset, minOf(length, 509))
                    override fun close() { readClosed = true }
                }
            },
        )
        assertEquals(ExportReadback.VERIFIED, result)
        assertEquals(1, writes)
        assertEquals(1, reads)
        assertTrue(readClosed)
        assertTrue(output.largestChunk in 1..16_384)
        assertArrayEquals(payload, output.toByteArray())
    }

    @Test
    fun aPrefixChangedByteAndUnexpectedTailCannotBeReportedAsVerified() = runBlocking {
        val changed = payload.copyOf().also { it[16_384] = (it[16_384].toInt() xor 1).toByte() }
        val candidates = listOf(payload.copyOf(96), changed, payload + byteArrayOf(0))
        for (contents in candidates) {
            var reads = 0
            assertEquals(ExportReadback.DIFFERENT, writeAndVerifyLibraryExport(payload,
                openOutput = { BoundedBuffer() },
                openReadback = { reads++; ByteArrayInputStream(contents) },
            ))
            assertEquals(1, reads)
        }
    }

    @Test
    fun missingReadPermissionOrReadableStreamIsUnverifiedWithoutAnotherOpen() = runBlocking {
        val readers: List<() -> InputStream?> = listOf(
            { null },
            { throw SecurityException("no ordinary grant for reading") },
            { throw IOException("provider cannot reopen") },
            {
                object : InputStream() {
                    override fun read(): Int = 0
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
                }
            },
        )
        for (read in readers) {
            var opens = 0
            assertEquals(ExportReadback.UNAVAILABLE, writeAndVerifyLibraryExport(payload,
                openOutput = { BoundedBuffer() },
                openReadback = { opens++; read() },
            ))
            assertEquals(1, opens)
        }
    }

    @Test
    fun outputOpenOrCloseFailureDoesNotReadBackOrPretendTheWriteSucceeded() = runBlocking {
        val writers: List<() -> OutputStream?> = listOf(
            { null },
            {
                object : ByteArrayOutputStream() {
                    override fun close() { throw IOException("provider did not close the write") }
                }
            },
        )
        for (open in writers) {
            var reads = 0
            val error = runCatching { writeAndVerifyLibraryExport(payload, open, { reads++; null }) }.exceptionOrNull()
            assertTrue(error is IOException)
            assertEquals(0, reads)
        }
    }

    @Test
    fun cancellationDuringReadIsNotConvertedToAnUnverifiedSuccess() = runBlocking {
        val interrupted = CancellationException("user left owned operation")
        val error = runCatching {
            writeAndVerifyLibraryExport(payload, { BoundedBuffer() }, {
                object : InputStream() {
                    override fun read(): Int = throw interrupted
                }
            })
        }.exceptionOrNull()
        assertTrue(error === interrupted)
    }

    @Test
    fun emptyEncodingNeverOpensAnOutputOrReadback() = runBlocking {
        var opens = 0
        val error = runCatching {
            writeAndVerifyLibraryExport(byteArrayOf(), { opens++; BoundedBuffer() }, { opens++; null })
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(0, opens)
    }

    private class BoundedBuffer : ByteArrayOutputStream() {
        var wasClosed = false
            private set
        var largestChunk = 0
            private set
        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            largestChunk = maxOf(largestChunk, length)
            super.write(buffer, offset, length)
        }
        override fun close() { wasClosed = true; super.close() }
    }
}
