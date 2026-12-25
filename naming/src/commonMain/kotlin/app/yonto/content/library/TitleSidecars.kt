package app.yonto.content.library

import app.yonto.content.ExternalIds
import app.yonto.content.or

/** What the files beside a title's videos are to it. [ids] are the `.nfo`'s, then those the viewer wrote into the names. */
class TitleSidecars(
    val nfo: Nfo?,
    val poster: Sidecar?,
    val backdrop: Sidecar?,
    val ids: ExternalIds,
    val seasonPosters: Map<Int, Sidecar> = emptyMap(),
)

/**
 * Which files beside a library's videos belong to which title: the artwork
 * Kodi, Jellyfin and Emby name (`poster.jpg`, `folder.jpg`, `covers.jpg`, `<video>-poster.jpg`, `fanart.jpg`, an episode's `<video>-thumb.jpg`, a season's
 * `season01-poster.jpg` or its own folder's `poster.jpg`) and the
 * `.nfo` they write (`movie.nfo`, `<video>.nfo`, `tvshow.nfo`). A disc's poster is the largest picture it carries of
 * itself in its pictures folder ([app.yonto.content.files.DiscLayout.picturesPath]) before any of those.
 *
 * A file named for a folder (`poster.jpg`) belongs to a title only when the folder holds that title's videos and
 * no other's: a `poster.jpg` in a folder of thirty films is nobody's.
 */
class LibrarySidecars(private val tree: LibraryFolder?) {
    /** A folder of the tree and its files by their names. */
    private class Place(val folder: LibraryFolder) {
        val sidecars by lazy { NamedSidecars(folder.sidecars) }
    }

    private val byPath: Map<List<String>, Place> by lazy {
        buildMap { tree?.let { index(it, emptyList()) } }
    }

    private fun MutableMap<List<String>, Place>.index(folder: LibraryFolder, path: List<String>) {
        put(path, Place(folder))
        folder.folders.forEach { index(it, path + it.name) }
    }

    fun of(film: Film): TitleSidecars? {
        val ids = film.files.mapTo(HashSet()) { it.entry.id }
        val placed = film.files.mapNotNull { file -> byPath[file.folders]?.let { file to it } }
        val nfo = placed.firstNotNullOfOrNull { (file, place) ->
            place.sidecars.nfoNamed(stemOf(file) + ".nfo") ?: place.sidecars.nfoNamed("movie.nfo").takeIf { place.folder.holdsOnly(ids) }
        }?.nfo?.takeIf { it.kind != NfoKind.Show && it.kind != NfoKind.Episode }
        val poster = placed.firstNotNullOfOrNull { (file, place) -> discOf(file, place)?.sidecars?.discPoster() }
            ?: placed.firstNotNullOfOrNull { (file, place) -> place.sidecars.posterFor(stemOf(file), place.folder.holdsOnly(ids)) }
        val backdrop = placed.firstNotNullOfOrNull { (file, place) -> place.sidecars.backdropFor(stemOf(file), place.folder.holdsOnly(ids)) }
        return sidecarsOf(nfo, poster, backdrop, namedIds(film.files))
    }

    fun of(series: Series): TitleSidecars? {
        val files = series.seasons.flatMap { season -> season.episodes.flatMap { it.files } }
        val ids = files.mapTo(HashSet()) { it.entry.id }
        val seasons = seasonPlaces(files)
        val shows = files.map { it.folders }.distinct().map(::showPath).distinct().mapNotNull { path -> byPath[path]?.takeIf { it.folder.holdsOnly(ids) } }
        val nfo = shows.firstNotNullOfOrNull { it.sidecars.nfoNamed("tvshow.nfo") }?.nfo?.takeIf { it.kind != NfoKind.Movie && it.kind != NfoKind.Episode }
        val poster = shows.firstNotNullOfOrNull { it.sidecars.posterFor(null, true) ?: it.sidecars.seasonPoster() ?: seasonFolderPoster(seasons.getValue(it)) }
        val backdrop = shows.firstNotNullOfOrNull { it.sidecars.backdropFor(null, true) }
        // The first show folder's before another's, and a `season01-poster` beside the show before the season folder's own.
        val seasonPosters = shows.asReversed().fold(emptyMap<Int, Sidecar>()) { found, show ->
            found + seasonFolderPosters(seasons.getValue(show), ids) + show.sidecars.seasonPosters()
        }
        return sidecarsOf(nfo, poster, backdrop, namedIds(files), seasonPosters)
    }

    /** What the `.nfo` named for an episode's [file] says of it, where a library reads those. */
    fun nfoOf(file: ScannedFile): Nfo? = byPath[file.folders]?.sidecars?.nfoNamed(stemOf(file) + ".nfo")?.nfo?.takeIf { it.kind == NfoKind.Episode }

    /** The picture kept beside an episode's [file]. */
    fun stillOf(file: ScannedFile): Sidecar? = byPath[file.folders]?.sidecars?.stillFor(stemOf(file))

    /** The season folders [files] are in, by the show folder holding each, and none of another series' that lies beside them. */
    private fun seasonPlaces(files: List<ScannedFile>): Map<Place, List<Pair<Int, Place>>> {
        val seasons = files.map { it.folders }.distinct().mapNotNull { folders -> showPath(folders).let { show -> if (show.size < folders.size) folders.take(show.size + 1) else null } }.distinct()
        val found = seasons.mapNotNull { path -> byPath[path]?.let { place -> parseFolderName(place.folder.name).season?.let { path.dropLast(1) to (it to place) } } }
            .groupBy({ it.first }, { it.second })
        return found.entries.mapNotNull { (show, places) -> byPath[show]?.let { it to places } }.toMap().withDefault { emptyList() }
    }

    // A season folder's own `poster.jpg`, `folder.jpg` or `cover.jpg`, where the folder holds that series' videos alone.
    private fun seasonFolderPosters(seasons: List<Pair<Int, Place>>, ids: Set<String>): Map<Int, Sidecar> =
        seasons.mapNotNull { (season, place) -> place.sidecars.posterFor(null, place.folder.holdsOnly(ids))?.let { season to it } }.distinctBy { it.first }.toMap()

    // Season 1's own folder, `Season 1/folder.jpg`, for a show whose folder holds no poster.
    private fun seasonFolderPoster(seasons: List<Pair<Int, Place>>): Sidecar? =
        seasons.sortedBy { (season, _) -> if (season == 0) Int.MAX_VALUE else season }.firstNotNullOfOrNull { (_, place) -> place.sidecars.posterFor(null, true) }

    // The ids the viewer wrote into the names (`{tmdb-603}`): the file's own, else those of the folder that names the title.
    // Only that one folder, since an id on `Collections {tmdb-10}` is the collection's and not its films'.
    private fun namedIds(files: List<ScannedFile>): ExternalIds {
        val titledFolders = files.map { it.folders }.distinct().associateWith { folders ->
            folders.asReversed().map(::parseFolderName).firstOrNull { it.season == null && it.title.isNotBlank() && !isContainerName(it.title) }?.ids ?: ExternalIds()
        }
        return files.fold(ExternalIds()) { ids, file -> ids.or(idsInFileName(file.entry.name)).or(titledFolders.getValue(file.folders)) }
    }

    private fun sidecarsOf(nfo: Nfo?, poster: Sidecar?, backdrop: Sidecar?, namedIds: ExternalIds, seasonPosters: Map<Int, Sidecar> = emptyMap()): TitleSidecars? =
        if (nfo == null && poster == null && backdrop == null && namedIds == ExternalIds()) {
            null
        } else {
            TitleSidecars(nfo, poster, backdrop, (nfo?.ids ?: ExternalIds()).or(namedIds), seasonPosters)
        }

    private fun stemOf(file: ScannedFile) = if (file.disc != null) file.entry.name else file.entry.name.substringBeforeLast('.')

    private fun discOf(file: ScannedFile, place: Place): LibraryFolder? =
        file.disc?.let { place.folder.folders.firstOrNull { it.id == file.entry.id } }
}

// The folders above the first season folder, which is where a show's own files are.
private fun showPath(folders: List<String>): List<String> {
    val firstSeason = folders.indexOfFirst { parseFolderName(it).season != null }
    return if (firstSeason < 0) folders else folders.take(firstSeason)
}
