package app.yonto.media

import app.yonto.content.library.HIDES_ITS_FOLDER
import app.yonto.content.library.HIDES_WHAT_IT_LISTS
import app.yonto.content.library.Ignored
import app.yonto.content.library.MAX_EMBYIGNORE_BYTES
import app.yonto.content.library.embyIgnoreLines
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path

/** Whether one of [entries] hides their folder whole. */
fun hidesFolder(entries: List<Path>): Boolean = entries.any { it.fileName.toString() == HIDES_ITS_FOLDER }

/**
 * What the `.embyignore` among [entries], those of the folder [depth] names from the folder served, keeps out.
 * @throws IOException when there are rules that can't be read, since what they hide would show.
 */
fun ignoredBy(entries: List<Path>, depth: Int, served: Served): Ignored? {
    val file = entries.firstOrNull { it.fileName.toString() == HIDES_WHAT_IT_LISTS } ?: return null
    val real = served.inside(file)?.takeIf(Files::isRegularFile) ?: throw FileSystemException(file.toString(), null, "no file in the folder served")
    val bytes = Files.newInputStream(real).use { it.readNBytes(MAX_EMBYIGNORE_BYTES + 1) }
    if (bytes.size > MAX_EMBYIGNORE_BYTES) throw FileSystemException(file.toString(), null, "too long to read")
    return embyIgnoreLines(bytes).takeIf { it.isNotEmpty() }?.let { Ignored(depth, it) }
}
