package app.yonto.content.library

/** How a 3D film's two pictures share a frame, in words that say nothing else. */
private val THREE_D_PACKED = setOf("hsbs", "h-sbs", "half-sbs", "fsbs", "full-sbs", "htab", "h-tab", "half-tab", "ftab", "full-tab", "h-ou", "half-ou")

/** The same in words that are one only after `3D`: `Hou` is in many a Chinese title. */
private val THREE_D_LAYOUTS = setOf("sbs", "tab", "ou", "hou", "mvc")

/** Tags that only ever describe how a release was made, so a title ends where the first of them starts. */
private val STRONG_JUNK = setOf(
    "bluray", "blu", "bdrip", "brrip", "bdremux", "remux", "web-dl", "webdl", "web-rip", "webrip", "hdtv", "pdtv",
    "dvdrip", "dvdscr", "dvd", "hdrip", "hdcam", "hdts", "telesync", "vhsrip", "tvrip",
    "x264", "x265", "h264", "h265", "hevc", "avc", "xvid", "divx", "vc1", "mpeg2", "av1", "10bit", "8bit", "hi10p",
    "aac", "ac3", "eac3", "dd", "dd+", "ddp", "dts", "dtshd", "truehd", "atmos", "flac", "lpcm",
    "hdr", "hdr10", "hdr10+", "dv", "dovi", "4k", "8k", "uhd",
    "repack", "rerip", "remastered", "unrated", "uncut", "imax",
    "zh", "chs", "cht", "chi", "eng", "kor", "jpn",
) + THREE_D_PACKED

/** Words that are often a release's tags and sometimes a title's, so they never end a title; they only end an episode's. */
private val WEAK_JUNK = setOf(
    "web", "hd", "sd", "hq", "nf", "amzn", "dsnp", "hmax", "atvp", "hulu", "multi", "dual", "eng", "sub", "subs",
    "subbed", "dubbed", "complete", "proper", "internal", "extended", "cam", "ts", "ma",
)

private val EDITION_FIRST_WORDS = setOf("extended", "directors", "director's", "theatrical")
private val EDITION_LAST_WORDS = setOf("cut", "edition", "version")

internal val CJK_JUNK = listOf("国语", "粤语", "中字", "双语", "简繁", "简体", "繁体", "内封", "内嵌", "外挂", "高清", "蓝光", "超清", "全集", "字幕")

private val RESOLUTION = Regex("^\\d{3,4}[pi]$|^\\d{3,4}x\\d{3,4}$", RegexOption.IGNORE_CASE)
private val AUDIO_WITH_CHANNELS = Regex("^(dd|ddp|aac|ac3|eac3|dts|truehd|flac|opus)\\+?\\d{0,2}$", RegexOption.IGNORE_CASE)
private val TOTAL_COUNT = Regex("全[0-9]+[集话話季]")
private val CRC = Regex("^[0-9a-f]{8}$", RegexOption.IGNORE_CASE)

internal fun isStrongJunk(token: String): Boolean {
    val lower = token.lowercase()
    if (lower in STRONG_JUNK || RESOLUTION.matches(lower) || AUDIO_WITH_CHANNELS.matches(lower)) return true
    val head = lower.substringBefore('-')
    if (head.isNotEmpty() && head != lower && (head in STRONG_JUNK || RESOLUTION.matches(head) || AUDIO_WITH_CHANNELS.matches(head))) return true
    return CJK_JUNK.any { it in token } || TOTAL_COUNT.containsMatchIn(token)
}

/** Tags that start a title as readily as they end one (`Uncut Gems`, `Remastered`), so they never end it from the first word. */
private val TITLE_WORD_TAGS = setOf("uncut", "unrated", "remastered", "imax", "repack", "rerip", "dd", "dv", "avc", "uhd", "zh", "chs", "cht", "chi", "eng", "kor", "jpn")

internal fun isTitleWordTag(token: String): Boolean = token.lowercase() in TITLE_WORD_TAGS

internal fun isWeakJunk(token: String): Boolean = token.lowercase() in WEAK_JUNK

internal fun isChecksum(content: String): Boolean = CRC.matches(content) && content.any { it.isLetter() }

/** How many tokens from [at] are an edition ("Extended Cut"), or 0. */
internal fun editionLength(tokens: List<String>, at: Int): Int {
    val first = tokens[at].lowercase()
    val second = tokens.getOrNull(at + 1)?.lowercase()
    return if (first in EDITION_FIRST_WORDS && second != null && second in EDITION_LAST_WORDS) 2 else 0
}

/**
 * How many tokens from [at] say how a 3D film is stored (`3D SBS`, `3D Half OU`), or 0. `3D` on its own is as likely the
 * title's (`Piranha 3D`), and so are the layouts with no `3D` before them.
 */
internal fun threeDLength(tokens: List<String>, at: Int): Int {
    fun word(n: Int) = tokens.getOrNull(at + n)?.lowercase()
    fun isLayout(word: String?) = word in THREE_D_LAYOUTS || word in THREE_D_PACKED
    return when {
        word(0).orEmpty().startsWith("3d-") && isLayout(word(0)?.removePrefix("3d-")) -> 1
        word(0) != "3d" -> 0
        isLayout(word(1)) -> 2
        word(1) in setOf("half", "full", "h") && word(2) in THREE_D_LAYOUTS -> 3
        else -> 0
    }
}

private val GLUED_PART = Regex("^(cd|disc|disk|dvd|pt|part)\\d{1,2}$", RegexOption.IGNORE_CASE)
private val DISC_WORDS = setOf("cd", "disc", "disk")

/** How many tokens from [at] name a disc or a part of a split film (`CD1`, `part2`, `Disc 2`), or 0; a spaced `Part 1` is a title's own (`Deathly Hallows Part 1`). */
internal fun discLength(tokens: List<String>, at: Int): Int {
    val token = tokens[at]
    if (GLUED_PART.matches(token)) return 1
    val number = tokens.getOrNull(at + 1)
    return if (token.lowercase() in DISC_WORDS && number != null && number.length <= 2 && number.all { it in '0'..'9' }) 2 else 0
}

internal val COUNTRY_TAGS = setOf("us", "uk", "au", "ca", "nz", "jp", "kr", "de", "fr", "cn", "tw", "hk")

private val SPECIALS_FOLDERS = setOf("specials", "special", "特别篇", "特典", "sp")

internal fun isSpecialsFolder(name: String): Boolean = name.trim().lowercase() in SPECIALS_FOLDERS

/** Folders that hold a collection rather than name a title, so a title is never taken from one. */
private val CONTAINER_FOLDERS = setOf(
    "movies", "movie", "films", "film", "tv", "tv shows", "tvshows", "series", "shows", "anime", "video", "videos", "downloads",
    "download", "media", "电影", "电视剧", "剧集", "动漫", "番剧", "影视", "电视", "动画", "películas", "peliculas", "series tv",
)

private val DISC_FOLDER = Regex("^(video[ _]ts|bdmv|stream)$", RegexOption.IGNORE_CASE)

internal fun isContainerName(title: String): Boolean = title.trim().lowercase() in CONTAINER_FOLDERS || DISC_FOLDER.matches(title.trim())

/** A file called just this says nothing about what it is; its folder might. */
private val GENERIC_FILE_TITLES = setOf("movie", "video", "film", "main", "title", "index", "电影", "视频")

private val NUMBERED_PART = Regex("^(part|pt|disc|disk|cd|dvd)[ _]?\\d{1,2}$", RegexOption.IGNORE_CASE)

internal fun isGenericFileTitle(title: String): Boolean = title.trim().lowercase() in GENERIC_FILE_TITLES || NUMBERED_PART.matches(title.trim())

private val EXTRA_FOLDERS = setOf("extras", "featurettes", "sample", "samples", "trailers", "behind the scenes", "bonus", "deleted scenes", "interviews", "shorts", "scenes")

internal fun isExtraFolder(name: String): Boolean = name.trim().lowercase() in EXTRA_FOLDERS

private val CREDITLESS = Regex("(^|[^a-z])(?:nc ?op|nc ?ed|creditless)(?![a-z])")

/** Emby's and Jellyfin's other endings of what comes with a film. */
private val EXTRA_ENDINGS = listOf("-behindthescenes", "-deleted")

/** More of them, each a word a title or a release's group ends with too. */
private val UNSURE_EXTRA_ENDINGS = listOf("-interview", "-scene", "-short", "-other")

private fun isBareNumber(part: String) = part.length in 1..4 && part.all { it in '0'..'9' } && !isYear(part)

private val NAME_PARTS = Regex("[ ._()\\[\\]-]+")

/**
 * Whether one of [UNSURE_EXTRA_ENDINGS] ends the name [lower] as an extra's: not with hyphens for spaces (`the-interview`,
 * `the-big-short`), nor in an episode's title (`S01E02 - Crime-Scene`), nor as the group after a release's tags (`H.264-SCENE`).
 * A number on its own (`03 - Crime-Scene`) may be an episode's too, by its folder or its neighbours, which a name can't tell.
 */
private fun hasUnsureExtraEnding(lower: String): Boolean {
    val before = lower.removeSuffix(UNSURE_EXTRA_ENDINGS.firstOrNull(lower::endsWith) ?: return false)
    val parts = before.split(NAME_PARTS)
    return before.any { it in " ._" } && parts.none { it == "web" || isStrongJunk(it) || isBareNumber(it) } && !parseFileName(lower).isEpisode
}

/** Whether a video called [fileName] is a trailer, a sample or another thing that comes with a film. */
fun comesWithAFilm(fileName: String): Boolean = isExtraFileName(fileName.substringBeforeLast('.'))

internal fun isExtraFileName(stem: String): Boolean {
    val lower = stem.trim().lowercase()
    return CREDITLESS.containsMatchIn(lower) || EXTRA_ENDINGS.any(lower::endsWith) || hasUnsureExtraEnding(lower) || lower == "sample" || lower == "trailer" || listOf("-trailer", ".trailer", " trailer", "-sample", ".sample", " sample", "-featurette").any { lower.endsWith(it) }
}
