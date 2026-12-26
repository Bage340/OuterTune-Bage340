package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class Migration24To25Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation, instrumentation.targetContext.getDatabasePath("migration-24-25"),
        AndroidSQLiteDriver(), InternalDatabase::class,
    )

    @Test
    fun keepsExistingEventAndQueueWhileImportProvenanceIsUnique() {
        helper.createDatabase(24).use { db ->
            db.execSQL("INSERT INTO song(id,title,duration,liked) VALUES ('keep','Keep',60,1)")
            db.execSQL("INSERT INTO event(id,songId,timestamp,playTime) VALUES (9,'keep',123456,23456)")
            db.execSQL("INSERT INTO queue(id,title,shuffled,queuePos,lastSongPos,`index`,isActive) VALUES (41,'Saved',0,1,6090,0,1)")
            db.execSQL("INSERT INTO queue_song_map(queueId,songId,`index`,shuffledIndex) VALUES (41,'keep',0,0),(41,'keep',1,1)")
        }
        helper.runMigrationsAndValidate(25).use { db ->
            db.prepare("SELECT timestamp,playTime,endedAtEpochMs,sourceKey,isSkip,isDurationKnown,countsAsHistory FROM event WHERE id=9").use {
                assertTrue(it.step())
                assertEquals(123456L, it.getLong(0))
                assertEquals(23456L, it.getLong(1))
                assertTrue(it.isNull(2)); assertTrue(it.isNull(3))
                assertEquals(0L, it.getLong(4)); assertEquals(1L, it.getLong(5)); assertEquals(1L, it.getLong(6))
            }
            db.prepare("SELECT lastSongPos,queuePos,isActive FROM queue WHERE id=41").use {
                assertTrue(it.step()); assertEquals(6090L, it.getLong(0))
                assertEquals(1L, it.getLong(1)); assertEquals(1L, it.getLong(2))
            }
            db.prepare("SELECT COUNT(*) FROM queue_song_map WHERE queueId=41").use {
                assertTrue(it.step()); assertEquals(2L, it.getLong(0))
            }
            repeat(2) { db.execSQL("INSERT OR IGNORE INTO event(songId,timestamp,playTime,sourceKey) VALUES ('keep',123456,34567,'fixture-provenance')") }
            db.prepare("SELECT COUNT(*) FROM event WHERE sourceKey='fixture-provenance'").use {
                assertTrue(it.step()); assertEquals(1L, it.getLong(0))
            }
            db.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
            db.prepare("PRAGMA quick_check").use { assertTrue(it.step()); assertEquals("ok", it.getText(0)) }
        }
    }
}
