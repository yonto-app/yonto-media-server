package app.yonto.content.files

private val SUBTITLE_MIME_TYPES = mapOf(
    "srt" to "application/x-subrip",
    "vtt" to "text/vtt",
    "ass" to "text/x-ssa",
    "ssa" to "text/x-ssa",
)

// What Chinese releases call their subtitles, which no language tag spells; `sc` would be Sardinian, which no release is in.
private val RELEASE_LANGUAGES = mapOf(
    "chs" to "zh-Hans", "sc" to "zh-Hans", "gb" to "zh-Hans",
    "cht" to "zh-Hant", "tc" to "zh-Hant", "big5" to "zh-Hant",
)

private val LANGUAGE_TAG = Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]{2,8})*")

private val LANGUAGE_NAMES = mapOf(
    "arabic" to "ar", "bengali" to "bn", "brazilian" to "pt-BR", "bulgarian" to "bg", "catalan" to "ca", "chinese" to "zh", "croatian" to "hr",
    "czech" to "cs", "danish" to "da", "dutch" to "nl", "english" to "en", "estonian" to "et", "finnish" to "fi", "french" to "fr", "german" to "de",
    "greek" to "el", "hebrew" to "he", "hindi" to "hi", "hungarian" to "hu", "icelandic" to "is", "indonesian" to "id", "italian" to "it",
    "japanese" to "ja", "korean" to "ko", "latvian" to "lv", "lithuanian" to "lt", "malay" to "ms", "norwegian" to "no", "persian" to "fa",
    "polish" to "pl", "portuguese" to "pt", "romanian" to "ro", "russian" to "ru", "serbian" to "sr", "slovak" to "sk", "slovenian" to "sl",
    "spanish" to "es", "swedish" to "sv", "tamil" to "ta", "telugu" to "te", "thai" to "th", "turkish" to "tr", "ukrainian" to "uk", "vietnamese" to "vi",
)

private val FORCED_MARKS = setOf("forced", "foreign")
private const val DEFAULT_MARK = "default"
private val HEARING_MARKS = setOf("sdh", "cc", "hi")
private val MARKS = FORCED_MARKS + DEFAULT_MARK + HEARING_MARKS - "hi"

/**
 * A subtitle file beside a video: the [language] its name gives, the [label] to show where the
 * language alone does not say which one it is (null where it does), and its [mimeType]. [isForced] is one of only what
 * the audio does not say, [isDefault] one its owner wants on, and [isForHearingImpaired] one that tells the sounds too.
 */
data class SiblingSubtitle(
    val entry: FileEntry,
    val language: String?,
    val label: String?,
    val mimeType: String,
    val isForced: Boolean = false,
    val isDefault: Boolean = false,
    val isForHearingImpaired: Boolean = false,
)

/**
 * The subtitles in [siblings] that belong to [video]: a name that is the video's own up to
 * its extension, then optionally tags (`Episode 1.zh.srt`, `Episode 1.en.forced.srt` for `Episode 1.mkv`).
 * One that goes with a longer name in [siblings] is that video's: `Alien.Covenant.en.srt` is not `Alien.mkv`'s beside `Alien.Covenant.mkv`.
 */
fun subtitlesBeside(video: FileEntry, siblings: List<FileEntry>): List<SiblingSubtitle> {
    val stem = video.name.substringBeforeLast('.', video.name)
    val longer = siblings.filter { it.isVideo() }.map { it.name.substringBeforeLast('.') }.filter { it.startsWith("$stem.", ignoreCase = true) }
    return siblings.mapNotNull { candidate ->
        val mimeType = SUBTITLE_MIME_TYPES[extensionOf(candidate.name)]
        if (candidate.isFolder || mimeType == null) return@mapNotNull null
        val candidateStem = candidate.name.substringBeforeLast('.')
        // Shares are often case-insensitive, so `movie.srt` goes with `Movie.mkv`.
        fun goesWith(name: String) = candidateStem.equals(name, ignoreCase = true) || candidateStem.startsWith("$name.", ignoreCase = true)
        if (!goesWith(stem) || longer.any(::goesWith)) return@mapNotNull null
        val tag = candidateStem.drop(stem.length).removePrefix(".")
        // `English(Commentary)` is English.
        val tags = tag.split('.', '(', ')').map { it.trim() }.filter { it.isNotEmpty() }
        val named = tags.indexOfFirst { it.lowercase() !in MARKS }
        val language = tags.getOrNull(named)?.let(::languageOf)
        // `hi` is Hindi, and after a language the hearing impaired.
        val marks = tags.filterIndexed { n, it -> it.lowercase() in MARKS || language != null && n > named && it.equals("hi", ignoreCase = true) }.map { it.lowercase() }
        val label = when {
            tag.isEmpty() -> candidate.name
            language != null && '.' !in tag && '(' !in tag -> null
            else -> tag
        }
        SiblingSubtitle(
            candidate, language, label, mimeType,
            isForced = marks.any { it in FORCED_MARKS },
            isDefault = DEFAULT_MARK in marks,
            isForHearingImpaired = marks.any { it in HEARING_MARKS },
        )
    }.sortedWith(compareBy(NaturalOrder) { it.entry.name })
}

private fun languageOf(tag: String): String? {
    val name = tag.lowercase()
    return RELEASE_LANGUAGES[name] ?: LANGUAGE_NAMES[name] ?: tag.takeIf(LANGUAGE_TAG::matches)?.replace('_', '-')
}
