package app.yonto.media

import java.security.MessageDigest

/** Who is asking. One token makes one viewer, who sees everything. */
object Viewer

class Access(private val token: String?) {
    /** The viewer an `Authorization` header proves, or null. */
    fun viewer(authorization: String?): Viewer? = when {
        token == null -> Viewer
        authorization == null || !authorization.startsWith(BEARER, ignoreCase = true) -> null
        MessageDigest.isEqual(authorization.drop(BEARER.length).trim().toByteArray(), token.toByteArray()) -> Viewer
        else -> null
    }

    private companion object {
        const val BEARER = "Bearer "
    }
}
