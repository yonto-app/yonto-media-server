package app.yonto.media

import java.io.OutputStream
import java.net.Socket
import java.nio.channels.spi.AbstractInterruptibleChannel
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What other people's networks do to the server: proxies, readers that stop, guessers, and a first scan that takes long. */
class FrontTest {
    private val proxied = arrayOf(
        "Authorization" to "Bearer $TOKEN", "X-Forwarded-Proto" to "https", "X-Forwarded-Host" to "nas.example.com", "X-Forwarded-Prefix" to "/films",
    )

    private fun fill(folder: Path) = listOf("Jaws.mkv", "Jaws.jpg", "Jaws.en.srt").forEach { folder.video(it) }

    /** What the addresses of the film's video, picture and subtitle start with. */
    private fun Harness.bases(prefix: String): Set<String> {
        val id = json("/v1/search?q=jaws").getValue("items").toString().substringAfter("\"id\":\"").substringBefore('"')
        val addresses = Regex("\"(http[^\"]*)/files/").findAll(get("$prefix/v1/media/$id", *proxied).body().decodeToString()).map { it.groupValues[1] }.toList()
        assertEquals(3, addresses.size)
        return addresses.toSet()
    }

    @Test
    fun `addresses are the ones the app reaches it at through a proxy`() {
        Harness(env = { mapOf("BEHIND_PROXY" to "true") }, fill = ::fill).serve { server ->
            assertEquals(setOf("https://nas.example.com/films"), server.bases(""))
            // Some proxies leave the path on.
            assertEquals(setOf("https://nas.example.com/films"), server.bases("/films"))
            assertEquals(200, server.get("/films${server.addressOf("jaws")}", *proxied).statusCode())
        }
        Harness(env = { mapOf("PUBLIC_URL" to "https://example.com/media") }, fill = ::fill).serve { server ->
            assertEquals(setOf("https://example.com/media"), server.bases(""))
            assertEquals(setOf("https://example.com/media"), server.bases("/media"))
        }
        // Anybody can send those headers where there is no proxy.
        Harness(fill = ::fill).serve { server -> assertEquals(setOf("http://127.0.0.1:${server.port}"), server.bases("")) }
    }

    @Test
    fun `one that never reads its answers stops nobody else, nor a film paused beside it`() {
        val film = ByteArray(20_000_000) { (it % 251).toByte() }
        Harness(env = { mapOf("BEHIND_PROXY" to "true") }, fill = { it.video("Film.mkv", film) }).serve { server ->
            val address = server.addressOf("film")
            fun ask(target: String, from: String) = Socket("127.0.0.1", server.port).apply {
                getOutputStream().write("GET $target HTTP/1.1\r\nHost: x\r\nX-Forwarded-For: $from\r\n\r\n".toByteArray())
            }
            val paused = ask(address, "192.168.1.5")
            val headers = generateSequence { paused.getInputStream().read() }.runningFold("") { text, byte -> text + byte.toChar() }.first { it.endsWith("\r\n\r\n") }
            assertTrue(headers.startsWith("HTTP/1.1 200"))
            val before = paused.getInputStream().readNBytes(1_000_000)

            // One after another, since macOS resets those past 128 waiting to be let in.
            val stuck = List(300) { ask(address, "192.168.1.66").also { it.getInputStream().read() } }
            // And one that seeks, with the same address for each place, is answered beside them.
            repeat(20) { assertEquals(206, server.get(address, "Range" to "bytes=${it * 1000}-${it * 1000 + 9}", "X-Forwarded-For" to "192.168.1.7").statusCode()) }

            assertContentEquals(film, before + paused.getInputStream().readNBytes(film.size - before.size))
            val first = runCatching { stuck.first().getInputStream().readAllBytes().size }.getOrDefault(0)
            assertTrue(first < film.size, "The first of them kept its place")
            (stuck + paused).forEach(Socket::close)
        }
    }

    @Test
    fun `the longest unread makes room, and a disk that doesn't answer holds nobody up`() = Connections(most = 2).use { connections ->
        val end = CountDownLatch(1)
        val dropped = LinkedBlockingQueue<String>()
        fun ask(from: String, wait: () -> Unit = end::await) {
            val isIn = CountDownLatch(1)
            connections.execute {
                connections.isFrom(from)
                isIn.countDown()
                try {
                    wait()
                } catch (_: InterruptedException) {
                    dropped += from
                }
            }
            assertTrue(isIn.await(10, TimeUnit.SECONDS), "$from was never answered")
        }
        val goOn = CountDownLatch(1)
        val isRead = CountDownLatch(1)
        ask("watching") {
            goOn.await()
            connections.sendPiece(ByteArray(1), 0, 1, OutputStream.nullOutputStream())
            isRead.countDown()
            end.await()
        }
        ask("stuck")
        goOn.countDown()
        isRead.await()
        ask("one more")
        assertEquals("stuck", dropped.poll(10, TimeUnit.SECONDS))

        // Closing what it reads waits for the disk, as a file's channel does.
        val disk = object : AbstractInterruptibleChannel() {
            override fun implCloseChannel() = end.await()
            fun read() = try { begin(); end.await() } finally { end(true) }
        }
        ask("one more") { disk.read() }
        repeat(5) { ask("another $it") }
        end.countDown()
    }

    @Test
    fun `what the first scan has found is told while it goes on`() {
        val goOn = CountDownLatch(1)
        // The scan says so as it starts, and is held there.
        Harness(log = { if (it.startsWith("Looking through")) goOn.await() }, fill = ::fill).serve { server ->
            // Asked before anything is found, it is held for longer than a request while a scan goes on is, and not told of an empty library.
            val asked = CompletableFuture.supplyAsync { server.get("/v1/categories") }
            assertFailsWith<TimeoutException> { asked.get(Scans.SHORT_WAIT_SECONDS + 1, TimeUnit.SECONDS) }
            goOn.countDown()
            val answer = asked.get()
            assertEquals(200, answer.statusCode())
            assertTrue("Films" in answer.body().decodeToString())
            assertEquals("*", answer.headers().firstValue("Vary").get())
            while (server.get("/v1/categories").headers().firstValue("Vary").isPresent) Thread.sleep(20)
            assertEquals(listOf("Jaws"), server.titles("/v1/search?q=jaws"))
        }

        // A title nobody has found yet is answered while the app still waits, though it is looked for twice.
        val never = CountDownLatch(1)
        Harness(log = { if (it.startsWith("Looking through")) never.await() }, fill = ::fill).serve { server ->
            val asked = CompletableFuture.supplyAsync { server.get("/v1/media/unknown").statusCode() }
            assertEquals(503, asked.get(Scans.LONG_WAIT_SECONDS + 5, TimeUnit.SECONDS))
            never.countDown()
        }

        Harness(fill = { folder -> listOf("A/One (2001).mkv", "B/Two (2002).mkv", "C/Three (2003).mkv").forEach { folder.video(it) } }).serve { server ->
            val seen = mutableListOf<Int>()
            Scanner({ Served.whole(server.folder) }).scan(null) { _, soFar -> if (seen.size < 10) seen += soFar().root.scanned().size }
            assertEquals(seen.sorted(), seen)
            assertTrue(seen.first() == 0 && seen.last() == 2, seen.toString())
        }
    }

    @Test
    fun `wrong tokens slow down the address they come from alone`() {
        var now = 0L
        val access = Access(TOKEN, { now }, log = {})
        assertNotNull(access.viewer("Bearer $TOKEN", "home"))
        repeat(20) { assertNull(access.viewer("Bearer guess-$it", "guesser")) }
        assertEquals(429, assertFailsWith<Refused> { access.viewer("Bearer $TOKEN", "guesser") }.status)
        assertNotNull(access.viewer("Bearer $TOKEN", "another"))

        // A device left with an old token shares the home's address through Docker.
        repeat(100) { assertNull(access.viewer("Bearer old-token", "home")) }
        assertNotNull(access.viewer("Bearer $TOKEN", "home"))

        now += 5_000
        assertNotNull(access.viewer("Bearer $TOKEN", "guesser"))
    }
}
