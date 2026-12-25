package app.yonto.content.library

import app.yonto.content.files.extensionOf

/** An artwork or `.nfo` file beside the videos; [nfo] is what an `.nfo` said once it was read. */
interface Sidecar {
    val id: String
    val name: String
    val sizeBytes: Long?
    val modifiedMs: Long?
    val nfo: Nfo?
}

internal val IMAGE_EXTENSIONS = listOf("jpg", "jpeg", "png", "webp")
private val FOLDER_POSTERS = listOf("poster", "folder", "cover", "covers", "default", "movie", "show")
private val FOLDER_BACKDROPS = listOf("fanart", "backdrop", "background", "art")
private val SEASON_POSTER = Regex("season(\\d{1,3}|-specials|-all)-poster")

private fun stemOf(name: String) = name.substringBeforeLast('.', name).lowercase()

fun isNfoName(name: String) = extensionOf(name) == "nfo"

/**
 * Whether a library keeps a file of this name: an image named the way Kodi, Jellyfin and Emby name artwork, one named
 * like a video beside it (`<video>` or `<video>-thumb`, of [videoStems] in lower case), or an `.nfo`.
 */
fun isSidecarName(name: String, videoStems: Set<String> = emptySet()): Boolean {
    if (isNfoName(name)) return true
    if (extensionOf(name) !in IMAGE_EXTENSIONS) return false
    val stem = stemOf(name)
    return stem in FOLDER_POSTERS || stem in FOLDER_BACKDROPS || stem in videoStems || stem.removeSuffix("-thumb") in videoStems ||
        stem.endsWith("-poster") || stem.endsWith("-fanart") || stem.endsWith("-backdrop")
}

/** A video's name as [isSidecarName] takes it. */
fun videoStemOf(name: String) = stemOf(name)

/** A folder's [files] by their names, whatever their case, since each of a folder's titles is matched against them all. */
internal class NamedSidecars(val files: List<Sidecar>) {
    private val byName = HashMap<String, Sidecar>().apply { files.forEach { file -> file.name.folded().let { if (it !in this) put(it, file) } } }

    fun nfoNamed(name: String): Sidecar? = byName[name.folded()]

    // A letter at a time, as an equals that ignores case compares, so a last sigma is one letter wherever it stands.
    private fun String.folded() = map { it.uppercaseChar().lowercaseChar() }.toCharArray().concatToString()

    /** The best named `<stem>.<image extension>` for one of [stems], the earlier stem and then the earlier extension winning. */
    fun pictureNamed(stems: List<String>): Sidecar? =
        stems.firstNotNullOfOrNull { stem -> IMAGE_EXTENSIONS.firstNotNullOfOrNull { extension -> byName["$stem.$extension".folded()] } }
}

/**
 * The poster for a video in a folder: its own `<video>-poster`, then, where the folder is the work's alone
 * ([folderIsTheWorks]), `poster`, `folder`, `cover`, `covers` (a disc copy's), `default`, `movie` or `show`, then `<video>.jpg`, which is as often a screenshot as a poster.
 * A `poster.jpg` in a folder of many films is none of them's.
 */
internal fun NamedSidecars.posterFor(videoStem: String?, folderIsTheWorks: Boolean): Sidecar? =
    pictureNamed(listOfNotNull(videoStem?.let { "$it-poster" }) + (if (folderIsTheWorks) FOLDER_POSTERS else emptyList()) + listOfNotNull(videoStem))

/** A video's `-thumb` is a wide picture, so it comes after every backdrop named as one. */
internal fun NamedSidecars.backdropFor(videoStem: String?, folderIsTheWorks: Boolean): Sidecar? =
    pictureNamed(
        listOfNotNull(videoStem?.let { "$it-fanart" }, videoStem?.let { "$it-backdrop" }) +
            (if (folderIsTheWorks) FOLDER_BACKDROPS else emptyList()) + listOfNotNull(videoStem?.let { "$it-thumb" }),
    )

/** An episode's own picture: `<video>-thumb`, as Kodi and TinyMediaManager write it, or else `<video>.jpg`. */
internal fun NamedSidecars.stillFor(videoStem: String): Sidecar? = pictureNamed(listOf("$videoStem-thumb", videoStem))

/** A show folder's `season01-poster`, the lowest season first, for a show that has no poster of its own. */
internal fun NamedSidecars.seasonPoster(): Sidecar? =
    seasonPosterTags().sortedWith(compareBy({ seasonOrder(it.second) }, { IMAGE_EXTENSIONS.indexOf(extensionOf(it.first.name)) }))
        .firstOrNull()?.first

/** A show folder's `season01-poster` by its season, `season-specials-poster` as season 0; `season-all-poster` is no one season's. */
internal fun NamedSidecars.seasonPosters(): Map<Int, Sidecar> =
    seasonPosterTags().mapNotNull { (sidecar, tag) ->
        when (tag) {
            "-specials" -> 0
            "-all" -> null
            else -> tag.toInt()
        }?.let { it to sidecar }
    }
        .sortedBy { (_, sidecar) -> IMAGE_EXTENSIONS.indexOf(extensionOf(sidecar.name)) }
        .distinctBy { it.first }
        .toMap()

private fun NamedSidecars.seasonPosterTags(): List<Pair<Sidecar, String>> =
    files.mapNotNull { sidecar -> SEASON_POSTER.matchEntire(stemOf(sidecar.name))?.takeIf { extensionOf(sidecar.name) in IMAGE_EXTENSIONS }?.let { sidecar to it.groupValues[1] } }

private fun seasonOrder(tag: String): Int = when (tag) {
    "-specials" -> Int.MAX_VALUE - 1
    "-all" -> Int.MAX_VALUE
    else -> tag.toInt().let { if (it == 0) Int.MAX_VALUE - 1 else it }
}
