package app.yonto.media

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals

/** Holds what a viewer is answered to the table the apps' own library is held to, so a folder reads the same both ways. */
class LayoutVectorsTest {
    @Test
    fun `each folder makes the films and series the vectors say`() {
        vectors("library-layout-v1.json").getValue("cases").jsonArray.map { it.jsonObject }.forEach { case ->
            val files = case.getValue("files").jsonArray.map { it.jsonPrimitive.content }
            // Each file holds its own path, so what an address plays says which file it is.
            Harness(fill = { folder ->
                files.forEach { folder.video(it, it.toByteArray()) }
                case["texts"]?.jsonObject?.forEach { (path, text) -> folder.video(path, text.jsonPrimitive.content.toByteArray()) }
            }).serve { server ->
                val expected = listOf("films", "series", "other", "ids", "about", "stills", "subtitles").mapNotNull { kind -> case[kind]?.let { kind to it } }.toMap()
                // As text, so the order counts too.
                assertEquals(pretty(JsonObject(expected)), pretty(server.library()), case.text("name"))
            }
        }
    }

    private fun pretty(element: JsonElement) = PRETTY.encodeToString(JsonElement.serializer(), element)

    private fun Harness.library(): JsonObject {
        val categories = json("/v1/categories").getValue("categories").jsonArray.map { it.jsonObject.text("id") }
        val titles = categories.associateWith { category ->
            json("/v1/categories/$category/media?page=1&sort=title").getValue("items").jsonArray.map { json("/v1/media/${it.jsonObject.text("id")}") }
        }
        val kinds = titles.mapValues { (category, listed) ->
            val played = listed.map { title -> title.named() to objectOf(title.getValue("playbackOptions").jsonArray.map { it.jsonObject }.map { it.text("label") to JsonPrimitive(played(it)) }) }
            if (category == "other") JsonArray(played.map { (_, options) -> options.values.single() }) else objectOf(played)
        }
        val ids = objectOf(titles.values.flatten().mapNotNull { title -> title["ids"]?.let { title.named() to it } })
        val about = objectOf(titles.filterKeys { it != "other" }.values.flatten().map { it.named() to about(it) }.filter { it.second.isNotEmpty() })
        val stills = objectOf(
            titles.values.flatten().flatMap { it.getValue("playbackOptions").jsonArray }.map { it.jsonObject }
                .mapNotNull { option -> option["about"]?.jsonObject?.get("still")?.let { played(option) to JsonPrimitive(fileAt(it)) } },
        )
        val subtitles = objectOf(
            titles.values.flatten().flatMap { it.getValue("playbackOptions").jsonArray }.map { it.jsonObject }.mapNotNull { option ->
                option.getValue("stream").jsonObject["subtitles"]?.jsonArray?.let { files -> played(option) to objectOf(files.map { fileAt(it.jsonObject.getValue("url")) to told(it.jsonObject) }) }
            },
        )
        return JsonObject(kinds + mapOf("ids" to ids, "about" to about, "stills" to stills, "subtitles" to subtitles).filterValues { it.isNotEmpty() })
    }

    private fun JsonObject.named() = text("title") + get("year")?.let { " (${it.jsonPrimitive.content})" }.orEmpty()

    private fun told(subtitle: JsonObject) =
        JsonPrimitive(listOfNotNull(subtitle["language"]?.jsonPrimitive?.content, "forced".takeIf { "forced" in subtitle }, "default".takeIf { "default" in subtitle }).joinToString(" "))

    private fun Harness.about(title: JsonObject): JsonObject {
        val credits = title["credits"]?.jsonObject.orEmpty()
        val parts = mapOf(
            "poster" to title["posterUrl"]?.let { JsonPrimitive(fileAt(it)) },
            "backdrop" to title["backdropUrl"]?.let { JsonPrimitive(fileAt(it)) },
            "synopsis" to title["synopsis"],
            "genres" to title["genres"],
            "cast" to credits["cast"]?.jsonArray?.map { it.jsonObject }?.let { cast -> JsonArray(cast.map { JsonPrimitive("${it.text("name")} as ${it.text("role")}") }) },
            "directors" to credits["directors"]?.jsonArray?.let { people -> JsonArray(people.map { JsonPrimitive(it.jsonObject.text("name")) }) },
        )
        return JsonObject(parts.mapNotNull { (name, part) -> part?.let { name to it } }.toMap())
    }

    /** What is at an address, asked for with no token, as the app asks for a picture. */
    private fun Harness.fileAt(address: JsonElement): String = get(URI(address.jsonPrimitive.content).path, *emptyArray()).body().decodeToString()

    /** The file an option plays. */
    private fun Harness.played(option: JsonObject): String =
        fileAt(option.getValue("stream").jsonObject.getValue("url"))

    private fun objectOf(pairs: List<Pair<String, JsonElement>>): JsonObject {
        assertEquals(pairs.map { it.first }.distinct(), pairs.map { it.first }, "two of one name")
        return JsonObject(pairs.toMap())
    }

    private companion object {
        val PRETTY = Json { prettyPrint = true }
    }
}
