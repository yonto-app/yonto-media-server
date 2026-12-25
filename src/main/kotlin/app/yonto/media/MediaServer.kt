package app.yonto.media

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** A request answered with [status] and `{"error": code}`. */
class Refused(val status: Int, val code: String) : Exception(code, null, false, false)

class MediaServer(
    settings: Settings,
    clock: () -> Long = System::currentTimeMillis,
    log: (String) -> Unit = ::println,
) : Closeable {
    private val access = Access(settings.token)
    private val addresses = FileAddresses(settings.token)
    private val files = FileSender(log)
    private val scans = Scans(Scanner(Setup(settings, log)::served), clock, log)

    /** A platform thread each, not a virtual one: waiting for a disk to spin up holds the thread a virtual one runs on. */
    private val executor: ExecutorService = Executors.newCachedThreadPool { Thread(it, REQUEST_THREAD) }
    private val http: HttpServer = run {
        limitConnections()
        HttpServer.create(settings.host?.let { InetSocketAddress(it, settings.port) } ?: InetSocketAddress(settings.port), 0).apply {
            createContext("/") { exchange -> exchange.use(::handle) }
            executor = this@MediaServer.executor
        }
    }

    val port: Int get() = http.address.port

    fun start() = apply {
        scans.scanIfOlderThan(0)
        http.start()
    }

    override fun close() {
        http.stop(0)
        executor.shutdownNow()
        scans.close()
    }

    private fun handle(exchange: HttpExchange) {
        try {
            route(exchange)
        } catch (refused: Refused) {
            exchange.respond(refused.status, ErrorAnswer(refused.code))
        } catch (gone: IOException) {
            // The player went away, as it does at every seek. The JDK's server has to hear of it, or it counts the
            // connection as open for good, and answers nobody once it has counted to its limit.
            throw gone
        } catch (failure: Throwable) {
            failure.printStackTrace()
            throw IOException("A request failed", failure)
        }
    }

    private fun route(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET" && exchange.requestMethod != "HEAD") throw Refused(405, "method_not_allowed")
        val path = exchange.requestURI.rawPath.orEmpty()
        when {
            path == "/health" -> exchange.respond(200, HealthAnswer("ok"))
            path.startsWith(FileAddresses.PREFIX) -> sendFile(exchange, path)
            path == "/v1" || path.startsWith("/v1/") -> answerViewer(exchange, path)
            else -> throw Refused(404, "not_found")
        }
    }

    private fun sendFile(exchange: HttpExchange, path: String) {
        val id = addresses.fileId(path) ?: throw Refused(404, "not_found")
        var library = scans.libraryAsItIs() ?: throw Refused(503, "scanning")
        var file = library.file(id)
        // One that isn't there may have been moved since the last scan.
        if (file == null || !files.isThere(file, library.served)) {
            library = scans.library(fresh = true) ?: library
            file = library.file(id)
        }
        files.send(exchange, file ?: throw Refused(404, "not_found"), library.served)
    }

    private fun answerViewer(exchange: HttpExchange, path: String) {
        val viewer = access.viewer(exchange.requestHeaders.getFirst("Authorization")) ?: throw Refused(401, "unauthorized")
        answer(Call(exchange, viewer), Route.of(path, exchange.requestURI.rawQuery) ?: throw Refused(404, "not_found"))
    }

    /** One request under `/v1`, and who makes it. */
    private class Call(val exchange: HttpExchange, val viewer: Viewer)

    private fun answer(call: Call, route: Route) {
        val exchange = call.exchange
        val refreshing = exchange.requestHeaders.getFirst("Cache-Control")?.contains("no-cache") == true
        val host = exchange.requestHeaders.getFirst("Host")?.takeIf(HOST::matches) ?: throw Refused(400, "bad_host")
        val catalog = Catalog(scans.library(refreshing) ?: throw Refused(503, "scanning")) { file -> "http://$host${addresses.pathOf(file)}" }
        when (route) {
            Route.Categories -> exchange.respond(200, catalog.categories())
            is Route.Filters -> exchange.respondOr404(catalog.filters(route.category))
            is Route.Listing -> exchange.respondOr404(catalog.listing(route))
            is Route.Detail -> exchange.respondOr404(catalog.detail(route.title))
            is Route.Search -> exchange.respond(200, catalog.search(route.query))
        }
    }

    companion object {
        const val REQUEST_THREAD = "request"

        /** A name or an address, with its port: what the app reached this server at, and so where it finds the files. */
        private val HOST = Regex("[A-Za-z0-9._-]+(:\\d{1,5})?|\\[[0-9A-Fa-f:.]+](:\\d{1,5})?")

        /**
         * The JDK's server reads these once, when the first one is made; one already set in `JAVA_OPTS` stands. A request
         * is read within 30 seconds, its headers up to 16 KB, so that every connection's fit in a small container's memory.
         * An answer has no limit, since a film takes as long as it takes.
         */
        private fun limitConnections() {
            mapOf(
                "sun.net.httpserver.maxReqTime" to "30",
                "sun.net.httpserver.maxReqHeaderSize" to "16384",
                "sun.net.httpserver.nodelay" to "true",
                "jdk.httpserver.maxConnections" to "200",
            ).forEach { (name, value) -> if (System.getProperty(name) == null) System.setProperty(name, value) }
        }
    }
}

private inline fun <reified T : Any> HttpExchange.respondOr404(body: T?) =
    if (body == null) throw Refused(404, "not_found") else respond(200, body)

private inline fun <reified T> HttpExchange.respond(status: Int, body: T) = respond(status, serializer<T>(), body)

private fun <T> HttpExchange.respond(status: Int, serializer: KSerializer<T>, body: T) {
    val bytes = WireJson.encodeToString(serializer, body).toByteArray()
    responseHeaders["Content-Type"] = "application/json"
    responseHeaders["Cache-Control"] = "no-store"
    if (status == 401) responseHeaders["WWW-Authenticate"] = "Bearer"
    if (requestMethod == "HEAD") {
        responseHeaders["Content-Length"] = bytes.size.toString()
        sendResponseHeaders(status, -1)
        return
    }
    sendResponseHeaders(status, bytes.size.toLong())
    responseBody.write(bytes)
    // Sent here, where a player already gone is heard of (`handle`), and not as the exchange closes, which says nothing.
    responseBody.close()
}
