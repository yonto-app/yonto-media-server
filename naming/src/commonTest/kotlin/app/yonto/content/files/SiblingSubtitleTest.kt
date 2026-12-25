package app.yonto.content.files

import kotlin.test.Test
import kotlin.test.assertEquals

class SiblingSubtitleTest {

    private fun file(name: String) = FileEntry(name, name, isFolder = false)
    private fun folder(name: String) = FileEntry(name, name, isFolder = true)

    @Test
    fun `a subtitle is found whatever the case of the names`() {
        assertEquals(listOf("movie.SRT"), subtitlesBeside(file("Movie.mkv"), listOf(file("movie.SRT"))).map { it.entry.name })
    }

    @Test
    fun `a subtitle is the video's own name with or without a language tag`() {
        val siblings = listOf(
            file("Ep 1.mkv"), file("Ep 1.srt"), file("Ep 1.zh.ass"), file("Ep 1.en.srt"),
            file("Ep 10.srt"), file("Ep 2.srt"), file("Ep 1.txt"), folder("Ep 1.srt"),
        )

        val found = subtitlesBeside(file("Ep 1.mkv"), siblings)

        assertEquals(listOf("Ep 1.en.srt", "Ep 1.srt", "Ep 1.zh.ass"), found.map { it.entry.name })
    }

    @Test
    fun `a subtitle's language and label come from its tag and the file's name where it has none`() {
        val siblings = listOf(
            file("Movie.zh.srt"), file("Movie.en.forced.srt"), file("movie.SRT"), file("Movie.chs.ass"),
            file("Movie.pt_BR.vtt"), file("Movie.Director's cut.srt"), file("Movie 2.srt"),
        )

        val found = subtitlesBeside(file("Movie.mkv"), siblings).associateBy { it.entry.name }

        assertEquals(setOf("Movie.zh.srt", "Movie.en.forced.srt", "movie.SRT", "Movie.chs.ass", "Movie.pt_BR.vtt", "Movie.Director's cut.srt"), found.keys)
        assertEquals(SiblingSubtitle(file("Movie.zh.srt"), "zh", null, "application/x-subrip"), found["Movie.zh.srt"])
        assertEquals(SiblingSubtitle(file("Movie.en.forced.srt"), "en", "en.forced", "application/x-subrip", isForced = true), found["Movie.en.forced.srt"])
        assertEquals(SiblingSubtitle(file("movie.SRT"), null, "movie.SRT", "application/x-subrip"), found["movie.SRT"])
        assertEquals(SiblingSubtitle(file("Movie.chs.ass"), "zh-Hans", null, "text/x-ssa"), found["Movie.chs.ass"])
        assertEquals(SiblingSubtitle(file("Movie.pt_BR.vtt"), "pt-BR", null, "text/vtt"), found["Movie.pt_BR.vtt"])
        assertEquals(SiblingSubtitle(file("Movie.Director's cut.srt"), null, "Director's cut", "application/x-subrip"), found["Movie.Director's cut.srt"])
    }

    @Test
    fun `the names Chinese releases give their scripts read as those scripts`() {
        val names = listOf("Movie.sc.ass", "Movie.SC.srt", "Movie.gb.ass", "Movie.tc.ass", "Movie.cht.srt", "Movie.big5.srt")
        val found = subtitlesBeside(file("Movie.mkv"), names.map(::file)).associate { it.entry.name to it.language }
        assertEquals(
            mapOf("Movie.sc.ass" to "zh-Hans", "Movie.SC.srt" to "zh-Hans", "Movie.gb.ass" to "zh-Hans", "Movie.tc.ass" to "zh-Hant", "Movie.cht.srt" to "zh-Hant", "Movie.big5.srt" to "zh-Hant"),
            found,
        )
    }

    @Test
    fun `a subtitle goes with the longest name that is its own`() {
        val siblings = listOf(file("Alien.mkv"), file("Alien.en.srt"), file("Alien.Covenant.mkv"), file("Alien.Covenant.en.srt"))
        assertEquals(listOf("Alien.en.srt"), subtitlesBeside(siblings.first(), siblings).map { it.entry.name })
        assertEquals(listOf("Alien.Covenant.en.srt"), subtitlesBeside(siblings[2], siblings).map { it.entry.name })
    }

    @Test
    fun `a label is left out only where the language says it all`() {
        fun label(tag: String) = subtitlesBeside(file("Movie.mkv"), listOf(file("Movie.$tag.srt"))).single().label
        assertEquals(listOf(null, null, "English(Commentary)", "en.commentary"), listOf("en", "spanish", "English(Commentary)", "en.commentary").map(::label))
    }

    @Test
    fun `what kind of subtitles a name says they are`() {
        fun told(tag: String) = subtitlesBeside(file("Movie.mkv"), listOf(file("Movie.$tag.srt"))).single().run {
            listOfNotNull(language, "forced".takeIf { isForced }, "default".takeIf { isDefault }, "hearing".takeIf { isForHearingImpaired }).joinToString(" ")
        }
        mapOf(
            "spa.foreign" to "spa forced", "forced.en" to "en forced", "forced" to "forced", "en.default" to "en default", "sdh" to "hearing",
            "en.sdh" to "en hearing", "en.cc.default" to "en default hearing", "hi" to "hi", "en.hi" to "en hearing", "hi.forced" to "hi forced", "hi.WEB" to "hi", "forced.en.hi" to "en forced hearing",
            "spanish" to "es", "English(Commentary)" to "en", "English(SDH)" to "en hearing", "Brazilian" to "pt-BR", "zh-TW" to "zh-TW",
        ).forEach { (tag, expected) -> assertEquals(expected, told(tag), tag) }
    }
}
