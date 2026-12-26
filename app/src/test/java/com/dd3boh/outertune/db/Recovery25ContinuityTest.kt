package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import java.security.MessageDigest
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
class Recovery25ContinuityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val path = instrumentation.targetContext.getDatabasePath("recovery-owned-room-25").absolutePath
    private val driver = AndroidSQLiteDriver()
    @get:Rule
    val helper = MigrationTestHelper(instrumentation, instrumentation.targetContext.getDatabasePath("recovery-owned-room-25"),
        driver, InternalDatabase::class)

    private data class Rows(val count: Int, val signature: List<Byte>)
    private val oldEvent = listOf("id", "songId", "timestamp", "playTime")

    @Test
    fun additiveMigrationAndRoom25ReopenPreserveEveryPopulatedTableAndBothEventGenerations() {
        val before = helper.createDatabase(24).use { database ->
            database.execSQL("PRAGMA foreign_keys=ON")
            for (sql in seeds) database.execSQL(sql)
            assertIntegrity(database, 24, "60f17cdf813784b22a3938f4141b4ba7")
            snapshot(database, true)
        }
        assertEquals(20, before.size)
        assertTrue(before.values.all { it.count > 0 })
        val afterEvent25 = helper.runMigrationsAndValidate(25).use { database ->
            assertIntegrity(database, 25, "8b14b9b8c1b0a467f485e46b5d7fc110")
            assertEquals(before, snapshot(database, true))
            database.prepare("SELECT COUNT(*) FROM event WHERE endedAtEpochMs IS NULL AND sourceKey IS NULL AND isSkip=0 AND isDurationKnown=1 AND countsAsHistory=1").use {
                assertTrue(it.step()); assertEquals(1L, it.getLong(0))
            }
            database.execSQL("""
                INSERT INTO event(songId,timestamp,playTime,endedAtEpochMs,sourceKey,isSkip,isDurationKnown,countsAsHistory)
                VALUES ('qa-a',301000,4567,301000,NULL,1,1,0),('qa-b',302000,1234,NULL,'fixture:measured-import',0,1,1)
            """.trimIndent())
            snapshot(database, false)
        }
        assertEquals(3, afterEvent25.getValue("event").count)
        driver.open(path).use { reopened ->
            assertIntegrity(reopened, 25, "8b14b9b8c1b0a467f485e46b5d7fc110")
            assertEquals(afterEvent25, snapshot(reopened, false))
            reopened.prepare("SELECT playTime, isSkip, countsAsHistory FROM event WHERE endedAtEpochMs=301000").use {
                assertTrue(it.step()); assertEquals(4567L, it.getLong(0)); assertEquals(1L, it.getLong(1)); assertEquals(0L, it.getLong(2))
            }
        }
    }

    private fun assertIntegrity(db: SQLiteConnection, version: Int, identity: String) {
        db.prepare("PRAGMA user_version").use { assertTrue(it.step()); assertEquals(version.toLong(), it.getLong(0)) }
        db.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
        db.prepare("PRAGMA quick_check").use { assertTrue(it.step()); assertEquals("ok", it.getText(0)) }
        db.prepare("SELECT identity_hash FROM room_master_table WHERE id=42").use { assertTrue(it.step()); assertEquals(identity, it.getText(0)) }
    }

    private fun snapshot(db: SQLiteConnection, legacyProjection: Boolean): Map<String, Rows> {
        val names = mutableListOf<String>()
        db.prepare("SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN ('android_metadata','room_master_table','sqlite_sequence') ORDER BY name").use {
            while (it.step()) names += it.getText(0)
        }
        return names.associateWith { table ->
            require(table.matches(Regex("[A-Za-z0-9_]+")))
            val columns = if (legacyProjection && table == "event") oldEvent else {
                buildList {
                    db.prepare("PRAGMA table_info(`$table`)").use { fields -> while (fields.step()) add(fields.getText(1)) }
                }
            }
            require(columns.all { it.matches(Regex("[A-Za-z0-9_]+")) })
            val projection = columns.joinToString(",") { "quote(`$it`)" }
            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0
            db.prepare("SELECT $projection FROM `$table` ORDER BY rowid").use { statement ->
                while (statement.step()) {
                    for (i in columns.indices) {
                        val bytes = statement.getText(i).toByteArray(Charsets.UTF_8)
                        digest.update((bytes.size.toString() + ":").toByteArray(Charsets.US_ASCII))
                        digest.update(bytes)
                    }
                    count++
                }
            }
            Rows(count, digest.digest().toList())
        }
    }

    private val seeds = listOf(
        "INSERT INTO artist(id,name,channelId,lastUpdateTime,bookmarkedAt) VALUES ('qa-artist','Owned artist','fixture-channel',1000,2000)",
        "INSERT INTO album(id,playlistId,title,year,songCount,duration,lastUpdateTime,bookmarkedAt) VALUES ('qa-album','fixture-album-list','Owned album',2025,2,90,1000,2000)",
        "INSERT INTO song(id,title,duration,inLibrary,isLocal,localPath,liked,likedDate,albumId,albumName,dateDownload) VALUES ('qa-a','Owned local',45,1000,1,'/storage/emulated/0/Music/fixture-a.wav',1,2000,'qa-album','Owned album',NULL),('qa-b','Owned cache metadata',45,1500,0,NULL,0,NULL,'qa-album','Owned album',2100)",
        "INSERT INTO playlist_folder(path) VALUES ('/fixture/')",
        "INSERT INTO playlist(id,name,isLocal,path,bookmarkedAt) VALUES ('qa-own','Owned mix',1,'/fixture/',1000)",
        "INSERT INTO playlist(id,name,browseId,remoteSongCount,bookmarkedAt) VALUES ('qa-link','Linked fixture','fixture-remote-list',1,1000)",
        "INSERT INTO playlist_song_map(playlistId,songId,position,setVideoId) VALUES ('qa-own','qa-a',0,NULL),('qa-own','qa-b',1,NULL),('qa-own','qa-a',2,NULL),('qa-link','qa-b',0,'fixture-membership')",
        "INSERT INTO song_artist_map(songId,artistId,position) VALUES ('qa-a','qa-artist',0),('qa-b','qa-artist',0)",
        "INSERT INTO song_album_map(songId,albumId,`index`) VALUES ('qa-a','qa-album',0),('qa-b','qa-album',1)",
        "INSERT INTO album_artist_map(albumId,artistId,`order`) VALUES ('qa-album','qa-artist',0)",
        "INSERT INTO genre(id,title,isLocal) VALUES ('qa-genre','Fixture genre',1)",
        "INSERT INTO song_genre_map(songId,genreId,`index`) VALUES ('qa-a','qa-genre',0)",
        "INSERT INTO queue(id,title,shuffled,queuePos,lastSongPos,`index`,playlistId,isActive) VALUES (41,'Saved and paused',1,1,4657,0,'qa-own',1)",
        "INSERT INTO queue_song_map(queueId,songId,`index`,shuffledIndex) VALUES (41,'qa-a',0,2),(41,'qa-b',1,1),(41,'qa-a',2,0)",
        "INSERT INTO search_history(query) VALUES ('Fixture query')",
        "INSERT INTO format(id,itag,mimeType,codecs,bitrate,sampleRate,contentLength,extraComment) VALUES ('qa-b',251,'audio/webm','opus',124000,48000,65537,'fixture representation')",
        "INSERT INTO lyrics(id,lyrics,provider,lastCheckedAt,providerSignature) VALUES ('qa-a','Original manually edited text',NULL,1000,NULL)",
        "INSERT INTO playCount(song,year,month,count) VALUES ('qa-a',2026,12,5)",
        "INSERT INTO event(id,songId,timestamp,playTime) VALUES (9,'qa-a',300000,22004)",
        "INSERT INTO related_song_map(songId,relatedSongId) VALUES ('qa-a','qa-b')",
        "INSERT INTO recent_activity(id,title,explicit,shareLink,type,date) VALUES ('qa-a','Fixture row',0,'https://fixture.invalid/owned','SONG',4000)",
    )
}
