package com.zionhuang.innertube.pages

import com.zionhuang.innertube.models.MusicResponsiveListItemRenderer
import com.zionhuang.innertube.models.MusicTwoRowItemRenderer
import com.zionhuang.innertube.models.YTItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull

internal object ArtistItemsResponse {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val rootFields = setOf("responseContext", "contents", "continuationContents", "onResponseReceivedActions",
        "header", "microformat", "background", "trackingParams")
    private data class Token(val value: String?, val complete: Boolean)
    private data class Rows(val items: List<YTItem>, val continuation: String?, val complete: Boolean)

    fun initial(response: JsonObject): ArtistItemsPage {
        require(response.objectAt("responseContext") != null) { "Missing artist response context" }
        val contents = requireNotNull(response.objectAt("contents"))
        val browse = requireNotNull(contents.objectAt("singleColumnBrowseResultsRenderer"))
        val tabs = requireNotNull(browse["tabs"] as? JsonArray)
        val tab = requireNotNull((tabs.firstOrNull() as? JsonObject)?.objectAt("tabRenderer"))
        val content = requireNotNull(tab.objectAt("content"))
        val section = requireNotNull(content.objectAt("sectionListRenderer"))
        val sections = requireNotNull(section["contents"] as? JsonArray)
        val candidates = sections.flatMap { element ->
            (element as? JsonObject)?.entries.orEmpty().filter {
                it.key in setOf("gridRenderer", "musicPlaylistShelfRenderer") && !it.value.isAbsent()
            }
        }
        require(candidates.size == 1) { "Missing or ambiguous artist items section" }
        val selected = candidates.single()
        val container = requireNotNull(selected.value as? JsonObject)
        val grid = selected.key == "gridRenderer"
        val rows = rows(container, if (grid) "items" else "contents", grid, allowOuterToken = grid)
        val title = if (grid) {
            container.objectAt("header")?.objectAt("gridHeaderRenderer")?.objectAt("title").firstText()
        } else {
            response.objectAt("header")?.objectAt("musicHeaderRenderer")?.objectAt("title").firstText()
        }.orEmpty()
        val allowed = if (grid) setOf("header", "items", "continuations", "trackingParams", "targetId")
            else setOf("contents", "collapsedItemCount", "playlistId", "trackingParams", "targetId", "continuations", "header", "contentsMultiSelectable")
        val metadataComplete = if (grid) response["frameworkUpdates"].isAbsent() else sortMetadataComplete(response, container)
        val externalPaging = !metadataComplete || response.keys.any { it !in rootFields && it != "frameworkUpdates" } || !section["continuations"].isAbsentOrEmptyArray() ||
            !response["continuationContents"].isAbsent() || !response["onResponseReceivedActions"].isAbsentOrEmptyArray()
        val complete = rows.complete && !externalPaging && title.isNotBlank() && container.keys.all { it in allowed } &&
            tabs.size == 1 && contents.keys == setOf("singleColumnBrowseResultsRenderer") &&
            browse.keys.all { it in setOf("tabs", "trackingParams") } &&
            (tabs.single() as? JsonObject)?.keys == setOf("tabRenderer") &&
            tab.keys.all { it in setOf("title", "content", "endpoint", "selected", "trackingParams") } &&
            content.keys == setOf("sectionListRenderer") && sections.size == 1 &&
            (sections.single() as? JsonObject)?.keys == setOf(selected.key) &&
            section.keys.all { it in setOf("contents", "continuations", "trackingParams", "targetId") } &&
            section["continuations"].isAbsentOrEmptyArray() && response["continuationContents"].isAbsent() &&
            response["onResponseReceivedActions"].isAbsentOrEmptyArray()
        return ArtistItemsPage(title, rows.items, rows.continuation.takeUnless { externalPaging }, complete)
    }

    fun continuation(response: JsonObject): ArtistItemsContinuationPage {
        require(response.objectAt("responseContext") != null) { "Missing artist response context" }
        val contents = response.objectAt("continuationContents")
        val sourceKeys = listOf("gridContinuation", "musicPlaylistShelfContinuation")
        val containers = contents?.entries.orEmpty().filter { it.key in sourceKeys && !it.value.isAbsent() }
        val rawActions = response["onResponseReceivedActions"]
        val actions = (rawActions as? JsonArray).orEmpty()
        val appends = actions.mapNotNull { (it as? JsonObject)?.get("appendContinuationItemsAction")?.takeUnless { value -> value.isAbsent() } }
        require(containers.size + appends.size == 1) { "Missing or ambiguous artist items continuation" }
        val grid = containers.singleOrNull()?.key == "gridContinuation"
        val container = requireNotNull((containers.singleOrNull()?.value ?: appends.singleOrNull()) as? JsonObject)
        val append = appends.isNotEmpty()
        val rows = rows(container, if (append) "continuationItems" else if (grid) "items" else "contents",
            grid, allowOuterToken = !append)
        val allowed = if (append) setOf("continuationItems", "targetId", "trackingParams")
            else if (grid) setOf("items", "continuations", "targetId", "trackingParams")
            else setOf("contents", "continuations", "targetId", "trackingParams", "playlistId")
        val shapeComplete = if (append) {
            response["continuationContents"].isAbsent() && actions.size == 1 &&
                (actions.single() as? JsonObject)?.keys?.all { it in setOf("appendContinuationItemsAction", "clickTrackingParams") } == true
        } else {
            contents?.keys == setOf(containers.single().key) && rawActions.isAbsentOrEmptyArray()
        }
        val externalPaging = response.keys.any { it !in rootFields } || !response["contents"].isAbsent()
        return ArtistItemsContinuationPage(rows.items, rows.continuation.takeUnless { externalPaging },
            rows.complete && !externalPaging && shapeComplete && container.keys.all { it in allowed })
    }

    private fun rows(container: JsonObject, key: String, grid: Boolean, allowOuterToken: Boolean): Rows {
        val values = requireNotNull(container[key] as? JsonArray) { "Missing artist items array" }
        val rendererKey = if (grid) "musicTwoRowItemRenderer" else "musicResponsiveListItemRenderer"
        val items = ArrayList<YTItem>()
        val inline = ArrayList<Pair<Int, Token>>()
        var complete = true
        values.forEachIndexed { index, value ->
            val row = value as? JsonObject
            if (row == null) {
                complete = false
                return@forEachIndexed
            }
            if (row.containsKey(rendererKey)) {
                val item = parseItem(row[rendererKey], grid)
                if (item != null && item.id.isNotBlank() && item.title.isNotBlank()) items += item
                else complete = false
                if (row.keys != setOf(rendererKey)) complete = false
            } else if (grid || row.keys != setOf("continuationItemRenderer")) {
                complete = false
            }
            if (row.containsKey("continuationItemRenderer")) {
                inline += index to if (grid) Token(null, false) else inlineToken(row["continuationItemRenderer"])
            }
        }
        val outer = token(container["continuations"])
        val pagingComplete = outer.complete && (allowOuterToken || outer.value == null) &&
            inline.size <= 1 && inline.all { (index, token) -> index == values.lastIndex && token.complete } &&
            !(outer.value != null && inline.isNotEmpty())
        val continuation = if (pagingComplete) outer.value ?: inline.singleOrNull()?.second?.value else null
        return Rows(items.toList(), continuation, complete && pagingComplete)
    }

    private fun parseItem(element: JsonElement?, grid: Boolean): YTItem? = runCatching {
        val renderer = requireNotNull(element as? JsonObject)
        if (grid) {
            ArtistItemsPage.fromMusicTwoRowItemRenderer(json.decodeFromJsonElement(MusicTwoRowItemRenderer.serializer(), renderer))
        } else {
            ArtistItemsPage.fromMusicResponsiveListItemRenderer(json.decodeFromJsonElement(MusicResponsiveListItemRenderer.serializer(), renderer))
        }
    }.getOrNull()

    private fun token(element: JsonElement?): Token {
        if (element.isAbsent()) return Token(null, true)
        val entries = element as? JsonArray ?: return Token(null, false)
        if (entries.isEmpty()) return Token(null, true)
        val entry = entries.singleOrNull() as? JsonObject ?: return Token(null, false)
        val key = entry.keys.singleOrNull()?.takeIf { it in setOf("nextContinuationData", "nextRadioContinuationData") }
            ?: return Token(null, false)
        val data = entry.objectAt(key) ?: return Token(null, false)
        if (data.keys.any { it !in setOf("continuation", "clickTrackingParams", "timeoutMs") }) return Token(null, false)
        val value = data["continuation"].stringValue()?.takeIf { it.isNotBlank() } ?: return Token(null, false)
        return Token(value, true)
    }

    private fun inlineToken(element: JsonElement?): Token {
        val renderer = element as? JsonObject ?: return Token(null, false)
        if (renderer.keys.any { it !in setOf("trigger", "continuationEndpoint", "trackingParams") }) return Token(null, false)
        val endpoint = renderer.objectAt("continuationEndpoint") ?: return Token(null, false)
        if (endpoint.keys.any { it !in setOf("continuationCommand", "clickTrackingParams", "commandMetadata") }) return Token(null, false)
        val command = endpoint.objectAt("continuationCommand") ?: return Token(null, false)
        if (command.keys.any { it !in setOf("token", "request") }) return Token(null, false)
        val value = command["token"].stringValue()?.takeIf { it.isNotBlank() } ?: return Token(null, false)
        return Token(value, true)
    }

    private fun sortMetadataComplete(response: JsonObject, shelf: JsonObject): Boolean {
        val selectable = shelf["contentsMultiSelectable"]
        if (!selectable.isAbsentOrBoolean()) return false
        if (shelf["header"].isAbsent()) return response["frameworkUpdates"].isAbsent()
        val header = shelf.objectAt("header") ?: return false
        if (header.keys != setOf("musicSideAlignedItemRenderer")) return false
        val side = header.objectAt("musicSideAlignedItemRenderer") ?: return false
        if (side.keys.any { it !in setOf("startItems", "endItems", "trackingParams") } || !side["endItems"].isAbsentOrEmptyArray()) return false
        val start = (side["startItems"] as? JsonArray)?.singleOrNull() as? JsonObject ?: return false
        if (start.keys != setOf("sortFilterSubMenuRenderer")) return false
        val menu = start.objectAt("sortFilterSubMenuRenderer") ?: return false
        if (menu.keys.any { it !in setOf("subMenuItems", "title", "icon", "accessibility", "trackingParams") }) return false
        val choices = menu["subMenuItems"] as? JsonArray ?: return false
        if (choices.size !in 1..100) return false
        val references = HashSet<String>()
        for (element in choices) {
            val choice = element as? JsonObject ?: return false
            if (choice.keys.any { it !in setOf("title", "selected", "navigationEndpoint", "accessibility", "trackingParams") }) return false
            if (!choice["selected"].isAbsentOrBoolean()) return false
            val endpoint = choice.objectAt("navigationEndpoint") ?: return false
            if (endpoint.keys.any { it !in setOf("clickTrackingParams", "executeEntityCommand") }) return false
            val execute = endpoint.objectAt("executeEntityCommand") ?: return false
            if (execute.keys != setOf("commandEntityKey")) return false
            val key = execute["commandEntityKey"].stringValue()?.takeIf { it.isNotBlank() } ?: return false
            if (!references.add(key)) return false
        }
        val framework = response.objectAt("frameworkUpdates") ?: return false
        if (framework.keys != setOf("entityBatchUpdate")) return false
        val batch = framework.objectAt("entityBatchUpdate") ?: return false
        if (batch.keys.any { it !in setOf("mutations", "timestamp") }) return false
        val mutations = batch["mutations"] as? JsonArray ?: return false
        if (mutations.size != references.size) return false
        val resolved = HashSet<String>()
        for (element in mutations) {
            val mutation = element as? JsonObject ?: return false
            if (mutation.keys != setOf("entityKey", "type", "payload") || mutation["type"].stringValue() != "ENTITY_MUTATION_TYPE_REPLACE") return false
            val key = mutation["entityKey"].stringValue() ?: return false
            if (key !in references || !resolved.add(key)) return false
            val payload = mutation.objectAt("payload") ?: return false
            if (payload.keys != setOf("commandEntity")) return false
            val entity = payload.objectAt("commandEntity") ?: return false
            if (entity.keys != setOf("key", "command") || entity["key"].stringValue() != key) return false
            val command = entity.objectAt("command") ?: return false
            if (command.keys.any { it !in setOf("clickTrackingParams", "browseSectionListReloadEndpoint") }) return false
            val reload = command.objectAt("browseSectionListReloadEndpoint") ?: return false
            if (reload.keys != setOf("continuation")) return false
            val continuation = reload.objectAt("continuation") ?: return false
            if (continuation.keys != setOf("reloadContinuationData")) return false
            val data = continuation.objectAt("reloadContinuationData") ?: return false
            if (data.keys.any { it !in setOf("continuation", "clickTrackingParams", "showSpinnerOverlay") }) return false
            if (data["continuation"].stringValue().isNullOrBlank()) return false
            if (!data["showSpinnerOverlay"].isAbsentOrBoolean()) return false
        }
        return resolved == references
    }

    private fun JsonObject.objectAt(key: String) = this[key] as? JsonObject
    private fun JsonElement?.stringValue() = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject?.firstText() = ((this?.get("runs") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("text").stringValue()
    private fun JsonElement?.isAbsent() = this == null || this == JsonNull
    private fun JsonElement?.isAbsentOrBoolean() = isAbsent() || this is JsonPrimitive && !isString && booleanOrNull != null
    private fun JsonElement?.isAbsentOrEmptyArray() = isAbsent() || (this is JsonArray && isEmpty())
}
