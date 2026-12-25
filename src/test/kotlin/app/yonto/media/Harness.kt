package app.yonto.media

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Duration
import java.util.Collections

const val TOKEN = "correct-horse"

/** A server over a folder of its own, at a clock the test moves; [env] is what it is told besides, once the folder is filled. */
class Harness(token: String? = TOKEN, env: (Harness) -> Map<String, String> = { emptyMap() }, log: (String) -> Unit = {}, fill: (Path) -> Unit = {}) : AutoCloseable {
    private val temporary: Path = Files.createTempDirectory("media-server")
    val folder: Path = Files.createDirectory(temporary.resolve("media"))
    val outside: Path = Files.createDirectory(temporary.resolve("outside"))
    var now = 1_000_000_000_000L
    val said: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val server: MediaServer

    init {
        fill(folder)
        val access = if (token == null) "OPEN" to "true" else "TOKEN" to token
        val settings = Settings.fromEnvironment(mapOf("MEDIA_DIR" to folder.toString(), "PORT" to "0", "HOST" to "127.0.0.1", access) + env(this))
        server = MediaServer(settings, { now }, { said += it; log(it) }).start()
    }

    val port: Int get() = server.port

    fun get(target: String, vararg headers: Pair<String, String> = arrayOf("Authorization" to "Bearer $TOKEN")): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$target")).timeout(Duration.ofSeconds(60)).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        return client.send(request, HttpResponse.BodyHandlers.ofByteArray())
    }

    fun json(target: String): JsonObject {
        val answer = get(target)
        check(answer.statusCode() == 200) { "$target answered ${answer.statusCode()}" }
        return Json.parseToJsonElement(answer.body().decodeToString()).jsonObject
    }

    /** The name of each category, and the titles in it by name. */
    fun shelves(): Map<String, List<String>> = json("/v1/categories").getValue("categories").jsonArray.map { it.jsonObject }
        .associate { it.text("name") to titles("/v1/categories/${it.text("id")}/media?page=1&sort=title") }

    fun titles(target: String): List<String> = json(target).getValue("items").jsonArray.map { it.jsonObject.text("title") }

    /** Where the app is told to play the one title found by [word], which has one way to play. */
    fun addressOf(word: String): String {
        val found = json("/v1/search?q=$word").getValue("items").jsonArray.single().jsonObject
        val url = URI(json("/v1/media/${found.text("id")}").getValue("playbackOptions").jsonArray.single().jsonObject.getValue("stream").jsonObject.text("url"))
        check(url.authority == "127.0.0.1:$port") { "The address is at ${url.authority}" }
        return url.path
    }

    /** Runs [test] against it. A test that gave back what [test] ends on would be one JUnit leaves out without a word. */
    fun serve(test: (Harness) -> Unit) = use(test)

    override fun close() {
        server.close()
        temporary.toFile().deleteRecursively()
    }

    private companion object {
        val client: HttpClient = HttpClient.newHttpClient()
    }
}

fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content

/** A file at [path] under this folder, last changed [age] seconds before the others' newest. */
fun Path.video(path: String, bytes: ByteArray = byteArrayOf(1), age: Long = 0): Path {
    val file = resolve(path)
    Files.createDirectories(file.parent)
    Files.write(file, bytes)
    return Files.setLastModifiedTime(file, FileTime.fromMillis(1_700_000_000_000L - age * 1000))
}
