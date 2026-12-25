package app.yonto.content.library

/** A folder a library was read from: the folders in it, and the artwork and `.nfo` files beside its videos. A disc's are the pictures it carries of itself. */
interface LibraryFolder {
    val id: String?
    val name: String
    val folders: List<LibraryFolder>
    val sidecars: List<Sidecar>

    /**
     * Whether every video right in it is one of [ids], so a file named for the folder is that title's. A trailer kept
     * beside the film ([comesWithAFilm]) makes the folder no less the film's.
     */
    fun holdsOnly(ids: Set<String>): Boolean
}
