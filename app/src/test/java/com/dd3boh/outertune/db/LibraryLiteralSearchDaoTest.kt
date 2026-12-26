package com.dd3boh.outertune.db

import android.app.Application
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.dd3boh.outertune.db.entities.AlbumEntity
import com.dd3boh.outertune.db.entities.ArtistEntity
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.db.entities.PlaylistSongMap
import com.dd3boh.outertune.db.entities.SongArtistMap
import com.dd3boh.outertune.db.entities.SongEntity
import com.dd3boh.outertune.viewmodels.literalLibraryPattern
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LibraryLiteralSearchDaoTest {
    private val whenAdded = LocalDateTime.of(2026, 12, 22, 12, 0)
    private val expected = listOf("percent", "underscore", "slash", "phrase")
    private val labels = mapOf(
        "percent" to "Own 100% Signal", "percent-decoy" to "Own 100X Signal",
        "underscore" to "Own Name_Exact", "underscore-decoy" to "Own NameXExact",
        "slash" to "Own Back\\Slash", "slash-decoy" to "Own BackASlash",
        "phrase" to "Own Bob's Radio",
    )

    private suspend fun withFixture(test: suspend (DatabaseDao) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.dao
            for ((id, title) in labels) {
                val album = "album:$id"
                val artist = "artist:$id"
                val playlist = "playlist:$id"
                dao.insert(AlbumEntity(id = album, title = title, songCount = 1, duration = 9, isLocal = true))
                dao.insert(ArtistEntity(id = artist, name = title, isLocal = true))
                dao.insert(PlaylistEntity(id = playlist, name = title, isLocal = true))
                dao.insert(SongEntity(id = id, title = title, duration = 9, inLibrary = whenAdded, isLocal = true,
                    localPath = "/owned/$id.wav", albumId = album))
                dao.insert(SongArtistMap(songId = id, artistId = artist, position = 0))
                dao.insert(PlaylistSongMap(playlistId = playlist, songId = id, position = 0))
            }
            dao.insert(SongEntity(id = "not-in-library", title = "Own 100% Hidden", localPath = null))
            test(dao)
        } finally {
            db.close()
        }
    }

    @Test fun titlesAndArtistSongsUseLiteralBindingWithCaseAndSpacingUnchanged() = runBlocking {
        withFixture { dao ->
            val queries = listOf("100%", "name_", "back\\", "Bob's Radio")
            for ((i, original) in queries.withIndex()) {
                val pattern = literalLibraryPattern(original)
                assertEquals(listOf(expected[i]), dao.searchLibrarySongs(pattern).first().map { it.id })
                assertEquals(listOf(expected[i]), dao.searchLibraryArtistSongs(pattern).first().map { it.id })
            }
            assertTrue(dao.searchLibrarySongs(literalLibraryPattern("%_")).first().isEmpty())
            assertEquals(1, dao.searchLibrarySongs(literalLibraryPattern("Own"), previewSize = 1).first().size)
        }
    }

    @Test fun allGroupedEntitiesStayInScopeAndDecoysNeverMatchLiteralPunctuation() = runBlocking {
        withFixture { dao ->
            for ((id, token) in listOf("percent" to "100%", "underscore" to "Name_", "slash" to "Back\\")) {
                val literal = literalLibraryPattern(token)
                assertEquals(listOf("album:$id"), dao.searchLibraryAlbums(literal).first().map { it.id })
                assertEquals(listOf("artist:$id"), dao.searchLibraryArtists(literal).first().map { it.id })
                assertEquals(listOf("playlist:$id"), dao.searchLibraryPlaylists(literal).first().map { it.id })
            }
        }
    }

    @Test fun localLibrarySearchUsesLiteralTextAndExcludesDisabledRows() = runBlocking {
        withFixture { dao ->
            dao.insert(SongEntity(id = "disabled-own", title = "Own 100% Hidden", isLocal = true,
                localPath = "/owned/disabled.wav", inLibrary = null))
            dao.insert(SongEntity(id = "remote-own", title = "Own 100% Remote", inLibrary = whenAdded, localPath = null))
            assertEquals(listOf("percent"), dao.searchSongsAllLocal("100%").first().map { it.id })
            assertEquals(listOf("underscore"), dao.searchSongsAllLocal("name_").first().map { it.id })
            assertEquals(listOf("slash"), dao.searchSongsAllLocal("back\\").first().map { it.id })
        }
    }

    @Test fun directorySearchAndLocalLibraryAgreeOnLiteralPunctuation() = runBlocking {
        withFixture { dao ->
            dao.insert(SongEntity(id = "sibling-own", title = "Own 100% Sibling", isLocal = true,
                localPath = "/owned2/sibling.wav", inLibrary = whenAdded))
            assertEquals(listOf("percent"), dao.searchSongsAllLocalInDir("/owned/", "100%").first().map { it.id })
            assertEquals(listOf("underscore"), dao.searchSongsAllLocalInDir("/owned/", "Name_").first().map { it.id })
        }
    }

    @Test fun nameOnlyRemoteMetadataCannotClaimAnOwnedLocalArtist() = runBlocking {
        withFixture { dao ->
            val metadata = com.dd3boh.outertune.models.MediaMetadata("remote-own-metadata", "Remote metadata fixture",
                listOf(com.dd3boh.outertune.models.MediaMetadata.Artist(null, "Own 100% Signal")), 9, genre = null)
            dao.insert(metadata)
            val selected = dao.song(metadata.id).first()!!.artists.single()
            assertFalse(selected.isLocal)
            assertNotEquals("artist:percent", selected.id)
            assertEquals(true, dao.artistById("artist:percent")!!.isLocal)
        }
    }
    @Test fun callersOutsideLibraryRetainTheirOwnMatchingContract() = runBlocking {
        withFixture { dao ->
            assertTrue(dao.searchSongs("%").first().size > dao.searchLibrarySongs(literalLibraryPattern("%")).first().size)
            assertTrue(dao.searchPlaylists("Name_").first().size > dao.searchLibraryPlaylists(literalLibraryPattern("Name_")).first().size)
        }
    }
}
