package app.yonto.media

import com.sun.net.httpserver.HttpExchange

/**
 * What stands between the app and this server: the address the app reached it at, and so where it finds the files, and who
 * asks. A proxy says both in `X-Forwarded-` headers, which anybody can send, so they count only where [Settings.behindProxy] says so.
 */
class Front(private val settings: Settings, private val log: (String) -> Unit) {
    @Volatile
    private var hasWarned = false

    /** What every address handed out starts with. */
    fun baseOf(exchange: HttpExchange): String {
        settings.publicUrl?.let { return it }
        val host = exchange.forwarded("Host")?.first() ?: exchange.requestHeaders.getFirst("Host")
        if (host == null || !HOST.matches(host)) throw Refused(400, "bad_host")
        val scheme = if (exchange.forwarded("Proto")?.first().equals("https", ignoreCase = true)) "https" else "http"
        return "$scheme://$host${prefixOf(exchange)}"
    }

    /** The address of who asks. */
    fun addressOf(exchange: HttpExchange): String =
        // The last is the proxy's own word; what is before it came with the request.
        exchange.forwarded("For")?.last()?.takeIf(ADDRESS::matches) ?: exchange.remoteAddress.address.hostAddress

    /** What is asked for, less the path the server is under, which some proxies take off and some leave. */
    fun pathOf(exchange: HttpExchange): String {
        warnOfAProxy(exchange)
        val path = exchange.requestURI.rawPath.orEmpty()
        val prefix = settings.publicUrl?.substringAfter("://")?.substringAfter('/', "")?.takeIf { it.isNotEmpty() }?.let { "/$it" } ?: prefixOf(exchange)
        return if (path.startsWith("$prefix/v1/") || path.startsWith("$prefix${FileAddresses.PREFIX}") || path == "$prefix/health") path.removePrefix(prefix) else path
    }

    private fun prefixOf(exchange: HttpExchange): String = exchange.forwarded("Prefix")?.first()?.takeIf(PREFIX::matches)?.trimEnd('/').orEmpty()

    private fun HttpExchange.forwarded(what: String): List<String>? =
        if (settings.behindProxy) requestHeaders["X-Forwarded-$what"]?.joinToString(",")?.split(',')?.map { it.trim() } else null

    private fun warnOfAProxy(exchange: HttpExchange) {
        if (hasWarned || settings.behindProxy || settings.publicUrl != null || "X-Forwarded-Proto" !in exchange.requestHeaders) return
        hasWarned = true
        log("A proxy passes requests on to this server. If it is yours, set BEHIND_PROXY=true, or videos may not play through it.")
    }

    private companion object {
        /** A name or an address, with its port. */
        val HOST = Regex("[A-Za-z0-9._-]+(:\\d{1,5})?|\\[[0-9A-Fa-f:.]+](:\\d{1,5})?")
        val ADDRESS = Regex("[0-9A-Fa-f:.]{2,45}")
        val PREFIX = Regex("(/[A-Za-z0-9._~%-]+)+/?")
    }
}
