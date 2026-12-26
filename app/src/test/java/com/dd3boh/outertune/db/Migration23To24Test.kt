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
class Migration23To24Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule
    val helper = MigrationTestHelper(instrumentation,
        instrumentation.targetContext.getDatabasePath("migration-23-24"), AndroidSQLiteDriver(), InternalDatabase::class)

    @Test
    fun additiveActiveFlagKeepsQueuesRepeatedOccurrencesModesAndTimes() {
        helper.createDatabase(23).use { db ->
            db.execSQL("INSERT INTO song(id,title,duration,liked) VALUES ('repeat','Saved song',300,0)")
            db.execSQL("INSERT INTO queue(id,title,shuffled,queuePos,lastSongPos,`index`) VALUES (41,'First',0,0,111,0),(42,'Active legacy',1,1,222,1)")
            db.execSQL("INSERT INTO queue_song_map(queueId,songId,`index`,shuffledIndex) VALUES (41,'repeat',0,0),(42,'repeat',0,1),(42,'repeat',1,0)")
            db.execSQL("INSERT INTO playlist(id,name,bookmarkedAt,isLocal,path,isLocalBookmark) VALUES ('own','Keep',123,1,'/',0)")
        }
        helper.runMigrationsAndValidate(24).use { db ->
            db.prepare("SELECT id,title,shuffled,queuePos,lastSongPos,`index`,isActive FROM queue ORDER BY `index`").use {
                assertTrue(it.step()); assertEquals(41L,it.getLong(0)); assertEquals("First",it.getText(1))
                assertEquals(0L,it.getLong(2)); assertEquals(0L,it.getLong(3)); assertEquals(111L,it.getLong(4)); assertEquals(0L,it.getLong(6))
                assertTrue(it.step()); assertEquals(42L,it.getLong(0)); assertEquals("Active legacy",it.getText(1))
                assertEquals(1L,it.getLong(2)); assertEquals(1L,it.getLong(3)); assertEquals(222L,it.getLong(4)); assertEquals(0L,it.getLong(6))
                assertFalse(it.step())
            }
            db.prepare("SELECT `index`,shuffledIndex FROM queue_song_map WHERE queueId=42 ORDER BY `index`").use {
                assertTrue(it.step()); assertEquals(0L,it.getLong(0)); assertEquals(1L,it.getLong(1))
                assertTrue(it.step()); assertEquals(1L,it.getLong(0)); assertEquals(0L,it.getLong(1)); assertFalse(it.step())
            }
            db.prepare("SELECT name,bookmarkedAt FROM playlist WHERE id='own'").use {
                assertTrue(it.step()); assertEquals("Keep",it.getText(0)); assertEquals(123L,it.getLong(1))
            }
            db.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
            db.prepare("PRAGMA quick_check").use { assertTrue(it.step()); assertEquals("ok",it.getText(0)) }
        }
    }

    @Test
    fun olderSchemaCanMigrateThroughAllAdditiveStepsWithoutLosingQueueData() {
        helper.createDatabase(21).use { db ->
            db.execSQL("INSERT INTO queue(id,title,shuffled,queuePos,lastSongPos,`index`) VALUES (41,'Old queue',1,0,456,0)")
        }
        helper.runMigrationsAndValidate(24,listOf(MIGRATION_21_22)).use { db ->
            db.prepare("SELECT title,shuffled,lastSongPos,isActive FROM queue WHERE id=41").use {
                assertTrue(it.step()); assertEquals("Old queue",it.getText(0)); assertEquals(1L,it.getLong(1))
                assertEquals(456L,it.getLong(2)); assertEquals(0L,it.getLong(3))
            }
        }
    }
}
