package app.yonto.media

import java.net.URLDecoder

/** What a request under `/v1` asks for, as `contracts/content-source-http.md` lays the addresses out. */
sealed interface Route {
    data object Categories : Route
    data class Filters(val category: String) : Route
    data class Listing(val category: String, val page: Int, val filters: Map<String, String>) : Route
    data class Detail(val title: String) : Route
    data class Search(val query: String) : Route

    companion object {
        /** Null for an address the server has nothing at, such as the optional recommendations. */
        fun of(rawPath: String, rawQuery: String?): Route? {
            val parts = rawPath.split('/').drop(1).map { decode(it.replace("+", "%2B")) }
            if (parts.firstOrNull() != "v1") return null
            val query = rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }
                .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }
            return when {
                parts.size == 2 && parts[1] == "categories" -> Categories
                parts.size == 4 && parts[1] == "categories" && parts[3] == "filters" -> Filters(parts[2])
                parts.size == 4 && parts[1] == "categories" && parts[3] == "media" -> Listing(parts[2], query["page"]?.toIntOrNull() ?: 1, query - "page")
                parts.size == 3 && parts[1] == "media" -> Detail(parts[2])
                parts.size == 2 && parts[1] == "search" -> Search(query["q"].orEmpty())
                else -> null
            }
        }

        private fun decode(text: String) = URLDecoder.decode(text, Charsets.UTF_8)
    }
}
