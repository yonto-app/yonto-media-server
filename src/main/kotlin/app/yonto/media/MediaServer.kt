package app.yonto.media

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress

/** A request answered with [status] and `{"error": code}`. */
class Refused(val status: Int, val code: String) : Exception(code, null, false, false)

class MediaServer(
    settings: Settings,
    clock: () -> Long = System::currentTimeMillis,
    log: (String) -> Unit = ::println,
) : Closeable {
    private val front = Front(settings, log)
    private val access = Access(settings.token, clock, log)
    private val connections = Connections()
    private val addresses = FileAddresses(settings.token)
    private val files = FileSender(connections, log)
    private val scans = Scans(Scanner(Setup(settings, log)::served), clock, log)

    private val http: HttpServer = run {
        limitConnections()
        HttpServer.create(settings.host?.let { InetSocketAddress(it, settings.port) } ?: InetSocketAddress(settings.port), WAITING_TO_CONNECT).apply {
            createContext("/") { exchange -> exchange.use(::handle) }
            executor = connections
        }
    }

    val port: Int get() = http.address.port

    fun start() = apply {
        scans.scanIfOlderThan(0)
        http.start()
    }

    override fun close() {
        http.stop(0)
        connections.close()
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
        } catch (dropped: InterruptedException) {
            throw IOException("Another request needed this one's place", dropped)
        } catch (failure: Throwable) {
            failure.printStackTrace()
            throw IOException("A request failed", failure)
        }
    }

    private fun route(exchange: HttpExchange) {
        connections.isFrom(front.addressOf(exchange))
        if (exchange.requestMethod != "GET" && exchange.requestMethod != "HEAD") throw Refused(405, "method_not_allowed")
        val path = front.pathOf(exchange)
        when {
            path == "/health" -> exchange.respond(200, HealthAnswer("ok"))
            path.startsWith(FileAddresses.PREFIX) -> sendFile(exchange, path)
            path == "/v1" || path.startsWith("/v1/") -> answerViewer(exchange, path)
            else -> throw Refused(404, "not_found")
        }
    }

    private fun sendFile(exchange: HttpExchange, path: String) {
        val id = addresses.fileId(path) ?: throw Refused(404, "not_found")
        var library = scans.libraryAsItIs()
        var file = library?.file(id)
        // One that isn't there may have been moved since the last scan.
        if (library == null || file == null || !files.isThere(file, library.served)) {
            library = scans.library(fresh = true) ?: throw notFound()
            file = library.file(id)
        }
        files.send(exchange, file ?: throw notFound(), library.served)
    }

    private fun answerViewer(exchange: HttpExchange, path: String) {
        val viewer = access.viewer(exchange.requestHeaders.getFirst("Authorization"), front.addressOf(exchange)) ?: throw Refused(401, "unauthorized")
        answer(Call(exchange, viewer), Route.of(path, exchange.requestURI.rawQuery) ?: throw Refused(404, "not_found"))
    }

    /** One request under `/v1`, and who makes it. */
    private class Call(val exchange: HttpExchange, val viewer: Viewer)

    private fun answer(call: Call, route: Route) {
        val exchange = call.exchange
        // Read before the library is, which a scan may finish between the two.
        val isWhole = scans.hasFinished
        val refreshing = isWhole && exchange.requestHeaders.getFirst("Cache-Control")?.contains("no-cache") == true
        val base = front.baseOf(exchange)
        // An app keeps an answer for a while, but not one that says this, so what is found next shows.
        if (!isWhole) exchange.responseHeaders["Vary"] = "*"
        val library = scans.library(refreshing) ?: if (route == Route.Categories) Library.EMPTY else throw Refused(503, "unreadable")
        fun answerFrom(library: Library?): Boolean = library != null && answer(exchange, route, Catalog(library) { file -> base + addresses.pathOf(file) })
        if (!answerFrom(library) && (isWhole || !answerFrom(scans.library(fresh = true)))) throw notFound()
    }

    /** Whether [catalog] has what [route] asks for, and so has answered it. */
    private fun answer(exchange: HttpExchange, route: Route, catalog: Catalog): Boolean = when (route) {
        Route.Categories -> exchange.respondIfAny(catalog.categories())
        is Route.Filters -> exchange.respondIfAny(catalog.filters(route.category))
        is Route.Listing -> exchange.respondIfAny(catalog.listing(route))
        is Route.Detail -> exchange.respondIfAny(catalog.detail(route.title))
        is Route.Search -> exchange.respondIfAny(catalog.search(route.query))
    }

    /** What isn't found while the first scan goes on may be there yet. */
    private fun notFound() = if (scans.hasFinished) Refused(404, "not_found") else Refused(503, "scanning")

    private inline fun <reified T : Any> HttpExchange.respondIfAny(body: T?): Boolean {
        respond(200, body ?: return false)
        return true
    }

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
        connections.send(bytes, responseBody)
        // Sent here, where a player already gone is heard of (`handle`), and not as the exchange closes, which says nothing.
        responseBody.close()
    }

    private companion object {
        /** Room for a burst; the 50 it has by itself would drop a television's among somebody's hundreds. */
        const val WAITING_TO_CONNECT = 1024

        /**
         * The JDK's server reads these once, when the first one is made; one already set in `JAVA_OPTS` stands. A request
         * is read within 30 seconds, its headers up to 16 KB, so that every connection's fit in a small container's memory.
         * An answer has no limit, since a film takes as long as it takes. [Connections] says how many are answered at once,
         * and the rest here ask for nothing and take next to no memory.
         */
        fun limitConnections() {
            mapOf(
                "sun.net.httpserver.maxReqTime" to "30",
                "sun.net.httpserver.maxReqHeaderSize" to "16384",
                "sun.net.httpserver.nodelay" to "true",
                "jdk.httpserver.maxConnections" to "4000",
            ).forEach { (name, value) -> if (System.getProperty(name) == null) System.setProperty(name, value) }
        }
    }
}
