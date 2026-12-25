package app.yonto.media

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibrariesTest {
    @Test
    fun `libraries are listed by their names, in their order, with what they are of`() = Harness(
        env = {
            mapOf(
                "LIBRARY_10" to "Everything new|mixed|${it.outside}/new",
                "LIBRARY_2" to "Kids|mixed|films/Kids",
                "LIBRARY_1" to "Movie night|films|films|${it.outside}/films",
                "LIBRARY_3" to "Gone|series|${it.outside}/unplugged",
            )
        },
        fill = {
            it.video("films/Jaws (1975).mkv")
            it.video("films/Pilots/Dark S01E01.mkv")
            it.video("films/Kids/Shrek (2001).mkv")
            it.video("in no library/Secret (1999).mkv")
            it.resolveSibling("outside").video("films/Heat (1995).mkv")
            it.resolveSibling("outside").video("films/Jaws (1975).mkv", byteArrayOf(1, 2))
            it.resolveSibling("outside").video("new/Holiday.mkv")
        },
    ).serve { server ->
        val expected = mapOf("Movie night" to listOf("Heat", "Jaws", "Shrek"), "Kids" to listOf("Shrek"), "Everything new" to listOf("Holiday"), "Other videos" to listOf("Dark"))
        assertEquals(expected.toList(), server.shelves().toList())
        assertTrue(server.said.any { "The library Gone is at ${server.outside}/unplugged" in it }, "${server.said}")
        assertEquals(200, server.get(server.addressOf("heat"), *emptyArray()).statusCode())
        assertEquals(emptyList(), server.titles("/v1/search?q=secret"))

        // One that can't be reached for a while keeps what it had, and one plugged in later joins.
        Files.move(server.outside.resolve("new"), server.outside.resolve("away"))
        Files.move(server.folder.resolve("films/Kids"), server.outside.resolve("Kids away"))
        server.outside.video("unplugged/Lost S01E01.mkv")
        server.now += Scans.STALE_MILLIS
        assertEquals(listOf("Movie night", "Kids", "Gone", "Everything new", "Other videos"), server.shelves().keys.toList())
    }

    @Test
    fun `a library is only of its folders, whatever they are called and whatever joins them`() = Harness(
        env = { mapOf("LIBRARY_1" to "One|films|a b/films", "LIBRARY_2" to "Two|films|a/b/films", "LIBRARY_3" to "Three|films|c/films") },
        fill = {
            it.video("a b/films/Jaws (1975).mkv")
            it.video("a/b/films/Heat (1995).mkv")
            it.video("private/Secret (1999).mkv")
            Files.createSymbolicLink(it.resolve("a/b/films/Linked"), it.resolve("private"))
            Files.createSymbolicLink(it.resolve("a/b/films/Linked (1999).mkv"), it.resolve("private/Secret (1999).mkv"))
            Files.createSymbolicLink(it.resolve("a/b/films/Theirs"), it.resolve("a b/films"))
            Files.createSymbolicLink(it.resolve("a b/films/Theirs"), it.resolve("a/b/films"))
        },
    ).serve { server ->
        val both = listOf("Heat", "Jaws")
        assertEquals(mapOf("One" to both, "Two" to both), server.shelves())

        Files.move(server.folder.resolve("a b/films"), server.outside.resolve("films"))
        server.folder.video("c/films/Brazil (1985).mkv")
        server.now += Scans.STALE_MILLIS
        assertEquals(mapOf("One" to both, "Two" to listOf("Heat"), "Three" to listOf("Brazil")), server.shelves())
    }

    @Test
    fun `with none of its libraries there nothing else of the folder is shown`() = Harness(
        env = { mapOf("LIBRARY_1" to "Films|films|/nowhere/films") },
        fill = { it.video("Jaws (1975).mkv") },
    ).serve { server ->
        assertEquals(emptyMap(), server.shelves())
        assertTrue(server.said.any { "None of the libraries' folders is there" in it }, "${server.said}")
    }
}
