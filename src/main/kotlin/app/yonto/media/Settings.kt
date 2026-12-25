package app.yonto.media

import java.nio.file.Files
import java.nio.file.Path

/** Settings the server can't start with; the message says what to change. */
class BadSettings(message: String) : Exception(message)

/** Everything the server is told, read once as it starts. */
class Settings(
    val folder: Path,
    /** What a viewer types in the app as the auth token; null lets anybody in. */
    val token: String?,
    val port: Int = 8080,
    /** The address it listens on; null is every address. */
    val host: String? = null,
) {
    companion object {
        private const val MIN_TOKEN = 8

        fun fromEnvironment(env: Map<String, String> = System.getenv()): Settings {
            fun text(name: String) = env[name]?.trim()?.takeIf { it.isNotEmpty() }
            val port = text("PORT") ?: "8080"
            val folder = Path.of(text("MEDIA_DIR") ?: "/media")
            if (!Files.isDirectory(folder)) throw BadSettings("There is no folder at $folder. Add yours to the container with -v /path/to/your/videos:$folder:ro")
            return Settings(
                folder = folder,
                token = if (isOn("OPEN", text("OPEN"))) null else token(text("TOKEN")),
                port = port.toIntOrNull()?.takeIf { it in 0..65535 } ?: throw BadSettings("PORT is $port, which is not a port number."),
                host = text("HOST"),
            )
        }

        private fun token(token: String?): String = when {
            token == null -> throw BadSettings(
                "Set TOKEN to a password of your own, at least $MIN_TOKEN characters, and type the same one in Yonto Player as the auth token. " +
                    "To let anybody who can reach this server in without one, set OPEN=true instead.",
            )
            token.length < MIN_TOKEN -> throw BadSettings("TOKEN is too short: make it at least $MIN_TOKEN characters.")
            // It travels in a header, which holds nothing else.
            token.any { it !in '!'..'~' } -> throw BadSettings("TOKEN can hold only English letters, digits and signs, with no spaces.")
            else -> token
        }

        private fun isOn(name: String, value: String?): Boolean = when (value?.lowercase()) {
            null, "false", "0", "no" -> false
            "true", "1", "yes" -> true
            else -> throw BadSettings("$name is $value: make it true or false.")
        }
    }
}
