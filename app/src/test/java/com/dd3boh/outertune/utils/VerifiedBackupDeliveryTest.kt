package com.dd3boh.outertune.utils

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
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class VerifiedBackupDeliveryTest {
    private val payload = ByteArray(72_019) { index -> (index * 59 + (index ushr 4)).toByte() }

    @Test
    fun rereadsExactlyTheCompletedArchiveOnceAndKeepsItsFormat() = runBlocking {
        val output = ClosedBuffer()
        var opens = 0
        val observed = writeAndVerifyBackup(
            openOutput = { output },
            openReadback = {
                assertTrue(output.wasClosed)
                opens++
                ByteArrayInputStream(output.toByteArray())
            },
            writeArchive = ::archive,
        )
        assertEquals(BackupReadback.VERIFIED, observed)
        assertEquals(1, opens)
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zipped ->
            assertEquals("song.db", zipped.nextEntry.name)
            assertArrayEquals(payload, zipped.readBytes())
            assertEquals("settings.preferences_pb", zipped.nextEntry.name)
            assertArrayEquals(byteArrayOf(1, 7, 9), zipped.readBytes())
            assertEquals(null, zipped.nextEntry)
        }
    }

    @Test
    fun shorterDifferentOrOverlongAcceptedCopiesAreNotVerified() = runBlocking {
        val edits: List<(ByteArray) -> ByteArray> = listOf(
            { it.copyOf(it.size - 1) },
            { it.copyOf().apply { this[this.lastIndex] = (this.last().toInt() xor 2).toByte() } },
            { it + byteArrayOf(1) },
        )
        for (different in edits) {
            val (outcome, reads) = roundTrip { ByteArrayInputStream(different(it)) }
            assertEquals(BackupReadback.DIFFERENT, outcome)
            assertEquals(1, reads)
        }
    }

    @Test
    fun missingDeniedOrInterruptedReadbackNeverReportsSuccess() = runBlocking {
        val providers: List<(ByteArray) -> InputStream?> = listOf(
            { null },
            { throw SecurityException("Owned provider fixture") },
            { ByteArrayInputStream(it.copyOf()).let { bytes ->
                object : InputStream() {
                    override fun read(): Int = bytes.read()
                    override fun read(b: ByteArray, off: Int, len: Int): Int = throw IOException("Owned incomplete read")
                }
            } },
            { object : ByteArrayInputStream(it) {
                override fun close() { throw IOException("Owned failed close") }
            } },
        )
        for (provider in providers) {
            val (outcome, reads) = roundTrip(provider)
            assertEquals(BackupReadback.UNAVAILABLE, outcome)
            assertEquals(1, reads)
        }
    }

    @Test
    fun aFailedWriteNeverOpensTheOutputForVerification() = runBlocking {
        var opens = 0
        val output = object : ByteArrayOutputStream() {
            override fun close() { throw IOException("Owned failed write completion") }
        }
        val error = runCatching {
            writeAndVerifyBackup(
                openOutput = { output },
                openReadback = { opens++; null },
                writeArchive = ::archive,
            )
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(0, opens)
    }

    @Test
    fun cancellationIsNotReducedToAnUnverifiedFile() = runBlocking {
        val result = runCatching { roundTrip { throw CancellationException("Owned cancellation") } }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    private suspend fun roundTrip(provider: (ByteArray) -> InputStream?): Pair<BackupReadback, Int> {
        val output = ClosedBuffer()
        var opens = 0
        val result = writeAndVerifyBackup(
            openOutput = { output },
            openReadback = {
                assertTrue(output.wasClosed)
                opens++
                provider(output.toByteArray())
            },
            writeArchive = ::archive,
        )
        return result to opens
    }

    private fun archive(output: ZipOutputStream) {
        output.putNextEntry(ZipEntry("song.db"))
        output.write(payload)
        output.closeEntry()
        output.putNextEntry(ZipEntry("settings.preferences_pb"))
        output.write(byteArrayOf(1, 7, 9))
        output.closeEntry()
    }

    private class ClosedBuffer : ByteArrayOutputStream() {
        var wasClosed = false
            private set
        override fun close() {
            wasClosed = true
            super.close()
        }
    }
}
