package com.zionhuang.innertube

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okio.Buffer

class PlaylistEditResponseTest {
    private lateinit var innerTube: InnerTube
    private lateinit var originalClient: HttpClient
    private lateinit var fixtureClient: HttpClient
    private var response = ""
    private var requestBody = ""
    private var requests = 0

    @Before fun interceptTransport() {
        innerTube = YouTube::class.java.getDeclaredField("innerTube").apply { isAccessible = true }.get(YouTube) as InnerTube
        val field = InnerTube::class.java.getDeclaredField("mutationClient").apply { isAccessible = true }
        originalClient = field.get(innerTube) as HttpClient
        fixtureClient = HttpClient(OkHttp) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }) }
            engine {
                addInterceptor { chain ->
                    requests++
                    requestBody = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("Fixture").header("Content-Type", "application/json")
                        .body(response.toResponseBody("application/json".toMediaType())).build()
                }
            }
        }
        field.set(innerTube, fixtureClient)
    }

    @After fun restoreTransport() {
        InnerTube::class.java.getDeclaredField("mutationClient").apply { isAccessible = true }.set(innerTube, originalClient)
        fixtureClient.close()
    }

    @Test fun httpSuccessWithoutSuccessfulEditStatusIsNotConfirmed() = runBlocking {
        response = """{"status":"STATUS_FAILED"}"""
        assertTrue(YouTube.addToPlaylist("PLfixture", "song-1").isFailure)
    }

    @Test fun successfulStatusWithoutOccurrenceAcknowledgementIsNotConfirmed() = runBlocking {
        response = """{"status":"STATUS_SUCCEEDED","playlistEditResults":[]}"""
        assertTrue(YouTube.addToPlaylist("PLfixture", "song-1").isFailure)
    }

    @Test fun orderedDuplicateOccurrencesKeepDistinctTargetIdentities() = runBlocking {
        response = success("A", "B", "B")
        val result = YouTube.addToPlaylist("VLPLfixture", listOf("A", "B", "B")).getOrThrow()
        assertEquals(listOf("A", "B", "B"), result.map { it.videoId })
        assertEquals(listOf("set-0", "set-1", "set-2"), result.map { it.setVideoId })
        val body = Json.parseToJsonElement(requestBody).jsonObject
        assertEquals("PLfixture", body.getValue("playlistId").jsonPrimitive.content)
        val actions = body.getValue("actions").jsonArray
        assertEquals(listOf("A", "B", "B"), actions.map { it.jsonObject.getValue("addedVideoId").jsonPrimitive.content })
        assertTrue(actions.all { it.jsonObject.getValue("action").jsonPrimitive.content == "ACTION_ADD_VIDEO" })
        assertTrue(actions.all { it.jsonObject.getValue("dedupeOption").jsonPrimitive.content == "DEDUPE_OPTION_SKIP" })
        assertEquals(1, requests)
    }

    @Test fun incompleteOrAmbiguousAcknowledgementsAreRejected() = runBlocking {
        for (payload in listOf(
            success("A"),
            success("B", "A"),
            success("A", "B").replace("set-1", "set-0"),
            success("A", "B").replace("set-1", " "),
            success("A", "B").replace("\"setVideoId\":\"set-1\"", "\"unknownIdentity\":\"set-1\""),
            success("A", "B").replace("playlistEditVideoAddedResultData", "otherEditResultData"),
        )) {
            response = payload
            assertTrue(YouTube.addToPlaylist("PLfixture", listOf("A", "B")).isFailure)
        }
    }

    @Test fun requestValidationPreventsEmptyOrOversizedMutations() = runBlocking {
        for (ids in listOf(emptyList(), listOf(" "), (1..51).map { "song-$it" })) {
            assertTrue(YouTube.addToPlaylist("PLfixture", ids).isFailure)
        }
        assertEquals(0, requests)
    }

    private fun success(vararg ids: String) =
        """{"status":"STATUS_SUCCEEDED","playlistEditResults":[${ids.mapIndexed { index, id ->
            """{"playlistEditVideoAddedResultData":{"videoId":"$id","setVideoId":"set-$index"}}"""
        }.joinToString(",") }]}"""
}
