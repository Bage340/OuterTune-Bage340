package com.dd3boh.outertune.transfer

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.DataInputStream
import java.io.File

/**
 * Admission for the WAL accompanying the witnessed ArchiveTune FOSS 16.1.0 library
 * export (GPL-3.0 format reference: rukamori/ArchiveTune@210a0f4, BackupArchiveRepository).
 * Validate framing and durability only; Android SQLite owns reading the snapshot.
 * SQLite WAL format: https://sqlite.org/fileformat2.html#the_write_ahead_log
 */
internal object ArchiveTuneLibraryWal {
    private const val headerSize = 32
    private const val frameHeaderSize = 24
    private const val walVersion = 3_007_000

    suspend fun committedPageCount(database: File, wal: File, maxBytes: Int): Int {
        val dbHeader = ByteArray(100)
        database.inputStream().buffered().let { DataInputStream(it) }.use { it.readFully(dbHeader) }
        val rawSize = ((dbHeader[16].toInt() and 255) shl 8) or (dbHeader[17].toInt() and 255)
        val pageSize = if (rawSize == 1) 65_536 else rawSize
        require(pageSize in 512..65_536 && (pageSize and (pageSize - 1)) == 0)
        require(dbHeader[18] == 2.toByte() && dbHeader[19] == 2.toByte()) // write/read WAL mode
        require(dbHeader.intAt(60) == 41) // Exact format only, including the checkpointed base.
        require(database.length() in pageSize.toLong()..maxBytes.toLong() && database.length() % pageSize == 0L)
        val maxPages = maxBytes / pageSize
        val frameSize = frameHeaderSize + pageSize
        val size = wal.length()
        require(size in (headerSize + frameSize).toLong()..maxBytes.toLong() && (size - headerSize) % frameSize == 0L)
        val header = ByteArray(headerSize)
        val frame = ByteArray(frameSize)
        return DataInputStream(wal.inputStream().buffered()).use { input ->
            input.readFully(header)
            val little = when (header.intAt(0)) {
                0x377f0682 -> true
                0x377f0683 -> false
                else -> error("Invalid WAL format")
            }
            require(header.intAt(4) == walVersion && header.intAt(8) == pageSize)
            val checksum = RollingChecksum(little).apply { update(header, 0, 24) }
            require(checksum.matches(header, 24))
            val salt1 = header.intAt(16)
            val salt2 = header.intAt(20)
            var historicalTail = false
            var committedPages = 0
            var activeEndsInCommit = false
            repeat(((size - headerSize) / frameSize).toInt()) {
                currentCoroutineContext().ensureActive()
                input.readFully(frame)
                if (frame.intAt(8) != salt1 || frame.intAt(12) != salt2) {
                    // After SQLite resets a WAL, unused preallocated frames have the old salts.
                    // Only a contiguous live generation may precede such a tail.
                    historicalTail = true
                } else {
                    require(!historicalTail && frame.intAt(0) in 1..maxPages)
                    val commit = frame.intAt(4)
                    require(commit in 0..maxPages)
                    checksum.update(frame, 0, 8)
                    checksum.update(frame, frameHeaderSize, frameSize)
                    require(checksum.matches(frame, 16))
                    activeEndsInCommit = commit != 0
                    if (activeEndsInCommit) committedPages = commit
                }
            }
            require(committedPages > 0 && activeEndsInCommit && input.read() == -1)
            committedPages
        }
    }

    private fun ByteArray.intAt(i: Int): Int =
        ((this[i].toInt() and 255) shl 24) or ((this[i + 1].toInt() and 255) shl 16) or
            ((this[i + 2].toInt() and 255) shl 8) or (this[i + 3].toInt() and 255)

    private class RollingChecksum(private val little: Boolean) {
        private var first = 0
        private var second = 0

        fun update(bytes: ByteArray, start: Int, end: Int) {
            fun number(i: Int) = bytes.intAt(i).let { if (little) Integer.reverseBytes(it) else it }
            for (i in start until end step 8) {
                // SQLite performs unsigned addition modulo 2^32; JVM Int overflow is equivalent.
                first += number(i) + second
                second += number(i + 4) + first
            }
        }

        fun matches(bytes: ByteArray, start: Int): Boolean =
            first == bytes.intAt(start) && second == bytes.intAt(start + 4)
    }
}
