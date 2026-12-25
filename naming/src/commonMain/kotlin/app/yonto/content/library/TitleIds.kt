package app.yonto.content.library

/** The library's films by the ids they go by. */
fun filmsById(library: FilesLibrary): Map<String, Film> = library.films.associateBy(idsOf(library.films, "film", Film::title, Film::year))

fun seriesById(library: FilesLibrary): Map<String, Series> = library.series.associateBy(idsOf(library.series, "series", Series::title, Series::year))

/** Every id this film goes by, alone under its title or beside another of it. */
fun Film.everyId(): Set<String> = everyId("film", title, year)

fun Series.everyId(): Set<String> = everyId("series", title, year)

private fun everyId(kind: String, title: String, year: Int?): Set<String> =
    idKey(title).let { key -> setOfNotNull("$kind.$key", year?.let { "$kind.$key.$it" }) }

/**
 * Each work's id: its title and, only where the library holds two works of that title, its year. A work that is
 * alone under its title keeps its id when a file with a year joins it, which is how `Dune.mkv` and `Dune.2021.mkv`
 * become one film.
 */
private fun <T : Any> idsOf(works: List<T>, kind: String, title: (T) -> String, year: (T) -> Int?): (T) -> String {
    val alone = works.groupBy { idKey(title(it)) }.mapValues { it.value.size == 1 }
    return { work ->
        val key = idKey(title(work))
        "$kind.$key" + year(work)?.takeUnless { alone.getValue(key) }?.let { ".$it" }.orEmpty()
    }
}

// A title of no letter or digit (`!!!`) has no key to tell it by, so it is told by its own text, less the signs an address gives a meaning.
private fun idKey(title: String) = titleKey(title).ifEmpty { "_" + title.replace(ADDRESS_SIGNS) { "%" + it.value.single().code.toString(16).uppercase() } }

private val ADDRESS_SIGNS = Regex("[%/#~]")
