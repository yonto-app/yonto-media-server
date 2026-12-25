package app.yonto.content.library

import app.yonto.content.net.normalizeNfkc

/**
 * What a source's label says about a picture's size: the height in pixels it claims, or null when
 * it claims nothing. Read from a quality field, a playback option's name or a title's tags alike.
 * A claim only: once a stream plays, what it really is outranks what it was called.
 */
object QualityTag {
    /**
     * The largest height any tag in [text] claims. A title can be named with a word that is also a
     * tag (Dash Cam, Mr. SD), so a text that may hold one is read with [ambiguous] false, which
     * leaves those out: a quality field means its tags, a title only its unmistakable ones.
     */
    fun heightOf(text: String, ambiguous: Boolean = true): Int? {
        val s = tagText(text)
        val latin = LATIN.filter { (token, _) -> (ambiguous || token !in AMBIGUOUS) && s.hasToken(token) }.values
        val cjk = CJK.filter { (token, _) -> token in s }.values
        return (latin + cjk).maxOrNull()
    }

    /** Latin tags are whole tokens, so "ts" is not found in "hits". */
    val LATIN = mapOf(
        "8k" to 4320, "4k" to 2160, "uhd" to 2160, "2160p" to 2160,
        "1080p" to 1080, "1080i" to 1080, "fhd" to 1080, "720p" to 720, "hd" to 720,
        "480p" to 480, "sd" to 480, "360p" to 360, "cam" to 360, "hdcam" to 360, "ts" to 360, "tc" to 360,
    )

    val CJK = mapOf(
        "全高清" to 1080, "蓝光" to 1080, "藍光" to 1080, "超清" to 1080, "原盘" to 1080, "原盤" to 1080,
        "高清" to 720, "标清" to 480, "標清" to 480, "枪版" to 360, "槍版" to 360, "抢先" to 360, "搶先" to 360,
    )

    /** Claims that are also English words or names (Dash Cam, Mr. SD), so a title keeps them as its own. */
    val AMBIGUOUS = setOf("cam", "ts", "tc", "sd")
}

/** [text] as its tags are looked for in it. */
internal fun tagText(text: String): String = normalizeNfkc(text).lowercase()

internal fun String.hasToken(token: String): Boolean {
    var from = 0
    while (true) {
        val at = indexOf(token, from)
        if (at < 0) return false
        val before = getOrNull(at - 1)
        val after = getOrNull(at + token.length)
        if ((before == null || !before.isAsciiAlphanumeric()) && (after == null || !after.isAsciiAlphanumeric())) return true
        from = at + 1
    }
}

fun Char.isAsciiAlphanumeric() = this in 'a'..'z' || this in '0'..'9'
