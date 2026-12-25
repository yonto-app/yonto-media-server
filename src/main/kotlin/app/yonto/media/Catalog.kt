package app.yonto.media

import app.yonto.content.ExternalIds
import app.yonto.content.files.SiblingSubtitle
import app.yonto.content.library.Nfo
import app.yonto.content.library.QualityTag
import app.yonto.content.library.VideoRangeTag
import java.util.Locale

/** The answers to the contract's requests, out of one [library], each file at its [addressOf]; null is its 404. */
class Catalog(private val library: Library, private val addressOf: (MediaFile) -> String) {
    fun categories(): CategoriesAnswer = CategoriesAnswer(library.kinds.map { WireCategory(it.category, it.words) })

    fun filters(category: String): FiltersAnswer? {
        val kind = kindOf(category) ?: return null
        val sorts = Library.Sort.entries.filter { it != Library.Sort.YEAR || kind != Kind.OTHER }
        val sort = WireFilter(SORT, "Sort by", sorts.map { WireOption(it.id, it.words, it.meaning) }, init = Library.Sort.ADDED.id, meaning = "sort")
        // A folder served whole has one of these per film, which is no choice anybody can make.
        val folders = library.topFolders[kind]?.takeIf { it.size in 2..MAX_FOLDER_OPTIONS }
            ?.let { names -> WireFilter(FOLDER, "Folder", names.map { (id, name) -> WireOption(id, name) }) }
        val genres = library.genres[kind]?.takeIf { it.isNotEmpty() }
            ?.let { names -> WireFilter(GENRE, "Genre", names.map { (id, name) -> WireOption(id, name) }, meaning = "genre") }
        return FiltersAnswer(listOfNotNull(genres, folders, sort))
    }

    fun listing(route: Route.Listing): ListingAnswer? {
        val kind = kindOf(route.category) ?: return null
        if (route.page < 1) return null
        val sort = Library.Sort.entries.firstOrNull { it.id == route.filters[SORT] } ?: Library.Sort.ADDED
        val listed = library.listed(kind, sort, route.filters[FOLDER], route.filters[GENRE])
        val from = (route.page - 1L) * PAGE
        val page = if (from >= listed.size) emptyList() else listed.drop(from.toInt()).take(PAGE)
        return ListingAnswer(page.map(::summary), route.page, hasMore = from + PAGE < listed.size)
    }

    fun search(query: String): SearchAnswer = SearchAnswer(library.search(query).take(PAGE).map(::summary))

    fun detail(id: String): WireDetail? = library.title(id)?.let { title ->
        WireDetail(
            id = title.id,
            title = title.title,
            playbackOptions = title.options.map(::playback),
            type = title.kind.type,
            year = title.year?.toString(),
            ids = title.wireIds(),
            posterUrl = title.poster?.let(addressOf),
            backdropUrl = title.backdrop?.let(addressOf),
            rating = title.nfo?.mpaa,
            genres = title.genres,
            synopsis = title.nfo?.plot.orEmpty(),
            credits = title.nfo?.let(::creditsOf),
        )
    }

    private fun kindOf(category: String): Kind? = library.kinds.firstOrNull { it.category == category }

    private fun summary(title: Title) = WireTitle(
        id = title.id,
        title = title.title,
        type = title.kind.type,
        year = title.year?.toString(),
        ids = title.wireIds(),
        posterUrl = title.poster?.let(addressOf),
        backdropUrl = title.backdrop?.let(addressOf),
        rating = title.nfo?.mpaa,
    )

    private fun Title.wireIds() = ids.takeIf { it != ExternalIds() }

    private fun creditsOf(nfo: Nfo): WireCredits? {
        fun people(names: List<String>) = names.map { WirePerson(it) }
        return WireCredits(nfo.actors.map { WirePerson(it.name, it.role) }, people(nfo.directors), people(nfo.writers), nfo.studios)
            .takeIf { nfo.actors.isNotEmpty() || nfo.directors.isNotEmpty() || nfo.writers.isNotEmpty() || nfo.studios.isNotEmpty() }
    }

    private fun playback(option: Option): WirePlayback {
        val video = option.video
        val episode = option.episode
        return WirePlayback(
            label = option.label,
            stream = WireStream(addressOf(video), video.mimeType, subtitlesOf(video)),
            season = episode?.season,
            episode = episode?.number,
            about = episode?.let { WireAbout(it.title, it.nfo?.plot, it.still?.let(addressOf), it.nfo?.runtime, it.nfo?.aired) },
            video = pictureOf(video.name),
            preview = if (episode == null || episode.still != null) null else WirePreview(addressOf(video), video.mimeType, "${video.size}-${video.modified}"),
        )
    }

    private fun subtitlesOf(video: Video): List<WireSubtitle> = library.subtitlesOf(video).take(MAX_SUBTITLES).map { (file, told) ->
        WireSubtitle(addressOf(file), labelOf(told), told.mimeType, told.language, told.isForced, told.isDefault)
    }

    /** `English (SDH)`, `English (Commentary)`, or where no language is named what the name says. */
    private fun labelOf(subtitle: SiblingSubtitle): String {
        val language = subtitle.language ?: return subtitle.label ?: subtitle.entry.name
        val kinds = listOfNotNull("forced".takeIf { subtitle.isForced }, "SDH".takeIf { subtitle.isForHearingImpaired })
        val marks = if (subtitle.isForHearingImpaired) MARKS + "hi" else MARKS
        // The first word that is no mark is the language.
        val words = subtitle.label.orEmpty().split('.', '(', ')').map { it.trim() }.filter { it.isNotEmpty() && it.lowercase() !in marks }.drop(1)
        val more = (words + kinds).joinToString()
        return Locale.forLanguageTag(language).getDisplayName(Locale.ENGLISH) + if (more.isEmpty()) "" else " ($more)"
    }

    /** What a video's name says of its picture, which the app shows beside the title. */
    private fun pictureOf(name: String): WirePicture? {
        val height = QualityTag.heightOf(name, ambiguous = false)
        val range = VideoRangeTag.of(name)
        return if (height == null && range == null) null else WirePicture(height, range)
    }

    private companion object {
        const val SORT = "sort"
        const val FOLDER = "folder"
        const val GENRE = "genre"
        const val PAGE = 500

        /** As many as the apps read. */
        const val MAX_SUBTITLES = 32

        /** What a label says in words of its own. */
        val MARKS = setOf("forced", "foreign", "default", "sdh", "cc")
        const val MAX_FOLDER_OPTIONS = 50
    }
}
