package app.yonto.media

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The test vectors in `contracts/`'s [file]. */
fun vectors(file: String): JsonObject = Json.parseToJsonElement(File(System.getProperty("yonto.media.contracts"), file).readText()).jsonObject

class VectorsTest {
    private val vectors = vectors("content-source-http-v1.json")

    @Test
    fun `each request the apps send is read as the call it is`() {
        vectors.getValue("requests").jsonArray.map { it.jsonObject }.forEach { case ->
            val target = case.text("target")

            assertEquals(route(case), Route.of(target.substringBefore('?'), target.substringAfter('?', "")), target)
        }
    }

    private fun route(case: JsonObject): Route? = when (val call = case.text("call")) {
        "getCategories" -> Route.Categories
        "getFilters" -> Route.Filters(case.text("categoryId"))
        "getMediaList" -> Route.Listing(
            case.text("categoryId"),
            case.getValue("page").jsonPrimitive.int,
            case["filters"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content },
        )
        "getMediaDetail" -> Route.Detail(case.text("mediaId"))
        "search" -> Route.Search(case.text("query"))
        // Optional, and a library has no ranking of its own.
        "getRecommendations" -> null
        else -> error("A call this server doesn't know: $call")
    }
}
