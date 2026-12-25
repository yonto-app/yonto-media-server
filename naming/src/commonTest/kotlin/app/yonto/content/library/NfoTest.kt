package app.yonto.content.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** `.nfo` files as the programs that write them write them, written out by hand from their documented formats. */
class NfoTest {
    private fun parse(text: String) = parseNfo(text.encodeToByteArray())

    @Test
    fun `a Kodi movie gives its title year plot genres rating and ids`() {
        val nfo = assertNotNull(
            parse(
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes" ?>
                <movie>
                  <title>Alien</title>
                  <originaltitle>Alien</originaltitle>
                  <sorttitle>Alien 1</sorttitle>
                  <ratings>
                    <rating name="themoviedb" max="10"><value>8.2</value><votes>12000</votes></rating>
                    <rating name="imdb" max="10" default="true"><value>8.5</value><votes>900000</votes></rating>
                  </ratings>
                  <userrating>0</userrating>
                  <outline>In space no one can hear you scream.</outline>
                  <plot>The crew of a commercial spacecraft encounters a deadly lifeform.

                    It hunts them one by one.</plot>
                  <tagline>In space...</tagline>
                  <runtime>117</runtime>
                  <thumb aspect="poster" preview="https://image.tmdb.org/t/p/w500/a.jpg">https://image.tmdb.org/t/p/original/a.jpg</thumb>
                  <fanart><thumb preview="https://image.tmdb.org/t/p/w500/b.jpg">https://image.tmdb.org/t/p/original/b.jpg</thumb></fanart>
                  <mpaa>R</mpaa>
                  <id>tt0078748</id>
                  <uniqueid type="imdb" default="true">tt0078748</uniqueid>
                  <uniqueid type="tmdb">348</uniqueid>
                  <genre>Horror</genre>
                  <genre>Science Fiction</genre>
                  <year>1979</year>
                  <premiered>1979-05-25</premiered>
                  <actor><name>Sigourney Weaver</name><role>Ripley</role></actor>
                </movie>
                """.trimIndent(),
            ),
        )

        assertEquals(NfoKind.Movie, nfo.kind)
        assertEquals("Alien", nfo.title)
        assertEquals(1979, nfo.year)
        assertEquals("The crew of a commercial spacecraft encounters a deadly lifeform.\n\nIt hunts them one by one.", nfo.plot)
        assertEquals(listOf("Horror", "Science Fiction"), nfo.genres)
        assertEquals(8.5, nfo.rating)
        assertEquals("tt0078748", nfo.imdb)
        assertEquals("348", nfo.tmdb)
        assertNull(nfo.tvdb)
    }

    @Test
    fun `an nfo gives its actors with their roles its crew studios runtime and rating`() {
        val nfo = assertNotNull(
            parse(
                """
                <movie>
                  <title>Alien</title>
                  <runtime>117</runtime>
                  <mpaa>Rated R</mpaa>
                  <director>Ridley Scott</director>
                  <credits>Dan O'Bannon</credits>
                  <credits>Ronald Shusett</credits>
                  <studio>20th Century Fox</studio>
                  <actor><name>Sigourney Weaver</name><role>Ripley</role><order>0</order><thumb>https://image.test/a.jpg</thumb></actor>
                  <actor><name>Tom Skerritt</name></actor>
                  <actor><role>Nobody</role></actor>
                </movie>
                """.trimIndent(),
            ),
        )

        assertEquals(117, nfo.runtime)
        assertEquals("R", nfo.mpaa)
        assertEquals(listOf("Ridley Scott"), nfo.directors)
        assertEquals(listOf("Dan O'Bannon", "Ronald Shusett"), nfo.writers)
        assertEquals(listOf("20th Century Fox"), nfo.studios)
        assertEquals(listOf(NfoActor("Sigourney Weaver", "Ripley"), NfoActor("Tom Skerritt")), nfo.actors)
    }

    @Test
    fun `a runtime in words and a country-prefixed rating are read`() {
        val nfo = assertNotNull(parse("<movie><title>A</title><runtime>96 min</runtime><certification>US:PG-13</certification></movie>"))

        assertEquals(96, nfo.runtime)
        assertEquals("PG-13", nfo.mpaa)
    }

    @Test
    fun `a runtime in hours and minutes and a rating with its reason are read`() {
        fun read(runtime: String, rating: String) = assertNotNull(parse("<movie><title>A</title><runtime>$runtime</runtime><mpaa>$rating</mpaa></movie>"))

        assertEquals(108, read("1h 48m", "Rated PG-13 for violence").runtime)
        assertEquals("PG-13", read("1h 48m", "Rated PG-13 for violence").mpaa)
        assertEquals(120, read("2 h", "R").runtime)
        assertEquals(45, read("45m", "R").runtime)
    }

    @Test
    fun `a Jellyfin movie with a CDATA plot and the flat id tags`() {
        val nfo = assertNotNull(
            parse(
                """
                <?xml version="1.0" encoding="utf-8" standalone="yes"?>
                <movie>
                  <plot><![CDATA[Dune: Part One & the spice <melange>.]]></plot>
                  <lockdata>false</lockdata>
                  <dateadded>2024-01-01 10:00:00</dateadded>
                  <title>Dune</title>
                  <originaltitle>Dune</originaltitle>
                  <rating>7.9</rating>
                  <year>2021</year>
                  <imdbid>tt1160419</imdbid>
                  <tmdbid>438631</tmdbid>
                  <genre>Science Fiction</genre>
                </movie>
                """.trimIndent(),
            ),
        )

        assertEquals("Dune: Part One & the spice <melange>.", nfo.plot)
        assertEquals(7.9, nfo.rating)
        assertEquals("tt1160419", nfo.imdb)
        assertEquals("438631", nfo.tmdb)
    }

    @Test
    fun `a tinyMediaManager movie reads its uniqueids and ignores the set and the thumbs`() {
        val nfo = assertNotNull(
            parse(
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <movie>
                  <title>Spirited Away</title>
                  <originaltitle>千と千尋の神隠し</originaltitle>
                  <sorttitle/>
                  <set><name>Ghibli</name><overview/></set>
                  <year>2001</year>
                  <ratings><rating name="default" max="10" default="true"><value>8.5</value><votes>1</votes></rating></ratings>
                  <plot>A girl in a spirit world.</plot>
                  <id>tt0245429</id>
                  <tmdbId>129</tmdbId>
                  <uniqueid type="tmdb" default="false">129</uniqueid>
                  <uniqueid type="imdb" default="true">tt0245429</uniqueid>
                  <genre>Animation</genre><genre>Fantasy</genre>
                  <thumb>http://127.0.0.1:1/never</thumb>
                </movie>
                """.trimIndent(),
            ),
        )

        assertEquals("千と千尋の神隠し", nfo.originalTitle)
        assertEquals(listOf("Animation", "Fantasy"), nfo.genres)
        assertEquals("129", nfo.tmdb)
        assertEquals("tt0245429", nfo.imdb)
    }

    @Test
    fun `a MediaElch movie with a namespaced prefix and uppercase tags`() {
        val nfo = assertNotNull(parse("""<movie xmlns:x="urn:x"><TITLE>Heat</TITLE><x:year>1995</x:year><Genre>Crime / Drama</Genre></movie>"""))

        assertEquals("Heat", nfo.title)
        assertEquals(1995, nfo.year)
        assertEquals(listOf("Crime", "Drama"), nfo.genres)
    }

    @Test
    fun `a Kodi show takes the tvdb id from its legacy id and the imdb one from imdb_id`() {
        val nfo = assertNotNull(
            parse(
                """
                <tvshow>
                  <title>Severance</title>
                  <showtitle>Severance</showtitle>
                  <year>2022</year>
                  <premiered>2022-02-18</premiered>
                  <plot>Mark leads a team whose memories are split.</plot>
                  <season>2</season>
                  <episode>19</episode>
                  <id>371980</id>
                  <imdb_id>tt11280740</imdb_id>
                  <genre>Drama</genre>
                  <episodeguide><url cache="auth.json">https://api.thetvdb.com/series/371980</url></episodeguide>
                </tvshow>
                """.trimIndent(),
            ),
        )

        assertEquals(NfoKind.Show, nfo.kind)
        assertEquals("Severance", nfo.title)
        assertEquals("371980", nfo.tvdb)
        assertEquals("tt11280740", nfo.imdb)
        assertNull(nfo.season, "a show's <season> counts its seasons; it numbers nothing")
    }

    @Test
    fun `a Jellyfin show with uniqueids of every kind`() {
        val nfo = assertNotNull(
            parse("""<tvshow><title>The Boys</title><year>2019</year><uniqueid type="tvdb">355567</uniqueid><uniqueid type="tmdb">76479</uniqueid><uniqueid type="imdb">tt1190634</uniqueid></tvshow>"""),
        )

        assertEquals("355567", nfo.tvdb)
        assertEquals("76479", nfo.tmdb)
        assertEquals("tt1190634", nfo.imdb)
    }

    @Test
    fun `an episode names its season episode and air date`() {
        val nfo = assertNotNull(
            parse(
                """
                <episodedetails>
                  <title>Good News About Hell</title>
                  <showtitle>Severance</showtitle>
                  <season>1</season>
                  <episode>1</episode>
                  <aired>2022-02-18</aired>
                  <plot>Mark S. is promoted.</plot>
                  <uniqueid type="tvdb" default="true">8397510</uniqueid>
                </episodedetails>
                """.trimIndent(),
            ),
        )

        assertEquals(NfoKind.Episode, nfo.kind)
        assertEquals(1, nfo.season)
        assertEquals(1, nfo.episode)
        assertEquals("2022-02-18", nfo.aired)
        assertEquals(2022, nfo.year)
        assertEquals("8397510", nfo.tvdb)
    }

    @Test
    fun `a file holding two episodes gives the first`() {
        val nfo = assertNotNull(
            parse("<episodedetails><title>One</title><episode>1</episode></episodedetails>\n<episodedetails><title>Two</title><episode>2</episode></episodedetails>"),
        )

        assertEquals("One", nfo.title)
        assertEquals(1, nfo.episode)
    }

    @Test
    fun `an nfo that is only a link gives the id in it`() {
        assertEquals("tt0078748", parse("https://www.imdb.com/title/tt0078748/\n")?.imdb)

        val tmdbMovie = assertNotNull(parse("https://www.themoviedb.org/movie/348-alien"))
        assertEquals("348", tmdbMovie.tmdb)
        assertEquals(NfoKind.Movie, tmdbMovie.kind)

        val tmdbShow = assertNotNull(parse("https://www.themoviedb.org/tv/95396-severance"))
        assertEquals(NfoKind.Show, tmdbShow.kind)

        val tvdb = assertNotNull(parse("https://thetvdb.com/?tab=series&id=371980&lid=7"))
        assertEquals("371980", tvdb.tvdb)
        assertEquals(NfoKind.Show, tvdb.kind)
    }

    @Test
    fun `a link after the xml fills an id the xml lacks`() {
        val nfo = assertNotNull(parse("<movie><title>Alien</title></movie>\nhttps://www.imdb.com/title/tt0078748/\n"))

        assertEquals("tt0078748", nfo.imdb)
        assertEquals("Alien", nfo.title)
    }

    @Test
    fun `a rating written with a comma or out of range is read or dropped`() {
        assertEquals(7.5, parse("<movie><title>A</title><rating>7,5</rating></movie>")?.rating)
        assertNull(parse("<movie><title>A</title><rating>85</rating></movie>")?.rating)
        assertNull(parse("<movie><title>A</title><rating>0</rating></movie>")?.rating)
    }

    @Test
    fun `an id that is not one is dropped`() {
        val nfo = assertNotNull(parse("<movie><title>A</title><uniqueid type=\"imdb\">not an id</uniqueid><uniqueid type=\"tmdb\">12abc</uniqueid></movie>"))

        assertNull(nfo.imdb)
        assertNull(nfo.tmdb)
    }

    @Test
    fun `a file that is broken gives what came before the damage or nothing`() {
        assertNull(parse(""))
        assertNull(parse("   \n"))
        assertNull(parse("not xml at all"))
        assertNull(parse("<html><body>404</body></html>"))
        assertNull(parse("<movie></movie>"))
        assertNull(parseNfo(ByteArray(2048) { (it * 31).toByte() }))
        assertEquals("Alien", parse("<movie><title>Alien</title><plot>cut off mid")?.title)
        assertEquals("Alien", parse("<movie><title>Alien</title><year>19")?.title)
        assertEquals("Alien", parse("<movie><title>Alien</title></movi")?.title)
    }

    @Test
    fun `a bare ampersand and an unescaped angle bracket are text`() {
        val nfo = assertNotNull(parse("<movie><title>Fast & Furious</title><plot>5 < 6 & more</plot><year>2009</year></movie>"))

        assertEquals("Fast & Furious", nfo.title)
        assertEquals("5 < 6 & more", nfo.plot)
        assertEquals(2009, nfo.year)
    }

    @Test
    fun `a DOCTYPE defines nothing and nothing is fetched or expanded`() {
        val nfo = assertNotNull(
            parse(
                """
                <?xml version="1.0"?>
                <!DOCTYPE movie [
                  <!ENTITY secret SYSTEM "file:///etc/passwd">
                  <!ENTITY lol "lol">
                  <!ENTITY lol2 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">
                ]>
                <movie><title>&secret;&lol2; and &amp; and &#233;&#x4E2D;</title></movie>
                """.trimIndent(),
            ),
        )

        assertEquals("&secret;&lol2; and & and é中", nfo.title)
    }

    @Test
    fun `a billion laughs is the same size going in as coming out`() {
        val laughs = buildString {
            append("<!DOCTYPE lolz [<!ENTITY lol \"lol\">")
            for (level in 1..9) append("<!ENTITY lol$level \"").append("&lol${level - 1};".repeat(10)).append("\">")
            append("]><movie><title>&lol9;</title></movie>")
        }

        assertEquals("&lol9;", parse(laughs)?.title)
    }

    @Test
    fun `a plot as long as a book is cut and the rest of the file still read`() {
        val nfo = assertNotNull(parse("<movie><title>Long</title><plot>" + "word ".repeat(2_000_000) + "</plot><year>2001</year></movie>"))

        assertEquals(2_000, nfo.plot?.length)
        assertEquals(2001, nfo.year)
    }

    @Test
    fun `a million nested tags does not overflow the stack`() {
        val nested = "<movie><title>Deep</title>" + "<a>".repeat(1_000_000)

        assertEquals("Deep", parse(nested)?.title)
    }

    @Test
    fun `a title is cut at a length no title has`() {
        assertEquals(200, parse("<movie><title>" + "x".repeat(10_000) + "</title></movie>")?.title?.length)
    }

    @Test
    fun `more genres than anyone lists are cut`() {
        val nfo = assertNotNull(parse("<movie><title>A</title>" + (1..100).joinToString("") { "<genre>G$it</genre>" } + "</movie>"))

        assertEquals(12, nfo.genres.size)
    }

    @Test
    fun `a byte order mark and a declared encoding are read`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "<movie><title>Amélie</title></movie>".encodeToByteArray()
        assertEquals("Amélie", parseNfo(bom)?.title)

        val latin1 = """<?xml version="1.0" encoding="ISO-8859-1"?><movie><title>Am""".encodeToByteArray() + byteArrayOf(0xE9.toByte()) + "lie</title></movie>".encodeToByteArray()
        assertEquals("Amélie", parseNfo(latin1)?.title)

        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "<movie><title>中文</title></movie>".flatMap { listOf(it.code.toByte(), (it.code shr 8).toByte()) }.toByteArray()
        assertEquals("中文", parseNfo(utf16)?.title)
    }

    @Test
    fun `a Chinese library's nfo keeps its title and plot`() {
        val nfo = assertNotNull(parse("<movie><title>阿甘正传</title><originaltitle>Forrest Gump</originaltitle><year>1994</year><plot>一个智商只有75的人。</plot></movie>"))

        assertEquals("阿甘正传", nfo.title)
        assertEquals("Forrest Gump", nfo.originalTitle)
        assertTrue(nfo.plot!!.endsWith("的人。"))
    }

    @Test
    fun `the year comes from the premiere date where the year tag is missing or wrong`() {
        assertEquals(1979, parse("<movie><title>A</title><premiered>1979-05-25</premiered></movie>")?.year)
        assertEquals(1979, parse("<movie><title>A</title><year>0</year><releasedate>1979-05-25</releasedate></movie>")?.year)
    }

    @Test
    fun `a character reference to nothing a character can be is dropped`() {
        assertEquals("ab", parse("<movie><title>a&#0;&#xD800;&#1114112;b</title></movie>")?.title)
    }

    @Test
    fun `the first of two ids of one kind stands`() {
        val nfo = assertNotNull(parse("""<movie><title>A</title><uniqueid type="imdb" default="true">tt1111111</uniqueid><uniqueid type="imdb">tt2222222</uniqueid></movie>"""))

        assertEquals("tt1111111", nfo.imdb)
    }

    @Test
    fun `a tag with a hundred thousand characters and no attribute is read in no time`() {
        val hostile = "<movie><title>A</title><a " + "x".repeat(100_000) + "></a><year>2001</year></movie>"
        val started = kotlin.time.TimeSource.Monotonic.markNow()

        val nfo = assertNotNull(parse(hostile))

        assertEquals(2001, nfo.year)
        assertTrue(started.elapsedNow() < kotlin.time.Duration.parse("2s"), "took ${started.elapsedNow()}")
    }

    @Test
    fun `attributes with odd quoting are read`() {
        assertEquals("tt0078748", parse("<movie><uniqueid default='true' type='imdb' >tt0078748</uniqueid></movie>")?.imdb)
        assertEquals("tt0078748", parse("<movie><uniqueid type = \"imdb\">tt0078748</uniqueid></movie>")?.imdb)
        assertEquals("1", parse("<movie><uniqueid type=imdb>tt0078748</uniqueid><title>1</title></movie>")?.title)
    }

    @Test
    fun `a link far down a release's own text is found`() {
        assertEquals("tt0078748", parse("release notes ".repeat(1_000) + "https://www.imdb.com/title/tt0078748/")?.imdb)
    }

    @Test
    fun `a file made to be slow to read is read as fast as any`() {
        val size = MAX_NFO_BYTES - 200
        val started = TimeSource.Monotonic.markNow()
        parse("imdb.com/" + "a/".repeat(size / 2))
        parse("thetvdb.com/".repeat(size / 12))
        assertNull(parse("<movie><title>a</title><runtime>${"1".repeat(size)}</runtime></movie>")?.runtime)
        assertEquals(12, parse("<movie><genre>${(1..60_000).joinToString(" / ")}</genre></movie>")?.genres?.size)
        assertTrue(started.elapsedNow() < 10.seconds)
    }
}
