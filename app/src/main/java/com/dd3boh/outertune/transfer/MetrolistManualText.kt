package com.dd3boh.outertune.transfer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

data class ForeignManualLyric(val songId: String, val text: String)

internal data class ForeignManualRead(
    val rows: List<ForeignManualLyric> = emptyList(),
    val examined: Int = 0,
)

/** Only the visible plain/line-start projection of the exact opt-in active Metrolist user layer. */
internal object MetrolistManualText {
    const val maxChars = 65_536
    private const val maxLines = 512
    private const val maxLineChars = 2_048
    private const val maxTime = 86_400_000L
    private val lcTag = Regex("^\\s*\\[\\d{1,4}:\\d{2}([:.]\\d{1,3})?]")
    private val richerFields = setOf(
        "words", "backgroundWords", "romanizedWords", "backgroundText", "backgroundTranslatedText",
        "translatedText", "romanizedText",
    )

    fun parse(payload: String): String? {
        // The persisted user layer is untrusted text; protect ordinary staging even from excessive nesting.
        if (payload.length > maxChars || !shallowObject(payload)) return null
        val root = runCatching { Json.parseToJsonElement(payload) }.getOrNull() as? JsonObject ?: return null
        val version = root["version"] as? JsonPrimitive ?: return null
        if (version.isString || version.longOrNull != 2L) return null
        val lines = root["lines"] as? JsonArray ?: return null
        if (lines.size !in 1..maxLines) return null
        val rows = lines.map { el ->
            val line = el as? JsonObject ?: return null
            val plain = (line["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            if (plain.length > maxLineChars || plain.any { it == '\n' || it == '\r' || it.code == 0 }) return null
            if (line["background"]?.let { it != JsonPrimitive(false) && it != JsonNull } == true ||
                richerFields.any { key ->
                    val value = line[key]
                    value != null && value != JsonNull &&
                        !(value is JsonArray && value.isEmpty()) &&
                        !(value is JsonPrimitive && value.isString && value.content.isEmpty())
                }
            ) return null // Do not silently flatten word/translation/background semantics.
            val start = line["startMs"]
            val time = if (start == null || start == JsonNull) null else {
                (start as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it in 0 until maxTime }
                    ?: return null
            }
            if (lcTag.containsMatchIn(plain)) return null
            time to plain
        }
        if (rows.none { it.second.isNotBlank() } ||
            rows.any { it.second.trim() == "LYRICS_NOT_FOUND" || it.second.trim() == "LYRICS_NOT_FOUND_V2" }
        ) return null
        if (rows.all { it.first == null }) return rows.joinToString("\n") { it.second }
        if (rows.any { it.first == null } || rows.zipWithNext().any { (x, y) -> x.first!! >= y.first!! }) return null
        return rows.joinToString("\n") { (time, text) ->
            val t = requireNotNull(time)
            val minutes = (t / 60_000).toString().padStart(2, '0')
            val seconds = ((t / 1_000) % 60).toString().padStart(2, '0')
            val milli = (t % 1_000).toString().padStart(3, '0')
            "[$minutes:$seconds.$milli]$text"
        }.takeIf { it.length <= maxChars }
    }

    private fun shallowObject(value: String): Boolean {
        if (!value.firstOrNull { !it.isWhitespace() }.let { it == '{' }) return false
        var depth = 0
        var inString = false
        var escape = false
        for (c in value) {
            if (inString) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{', '[' -> if (++depth > 12) return false
                '}', ']' -> if (--depth < 0) return false
            }
        }
        return !inString && depth == 0
    }
}
