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
    /** What the app reaches it at where that isn't what its requests say, `https://nas.example.com/media`, with no `/` at the end. */
    val publicUrl: String? = null,
    /** Whether a proxy in front of it says who asks and how, which anybody could where there is none. */
    val behindProxy: Boolean = false,
    /** The libraries its owner names, in their order; with none, [folder] is served whole. */
    val libraries: List<NamedLibrary> = emptyList(),
    /** Emby's data folder, whose libraries are served where its owner names none here; null for no Emby. */
    val embyFolder: Path? = null,
    val embyPaths: EmbyPaths = EmbyPaths.NONE,
) {
    companion object {
        private const val MIN_TOKEN = 8
        private val PUBLIC_URL = Regex("https?://([A-Za-z0-9._-]+|\\[[0-9A-Fa-f:.]+])(:\\d{1,5})?(/[A-Za-z0-9._~%-]+)*")
        private val LIBRARY = Regex("LIBRARY_\\d{1,4}")

        fun fromEnvironment(env: Map<String, String> = System.getenv()): Settings {
            fun text(name: String) = env[name]?.trim()?.takeIf { it.isNotEmpty() }
            val port = text("PORT") ?: "8080"
            val folder = Path.of(text("MEDIA_DIR") ?: "/media")
            if (!Files.isDirectory(folder)) throw BadSettings("There is no folder at $folder. Add yours to the container with -v /path/to/your/videos:$folder:ro")
            // Mounting it is enough; one named and not there is said so by the log.
            val embyFolder = Path.of(text("EMBY_DIR") ?: "/emby").toAbsolutePath().takeIf { text("EMBY_DIR") != null || Files.isDirectory(it) }
            if (embyFolder != null && overlap(folder, embyFolder)) {
                throw BadSettings("Emby's data folder, at $embyFolder, and your videos, at $folder, can't be one inside the other, since that folder has Emby's passwords in it. Mount it at /emby.")
            }
            return Settings(
                folder = folder,
                token = if (isOn("OPEN", text("OPEN"))) null else token(text("TOKEN")),
                port = port.toIntOrNull()?.takeIf { it in 0..65535 } ?: throw BadSettings("PORT is $port, which is not a port number."),
                host = text("HOST"),
                publicUrl = text("PUBLIC_URL")?.let(::publicUrl),
                behindProxy = isOn("BEHIND_PROXY", text("BEHIND_PROXY")),
                libraries = libraries(env, folder.toAbsolutePath()),
                embyFolder = embyFolder,
                embyPaths = text("EMBY_PATHS")?.let(EmbyPaths::of) ?: EmbyPaths.NONE,
            )
        }

        private fun publicUrl(url: String): String = url.trimEnd('/').takeIf(PUBLIC_URL::matches)
            ?: throw BadSettings("PUBLIC_URL has to be a whole address, such as https://nas.example.com or https://example.com/media.")

        /** `LIBRARY_1`, `LIBRARY_2` and on, each `Films|films|/media/films|/media/more films`; a folder can be told from [folder]. */
        private fun libraries(env: Map<String, String>, folder: Path): List<NamedLibrary> =
            env.filter { (name, value) -> LIBRARY.matches(name) && value.isNotBlank() }.toSortedMap(compareBy({ it.removePrefix("LIBRARY_").toInt() }, { it })).map { (name, value) ->
                val parts = value.split('|').map { it.trim() }
                val type = parts.getOrNull(1)?.lowercase()?.let { word -> LibraryType.entries.firstOrNull { it.word == word } }
                val folders = parts.drop(2).filter { it.isNotEmpty() }
                if (parts[0].isEmpty() || type == null || folders.isEmpty()) {
                    throw BadSettings("$name is $value: make it a name, then films, series or mixed, then its folder or folders, such as Films|films|$folder/films.")
                }
                NamedLibrary(parts[0], type, folders.map { folder.resolve(it).normalize() })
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
