package com.dd3boh.outertune.transfer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal enum class ExportReadback { VERIFIED, UNAVAILABLE, DIFFERENT }

private const val EXPORT_CHECK_BUFFER_BYTES = 16 * 1024

/** Check the same user-selected document once. Do not copy, replace or retry it. */
internal suspend fun writeAndVerifyLibraryExport(
    bytes: ByteArray,
    openOutput: () -> OutputStream?,
    openReadback: () -> InputStream?,
): ExportReadback {
    if (bytes.isEmpty()) throw IOException("Export has no encoded content")
    val owner = currentCoroutineContext()
    owner.ensureActive()
    val output = openOutput() ?: throw IOException("Unable to open the selected export document")
    output.use { stream ->
        var offset = 0
        while (offset < bytes.size) {
            owner.ensureActive()
            val count = minOf(EXPORT_CHECK_BUFFER_BYTES, bytes.size - offset)
            stream.write(bytes, offset, count)
            offset += count
        }
    }
    // A provider can accept writes and expose different bytes after the file closes.
    owner.ensureActive()
    return try {
        val input = openReadback() ?: return ExportReadback.UNAVAILABLE.also { owner.ensureActive() }
        val buffer = ByteArray(minOf(EXPORT_CHECK_BUFFER_BYTES, bytes.size))
        input.use { stream ->
            var offset = 0
            while (offset < bytes.size) {
                owner.ensureActive()
                val count = stream.read(buffer, 0, minOf(buffer.size, bytes.size - offset))
                if (count < 0) return@use ExportReadback.DIFFERENT
                if (count == 0) return@use ExportReadback.UNAVAILABLE
                for (i in 0 until count) {
                    if (buffer[i] != bytes[offset + i]) return@use ExportReadback.DIFFERENT
                }
                offset += count
            }
            owner.ensureActive()
            if (stream.read() == -1) ExportReadback.VERIFIED else ExportReadback.DIFFERENT
        }.also { owner.ensureActive() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        owner.ensureActive()
        when (failure) {
            is IOException, is SecurityException, is IllegalStateException, is IllegalArgumentException -> ExportReadback.UNAVAILABLE
            else -> throw failure
        }
    }
}
