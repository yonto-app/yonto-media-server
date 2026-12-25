package app.yonto.media

import app.yonto.content.library.MAX_NFO_BYTES
import app.yonto.content.library.Nfo
import app.yonto.content.library.NfoKind
import app.yonto.content.library.Sidecar
import app.yonto.content.library.parseNfo
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer

/**
 * A file in [folder], relative to the folder served, which can be sent.
 * What a request can work out again isn't kept, since a library is held whole and a big one has to fit a small container.
 */
sealed class MediaFile(private val folder: Path, file: Path, val size: Long, val modified: Long) {
    protected val fileName: String = file.toString()

    /** The file's own name where the text of it doesn't lead back to it, not being UTF-8. */
    private val rawFileName: Path? = file.takeIf { NOT_TEXT in fileName }

    val path: Path get() = folder.resolve(rawFileName ?: Path.of(fileName))

    val place: String = placeOf(folder.resolve(file))

    /** Where the file is, then its name and size, by which it is found again after it, or a folder it is in, was moved or renamed. */
    val fileId: String get() = place + nameKey() + size.toString(16)

    val extension: String get() = fileName.extension()

    /** Whether there is an address for it: an `.nfo` is only read. */
    val isSent: Boolean get() = extension in MEDIA_TYPES

    val mimeType: String get() = MEDIA_TYPES.getValue(extension)

    /** Whether this file has the name and the size of the one [fileId] was made for, wherever that was. */
    fun isCopyOf(fileId: String): Boolean =
        fileId.drop(PLACE_CHARS + NAME_CHARS).toLongOrNull(16) == size && fileId.drop(PLACE_CHARS).take(NAME_CHARS) == nameKey()

    open fun isUnchangedFrom(before: MediaFile): Boolean = path == before.path && size == before.size && modified == before.modified

    private fun nameKey(): String = idOf("name\n${told(path.fileName)}").take(NAME_CHARS)

    companion object {
        private const val PLACE_CHARS = 16
        private const val NAME_CHARS = 8

        fun placeOf(path: Path): String = idOf("file\n${told(path)}").take(PLACE_CHARS)

        fun placeOf(fileId: String): String = fileId.take(PLACE_CHARS)
    }
}

/** A video; [isDisc] where it is the film of a disc kept as its folders. Its id is not its title's, since a title can have several files. */
class Video(folder: Path, file: Path, size: Long, modified: Long, val isDisc: Boolean = false) : MediaFile(folder, file, size, modified) {
    /** The folder at the top of the folder served that it is somewhere in; null for one loose there. */
    val topFolder: String? get() = path.takeIf { it.nameCount > 1 }?.getName(0)?.toString()

    /** The name its title is read from: a disc's is the folder's that holds it. */
    val name: String get() = if (isDisc && path.nameCount > DISC_DEPTH) path.getName(path.nameCount - DISC_DEPTH - 1).toString() else fileName

    /** Told from a clip of a disc still being copied, which is a video of its own until the disc is known for one. */
    override fun isUnchangedFrom(before: MediaFile): Boolean = super.isUnchangedFrom(before) && before is Video && before.isDisc == isDisc

    // Composed, since a Mac writes an accent in a name as a character of its own.
    val label: String get() = Normalizer.normalize(if (isDisc) name else name.substringBeforeLast('.'), Normalizer.Form.NFC)

    private companion object {
        /** `BDMV/STREAM/00001.m2ts`. */
        const val DISC_DEPTH = 3
    }
}

/** A subtitle file beside the videos. */
class Subtitle(folder: Path, file: Path, size: Long, modified: Long) : MediaFile(folder, file, size, modified) {
    val name: String get() = fileName
}

/** A picture or an `.nfo` beside the videos. */
class Beside(folder: Path, file: Path, size: Long, modified: Long) : MediaFile(folder, file, size, modified), Sidecar {
    override val id: String get() = place
    override val name: String get() = fileName
    override val sizeBytes: Long get() = size
    override val modifiedMs: Long get() = modified

    @Volatile
    override var nfo: Nfo? = null
        private set

    @Volatile
    private var isRead = !fileName.lowercase().endsWith(".nfo")

    /** Reads what an `.nfo` in the folder served, [root], says; false where it was read before or can't be now. */
    fun read(root: Path): Boolean {
        if (isRead) return false
        nfo = try {
            if (size > MAX_NFO_BYTES) null else root.resolve(path).realPathInside(root)?.let { file -> parseNfo(Files.newInputStream(file).use { it.readNBytes(MAX_NFO_BYTES) }) }
        } catch (_: IOException) {
            return false
        }?.let { if (it.kind == NfoKind.Episode) it.ofAnEpisode() else it }
        isRead = true
        return true
    }

    /** What an episode's row shows, since a library has a hundred of them for each film. */
    private fun Nfo.ofAnEpisode() = Nfo(kind = kind, title = title, plot = plot, aired = aired, runtime = runtime)
}

/** What bytes that aren't UTF-8 read as. */
private const val NOT_TEXT = '\uFFFD'

/** [path] as an id is made from it: two names that aren't UTF-8 can read as the same text, so such a path is told by its bytes. */
private fun told(path: Path): String =
    path.toString().let { if (NOT_TEXT in it) Path.of("/").resolve(path).toUri().rawPath else it }
