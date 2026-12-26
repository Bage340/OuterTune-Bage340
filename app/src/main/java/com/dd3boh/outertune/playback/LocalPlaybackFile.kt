package com.dd3boh.outertune.playback

import android.content.ContentResolver
import android.net.Uri
import androidx.media3.datasource.DataSpec
import com.dd3boh.outertune.models.MediaMetadata
import java.io.File
import java.io.IOException
import java.net.URI

private val localSongIdPattern = Regex("LS[A-Za-z]{8}")

internal fun findLocalPlaybackUri(
    contentResolver: ContentResolver,
    databaseSong: MediaMetadata?,
    queueSong: MediaMetadata?,
): Uri? = localPlaybackCandidates(databaseSong, queueSong).firstNotNullOfOrNull { reference ->
    if (reference.startsWith("content://")) {
        val uri = Uri.parse(reference)
        try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { uri }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    } else {
        readableLocalFile(reference)?.let(Uri::fromFile)
    }
}

internal fun resolveLocalPlaybackDataSpec(
    dataSpec: DataSpec,
    contentResolver: ContentResolver,
    databaseSong: MediaMetadata?,
    queueSong: MediaMetadata?,
): DataSpec? = findLocalPlaybackUri(contentResolver, databaseSong, queueSong)?.let(dataSpec::withUri)

/** A stat/descriptor only for the chosen URI. Missing or unknown size does not disqualify it. */
internal fun physicalPlaybackLength(contentResolver: ContentResolver, uri: Uri): Long? = try {
    when (uri.scheme) {
        "file" -> uri.path?.let(::File)?.takeIf { it.isFile && it.canRead() }?.length()
        "content" -> contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        else -> null
    }?.takeIf { it > 0 }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}

internal fun isLocalPlayback(mediaId: String, databaseSong: MediaMetadata?, queueSong: MediaMetadata?): Boolean =
    databaseSong?.isLocal == true || queueSong?.isLocal == true || localSongIdPattern.matches(mediaId)

internal fun findLocalPlaybackFile(databaseSong: MediaMetadata?, queueSong: MediaMetadata?): File? =
    localPlaybackCandidates(databaseSong, queueSong).firstNotNullOfOrNull(::readableLocalFile)

/** Prove only an unavailable ordinary file before an explicit saved local occurrence opens. */
internal fun isKnownLocalResumeUnavailable(databaseSong: MediaMetadata?, queueSong: MediaMetadata): Boolean {
    if (!queueSong.isLocal) return false
    var sawFileReference = false
    try {
        for (reference in localPlaybackCandidates(databaseSong, queueSong)) {
            // Existing document grants and provider behavior stay with the playback resolver.
            if (reference.startsWith("content://")) return false
            val file = localPlaybackFileReference(reference) ?: continue
            sawFileReference = true
            if (file.isFile && file.canRead()) return file.length() == 0L
        }
    } catch (_: SecurityException) {
        return false // Unknown; do not override the existing source policy.
    }
    return sawFileReference
}

private fun localPlaybackCandidates(databaseSong: MediaMetadata?, queueSong: MediaMetadata?): List<String> {
    // Both local scanners store the audio file path as song artwork. Older scans
    // cleared localPath when disabling a song, but left this exact path intact.
    val candidates = listOf(
        databaseSong?.localPath,
        queueSong?.localPath,
        databaseSong?.takeIf { it.isLocal }?.thumbnailUrl,
        queueSong?.takeIf { it.isLocal }?.thumbnailUrl,
    )
    return candidates.filterNotNull().distinct()
}

private fun readableLocalFile(reference: String): File? =
    localPlaybackFileReference(reference)?.takeIf { it.isFile && it.canRead() }

private fun localPlaybackFileReference(reference: String): File? {
    val file = if (reference.startsWith("file:")) {
        try {
            val uri = URI.create(reference)
            if (uri.authority == "localhost" && uri.rawQuery == null && uri.rawFragment == null) {
                File(uri.path)
            } else {
                File(uri)
            }
        } catch (_: IllegalArgumentException) {
            return null
        }
    } else {
        File(reference)
    }
    return file.takeIf { it.isAbsolute }
}
