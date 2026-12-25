package app.yonto.content.library

import app.yonto.content.ExternalIds
import app.yonto.content.files.isVideoName
import app.yonto.content.net.normalizeNfkc

/** A date a daily show is known by instead of a season and an episode number. */
data class AirDate(val year: Int, val month: Int, val day: Int)

/**
 * What a video's name says about it, read by the conventions Kodi, Plex, Jellyfin, Emby and releases name files by.
 *
 * [title] is the film's or the series' title, blank when the name carries none. [episodes] has
 * more than one number for a file that holds several (`S01E01-E02`).
 */
data class ParsedName(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episodes: List<Int> = emptyList(),
    val airDate: AirDate? = null,
    val episodeTitle: String? = null,
    val ids: ExternalIds = ExternalIds(),
) {
    val isEpisode: Boolean get() = episodes.isNotEmpty() || airDate != null
}

/** What a folder's name says: a show or film folder has a [title], a season folder a [season], a pack both. */
data class ParsedFolder(val title: String, val year: Int?, val season: Int?, val ids: ExternalIds = ExternalIds())

private const val FIRST_YEAR = 1900
private const val LAST_YEAR = 2030
private const val MAX_RANGE = 100

/**
 * Parses a video's file name. A bare number is an episode only with [inSeasonFolder], because
 * `Rocky - 3.mkv` is a film and `Season 1/03.mkv` is not.
 */
fun parseFileName(fileName: String, inSeasonFolder: Boolean = false): ParsedName = readFileName(fileName, inSeasonFolder).parsed

/**
 * A number a name read as a film may still be an episode by (`Frieren 01`, `Show - 1071 - Title`, `Show (1999) - Episode 1071`),
 * which only a run of them in one folder decides. [title] is the name's without the number, [afterHyphen] says a hyphen
 * in the title comes before it (not one after the year), and a [bare] number is the whole name (`1071.mkv`).
 */
internal data class RunNumber(
    val title: String,
    val digits: String,
    val afterHyphen: Boolean = false,
    val episodeTitle: String? = null,
    val bare: Boolean = false,
) {
    val number = digits.toInt()
    val padded get() = digits.length >= 2 && digits.startsWith('0')
}

internal class FileNameReading(val parsed: ParsedName, val run: RunNumber?)

internal fun readFileName(fileName: String, inSeasonFolder: Boolean): FileNameReading = interpret(prepare(stemOf(fileName), inSeasonFolder), inSeasonFolder)

/** The ids [parseFileName] reads from a name, without reading the rest of it. */
internal fun idsInFileName(fileName: String): ExternalIds = idsIn(normalizeNfkc(stemOf(fileName)))

private fun stemOf(fileName: String) = if (isVideoName(fileName)) fileName.substringBeforeLast('.') else fileName

fun parseFolderName(name: String): ParsedFolder {
    if (isSpecialsFolder(name)) return ParsedFolder("", null, 0)
    val parsed = interpret(prepare(name, bareNumbers = false), bareNumbers = false).parsed
    return ParsedFolder(parsed.title, parsed.year, parsed.season, parsed.ids)
}

/** A camera's counter, a timestamp or a disc's stream number: a name made by a machine, which no folder can title. */
internal fun isMachineName(fileName: String): Boolean =
    isMachineName(prepare(if (isVideoName(fileName)) fileName.substringBeforeLast('.') else fileName, bareNumbers = false).tokens)

private fun isMachineName(tokens: List<String>): Boolean {
    if (CAMERA_NAME.matches(tokens.joinToString(" "))) return true
    if (tokens.isNotEmpty() && tokens.all { t -> t.all { it in '0'..'9' } } && tokens.any { it.length > 4 }) return true
    // A date followed by a time of day (`2023-07-14 10.22.31`) is when a phone made it, not when a show aired.
    return tokens.indices.any { i ->
        val date = dateAt(tokens, i) ?: return@any false
        val time = tokens.drop(i + date.second).dropWhile { it.equals("at", ignoreCase = true) }
        time.size >= 2 && TWO_DIGITS.matches(time[0]) && TWO_DIGITS.matches(time[1])
    }
}

private class Prepared(val tokens: List<String>, val fansubStyle: Boolean, val ids: ExternalIds = ExternalIds())

private val LEADING_GROUP = Regex("^\\s*(?:\\[([^\\]]*)]|【([^】]*)】)")
private val INLINE_BRACKET = Regex("[\\[【(（]([^\\]】)）\\[(]*)[\\]】)）]")
private val BRACKETED_EPISODE = Regex("^\\d{1,4}(?:v\\d)?$")
private val YEAR_TEXT = Regex("^(?:19|20)\\d{2}$")
private val YEAR_RANGE = Regex("^((?:19|20)\\d{2})\\s*[-–]\\s*(?:19|20)\\d{2}$")
private val ID_TAG = Regex("[\\[{(]\\s*(tmdb|imdb|tvdb)(?:id)?\\s*[-=:]\\s*(tt\\d+|\\d+)\\s*[\\]})]", RegexOption.IGNORE_CASE)
private val LEADING_SITE = Regex("^\\s*www\\.[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|net|org|tv|me|cc|to|io|vip|xyz|info|cn|club|top|site|ws|la|in)(?=[\\s_-]|\\.[a-z])\\s*[-–_]?\\s*", RegexOption.IGNORE_CASE)
private val CODEC_DOT = Regex("([hHxX])\\.(26[45])")
private val SURROUND = Regex("(^|[ ._-])[57]\\.1(?=$|[ ._-])")
private val SEPARATORS = Regex("[._]+")
private val STRAY_BRACKETS = Regex("[\\[\\](){}【】（）]")
private val SEASON_ZH = Regex("第\\s*([0-9]+|[零〇一二两三四五六七八九十百]+)\\s*季")
private val EPISODE_RANGE_ZH = Regex("第\\s*([0-9]+)\\s*[-~至到]\\s*([0-9]+)\\s*[集话話]")
private val EPISODE_ZH = Regex("第\\s*([0-9]+|[零〇一二两三四五六七八九十百]+)\\s*[集话話期]")
private val TOTAL_ZH = Regex("全\\s*[0-9一二三四五六七八九十百]+\\s*[集话話季]|[0-9]+\\s*集全|更新至?\\s*[0-9]+\\s*[集话話]")
private val SEASON_WORD = Regex("(^|\\s)(?:season|temporada|temp)\\s*(\\d{1,3})(?=\\s|$)", RegexOption.IGNORE_CASE)
private val NUMBER_WORDS = listOf(
    "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen",
    "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty",
)
private val ORDINAL_WORDS = listOf(
    "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "eleventh", "twelfth", "thirteenth",
    "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth", "nineteenth", "twentieth",
)
private val SPELLED_SEASON = Regex("(^|\\s)(season|temporada)\\s+(${NUMBER_WORDS.joinToString("|")})(?=\\s|$)", RegexOption.IGNORE_CASE)
private val ORDINAL_SEASON = Regex("(^|\\s)(?:(\\d{1,2})(?:st|nd|rd|th)|(${ORDINAL_WORDS.joinToString("|")}))\\s+season(?=\\s|$)", RegexOption.IGNORE_CASE)
private val T_SEASON = Regex("(^|\\s)[tT](\\d{1,3})(?=\\s+[eE]\\d)")
private val HASH_EPISODE = Regex("(\\s)#(\\d{1,4})(?=\\s|$)")
private val SPECIAL_EPISODE = Regex("(\\s)(?:ova|oad|sp|special)\\s*(\\d{1,3})(?=\\s|$)", RegexOption.IGNORE_CASE)
private val DAY_FIRST_DATE = Regex("(^|[^0-9])(\\d{2})[.\\-/](\\d{2})[.\\-/]((?:19|20)\\d{2})(?![0-9])")
private val EPISODE_WORD = Regex("(^|\\s)(episodes?|episodio|cap[ií]tulo|CAP[ÍI]TULO|cap|ep)\\s*(\\d{1,4}|${NUMBER_WORDS.joinToString("|")})(?=\\s|$)", RegexOption.IGNORE_CASE)
private val FILM_EPISODE_WORDS = setOf("episode", "episodes", "episodio")
private val YEAR_WORD = Regex("(^|\\s)(?:19|20)\\d{2}(?=\\s|$)")
private val GLUED_EPISODE = Regex("([^\\sA-Za-z0-9-])([sStT]\\d{1,3}[eE]\\d)|([\\u3400-\\u9fff])([eE]\\d{1,3})(?=\\s|$)")
private val CJK_YEAR = Regex("([\\u3400-\\u9fff])((?:19|20)\\d{2})(?!\\d)")
private val SEASON_TOKEN = Regex("(^|\\s)[sS]\\d{1,3}(?=\\s|$)")

// NFKC, so a Mac's decomposed accents and a CJK keyboard's fullwidth digits and brackets read as the plain ones.
private fun prepare(raw: String, bareNumbers: Boolean): Prepared {
    var text = normalizeNfkc(raw)
    val ids = idsIn(text)
    text = LEADING_SITE.replace(ID_TAG.replace(text, " "), "")
    val groups = mutableListOf<String>()
    while (true) {
        val match = LEADING_GROUP.find(text) ?: break
        groups += (match.groups[1] ?: match.groups[2])!!.value
        text = text.substring(match.range.last + 1)
    }
    val body = INLINE_BRACKET.replace(text) { bracketToken(it.groupValues[1], fansub = groups.isNotEmpty()) }
    if (groups.isNotEmpty() && body.none { it.isLetterOrDigit() }) return fromBrackets(groups, ids)
    val fansub = groups.isNotEmpty() || INLINE_BRACKET.findAll(text).any { isStrongJunk(it.groupValues[1].trim()) }
    return Prepared(tokenise(body, looseEpisodes = fansub || bareNumbers), fansub, ids)
}

// Plex's `{tmdb-603}` and Jellyfin's and Emby's `[imdbid-tt0133093]`: an id the viewer wrote down is better than any guess from the title.
private fun idsIn(text: String): ExternalIds {
    val tags = ID_TAG.findAll(text).map { it.groupValues[1].lowercase() to it.groupValues[2].lowercase() }.toList()
    fun first(kind: String, valid: (String) -> Boolean) = tags.firstOrNull { (name, id) -> name == kind && valid(id) }?.second
    return ExternalIds(
        tmdb = first("tmdb") { it.all(Char::isDigit) },
        imdb = first("imdb") { it.startsWith("tt") },
        tvdb = first("tvdb") { it.all(Char::isDigit) },
    )
}

// `[Group][Title][03][1080p]` has no text outside its brackets, so the title and the number come from inside them.
private fun fromBrackets(groups: List<String>, ids: ExternalIds): Prepared {
    val candidates = if (groups.size > 1) groups.drop(1) else groups
    val title = candidates.firstOrNull { c -> c.any { it.isLetter() } && !isStrongJunk(c.trim()) && !isChecksum(c.trim()) }?.trim().orEmpty()
    val number = candidates.firstOrNull { c -> c.trim().length in 1..4 && c.trim().all { it in '0'..'9' } }?.trim()
    val text = if (number != null) "$title - $number" else title
    return Prepared(tokenise(text, looseEpisodes = true), fansubStyle = true, ids = ids)
}

private fun bracketToken(content: String, fansub: Boolean): String {
    val trimmed = content.trim()
    return when {
        YEAR_TEXT.matches(trimmed) -> " $trimmed "
        YEAR_RANGE.matches(trimmed) -> " ${YEAR_RANGE.matchEntire(trimmed)!!.groupValues[1]} "
        fansub && BRACKETED_EPISODE.matches(trimmed) -> " - $trimmed "
        trimmed.lowercase() in COUNTRY_TAGS -> " ${trimmed.uppercase()} "
        else -> " "
    }
}

// `Episode 4` is a marker first in a name, or after a season, a hyphen with no year, or in a fansub name or season folder; after a bare title it is `Star Wars Episode 4`.
private fun tokenise(input: String, looseEpisodes: Boolean): List<String> {
    var text = DAY_FIRST_DATE.replace(input) { m ->
        val day = m.groupValues[2].toInt()
        val month = m.groupValues[3].toInt()
        // Only a day over 12 is certain to come first: `03.04.2023` is as much April 3rd as March 4th.
        if (day in 13..31 && month in 1..12) "${m.groupValues[1]}${m.groupValues[4]}-${m.groupValues[3]}-${m.groupValues[2]}" else m.value
    }
    text = CODEC_DOT.replace(text) { it.groupValues[1] + it.groupValues[2] }
    text = SURROUND.replace(text) { it.groupValues[1] }
    if (' ' !in text && '.' !in text && '_' !in text && text.count { it == '-' } >= 2) text = text.replace('-', ' ')
    text = SEPARATORS.replace(text, " ")
    text = STRAY_BRACKETS.replace(text, " ")
    text = text.replace('–', '-').replace('—', '-')
    text = TOTAL_ZH.replace(text, " ")
    for (junk in CJK_JUNK) text = text.replace(junk, " $junk ")
    text = CJK_YEAR.replace(text) { "${it.groupValues[1]} ${it.groupValues[2]}" }
    text = SEASON_ZH.replace(text) { " S${chineseNumber(it.groupValues[1])} " }
    text = EPISODE_RANGE_ZH.replace(text) { " E${it.groupValues[1]}-E${it.groupValues[2]} " }
    text = EPISODE_ZH.replace(text) { " E${chineseNumber(it.groupValues[1])} " }
    val spelledSource = text
    text = SPELLED_SEASON.replace(text) { m ->
        if (endsSeasonName(spelledSource, m.range.last + 1)) "${m.groupValues[1]}S${numberOfWord(m.groupValues[3])}" else m.value
    }
    text = ORDINAL_SEASON.replace(text) { m ->
        val number = m.groupValues[2].ifEmpty { (ORDINAL_WORDS.indexOf(m.groupValues[3].lowercase()) + 1).toString() }
        if (endsSeasonName(spelledSource, m.range.last + 1)) "${m.groupValues[1]}S$number" else m.value
    }
    text = T_SEASON.replace(text) { "${it.groupValues[1]}S${it.groupValues[2]}" }
    text = HASH_EPISODE.replace(text) { "${it.groupValues[1]}E${it.groupValues[2]}" }
    // `Operation Special 7 1999` is a film; a special is one after a hyphen or in a fansub name, or in a name with no year.
    val specialSource = text
    text = SPECIAL_EPISODE.replace(text) { m ->
        val afterHyphen = specialSource.substring(0, m.range.first).trimEnd().endsWith("-")
        if (looseEpisodes || afterHyphen || !YEAR_WORD.containsMatchIn(specialSource)) "${m.groupValues[1]}S0E${m.groupValues[2]}" else m.value
    }
    text = SEASON_WORD.replace(text) { "${it.groupValues[1]}S${it.groupValues[2]}" }
    val beforeEpisodeWords = text
    val hasYear = YEAR_WORD.containsMatchIn(text)
    text = EPISODE_WORD.replace(text) { m ->
        val before = beforeEpisodeWords.substring(0, m.range.first + m.groupValues[1].length)
        val afterHyphen = before.trimEnd().endsWith("-") && !hasYear
        val marker = looseEpisodes || m.groupValues[2].lowercase() !in FILM_EPISODE_WORDS || before.isBlank() || afterHyphen || SEASON_TOKEN.containsMatchIn(before)
        if (marker) "${m.groupValues[1]}E${numberOfWord(m.groupValues[3])}" else m.value
    }
    text = GLUED_EPISODE.replace(text) { "${it.groupValues[1].ifEmpty { it.groupValues[3] }} ${it.groupValues[2].ifEmpty { it.groupValues[4] }}" }
    return text.split(' ', '\t').filter { it.isNotEmpty() }.dropWhile { it == "-" }
}

private fun numberOfWord(text: String): String = text.toIntOrNull()?.toString() ?: (NUMBER_WORDS.indexOf(text.lowercase()) + 1).toString()

// `Show 2nd Season - 05` names a season; `The Second Season Wasnt Real` is a title, so the words after decide.
private fun endsSeasonName(text: String, from: Int): Boolean {
    val next = text.substring(from).trim().substringBefore(' ')
    return next.isEmpty() || next == "-" || (next[0].isDigit() && !isYear(next)) || EPISODE_ONLY.matches(next) || next.lowercase() in setOf("episode", "ep") ||
        isStrongJunk(next) || isWeakJunk(next)
}

private const val MARKER = "[eE]|[xX](?!26[45])"
private val SEASON_EPISODE = Regex("^[sStT](\\d{1,3})(?:$MARKER)(\\d{1,4})(.*)$")
private val SEASON_ONLY = Regex("^[sS](\\d{1,3})$")
private val EPISODE_ONLY = Regex("^[eE](\\d{1,4})(.*)$")
private val CROSS = Regex("^(\\d{1,2})[xX](\\d{2,3})(.*)$")
private val BARE_NUMBER = Regex("^(\\d{1,4})(?:v\\d)?$")
private val DASHED_DATE = Regex("^(\\d{4})[-/](\\d{2})[-/](\\d{2})$")
private val COMPACT_DATE = Regex("^(\\d{4})(\\d{2})(\\d{2})$")
private val YEAR_TOKEN = Regex("^(\\d{4})(?:-[A-Za-z0-9]+)?$")
private val TWO_DIGITS = Regex("^\\d{2}$")
// Its season may be said again, as in `1x02-1x03`.
private val RANGE_PART = Regex("^([-+]?)(?:[sStT]?(\\d{1,3})(?=[eExX]\\d))?((?:$MARKER)?)(\\d{1,4})")

private class Episode(val season: Int?, val numbers: List<Int>, val length: Int)

private fun interpret(prepared: Prepared, bareNumbers: Boolean): FileNameReading {
    val tokens = prepared.tokens
    var titleEnd = -1
    var season: Int? = null
    var episodes = emptyList<Int>()
    var date: AirDate? = null
    var year: Int? = null
    var episodeStart = -1

    fun cut(at: Int) {
        if (titleEnd < 0) titleEnd = at
    }

    var i = 0
    while (i < tokens.size) {
        val episode = episodeAt(tokens, i)
        val dated = dateAt(tokens, i)
        val token = tokens[i]
        when {
            episode != null -> {
                cut(i)
                if (episodes.isEmpty() && episode.numbers.isNotEmpty()) {
                    episodes = episode.numbers
                    episodeStart = i + episode.length
                }
                if (season == null) season = episode.season
                i += episode.length
            }
            dated != null -> {
                cut(i)
                if (date == null) {
                    date = dated.first
                    episodeStart = i + dated.second
                }
                i += dated.second
            }
            isYear(token) && (i > 0 || titleEnd >= 0) -> {
                val at = lastOfYearRun(tokens, i)
                cut(at)
                if (year == null) year = yearOf(tokens[at])
                i = at + 1
            }
            isStrongJunk(token) && !(i == 0 && isTitleWordTag(token)) -> {
                cut(i)
                i++
            }
            editionLength(tokens, i) > 0 -> {
                cut(i)
                i += editionLength(tokens, i)
            }
            threeDLength(tokens, i) > 0 -> {
                cut(i)
                i += threeDLength(tokens, i)
            }
            discLength(tokens, i) > 0 -> {
                cut(i)
                i += discLength(tokens, i)
            }
            token == "-" && episodes.isEmpty() && date == null && bareEpisodeAfterDash(tokens, i, prepared.fansubStyle || bareNumbers) != null -> {
                cut(i)
                episodes = listOf(bareEpisodeAfterDash(tokens, i, prepared.fansubStyle || bareNumbers)!!)
                episodeStart = i + 2
                i += 2
            }
            else -> i++
        }
    }

    if (bareNumbers && episodes.isEmpty() && date == null) {
        val end = if (titleEnd < 0) tokens.size else titleEnd
        val first = tokens.firstOrNull()?.let { BARE_NUMBER.matchEntire(it) }
        val last = tokens.getOrNull(end - 1)?.let { BARE_NUMBER.matchEntire(it) }
        when {
            first != null && !isYear(tokens[0]) -> {
                episodes = listOf(first.groupValues[1].toInt())
                titleEnd = 0
                episodeStart = 1
            }
            last != null && end > 1 && !isYear(tokens[end - 1]) -> {
                episodes = listOf(last.groupValues[1].toInt())
                titleEnd = end - 1
                episodeStart = end
            }
        }
    }

    val end = if (titleEnd < 0) tokens.size else titleEnd
    val title = tidy(tokens.subList(0, end))
    val episodeTitle = if (episodeStart >= 0) tidy(episodeTitleTokens(tokens, episodeStart)).ifBlank { null } else null
    val parsed = ParsedName(
        title = if (isMachineName(tokens)) "" else title,
        year = year,
        season = season,
        episodes = episodes,
        airDate = date,
        episodeTitle = episodeTitle,
        ids = prepared.ids,
    )
    return FileNameReading(parsed, if (parsed.isEpisode || season != null || parsed.title.isEmpty()) null else runNumberIn(tokens, end))
}

private val RUN_DIGITS = Regex("^\\d{1,4}$")

// The number ends the title (`Frieren 01`), or follows a hyphen or the word `Episode` in the title or straight after its year.
private fun runNumberIn(tokens: List<String>, titleEnd: Int): RunNumber? {
    val afterYear = titleEnd < tokens.size && isYear(tokens[titleEnd])
    for (at in 1 until tokens.size) {
        val token = tokens[at]
        if (!RUN_DIGITS.matches(token) || isYear(token)) continue
        val before = tokens[at - 1]
        val hyphened = before.endsWith('-')
        val start = when {
            before.lowercase() in FILM_EPISODE_WORDS -> if (tokens.getOrNull(at - 2) == "-") at - 2 else at - 1
            before == "-" -> at - 1
            hyphened || at == titleEnd - 1 -> at
            else -> continue
        }
        if (!marksTitle(start, titleEnd, afterYear)) continue
        val rest = if (tokens.getOrNull(at + 1) == "-") at + 2 else at + 1
        // `Movie (2010) - 1` is as much a sequel as `Movie 1`, so a hyphen after the year is no episode style.
        return RunNumber(tidy(tokens.subList(0, minOf(start, titleEnd))), token, hyphened && start < titleEnd, tidy(episodeTitleTokens(tokens, rest)).ifBlank { null })
    }
    return null
}

private fun marksTitle(start: Int, titleEnd: Int, afterYear: Boolean): Boolean =
    start >= 1 && (start < titleEnd || (afterYear && start == titleEnd + 1))

// `01x02 - 01x03` spans the episodes `S01E02-E03` does.
private fun episodeAt(tokens: List<String>, i: Int): Episode? {
    val first = episodeMarkerAt(tokens, i) ?: return null
    if (first.season == null || first.numbers.isEmpty()) return first
    var numbers = first.numbers
    var length = first.length
    while (tokens.getOrNull(i + length) == "-" && i + length + 1 < tokens.size) {
        val next = episodeMarkerAt(tokens, i + length + 1)?.takeIf { it.season == first.season && it.numbers.isNotEmpty() } ?: break
        if (next.numbers.first() - numbers.last() !in 1..MAX_RANGE) break
        numbers = numbers + (numbers.last() + 1 until next.numbers.first()) + next.numbers
        length += 1 + next.length
    }
    return Episode(first.season, numbers, length)
}

private fun episodeMarkerAt(tokens: List<String>, i: Int): Episode? {
    val token = tokens[i]
    SEASON_EPISODE.matchEntire(token)?.let { m ->
        val rest = m.groupValues[3]
        val season = m.groupValues[1].toInt()
        if (rest.isEmpty() || rest[0] in "-+eExX") return Episode(season, episodeNumbers(m.groupValues[2].toInt(), rest, season), 1)
    }
    CROSS.matchEntire(token)?.let { m ->
        val rest = m.groupValues[3]
        val season = m.groupValues[1].toInt()
        if (rest.isEmpty() || rest[0] in "-+xX") return Episode(season, episodeNumbers(m.groupValues[2].toInt(), rest, season), 1)
    }
    EPISODE_ONLY.matchEntire(token)?.let { m ->
        val rest = m.groupValues[2]
        if (rest.isEmpty() || rest[0] in "-+eE") return Episode(null, episodeNumbers(m.groupValues[1].toInt(), rest), 1)
    }
    SEASON_ONLY.matchEntire(token)?.let { m ->
        val number = m.groupValues[1].toInt()
        val next = tokens.getOrNull(i + 1)?.let { EPISODE_ONLY.matchEntire(it) }
        if (next != null && (next.groupValues[2].isEmpty() || next.groupValues[2][0] in "-+eE")) {
            return Episode(number, episodeNumbers(next.groupValues[1].toInt(), next.groupValues[2], number), 2)
        }
        return Episode(number, emptyList(), 1)
    }
    return null
}

// `E01E02` lists two episodes and `E01-E03` or `E01-03` spans three; a trailing `-GROUP` or `-1080p` is neither.
private fun episodeNumbers(first: Int, rest: String, season: Int? = null): List<Int> {
    val numbers = mutableListOf(first)
    var remaining = rest
    while (remaining.isNotEmpty()) {
        val part = RANGE_PART.find(remaining) ?: break
        val (separator, sameSeason, marker, digits) = part.destructured
        if (sameSeason.isNotEmpty() && sameSeason.toInt() != season) break
        val after = remaining.getOrNull(part.value.length)
        val endsCleanly = after == null || after == '-' || after == '+' || (after in "eExX" && remaining.getOrNull(part.value.length + 1)?.isDigit() == true)
        if (!endsCleanly || (separator.isEmpty() && marker.isEmpty())) break
        val number = digits.toInt()
        if (separator == "-" && number > numbers.last() && number - numbers.last() <= MAX_RANGE) {
            numbers += (numbers.last() + 1)..number
        } else if (separator != "-") {
            numbers += number
        } else {
            break
        }
        remaining = remaining.substring(part.value.length)
    }
    return numbers
}

private fun dateAt(tokens: List<String>, i: Int): Pair<AirDate, Int>? {
    val token = tokens[i]
    fun valid(y: String, m: String, d: String): AirDate? {
        val date = AirDate(y.toInt(), m.toInt(), d.toInt())
        return date.takeIf { it.year in FIRST_YEAR..LAST_YEAR && it.month in 1..12 && it.day in 1..31 }
    }
    DASHED_DATE.matchEntire(token)?.let { m -> valid(m.groupValues[1], m.groupValues[2], m.groupValues[3])?.let { return it to 1 } }
    COMPACT_DATE.matchEntire(token)?.let { m -> valid(m.groupValues[1], m.groupValues[2], m.groupValues[3])?.let { return it to 1 } }
    val month = tokens.getOrNull(i + 1)
    val day = tokens.getOrNull(i + 2)
    if (token.length == 4 && token.all { it in '0'..'9' } && month != null && day != null && TWO_DIGITS.matches(month) && TWO_DIGITS.matches(day)) {
        valid(token, month, day)?.let { return it to 3 }
    }
    return null
}

private fun yearOf(token: String): Int? = YEAR_TOKEN.matchEntire(token)?.groupValues?.get(1)?.toInt()?.takeIf { it in FIRST_YEAR..LAST_YEAR }

internal fun isYear(token: String): Boolean = yearOf(token) != null

// `Wonder Woman 1984 2020`: the year is the last of a run, and the earlier ones are part of the title.
private fun lastOfYearRun(tokens: List<String>, from: Int): Int {
    var at = from
    while (true) {
        val next = if (tokens.getOrNull(at + 1) == "-") at + 2 else at + 1
        if (next >= tokens.size || !isYear(tokens[next]) || dateAt(tokens, next) != null) return at
        at = next
    }
}

// Outside a fansub name or a season folder only a zero-padded number is an episode (`Naruto - 001`); `Rocky - 3` is a film.
private fun bareEpisodeAfterDash(tokens: List<String>, dash: Int, structured: Boolean): Int? {
    val next = tokens.getOrNull(dash + 1) ?: return null
    val match = BARE_NUMBER.matchEntire(next) ?: return null
    if (isYear(next)) return null
    val digits = match.groupValues[1]
    if (!structured && !(digits.length >= 2 && digits.startsWith('0'))) return null
    return digits.toInt()
}

private fun episodeTitleTokens(tokens: List<String>, from: Int): List<String> {
    var end = from
    while (end < tokens.size) {
        val token = tokens[end]
        val stops = isStrongJunk(token) || isWeakJunk(token) || isYear(token) || dateAt(tokens, end) != null ||
            episodeAt(tokens, end) != null || editionLength(tokens, end) > 0 || threeDLength(tokens, end) > 0
        if (stops) break
        end++
    }
    return tokens.subList(from, end)
}

private val CAMERA_NAME = Regex("^(?:(?:IMG|VID|MVI|DSC|PXL|PANO|MOV)[ _-]?\\d+|screen ?(?:recording|shot)|VTS[ _]\\d+).*$", RegexOption.IGNORE_CASE)

private fun tidy(tokens: List<String>): String =
    tokens.joinToString(" ").trim().trim('-', ':', ',', ' ').trim()

private val CHINESE_DIGITS = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)

internal fun chineseNumber(text: String): Int {
    text.toIntOrNull()?.let { return it }
    if (text.none { it == '十' || it == '百' }) return text.fold(0) { acc, c -> acc * 10 + (CHINESE_DIGITS[c] ?: 0) }
    var total = 0
    var current = 0
    for (c in text) {
        when (c) {
            '十' -> {
                total += (if (current == 0) 1 else current) * 10
                current = 0
            }
            '百' -> {
                total += (if (current == 0) 1 else current) * 100
                current = 0
            }
            else -> current = CHINESE_DIGITS[c] ?: 0
        }
    }
    return total + current
}
