package app.yonto.media

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EmbyTest {
    /** Emby's database as far as it is read, made up, and open as Emby has it while it runs. */
    private class FakeEmby(val folder: Path) : AutoCloseable {
        private val database: Connection

        init {
            Files.createDirectories(folder)
            Files.writeString(folder.resolve("users.db"), "not to be opened")
            database = DriverManager.getConnection("jdbc:sqlite:${folder.resolve("library.db")}")
            run("PRAGMA journal_mode=WAL")
            run("CREATE TABLE MediaItems (Id INTEGER PRIMARY KEY, Name TEXT, SortName TEXT)")
            run("CREATE TABLE ItemExtradataTypes (ExtradataTypeId INTEGER PRIMARY KEY, Name TEXT)")
            run("CREATE TABLE ItemExtradata (ItemId INT, ExtradataTypeId INT, Value TEXT)")
            run("INSERT INTO ItemExtradataTypes VALUES (2, 'LibraryOptions')")
        }

        fun run(sql: String) = database.createStatement().use { it.execute(sql) }

        fun library(id: Int, name: String, folder: Any, type: String? = null, more: String = "") {
            run("INSERT INTO MediaItems VALUES ($id, '$name', '$name')")
            val content = type?.let { """"ContentType":"$it",""" }.orEmpty()
            run("INSERT INTO ItemExtradata VALUES ($id, 2, '{$content$more\"PathInfos\":[{\"Path\":\"$folder\"}],\"SomethingNew\":{}}')")
        }

        override fun close() = database.close()
    }

    /** A server over [media], with an Emby set up by [fill] beside it. */
    private fun withEmby(paths: (Harness) -> String = { "" }, fill: FakeEmby.(Harness) -> Unit, test: (Harness, FakeEmby) -> Unit) {
        lateinit var emby: FakeEmby
        Harness(
            env = {
                emby = FakeEmby(it.outside.resolve("emby/data")).apply { fill(it) }
                mapOf("EMBY_DIR" to emby.folder.toString(), "EMBY_PATHS" to paths(it))
            },
            fill = {
                it.video("films/Jaws (1975).mkv")
                it.video("films/Tape (1999).ts")
                it.video("shows/Dark/Dark S01E01.mkv")
            },
        ).serve { server -> emby.use { test(server, it) } }
    }

    private val whole = mapOf("Films" to listOf("Jaws", "Tape"), "Series" to listOf("Dark"))

    @Test
    fun `Emby's libraries come up as they are there, and a change to them too`() = withEmby(
        paths = { "/mnt/share1=${it.folder};D:\\TV=${it.folder}/shows" },
        fill = {
            library(1, "Serien", """d:\\TV""", "tvshows", """"ExcludeFromSearch":true,""")
            library(2, "Movies", "/mnt/share1/films", "movies", """"IgnoreFileExtensions":[".TS"],""")
            library(3, "Songs", "/mnt/share1", "music")
            library(4, "Kids", "/mnt/share10/kids")
            run("INSERT INTO MediaItems VALUES (5, 'Empty', 'Empty')")
            run("INSERT INTO ItemExtradata VALUES (5, 2, NULL)")
        },
    ) { server, emby ->
        assertEquals(listOf("Movies" to listOf("Jaws"), "Serien" to listOf("Dark")), server.shelves().toList())
        assertEquals(emptyList(), server.titles("/v1/search?q=dark"))
        assertTrue("Emby's library Kids is at /mnt/share10/kids, which this container can't see. Add the volume line Emby uses, or set EMBY_PATHS." in server.said, "${server.said}")

        emby.run("UPDATE MediaItems SET Name = 'Cinema' WHERE Id = 2")
        server.now += Scans.STALE_MILLIS
        assertEquals(setOf("Cinema", "Serien"), server.shelves().keys)

        // Emby 4.8 lets nobody else in while it runs.
        emby.run("PRAGMA locking_mode=EXCLUSIVE")
        emby.run("UPDATE MediaItems SET Name = 'Kino' WHERE Id = 2")
        server.now += Scans.STALE_MILLIS
        assertEquals(setOf("Kino", "Serien"), server.shelves().keys)

        emby.run("DROP TABLE ItemExtradata")
        server.now += Scans.STALE_MILLIS
        assertEquals(setOf("Kino", "Serien"), server.shelves().keys)
        assertTrue(server.said.any { it.endsWith("Its libraries stay as they were.") }, "${server.said}")
    }

    @Test
    fun `an Emby that can't be read leaves the folder served as it is`() {
        withEmby(fill = { run("DROP TABLE ItemExtradata") }) { server, _ -> assertEquals(whole, server.shelves()) }
        withEmby(fill = { library(1, "Films", "/a", more = """"ContentType":[1],""") }) { server, _ -> assertEquals(whole, server.shelves()) }
        withEmby(fill = {
            close()
            Files.write(folder.resolve("library.db"), ByteArray(9000) { 7 })
        }) { server, _ -> assertEquals(whole, server.shelves()) }
        withEmby(fill = {
            close()
            Files.list(folder).use { files -> files.forEach(Files::delete) }
        }) { server, _ ->
            assertEquals(whole, server.shelves())
            assertTrue(server.said.any { "There is no library.db" in it }, "${server.said}")
        }
    }

    @Test
    fun `a copy left behind is deleted at the next start, and nothing else is`() {
        val temporary = Files.createTempDirectory("temporary")
        val elsewhere = Files.createDirectory(temporary.resolve("elsewhere"))
        temporary.video("yonto-media-server-emby1/library.db")
        elsewhere.video("library.db")
        Files.createSymbolicLink(temporary.resolve("yonto-media-server-emby2"), elsewhere)
        Emby(temporary, EmbyPaths.NONE, temporary)
        assertEquals(setOf("elsewhere", "yonto-media-server-emby2"), temporary.entries().map { "${it.fileName}" }.toSet())
        assertTrue(Files.exists(elsewhere.resolve("library.db")))
    }

    @Test
    fun `a library that holds Emby's own folder is refused`() {
        withEmby(fill = { server ->
            library(1, "Everything", server.outside)
            library(2, "Inside", folder)
            library(3, "Films", server.folder.resolve("films"), "movies")
            folder.video("Private.mkv")
        }) { server, _ ->
            assertEquals(mapOf("Films" to listOf("Jaws", "Tape")), server.shelves())
            assertTrue(server.said.any { "The library Everything is at ${server.outside}, which holds Emby's own data" in it }, "${server.said}")
        }
        val media = Files.createTempDirectory("media")
        val inside = Files.createDirectories(media.resolve("emby/data"))
        assertFailsWith<BadSettings> { Settings.fromEnvironment(mapOf("MEDIA_DIR" to "$media", "TOKEN" to TOKEN, "EMBY_DIR" to "$inside")) }
    }
}
