package app.yonto.content.library

import app.yonto.content.files.extensionOf

/** Whether a library keeps a file of a disc's pictures folder ([app.yonto.content.files.DiscLayout.picturesPath]): an image. */
fun isDiscPicture(name: String): Boolean = extensionOf(name) in IMAGE_EXTENSIONS

/** The picture a disc carries of itself that a title's card shows first: its largest, which is its sharpest. */
internal fun List<Sidecar>.discPoster(): Sidecar? = filter { isDiscPicture(it.name) }.maxByOrNull { it.sizeBytes ?: 0 }
