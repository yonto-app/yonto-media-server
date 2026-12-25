package app.yonto.media

import app.yonto.content.library.Ignored
import app.yonto.content.library.isNfoName
import app.yonto.content.library.isSidecarName
import app.yonto.content.library.videoStemOf
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryIteratorException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** The extensions the app plays, as its own files library takes them, and the type each is sent as. */
val VIDEO_TYPES = mapOf(
    "mp4" to "video/mp4",
    "m4v" to "video/mp4",
    "mkv" to "video/x-matroska",
    "webm" to "video/webm",
    "mov" to "video/quicktime",
    "avi" to "video/x-msvideo",
    "ts" to "video/mp2t",
    "m2ts" to "video/mp2t",
    "wmv" to "video/x-ms-wmv",
    "flv" to "video/x-flv",
    "mpg" to "video/mpeg",
    "mpeg" to "video/mpeg",
    "3gp" to "video/3gpp",
    "rmvb" to "application/vnd.rn-realmedia-vbr",
    "iso" to "application/x-iso9660-image",
)

private val PICTURE_TYPES = mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp")

private val SUBTITLE_TYPES = mapOf("srt" to "application/x-subrip", "vtt" to "text/vtt", "ass" to "text/x-ssa", "ssa" to "text/x-ssa")

/** Every type of file there is an address for. */
val MEDIA_TYPES = VIDEO_TYPES + PICTURE_TYPES + SUBTITLE_TYPES

/** What a NAS or Windows keeps beside the videos: thumbnails, snapshots, what was deleted, and the disk's own folders. */
private val NOT_THE_VIEWERS = setOf(
    "@eadir", "#recycle", "#snapshot", "@recycle", "@recently-snapshot", "\$recycle.bin", "system volume information", "lost+found",
)

/**
 * What is [served], [root], as it was found, each folder in it that couldn't be read, with why, the first of them on the
 * disk that this server isn't allowed to ([refused]), and the [discs] whose film isn't one clip.
 */
class Scan(val served: Served, val root: Folder, val videos: Int, val unreadable: List<String>, val refused: Path?, val discs: List<String>)

/** Told as a scan goes on of how many [videos] it has found, and what they are, for as long as it is asked. */
fun interface Progress {
    fun at(videos: Int, soFar: () -> Scan)
}

/**
 * Lists the videos under what is [served] at each scan, reading names alone. A link is followed only where it leads inside
 * that, and one to a folder only once for each library, so a link to a folder above itself ends.
 */
class Scanner(private val served: () -> Served) {
    /**
     * The videos there now, what in [known] hasn't changed as the same objects.
     * @throws IOException when one folder is served and can't be listed.
     */
    fun scan(known: Library?, progress: Progress): Scan = Walk(served(), known, progress).run()

    private class Walk(private val served: Served, private val known: Library?, private val progress: Progress) {
        /** What is found so far right in a folder being listed. */
        private class Listing(val names: List<String>) {
            val videos = mutableListOf<Video>()
            val beside = mutableListOf<Beside>()
            val subtitles = mutableListOf<Subtitle>()
            val folders = mutableListOf<Folder>()

            fun sidecars(): List<Beside> = videos.mapTo(HashSet()) { videoStemOf(it.name) }.let { stems -> beside.filter { isSidecarName(it.name, stems) } }
        }

        /** The folders being listed, each in the one before it. */
        private val listings = ArrayDeque<Listing>()

        private fun <T> listing(names: List<String>, fill: (Listing) -> T): T {
            val listing = Listing(names).also(listings::addLast)
            return try {
                fill(listing)
            } finally {
                listings.removeLast()
            }
        }

        private var videos = 0
        private var newFiles = 0
        private val linkedFolders = mutableSetOf<Pair<Path, List<NamedLibrary>>>()
        private val unreadable = mutableListOf<String>()
        private var refused: Path? = null
        private val discs = mutableListOf<String>()

        fun run(): Scan = scanOf(
            if (served.isWhole) {
                served.folders.entries.single().let { (place, folder) -> list(folder, place, emptyList(), known?.root, emptyList()) }
            } else {
                listing(emptyList(), ::listAll)
            },
        )

        private fun scanOf(root: Folder) = Scan(served, root, videos, unreadable, refused, discs)

        private fun soFar(): Scan = scanOf(
            listings.foldRight(null as Folder?) { listing, inside ->
                Folder(listing.names, listing.videos.toList(), listing.folders + listOfNotNull(inside), listing.sidecars(), listing.subtitles.toList())
            }!!,
        )

        /** Each folder of the libraries, one that can't be read now as it was. */
        private fun listAll(all: Listing): Folder {
            served.folders.forEach { (place, folder) ->
                val name = place.toString()
                val before = known?.root?.folder(name)
                val counted = videos
                try {
                    all.folders += list(folder, place, listOf(name), before, emptyList())
                } catch (failure: IOException) {
                    skipped(place, failure)
                    videos = counted
                    before?.let { all.folders += kept(it, emptyList()) }
                }
            }
            val now = Folder(emptyList(), emptyList(), all.folders, emptyList())
            return known?.root?.takeIf(now::isSameAs) ?: now
        }

        /** [folder], which can't be read now, as it was, less what is [ignored] since. */
        private fun kept(folder: Folder, ignored: List<Ignored>): Folder {
            fun isKept(name: String, isFolder: Boolean) = ignored.none { it.keepsOut(folder.names + name, isFolder) }
            val left = Folder(
                folder.names,
                folder.videos.filter { isKept(it.entryIn(folder), it.isDisc) }.onEach { videos++ },
                folder.folders.filter { isKept(it.name, isFolder = true) }.map { kept(it, ignored) },
                folder.sidecars,
                folder.subtitles,
                folder.id,
            )
            return if (left.isSameAs(folder)) folder else left
        }

        /** The name of what holds this file, or is it, right in [folder]. */
        private fun MediaFile.entryIn(folder: Folder): String = path.getName(folder.names.size).toString()

        private fun skipped(place: Path, failure: IOException) {
            if (failure is AccessDeniedException && refused == null) refused = Path.of(failure.file)
            unreadable += shown(place) + if (failure is AccessDeniedException) " (not allowed)" else " (${(failure as? FileSystemException)?.reason ?: failure::class.simpleName})"
        }

        /** What is in [folder], which is [here] among what is served. */
        private fun list(folder: Path, here: Path, names: List<String>, before: Folder?, above: List<Ignored>): Folder {
            // In one order, since a disk may list them in another each time.
            val entries = folder.entries().sorted()
            if (hidesFolder(entries)) return Folder(names, emptyList(), emptyList(), emptyList()).let { hidden -> before?.takeIf(hidden::isSameAs) ?: hidden }
            val ignored = above + listOfNotNull(ignoredBy(entries, names.size, served))
            return listing(names) { fill(it, folder, entries, here, before, ignored) }
        }

        /** [folder], which is [here] among what is served, as [listing] is once each of its [entries] has been looked at. */
        private fun fill(listing: Listing, folder: Path, entries: List<Path>, here: Path, before: Folder?, ignored: List<Ignored>): Folder {
            val libraries = served.librariesOf(here)
            val readsNfo = libraries.isEmpty() || libraries.any { it.readsNfo }
            val names = listing.names
            val found = listing.videos
            val beside = listing.beside
            val subtitles = listing.subtitles
            val folders = listing.folders
            val foldersBefore = before?.folders.orEmpty().associateBy { it.name }
            var looked = 0
            val refused = mutableListOf<Path>()

            val filesBefore by lazy { before?.run { videos + sidecars + subtitles }.orEmpty().groupBy { it.entryIn(before!!) } }

            fun keep(name: String) {
                filesBefore[name].orEmpty().forEach { file ->
                    when (file) {
                        is Video -> found += file.also { videos++ }
                        is Beside -> beside += file
                        is Subtitle -> subtitles += file
                    }
                }
                foldersBefore[name]?.let { folders += kept(it, ignored) }
            }
            entries.forEach { entry ->
                progress.at(videos, ::soFar)
                val name = entry.fileName.toString()
                if (name.startsWith('.') || name.lowercase() in NOT_THE_VIEWERS) return@forEach
                // One that can't be looked at now is the folder it was.
                val isFolder = ignored.isNotEmpty() && (Files.isDirectory(entry) || name in foldersBefore)
                if (ignored.any { it.keepsOut(names + name, isFolder) }) return@forEach
                val target = if (Files.isSymbolicLink(entry)) served.inside(entry) ?: return@forEach else null
                looked++
                val attributes = try {
                    Files.readAttributes(entry, BasicFileAttributes::class.java)
                } catch (_: NoSuchFileException) {
                    return@forEach
                } catch (failure: IOException) {
                    if (failure is AccessDeniedException) refused.add(entry) else skipped(here.resolve(entry.fileName), failure)
                    keep(name)
                    return@forEach
                }
                when {
                    attributes.isDirectory && served.keepsOut(attributes) -> Unit
                    attributes.isDirectory -> if (target == null || !entry.startsWith(target) && linkedFolders.add(target to libraries)) {
                        val counted = videos
                        try {
                            if (isDisc(entry, name)) {
                                filmOf(entry, here.resolve(entry.fileName))?.let { film ->
                                    val pictures = Folder(names + name, emptyList(), emptyList(), picturesOf(entry, here.resolve(entry.fileName)), id = film.place)
                                    found += film
                                    folders += foldersBefore[name]?.takeIf(pictures::isSameAs) ?: pictures
                                }
                            } else {
                                folders += list(entry, here.resolve(entry.fileName), names + name, foldersBefore[name], ignored)
                            }
                        } catch (failure: IOException) {
                            skipped(here.resolve(entry.fileName), failure)
                            videos = counted
                            keep(name)
                        }
                    }
                    !attributes.isRegularFile || libraries.isNotEmpty() && libraries.all { name.extension() in it.ignoredExtensions } -> Unit
                    name.extension() in VIDEO_TYPES -> found += known(Video(here, entry.fileName, attributes.size(), attributes.lastModifiedTime().toMillis()))
                    name.extension() in SUBTITLE_TYPES -> subtitles += known(Subtitle(here, entry.fileName, attributes.size(), attributes.lastModifiedTime().toMillis()))
                    name.extension() in PICTURE_TYPES || readsNfo && isNfoName(name) -> beside += Beside(here, entry.fileName, attributes.size(), attributes.lastModifiedTime().toMillis())
                }
            }
            // A share mounted inside another's folder isn't gone from its library because it dropped out for a minute.
            val there = entries.mapTo(HashSet()) { it.fileName.toString() }
            served.namesTowardsLibraries(here).filter { it !in there }.forEach { name ->
                unreadable += shown(here.resolve(name)) + " (not there now)"
                keep(name)
            }
            // A folder that can be listed and not entered refuses everything in it. One refused among others is a share mounted there.
            if (refused.isNotEmpty() && refused.size == looked) throw AccessDeniedException(folder.toString())
            refused.forEach { skipped(here.resolve(it.fileName), AccessDeniedException(it.toString())) }
            val now = Folder(names, found, folders, listing.sidecars().map(::known), subtitles)
            return before?.takeIf(now::isSameAs) ?: now
        }

        private fun isDisc(folder: Path, name: String): Boolean = name.equals("BDMV", ignoreCase = true) && folder.entries().let { Discs.isDisc(name, it) && !hidesFolder(it) }

        private fun filmOf(disc: Path, place: Path): Video? {
            val clip = Discs.filmOf(disc, served)
            if (clip == null) discs += shown(place)
            return clip?.let { known(Video(place.resolve(disc.relativize(it.parent)), it.fileName, Files.size(it), Files.getLastModifiedTime(it).toMillis(), isDisc = true)) }
        }

        /** The pictures the disc in [folder] carries of itself. */
        private fun picturesOf(folder: Path, place: Path): List<Beside> = try {
            Discs.picturesOf(folder, served).map { known(Beside(place.resolve(folder.relativize(it.parent)), it.fileName, Files.size(it), Files.getLastModifiedTime(it).toMillis())) }
        } catch (_: IOException) {
            emptyList()
        }

        private inline fun <reified T : MediaFile> known(file: T): T {
            if (file is Video) videos++
            (known?.unchanged(file) as? T)?.let { return it }
            // Only what is new takes memory, so a library that nearly fills it goes on being scanned.
            if (++newFiles % 2048 == 0 && Memory.isNearlyFull()) throw TooManyVideos()
            return file
        }
    }
}

/** More videos than fit in memory with room left to answer anybody. */
class TooManyVideos : RuntimeException()

/** What the heap holds, looked at only after a collection where it seems full, since most of that is usually garbage. */
object Memory {
    private const val NEARLY_FULL = 0.75

    fun isNearlyFull(): Boolean = isFullerThan(NEARLY_FULL)

    fun isFullerThan(part: Double): Boolean {
        if (used() < part) return false
        System.gc()
        return used() >= part
    }

    private fun used(): Double = with(Runtime.getRuntime()) { (totalMemory() - freeMemory()).toDouble() / maxMemory() }
}

/** What is right in this folder. */
fun Path.entries(): List<Path> = try {
    Files.newDirectoryStream(this).use { it.toList() }
} catch (e: DirectoryIteratorException) {
    throw e.cause!!
}

fun String.extension(): String = substringAfterLast('.', "").lowercase()
