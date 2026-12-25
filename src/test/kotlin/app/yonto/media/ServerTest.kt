package app.yonto.media

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ServerTest {
    private val listing = "/v1/categories/films/media?page=1"

    @Test
    fun `nothing is answered without the token`() = Harness(fill = { it.video("Jaws.mkv") }).serve { server ->
        listOf(emptyArray(), arrayOf("Authorization" to "Bearer wrong-horse"), arrayOf("Authorization" to "Bearer "), arrayOf("Authorization" to TOKEN))
            .forEach { assertEquals(401, server.get(listing, *it).statusCode()) }
        assertEquals(200, server.get(listing).statusCode())
        assertEquals(404, server.get("/v1/recommendations").statusCode())
    }

    @Test
    fun `endless headers are cut off before they fill the memory`() = Harness().serve { server ->
        Socket("127.0.0.1", server.port).use { socket ->
            socket.getOutputStream().write("GET /health HTTP/1.1\r\nHost: x\r\nX: ${"x".repeat(20_000)}\r\n\r\n".toByteArray())
            assertNotEquals("HTTP/1.1 200 OK", runCatching { socket.getInputStream().bufferedReader().readLine() }.getOrNull())
        }
        assertEquals(200, server.get("/health").statusCode())
    }

    @Test
    fun `an open server asks for none`() = Harness(token = null, fill = { it.video("Jaws.mkv") }).serve { server ->
        assertEquals(200, server.get(listing, *emptyArray()).statusCode())
    }

    @Test
    fun `titles are listed newest first, by name or by folder, and found by their words`() = Harness(fill = {
        it.video("Films/Amélie (2001).mkv", age = 20)
        it.video("Family/Shrek (2001).mkv", age = 10)
        it.video("Shows/The Loud House/Season 1/02.mp4")
        it.video("Shows/The Loud House/cover.jpg")
        it.video("Shows/.trash/Gone.mkv")
        it.video("#recycle/Deleted.mkv")
    }).serve { server ->
        assertEquals(listOf("Shrek", "Amélie"), server.titles(listing))
        val filters = server.json("/v1/categories/films/filters").getValue("filters").jsonArray.map { it.jsonObject }
        assertEquals(listOf("folder", "sort"), filters.map { it.text("id") })
        val films = filters.first().getValue("options").jsonArray.map { it.jsonObject }.single { it.text("name") == "Films" }.text("id")
        assertEquals(listOf("Amélie"), server.titles("$listing&folder=$films"))
        assertEquals(listOf("Amélie", "Shrek"), server.titles("$listing&sort=title"))
        assertEquals(listOf("Amélie"), server.titles("/v1/search?q=amelie"))
        assertEquals(listOf("The Loud House"), server.titles("/v1/search?q=house%20loud"))
        assertEquals(emptyList(), server.titles("/v1/categories/films/media?page=2"))
    }

    @Test
    fun `an episode is told by its own nfo and picture, and titles by genre and person`() = Harness(fill = {
        fun nfo(path: String, text: String) = it.video(path, text.toByteArray())
        val season = "Shows/Dark/Season 1"
        it.video("$season/Dark S01E01.mkv")
        it.video("$season/Dark S01E01-thumb.jpg", byteArrayOf(7))
        nfo("$season/Dark S01E01.nfo", "<episodedetails><title>Secrets</title><plot>A boy is gone.</plot><aired>2017-12-01</aired><runtime>51</runtime></episodedetails>")
        it.video("$season/Dark S01E02 - Lies.mkv")
        nfo("Shows/Dark/tvshow.nfo", "<tvshow><genre>Mystery</genre><mpaa>TV-MA</mpaa><actor><name>Louis Hofmann</name></actor></tvshow>")
        it.video("Shows/Lost/Lost S01E01.mkv")
    }).serve { server ->
        val dark = server.json("/v1/media/" + server.json("/v1/search?q=hofmann").getValue("items").jsonArray.single().jsonObject.text("id"))
        assertEquals("TV-MA", dark.text("rating"))
        val (first, second) = dark.getValue("playbackOptions").jsonArray.map { it.jsonObject }
        val about = first.getValue("about").jsonObject
        assertEquals(listOf("Secrets", "A boy is gone.", "2017-12-01", "51"), listOf("title", "overview", "aired", "runtime").map(about::text))
        assertContentEquals(byteArrayOf(7), server.get(URI(about.text("still")).path, *emptyArray()).body())
        assertEquals("Lies", second.getValue("about").jsonObject.text("title"))
        // With no picture of its own, one is read from its video.
        assertEquals(second.getValue("stream").jsonObject.text("url"), second.getValue("preview").jsonObject.text("url"))

        val series = "/v1/categories/series"
        val genre = server.json("$series/filters").getValue("filters").jsonArray.map { it.jsonObject }.single { it.text("id") == "genre" }.getValue("options").jsonArray.single().jsonObject
        assertEquals("Mystery", genre.text("name"))
        assertEquals(listOf("Dark"), server.titles("$series/media?page=1&genre=${genre.text("id")}"))
    }

    @Test
    fun `subtitles are named by their language and what kind they are`() = Harness(fill = { folder ->
        folder.video("Jaws.mkv")
        listOf("en", "en.sdh", "en.forced", "English(Commentary)", "zh-TW", "sdh").forEach { folder.video("Jaws.$it.srt") }
    }).serve { server ->
        val option = server.json("/v1/media/" + server.json("/v1/search?q=jaws").getValue("items").jsonArray.single().jsonObject.text("id")).getValue("playbackOptions").jsonArray.single().jsonObject
        assertEquals(
            setOf("English", "English (SDH)", "English (forced)", "English (Commentary)", "Chinese (Taiwan)", "sdh"),
            option.getValue("stream").jsonObject.getValue("subtitles").jsonArray.map { it.jsonObject.text("label") }.toSet(),
        )
    }

    @Test
    fun `a link is followed only inside the folder`() = Harness().serve { server ->
        server.outside.video("Private.mkv")
        server.folder.video("store/Kept.mkv")
        Files.createSymbolicLink(server.folder.resolve("Leaked.mkv"), server.outside.resolve("Private.mkv"))
        Files.createSymbolicLink(server.folder.resolve("out"), server.outside)
        Files.createSymbolicLink(server.folder.resolve("Named.mkv"), server.folder.resolve("store/Kept.mkv"))
        Files.createSymbolicLink(server.folder.resolve("store/loop"), server.folder)
        server.now += Scans.STALE_MILLIS

        assertEquals(setOf("Kept", "Named"), server.titles(listing).toSet())
    }

    @Test
    fun `a folder that can't be read for a while keeps the videos it had`() = Harness(fill = { it.video("Kept.mkv") }).serve { server ->
        assertEquals(listOf("Kept"), server.titles(listing))
        Files.setPosixFilePermissions(server.folder, PosixFilePermissions.fromString("r--r--r--"))
        server.now += Scans.STALE_MILLIS

        assertEquals(listOf("Kept"), server.titles(listing))
        Files.setPosixFilePermissions(server.folder, PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    @Test
    fun `a rescan takes what is new, lets go what is gone and keeps what it can't read`() = Harness(fill = {
        it.video("Films/Jaws (1975).mkv")
        it.video("Films/Alien (1979).mkv")
        it.video("Share/Heat (1995).mkv")
    }).serve { server ->
        fun films() = server.titles("$listing&sort=title")
        assertEquals(listOf("Alien", "Heat", "Jaws"), films())

        val share = server.folder.resolve("Share")
        Files.setPosixFilePermissions(share, PosixFilePermissions.fromString("---------"))
        Files.delete(server.folder.resolve("Films/Jaws (1975).mkv"))
        server.folder.video("Films/Brazil (1985).mkv")
        server.now += Scans.STALE_MILLIS
        assertEquals(listOf("Alien", "Brazil", "Heat"), films())

        Files.setPosixFilePermissions(share, PosixFilePermissions.fromString("rwxr-xr-x"))
        Files.delete(share.resolve("Heat (1995).mkv"))
        server.now += Scans.STALE_MILLIS
        assertEquals(listOf("Alien", "Brazil"), films())
    }

    @Test
    fun `what a folder is told to keep out is not listed`() = Harness(fill = {
        fun file(path: String, text: String) = it.video(path, text.toByteArray())
        it.video("Films/Jaws (1975).mkv")
        it.video("Films/Private-Party (2001).mkv")
        it.video("Films/Kids/private-Birthday (2002).mkv")
        it.video("Films/Kids/Attic/Shrek (2001).mkv")
        it.video("Films/Attic/Alien (1979).mkv")
        file("Films/.embyignore", "# ours alone\nprivate-*\n/Attic/\n")
        it.video("Old/Tapes/Heat (1995).mkv")
        file("Old/.ignore", "")
    }).serve { server ->
        fun films() = server.titles("$listing&sort=title")
        assertEquals(listOf("Jaws", "Shrek"), films())

        // Rules that can't be read are no reason to show what they hide.
        val rules = server.folder.resolve("Films/.embyignore")
        Files.setPosixFilePermissions(rules, PosixFilePermissions.fromString("---------"))
        server.folder.video("Films/Private-Wedding (2003).mkv")
        server.now += Scans.STALE_MILLIS
        assertEquals(listOf("Jaws", "Shrek"), films())

        // And a folder that can't be read is kept without what they hide since.
        Files.setPosixFilePermissions(rules, PosixFilePermissions.fromString("rw-r--r--"))
        Files.writeString(rules, "private-*\n/Attic\nShrek*\n*a*a*a*a*a*a*a*a*b\n")
        val attic = server.folder.resolve("Films/Kids/Attic")
        Files.setPosixFilePermissions(attic, PosixFilePermissions.fromString("---------"))
        server.folder.video("Films/${"a".repeat(200)}.mkv")
        server.now += Scans.STALE_MILLIS
        assertEquals(listOf("a".repeat(200), "Jaws"), films())
        Files.setPosixFilePermissions(attic, PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    @Test
    fun `a new video shows at a refresh, and by itself after a while`() = Harness(fill = { it.video("Old.mkv", age = 10) }).serve { server ->
        assertEquals(listOf("Old"), server.titles(listing))
        server.folder.video("New.mkv")
        server.now += Scans.FRESH_MILLIS

        assertEquals(listOf("Old"), server.titles(listing))
        server.get(listing, "Authorization" to "Bearer $TOKEN", "Cache-Control" to "no-cache")
        assertEquals(listOf("New", "Old"), server.titles(listing))
    }
}
