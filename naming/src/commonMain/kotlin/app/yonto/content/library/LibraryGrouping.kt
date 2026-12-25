package app.yonto.content.library

/**
 * A library grouped a folder at a time, which is what [buildLibrary] gives for the same files: [put] places again only
 * the folders its files are in, and groups again only the titles those folders hold, so a scan shows what it has found
 * at the cost of what it found rather than of the whole library.
 *
 * That holds because a folder's files are placed alone as they are among the rest ([shelve]) and a title is grouped
 * from its own files alone, so the titles a folder holds are all a change to it can move. Only the files are kept, by
 * folder, and the folders each title is in: a folder is placed again when it changes or a title it holds is grouped
 * again, which costs a little time and saves keeping every file's placing.
 */
class LibraryGrouping {
    private val files = HashMap<String, ScannedFile>()
    private val folders = HashMap<List<String>, List<ScannedFile>>()
    private val films = Titles(::groupFilms, { it }, FILM_ORDER) { it.films }
    private val series = Titles(::groupSeries, PlacedEpisode::file, SERIES_ORDER) { it.episodes }
    private var unparsed: List<ScannedFile> = emptyList()

    /** Adds [scanned], each in place of the one with its id, the last where two share one; false when that changed nothing. */
    fun put(scanned: Collection<ScannedFile>): Boolean {
        val leaving = HashMap<List<String>, MutableSet<String>>()
        val arriving = HashMap<List<String>, MutableList<ScannedFile>>()
        for (file in scanned.associateBy { it.entry.id }.values) {
            val before = files.put(file.entry.id, file)
            if (before == file) continue
            if (before != null && isShown(before)) leaving.getOrPut(before.folders) { HashSet() } += before.entry.id
            if (isShown(file)) arriving.getOrPut(file.folders) { mutableListOf() } += file
        }
        reshelve(leaving, arriving)
        return leaving.isNotEmpty() || arriving.isNotEmpty()
    }

    /** Makes the library [scanned] and nothing else. */
    fun setAll(scanned: List<ScannedFile>) {
        val shown = shownOnce(scanned)
        val kept = shown.mapTo(HashSet()) { it.entry.id }
        val leaving = HashMap<List<String>, MutableSet<String>>()
        files.values.removeAll { file ->
            (file.entry.id !in kept).also { gone -> if (gone && isShown(file)) leaving.getOrPut(file.folders) { HashSet() } += file.entry.id }
        }
        reshelve(leaving, emptyMap())
        put(shown)
    }

    fun library(tree: LibraryFolder?): FilesLibrary = FilesLibrary(films.all(), series.all(), unparsed, tree)

    private fun reshelve(leaving: Map<List<String>, Set<String>>, arriving: Map<List<String>, List<ScannedFile>>) {
        if (leaving.isEmpty() && arriving.isEmpty()) return
        // The folders placed for this change, each once.
        val placed = HashMap<List<String>, Placings>()
        val goneOthers = mutableListOf<ScannedFile>()
        val newOthers = mutableListOf<ScannedFile>()
        for (path in leaving.keys + arriving.keys) {
            val before = folders[path].orEmpty()
            val gone = leaving[path].orEmpty()
            // A file met twice in one batch is the later one.
            val came = arriving[path].orEmpty().filter { files[it.entry.id] === it }
            val now = (before.filter { it.entry.id !in gone } + came).sortedWith(FILE_ORDER)
            if (now.isEmpty()) folders.remove(path) else folders[path] = now
            val was = Placings(shelve(before))
            val placing = Placings(shelve(now)).also { placed[path] = it }
            films.moved(path, was, placing)
            series.moved(path, was, placing)
            goneOthers += was.unparsed
            newOthers += placing.unparsed
        }
        val placingsOf = { path: List<String> -> placed.getOrPut(path) { Placings(shelve(folders.getValue(path))) } }
        films.regroup(placingsOf)
        series.regroup(placingsOf)
        unparsed = unparsed.patched(goneOthers, newOthers, FILE_ORDER)
    }

    /** A folder's films and episodes by the key of their title, and its videos no name placed. */
    private class Placings(shelf: Shelf) {
        val films: Map<String, List<Placed<ScannedFile>>> = shelf.films.groupBy { titleKey(it.title) }
        val episodes: Map<String, List<Placed<PlacedEpisode>>> = shelf.episodes.groupBy { titleKey(it.title) }
        val unparsed: List<ScannedFile> = shelf.unparsed
    }

    /**
     * One kind of title, films or series, by the key of their title: the folders holding each, its works, and every work
     * in the library's order. Works [buildLibrary] sorts as equal keep the order of their titles' first files, and a
     * title's works the order it gave them, so this order is the same.
     */
    private class Titles<T, W>(
        private val group: (List<Placed<T>>) -> List<W>,
        private val fileOf: (T) -> ScannedFile,
        order: Comparator<W>,
        private val placedIn: (Placings) -> Map<String, List<Placed<T>>>,
    ) {
        private class Work<W>(val value: W, val first: ScannedFile, val index: Int)

        /** The folders holding a title, and its works. */
        private class Title<W>(val folders: MutableList<List<String>> = ArrayList(1), var works: List<Work<W>> = emptyList())

        private val order: Comparator<Work<W>> = compareBy<Work<W>, W>(order) { it.value }.thenBy(FILE_ORDER) { it.first }.thenBy { it.index }
        private val titles = HashMap<String, Title<W>>()
        private val moved = HashSet<String>()
        private var sorted: List<Work<W>> = emptyList()

        fun all(): List<W> = sorted.map { it.value }

        /** The folder at [path] places [now] where it placed [before]: their titles are grouped again at [regroup]. */
        fun moved(path: List<String>, before: Placings, now: Placings) {
            val had = placedIn(before).keys
            val has = placedIn(now).keys
            for (key in had - has) titles[key]?.folders?.remove(path)
            for (key in has - had) titles.getOrPut(key) { Title() }.folders += path
            moved += had
            moved += has
        }

        fun regroup(placingsOf: (List<String>) -> Placings) {
            if (moved.isEmpty()) return
            val gone = mutableListOf<Work<W>>()
            val made = mutableListOf<Work<W>>()
            for (key in moved) {
                val title = titles[key] ?: continue
                gone += title.works
                if (title.folders.isEmpty()) {
                    titles.remove(key)
                    continue
                }
                val placed = title.folders.flatMap { placedIn(placingsOf(it)).getValue(key) }.sortedWith(compareBy(FILE_ORDER) { fileOf(it.item) })
                val first = fileOf(placed.first().item)
                title.works = group(placed).mapIndexed { index, work -> Work(work, first, index) }
                made += title.works
            }
            moved.clear()
            sorted = sorted.patched(gone, made, order)
        }
    }
}

/**
 * This list, in [order], without [gone] and with [added]: a binary search for each of those, and one pass. Nothing in it
 * is equal in [order] to anything else, so a search finds the one meant.
 */
internal fun <T> List<T>.patched(gone: Collection<T>, added: Collection<T>, order: Comparator<in T>): List<T> {
    if (gone.isEmpty() && added.isEmpty()) return this
    val skipped = gone.mapTo(HashSet()) { item -> binarySearch(item, order).also { check(it >= 0) { "$item is not in the list" } } }
    val adding = added.sortedWith(order)
    val at = adding.map { item -> binarySearch(item, order).let { if (it >= 0) it else -it - 1 } }
    val result = ArrayList<T>(size - skipped.size + adding.size)
    var next = 0
    for (index in 0..size) {
        while (next < adding.size && at[next] == index) result += adding[next++]
        if (index < size && index !in skipped) result += this[index]
    }
    return result
}
