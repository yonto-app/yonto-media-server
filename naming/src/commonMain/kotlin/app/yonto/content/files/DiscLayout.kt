package app.yonto.content.files

import app.yonto.content.library.XmlEvents
import app.yonto.content.library.xmlEvents
import kotlinx.serialization.Serializable

/**
 * A folder that is one title: a disc kept as its folders, recognised from its listing. A library lists it as one video of
 * the folder that holds it and walks nothing inside but its [picturesPath].
 */
@Serializable
enum class DiscLayout {
    /**
     * `BDMV`, with its `index.bdmv`, or its `PLAYLIST` and `STREAM` where a copy left the index out. A camcorder's AVCHD folder
     * is laid out alike but its index is `INDEX.BDM`, and its home videos are each their own.
     */
    BLU_RAY {
        override fun recognises(folderName: String, entries: List<FileEntry>): Boolean {
            if (!folderName.equals("BDMV", ignoreCase = true)) return false
            val files = entries.filter { !it.isFolder }.map { it.name.lowercase() }
            if ("index.bdmv" in files) return true
            return files.none { extensionOf(it) == "bdm" } && entries.folderNamed(PLAYLIST) != null && entries.folderNamed(STREAM) != null
        }

        override val picturesPath = listOf("META", "DL")

        override fun titleFile(pictures: List<FileEntry>): FileEntry? =
            pictures.filter { BLURAY_TITLE_FILE.matches(it.name) }.minByOrNull { if (it.name.equals("bdmt_eng.xml", ignoreCase = true)) 0 else 1 }

        override fun titleOf(bytes: ByteArray): String? = blurayTitleOf(bytes)
    };

    abstract fun recognises(folderName: String, entries: List<FileEntry>): Boolean

    /** The folders, from the disc's own, that hold the pictures it carries of itself. */
    abstract val picturesPath: List<String>

    /** Of the files beside its pictures, the one that gives the disc's name, for a disc at a source's root, which no folder names. */
    abstract fun titleFile(pictures: List<FileEntry>): FileEntry?

    abstract fun titleOf(bytes: ByteArray): String?

    companion object {
        /** The layout of the folder [folderName] holding [listing], or null for a folder that is not one title. */
        fun of(folderName: String, listing: List<FileEntry>): DiscLayout? = entries.firstOrNull { it.recognises(folderName, listing) }
    }
}

/** The disc's name in its `bdmt_<language>.xml`, its first `di:name`. */
private fun blurayTitleOf(bytes: ByteArray): String? {
    var inName = false
    var title: String? = null
    xmlEvents(bytes.decodeToString(), object : XmlEvents {
        override fun open(name: String, attributes: Map<String, String>, selfClosing: Boolean): Boolean {
            inName = name == "name" && title == null && !selfClosing
            return title == null
        }

        override fun text(value: String) {
            if (inName) title = value.trim().ifEmpty { null }
        }

        override fun close(name: String) {
            inName = false
        }
    })
    return title
}

private fun List<FileEntry>.folderNamed(name: String): FileEntry? = firstOrNull { it.isFolder && it.name.equals(name, ignoreCase = true) }

private const val PLAYLIST = "PLAYLIST"
private const val STREAM = "STREAM"
private val BLURAY_TITLE_FILE = Regex("bdmt_[a-z]{3}\\.xml", RegexOption.IGNORE_CASE)
