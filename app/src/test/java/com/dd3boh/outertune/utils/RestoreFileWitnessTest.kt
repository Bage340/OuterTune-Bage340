package com.dd3boh.outertune.utils

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RestoreFileWitnessTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun exactPrivateBytesMustStillMatchEvenWhenChangedDataHasTheSameLength() = runBlocking {
        val path = folder.newFile("owned.db")
        val bytes = ByteArray(72_019) { index -> (index * 31 + (index ushr 3)).toByte() }
        path.writeBytes(bytes)
        val witness = readRestoreFileWitness(path)
        assertTrue(witness.matches(path))
        path.writeBytes(bytes.reversedArray())
        assertFalse(witness.matches(path))
        path.writeBytes(bytes.copyOf(bytes.lastIndex))
        assertFalse(witness.matches(path))
        assertTrue(path.delete())
        assertFalse(witness.matches(path))
    }

    @Test
    fun anApprovedDatabaseCannotApplyWithDifferentSettingsEvenIfTheirSizeIsPreserved() = runBlocking {
        val database = folder.newFile("owned.db").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val settings = folder.newFile("owned.preferences_pb").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val archive = PreparedRestoreArchive(
            database, settings, RestoreArchiveOverview(1, 2, 3, 25, true),
            readRestoreFileWitness(database), readRestoreFileWitness(settings),
        )
        assertTrue(archive.stillMatches())
        settings.writeBytes(byteArrayOf(6, 5, 4))
        assertFalse(archive.stillMatches())
        val unrelated = folder.newFile("unrelated.preferences_pb")
        archive.discard()
        assertFalse(database.exists())
        assertFalse(settings.exists())
        assertTrue(unrelated.isFile)
    }
}
