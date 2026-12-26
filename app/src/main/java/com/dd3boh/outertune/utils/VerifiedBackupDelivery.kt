package com.dd3boh.outertune.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipOutputStream

internal enum class BackupReadback { VERIFIED, UNAVAILABLE, DIFFERENT }

/** The caller owns the SAF URI. Verify that same document without storing a second archive. */
internal suspend fun writeAndVerifyBackup(
    openOutput: () -> OutputStream?,
    openReadback: () -> InputStream?,
    writeArchive: suspend (ZipOutputStream) -> Unit,
): BackupReadback {
    val context = currentCoroutineContext()
    context.ensureActive()
    val destination = ArchiveDigestOutput(requireBackupOutputStream(openOutput())) { context.ensureActive() }
    ZipOutputStream(destination.buffered()).use { archive -> writeArchive(archive) }
    context.ensureActive()
    if (destination.bytesWritten <= 0L) throw IOException("Backup archive is empty")

    val expected = destination.finishDigest()
    return try {
        val stream = openReadback() ?: return BackupReadback.UNAVAILABLE
        val readDigest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        stream.use { input ->
            var remaining = destination.bytesWritten
            while (remaining > 0) {
                context.ensureActive()
                val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (count < 0) return@use BackupReadback.DIFFERENT
                if (count == 0) return@use BackupReadback.UNAVAILABLE
                readDigest.update(buffer, 0, count)
                remaining -= count
            }
            context.ensureActive()
            if (input.read() == -1 && readDigest.digest().contentEquals(expected)) BackupReadback.VERIFIED
            else BackupReadback.DIFFERENT
        }.also { context.ensureActive() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        context.ensureActive()
        BackupReadback.UNAVAILABLE
    } catch (_: SecurityException) {
        context.ensureActive()
        BackupReadback.UNAVAILABLE
    } catch (_: IllegalStateException) {
        context.ensureActive()
        BackupReadback.UNAVAILABLE
    } catch (_: IllegalArgumentException) {
        context.ensureActive()
        BackupReadback.UNAVAILABLE
    }
}

private class ArchiveDigestOutput(
    private val destination: OutputStream,
    private val checkActive: () -> Unit,
) : OutputStream() {
    private val digest = MessageDigest.getInstance("SHA-256")
    var bytesWritten: Long = 0
        private set

    override fun write(value: Int) {
        checkActive()
        destination.write(value)
        digest.update(value.toByte())
        bytesWritten = Math.addExact(bytesWritten, 1)
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        checkActive()
        destination.write(buffer, offset, length)
        digest.update(buffer, offset, length)
        bytesWritten = Math.addExact(bytesWritten, length.toLong())
    }

    override fun flush() = destination.flush()
    override fun close() = destination.close()
    fun finishDigest(): ByteArray = digest.digest()
}
