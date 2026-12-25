package app.yonto.media

import java.security.MessageDigest

/** Who is asking. One token makes one viewer, who sees everything. */
object Viewer

class Access(private val token: String?, private val clock: () -> Long, private val log: (String) -> Unit) {
    /** The wrong tokens an address has sent, less one for each [FORGET_ONE_MILLIS] since, and whether it ever sent the right one. */
    private class Tries(var wrong: Double = 0.0, var at: Long, var hasBeenRight: Boolean = false, var isLogged: Boolean = false)

    private val tries = object : LinkedHashMap<String, Tries>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Tries>) = size > MOST_ADDRESSES
    }

    /** The viewer an `Authorization` header from [address] proves, or null. */
    fun viewer(authorization: String?, address: String): Viewer? {
        if (token == null) return Viewer
        if (authorization == null || !authorization.startsWith(BEARER, ignoreCase = true)) return null
        val isRight = MessageDigest.isEqual(authorization.drop(BEARER.length).trim().toByteArray(), token.toByteArray())
        return if (counted(address, isRight)) Viewer else null
    }

    /**
     * [isRight], once it is counted. An address that has sent too many wrong ones is told nothing, not even that one is right.
     * One the right token has come from is never held back: through Docker or a proxy the whole home can have one address.
     */
    @Synchronized
    private fun counted(address: String, isRight: Boolean): Boolean {
        val now = clock()
        val tries = tries.getOrPut(address) { Tries(at = now) }
        tries.wrong = maxOf(0.0, tries.wrong - (now - tries.at).toDouble() / FORGET_ONE_MILLIS)
        tries.at = now
        if (tries.wrong > MOST_WRONG - 1 && !tries.hasBeenRight) throw Refused(429, "too_many_tries")
        if (isRight) {
            tries.hasBeenRight = true
        } else if (!tries.hasBeenRight) {
            tries.wrong++
            if (tries.wrong > MOST_WRONG - 1 && !tries.isLogged) {
                tries.isLogged = true
                log("Wrong tokens keep coming from $address. It gets one more try every ${FORGET_ONE_MILLIS / 1000} seconds.")
            }
        }
        return isRight
    }

    private companion object {
        const val BEARER = "Bearer "
        const val MOST_WRONG = 20
        const val FORGET_ONE_MILLIS = 5_000L
        const val MOST_ADDRESSES = 1_000
    }
}
