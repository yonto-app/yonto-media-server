package app.yonto.media

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** What a library is of: the titles it lists. What else is in its folders is listed under [Kind.OTHER]'s words. */
enum class LibraryType(val word: String, private val kind: Kind?) {
    FILMS("films", Kind.FILM),
    SERIES("series", Kind.SERIES),
    MIXED("mixed", null);

    fun lists(kind: Kind): Boolean = this.kind == null || this.kind == kind
}

/** A library as its owner set it up. */
data class NamedLibrary(
    val name: String,
    val type: LibraryType,
    val folders: List<Path>,
    /** In lower case, without the dot. */
    val ignoredExtensions: Set<String> = emptySet(),
    val readsNfo: Boolean = true,
    val isSearched: Boolean = true,
)

/**
 * What one scan is of: a folder whole, or the folders of [libraries]. A file is known by its path from the folder served,
 * and among several folders that begins with a name of its folder's own, so nothing else of the disk has a path.
 */
class Served private constructor(private val roots: Map<String, Path>, private val places: List<Pair<NamedLibrary, List<Path>>>, private val keptOut: Any?) {
    val libraries: List<NamedLibrary> get() = places.map { it.first }

    /** Each folder to list, by where it is among what is served. */
    val folders: Map<Path, Path> get() = roots.mapKeys { Path.of(it.key) }

    val isWhole: Boolean get() = WHOLE in roots

    fun isSameAs(other: Served): Boolean = roots == other.roots && places == other.places

    /** The file at [path] with every link in it followed, or null when that is outside what is served or nowhere. */
    fun fileAt(path: Path): Path? {
        val root = roots[WHOLE] ?: return roots[path.first().toString()]?.let { inside(if (path.nameCount == 1) it else it.resolve(path.subpath(1, path.nameCount))) }
        return inside(root.resolve(path))
    }

    /** Where [file] leads once every link in it is followed, or null when that is outside what is served or nowhere. */
    fun inside(file: Path): Path? = try {
        file.toRealPath().takeIf { real -> roots.values.any(real::startsWith) }
    } catch (_: IOException) {
        null
    }

    /** Whether a folder with these [attributes] is Emby's own, which could be mounted inside a library too. */
    fun keepsOut(attributes: BasicFileAttributes): Boolean = keptOut != null && attributes.fileKey() == keptOut

    /** The libraries what is at [path] is in: several where one's folder is inside another's. */
    fun librariesOf(path: Path): List<NamedLibrary> = places.filter { (_, places) -> places.any(path::startsWith) }.map { it.first }

    /** What is right in the folder at [path] and is a library's folder, or on the way to one. */
    fun namesTowardsLibraries(path: Path): Set<String> =
        if (isWhole) emptySet() else places.flatMap { it.second }.filter { it.startsWith(path) && it != path }.mapTo(HashSet()) { it.getName(path.nameCount).toString() }

    /** The names the folders of [library] are listed under. */
    fun topFoldersOf(library: NamedLibrary): Set<String> = places.filter { it.first === library }.flatMap { it.second }.mapTo(HashSet()) { it.first().toString() }

    companion object {
        private const val WHOLE = ""

        val NOTHING = Served(emptyMap(), emptyList(), null)

        /**
         * [folder] but for what is in [private].
         * @throws IOException when there is no [folder].
         */
        fun whole(folder: Path, private: Path? = null): Served = Served(mapOf(WHOLE to folder.toRealPath()), emptyList(), private?.let(::keyOf))

        private fun keyOf(folder: Path): Any? = try {
            Files.readAttributes(folder, BasicFileAttributes::class.java).fileKey()
        } catch (_: IOException) {
            null
        }

        /**
         * The [libraries], each folder at its [realPathOf], but for what is in [private]. Each is called by the [names] of its own, which don't depend on
         * which of them are there now, so what was found under one is never taken for another's.
         */
        fun of(libraries: List<NamedLibrary>, names: Map<Path, String>, private: Path?, realPathOf: (Path) -> Path): Served {
            val folders = libraries.flatMap { it.folders }.distinct().associateBy(realPathOf)
            val roots = folders.filterKeys { folder -> folders.keys.none { it != folder && folder.startsWith(it) } }.map { (real, folder) -> names.getValue(folder) to real }.toMap()
            return Served(
                roots,
                libraries.map { library ->
                    library to library.folders.map(realPathOf).map { folder ->
                        val (name, root) = roots.entries.first { folder.startsWith(it.value) }
                        if (folder == root) Path.of(name) else Path.of(name).resolve(root.relativize(folder))
                    }
                },
                private?.let(::keyOf),
            )
        }

        /** What to call each of [folders]: its own name, or where several have that, its whole path. */
        fun namesOf(folders: List<Path>): Map<Path, String> {
            val own = folders.distinct().groupBy { it.fileName?.toString() ?: "media" }
            val taken = own.filterValues { it.size == 1 }.keys.toHashSet()
            return own.flatMap { (name, alike) ->
                if (alike.size == 1) return@flatMap listOf(alike.single() to name)
                alike.map { folder ->
                    val whole = folder.joinToString(" ")
                    folder to generateSequence(1) { it + 1 }.map { if (it == 1) whole else "$whole $it" }.first(taken::add)
                }
            }.toMap()
        }
    }
}
