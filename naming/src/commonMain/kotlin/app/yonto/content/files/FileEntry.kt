package app.yonto.content.files

/**
 * A folder or a file in a listing.
 *
 * [id] is the place's own handle, which nothing but the place reads, since not every place has a path made of names.
 * [isKnownVideo] is a place's own word that the file is a video, which stands whatever its name
 * says; a place that says nothing, or says otherwise, leaves the name to decide ([isVideo]).
 */
data class FileEntry(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val sizeBytes: Long? = null,
    val modifiedMs: Long? = null,
    val isKnownVideo: Boolean = false,
)

/** The extensions a library takes for videos. */
val VIDEO_EXTENSIONS = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "ts", "m2ts", "mpg", "mpeg", "webm", "m4v", "rmvb", "3gp", "iso",
)

fun FileEntry.isVideo(): Boolean = !isFolder && (isKnownVideo || isVideoName(name))

fun isVideoName(name: String): Boolean = extensionOf(name) in VIDEO_EXTENSIONS

fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()
