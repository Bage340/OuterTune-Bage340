package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class Migration22To23Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation,
        instrumentation.targetContext.getDatabasePath("migration-22-23"),
        AndroidSQLiteDriver(),
        InternalDatabase::class,
    )

    @Test fun migrationKeepsExistingOwnershipMetadataAndMappings() {
        helper.createDatabase(22).use { database ->
            database.execSQL("INSERT INTO song(id, title, duration, liked) VALUES ('song', 'Saved song', 123, 0)")
            database.execSQL("""INSERT INTO playlist(id, name, browseId, bookmarkedAt, isLocal, path)
                VALUES ('remote', 'Account', 'PLremote', 123, 0, '/Folder/'),
                ('local', 'Local', NULL, 456, 1, '/'), ('hidden', 'Hidden', 'PLhidden', NULL, 0, '/')""")
            database.execSQL("INSERT INTO playlist_song_map(playlistId, songId, position, setVideoId) VALUES ('remote', 'song', 7, 'server-set')")
        }
        helper.runMigrationsAndValidate(23).use { database ->
            database.prepare("SELECT id, bookmarkedAt, isLocal, path, isLocalBookmark FROM playlist ORDER BY id").use {
                assertTrue(it.step())
                assertEquals("hidden", it.getText(0))
                assertTrue(it.isNull(1))
                assertEquals(0L, it.getLong(4))
                assertTrue(it.step())
                assertEquals("local", it.getText(0))
                assertEquals(456L, it.getLong(1))
                assertEquals(1L, it.getLong(2))
                assertEquals(0L, it.getLong(4))
                assertTrue(it.step())
                assertEquals("remote", it.getText(0))
                assertEquals(123L, it.getLong(1))
                assertEquals("/Folder/", it.getText(3))
                assertEquals(0L, it.getLong(4))
                assertFalse(it.step())
            }
            database.prepare("SELECT songId, position, setVideoId FROM playlist_song_map WHERE playlistId='remote'").use {
                assertTrue(it.step())
                assertEquals("song", it.getText(0))
                assertEquals(7L, it.getLong(1))
                assertEquals("server-set", it.getText(2))
                assertFalse(it.step())
            }
            database.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
            database.prepare("PRAGMA quick_check").use {
                assertTrue(it.step())
                assertEquals("ok", it.getText(0))
            }
        }
    }

    @Test fun olderSchemaMigratesThroughBothAdditiveSteps() {
        helper.createDatabase(21).use {
            it.execSQL("INSERT INTO playlist(id, name, browseId, bookmarkedAt) VALUES ('older', 'Older reference', 'PLolder', 789)")
        }
        helper.runMigrationsAndValidate(23, listOf(MIGRATION_21_22)).use { database ->
            database.prepare("SELECT name, bookmarkedAt, path, isLocalBookmark FROM playlist WHERE id='older'").use {
                assertTrue(it.step())
                assertEquals("Older reference", it.getText(0))
                assertEquals(789L, it.getLong(1))
                assertEquals("/", it.getText(2))
                assertEquals(0L, it.getLong(3))
                assertFalse(it.step())
            }
        }
    }
}
