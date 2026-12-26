package com.dd3boh.outertune.transfer

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

internal suspend fun readBoundedDocument(input: InputStream?): ByteArray {
    if (input == null) throw IOException("Unable to open the selected document")
    val readContext = currentCoroutineContext()
    input.use { stream ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var zeroReads = 0
        while (true) {
            readContext.ensureActive()
            val count = stream.read(buffer, 0, minOf(buffer.size, TransferLimits.MAX_BYTES + 1 - output.size()))
            readContext.ensureActive()
            if (count < 0) break
            if (count == 0) {
                if (++zeroReads >= 3) throw IOException("Selected document did not provide data")
                continue
            }
            zeroReads = 0
            output.write(buffer, 0, count)
            if (output.size() > TransferLimits.MAX_BYTES) throw TransferException("Import exceeds size limit")
        }
        return output.toByteArray()
    }
}

internal fun detectTransferFormat(name: String?, mime: String?, bytes: ByteArray): TransferFormat {
    val start = bytes.take(128).toByteArray().toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
    if (start.startsWith("#EXTM3U")) return TransferFormat.M3U8
    if (start.startsWith("{")) return TransferFormat.JSON
    if (start.startsWith("schemaVersion,kind,")) return TransferFormat.CSV
    when (name?.substringAfterLast('.', "")?.lowercase()) {
        "json" -> return TransferFormat.JSON
        "csv" -> return TransferFormat.CSV
        "m3u", "m3u8" -> return TransferFormat.M3U8
    }
    return when (mime?.lowercase()) {
        "application/json", "text/json" -> TransferFormat.JSON
        "text/csv", "application/csv" -> TransferFormat.CSV
        "audio/x-mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-m3u", "application/vnd.apple.mpegurl" -> TransferFormat.M3U8
        else -> throw TransferException("Unrecognized import format")
    }
}
