package app.yonto.media

import app.yonto.content.files.DiscLayout
import app.yonto.content.files.FileEntry
import app.yonto.content.files.SiblingSubtitle
import app.yonto.content.files.subtitlesBeside
import app.yonto.content.library.LibraryFolder
import app.yonto.content.library.LibraryGrouping
import app.yonto.content.library.LibrarySidecars
import app.yonto.content.library.ScannedFile
import app.yonto.content.library.comesWithAFilm
import app.yonto.content.library.filmsById
import app.yonto.content.library.seriesById
import app.yonto.content.library.sortKeyOf
import app.yonto.content.library.videoStemOf
import java.nio.file.Path
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Base64

/** [path] as the log says it, on one line whatever is in its name. */
fun shown(path: Path): String = shown(path.toString())

fun shown(name: String): String = name.replace(Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]"), "?")

/**
 * A folder as a scan found it: the [names] of the folders down to it, the videos right in it, the pictures and `.nfo`
 * files beside them ([sidecars]) and their subtitles, and the folders in it. A disc's is known by its film's [id], and holds the pictures of itself.
 */
class Folder(
    val names: List<String>,
    val videos: List<Video>,
    override val folders: List<Folder>,
    override val sidecars: List<Beside>,
    val subtitles: List<Subtitle> = emptyList(),
    override val id: String? = null,
) : LibraryFolder {
    override val name: String get() = names.lastOrNull().orEmpty()

    override fun holdsOnly(ids: Set<String>): Boolean = videos.all { it.place in ids || comesWithAFilm(it.name) }

    /** Whether it holds the very objects of [other], as one scanned again unchanged does, so that one can stand for it. */
    fun isSameAs(other: Folder): Boolean =
        names == other.names && id == other.id && videos.areThe(other.videos) && sidecars.areThe(other.sidecars) &&
            subtitles.areThe(other.subtitles) && folders.areThe(other.folders)

    private fun <T : Any> List<T>.areThe(others: List<T>) = size == others.size && indices.all { this[it] === others[it] }

    fun folder(name: String): Folder? = folders.firstOrNull { it.name == name }

    // By each name a subtitle could go with, since a folder of a thousand episodes is asked about each of them.
    private val subtitlesByStem by lazy { subtitles.flatMap { file -> stemsOf(file.name).map { it to file } }.groupBy({ it.first }, { it.second }) }
    private val videosByStem by lazy { videos.groupBy { videoStemOf(it.name) } }

    fun subtitlesOf(video: Video): List<SiblingSubtitle> {
        val near = subtitlesByStem[videoStemOf(video.name)] ?: return emptyList()
        val videos = near.flatMap { stemsOf(it.name) }.distinct().flatMap { videosByStem[it].orEmpty() }
        return subtitlesBeside(
            FileEntry(video.place, video.name, isFolder = false),
            near.map { FileEntry(it.place, it.name, isFolder = false) } + videos.map { FileEntry(it.place, it.name, isFolder = false) },
        )
    }

    /** `alien.covenant.en` and `alien.covenant` and `alien`, of `Alien.Covenant.en.srt`. */
    private fun stemsOf(name: String): List<String> = generateSequence(videoStemOf(name)) { stem -> stem.substringBeforeLast('.', "").ifEmpty { null } }.toList()

    /** This folder and every one below it. */
    fun all(): Sequence<Folder> = sequenceOf(this) + folders.asSequence().flatMap { it.all() }

    fun scanned(): List<ScannedFile> =
        videos.map { ScannedFile(names, FileEntry(it.place, it.name, isFolder = false), disc = if (it.isDisc) DiscLayout.BLU_RAY else null) } +
            folders.flatMap { it.scanned() }
}

/**
 * The films, series and other videos of [root], found in what was [served], as they are listed and searched. [grouping] is the last library's, so that
 * only the names of what changed since are read again: it reads some ten thousand a second.
 */
class Library(val root: Folder, val served: Served, grouping: LibraryGrouping = LibraryGrouping()) {
    private val files: Map<String, MediaFile> = root.all().flatMap { it.videos + it.sidecars + it.subtitles }.associateBy { it.place }
    private val titles: Map<String, Title> = grouping.apply { setAll(root.scanned()) }.library(root).let { read ->
        val videos = { file: ScannedFile -> files.getValue(file.entry.id) as Video }
        val beside = LibrarySidecars(read.tree)
        filmsById(read).map { (id, film) -> Title.of(id, film, videos, beside, served) } +
            seriesById(read).map { (id, series) -> Title.of(id, series, videos, beside, served) } +
            read.unparsed.map { Title.of(videos(it), served) }
    }.associateBy { it.id }
    private val byName = titles.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { title: Title -> sortKeyOf(title.name) }.thenBy { it.year }.thenBy { it.id })

    /**
     * What the app shows a category each of: the libraries named, by their names, and what they don't list; or with none
     * named, the films, the series and the rest. One with nothing in it is left out.
     */
    val sections: List<Section> = if (served.isWhole) {
        Kind.entries.map { kind -> Section(kind.category, kind.words, byName.filter { it.kind == kind }) }
    } else {
        val libraries = served.libraries.mapIndexed { index, library ->
            val alike = served.libraries.take(index).count { it.name == library.name }
            val titles = byName.filter { library in it.libraries && library.type.lists(it.kind) }
            Section(idOf("library\n${library.name}\n$alike"), library.name, titles, served.topFoldersOf(library))
        }
        libraries + Section(Kind.OTHER.category, Kind.OTHER.words, byName.filter { title -> title.libraries.none { it.type.lists(title.kind) } })
    }.filter { it.titles.isNotEmpty() }

    fun section(id: String): Section? = sections.firstOrNull { it.id == id }

    fun title(id: String): Title? = titles[id]

    /** The file [fileId] names: the same one, there or wherever it was moved to since, else what took its place. */
    fun file(fileId: String): MediaFile? {
        val there = files[MediaFile.placeOf(fileId)]
        return (there?.takeIf { it.isCopyOf(fileId) } ?: files.values.firstOrNull { it.isCopyOf(fileId) } ?: there)?.takeIf { it.isSent }
    }

    /** The subtitle files that are [video]'s, each with what its name says of it. */
    fun subtitlesOf(video: Video): List<Pair<Subtitle, SiblingSubtitle>> {
        val folder = video.path.toList().dropLast(1).fold(root as Folder?) { folder, name -> folder?.folder(name.toString()) } ?: return emptyList()
        return folder.subtitlesOf(video).map { files.getValue(it.entry.id) as Subtitle to it }
    }

    /** The one already known where [file] is, unchanged since, so that scanning a big library again takes little memory. */
    fun unchanged(file: MediaFile): MediaFile? = files[file.place]?.takeIf(file::isUnchangedFrom)

    /** The titles with every word of [query] in their names, then those of a genre or a person called that. */
    fun search(query: String): List<Title> {
        val words = folded(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val searched = byName.filter { title -> title.libraries.isEmpty() || title.libraries.any { it.isSearched } }
        val (named, others) = searched.partition { title -> folded(title.searchedText).let { text -> words.all { it in text } } }
        val asked = words.joinToString(" ")
        return named + others.filter { title -> title.genres.any { folded(it).startsWith(asked) } || title.people.any { asked in folded(it) } }
    }

    companion object {
        /** One with nothing in it, as before anything is found. */
        val EMPTY = Library(Folder(emptyList(), emptyList(), emptyList(), emptyList()), Served.NOTHING)
    }
}

/** The [titles], by name, the app lists as one category called [name]; [among] are the folders at the top of what is served that it is of, or all. */
class Section(val id: String, val name: String, val titles: List<Title>, among: Set<String>? = null) {
    /** The folders at the top of what is served that hold its titles, each name by its id. */
    val topFolders: Map<String, String> = titles.flatMapTo(HashSet()) { it.topFolders }.filter { among == null || it in among }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { name: String -> name }.thenBy { it }).associateBy { idOf("folder\n$it") }

    /** The genres of its titles, the most common first, each as it was first spelled by what it is told by. */
    val genres: Map<String, String> = titles.flatMap { it.genres }.groupBy(::folded).entries.sortedByDescending { it.value.size }.take(MAX_GENRES).associate { it.key to it.value.first() }

    /** A video no name places has no year. */
    val sorts: List<Sort> = Sort.entries.filter { it != Sort.YEAR || titles.any { title -> title.kind != Kind.OTHER } }

    fun listed(sort: Sort, topFolderId: String?, genre: String?): List<Title> {
        val folder = topFolderId?.let { topFolders[it] ?: return emptyList() }
        val titles = titles.filter { title -> (folder == null || folder in title.topFolders) && (genre == null || title.genres.any { folded(it) == genre }) }
        // Each sort is stable, so titles of one day or one year stay in the order of their names.
        return when (sort) {
            Sort.ADDED -> titles.sortedByDescending { it.added }
            Sort.TITLE -> titles
            Sort.YEAR -> titles.sortedByDescending { it.year ?: Int.MIN_VALUE }
        }
    }

    enum class Sort(val id: String, val words: String, val meaning: String) {
        ADDED("added", "Recently added", "recentlyAdded"),
        TITLE("title", "Title", "title"),
        YEAR("year", "Year", "year"),
    }

    private companion object {
        const val MAX_GENRES = 30
    }
}

private val ACCENTS = Regex("\\p{Mn}+")

/** [text] with its case and accents taken off, so `Amelie` finds `Amélie`. */
private fun folded(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

fun idOf(text: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).copyOf(16))
