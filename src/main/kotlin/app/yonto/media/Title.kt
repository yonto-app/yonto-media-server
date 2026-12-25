package app.yonto.media

import app.yonto.content.ExternalIds
import app.yonto.content.library.Film
import app.yonto.content.library.LibrarySidecars
import app.yonto.content.library.Nfo
import app.yonto.content.library.ScannedFile
import app.yonto.content.library.Series
import app.yonto.content.library.TitleSidecars
import app.yonto.content.library.best
import app.yonto.content.library.label
import app.yonto.content.library.ownTitle

/** What a title is, and the category it is listed in. */
enum class Kind(val category: String, val words: String, val type: String) {
    FILM("films", "Films", "MOVIE"),
    SERIES("series", "Series", "SERIES"),
    OTHER("other", "Other videos", "MOVIE"),
}

/** One way to play a title: a film's copy or part, or a series' [episode]. */
class Option(val label: String, val video: Video, val episode: Episode? = null)

/** An episode, whose [season] and [number] its name may not say; [nfo] is its own `.nfo`, and [still] the picture beside it. */
class Episode(val season: Int?, val number: Int?, private val ownTitle: String?, val nfo: Nfo?, val still: Beside?) {
    val title: String? get() = nfo?.title ?: ownTitle
}

/**
 * A film, a series, or a video no name places. Its [id] is what the viewer's place in it is kept under, so it is made of
 * its [name] and never of where its files are or what an `.nfo` calls it, but for a video no name places, which has only
 * its place. [added] is when its newest file was.
 */
class Title(
    val id: String,
    val kind: Kind,
    val name: String,
    private val namedYear: Int?,
    val options: List<Option>,
    val added: Long,
    /** The folders at the top of the folder served that its files are in. */
    val topFolders: Set<String>,
    /** The libraries named that its files are in. */
    val libraries: Set<NamedLibrary>,
    private val beside: TitleSidecars?,
) {
    val nfo: Nfo? get() = beside?.nfo
    val title: String get() = nfo?.title ?: name
    val year: Int? get() = nfo?.year ?: namedYear
    val ids: ExternalIds get() = beside?.ids ?: ExternalIds()
    val genres: List<String> get() = nfo?.genres.orEmpty()
    val people: List<String> get() = nfo?.run { actors.map { it.name } + directors }.orEmpty()
    val poster: Beside? get() = beside?.poster as Beside?
    val backdrop: Beside? get() = beside?.backdrop as Beside?

    /** What a search looks in: its names, or for a video no name places its folders' too. */
    val searchedText: String
        get() = if (kind == Kind.OTHER) options.single().video.path.toString() else listOfNotNull(name, nfo?.title, nfo?.originalTitle, year).joinToString(" ")

    companion object {
        fun of(id: String, film: Film, videos: (ScannedFile) -> Video, beside: LibrarySidecars, served: Served): Title {
            val files = film.files.map(videos)
            return title(id, Kind.FILM, film.title, film.year, files, files.map { Option(it.label, it) }, beside.of(film), served)
        }

        fun of(id: String, series: Series, videos: (ScannedFile) -> Video, beside: LibrarySidecars, served: Served): Title {
            val files = series.seasons.flatMap { season -> season.episodes.flatMap { it.files } }.map(videos)
            val options = series.seasons.flatMap { season ->
                season.episodes.map { episode ->
                    val file = episode.files.best()
                    val about = Episode(season.number, episode.numbers.firstOrNull(), episode.ownTitle(series.title), beside.nfoOf(file), beside.stillOf(file) as Beside?)
                    Option(episode.label(season.number), videos(file), about)
                }
            }
            return title(id, Kind.SERIES, series.title, series.year, files, options, beside.of(series), served)
        }

        fun of(video: Video, served: Served): Title = title("file.${video.place}", Kind.OTHER, video.label, null, listOf(video), listOf(Option(video.label, video)), null, served)

        private fun title(id: String, kind: Kind, name: String, year: Int?, files: List<Video>, options: List<Option>, beside: TitleSidecars?, served: Served) =
            Title(idOf("title\n$id"), kind, name, year, options, files.maxOf { it.modified }, files.mapNotNullTo(LinkedHashSet(1)) { it.topFolder }, if (served.isWhole) emptySet() else files.flatMapTo(LinkedHashSet(1)) { served.librariesOf(it.path) }, beside)
    }
}
