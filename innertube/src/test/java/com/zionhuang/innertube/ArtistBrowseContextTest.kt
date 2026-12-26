package com.zionhuang.innertube

import com.zionhuang.innertube.models.BrowseEndpoint
import com.zionhuang.innertube.models.YouTubeClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArtistBrowseContextTest {
    @Test
    fun allArtistRequestsRejectAnObsoleteEpochBeforeTransport() = runBlocking {
        val epoch = YouTube.artistCatalogContextGeneration.value
        val stale = epoch - 1
        val rejected = listOf(
            YouTube.artist("fixture", expectedArtistContext = stale),
            YouTube.artistItems(BrowseEndpoint(browseId = "fixture"), stale),
            YouTube.artistItemsContinuation("fixture", stale),
            YouTube.playlist("fixture", stale),
            YouTube.playlistContinuation("fixture", stale),
        )
        assertTrue(rejected.all { it.exceptionOrNull() is YouTube.ArtistContextChanged })
        assertEquals(epoch, YouTube.artistCatalogContextGeneration.value)
    }

    @Test
    fun noOpDoesNotCancelBrowseButRegionChangeAndReturnBothAdvanceEpoch() {
        val original = YouTube.locale
        val epoch = YouTube.artistCatalogContextGeneration.value
        try {
            YouTube.locale = original.copy()
            assertEquals(epoch, YouTube.artistCatalogContextGeneration.value)
            YouTube.locale = original.copy(gl = if (original.gl == "EE") "DE" else "EE")
            assertEquals(epoch + 1, YouTube.artistCatalogContextGeneration.value)
        } finally {
            YouTube.locale = original
        }
        assertEquals(epoch + 2, YouTube.artistCatalogContextGeneration.value)
    }

    @Test
    fun snapshotUsesConsistentIdentityAndGuestBrowseDoesNotCarryAuth() {
        val transport = InnerTube()
        try {
            transport.visitorData = "synthetic-visitor-before"
            transport.dataSyncId = "synthetic-profile-before"
            transport.cookie = "SAPISID=synthetic-cookie-before"
            val guest = transport.browseSnapshot()
            val auth = transport.browseSnapshot(forceLogin = true)
            transport.cookie = "SAPISID=synthetic-cookie-after"
            transport.visitorData = "synthetic-visitor-after"
            transport.dataSyncId = "synthetic-profile-after"
            assertEquals("synthetic-visitor-before", guest.visitorData)
            assertNull(guest.cookie)
            assertNull(guest.dataSyncId)
            assertFalse(guest.setLogin)
            assertEquals("synthetic-visitor-before", auth.visitorData)
            assertEquals("synthetic-profile-before", auth.dataSyncId)
            assertEquals("SAPISID=synthetic-cookie-before", auth.cookie)
            assertTrue(auth.setLogin)
        } finally {
            for (name in listOf("httpClient", "mutationClient")) {
                val field = InnerTube::class.java.getDeclaredField(name).apply { isAccessible = true }
                (field.get(transport) as io.ktor.client.HttpClient).close()
            }
        }
    }
}
