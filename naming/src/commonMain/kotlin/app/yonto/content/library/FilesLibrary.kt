package app.yonto.content.library

import app.yonto.content.files.DiscLayout
import app.yonto.content.files.FileEntry
import app.yonto.content.files.isVideo
import app.yonto.content.files.NaturalOrder

/**
 * A file found by a scan and the names of the folders above it, outermost first, not counting the source's root.
 * [folderId] is the location's own handle for the folder it is in, null for the root. A [disc] is a disc folder played as
 * one video, named by the folders above it alone.
 */
data class ScannedFile(val folders: List<String>, val entry: FileEntry, val folderId: String? = null, val disc: DiscLayout? = null)

data class Film(val title: String, val year: Int?, val files: List<ScannedFile>)

/** A [number] of null holds episodes the names give no season for: `Show - 03`, or a daily show's dates. */
data class Season(val number: Int?, val episodes: List<LibraryEpisode>)

/**
 * One episode, or several in one file; [files] has more than one entry when the same episode is there twice.
 * [seasonByFolder] says its season is only its season folder's (`Season 1/1071.mkv`), never its name's.
 */
data class LibraryEpisode(
    val numbers: List<Int>,
    val airDate: AirDate?,
    val title: String?,
    val files: List<ScannedFile>,
    val seasonByFolder: Boolean = false,
)

data class Series(val title: String, val year: Int?, val seasons: List<Season>)

/**
 * A files source's videos as films and series, with [unparsed] holding every video whose name
 * and folders do not say what it is: they are kept as themselves, never dropped and never
 * guessed into a series. [tree] is the folders the scan read, which is where the artwork and `.nfo` beside the
 * videos are; a scan still going keeps the last library's, and a first scan has none.
 */
data class FilesLibrary(val films: List<Film>, val series: List<Series>, val unparsed: List<ScannedFile>, val tree: LibraryFolder? = null) {
    val videos: Int by lazy {
        films.sumOf { it.files.size } + series.sumOf { show -> show.seasons.sumOf { season -> season.episodes.sumOf { it.files.size } } } + unparsed.size
    }

    fun files(): List<ScannedFile> =
        films.flatMap { it.files } + series.flatMap { show -> show.seasons.flatMap { season -> season.episodes.flatMap { it.files } } } + unparsed
}

/** Groups [scanned] whole; [LibraryGrouping] gives the same library a folder at a time. */
fun buildLibrary(scanned: List<ScannedFile>): FilesLibrary {
    val shelf = shelve(shownOnce(scanned))
    return FilesLibrary(
        films = groupFilms(shelf.films).sortedWith(FILM_ORDER),
        series = groupSeries(shelf.episodes).sortedWith(SERIES_ORDER),
        unparsed = shelf.unparsed,
    )
}

/** Whether a scanned file is a video the library shows: not one hidden by its name or a folder's. */
internal fun isShown(file: ScannedFile): Boolean =
    (file.entry.isVideo() || file.disc != null) && !file.entry.name.startsWith('.') && file.folders.none { it.startsWith('.') }

/** The videos of [scanned] the library shows, in [FILE_ORDER], a file a drive keeps in two folders once, in the first. */
internal fun shownOnce(scanned: List<ScannedFile>): List<ScannedFile> = scanned.filter(::isShown).sortedWith(FILE_ORDER).distinctBy { it.entry.id }

internal fun ScannedFile.path(): String = (folders + entry.name).joinToString("/")

/** The order of a library's videos: by path, and by id where two have one path, so it never depends on the order they came in. */
internal val FILE_ORDER: Comparator<ScannedFile> = compareBy<ScannedFile, String>(NaturalOrder) { it.path() }.thenBy { it.entry.id }

internal val FILM_ORDER: Comparator<Film> = compareBy<Film, String>(NaturalOrder) { sortKeyOf(it.title) }.thenBy { it.year ?: Int.MIN_VALUE }

internal val SERIES_ORDER: Comparator<Series> = compareBy<Series, String>(NaturalOrder) { sortKeyOf(it.title) }.thenBy { it.year ?: Int.MIN_VALUE }

/** [files] placed as films, episodes and what no name placed, each in [FILE_ORDER]; [files] come in it, and are all [isShown]. */
internal class Shelf(val films: List<Placed<ScannedFile>>, val episodes: List<Placed<PlacedEpisode>>, val unparsed: List<ScannedFile>)

/** Places [files], in [FILE_ORDER]. A run of numbers is only ever one folder's, so a folder's files placed alone are placed as they are among all the rest. */
internal fun shelve(files: List<ScannedFile>): Shelf {
    // The files of a folder share its names, read once.
    val folderNames = HashMap<List<String>, List<ParsedFolder>>()
    val placements = files.map { place(it, folderNames.getOrPut(it.folders) { it.folders.map(::parseFolderName) }) }
    val numbered = buildMap {
        placements.forEachIndexed { at, placement ->
            when (placement) {
                is Placement.Film -> placement.run?.let { put(at, it) }
                is Placement.BareNumber -> put(at, Numbered(RunNumber(placement.showTitle, files[at].entry.name.substringBeforeLast('.'), bare = true), placement.year))
                else -> Unit
            }
        }
    }
    val runs = numberedRuns(numbered) { files[it].folders }
    val films = mutableListOf<Placed<ScannedFile>>()
    val episodes = mutableListOf<Placed<PlacedEpisode>>()
    val unparsed = mutableListOf<ScannedFile>()
    placements.forEachIndexed { at, placement ->
        val file = files[at]
        val run = runs[at]
        when {
            run != null -> {
                val parsed = ParsedName(run.run.title, run.year, episodes = listOf(run.run.number), episodeTitle = run.run.episodeTitle)
                episodes += Placed(run.run.title, run.year, PlacedEpisode(null, parsed, file))
            }
            placement is Placement.Film -> films += Placed(placement.title, placement.year, file)
            placement is Placement.Episode -> episodes += Placed(placement.title, placement.year, PlacedEpisode(placement.season, placement.parsed, file, placement.seasonByFolder))
            // A bare number no run took, as much as a name nothing placed.
            else -> unparsed += file
        }
    }
    return Shelf(films, episodes, unparsed)
}

/** Films of one title, or of every title, in [FILE_ORDER], as the films they are, in the order of their titles' first files. */
internal fun groupFilms(placed: List<Placed<ScannedFile>>): List<Film> =
    groupByIdentity(placed).map { (title, year, items) -> Film(title, year, items) }

internal fun groupSeries(placed: List<Placed<PlacedEpisode>>): List<Series> =
    groupByIdentity(placed, canJoin = ::seasonsDisjoint).map { (title, year, items) -> Series(title, year, seasonsOf(items)) }

// As libraries file a title: The Grand Budapest Hotel under G. English's articles alone.
private val LEADING_ARTICLE = Regex("""^(?:the|a|an)\s+""", RegexOption.IGNORE_CASE)

fun sortKeyOf(title: String): String = title.replace(LEADING_ARTICLE, "").ifEmpty { title }

internal class Placed<T>(val title: String, val year: Int?, val item: T)

internal class PlacedEpisode(val season: Int?, val parsed: ParsedName, val file: ScannedFile, val seasonByFolder: Boolean = false)

private sealed interface Placement {
    data class Film(val title: String, val year: Int?, val run: Numbered? = null) : Placement
    data class Episode(val title: String, val year: Int?, val season: Int?, val parsed: ParsedName, val seasonByFolder: Boolean) : Placement
    data class BareNumber(val showTitle: String, val year: Int?) : Placement
    data object Unparsed : Placement
}

/** Where [file] goes, its [folders] read already. */
private fun place(file: ScannedFile, folders: List<ParsedFolder>): Placement {
    val stem = file.entry.name.substringBeforeLast('.')
    val folderSeason = folders.lastOrNull { it.season != null }?.season
    val showFolder = folders.lastOrNull { it.title.isNotBlank() && !isContainerName(it.title) }
    // A disc is named by its folders, or at a source's root by the name it gives itself; one in a season's folder holds that
    // season's episodes, which it does not say apart.
    if (file.disc != null) {
        val named = showFolder ?: parseFolderName(file.entry.name).takeIf { file.folders.isEmpty() && it.title.isNotBlank() && !isContainerName(it.title) }
        return if (named == null || folderSeason != null || file.folders.any(::isExtraFolder)) Placement.Unparsed else Placement.Film(named.title, named.year)
    }
    if (isMachineName(file.entry.name) || isExtraFileName(stem) || file.folders.any(::isExtraFolder)) return Placement.Unparsed
    val reading = readFileName(file.entry.name, inSeasonFolder = folderSeason != null)
    val parsed = reading.parsed
    val ownTitle = parsed.title.takeUnless { it.isBlank() || isGenericFileTitle(it) }
    val bareNumber = !parsed.isEpisode && parsed.year == null && ownTitle != null && ownTitle.all { it in '0'..'9' }
    // `01.mkv` in a show's folder is probably an episode and may be anything else; a film called `01` or `12` is rarer than that.
    if (bareNumber && (ownTitle.length <= 2 || ownTitle.startsWith('0'))) {
        return if (showFolder != null) Placement.BareNumber(showFolder.title, showFolder.year) else Placement.Unparsed
    }
    val title = ownTitle ?: showFolder?.title ?: return Placement.Unparsed
    val sameShow = ownTitle == null || (showFolder != null && titleKey(showFolder.title) == titleKey(ownTitle))
    val year = parsed.year ?: showFolder?.year.takeIf { sameShow }
    return when {
        parsed.isEpisode -> Placement.Episode(title, year, parsed.season ?: folderSeason, parsed, seasonByFolder = parsed.season == null && folderSeason != null)
        // A season folder's file with no episode number, or a season pack's name, is not a film.
        folderSeason != null || parsed.season != null -> Placement.Unparsed
        ownTitle == null -> Placement.Film(title, year)
        bareNumber -> Placement.Film(title, year, bareRun(ownTitle, showFolder))
        else -> Placement.Film(title, year, reading.run?.let { namedRun(it, year, showFolder) })
    }
}

/** A [run] number with the year its name gives, and the year of the folder named for its title. */
private data class Numbered(val run: RunNumber, val year: Int?, val folderYear: Int? = null)

// `1071.mkv` in a show's folder is as likely a long run's episode as `300` is a film, so a run decides; a year is never one.
private fun bareRun(digits: String, showFolder: ParsedFolder?): Numbered? =
    if (showFolder == null || isYear(digits)) null else Numbered(RunNumber(showFolder.title, digits, bare = true), showFolder.year)

private fun namedRun(run: RunNumber, year: Int?, showFolder: ParsedFolder?): Numbered =
    Numbered(run, year, showFolder?.year.takeIf { showFolder != null && titleKey(showFolder.title) == titleKey(run.title) })

/**
 * Films called `Frieren 01`, `Frieren 02`, `Frieren 03` in one folder, and `01.mkv`, `02.mkv`, `03.mkv` under a show's folder,
 * are a series' episodes: three numbers in a row are not a coincidence. A lone `Frieren 01` is as likely a film, and
 * `Toy Story 1`, `2` and `3` or `Rocky 1` to `4` are films, so a named run needs numbers that cannot be a film's:
 * zero-padded (`01` to `12`: all as wide as the first, which starts with 0), all ten and up, or all after a hyphen in the
 * title with nothing after them (`Show - 1`, the episode style a film's sequel is not named in; `Saga - 4 - A New Hope` and
 * `Movie (2010) - 1` may be one).
 * A bare number under a show's folder is an episode whatever its padding or width. A run is one series whatever years its
 * names carry: it takes the earliest, else the year of the folder named for it.
 */
private fun <K> numberedRuns(candidates: Map<K, Numbered>, folders: (K) -> List<String>): Map<K, Numbered> {
    val promoted = mutableMapOf<K, Numbered>()
    candidates.entries.groupBy { (file, numbered) -> folders(file) to titleKey(numbered.run.title) }.values.forEach { group ->
        val byNumber = group.groupBy { it.value.run.number }
        var run = mutableListOf<Int>()
        fun close() {
            val members = run.flatMap { byNumber.getValue(it) }
            val numbers = members.map { it.value.run }
            val padded = numbers.map { it.digits.length }.distinct().size == 1 && numbers.any { it.padded }
            val certain = run.size >= 3 && (numbers.all { it.bare } || numbers.all { it.afterHyphen && it.episodeTitle == null } || padded || run.all { it >= 10 })
            val year = members.mapNotNull { it.value.year }.minOrNull() ?: members.firstNotNullOfOrNull { it.value.folderYear }
            if (certain) members.forEach { promoted[it.key] = it.value.copy(year = year) }
            run = mutableListOf()
        }
        for (number in byNumber.keys.sorted()) {
            if (run.isNotEmpty() && number != run.last() + 1) close()
            run += number
        }
        close()
    }
    return promoted
}

/** A title as it is told from others: its letters and digits, whatever their case. */
fun titleKey(title: String): String = title.lowercase().filter { it.isLetterOrDigit() }

private data class Group<T>(val title: String, val year: Int?, val items: List<T>)

/**
 * Items with one title are one work. The year only tells two apart when the names give two
 * different ones (`Doctor Who` 1963 and 2005) and [canJoin] says the two are not parts of one run;
 * a name with no year joins the only work there is.
 * A work's year is the earliest the names give it.
 */
private fun <T> groupByIdentity(placed: List<Placed<T>>, canJoin: (List<T>, List<T>) -> Boolean = { _, _ -> false }): List<Group<T>> =
    placed.groupBy { titleKey(it.title) }.values.flatMap { sameTitle ->
        val works = mutableListOf<MutableList<Placed<T>>>()
        for (sameYear in sameTitle.filter { it.year != null }.groupBy { it.year!! }.toList().sortedBy { it.first }.map { it.second }) {
            val into = works.firstOrNull { canJoin(it.map(Placed<T>::item), sameYear.map(Placed<T>::item)) }
            if (into != null) into += sameYear else works += sameYear.toMutableList()
        }
        val yearless = sameTitle.filter { it.year == null }
        if (works.size == 1) works.single() += yearless else if (yearless.isNotEmpty()) works += yearless.toMutableList()
        works.map { items -> Group(commonSpelling(items.map { it.title }), items.mapNotNull { it.year }.minOrNull(), items.map { it.item }) }
    }

// A remake starts again at season 1; a later season of the same show carries a later year.
private fun seasonsDisjoint(first: List<PlacedEpisode>, second: List<PlacedEpisode>): Boolean =
    first.map { it.season }.toSet().intersect(second.map { it.season }.toSet()).isEmpty()

private fun commonSpelling(titles: List<String>): String =
    titles.groupingBy { it }.eachCount().entries.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { -titles.indexOf(it.key) })!!.key

/** A series' seasons by number, a run with none first and the specials (season 0) last. */
val SEASON_ORDER: Comparator<Season> = compareBy({ it.number == 0 }, { it.number ?: Int.MIN_VALUE })

private fun seasonsOf(items: List<PlacedEpisode>): List<Season> =
    items.groupBy { it.season }.map { (number, inSeason) ->
        val episodes = inSeason.groupBy { it.parsed.episodes to it.parsed.airDate }.map { (key, same) ->
            LibraryEpisode(key.first, key.second, same.firstNotNullOfOrNull { it.parsed.episodeTitle }, same.map { it.file }, same.all { it.seasonByFolder })
        }
        Season(number, episodes.sortedWith(compareBy<LibraryEpisode> { it.numbers.firstOrNull() ?: Int.MAX_VALUE }.thenBy { it.airDate?.let { d -> d.year * 10000 + d.month * 100 + d.day } ?: Int.MAX_VALUE }))
    }.sortedWith(SEASON_ORDER)
