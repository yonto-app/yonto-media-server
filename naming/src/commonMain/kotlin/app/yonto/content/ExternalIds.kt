package app.yonto.content

import kotlinx.serialization.Serializable

/**
 * A title's identity in the public databases: the same work in two places shares an id, and two works that share a name
 * do not. A TMDB id is unique only among films or among series, so it is read together with which of them the title is.
 */
@Serializable
data class ExternalIds(
    val tmdb: String? = null,
    val imdb: String? = null,
    val tvdb: String? = null,
    val douban: String? = null
)

/** These ids, with [other]'s where there is none. */
fun ExternalIds.or(other: ExternalIds) = ExternalIds(tmdb ?: other.tmdb, imdb ?: other.imdb, tvdb ?: other.tvdb, douban ?: other.douban)
