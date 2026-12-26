package com.zionhuang.innertube

import com.zionhuang.innertube.models.response.ExactMusicLinkMetadata
import com.zionhuang.innertube.models.response.ExactMusicLinkQueueResponse
import com.zionhuang.innertube.models.response.GetQueueResponse
import com.zionhuang.innertube.pages.NextPage
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalSerializationApi::class)
class ExactMusicLinkQueueTest {
    private val wire = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val id = "recording01"
    private val other = "recording02"

    private fun entry(
        video: String = id, watch: String? = video, title: String? = "Owned fixture",
        details: String = "", extra: String = "",
    ): String = """{"content":{"playlistPanelVideoRenderer":{
      "videoId":"$video","selected":false
      ${title?.let { """, "title":{"runs":[{"text":"$it"}]}""" }.orEmpty()}
      ${watch?.let { """, "navigationEndpoint":{"watchEndpoint":{"videoId":"$it"}}""" }.orEmpty()}
      $details $extra
    }}}"""

    private fun response(vararg entries: String) = """{"queueDatas":[${entries.joinToString(",")}]}"""
    private fun decode(text: String, request: String = id) =
        wire.decodeFromString<ExactMusicLinkQueueResponse>(text).selectExact(request)

    @Test fun exactOrdinaryQueueRecordWithSparseNonessentialMetadataSurvives() {
        val text = response(entry(details = """, "thumbnail":{"thumbnails":[]}"""))
        val old = wire.decodeFromString<GetQueueResponse>(text).queueDatas
            .mapNotNull { it.content.playlistPanelVideoRenderer?.let(NextPage::fromPlaylistPanelVideoRenderer) }
        assertTrue("The same synthetic wire row reproduces the old app drop", old.isEmpty())
        val exact = (decode(text) as ExactMusicLinkMetadata.Found).song
        assertEquals(id, exact.id)
        assertEquals("Owned fixture", exact.title)
        assertEquals(emptyList<Any>(), exact.artists)
        assertNull(exact.duration)
        assertEquals("", exact.thumbnail)
    }

    @Test fun completeRecordKeepsArtistDurationAndArt() {
        val text = response(entry(watch = null, details = """
          , "longBylineText":{"runs":[{"text":"Owned artist"}]}
          , "lengthText":{"runs":[{"text":"3:07"}]}
          , "thumbnail":{"thumbnails":[{"url":"https://example.invalid/art"}]}
        """))
        val song = (decode(text) as ExactMusicLinkMetadata.Found).song
        assertEquals(id, song.id)
        assertEquals(187, song.duration)
        assertEquals("Owned artist", song.artists.single().name)
        assertEquals("https://example.invalid/art", song.thumbnail)
    }

    @Test fun shortAuthorAndPartialThumbnailAreOptionalForExactWatchRecord() {
        val text = response(entry(details = """
          , "shortBylineText":{"runs":[{"text":"Short artist"}]}
          , "lengthText":{"runs":[{"text":"LIVE"}]}
          , "thumbnail":{"thumbnails":[{}, {"url":""}]}
        """))
        val song = (decode(text) as ExactMusicLinkMetadata.Found).song
        assertNull(song.duration)
        assertEquals("Short artist", song.artists.single().name)
        assertEquals("", song.thumbnail)
    }

    @Test fun noSameTitleSubstitutionAndSelectsExactAfterUnrelatedItem() {
        assertEquals(ExactMusicLinkMetadata.NotFound, decode(response(entry(video = other))))
        val selected = (decode(response(entry(video = other), entry())) as ExactMusicLinkMetadata.Found).song
        assertEquals(id, selected.id)
    }

    @Test fun exactExplicitUnavailabilityWinsOverSpeculativeDuplicate() {
        val denied = entry(extra = """, "unplayableText":{"runs":[{"text":"Synthetic unavailable"}]}""")
        assertEquals(ExactMusicLinkMetadata.Unavailable, decode(response(entry(), denied)))
        assertEquals(ExactMusicLinkMetadata.Unavailable, decode(response(denied, entry(video = other))))
    }

    @Test fun explicitPlayableFalseDeniedEvenWithoutOptionalFields() {
        assertEquals(ExactMusicLinkMetadata.Unavailable,
            decode(response(entry(watch = null, title = null, extra = """, "isPlayable":false"""))))
    }

    @Test fun unrelatedDenialDoesNotAffectTheExactRecord() {
        val deniedOther = entry(video = other, extra = """, "isPlayable":false""")
        assertTrue(decode(response(deniedOther, entry())) is ExactMusicLinkMetadata.Found)
    }

    @Test fun sparseMetadataWithoutExactWatchEvidenceIsIncomplete() {
        assertEquals(ExactMusicLinkMetadata.Incomplete, decode(response(entry(watch = null))))
        assertEquals(ExactMusicLinkMetadata.Incomplete, decode(response(entry(title = "  "))))
        assertEquals(ExactMusicLinkMetadata.Incomplete, decode(response(entry(title = null))))
    }

    @Test fun conflictingIdentityFailsClosedEvenWithOneOtherwiseMatchingRow() {
        assertEquals(ExactMusicLinkMetadata.Incomplete, decode(response(entry(), entry(watch = other))))
        assertEquals(ExactMusicLinkMetadata.Incomplete, decode(response(entry(video = other, watch = id))))
    }

    @Test fun emptyRecognizedCatalogDiffersFromMalformedOrUnrecognizedResponse() {
        assertEquals(ExactMusicLinkMetadata.NotFound, decode(response()))
        assertEquals(ExactMusicLinkMetadata.Incomplete, decode("{}"))
        assertEquals(ExactMusicLinkMetadata.Incomplete, decode(response("""{"content":{}}""")))
        assertEquals(ExactMusicLinkMetadata.InvalidLink, decode(response(entry()), request = "bad"))
    }
}
