package app.yonto.media

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.Properties

/** The libraries of an Emby server, and where Emby says each folder that [EmbyPaths] moved is. */
class EmbyLibraries(val libraries: List<NamedLibrary>, val movedFrom: Map<Path, String>)

/** Why Emby's libraries can't be told, in words for the log. Nothing of what was read is in it. */
class NoEmbyLibraries(message: String) : Exception(message, null, false, false)

/**
 * The libraries of the Emby server whose data folder is [folder], which it keeps in `library.db` since 4.8. Emby documents
 * nothing of that database, so anything unexpected is a [NoEmbyLibraries].
 *
 * Passwords and keys are in other files there. Only the database, its `-wal` and its `-shm` are opened, and never to write.
 */
class Emby(private val folder: Path, private val paths: EmbyPaths, private val temporary: Path = Path.of(System.getProperty("java.io.tmpdir"))) {
    private val database = folder.resolve("library.db")
    private val log = folder.resolve("library.db-wal")
    private var read: Pair<List<Stamp>, EmbyLibraries>? = null

    init {
        // A copy left by a run that ended while it was made.
        try {
            Files.newDirectoryStream(temporary, "$COPY*").use { it.forEach(::delete) }
        } catch (_: IOException) {
            // There is nowhere to copy to, which is said once a copy is needed.
        }
    }

    /** @throws NoEmbyLibraries when they can't be read now. */
    fun libraries(): EmbyLibraries {
        val stamps = listOfNotNull(stampOf(database) ?: throw NoEmbyLibraries("There is no library.db in ${shown(folder)}: mount the folder called data that is inside Emby's own"), stampOf(log))
        read?.takeIf { it.first == stamps }?.let { return it.second }
        val found = try {
            librariesOf(rows())
        } catch (_: RuntimeException) {
            throw NoEmbyLibraries(UNKNOWN)
        } catch (_: LinkageError) {
            throw NoEmbyLibraries("This server can't read Emby's library.db on this machine")
        }
        return found.also { read = stamps to it }
    }

    private data class Stamp(val size: Long, val modified: FileTime)

    private fun stampOf(file: Path): Stamp? = try {
        Files.readAttributes(file, BasicFileAttributes::class.java).takeIf { it.isRegularFile }?.let { Stamp(it.size(), it.lastModifiedTime()) }
    } catch (_: IOException) {
        null
    }

    private fun rows(): List<Row> = try {
        rowsLive()
    } catch (failure: SQLException) {
        if (failure.errorCode in NOT_AS_KNOWN) throw NoEmbyLibraries(UNKNOWN)
        // Emby 4.8 keeps it locked as long as it runs.
        rowsOfACopy()
    }

    private fun rowsLive(): List<Row> {
        // With no `-wal` Emby is stopped, and SQLite would want to make one in a folder it can't write to.
        val how = if (Files.exists(log)) "mode=ro&readonly_shm=1" else "mode=ro&immutable=1"
        return open(database, "?$how").use(::rowsIn)
    }

    private fun rowsOfACopy(): List<Row> {
        repeat(COPY_TRIES) { tried ->
            if (tried > 0) Thread.sleep(COPY_PAUSE_MILLIS)
            // A room of its own for each try, so that no log is ever read with another try's database.
            val room = try {
                Files.createTempDirectory(temporary, COPY, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
            } catch (_: IOException) {
                throw NoEmbyLibraries("Emby keeps its library.db to itself, and there is nowhere to copy it to: give this container a /tmp, with --tmpfs /tmp")
            }
            try {
                rowsIn(room)?.let { return it }
            } catch (failure: IOException) {
                throw NoEmbyLibraries("Emby's library.db couldn't be copied (${failure::class.simpleName}), which takes ${(sizeOf(database) + sizeOf(log)) / 1_000_000 + 1} MB in /tmp")
            } finally {
                delete(room)
            }
        }
        throw NoEmbyLibraries("Emby's library.db couldn't be read")
    }

    /** Deletes a copy, by the names of its files, since others may put what they like in a temporary folder. */
    private fun delete(room: Path) {
        if (!Files.isDirectory(room, LinkOption.NOFOLLOW_LINKS)) return
        try {
            FILES.forEach { Files.deleteIfExists(room.resolve(it)) }
            Files.deleteIfExists(room)
        } catch (_: IOException) {
            // Tried again at the next start.
        }
    }

    /** The rows of a copy made in [room], or null where Emby changed the database meanwhile. */
    private fun rowsIn(room: Path): List<Row>? {
        val copy = room.resolve("library.db")
        val before = startOfLog()
        copy(database, copy)
        if (Files.exists(log)) copy(log, room.resolve("library.db-wal"))
        // The log starts over once Emby has written all of it into the database, and only then may what was copied not fit together.
        if (!before.contentEquals(startOfLog())) return null
        return try {
            open(copy, "").use { connection -> if (isWhole(connection)) rowsIn(connection) else null }
        } catch (failure: SQLException) {
            if (failure.errorCode in NOT_AS_KNOWN) throw NoEmbyLibraries(UNKNOWN)
            null
        }
    }

    private fun copy(from: Path, to: Path) {
        Files.newInputStream(from).use { Files.copy(it, to) }
    }

    private fun startOfLog(): ByteArray = if (Files.exists(log)) Files.newInputStream(log).use { it.readNBytes(LOG_HEADER_BYTES) } else ByteArray(0)

    private fun sizeOf(file: Path): Long = stampOf(file)?.size ?: 0

    private fun open(file: Path, how: String): Connection {
        val settings = Properties().apply {
            setProperty("busy_timeout", "500")
            setProperty("limit_length", MAX_VALUE_BYTES.toString())
        }
        return DriverManager.getConnection("jdbc:sqlite:file:${file.toUri().rawPath}$how", settings)
    }

    private fun isWhole(connection: Connection): Boolean =
        connection.createStatement().use { it.executeQuery("PRAGMA quick_check(1)").use { answer -> answer.next() && answer.getString(1) == "ok" } }

    private class Row(val name: String?, val options: String)

    private fun rowsIn(connection: Connection): List<Row> = connection.createStatement().use { statement ->
        statement.executeQuery(LIBRARIES).use { rows ->
            generateSequence { if (rows.next()) Row(rows.getString(1), rows.getString(2)) else null }.toList()
        }
    }

    /** What is asked of a library's options, as Emby's plugin API names them. */
    @Serializable
    private class Options(
        @SerialName("ContentType") val type: String? = null,
        @SerialName("PathInfos") val folders: List<Folder>? = null,
        @SerialName("IgnoreFileExtensions") val ignoredExtensions: List<String>? = null,
        @SerialName("ExcludeFromSearch") val isLeftOutOfSearch: Boolean = false,
        @SerialName("DisabledLocalMetadataReaders") val readersOff: List<String>? = null,
    ) {
        @Serializable
        class Folder(@SerialName("Path") val path: String)
    }

    private fun librariesOf(rows: List<Row>): EmbyLibraries {
        val movedFrom = HashMap<Path, String>()
        val libraries = rows.mapNotNull { row ->
            val options = JSON.decodeFromString<Options>(row.options)
            val name = row.name?.trim()?.takeIf { it.isNotEmpty() }
            if (name == null || options.type?.lowercase() in NOT_VIDEOS) return@mapNotNull null
            val folders = options.folders.orEmpty().map { folder ->
                val moved = paths.moved(folder.path)
                Path.of(moved ?: folder.path).also { if (moved != null) movedFrom[it] = folder.path }
            }
            NamedLibrary(
                name,
                when (options.type?.lowercase()) {
                    "movies" -> LibraryType.FILMS
                    "tvshows" -> LibraryType.SERIES
                    else -> LibraryType.MIXED
                },
                folders.distinct(),
                options.ignoredExtensions.orEmpty().mapTo(HashSet()) { it.trim().removePrefix("*").removePrefix(".").lowercase() },
                readsNfo = options.readersOff.orEmpty().none { it.equals("Nfo", ignoreCase = true) },
                isSearched = !options.isLeftOutOfSearch,
            )
        }
        if (libraries.none { it.folders.isNotEmpty() }) throw NoEmbyLibraries("Emby's library.db has no library of videos in it")
        return EmbyLibraries(libraries, movedFrom)
    }

    private companion object {
        /** In the order Emby lists them. */
        const val LIBRARIES = """
            SELECT item.Name, options.Value FROM ItemExtradata options
            JOIN ItemExtradataTypes kind ON kind.ExtradataTypeId = options.ExtradataTypeId
            JOIN MediaItems item ON item.Id = options.ItemId
            WHERE kind.Name = 'LibraryOptions' AND options.Value IS NOT NULL
            ORDER BY item.SortName COLLATE NOCASE, item.Id LIMIT 500"""
        const val UNKNOWN = "Emby's library.db isn't laid out the way this server knows"

        /** SQLite's codes for a table or a column that isn't there, and for a file that is no database. */
        val NOT_AS_KNOWN = setOf(1, 26)
        const val MAX_VALUE_BYTES = 1 shl 20
        const val COPY = "yonto-media-server-emby"
        val FILES = listOf("library.db", "library.db-wal", "library.db-shm", "library.db-journal")
        const val COPY_TRIES = 4
        const val COPY_PAUSE_MILLIS = 500L

        /** The header of SQLite's write-ahead log, with the numbers it draws anew each time the log starts over. */
        const val LOG_HEADER_BYTES = 32
        val NOT_VIDEOS = setOf("music", "audiobooks", "books", "games", "boxsets", "playlists", "livetv")
        val JSON = Json { ignoreUnknownKeys = true }
    }
}

/** Where the folders Emby knows by one path are in this container, as `EMBY_PATHS` says it: `/mnt/share1=/media/films;D:\TV=/media/tv`. */
class EmbyPaths private constructor(private val moves: List<Pair<String, String>>) {
    /** Where [path] is here, or null for one no move is about. The longest that fits it is taken. */
    fun moved(path: String): String? {
        val plain = plain(path)
        val (from, to) = moves.filter { (from, _) -> plain.startsWith(from, ignoreCase = isWindows(path)) && (from.length == plain.length || plain[from.length] == '/') }
            .maxByOrNull { it.first.length } ?: return null
        return to + plain.drop(from.length)
    }

    companion object {
        val NONE = EmbyPaths(emptyList())

        /** @throws BadSettings */
        fun of(setting: String): EmbyPaths = EmbyPaths(
            setting.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { move ->
                val at = move.lastIndexOf("=/")
                if (at < 1) throw BadSettings("EMBY_PATHS has $move: make it Emby's path, = and the path here, such as /mnt/share1=/media/films, with ; between two.")
                plain(move.take(at)) to move.drop(at + 1).trimEnd('/')
            },
        )

        private fun isWindows(path: String) = path.startsWith("\\\\") || path.getOrNull(1) == ':'

        private fun plain(path: String) = path.trim().let { if (isWindows(it)) it.replace('\\', '/') else it }.trimEnd('/')
    }
}
