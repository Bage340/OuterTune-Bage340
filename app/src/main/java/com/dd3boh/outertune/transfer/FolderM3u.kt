package com.dd3boh.outertune.transfer

import com.dd3boh.outertune.utils.fixFilePath
import java.util.UUID

/** Prepare one explicit local folder's document before opening the destination picker. */
internal fun buildFolderM3u(folderPath: String, title: String, tracks: List<TransferTrack>): ByteArray {
    val prefix = fixFilePath(folderPath)
    if (prefix == "//" || tracks.isEmpty()) TransferValidation.fail("No local tracks in the selected folder")
    if (tracks.any { it.source != TrackSource.LOCAL || it.localUri?.startsWith(prefix) != true }) {
        TransferValidation.fail("A track is outside the selected folder")
    }
    // Keep an ordinary playlist identity stable across repeated exports of the same folder.
    val identity = UUID.nameUUIDFromBytes("folder:$prefix".toByteArray(Charsets.UTF_8)).toString()
    val document = TransferDocument(emptyList(), listOf(TransferPlaylist(identity, title, tracks)))
    return TransferCodec.encode(TransferFormat.M3U8, document)
}
