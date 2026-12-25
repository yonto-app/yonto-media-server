package app.yonto.media

import app.yonto.content.library.LibraryGrouping
import java.io.Closeable
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** What the last scan came to, and whether one is running. */
data class ScanStatus(val running: Boolean = false, val finishedAt: Long? = null, val videos: Int = 0, val unreadableFolders: Int = 0)

/**
 * The library as last scanned. It is scanned again only when somebody asks for it and the last scan is old, never by the
 * clock, so a NAS's disks can sleep.
 */
class Scans(
    private val scanner: Scanner,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = ::println,
) : Closeable {
    @Volatile
    var status = ScanStatus()
        private set

    @Volatile
    private var library: Library? = null
        set(value) {
            field = value
            hasSome.complete(Unit)
        }

    /** Done once there is a library to show. */
    private val hasSome = CompletableFuture<Unit>()

    /** Whether a scan has come to its end since the server started; until then the library holds only what it has found so far. */
    @Volatile
    var hasFinished = false
        private set
    private var running: Running? = null

    /** How much of what the last scan found [library] shows; null for none of it yet. */
    private var shows: Shown? = null

    /** The last library's names as they were read; null after one that wasn't finished, which leaves it part changed. */
    private var grouping: LibraryGrouping? = null
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "scan").apply { isDaemon = true } }

    /**
     * The library now, or as it last was where a new scan takes long, what the first has found so far included; null where
     * the folder can't be read. [fresh] is a viewer refreshing, who waits longer to be shown a file copied in a moment ago,
     * as does one who asks before anything is found: a television shows an empty source as empty until it is told to ask again.
     */
    fun library(fresh: Boolean): Library? {
        val scan = scanIfOlderThan(if (fresh || !hasFinished) FRESH_MILLIS else STALE_MILLIS)
        try {
            // Not a request's second, fresh look, which would double a wait the apps give 20 seconds.
            if (scan != null && !fresh && library == null) scan.waitForAny(hasSome, LONG_WAIT_SECONDS)
            scan?.waitUntil(if (fresh) LONG_WAIT_SECONDS else SHORT_WAIT_SECONDS)
        } catch (_: TimeoutException) {
            return library ?: Library.EMPTY
        }
        return library
    }

    /** The library as last scanned, however old, so a scan never holds up a film that is playing. */
    fun libraryAsItIs(): Library? = library ?: library(fresh = false)

    @Synchronized
    fun scanIfOlderThan(millis: Long): Running? {
        running?.let { return it }
        status.finishedAt?.let { if (clock() - it < millis) return null }
        status = status.copy(running = true)
        return Running(CompletableFuture.supplyAsync(::scan, worker)).also { running = it }
    }

    private fun scan() {
        val started = System.nanoTime()
        var status = this.status.copy(running = false)
        try {
            val telling = Telling(started)
            if (!hasFinished) log("Looking through the folder for videos")
            val found = scanner.scan(library, telling)
            if (!hasFinished) log("Sorting ${found.videos} videos into films and series")
            show(found, started, telling)
            hasFinished = true
            status = ScanStatus(videos = found.videos, unreadableFolders = found.unreadable.size)
            val seconds = "%.1f".format((System.nanoTime() - started) / 1e9)
            log("Found ${found.videos} videos in $seconds s")
            if (found.unreadable.isNotEmpty()) log("Couldn't read: ${named(found.unreadable)}")
            if (found.discs.isNotEmpty()) log("Left out, since the disc's film isn't one whole file: ${named(found.discs)}")
            found.refused?.let { log(howToRead(it)) }
            if (found.videos == 0 && found.unreadable.isEmpty()) log("Is the folder the right one? Yours goes in the container with -v /path/to/your/videos:/media:ro")
        } catch (e: Throwable) {
            // What the last scan found stands: a share that dropped out for a minute is not an empty library.
            log(
                when (e) {
                    is AccessDeniedException -> "This server isn't allowed to read ${e.file}. ${howToRead(Path.of(e.file))}"
                    is TooManyVideos, is OutOfMemoryError -> "There are more videos here than fit in this container's memory. Give it more."
                    else -> "Couldn't read the folder: $e"
                },
            )
        } finally {
            finished(status.copy(finishedAt = clock()))
        }
    }

    /** Makes what a scan [found] the library, by its names alone where a disk has thousands of small `.nfo` files to find, and then with what they say. */
    private fun show(found: Scan, started: Long, telling: Telling) {
        if (library?.let { it.root === found.root && it.served.isSameAs(found.served) } != true) shows = null
        var read = 0
        found.root.all().flatMap { it.sidecars }.forEach { file ->
            if (shows == null && System.nanoTime() - started > NAMES_ALONE_NANOS) {
                library = libraryOf(found)
                shows = Shown.NAMES
            }
            if (!file.read(found.served)) return@forEach
            telling.howFar { "Still reading the .nfo files beside ${found.videos} videos: $read so far" }
            if (++read % 256 == 0 && Memory.isNearlyFull()) throw TooManyVideos()
            if (shows == Shown.ALL) shows = Shown.NAMES
        }
        if (shows == Shown.ALL) return
        library = libraryOf(found)
        shows = Shown.ALL
    }

    /** Says in the log how far a long scan is, and shows what the first has found. */
    private inner class Telling(started: Long) : Progress {
        private var saysNext = started + SAY_NANOS
        private var showsNext = started + FIRST_SHOWN_NANOS

        override fun at(videos: Int, soFar: () -> Scan) {
            howFar { "Still looking: $videos videos so far" }
            val now = System.nanoTime()
            if (hasFinished || videos == 0 || now - showsNext < 0) return
            showsNext = now + SHOW_NANOS
            // It takes as much memory again as what is found, for as long as the next is made.
            if (Memory.isFullerThan(ROOM_TO_SHOW)) return
            library = libraryOf(soFar())
            val done = System.nanoTime()
            // A fifth of the time at most, however many there are.
            showsNext = done + maxOf(SHOW_NANOS, 4 * (done - now))
        }

        fun howFar(said: () -> String) {
            val now = System.nanoTime()
            if (now - saysNext < 0) return
            log(said())
            saysNext = now + SAY_NANOS
        }
    }

    private enum class Shown { NAMES, ALL }

    private fun libraryOf(found: Scan): Library {
        val grouping = this.grouping ?: LibraryGrouping()
        this.grouping = null
        return Library(found.root, found.served, grouping).also { this.grouping = grouping }
    }

    private fun named(folders: List<String>) = folders.take(NAMED).joinToString() + if (folders.size > NAMED) " and ${folders.size - NAMED} more" else ""

    @Synchronized
    private fun finished(status: ScanStatus) {
        this.status = status
        running = null
    }

    /** A scan going on, and since when, so that requests one after another share one wait rather than each making its own. */
    class Running(private val done: CompletableFuture<Unit>) {
        private val since = System.nanoTime()

        fun waitUntil(seconds: Long) {
            val left = TimeUnit.SECONDS.toNanos(seconds) - (System.nanoTime() - since)
            done.get(maxOf(0, left), TimeUnit.NANOSECONDS)
        }

        /** Until it ends or [some] is done, and [seconds] from now at most. */
        fun waitForAny(some: CompletableFuture<Unit>, seconds: Long) {
            CompletableFuture.anyOf(done, some).get(seconds, TimeUnit.SECONDS)
        }
    }

    override fun close() {
        worker.shutdownNow()
    }

    companion object {
        const val STALE_MILLIS = 5 * 60 * 1000L
        const val FRESH_MILLIS = 10 * 1000L

        /** How often a scan says how far it is, and the first shows what it has found. */
        private const val SAY_NANOS = 10_000_000_000L
        private const val FIRST_SHOWN_NANOS = 1_000_000_000L
        private const val SHOW_NANOS = 3_000_000_000L
        private const val ROOM_TO_SHOW = 0.4

        /** What lets this server read [path]: to be run as whoever owns it. */
        private fun howToRead(path: Path): String {
            val owner = try {
                "${Files.getAttribute(path, "unix:uid")}:${Files.getAttribute(path, "unix:gid")}".takeIf { !it.startsWith("0:") }
            } catch (_: Exception) {
                null
            }
            return if (owner == null) {
                "Let everybody read your videos, or run the server as a user who can, such as with --user 1026:100."
            } else {
                "Run the server as the user your videos belong to: add --user $owner to docker run, or user: \"$owner\" in Compose."
            }
        }

        /** How long a scan may take before the library is shown without what the `.nfo` files say. */
        private const val NAMES_ALONE_NANOS = 5_000_000_000L

        /** How many folders the log names. */
        private const val NAMED = 5

        /** Well inside the 20 seconds the apps wait for an answer to start. */
        const val LONG_WAIT_SECONDS = 10L
        const val SHORT_WAIT_SECONDS = 2L
    }
}
