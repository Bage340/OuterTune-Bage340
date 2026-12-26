package com.dd3boh.outertune.lyrics

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dd3boh.outertune.db.InternalDatabase
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LyricsRefreshPersistenceTest {
    private lateinit var database: MusicDatabase
    private val original = LyricsEntity("song", "[00:01.00]Original", "LrcLib", 100, "lrclib")

    @Before
    fun setUp(): Unit = runBlocking(Dispatchers.IO) {
        database = MusicDatabase(Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(), InternalDatabase::class.java,
        ).build())
        database.upsert(original)
        database.openHelper.writableDatabase.apply {
            execSQL("CREATE TABLE lyric_writes (count INTEGER NOT NULL)")
            execSQL("INSERT INTO lyric_writes VALUES (0)")
            execSQL("CREATE TRIGGER lyric_insert AFTER INSERT ON lyrics BEGIN UPDATE lyric_writes SET count = count + 1; END")
            execSQL("CREATE TRIGGER lyric_update AFTER UPDATE ON lyrics BEGIN UPDATE lyric_writes SET count = count + 1; END")
        }
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun identicalPayloadMakesZeroSqlWritesAndKeepsExistingMetadata() = runBlocking(Dispatchers.IO) {
        assertNull(persistLyricsResult(database, "song", found(original.lyrics), "lrclib", 200, original))

        assertEquals(original, database.lyrics("song").first())
        assertEquals(0, writes())
    }

    @Test
    fun automaticIdenticalFallbackAndRecoveryMakeZeroSqlWrites() = runBlocking(Dispatchers.IO) {
        val fallback = original.copy(providerSignature = "lrclib,youtube|preferred-failure=RATE_LIMIT")
        database.upsert(fallback)
        val before = writes()
        for (failure in listOf(LyricsFailureKind.RATE_LIMIT, null)) {
            val result = found(original.lyrics).copy(preferredFailure = failure)
            assertNull(persistLyricsResult(database, "song", result, "lrclib,youtube", 200, fallback,
                preserveIdenticalPayload = true))
        }
        assertEquals(fallback, database.lyrics("song").first())
        assertEquals(before, writes())
    }

    @Test
    fun automaticAbsenceAndFailureDoNotRewritePositiveFailureMetadata() = runBlocking(Dispatchers.IO) {
        val fallback = original.copy(providerSignature = "lrclib,youtube|preferred-failure=AUTH")
        database.upsert(fallback)
        val before = writes()
        for (result in listOf(RemoteLyricsResult.DefinitiveNotFound, RemoteLyricsResult.Indeterminate)) {
            assertNull(persistLyricsResult(database, "song", result, "lrclib,youtube", 200, fallback,
                preserveIdenticalPayload = true))
        }
        assertEquals(fallback, database.lyrics("song").first())
        assertEquals(before, writes())
    }

    @Test
    fun automaticChangedPayloadUpdatesOfflineRowExactlyOnce() = runBlocking(Dispatchers.IO) {
        val replacement = persistLyricsResult(database, "song", found("[00:02.00]Updated"), "lrclib", 200,
            original, preserveIdenticalPayload = true)

        assertEquals("[00:02.00]Updated", database.lyrics("song").first()?.lyrics)
        assertEquals(replacement, database.lyrics("song").first())
        assertEquals(1, writes())
    }

    @Test
    fun automaticLateResultCannotOverwriteEditOrRecreateDeletion() = runBlocking(Dispatchers.IO) {
        val manual = LyricsEntity("song", "Manual edit")
        database.upsert(manual)
        val before = writes()
        assertNull(persistLyricsResult(database, "song", found("Remote"), "lrclib", 200,
            original, preserveIdenticalPayload = true))
        assertEquals(manual, database.lyrics("song").first())
        database.delete(manual)
        assertNull(persistLyricsResult(database, "song", found("Remote"), "lrclib", 300,
            original, preserveIdenticalPayload = true))
        assertNull(database.lyrics("song").first())
        assertEquals(before, writes())
    }

    @Test
    fun changedPayloadCommitsOneReplacement() = runBlocking(Dispatchers.IO) {
        val replacement = persistLyricsResult(database, "song", found("[00:02.00]Changed"), "lrclib", 200, original)

        assertEquals("[00:02.00]Changed", replacement?.lyrics)
        assertEquals(replacement, database.lyrics("song").first())
        assertEquals(1, writes())
    }

    @Test
    fun lateProviderResultCannotOverwriteManualEditMadeDuringFetch() = runBlocking(Dispatchers.IO) {
        val manual = LyricsEntity("song", "Manually edited during provider request")
        database.upsert(manual)
        val before = writes()

        assertNull(persistLyricsResult(database, "song", found("Remote result"), "lrclib", 200, original))
        assertEquals(manual, database.lyrics("song").first())
        assertEquals(before, writes())
    }

    @Test
    fun lateProviderResultCannotRecreateUserDeletedLyrics() = runBlocking(Dispatchers.IO) {
        database.delete(original)

        assertNull(persistLyricsResult(database, "song", found("Remote result"), "lrclib", 200, original))
        assertNull(database.lyrics("song").first())
        assertEquals(0, writes())
    }

    @Test
    fun definitiveAbsenceCannotDeleteGoodOfflineCache() = runBlocking(Dispatchers.IO) {
        assertNull(persistLyricsResult(database, "song", RemoteLyricsResult.DefinitiveNotFound, "lrclib", 200, original))
        assertEquals(original, database.lyrics("song").first())
        assertEquals(0, writes())
    }

    private fun found(raw: String) = RemoteLyricsResult.Found("LrcLib", raw, true)

    private fun writes(): Int = database.openHelper.readableDatabase.query("SELECT count FROM lyric_writes").use {
        check(it.moveToFirst())
        it.getInt(0)
    }
}
