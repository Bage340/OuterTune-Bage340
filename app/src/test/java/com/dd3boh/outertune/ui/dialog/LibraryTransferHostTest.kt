package com.dd3boh.outertune.ui.dialog

import com.dd3boh.outertune.transfer.detectTransferFormat
import com.dd3boh.outertune.transfer.readBoundedDocument

import com.dd3boh.outertune.transfer.TransferException
import com.dd3boh.outertune.transfer.TransferFormat
import com.dd3boh.outertune.transfer.TransferLimits
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class LibraryTransferHostTest {
    @Test
    fun contentHeaderTakesPrecedenceOverMisleadingFileName() {
        assertEquals(
            TransferFormat.M3U8,
            detectTransferFormat("playlist.json", "application/json", "#EXTM3U\n".toByteArray()),
        )
        assertEquals(
            TransferFormat.CSV,
            detectTransferFormat(null, null, "schemaVersion,kind,playlistId\n".toByteArray()),
        )
    }

    @Test
    fun filenameAndMimeProvideFallbacks() {
        assertEquals(TransferFormat.JSON, detectTransferFormat("library.JSON", null, byteArrayOf()))
        assertEquals(TransferFormat.CSV, detectTransferFormat(null, "text/csv", byteArrayOf()))
        assertThrows(TransferException::class.java) { detectTransferFormat(null, null, byteArrayOf()) }
    }

    @Test
    fun readRejectsBytesBeyondLimitBeforeParsing() {
        val allowed = ByteArray(TransferLimits.MAX_BYTES)
        assertArrayEquals(allowed, runBlocking { readBoundedDocument(ByteArrayInputStream(allowed)) })
        assertThrows(TransferException::class.java) {
            runBlocking { readBoundedDocument(ByteArrayInputStream(ByteArray(TransferLimits.MAX_BYTES + 1))) }
        }
    }

    @Test
    fun readRejectsProviderThatNeverMakesProgress() {
        val stalled = object : InputStream() {
            override fun read(): Int = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
        }
        assertThrows(IOException::class.java) { runBlocking { readBoundedDocument(stalled) } }
    }

    @Test
    fun cancelDuringReadClosesSelectedDocumentAndDoesNotPassLateBytesToParser() = runBlocking {
        var reads = 0
        var closed = false
        var returnedToCaller = false
        val reading = launch {
            val owner = coroutineContext
            val document = object : InputStream() {
                override fun read(): Int = error("Expected buffered read")
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (++reads != 1) return -1
                    owner.cancel()
                    buffer[offset] = 1
                    return 1
                }

                override fun close() {
                    closed = true
                }
            }
            readBoundedDocument(document)
            returnedToCaller = true
        }
        reading.join()

        assertTrue(reading.isCancelled)
        assertTrue(closed)
        assertEquals(1, reads)
        assertFalse(returnedToCaller)
    }
}
