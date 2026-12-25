package app.yonto.content.library

import app.yonto.content.ExternalIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileNameParserTest {

    private class Row(val name: String, val expected: ParsedName, val inSeasonFolder: Boolean = false)

    private fun film(name: String, title: String, year: Int? = null) = Row(name, ParsedName(title, year))

    private fun episode(
        name: String,
        title: String,
        season: Int?,
        vararg episodes: Int,
        year: Int? = null,
        episodeTitle: String? = null,
        inSeasonFolder: Boolean = false,
    ) = Row(name, ParsedName(title, year, season, episodes.toList(), episodeTitle = episodeTitle), inSeasonFolder)

    private fun dated(name: String, title: String, y: Int, m: Int, d: Int, year: Int? = null) =
        Row(name, ParsedName(title, year, airDate = AirDate(y, m, d)))

    private fun check(rows: List<Row>) {
        val failures = rows.mapNotNull { row ->
            val actual = parseFileName(row.name, row.inSeasonFolder)
            if (actual == row.expected) null else "${row.name}\n    expected ${row.expected}\n    actual   $actual"
        }
        assertTrue(failures.isEmpty(), "${failures.size} of ${rows.size} names parsed wrongly:\n" + failures.joinToString("\n"))
    }

    private val filmBases = listOf(
        "The.Matrix" to 1999, "Inception" to 2010, "Spirited.Away" to 2001, "Parasite" to 2019, "Toy.Story.3" to 2010,
        "Spider-Man.No.Way.Home" to 2021, "Se7en" to 1995, "300" to 2006, "12.Angry.Men" to 1957,
        "2001.A.Space.Odyssey" to 1968, "Blade.Runner.2049" to 2017, "Apollo.13" to 1995, "Mad.Max.Fury.Road" to 2015,
        "Charlotte's.Web" to 2006, "Wonder.Woman.1984" to 2020, "The.Dark.Knight" to 2008, "Fast.and.Furious.6" to 2013,
        "Dune.Part.Two" to 2024, "1917" to 2019, "2012" to 2009, "21.Jump.Street" to 2012,
    )

    private val releaseTails = listOf(
        ".1080p.BluRay.x264-GROUP.mkv", ".720p.WEB-DL.DD5.1.H.264-GRP.mp4", ".2160p.UHD.BluRay.REMUX.HDR.HEVC.Atmos-ABC.mkv",
        ".BDRip.XviD-AC3.avi", ".REPACK.1080p.WEBRip.x265-GROUP.mkv", ".Extended.Cut.1080p.BluRay.mkv", ".DVDRip.avi",
        ".HDTV.x264.mkv", ".mkv", ".mp4", ".iNTERNAL.1080p.BluRay.x264-GRP.mkv", ".1080p.mkv", ".DTS-HD.MA.5.1.1080p.mkv",
    )

    @Test
    fun `scene names with a year give the title and the year`() {
        val rows = filmBases.flatMap { (base, year) ->
            releaseTails.map { tail -> film("$base.$year$tail", base.replace('.', ' '), year) }
        }
        check(rows)
    }

    @Test
    fun `the year is also found in brackets and between spaces and dashes`() {
        val rows = filmBases.flatMap { (base, year) ->
            val title = base.replace('.', ' ')
            listOf(
                film("$title ($year).mkv", title, year),
                film("$title [$year] 1080p.mkv", title, year),
                film("$title - $year.mkv", title, year),
                film("$title $year 1080p BluRay x264.mkv", title, year),
                film("$title ($year) [1080p] [BluRay] [SITE.MX].mp4", title, year),
                film("$title.($year).mkv", title, year),
            )
        }
        check(rows)
    }

    @Test
    fun `names with no year keep the whole title`() {
        val rows = filmBases.filterNot { it.first == "Wonder.Woman.1984" }.flatMap { (base, _) ->
            val title = base.replace('.', ' ')
            listOf(
                film("$title.mkv", title),
                film("$title.1080p.BluRay.x264-GROUP.mkv", title),
                film("$title 720p.mp4", title),
                film("$title.WEB-DL.mkv", title),
            )
        }
        check(rows)
    }

    @Test
    fun `a number that could be a year or a title is read as the title unless a year follows`() {
        check(
            listOf(
                film("2001.A.Space.Odyssey.1968.mkv", "2001 A Space Odyssey", 1968),
                film("1917.mkv", "1917"),
                film("Blade Runner 2049.mkv", "Blade Runner 2049"),
                film("Blade.Runner.2049.2017.1080p.mkv", "Blade Runner 2049", 2017),
                film("2012.2009.mkv", "2012", 2009),
                film("Wonder.Woman.1984.2020.mkv", "Wonder Woman 1984", 2020),
                film("Wonder.Woman.1984.mkv", "Wonder Woman", 1984),
                film("9.2009.mkv", "9", 2009),
                film("300.mkv", "300"),
                film("1883.mkv", "1883"),
                film("Tron.2030.mkv", "Tron", 2030),
                film("Tron.2031.mkv", "Tron 2031"),
            ),
        )
    }

    @Test
    fun `names that look like episodes but are films stay films`() {
        val names = listOf(
            "Star.Wars.Episode.IV.A.New.Hope.1977.mkv" to "Star Wars Episode IV A New Hope",
            "Season.of.the.Witch.2011.mkv" to "Season of the Witch",
            "Rocky.III.1982.mkv" to "Rocky III",
            "Ocean's.Eleven.2001.mkv" to "Ocean's Eleven",
            "Fantastic.4.Rise.of.the.Silver.Surfer.2007.mkv" to "Fantastic 4 Rise of the Silver Surfer",
            "10.Cloverfield.Lane.2016.mkv" to "10 Cloverfield Lane",
            "Terminator.2.Judgment.Day.1991.mkv" to "Terminator 2 Judgment Day",
            "Hot.Tub.Time.Machine.2.2015.mkv" to "Hot Tub Time Machine 2",
            "Mission.Impossible.Dead.Reckoning.Part.One.2023.mkv" to "Mission Impossible Dead Reckoning Part One",
            "Fahrenheit.451.1966.mkv" to "Fahrenheit 451",
            "Episode.Zero.mkv" to "Episode Zero",
            "S.W.A.T.2003.mkv" to "S W A T",
            "X-Men.Days.of.Future.Past.2014.mkv" to "X-Men Days of Future Past",
            "Rocky - 3.mkv" to "Rocky - 3",
        )
        val rows = names.map { (name, title) ->
            Row(name, parseFileName(name).copy(title = title, episodes = emptyList()))
        }
        check(rows)
        assertTrue(names.none { parseFileName(it.first).isEpisode }, "none of these is an episode")
    }

    @Test
    fun `an edition is not part of the title`() {
        check(
            listOf(
                film("Aliens.Director's.Cut.1986.mkv", "Aliens", 1986),
                film("Aliens.Directors.Cut.mkv", "Aliens"),
                film("Blade.Runner.Final.Cut.2007.mkv", "Blade Runner Final Cut", 2007),
                film("The.Final.Cut.2004.mkv", "The Final Cut", 2004),
                film("Uncut.Gems.2019.mkv", "Uncut Gems", 2019),
                film("Remastered.2012.mkv", "Remastered", 2012),
                film("Imax.Hubble.3D.2010.mkv", "Imax Hubble 3D", 2010),
                film("Movie.Title.Unrated.2010.mkv", "Movie Title", 2010),
                film("Movie.Title.Extended.Edition.2010.mkv", "Movie Title", 2010),
                film("Movie.Title.Theatrical.Cut.mkv", "Movie Title"),
                film("Movie.Title.REMASTERED.1080p.mkv", "Movie Title"),
                film("Movie.Title.5.1.BluRay.mkv", "Movie Title"),
                film("[2019] Movie Title.mkv", "Movie Title"),
            ),
        )
    }

    @Test
    fun `season and episode in the usual spellings`() {
        val shows = listOf("Breaking.Bad", "Game.of.Thrones", "The.100", "24", "Mr.Robot", "Show.Name", "1883", "Better.Call.Saul")
        val rows = shows.flatMap { show ->
            val title = show.replace('.', ' ')
            listOf(
                episode("$show.S01E02.720p.HDTV.x264-GRP.mkv", title, 1, 2),
                episode("$show.S02E10.mkv", title, 2, 10),
                episode("$show.s01e01.mkv", title, 1, 1),
                episode("$show - S03E04 - Episode Title.mkv", title, 3, 4, episodeTitle = "Episode Title"),
                episode("$show - 1x05 - Title.mp4", title, 1, 5, episodeTitle = "Title"),
                episode("$show.S01E01E02.mkv", title, 1, 1, 2),
                episode("$show.S01E01-E02.mkv", title, 1, 1, 2),
                episode("$show.S01E01-02.1080p.mkv", title, 1, 1, 2),
                episode("$show.S01E01-E03.mkv", title, 1, 1, 2, 3),
                episode("$show.S1E5.mkv", title, 1, 5),
                episode("$show.S01.E02.mkv", title, 1, 2),
                episode("$show.Season.2.Episode.7.mkv", title, 2, 7),
                episode("$show Season 01 Episode 05 1080p.mkv", title, 1, 5),
                episode("$show.2x04-05.mkv", title, 2, 4, 5),
                episode("$show.S10E100.mkv", title, 10, 100),
                episode("$show.S01E02.Pilot.720p.mkv", title, 1, 2, episodeTitle = "Pilot"),
                episode("$show.S01E02-1080p.mkv", title, 1, 2),
                episode("$show.S01E02-GROUP.mkv", title, 1, 2),
                episode("$show.S00E01.mkv", title, 0, 1),
                episode("$show.S01E02-10bit.mkv", title, 1, 2),
                episode("$show.S01E01-E500.mkv", title, 1, 1),
                episode("$show.S01E02.Pilot.WEB.mkv", title, 1, 2, episodeTitle = "Pilot"),
                episode("$show.E05.mkv", title, null, 5),
                episode("$show - Ep 12.mkv", title, null, 12),
            )
        }
        check(rows)
    }

    @Test
    fun `a show with a year keeps it`() {
        check(
            listOf(
                episode("Doctor.Who.2005.S01E01.720p.mkv", "Doctor Who", 1, 1, year = 2005),
                episode("Doctor Who (2005) - S02E03.mkv", "Doctor Who", 2, 3, year = 2005),
                episode("The Office (US) S01E01.mkv", "The Office US", 1, 1),
                episode("Show Name [2019] 1x02.mkv", "Show Name", 1, 2, year = 2019),
            ),
        )
    }

    @Test
    fun `a season pack has a season and no episodes`() {
        val pack = parseFileName("Show.S01.COMPLETE.1080p.BluRay.mkv")
        assertEquals(ParsedName("Show", season = 1), pack)
        assertFalse(pack.isEpisode)
    }

    @Test
    fun `daily shows are known by their date`() {
        check(
            listOf(
                dated("Show.2024.05.12.mkv", "Show", 2024, 5, 12),
                dated("The.Daily.Show.2024-05-12.1080p.WEB.mkv", "The Daily Show", 2024, 5, 12),
                dated("Late Night 20240512 720p.mp4", "Late Night", 2024, 5, 12),
                dated("Show.2019.2024.05.12.mkv", "Show", 2024, 5, 12, year = 2019),
                dated("Show 2024 12 31 HDTV.mkv", "Show", 2024, 12, 31),
                film("Movie.2024.13.45.mkv", "Movie", 2024),
            ),
        )
    }

    @Test
    fun `fansub names`() {
        check(
            listOf(
                episode("[SubGroup] Sousou no Frieren - 03 (1080p) [ABCD1234].mkv", "Sousou no Frieren", null, 3),
                episode("[Group] Show - 03 [1080p].mkv", "Show", null, 3),
                episode("[Group] Show - 12v2 [720p].mkv", "Show", null, 12),
                episode("[Group][Show][03][1080p].mkv", "Show", null, 3),
                episode("[Group] Show S2 - 05 [1080p].mkv", "Show", 2, 5),
                episode("[Group] One Piece - 1090 [1080p].mkv", "One Piece", null, 1090),
                episode("[Group] Show - 03 - Episode Title [1080p].mkv", "Show", null, 3, episodeTitle = "Episode Title"),
                episode("[Group] Show - S01E03 [1080p][HEVC].mkv", "Show", 1, 3),
                film("[Group] Movie Title (2019) [BD 1080p].mkv", "Movie Title", 2019),
                film("[Group] Movie Title [1080p].mkv", "Movie Title"),
            ),
        )
    }

    @Test
    fun `a zero-padded number after a hyphen is an episode and a plain one is part of a title`() {
        check(
            listOf(
                film("03.mkv", "03"),
                film("Show Name 03.mkv", "Show Name 03"),
                film("Rocky - 3.mkv", "Rocky - 3"),
                film("Movie - 12 - Subtitle.mkv", "Movie - 12 - Subtitle"),
                episode("Show - 03.mkv", "Show", null, 3),
                episode("Show Name - 03 - Pilot.mkv", "Show Name", null, 3, episodeTitle = "Pilot"),
                episode("Naruto - 001 - Enter Naruto.mkv", "Naruto", null, 1, episodeTitle = "Enter Naruto"),
            ),
        )
    }

    @Test
    fun `episode as a word is a marker after a season or a hyphen and part of a title after a bare title`() {
        check(
            listOf(
                film("Star.Wars.Episode.4.A.New.Hope.1977.mkv", "Star Wars Episode 4 A New Hope", 1977),
                film("Star Wars Episode 1 - The Phantom Menace (1999).mkv", "Star Wars Episode 1 - The Phantom Menace", 1999),
                episode("Show - Episode 5.mkv", "Show", null, 5),
                episode("Show S02 Ep 4.mkv", "Show", 2, 4),
                episode("[Group] Show Ep 05 [1080p].mkv", "Show", null, 5),
                episode("狂飙.EP01.1080p.mkv", "狂飙", null, 1),
                episode("Chernobyl.EP02.mkv", "Chernobyl", null, 2),
                episode("Cowboy Bebop Ep 12.mkv", "Cowboy Bebop", null, 12),
                episode("Cowboy Bebop Ep12.mkv", "Cowboy Bebop", null, 12),
                episode("EP01.mkv", "", null, 1),
                episode("Episode 1.mkv", "", null, 1),
                episode("Episode 2 - Please Remain Calm.mkv", "", null, 2, episodeTitle = "Please Remain Calm"),
                film("Fate Zero Episode 12.mkv", "Fate Zero Episode 12"),
                film("Star Wars - Episode 4 - A New Hope (1977).mkv", "Star Wars - Episode 4 - A New Hope", 1977),
            ),
        )
    }

    @Test
    fun `the discs and parts of a split film are not part of its title`() {
        check(
            listOf(
                film("Dune.CD1.mkv", "Dune"),
                film("Dune.part1.mkv", "Dune"),
                film("Dune.pt2.mkv", "Dune"),
                film("Gone with the Wind CD1 (1939).mkv", "Gone with the Wind", 1939),
                film("Toy Story 3 CD 2.mkv", "Toy Story 3"),
                film("Seven Samurai Disc 1 (1954).mkv", "Seven Samurai", 1954),
                film("Harry.Potter.and.the.Deathly.Hallows.Part.1.2010.mkv", "Harry Potter and the Deathly Hallows Part 1", 2010),
                film("Dune Part Two (2024).mkv", "Dune Part Two", 2024),
            ),
        )
        assertTrue(isMachineName("VTS_01_1.mkv"))
    }

    @Test
    fun `a language code after a title is a tag`() {
        check(
            listOf(
                film("The Matrix.zh.mkv", "The Matrix"),
                film("The Matrix.eng.mkv", "The Matrix"),
                film("The.Matrix.1999.KOR.ENG.CHI.mkv", "The Matrix", 1999),
                film("Eng.Lessons.2010.mkv", "Eng Lessons", 2010),
            ),
        )
    }

    @Test
    fun `a bracketed number after a fansub title is the episode`() {
        check(
            listOf(
                episode("[Group] Show Name [03] [1080p].mkv", "Show Name", null, 3),
                episode("[字幕组]庆余年[03][1080P].mkv", "庆余年", null, 3),
                episode("[Group] Show Name [12v2][720p][ABCD1234].mkv", "Show Name", null, 12),
                film("[Group] Movie Title [2019] [1080p].mkv", "Movie Title", 2019),
                film("Show Name [03].mkv", "Show Name"),
            ),
        )
    }

    @Test
    fun `a phone or a screen recorder names a file with a date and a time`() {
        for (name in listOf("2023-07-14 10.22.31.mp4", "Screen Recording 2023-07-14 at 10.22.31.mov", "WhatsApp Video 2023-07-14 at 10.22.31.mp4", "VID-20230714-WA0001.mp4", "Screenshot 2023-07-14.mp4")) {
            assertEquals("", parseFileName(name).title, name)
            assertTrue(isMachineName(name), name)
        }
        assertFalse(isMachineName("Show.2024.05.12.mkv"))
    }

    @Test
    fun `other spellings of the same things`() {
        check(
            listOf(
                episode("Los.Simpson.T05E12.mkv", "Los Simpson", 5, 12),
                episode("三体E05.mkv", "三体", null, 5),
                episode("friends-s01e21-720p.mkv", "friends", 1, 21),
                film("the-matrix-1999-1080p.mkv", "the matrix", 1999),
                film("让子弹飞2010国语中字.mkv", "让子弹飞", 2010),
                film("流浪地球2019.mkv", "流浪地球", 2019),
                film("Capi\u0301tulo Uno.2010.mkv", "Cap\u00edtulo Uno", 2010),
                episode("Serie Temporada 1 Capi\u0301tulo 04.mkv", "Serie", 1, 4),
                film("Ame\u0301lie.2001.mkv", "Am\u00e9lie", 2001),
                film("Show.x264-GRP.mkv", "Show"),
                film("Spider-Man.mkv", "Spider-Man"),
            ),
        )
    }

    @Test
    fun `the limits of a year and of a date`() {
        check(
            listOf(
                film("Movie.1900.mkv", "Movie", 1900),
                film("Movie.1899.mkv", "Movie 1899"),
                dated("Show.2024.12.31.mkv", "Show", 2024, 12, 31),
                film("Show.2024.00.12.mkv", "Show", 2024),
                film("Show.2024.13.12.mkv", "Show", 2024),
                film("Show.2024.12.32.mkv", "Show", 2024),
                film("Show.2024.12.00.mkv", "Show", 2024),
                dated("Show.2024.01.01.mkv", "Show", 2024, 1, 1),
            ),
        )
    }

    @Test
    fun `a bare number is an episode inside a season folder`() {
        check(
            listOf(
                episode("03.mkv", "", null, 3, inSeasonFolder = true),
                episode("03 - Pilot.mkv", "", null, 3, episodeTitle = "Pilot", inSeasonFolder = true),
                episode("03. Pilot.mkv", "", null, 3, episodeTitle = "Pilot", inSeasonFolder = true),
                episode("Show Name 03.mkv", "Show Name", null, 3, inSeasonFolder = true),
                episode("Show Name 03 1080p.mkv", "Show Name", null, 3, inSeasonFolder = true),
                episode("Show - 03.mkv", "Show", null, 3, inSeasonFolder = true),
                episode("Episode 3.mkv", "", null, 3, inSeasonFolder = true),
                episode("E03.mkv", "", null, 3, inSeasonFolder = true),
                episode("Show.Name.S01E03.mkv", "Show Name", 1, 3, inSeasonFolder = true),
                film("2019.mkv", "2019").let { Row(it.name, it.expected, true) },
            ),
        )
    }

    @Test
    fun `chinese names`() {
        check(
            listOf(
                episode("某某剧.第一季.第二集.mkv", "某某剧", 1, 2),
                episode("某某剧 第02集.mkv", "某某剧", null, 2),
                episode("某某剧第12集.mp4", "某某剧", null, 12),
                episode("某某剧.S01E02.1080p.WEB-DL.mkv", "某某剧", 1, 2),
                episode("某某剧S01E02.mp4", "某某剧", 1, 2),
                episode("某某剧 第二十三集.mkv", "某某剧", null, 23),
                episode("某某剧 第一百零五集.mkv", "某某剧", null, 105),
                episode("某某剧 第3集 国语中字.mkv", "某某剧", null, 3),
                episode("某某剧.2019.第5集.1080p.mkv", "某某剧", null, 5, year = 2019),
                episode("第2集.mkv", "", null, 2),
                episode("某某剧 第01-02集.mkv", "某某剧", null, 1, 2),
                episode("某某剧 第1季第2集.mkv", "某某剧", 1, 2),
                episode("某某剧 第十集.mkv", "某某剧", null, 10),
                episode("某某剧 第２集.mkv", "某某剧", null, 2),
                episode("【字幕组】某某剧 第2集 1080p.mp4", "某某剧", null, 2),
                episode("某某剧 第2话.mkv", "某某剧", null, 2),
                episode("某某剧 第2集 全24集.mkv", "某某剧", null, 2),
                film("肖申克的救赎.1994.BluRay.1080p.x265.mkv", "肖申克的救赎", 1994),
                film("流浪地球 2019 国语 中字.mkv", "流浪地球", 2019),
                film("【字幕组】流浪地球 (2019) 蓝光 1080p.mkv", "流浪地球", 2019),
                film("流浪地球.mkv", "流浪地球"),
                film("某某剧 更新至12集 1080p.mkv", "某某剧"),
                film("某某剧 12集全 1080p.mkv", "某某剧"),
                film("某某剧 全12集.mkv", "某某剧"),
                Row("某某剧 第2季.mkv", ParsedName("某某剧", season = 2)),
            ),
        )
    }

    @Test
    fun `spanish and english long forms`() {
        check(
            listOf(
                episode("La Casa de Papel Temporada 1 Capítulo 2.mkv", "La Casa de Papel", 1, 2),
                episode("Serie.Temporada.2.Cap.5.mkv", "Serie", 2, 5),
                episode("Serie - Temporada 3 - Capitulo 10 - Titulo.mkv", "Serie", 3, 10, episodeTitle = "Titulo"),
                episode("Serie 2x05 HDTV.mkv", "Serie", 2, 5),
                episode("Serie TEMPORADA 4 CAPÍTULO 12.mkv", "Serie", 4, 12),
                episode("Serie Season 3 Episode 11.mkv", "Serie", 3, 11),
                episode("Serie - Episodio 4.mkv", "Serie", null, 4),
                film("Serie Episodio 4.mkv", "Serie Episodio 4"),
                film("Película Mexicana (2018).mkv", "Película Mexicana", 2018),
                film("El.Laberinto.del.Fauno.2006.1080p.mkv", "El Laberinto del Fauno", 2006),
            ),
        )
    }

    @Test
    fun `a camera or disc name has no title`() {
        for (name in listOf("IMG_2041.mp4", "VID_20240512_101010.mp4", "PXL_20240512_101010123.mp4", "DSC00123.mov", "00001.m2ts", "20240512_123456.mp4", "1080p.mkv")) {
            val parsed = parseFileName(name)
            assertEquals("", parsed.title, name)
        }
    }

    @Test
    fun `a name that is not a video file keeps its dots`() {
        assertEquals(ParsedName("Blade Runner 2049"), parseFileName("Blade.Runner.2049"))
        assertEquals(ParsedName("Show", season = 1, episodes = listOf(2)), parseFileName("Show.S01E02"))
    }

    @Test
    fun `folders name a season a show or a pack`() {
        assertEquals(ParsedFolder("", null, 1), parseFolderName("Season 01"))
        assertEquals(ParsedFolder("", null, 1), parseFolderName("Season 1"))
        assertEquals(ParsedFolder("", null, 1), parseFolderName("S01"))
        assertEquals(ParsedFolder("", null, 2), parseFolderName("s2"))
        assertEquals(ParsedFolder("", null, 10), parseFolderName("Season 10"))
        assertEquals(ParsedFolder("", null, 0), parseFolderName("Season 00"))
        assertEquals(ParsedFolder("", null, 0), parseFolderName("Specials"))
        assertEquals(ParsedFolder("", null, 1), parseFolderName("第一季"))
        assertEquals(ParsedFolder("", null, 1), parseFolderName("第1季"))
        assertEquals(ParsedFolder("", null, 12), parseFolderName("第十二季"))
        assertEquals(ParsedFolder("", null, 2), parseFolderName("Temporada 2"))
        assertEquals(ParsedFolder("Show Name", 2019, null), parseFolderName("Show Name (2019)"))
        assertEquals(ParsedFolder("Breaking Bad", 2008, null), parseFolderName("Breaking Bad [2008]"))
        assertEquals(ParsedFolder("The Matrix", 1999, null), parseFolderName("The Matrix (1999)"))
        assertEquals(ParsedFolder("某某剧", 2020, null), parseFolderName("某某剧 (2020)"))
        assertEquals(ParsedFolder("Show Name", null, 1), parseFolderName("Show.Name.S01.1080p.BluRay.x264-GRP"))
        assertEquals(ParsedFolder("Show Name", null, 2), parseFolderName("Show Name Season 2"))
        assertEquals(ParsedFolder("Movies", null, null), parseFolderName("Movies"))
        assertEquals(ParsedFolder("Blade Runner 2049", null, null), parseFolderName("Blade Runner 2049"))
    }

    @Test
    fun `an ordinal or spelled-out season and episode are numbers`() {
        check(
            listOf(
                episode("Attack on Titan 2nd Season - 05.mkv", "Attack on Titan", 2, 5),
                episode("[Group] Attack on Titan 3rd Season - 05 [1080p].mkv", "Attack on Titan", 3, 5),
                episode("Show Second Season - 05.mkv", "Show", 2, 5),
                episode("Show Season Two Episode Three.mkv", "Show", 2, 3),
                episode("Show T1 E1.mkv", "Show", 1, 1),
                episode("Show #05.mkv", "Show", null, 5),
            ),
        )
    }

    @Test
    fun `a day-first date is a date only where the day cannot be a month`() {
        check(
            listOf(
                dated("Late.Show.15.03.2023.mkv", "Late Show", 2023, 3, 15),
                dated("Late Show 31-12-2022.mkv", "Late Show", 2022, 12, 31),
            ),
        )
        assertTrue(parseFileName("Show 03.04.2023.mkv").airDate == null)
    }

    @Test
    fun `specials and the creditless openings`() {
        check(
            listOf(
                episode("Show - OVA 1.mkv", "Show", 0, 1),
                episode("[Group] Show - SP02 [BD 1080p].mkv", "Show", 0, 2),
                episode("Show - OAD 3.mkv", "Show", 0, 3),
                episode("Show Special 1.mkv", "Show", 0, 1),
                episode("Show (2019) - Special 1.mkv", "Show", 0, 1, year = 2019),
            ),
        )
        assertTrue(isExtraFileName("Show NCOP1"))
        assertTrue(isExtraFileName("[Group] Show - NCED 2 (BD 1080p)"))
        assertFalse(isExtraFileName("The Special Relationship"))
    }

    @Test
    fun `words that look like these stay in a title`() {
        check(
            listOf(
                film("Star.Wars.Episode.One.The.Phantom.Menace.1999.mkv", "Star Wars Episode One The Phantom Menace", 1999),
                film("Special.2019.mkv", "Special", 2019),
                film("The.Second.Season.Wasnt.Real.2010.mkv", "The Second Season Wasnt Real", 2010),
                film("T2.Trainspotting.2017.mkv", "T2 Trainspotting", 2017),
                film("The.Fifth.Season.(2019).mkv", "The Fifth Season", 2019),
                film("The 5th Season 2019.mkv", "The 5th Season", 2019),
                film("Operation.Special.7.1999.mkv", "Operation Special 7", 1999),
                film("#9.Dream.2010.mkv", "#9 Dream", 2010),
            ),
        )
    }

    @Test
    fun `an id in the name is kept and a site in front and a year range are dealt with`() {
        assertEquals(ExternalIds(tmdb = "603"), parseFileName("The Matrix (1999) {tmdb-603}.mkv").ids)
        assertEquals(ExternalIds(imdb = "tt0133093"), parseFileName("The Matrix (1999) [imdbid-tt0133093].mkv").ids)
        assertEquals(ExternalIds(tvdb = "371980"), parseFolderName("Severance (2022) [tvdbid=371980]").ids)
        assertEquals(ExternalIds(), parseFileName("The Matrix (1999) {tmdb-abc} [imdbid-12].mkv").ids)
        assertEquals(ExternalIds(), parseFileName("The Matrix (1999) {tmdb-tt603} {tvdb-tt1}.mkv").ids)
        assertEquals(ExternalIds(tmdb = "603", imdb = "tt1"), parseFileName("The Matrix {tmdb-tt5} {tmdb-603} [imdbid-TT1].mkv").ids)
        assertEquals(ParsedName("The Matrix", 1999, ids = ExternalIds(tmdb = "603")), parseFileName("The Matrix (1999) {tmdb-603}.mkv"))
        check(
            listOf(
                film("www.Example.com - Movie.2019.mkv", "Movie", 2019),
                film("www.site.net.The.Matrix.1999.1080p.mkv", "The Matrix", 1999),
                film("Movie Title (1999-2001).mkv", "Movie Title", 1999),
                film("Dot.Com.Bubble.2008.mkv", "Dot Com Bubble", 2008),
                film("www.Foo.international.2019.mkv", "www Foo international", 2019),
                film("WWW.Hindi.in.2019.mkv", "WWW Hindi in", 2019),
            ),
        )
    }

    @Test
    fun `chinese numerals`() {
        assertEquals(listOf(1, 2, 2, 10, 11, 20, 23, 99, 100, 105, 110, 20), listOf("一", "二", "两", "十", "十一", "二十", "二十三", "九十九", "一百", "一百零五", "一百一十", "二〇").map(::chineseNumber))
    }
}
