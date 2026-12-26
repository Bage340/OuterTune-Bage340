package com.dd3boh.outertune.transfer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderM3uTest {
    private val folder = "/storage/emulated/0/Music/OT064_Selection%"
    private val parent = TransferTrack(TrackSource.LOCAL, "source-A", "Трек A", durationSeconds = 4, localUri = "$folder/a.wav")
    private val child = parent.copy(stableId = "source-B", title = "Дочерний B", localUri = "$folder/suite/b.wav")

    @Test
    fun folderM3uWritesCanonicalLiteralLocatorsAndKeepsOrderedOccurrences() {
        val bytes = buildFolderM3u(folder, "Папка %_", listOf(parent, child, parent))
        val content = bytes.toString(Charsets.UTF_8)
        assertTrue(content.startsWith("#EXTM3U\n"))
        val locations = content.lineSequence().filter { it.startsWith('/') }.toList()
        assertEquals(listOf(parent.localUri, child.localUri, parent.localUri), locations)
        assertEquals(listOf(parent, child, parent), TransferCodec.decode(TransferFormat.M3U8, bytes).playlists.single().tracks)
    }

    @Test
    fun folderM3uRejectsASimilarSiblingInsteadOfExportingIt() {
        val samePrefix = child.copy(localUri = "${folder}Plus/suite/b.wav")
        val wildcardSibling = child.copy(localUri = "$folder/../OT064XSelectionElse/b.wav")
        assertThrows(TransferException::class.java) { buildFolderM3u(folder, "Selected", listOf(parent, samePrefix)) }
        assertThrows(TransferException::class.java) { buildFolderM3u(folder, "Selected", listOf(parent, wildcardSibling)) }
    }

    @Test
    fun folderM3uDoesNotProduceAHeaderOnlyOrANonlocalExport() {
        val remote = parent.copy(source = TrackSource.YOUTUBE, stableId = "dQw4w9WgXcQ", localUri = null)
        assertThrows(TransferException::class.java) { buildFolderM3u(folder, "Selected", emptyList()) }
        assertThrows(TransferException::class.java) { buildFolderM3u(folder, "Selected", listOf(remote)) }
    }

    @Test
    fun normalizationKeepsFolderM3uPayloadAndIdentityStable() {
        val first = buildFolderM3u(folder, "Selected", listOf(parent, child))
        val normalized = buildFolderM3u("/$folder//", "Selected", listOf(parent, child))
        assertArrayEquals(first, normalized)
    }
}
