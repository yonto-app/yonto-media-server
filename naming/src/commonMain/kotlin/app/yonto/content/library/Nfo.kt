package app.yonto.content.library

import app.yonto.content.ExternalIds
import kotlinx.serialization.Serializable

/** Which Kodi root element an `.nfo` had; null where it is only a link, which names a work and not a kind of file. */
enum class NfoKind { Movie, Show, Episode }

/**
 * What an `.nfo` beside a video says (Kodi's `movie`, `tvshow` and `episodedetails`, as Jellyfin, Emby,
 * tinyMediaManager and MediaElch write them), kept small enough to sit in the library index.
 */
@Serializable
data class Nfo(
    val kind: NfoKind? = null,
    val title: String? = null,
    val originalTitle: String? = null,
    val year: Int? = null,
    val plot: String? = null,
    val genres: List<String> = emptyList(),
    val rating: Double? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val aired: String? = null,
    val tmdb: String? = null,
    val imdb: String? = null,
    val tvdb: String? = null,
    val runtime: Int? = null,
    val mpaa: String? = null,
    val actors: List<NfoActor> = emptyList(),
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
) {
    val ids: ExternalIds get() = ExternalIds(tmdb = tmdb, imdb = imdb, tvdb = tvdb)

    val isEmpty: Boolean get() = this == Nfo(kind = kind)
}

/** One `<actor>`; its `<thumb>` is never fetched, so there is no picture. */
@Serializable
data class NfoActor(val name: String, val role: String? = null)

/** The largest `.nfo` the scan reads; Kodi's are a few kilobytes, and a plot is the bulk of one. */
const val MAX_NFO_BYTES = 512 * 1024

private const val MAX_PLOT_CHARS = 2_000
private const val MAX_FIELD_CHARS = 200
private const val MAX_GENRES = 12
private const val MAX_ACTORS = 30
private const val MAX_CREW = 10
private const val MAX_DEPTH = 32

/**
 * Reads an `.nfo`, or null where there is nothing in it. Never throws and never fetches: a `thumb` address
 * is ignored, a DOCTYPE is skipped without expanding anything it defines (only the five entities XML itself
 * defines, and character references, are read), and a file that is cut short or badly formed gives what came
 * before the damage.
 *
 * A file that is only a link (the old IMDb-style `.nfo`, or a TMDB or TheTVDB address) gives the id in it.
 */
fun parseNfo(bytes: ByteArray): Nfo? {
    val text = decodeNfo(bytes)
    val reader = NfoReader()
    xmlEvents(text, reader)
    return reader.result()?.takeUnless { it.isEmpty }
}

private class NfoReader : XmlEvents {
    private val open = ArrayList<String>()
    private var rootDepth = -1
    private var kind: NfoKind? = null
    private var done = false
    private val outside = StringBuilder()
    private val fields = HashMap<String, String>()
    private val genres = ArrayList<String>()
    private val actors = ArrayList<NfoActor>()
    private val directors = ArrayList<String>()
    private val writers = ArrayList<String>()
    private val studios = ArrayList<String>()
    private val uniqueIds = HashMap<String, String>()
    private var uniqueType: String? = null
    private var ratingDefault = false
    private var ratingFromList: String? = null
    private val text = StringBuilder()
    private var capturing: String? = null
    private var actorName: String? = null
    private var actorRole: String? = null

    private fun addCrew(into: MutableList<String>, value: String) {
        val name = collapse(value).take(MAX_FIELD_CHARS)
        if (name.isNotEmpty() && into.size < MAX_CREW && name !in into) into += name
    }

    override fun open(name: String, attributes: Map<String, String>, selfClosing: Boolean): Boolean {
        if (done) return true
        if (open.size >= MAX_DEPTH) return false
        if (rootDepth < 0) {
            val found = ROOTS[name]
            if (found != null) {
                kind = found
                rootDepth = open.size
            }
        }
        open += name
        if (rootDepth >= 0 && open.size > rootDepth + 1) {
            val path = open.drop(rootDepth + 1).joinToString("/")
            if (path in CAPTURED) {
                capturing = path
                text.setLength(0)
            }
            if (path == "uniqueid") uniqueType = attributes["type"]?.lowercase()
            if (path == "ratings/rating") ratingDefault = attributes["default"].equals("true", ignoreCase = true)
        }
        if (selfClosing) close(name)
        return true
    }

    override fun text(value: String) {
        if (rootDepth < 0 || done) {
            if (outside.length < MAX_OUTSIDE) outside.append(value).append(' ')
            return
        }
        if (capturing != null && text.length < MAX_PLOT_CHARS * 2) text.append(value.take(MAX_PLOT_CHARS * 2))
    }

    override fun close(name: String) {
        val at = open.lastIndexOf(name)
        if (at < 0) return
        while (open.size > at + 1) finish(open.removeAt(open.size - 1))
        finish(open.removeAt(open.size - 1))
    }

    private fun finish(name: String) {
        if (rootDepth >= 0 && open.size == rootDepth) {
            done = true
            return
        }
        if (rootDepth < 0 || done) return
        val path = (open.drop(rootDepth + 1) + name).joinToString("/")
        if (path == "actor") {
            val actor = actorName?.let { NfoActor(it.take(MAX_FIELD_CHARS), actorRole?.take(MAX_FIELD_CHARS)) }
            if (actor != null && actors.size < MAX_ACTORS) actors += actor
            actorName = null
            actorRole = null
        }
        if (capturing == path) {
            val value = text.toString().trim()
            when (path) {
                "genre" -> if (value.isNotBlank() && genres.size < MAX_GENRES) value.split(" / ").map(String::trim).filter(String::isNotEmpty).take(MAX_GENRES - genres.size).forEach { genres += it.take(MAX_FIELD_CHARS) }
                "actor/name" -> if (value.isNotBlank() && actorName == null) actorName = collapse(value)
                "actor/role" -> if (value.isNotBlank() && actorRole == null) actorRole = collapse(value)
                "director" -> addCrew(directors, value)
                "credits" -> addCrew(writers, value)
                "studio" -> addCrew(studios, value)
                "uniqueid" -> uniqueType?.let { type -> if (value.isNotBlank() && type !in uniqueIds) uniqueIds[type] = value }
                "ratings/rating/value" -> if (ratingFromList == null || ratingDefault) ratingFromList = value
                else -> if (value.isNotBlank() && path !in fields) fields[path] = value
            }
            capturing = null
            text.setLength(0)
        }
    }

    fun result(): Nfo? {
        val found = kind
        val linked = idsInLinks(outside.toString())
        if (found == null && linked.isEmpty()) return null
        fun field(vararg names: String) = names.firstNotNullOfOrNull { fields[it] }?.let { collapse(it) }
        fun id(type: String, vararg tags: String) = (uniqueIds[type] ?: tags.firstNotNullOfOrNull { fields[it] })?.trim()
        val legacy = fields["id"]?.trim()
        val imdb = (id("imdb", "imdbid", "imdb_id") ?: legacy?.takeIf { IMDB.matches(it) } ?: linked.imdb)?.takeIf { IMDB.matches(it) }
        val tmdb = (id("tmdb", "tmdbid") ?: uniqueIds["themoviedb"] ?: linked.tmdb)?.takeIf { DIGITS.matches(it) }
        val tvdb = (id("tvdb", "tvdbid") ?: uniqueIds["thetvdb"] ?: legacy?.takeIf { found == NfoKind.Show && DIGITS.matches(it) } ?: linked.tvdb)?.takeIf { DIGITS.matches(it) }
        val date = field("premiered", "releasedate", "aired")
        return Nfo(
            kind = found ?: linked.kind,
            title = field("title")?.take(MAX_FIELD_CHARS),
            originalTitle = field("originaltitle")?.take(MAX_FIELD_CHARS),
            year = field("year")?.toIntOrNull()?.takeIf { it in YEARS } ?: date?.take(4)?.toIntOrNull()?.takeIf { it in YEARS },
            plot = (fields["plot"]?.takeIf { it.isNotBlank() } ?: fields["outline"])?.let(::tidy)?.take(MAX_PLOT_CHARS),
            genres = genres.distinct(),
            rating = (ratingFromList ?: fields["rating"])?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10.0 },
            season = field("season")?.toIntOrNull()?.takeIf { found == NfoKind.Episode && it >= 0 },
            episode = field("episode")?.toIntOrNull()?.takeIf { found == NfoKind.Episode && it >= 0 },
            aired = field("aired")?.take(10)?.takeIf { found == NfoKind.Episode },
            tmdb = tmdb,
            imdb = imdb,
            tvdb = tvdb,
            runtime = field("runtime")?.take(MAX_RUNTIME_CHARS)?.let(::minutesOf)?.takeIf { it in 1..MAX_RUNTIME },
            mpaa = field("mpaa", "certification")?.let(::ratingOf),
            actors = actors,
            directors = directors,
            writers = writers,
            studios = studios,
        )
    }

    private companion object {
        const val MAX_OUTSIDE = 4_000
        val ROOTS = mapOf("movie" to NfoKind.Movie, "tvshow" to NfoKind.Show, "episodedetails" to NfoKind.Episode)
        val CAPTURED = setOf(
            "title", "originaltitle", "year", "premiered", "releasedate", "aired", "plot", "outline", "genre", "rating",
            "runtime", "mpaa", "certification", "director", "credits", "studio", "actor/name", "actor/role",
            "ratings/rating/value", "season", "episode", "id", "imdbid", "imdb_id", "tmdbid", "tvdbid", "uniqueid",
        )
        const val MAX_RUNTIME = 24 * 60
        const val MAX_RUNTIME_CHARS = 40
        val YEARS = 1850..2200
        val IMDB = Regex("tt\\d{4,10}")
        val DIGITS = Regex("\\d{1,12}")
    }
}

// `Rated PG-13`, `US:PG-13` and `Rated PG-13 for violence` are all `PG-13`.
private fun ratingOf(value: String): String? =
    value.removePrefix("Rated ").substringBefore(" for ").substringAfterLast(':').trim().takeIf { it.isNotEmpty() && it.length <= MAX_RATING_CHARS }

// `148`, `148 min` and `2h 28m` are all minutes.
private fun minutesOf(value: String): Int? {
    val hours = HOURS.find(value)?.groupValues?.get(1)?.toIntOrNull()
    val minutes = MINUTES.find(value)?.groupValues?.get(1)?.toIntOrNull()
    return when {
        hours != null -> hours * 60 + (minutes ?: 0)
        else -> minutes ?: value.takeWhile(Char::isDigit).toIntOrNull()
    }
}

private val HOURS = Regex("(\\d+)\\s*h", RegexOption.IGNORE_CASE)
private val MINUTES = Regex("(\\d+)\\s*m", RegexOption.IGNORE_CASE)

private const val MAX_RATING_CHARS = 20

private fun collapse(value: String) = value.replace(WHITESPACE, " ").trim()

// A plot keeps its paragraphs and loses the indentation an editor put in front of them.
private fun tidy(value: String): String =
    value.lines().joinToString("\n") { it.replace(WHITESPACE, " ").trim() }.replace(BLANK_LINES, "\n\n").trim()

private val WHITESPACE = Regex("\\s+")
private val BLANK_LINES = Regex("\n{3,}")

private class Linked(val kind: NfoKind?, val imdb: String?, val tmdb: String?, val tvdb: String?) {
    fun isEmpty() = imdb == null && tmdb == null && tvdb == null
}

private val IMDB_LINK = Regex("imdb\\.com/(?:[A-Za-z-]{1,20}/){0,3}title/(tt\\d{4,10})")
private val TMDB_LINK = Regex("themoviedb\\.org/(movie|tv)/(\\d{1,12})")
private val TVDB_LINK = Regex("thetvdb\\.com/(?:dereferrer/series/|[^\\s]{0,200}?[?&]id=)(\\d{1,12})")

private fun idsInLinks(text: String): Linked {
    val tmdb = TMDB_LINK.find(text)
    return Linked(
        kind = when {
            tmdb != null -> if (tmdb.groupValues[1] == "movie") NfoKind.Movie else NfoKind.Show
            TVDB_LINK.containsMatchIn(text) -> NfoKind.Show
            else -> null
        },
        imdb = IMDB_LINK.find(text)?.groupValues?.get(1),
        tmdb = tmdb?.groupValues?.get(2),
        tvdb = TVDB_LINK.find(text)?.groupValues?.get(1),
    )
}

private fun decodeNfo(bytes: ByteArray): String {
    fun at(i: Int) = bytes.getOrElse(i) { 0 }.toInt() and 0xFF
    if (at(0) == 0xFE && at(1) == 0xFF) return utf16(bytes, 2, bigEndian = true)
    if (at(0) == 0xFF && at(1) == 0xFE) return utf16(bytes, 2, bigEndian = false)
    val start = if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) 3 else 0
    val head = bytes.copyOfRange(start, minOf(bytes.size, start + 200)).map { (it.toInt() and 0xFF).toChar() }.joinToString("")
    val declared = Regex("encoding\\s*=\\s*[\"']([^\"']+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.lowercase()
    if (declared in LATIN1) return CharArray(bytes.size - start) { (bytes[start + it].toInt() and 0xFF).toChar() }.concatToString()
    return bytes.decodeToString(start, bytes.size)
}

private val LATIN1 = setOf("iso-8859-1", "latin1", "windows-1252", "cp1252")

private fun utf16(bytes: ByteArray, start: Int, bigEndian: Boolean): String {
    val chars = CharArray((bytes.size - start) / 2) {
        val a = bytes[start + it * 2].toInt() and 0xFF
        val b = bytes[start + it * 2 + 1].toInt() and 0xFF
        (if (bigEndian) (a shl 8) or b else (b shl 8) or a).toChar()
    }
    return chars.concatToString()
}
