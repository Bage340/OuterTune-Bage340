package com.zionhuang.innertube

import com.zionhuang.innertube.models.Artist
import com.zionhuang.innertube.models.BrowseEndpoint
import com.zionhuang.innertube.models.SongItem
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ArtistItemsResponseTest {
    private lateinit var innerTube: InnerTube
    private lateinit var originalClient: HttpClient
    private lateinit var fixtureClient: HttpClient
    private var response = ""
    private val endpoint = BrowseEndpoint("UCfixture", "fixture-params")
    private val primary = linked("Primary", "UCprimary", "MUSIC_PAGE_TYPE_ARTIST")
    private val featured = linked("Featured", "UCfeatured", "MUSIC_PAGE_TYPE_LIBRARY_ARTIST")
    private val credits = """[{"text":"Видео"},{"text":" • "},$primary,{"text":" & "},$featured,{"text":" • "},{"text":"123 views"}]"""
    private val next = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}"""

    @Before
    fun interceptTransport() {
        innerTube = YouTube::class.java.getDeclaredField("innerTube").apply { isAccessible = true }.get(YouTube) as InnerTube
        val field = InnerTube::class.java.getDeclaredField("httpClient").apply { isAccessible = true }
        originalClient = field.get(innerTube) as HttpClient
        fixtureClient = HttpClient(OkHttp) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
            engine {
                addInterceptor { chain ->
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("Fixture").header("Content-Type", "application/json")
                        .body(response.toResponseBody("application/json".toMediaType())).build()
                }
            }
        }
        field.set(innerTube, fixtureClient)
    }

    @After
    fun restoreTransport() {
        InnerTube::class.java.getDeclaredField("httpClient").apply { isAccessible = true }.set(innerTube, originalClient)
        fixtureClient.close()
    }

    @Test fun initialGridPreservesOrderTitleTokenAndTypedCollaborators() = runBlocking {
        response = initial(grid("[${card("first")},${card("second")}]", token = "next"))
        val page = YouTube.artistItems(endpoint).getOrThrow()
        assertEquals("Fixture releases", page.title)
        assertEquals(listOf("first", "second"), page.items.map { it.id })
        assertEquals("next", page.continuation)
        assertCredits(page.items.first() as SongItem)
    }

    @Test fun initialGridNeedNotBeTheFirstSection() = runBlocking {
        response = initial("{},${grid("[${card("first")}]")}")
        assertEquals(listOf("first"), YouTube.artistItems(endpoint).getOrThrow().items.map { it.id })
    }

    @Test fun initialShelfNeedNotBeTheFirstSectionAndPreservesCollaborators() = runBlocking {
        response = initial("{},${shelf("[${row("first")},$next]")}")
        val page = YouTube.artistItems(endpoint).getOrThrow()
        assertEquals("Fixture tracks", page.title)
        assertEquals("next", page.continuation)
        assertCredits(page.items.single() as SongItem)
    }

    @Test fun gridContinuationPreservesTypedCollaboratorsAndToken() = runBlocking {
        response = """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[${card("first")}],"continuations":[{"nextContinuationData":{"continuation":"next"}}]}}}"""
        val page = YouTube.artistItemsContinuation("current").getOrThrow()
        assertEquals("next", page.continuation)
        assertCredits(page.items.single() as SongItem)
    }

    @Test fun shelfContinuationPreservesTypedCollaborators() = runBlocking {
        response = """{"responseContext":{},"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[${row("first")}]}}}"""
        val page = YouTube.artistItemsContinuation("current").getOrThrow()
        assertNull(page.continuation)
        assertCredits(page.items.single() as SongItem)
    }

    @Test fun appendActionNeedNotBeFirstAndPreservesTokenAndCollaborators() = runBlocking {
        response = """{"responseContext":{},"onResponseReceivedActions":[{},${append("[${row("first")},$next]")}]}"""
        val page = YouTube.artistItemsContinuation("current").getOrThrow()
        assertEquals("next", page.continuation)
        assertCredits(page.items.single() as SongItem)
    }

    @Test fun recognizedEmptyGridAndShelfAreValidTerminalPages() = runBlocking {
        for (section in listOf(grid("[]"), shelf("[]"))) {
            response = initial(section)
            val page = YouTube.artistItems(endpoint).getOrThrow()
            assertTrue(page.items.isEmpty())
            assertNull(page.continuation)
            assertTrue(page.snapshotComplete)
        }
    }

    @Test fun recognizedEmptyContinuationsAreValidTerminalPages() = runBlocking {
        for (payload in listOf(
            """"continuationContents":{"gridContinuation":{"items":[]}}""",
            """"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[]}}""",
            """"onResponseReceivedActions":[${append("[]")}]""",
        )) {
            response = """{"responseContext":{},$payload}"""
            val page = YouTube.artistItemsContinuation("current").getOrThrow()
            assertTrue(page.items.isEmpty())
            assertNull(page.continuation)
            assertTrue(page.snapshotComplete)
        }
    }

    @Test fun absentOrMalformedShapesFailInsteadOfClaimingAnEmptyCatalog() = runBlocking {
        for (payload in listOf("{}", """{"responseContext":{}}""", initial("{}"))) {
            response = payload
            assertTrue(YouTube.artistItems(endpoint).isFailure)
            assertTrue(YouTube.artistItemsContinuation("current").isFailure)
        }
    }

    @Test fun ambiguousInitialSourcesFailInsteadOfSilentlySelectingOne() = runBlocking {
        response = initial("${grid("[]")},${shelf("[]")}")
        assertTrue(YouTube.artistItems(endpoint).isFailure)
        response = initial(grid("[]").dropLast(1) + "," + shelf("[]").drop(1))
        assertTrue(YouTube.artistItems(endpoint).isFailure)
    }

    @Test fun ambiguousContinuationSourcesFailInsteadOfSilentlySelectingOne() = runBlocking {
        response = """{"responseContext":{},"onResponseReceivedActions":[${append("[]")},${append("[]")}]}"""
        assertTrue(YouTube.artistItemsContinuation("current").isFailure)
        response = """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[]},"musicPlaylistShelfContinuation":{"contents":[]}}}"""
        assertTrue(YouTube.artistItemsContinuation("current").isFailure)
        response = """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[]}},"onResponseReceivedActions":[${append("[]")}]}"""
        assertTrue(YouTube.artistItemsContinuation("current").isFailure)
    }

    @Test fun missingCreditsKeepTheRecordingUnresolvedInsteadOfDroppingIt() = runBlocking {
        response = initial(grid("[${card("first").replace("\"subtitle\":{\"runs\":$credits},", "")}]"))
        assertEquals(emptyList<Artist>(), (YouTube.artistItems(endpoint).getOrThrow().items.single() as SongItem).artists)
        response = initial(shelf("[${row("first").replace("\"runs\":$credits", "\"runs\":null")}]"))
        assertEquals(emptyList<Artist>(), (YouTube.artistItems(endpoint).getOrThrow().items.single() as SongItem).artists)
    }

    @Test fun fallbackNamesStayUnknownAndTypedAlbumIsNotACredit() = runBlocking {
        response = initial(grid("[${card("first", """[{"text":"Same name"},{"text":" & "},{"text":"Guest"},{"text":" • "},{"text":"123 views"}]""")}]"))
        assertEquals(listOf(Artist("Same name", null), Artist("Guest", null)),
            (YouTube.artistItems(endpoint).getOrThrow().items.single() as SongItem).artists)
        response = initial(grid("[${card("first", "[${linked("Album", "MPREfixture", "MUSIC_PAGE_TYPE_ALBUM")}]")}]"))
        assertTrue((YouTube.artistItems(endpoint).getOrThrow().items.single() as SongItem).artists.isEmpty())
    }

    @Test fun malformedRowsRetainOtherValidRecordings() = runBlocking {
        for (section in listOf(
            grid("[${card("first")},{\"musicTwoRowItemRenderer\":{}}]"),
            shelf("[${row("first")},{\"musicResponsiveListItemRenderer\":{}}]"),
        )) {
            response = initial(section)
            assertEquals(listOf("first"), YouTube.artistItems(endpoint).getOrThrow().items.map { it.id })
        }
    }

    @Test fun blankIdentitiesAndTitlesAreNotAcceptedAsRecordings() = runBlocking {
        response = initial(grid("[${card("first")},${card("")},${card("untitled").replace("Recording", " ")} ]"))
        assertEquals(listOf("first"), YouTube.artistItems(endpoint).getOrThrow().items.map { it.id })
    }

    @Test fun unknownAndMalformedInitialRowsKeepKnownItemsButMarkThePagePartial() = runBlocking {
        for (section in listOf(
            grid("[${card("first")},{}]"),
            shelf("[${row("first")},{}]"),
            grid("[${card("first")},{\"musicTwoRowItemRenderer\":{}}]"),
            shelf("[${row("first")},{\"musicResponsiveListItemRenderer\":{}}]"),
            grid("[${card("first")},${card("")} ]"),
        )) {
            response = initial(section)
            val page = YouTube.artistItems(endpoint).getOrThrow()
            assertEquals(listOf("first"), page.items.map { it.id })
            assertFalse(page.snapshotComplete)
        }
    }

    @Test fun partialContinuationRowsAreNotReportedAsAnEmptyTerminalPage() = runBlocking {
        for (payload in listOf(
            """"continuationContents":{"gridContinuation":{"items":[${card("first")},{}]}}""",
            """"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[${row("first")},{"musicResponsiveListItemRenderer":{}}]}}""",
            """"onResponseReceivedActions":[${append("[${row("first")},{}]")}]""",
        )) {
            response = """{"responseContext":{},$payload}"""
            val page = YouTube.artistItemsContinuation("current").getOrThrow()
            assertEquals(listOf("first"), page.items.map { it.id })
            assertFalse(page.snapshotComplete)
        }
    }

    @Test fun blankMultipleAndUnknownOuterTokensArePartialWithNoChosenNextToken() = runBlocking {
        for (tokens in listOf(
            """[{"nextContinuationData":{"continuation":" "}}]""",
            """[{"nextContinuationData":{"continuation":"one"}},{"nextContinuationData":{"continuation":"two"}}]""",
            """[{"nextContinuationData":{"continuation":"one"},"nextRadioContinuationData":{"continuation":"two"}}]""",
            """[{"unknownToken":{"continuation":"one"}}]""",
            """[{"nextContinuationData":{"continuation":123}}]""",
            "{}",
        )) {
            response = initial(grid("[${card("first")}]").dropLast(2) + ",\"continuations\":$tokens}}")
            val page = YouTube.artistItems(endpoint).getOrThrow()
            assertEquals(listOf("first"), page.items.map { it.id })
            assertFalse(page.snapshotComplete)
            assertNull(page.continuation)
        }
    }

    @Test fun inlineContinuationMustBeUniqueValidAndLast() = runBlocking {
        for (items in listOf(
            "[${row("first")},$next,$next]",
            "[$next,${row("first")}]",
            "[${row("first")},${next.replace("\"next\"", "\" \"")}]",
            "[${row("first")},{\"continuationItemRenderer\":{}}]",
        )) {
            response = initial(shelf(items))
            val page = YouTube.artistItems(endpoint).getOrThrow()
            assertEquals(listOf("first"), page.items.map { it.id })
            assertFalse(page.snapshotComplete)
            assertNull(page.continuation)
        }
    }

    @Test fun competingInlineAndOuterTokensAreNotSilentlySelected() = runBlocking {
        response = """{"responseContext":{},"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[${row("first")},$next],"continuations":[{"nextContinuationData":{"continuation":"outer"}}]}}}"""
        val page = YouTube.artistItemsContinuation("current").getOrThrow()
        assertEquals(listOf("first"), page.items.map { it.id })
        assertFalse(page.snapshotComplete)
        assertNull(page.continuation)
    }

    @Test fun unconsumedSectionsActionsAndUnknownFieldsArePartial() = runBlocking {
        response = initial("{},${grid("[${card("first")}]")}")
        assertFalse(YouTube.artistItems(endpoint).getOrThrow().snapshotComplete)
        response = """{"responseContext":{},"onResponseReceivedActions":[{},${append("[${row("first")}]")}]}"""
        assertFalse(YouTube.artistItemsContinuation("current").getOrThrow().snapshotComplete)
        response = """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[${card("first")}],"unknownPaging":"opaque"}}}"""
        assertFalse(YouTube.artistItemsContinuation("current").getOrThrow().snapshotComplete)
        response = initial(grid("[${card("first").dropLast(1)},\"unknownRenderer\":{}}]"))
        assertFalse(YouTube.artistItems(endpoint).getOrThrow().snapshotComplete)
    }

    @Test fun recognizedMetadataAndRadioContinuationAliasDoNotCauseFalsePartial() = runBlocking {
        response = initial(grid("[${card("first")}]").dropLast(2) +
            """, "trackingParams":"fixture","continuations":[{"nextRadioContinuationData":{"continuation":"next","clickTrackingParams":"fixture"}}]}}""")
        val page = YouTube.artistItems(endpoint).getOrThrow()
        assertTrue(page.snapshotComplete)
        assertEquals("next", page.continuation)
    }

    @Test fun missingRowArrayFailsInsteadOfInventingAnEmptyPage() = runBlocking {
        for (payload in listOf(
            """"continuationContents":{"gridContinuation":{}}""",
            """"continuationContents":{"musicPlaylistShelfContinuation":{}}""",
            """"onResponseReceivedActions":[{"appendContinuationItemsAction":{}}]""",
        )) {
            response = """{"responseContext":{},$payload}"""
            assertTrue(YouTube.artistItemsContinuation("current").isFailure)
        }
    }

    @Test fun unconsumedWrapperAndCrossContainerRowsStayPartial() = runBlocking {
        response = initial(grid("[${card("first")}]")).replace("\"tabs\":[", "\"unknownPaging\":{},\"tabs\":[")
        assertFalse(YouTube.artistItems(endpoint).getOrThrow().snapshotComplete)
        response = initial(grid("[${card("first")}]")).replace("\"content\":{", "\"unknownPaging\":{},\"content\":{")
        assertFalse(YouTube.artistItems(endpoint).getOrThrow().snapshotComplete)
        response = """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[${card("first")}],"contents":[${row("hidden")}]}}}"""
        val page = YouTube.artistItemsContinuation("current").getOrThrow()
        assertEquals(listOf("first"), page.items.map { it.id })
        assertFalse(page.snapshotComplete)
    }

    @Test fun unconsumedRootPayloadNeverClaimsACompletePage() = runBlocking {
        for (extra in listOf(
            """"unknownPaging":{"token":"hidden"}""",
            """"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[{}]}}]""",
        )) {
            response = initial(grid("[${card("first")} ]", "next")).dropLast(1) + ",$extra}"
            val initial = YouTube.artistItems(endpoint).getOrThrow()
            assertEquals(listOf("first"), initial.items.map { it.id })
            assertFalse(initial.snapshotComplete)
            assertNull(initial.continuation)
            response = """{"responseContext":{},"continuationContents":{"gridContinuation":{"items":[${card("first")}],"continuations":[{"nextContinuationData":{"continuation":"next"}}]}},$extra}"""
            val continued = YouTube.artistItemsContinuation("current").getOrThrow()
            assertEquals(listOf("first"), continued.items.map { it.id })
            assertFalse(continued.snapshotComplete)
            assertNull(continued.continuation)
        }
    }

    @Test fun competingGridInlineAndSectionWrapperTokensAreNotChosen() = runBlocking {
        response = initial(grid("[${card("first")},$next]", "outer"))
        val gridInline = YouTube.artistItems(endpoint).getOrThrow()
        assertFalse(gridInline.snapshotComplete)
        assertNull(gridInline.continuation)
        response = initial(grid("[${card("first")} ]", "outer")).replace(
            "\"sectionListRenderer\":{", """"sectionListRenderer":{"continuations":[{"nextContinuationData":{"continuation":"wrapper"}}],""")
        val wrapper = YouTube.artistItems(endpoint).getOrThrow()
        assertEquals(listOf("first"), wrapper.items.map { it.id })
        assertFalse(wrapper.snapshotComplete)
        assertNull(wrapper.continuation)
    }

    @Test fun referencedSortMetadataIsNotConfusedWithCurrentPageContinuation() = runBlocking {
        response = sortMetadataPage()
        val page = YouTube.artistItems(endpoint).getOrThrow()
        assertEquals(listOf("first"), page.items.map { it.id })
        assertTrue(page.snapshotComplete)
        assertEquals("next", page.continuation)
    }

    @Test fun unreferencedUnknownOrMalformedSortEntitiesRemainPartial() = runBlocking {
        for (payload in listOf(
            sortMetadataPage().replace("\"key\":\"sort-fixture\"", "\"key\":\"wrong\""),
            sortMetadataPage().replace("\"commandEntityKey\":\"sort-fixture\"", "\"commandEntityKey\":\"unresolved\""),
            sortMetadataPage().replace("commandEntity", "unknownEntity"),
            sortMetadataPage().replace("browseSectionListReloadEndpoint", "appendContinuationItemsAction"),
            sortMetadataPage().replace("ENTITY_MUTATION_TYPE_REPLACE", "ENTITY_MUTATION_TYPE_DELETE"),
            sortMetadataPage().replace("\"contentsMultiSelectable\":true", "\"contentsMultiSelectable\":{}"),
            sortMetadataPage().replace("\"contentsMultiSelectable\":true", "\"contentsMultiSelectable\":\"true\""),
            sortMetadataPage().replace("\"selected\":true", "\"selected\":\"true\""),
            sortMetadataPage().replace("\"showSpinnerOverlay\":true", "\"showSpinnerOverlay\":\"true\""),
            sortMetadataPage().replace("sortFilterSubMenuRenderer", "unknownMenuRenderer"),
            sortMetadataPage().replace("\"subMenuItems\":[", "\"unknownPaging\":{},\"subMenuItems\":["),
        )) {
            response = payload
            val page = YouTube.artistItems(endpoint).getOrThrow()
            assertEquals(listOf("first"), page.items.map { it.id })
            assertFalse(page.snapshotComplete)
            assertNull(page.continuation)
        }
    }

    private fun sortMetadataPage(): String {
        val header = """{"musicSideAlignedItemRenderer":{"startItems":[{"sortFilterSubMenuRenderer":{"title":"Sort","subMenuItems":[{"title":"Default","selected":true,"navigationEndpoint":{"executeEntityCommand":{"commandEntityKey":"sort-fixture"}}}]}}]}}"""
        val framework = """{"entityBatchUpdate":{"mutations":[{"entityKey":"sort-fixture","type":"ENTITY_MUTATION_TYPE_REPLACE","payload":{"commandEntity":{"key":"sort-fixture","command":{"browseSectionListReloadEndpoint":{"continuation":{"reloadContinuationData":{"continuation":"sort-only-token","showSpinnerOverlay":true}}}}}}}],"timestamp":"0"}}"""
        val page = initial(shelf("[${row("first")},$next]")).replace("\"collapsedItemCount\":0",
            "\"collapsedItemCount\":0,\"contentsMultiSelectable\":true,\"header\":$header")
        return page.dropLast(1) + ",\"frameworkUpdates\":$framework}"
    }

    private fun assertCredits(song: SongItem) {
        assertEquals(listOf(Artist("Primary", "UCprimary"), Artist("Featured", "UCfeatured")), song.artists)
    }

    private fun linked(name: String, identity: String, type: String) =
        """{"text":"$name","navigationEndpoint":{"browseEndpoint":{"browseId":"$identity","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}}"""

    private fun initial(sections: String) =
        """{"responseContext":{},"header":{"musicHeaderRenderer":{"title":{"runs":[{"text":"Fixture tracks"}]}}},"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$sections]}}}}]}}}"""

    private fun grid(items: String, token: String? = null): String {
        val continuations = token?.let { """, "continuations":[{"nextContinuationData":{"continuation":"$it"}}]""" }.orEmpty()
        return """{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Fixture releases"}]}}},"items":$items$continuations}}"""
    }

    private fun shelf(items: String) = """{"musicPlaylistShelfRenderer":{"contents":$items,"collapsedItemCount":0}}"""

    private fun append(items: String) = """{"appendContinuationItemsAction":{"continuationItems":$items}}"""

    private fun card(identity: String, subtitle: String = credits) =
        """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Recording"}]},"subtitle":{"runs":$subtitle},"thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"fixture-thumbnail","width":120,"height":120}]}}},"navigationEndpoint":{"watchEndpoint":{"videoId":"$identity"}}}}"""

    private fun row(identity: String) =
        """{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Recording"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":$credits}}}],"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"3:00"}]}}}],"playlistItemData":{"videoId":"$identity"},"thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"fixture-thumbnail","width":120,"height":120}]}}}}}"""
}
