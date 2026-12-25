package app.yonto.content.library

import app.yonto.content.files.FileEntry
import kotlin.test.Test
import kotlin.test.assertEquals

class FilesLibraryTest {

    private fun file(path: String): ScannedFile {
        val parts = path.split('/')
        return ScannedFile(parts.dropLast(1), FileEntry(path, parts.last(), isFolder = false))
    }

    private fun library(vararg paths: String) = buildLibrary(paths.map(::file))

    private fun Series.episodes(season: Int?) = seasons.single { it.number == season }.episodes.map { it.numbers }

    @Test
    fun `season folders under a show folder make one series with its year`() {
        val library = library(
            "Breaking Bad (2008)/Season 01/Breaking.Bad.S01E01.720p.mkv",
            "Breaking Bad (2008)/Season 01/Breaking.Bad.S01E02.720p.mkv",
            "Breaking Bad (2008)/Season 02/Breaking Bad - S02E01 - Seven Thirty-Seven.mkv",
        )

        val series = library.series.single()
        assertEquals("Breaking Bad", series.title)
        assertEquals(2008, series.year)
        assertEquals(listOf(1, 2), series.seasons.map { it.number })
        assertEquals(listOf(listOf(1), listOf(2)), series.episodes(1))
        assertEquals("Seven Thirty-Seven", series.seasons[1].episodes.single().title)
        assertEquals(emptyList(), library.films)
        assertEquals(emptyList(), library.unparsed)
    }

    @Test
    fun `a season folder and a show folder name what bare files are`() {
        val library = library(
            "Show Name (2019)/Season 1/01.mkv",
            "Show Name (2019)/Season 1/02 - Second.mkv",
            "Show Name (2019)/第二季/E01.mkv",
            "Show Name (2019)/Specials/S00E01.mkv",
        )

        val series = library.series.single()
        assertEquals("Show Name", series.title)
        assertEquals(2019, series.year)
        assertEquals(listOf(0, 1, 2), series.seasons.map { it.number })
        assertEquals(listOf(listOf(1), listOf(2)), series.episodes(1))
        assertEquals(listOf(listOf(1)), series.episodes(2))
    }

    @Test
    fun `flat episodes group by title whatever the spelling or the case`() {
        val library = library(
            "Downloads/The.Wire.S01E02.mkv",
            "Downloads/the.wire.s01e01.mkv",
            "Downloads/The Wire - S02E01.mkv",
            "Downloads/Other.Show.S01E01.mkv",
        )

        assertEquals(listOf("Other Show", "The Wire"), library.series.map { it.title })
        val wire = library.series.last()
        assertEquals(listOf(1, 2), wire.seasons.map { it.number })
        assertEquals(listOf(listOf(1), listOf(2)), wire.episodes(1))
    }

    @Test
    fun `a film per folder takes its title and year from the folder when the file does not say`() {
        val library = library(
            "The Matrix (1999)/The.Matrix.1080p.BluRay.mkv",
            "Inception (2010)/movie.mkv",
            "Parasite.2019.1080p/Parasite.2019.1080p.mkv",
            "Alien/Alien.1979.mkv",
        )

        assertEquals(
            listOf("Alien" to 1979, "Inception" to 2010, "The Matrix" to 1999, "Parasite" to 2019),
            library.films.map { it.title to it.year },
        )
        assertEquals(emptyList(), library.series)
    }

    @Test
    fun `a disc image is a film named by its file or its folder`() {
        val library = library("Films/Heat.1995.BluRay.iso", "Se7en (1995)/movie.iso")

        assertEquals(listOf("Heat" to 1995, "Se7en" to 1995), library.films.map { it.title to it.year })
    }

    @Test
    fun `the same film twice is one film with two files`() {
        val library = library("Films/Dune.2021.1080p.mkv", "Films/Dune.2021.2160p.mkv", "Films/Dune.1984.mkv")

        assertEquals(listOf(1984 to 1, 2021 to 2), library.films.map { it.year!! to it.files.size })
    }

    @Test
    fun `a name with no year joins the one year there is`() {
        val library = library("A/Doctor.Who.2005.S01E01.mkv", "A/Doctor.Who.S01E02.mkv", "B/Doctor.Who.S02E01.mkv")

        val series = library.series.single()
        assertEquals(2005, series.year)
        assertEquals(listOf(1, 2), series.seasons.map { it.number })
        assertEquals(listOf(listOf(1), listOf(2)), series.episodes(1))
    }

    @Test
    fun `two different years are two series and a name with no year is a third`() {
        val library = library("A/Doctor.Who.2005.S01E01.mkv", "A/Doctor.Who.S01E02.mkv", "B/Doctor.Who.1963.S01E01.mkv")

        assertEquals(listOf(null, 1963, 2005), library.series.map { it.year })
    }

    @Test
    fun `two episodes in one file and one episode in two files`() {
        val library = library(
            "Show/Show.S01E01-E02.mkv",
            "Show/Show.S01E03.720p.mkv",
            "Show/Show.S01E03.1080p.mkv",
        )

        val episodes = library.series.single().seasons.single().episodes
        assertEquals(listOf(listOf(1, 2), listOf(3)), episodes.map { it.numbers })
        assertEquals(listOf(1, 2), episodes.map { it.files.size })
    }

    @Test
    fun `episodes with no season and daily shows get a season of their own`() {
        val library = library(
            "[Group] Frieren - 03 [1080p].mkv",
            "[Group] Frieren - 01 [1080p].mkv",
            "Late Night/Late.Night.2024.05.13.mkv",
            "Late Night/Late.Night.2024.05.12.mkv",
        )

        val frieren = library.series.single { it.title == "Frieren" }
        assertEquals(listOf(listOf(1), listOf(3)), frieren.episodes(null))
        val lateNight = library.series.single { it.title == "Late Night" }
        assertEquals(listOf(AirDate(2024, 5, 12), AirDate(2024, 5, 13)), lateNight.seasons.single().episodes.map { it.airDate })
    }

    @Test
    fun `a later season named in the title joins the first`() {
        val library = library(
            "Attack on Titan/Attack on Titan - S01E01.mkv",
            "Attack on Titan/Attack on Titan 2nd Season - 05.mkv",
            "Attack on Titan/[Group] Attack on Titan 3rd Season - 02 [1080p].mkv",
        )
        val show = library.series.single()
        assertEquals(listOf(1, 2, 3), show.seasons.map { it.number })
        assertEquals("Attack on Titan", show.title)
    }

    @Test
    fun `creditless openings and endings are not videos of the show`() {
        val library = library("Show (2019)/Season 1/Show - 01.mkv", "Show (2019)/Season 1/Show NCOP1.mkv")
        assertEquals(1, library.series.single().seasons.single().episodes.size)
        assertEquals(1, library.unparsed.size)
    }

    @Test
    fun `a run of numbered files in one folder is a series and a film series is not`() {
        val library = library(
            "Anime/Frieren/Frieren 01.mkv", "Anime/Frieren/Frieren 02.mkv", "Anime/Frieren/Frieren 03.mkv",
            "Shows/Dark (2017)/01.mkv", "Shows/Dark (2017)/02.mkv", "Shows/Dark (2017)/03.mkv",
            "Shows/Lost/Lost 10.mkv", "Shows/Lost/Lost 11.mkv", "Shows/Lost/Lost 12.mkv",
            "Shows/Lone/Lone 01.mkv",
            "Shows/A/Dup 01.mkv", "Shows/A/Dup 02.mkv", "Shows/B/Dup 03.mkv",
            "Shows/Long/Long 08.mkv", "Shows/Long/Long 09.mkv", "Shows/Long/Long 10.mkv", "Shows/Long/Long 11.mkv",
            "Shows/Yr/Yr 01 (2023).mkv", "Shows/Yr/Yr 02 (2023).mkv", "Shows/Yr/Yr 03 (2024).mkv",
            "Shows/Named (2020)/Named 01.mkv", "Shows/Named (2020)/Named 02.mkv", "Shows/Named (2020)/Named 03.mkv",
            "Shows/Gap/Gap 01.mkv", "Shows/Gap/Gap 02.mkv", "Shows/Gap/Gap 04.mkv",
            "Films/Toy Story 1.mkv", "Films/Toy Story 2.mkv", "Films/Toy Story 3.mkv",
            "Rocky/Rocky 1.mkv", "Rocky/Rocky 2.mkv", "Rocky/Rocky 3.mkv", "Rocky/Rocky 4.mkv",
            "Shows/Odd/1.mkv", "Shows/Odd/2.mkv", "Shows/Odd/3.mkv", "Shows/Short/1.mkv", "Shows/Short/2.mkv",
        )
        assertEquals(listOf("Dark", "Frieren", "Long", "Lost", "Named", "Odd", "Yr"), library.series.map { it.title })
        assertEquals(2017, library.series.single { it.title == "Dark" }.year)
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), library.series.single { it.title == "Frieren" }.episodes(null))
        assertEquals(listOf(listOf(10), listOf(11), listOf(12)), library.series.single { it.title == "Lost" }.episodes(null))
        assertEquals(listOf(listOf(8), listOf(9), listOf(10), listOf(11)), library.series.single { it.title == "Long" }.episodes(null))
        assertEquals(2023, library.series.single { it.title == "Yr" }.year)
        assertEquals(3, library.series.single { it.title == "Yr" }.episodes(null).size)
        assertEquals(2020, library.series.single { it.title == "Named" }.year)
        assertEquals(listOf("Dup 01", "Dup 02", "Dup 03", "Gap 01", "Gap 02", "Gap 04", "Lone 01", "Rocky 1", "Rocky 2", "Rocky 3", "Rocky 4", "Toy Story 1", "Toy Story 2", "Toy Story 3"), library.films.map { it.title }.sorted())
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), library.series.single { it.title == "Odd" }.episodes(null))
        assertEquals(listOf("1.mkv", "2.mkv"), library.unparsed.map { it.entry.name })
    }

    @Test
    fun `a run numbered after a hyphen is a series whatever its padding`() {
        val library = library(
            "Show/Show - 1.mp4", "Show/Show - 2.mp4", "Show/Show - 3.mp4",
            "Long/Long - 1.mkv", "Long/Long - 2.mkv", "Long/Long - 9.mkv", "Long/Long - 10.mkv", "Long/Long - 11.mkv",
            "Long/Long - 3.mkv", "Long/Long - 4.mkv", "Long/Long - 5.mkv", "Long/Long - 6.mkv", "Long/Long - 7.mkv", "Long/Long - 8.mkv",
            "Tens/Tens - 10.mkv", "Tens/Tens - 11.mkv", "Tens/Tens - 12.mkv",
            "Pair/Pair - 1.mkv", "Pair/Pair - 2.mkv",
            "Films/Rambo - 3.mkv",
            "Holes/Holes - 1.mkv", "Holes/Holes - 2.mkv", "Holes/Holes - 4.mkv",
            "Rocky/Rocky 1.mkv", "Rocky/Rocky 2.mkv", "Rocky/Rocky 3.mkv",
            "Mixed/Mixed - 1.mkv", "Mixed/Mixed 2.mkv", "Mixed/Mixed - 3.mkv",
        )
        assertEquals(listOf("Long", "Show", "Tens"), library.series.map { it.title })
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), library.series.single { it.title == "Show" }.episodes(null))
        assertEquals((1..11).map { listOf(it) }, library.series.single { it.title == "Long" }.episodes(null))
        assertEquals(
            listOf("Holes - 1", "Holes - 2", "Holes - 4", "Mixed - 1", "Mixed - 3", "Mixed 2", "Pair - 1", "Pair - 2", "Rambo - 3", "Rocky 1", "Rocky 2", "Rocky 3"),
            library.films.map { it.title }.sorted(),
        )
    }

    @Test
    fun `bare numbers of any width in a show's folder are a run`() {
        val library = library("One Piece/1071.mkv", "One Piece/1072.mkv", "One Piece/1073.mkv", "Crossing/099.mkv", "Crossing/100.mkv", "Crossing/101.mkv")

        assertEquals(listOf("Crossing", "One Piece"), library.series.map { it.title })
        assertEquals(listOf(listOf(1071), listOf(1072), listOf(1073)), library.series.single { it.title == "One Piece" }.episodes(null))
        assertEquals(listOf(listOf(99), listOf(100), listOf(101)), library.series.single { it.title == "Crossing" }.episodes(null))
        assertEquals(emptyList(), library.films)
    }

    @Test
    fun `a run past nine numbered after a hyphen may name its episodes and give a year`() {
        val library = library(
            "One Piece/One Piece - 1071 - Romance Dawn.mkv", "One Piece/One Piece - 1072 - Two.mkv", "One Piece/One Piece - 1073 - Three.mkv",
            "Dated (1999)/Dated (1999) - 1071.mkv", "Dated (1999)/Dated (1999) - 1072.mkv", "Dated (1999)/Dated (1999) - 1073.mkv",
        )

        val onePiece = library.series.single { it.title == "One Piece" }
        assertEquals(listOf(listOf(1071), listOf(1072), listOf(1073)), onePiece.episodes(null))
        assertEquals("Romance Dawn", onePiece.seasons.single().episodes.first().title)
        assertEquals(listOf(listOf(1071), listOf(1072), listOf(1073)), library.series.single { it.title == "Dated" && it.year == 1999 }.episodes(null))
        assertEquals(emptyList(), library.films)
    }

    @Test
    fun `the word episode numbers a run past nine whether or not the name has a year`() {
        val library = library(
            "One Piece (1999)/One Piece (1999) - Episode 1071.mkv", "One Piece (1999)/One Piece (1999) - Episode 1072.mkv", "One Piece (1999)/One Piece (1999) - Episode 1073.mkv",
            "Worded/Worded Episode 1071.mkv", "Worded/Worded Episode 1072.mkv", "Worded/Worded Episode 1073.mkv",
        )

        assertEquals(listOf("One Piece" to 1999, "Worded" to null), library.series.map { it.title to it.year })
        assertEquals(listOf(listOf(1071), listOf(1072), listOf(1073)), library.series.first().episodes(null))
        assertEquals(listOf(listOf(1071), listOf(1072), listOf(1073)), library.series.last().episodes(null))
        assertEquals(emptyList(), library.films)
    }

    @Test
    fun `what a long run's spellings would read into films leaves them films`() {
        val library = library(
            "Star Wars/Star Wars Episode 4 A New Hope (1977).mkv", "Star Wars/Star Wars Episode 5 The Empire Strikes Back (1980).mkv", "Star Wars/Star Wars Episode 6 Return of the Jedi (1983).mkv",
            "Saga/Saga - Episode 4 - A New Hope (1977).mkv", "Saga/Saga - Episode 5 - Empire (1980).mkv", "Saga/Saga - Episode 6 - Jedi (1983).mkv",
            "Trilogy/Trilogy - 1 - Begin.mkv", "Trilogy/Trilogy - 2 - Middle.mkv", "Trilogy/Trilogy - 3 - End.mkv",
            "Home Videos/2001.mkv", "Home Videos/2002.mkv", "Home Videos/2003.mkv",
            "Sequel (2010)/Sequel (2010) - 1.mkv", "Sequel (2010)/Sequel (2010) - 2.mkv", "Sequel (2010)/Sequel (2010) - 3.mkv",
            "1917/1917.mkv", "Lone/Lone - 1071 - Title.mkv", "Alone/1071.mkv", "Pair/1071.mkv", "Pair/1072.mkv",
        )

        assertEquals(emptyList(), library.series)
        assertEquals(20, library.films.sumOf { it.files.size })
        assertEquals(listOf("1071", "1072", "1917", "2001", "2002", "2003"), library.films.map { it.title }.filter { it.all(Char::isDigit) }.sorted())
    }

    @Test
    fun `what the names do not say stays unparsed and is never put in a series`() {
        val library = library(
            "IMG_2041.mp4",
            "S01E02.mkv",
            "Movies/1080p.mkv",
            "Show (2019)/Season 1/Behind the scenes.mkv",
            "Show (2019)/Season 1/Show.S01.COMPLETE.mkv",
            "The Matrix (1999)/Trailers/trailer.mkv",
            "The Matrix (1999)/The.Matrix.1999-trailer.mkv",
            "Movies/sample.mkv",
            "20240512_123456.mp4",
            "Shows/Show.S01.COMPLETE.1080p.mkv",
            "Family/Trip/2023-07-14 10.22.31.mp4",
            "Family/Screen Recording 2023-07-14 at 10.22.31.mov",
        )

        assertEquals(emptyList(), library.films)
        assertEquals(emptyList(), library.series)
        assertEquals(12, library.unparsed.size)
    }

    @Test
    fun `subtitles and hidden files are not library content`() {
        val library = library("Heat (1995)/Heat.1995.mkv", "Heat (1995)/Heat.1995.srt", "Heat (1995)/._Heat.1995.mkv", ".thumbnails/IMG_1.mp4", "Heat (1995)/notes.txt")

        assertEquals(1, library.films.size)
        assertEquals(1, library.films.single().files.size)
        assertEquals(emptyList(), library.unparsed)
    }

    @Test
    fun `mixed trees come out the same whatever order the scan found them in`() {
        val paths = listOf(
            "Shows/Lost/Season 1/Lost.S01E01.mkv",
            "Shows/Lost/Season 1/Lost.S01E02.mkv",
            "Films/Alien.1979.mkv",
            "Films/Aliens (1986)/Aliens.mkv",
            "Shows/Lost/Season 2/Lost.S02E01.mkv",
            "Home/IMG_1.mp4",
        )

        val forward = buildLibrary(paths.map(::file))
        val backward = buildLibrary(paths.reversed().map(::file))

        assertEquals(forward, backward)
        assertEquals(listOf("Alien" to 1979, "Aliens" to 1986), forward.films.map { it.title to it.year })
        assertEquals("Lost", forward.series.single().title)
        assertEquals(1, forward.unparsed.size)
    }

    @Test
    fun `a folder year belongs to its own show and not to the other shows below it`() {
        val library = library("Best Of (2019)/Other.Show.S01E01.mkv", "Alien (1979)/Alien.mkv")

        assertEquals(listOf("Alien" to 1979), library.films.map { it.title to it.year })
        assertEquals(listOf("Other Show" to null), library.series.map { it.title to it.year })
    }

    @Test
    fun `the nearest season folder numbers a file and the file's own season wins over it`() {
        val library = library("Show S01/Season 2/03.mkv", "Show/Season 2/Show.S01E05.mkv")

        val seasons = library.series.single().seasons
        assertEquals(listOf(1, 2), seasons.map { it.number })
        assertEquals(listOf(listOf(5)), seasons[0].episodes.map { it.numbers })
        assertEquals(listOf(listOf(3)), seasons[1].episodes.map { it.numbers })
    }

    @Test
    fun `the spelling of a title does not depend on the order files were found in`() {
        val paths = listOf("a/The.Wire.S01E01.mkv", "b/the.wire.s01e02.mkv")

        assertEquals(buildLibrary(paths.map(::file)), buildLibrary(paths.reversed().map(::file)))
    }

    @Test
    fun `numbered files in a show folder are not a film called 01`() {
        val library = library("Shows/A Show/01.mkv", "Shows/A Show/02.mkv", "Shows/B Show/01.mkv", "Shows/B Show/001.mkv", "狂飙/12.mkv", "300.mkv", "1917/1917.mkv")

        assertEquals(listOf("300", "1917"), library.films.map { it.title })
        assertEquals(5, library.unparsed.size)
        assertEquals(emptyList(), library.series)
    }

    @Test
    fun `a show whose seasons carry different years is one series and a remake is another`() {
        val library = library(
            "The.Boys.2019.S01E01.mkv",
            "The.Boys.S02E01.mkv",
            "The.Boys.2022.S03E01.mkv",
            "Doctor.Who.1963.S01E01.mkv",
            "Doctor.Who.2005.S01E01.mkv",
        )

        assertEquals(listOf("The Boys" to 2019, "Doctor Who" to 1963, "Doctor Who" to 2005), library.series.map { it.title to it.year })
        assertEquals(listOf(1, 2, 3), library.series.single { it.title == "The Boys" }.seasons.map { it.number })
    }

    @Test
    fun `one film in composed and decomposed accents is one film`() {
        val library = library("a/Ame\u0301lie.2001.mkv", "b/Am\u00e9lie.2001.mkv")

        assertEquals(1, library.films.size)
        assertEquals(2, library.films.single().files.size)
    }

    @Test
    fun `the spelling shared by most files names the title and a tie goes to the first`() {
        val library = library("a/The.Wire.S01E01.mkv", "b/the.wire.S01E02.mkv", "c/the.wire.S01E03.mkv", "d/Other.S01E01.mkv", "e/other.S01E02.mkv")

        assertEquals(listOf("Other", "the wire"), library.series.map { it.title })
    }

    @Test
    fun `a file called only episode or part takes the show or film its folder names`() {
        val library = library(
            "Chernobyl (2019)/Episode 1.mkv",
            "Chernobyl (2019)/Ep 2.mkv",
            "Band of Brothers (2001)/Part 1.mkv",
            "Band of Brothers (2001)/Part 2.mkv",
        )

        val chernobyl = library.series.single()
        assertEquals("Chernobyl" to 2019, chernobyl.title to chernobyl.year)
        assertEquals(listOf(listOf(1), listOf(2)), chernobyl.episodes(null))
        val band = library.films.single()
        assertEquals("Band of Brothers" to 2001, band.title to band.year)
        assertEquals(2, band.files.size)
    }

    @Test
    fun `the discs of one film are one film with the disc folders ignored`() {
        val library = library(
            "Gone with the Wind (1939)/Disc 1/movie.mkv",
            "Gone with the Wind (1939)/Disc 2/movie.mkv",
            "Dune (2021)/Dune.CD1.mkv",
            "Dune (2021)/Dune.CD2.mkv",
            "Dune (2021)/Dune.part3.mkv",
            "Alien.1979/VIDEO_TS/VTS_01_1.mkv",
            "Heat (1995)/BDMV/movie.mkv",
            "Se7en (1995)/VIDEO_TS/movie.mkv",
        )

        assertEquals(listOf("Dune" to 3, "Gone with the Wind" to 2, "Heat" to 1, "Se7en" to 1), library.films.map { it.title to it.files.size })
        assertEquals(1, library.unparsed.size)
    }

    @Test
    fun `a title taken from a container folder is no title`() {
        val library = library("Movies/video.mkv", "TV Shows/Season 1/01.mkv")

        assertEquals(2, library.unparsed.size)
    }
}
