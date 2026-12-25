package app.yonto.media

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** Works out what to serve, again at each scan, since a share may be mounted later than this starts and Emby's libraries change. */
class Setup(private val settings: Settings, private val log: (String) -> Unit) {
    private val emby = settings.embyFolder?.let { Emby(it, settings.embyPaths) }
    private var lastOfEmby: EmbyLibraries? = null
    private var last: Served? = null
    private var realPaths = emptyMap<Path, Path>()
    private var said = emptySet<String>()

    /**
     * With libraries named and none of them there, nothing: the rest of the folder is what their owner left out.
     * @throws IOException when what is to be served is one folder and it isn't there.
     */
    fun served(): Served {
        val saying = LinkedHashSet<String>()
        val served = when {
            settings.libraries.isNotEmpty() -> {
                if (emby != null) saying += "LIBRARY_1 and on are set, so Emby's libraries aren't read."
                ofLibraries(settings.libraries, saying) { library, at -> "The library $library is at ${shown(at)}, which this container can't see. Add the folder with -v /path/to/it:${shown(at)}:ro" }
            }
            emby != null -> ofEmby(emby, saying)
            else -> null
        } ?: Served.whole(settings.folder, settings.embyFolder)
        // Once, not at every scan, until it is put right.
        (saying - said).forEach(log)
        said = saying
        last = served
        return served
    }

    private fun ofEmby(emby: Emby, saying: MutableSet<String>): Served? {
        val found = try {
            emby.libraries().also { lastOfEmby = it }
        } catch (failure: NoEmbyLibraries) {
            val kept = lastOfEmby
            saying += failure.message + if (kept == null) ". ${shown(settings.folder)} is served as it is." else ". Its libraries stay as they were."
            kept ?: return null
        }
        return ofLibraries(found.libraries, saying) { library, at ->
            when (val from = found.movedFrom[at]) {
                null -> "Emby's library $library is at ${shown(at)}, which this container can't see. Add the volume line Emby uses, or set EMBY_PATHS."
                else -> "Emby's library $library is at ${shown(from)}, which EMBY_PATHS makes ${shown(at)}, and this container can't see that."
            }
        }
    }

    /** Null where none of the folders Emby names is there. [missing] says which one isn't. */
    private fun ofLibraries(libraries: List<NamedLibrary>, saying: MutableSet<String>, missing: (library: String, at: Path) -> String): Served? {
        val reached = libraries.flatMap { it.folders }.distinct().mapNotNull { folder -> realPathOf(folder)?.let { folder to it } }.toMap()
        val there = libraries.mapNotNull { library ->
            val found = library.folders.filter { folder ->
                val real = reached[folder]
                if (real == null) saying += missing(shown(library.name), folder)
                val isPrivate = real != null && isEmbys(real)
                if (isPrivate) saying += "The library ${shown(library.name)} is at ${shown(folder)}, which holds Emby's own data, so it is left out."
                real != null && !isPrivate
            }
            library.copy(folders = found).takeIf { found.isNotEmpty() }
        }
        if (there.isEmpty()) {
            last?.takeIf { !it.isWhole }?.let { return it }
            if (settings.libraries.isNotEmpty()) {
                saying += "None of the libraries' folders is there, so there is nothing to show."
                return Served.of(emptyList(), emptyMap(), settings.embyFolder) { it }
            }
            saying += "None of the libraries' folders is there, so ${shown(settings.folder)} is served as it is."
            return null
        }
        realPaths = reached
        return Served.of(there, Served.namesOf(libraries.flatMap { it.folders }), settings.embyFolder, reached::getValue).also { saying += "Serving the libraries ${there.joinToString { shown(it.name) }}" }
    }

    private fun isEmbys(folder: Path): Boolean = settings.embyFolder?.let { overlap(folder, it) } == true

    /** Where [folder] is, one served before too while it can't be reached, since the scan keeps what it had. */
    private fun realPathOf(folder: Path): Path? = try {
        folder.takeIf { it.isAbsolute }?.toRealPath()?.takeIf(Files::isDirectory)
    } catch (_: IOException) {
        null
    } ?: realPaths[folder]
}

/** Whether one of these folders is the other or inside it, one mounted at two places counting as itself. */
fun overlap(one: Path, other: Path): Boolean = try {
    val (a, b) = one.toRealPath() to other.toRealPath()
    a.isIn(b) || b.isIn(a)
} catch (_: IOException) {
    false
}

private fun Path.isIn(folder: Path): Boolean = generateSequence(this) { it.parent }.any { Files.isSameFile(it, folder) }
