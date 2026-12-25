package app.yonto.media

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class FilesTest {
    private val bytes = ByteArray(1000) { (it % 251).toByte() }

    @Test
    fun `a player reads a film whole or from anywhere in it, with no token`() = Harness(fill = { it.video("Film.mkv", bytes) }).serve { server ->
        val film = server.addressOf("film")
        val whole = server.get(film, *emptyArray())
        assertEquals(200, whole.statusCode())
        assertEquals("video/x-matroska", whole.headers().firstValue("Content-Type").get())
        assertContentEquals(bytes, whole.body())

        mapOf("bytes=0-" to 0..999, "bytes=10-19" to 10..19, "bytes=990-2000" to 990..999, "bytes=-5" to 995..999, "bytes=-5000" to 0..999).forEach { (range, part) ->
            val answer = server.get(film, "Range" to range)
            assertEquals(206, answer.statusCode(), range)
            assertEquals("bytes ${part.first}-${part.last}/1000", answer.headers().firstValue("Content-Range").get())
            assertContentEquals(bytes.sliceArray(part), answer.body(), range)
        }

        val past = server.get(film, "Range" to "bytes=1000-")
        assertEquals(416, past.statusCode())
        assertEquals("bytes */1000", past.headers().firstValue("Content-Range").get())
        assertEquals(200, server.get(film, "Range" to "bytes=10-19", "If-Range" to "\"another file\"").statusCode())
    }

    @Test
    fun `a paused player on a film past 4 GB holds nobody up`() = Harness(fill = {
        RandomAccessFile(it.resolve("Long.mkv").toFile(), "rw").use { file ->
            file.setLength(SIX_GB)
            file.seek(SIX_GB - 3)
            file.write(byteArrayOf(7, 8, 9))
        }
    }).serve { server ->
        val film = server.addressOf("long")
        val paused = List(8) {
            Socket("127.0.0.1", server.port).apply { getOutputStream().write("GET $film HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray()) }
        }
        paused.forEach { assertEquals(100_000, it.getInputStream().readNBytes(100_000).size) }

        val end = server.get(film, "Range" to "bytes=${SIX_GB - 3}-")

        assertEquals("bytes ${SIX_GB - 3}-${SIX_GB - 1}/$SIX_GB", end.headers().firstValue("Content-Range").get())
        assertContentEquals(byteArrayOf(7, 8, 9), end.body())
        paused.forEach(Socket::close)
    }

    @Test
    fun `players that go away use up no connections`() = Harness(fill = { it.video("Film.mkv", ByteArray(20_000_000)) }).serve { server ->
        val film = server.addressOf("film")
        // More than the server takes at once, one after another.
        repeat(250) {
            Socket("127.0.0.1", server.port).use {
                it.getOutputStream().write("GET $film HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                it.getInputStream().readNBytes(1000)
            }
        }
        // And gone before a short answer comes.
        repeat(1000) {
            Socket().use {
                // Before it connects, since macOS refuses it once the other end has closed.
                it.setSoLinger(true, 0)
                it.connect(InetSocketAddress("127.0.0.1", server.port))
                it.getOutputStream().write("GET /health HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            }
        }
        // Over a connection of its own, since one kept from before would still be answered.
        assertEquals(200, server.status("/health"))
    }

    @Test
    fun `only a signed address opens a file, and only one in the folder`() = Harness(fill = {
        it.video("Film.mkv", bytes)
        it.video("Other.mkv", bytes)
    }).serve { server ->
        val film = server.addressOf("film")
        val (id, signature) = film.removePrefix("/files/").substringBefore('/').split('.')
        val other = server.addressOf("other").removePrefix("/files/").substringBefore('.')
        server.outside.video("Private.mkv")
        listOf(
            "/files/$id/original.mkv",
            "/files/$other.$signature/original.mkv",
            "/files/$id.$signature/remux.mkv",
            "/files/$id.$signature/../../../outside/Private.mkv",
            "/files/..%2F..%2Foutside%2FPrivate.mkv/original.mkv",
            "/files/../../outside/Private.mkv",
        ).forEach { assertEquals(404, server.status(it), it) }
        assertEquals(200, server.status(film))

        Files.delete(server.folder.resolve("Film.mkv"))
        Files.createSymbolicLink(server.folder.resolve("Film.mkv"), server.outside.resolve("Private.mkv"))
        assertEquals(404, server.status(film))
    }

    @Test
    fun `an address kept for weeks plays its film after its folder was renamed`() = Harness(fill = {
        it.video("Show/Season 1/01.mkv", bytes)
        it.video("Show/Season 2/01.mkv", ByteArray(3))
    }).serve { server ->
        val show = server.json("/v1/search?q=show").getValue("items").jsonArray.single().jsonObject
        val kept = server.json("/v1/media/${show.text("id")}").getValue("playbackOptions").jsonArray.map { it.jsonObject }.single { it.text("label") == "S01E01" }
            .let { URI(it.getValue("stream").jsonObject.text("url")).path }

        Files.move(server.folder.resolve("Show"), server.folder.resolve("Show (1999)"))
        server.now += Scans.FRESH_MILLIS
        assertContentEquals(bytes, server.get(kept, *emptyArray()).body())
    }

    @Test
    fun `an address plays its own film and not the one put in its place`() = Harness(fill = {
        it.video("One/Film.mkv", bytes)
        it.video("Two/Film.mkv", ByteArray(3))
    }).serve { server ->
        val films = server.json("/v1/categories/films/media?page=1").getValue("items").jsonArray.map { it.jsonObject.text("id") }
            .map { URI(server.json("/v1/media/$it").getValue("playbackOptions").jsonArray.single().jsonObject.getValue("stream").jsonObject.text("url")).path }
        val kept = films.single { server.get(it, *emptyArray()).body().contentEquals(bytes) }

        val (one, two, aside) = listOf("One", "Two", "aside").map(server.folder::resolve)
        Files.move(one, aside)
        Files.move(two, one)
        Files.move(aside, two)
        server.now += Scans.FRESH_MILLIS

        assertContentEquals(bytes, server.get(kept, *emptyArray()).body())
    }

    @Test
    fun `two names that aren't UTF-8 are two files`() {
        val (first, second) = listOf("%E9.mkv", "%E8.mkv").map { Video(Path.of(""), Path.of(URI("file:///$it")).fileName, 1, 0) }
        assertEquals(first.path.toString(), second.path.toString())
        val served = Served.whole(Path.of(""))
        assertNotEquals(Title.of(first, served).id, Title.of(second, served).id)
        assertNotEquals(first.fileId, second.fileId)
    }

    @Test
    fun `another token opens none of the old addresses`() {
        val video = Video(Path.of(""), Path.of("Film.mkv"), 1, 0)
        assertEquals(FileAddresses(TOKEN).pathOf(video), FileAddresses(TOKEN).pathOf(video))
        assertNotEquals(FileAddresses(TOKEN).pathOf(video), FileAddresses("another-token").pathOf(video))
    }

    @Test
    fun `its health is told to anybody`() = Harness().serve { server ->
        assertEquals(200, server.get("/health", *emptyArray()).statusCode())
    }

    /** The status [target] is answered with, sent as written, since a client tidies `..` away. */
    private fun Harness.status(target: String): Int = Socket("127.0.0.1", port).use { socket ->
        socket.getOutputStream().write("GET $target HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray())
        socket.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine().split(' ')[1].toInt()
    }

    private companion object {
        const val SIX_GB = 6L * 1024 * 1024 * 1024
    }
}
