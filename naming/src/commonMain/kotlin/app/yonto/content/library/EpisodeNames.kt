package app.yonto.content.library

/** An episode in several files plays the larger picture; the first of equals, which is the first by path. */
fun List<ScannedFile>.best(): ScannedFile = maxByOrNull { QualityTag.heightOf(it.entry.name, ambiguous = false) ?: 0 }!!

fun LibraryEpisode.label(season: Int?): String = episodeLabel(season, numbers, airDate) ?: title.orEmpty()

/** `S01E02`, `E02` where no season is known, or the day a daily show aired: short, since a cell of an episode grid holds it. */
private fun episodeLabel(season: Int?, numbers: List<Int>, airDate: AirDate?): String? = when {
    numbers.isNotEmpty() -> {
        val episodes = if (numbers.size == 1) "E${numbers.first().two()}" else "E${numbers.first().two()}-E${numbers.last().two()}"
        season?.let { "S${it.two()}" }.orEmpty() + episodes
    }
    airDate != null -> "${airDate.year}-${airDate.month.two()}-${airDate.day.two()}"
    else -> null
}

/**
 * The episode a video's [path] names, labelled as a library labels one, for a file played outside a library; null when
 * its name says no episode, or is one a library places nowhere (a camera's, an extra's). One
 * name alone is read, so a number only a run of files makes an episode's (`Frieren 01`) is none here.
 */
fun episodeLabelOf(path: String): String? {
    val folders = path.split('/').dropLast(1)
    val fileName = path.substringAfterLast('/')
    if (isMachineName(fileName) || isExtraFileName(fileName.substringBeforeLast('.')) || folders.any(::isExtraFolder)) return null
    val folderSeason = folders.mapNotNull { parseFolderName(it).season }.lastOrNull()
    val name = parseFileName(fileName, inSeasonFolder = folderSeason != null)
    return episodeLabel(name.season ?: folderSeason, name.episodes, name.airDate)
}

private fun Int.two() = toString().padStart(2, '0')

/** The title the file's name gives, unless it only says the show's name or the episode's number again. */
fun LibraryEpisode.ownTitle(show: String): String? =
    title?.takeUnless { it.equals(show, ignoreCase = true) || it.all(Char::isDigit) }
