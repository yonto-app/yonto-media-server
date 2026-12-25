package app.yonto.media

import app.yonto.content.files.DiscLayout
import app.yonto.content.files.FileEntry
import app.yonto.content.library.isDiscPicture
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path

/** A Blu-ray kept as its folders, whose film can be sent where it is one clip: an address can name no more than one file. */
object Discs {
    // More than a disc can have. Most are a few kilobytes, and one of many clips and tracks a hundred or two.
    private const val MAX_PLAYLISTS = 2_000
    private const val MAX_PLAYLIST_BYTES = 1L shl 20
    private const val MAX_ITEMS = 10_000

    /** Whether the folder called [name] and holding [entries] is a disc. */
    fun isDisc(name: String, entries: List<Path>): Boolean =
        name.equals("BDMV", ignoreCase = true) &&
            DiscLayout.of(name, entries.map { entry -> entry.fileName.toString().let { FileEntry(it, it, isFolder = Files.isDirectory(entry)) } }) != null

    /**
     * The clip that is the film of the disc in [bdmv]: the one its longest playlist plays, or where no playlist can be
     * read the largest. Null where that playlist plays several. Nothing outside what is [served] is read.
     */
    fun filmOf(bdmv: Path, served: Served): Path? {
        val clips = files(bdmv, "STREAM", "m2ts", served).associateBy { it.fileName.toString().substringBeforeLast('.').uppercase() }
        val sizes = clips.mapValues { Files.size(it.value) }
        val main = files(bdmv, "PLAYLIST", "mpls", served).take(MAX_PLAYLISTS).mapNotNull { playlistOf(it, sizes) }.maxWithOrNull(compareBy(Playlist::length, Playlist::bytes))
            ?: return clips.values.maxByOrNull { sizes.getValue(it.fileName.toString().substringBeforeLast('.').uppercase()) }
        return main.onlyClip?.let(clips::get)
    }

    /** The pictures the disc in [bdmv] carries of itself. */
    fun picturesOf(bdmv: Path, served: Served): List<Path> =
        DiscLayout.BLU_RAY.picturesPath.fold(bdmv as Path?) { folder, name -> folder?.let { folderIn(it, name, served) } }
            ?.let { folder -> filesIn(folder, served) { isDiscPicture(it) } }.orEmpty()

    private fun files(bdmv: Path, folder: String, extension: String, served: Served): List<Path> =
        folderIn(bdmv, folder, served)?.let { inside -> filesIn(inside, served) { it.extension() == extension } }.orEmpty()

    private fun folderIn(folder: Path, name: String, served: Served): Path? =
        folder.entries().firstOrNull { it.fileName.toString().equals(name, ignoreCase = true) }?.takeIf { served.inside(it) != null && Files.isDirectory(it) }

    private fun filesIn(folder: Path, served: Served, isWanted: (name: String) -> Boolean): List<Path> =
        folder.entries().sorted().filter { isWanted(it.fileName.toString()) && served.inside(it)?.let(Files::isRegularFile) == true }

    /** What is kept of a playlist: how long it plays, the bytes it reads, and its clip where it plays no other. */
    private class Playlist(val length: Long, val bytes: Long, val onlyClip: String?)

    private data class Item(val clip: String, val from: Long, val to: Long)

    /** The playlist [file] of a disc with clips of these [sizes], as the Blu-ray layout has it; null for one that isn't whole, plays a clip that isn't there or is a menu's. */
    private fun playlistOf(file: Path, sizes: Map<String, Long>): Playlist? {
        val items = try {
            if (Files.size(file) > MAX_PLAYLIST_BYTES) null else itemsIn(ByteBuffer.wrap(Files.readAllBytes(file)), sizes.keys)
        } catch (_: IOException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
        if (items.isNullOrEmpty()) return null
        // One that plays a stretch over and over is a menu's background.
        if (items.groupingBy { it }.eachCount().values.max() > 2) return null
        return Playlist(items.sumOf { maxOf(0, it.to - it.from) }, items.sumOf { sizes.getValue(it.clip) }, items.map { it.clip }.distinct().singleOrNull())
    }

    /** Null as soon as it plays something not among [clips]. */
    private fun itemsIn(bytes: ByteBuffer, clips: Set<String>): List<Item>? {
        fun text(at: Int, length: Int) = String(ByteArray(length) { bytes.get(at + it) }, Charsets.US_ASCII)
        fun u16(at: Int) = bytes.getShort(at).toInt() and 0xFFFF
        fun u32(at: Int) = bytes.getInt(at).toLong() and 0xFFFFFFFFL
        if (text(0, 4) != "MPLS") return null
        val list = bytes.getInt(8)
        val count = u16(list + 6)
        if (count > MAX_ITEMS) return null
        var at = list + 10
        return List(count) {
            val item = at + 2
            at = item + u16(at)
            Item(text(item, 5).uppercase().also { if (it !in clips) return null }, u32(item + 12), u32(item + 16))
        }
    }
}
