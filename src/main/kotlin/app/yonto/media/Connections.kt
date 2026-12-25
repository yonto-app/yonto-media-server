package app.yonto.media

import java.io.Closeable
import java.io.OutputStream
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The requests being answered, a thread each, at most [most] at once and [mostBytes] of answers held for them together.
 * A new one is never refused, since a television opens several as it seeks: past that, the address with the most gives up
 * the one that has gone longest without being read. A film paused for an hour goes on for as long as there is room.
 */
class Connections(private val most: Int = 100, private val mostBytes: Long = Runtime.getRuntime().maxMemory() / 4) : Executor, Closeable {
    /** One being answered. Its [address] is null until its request has been read. */
    private class Held(val thread: Thread) {
        var address: String? = null
        var bytes = 0L

        @Volatile
        var readAt = System.nanoTime()
        private var hasEnded = false

        /** Closes the connection it waits on, whichever way it waits, unless its thread has gone on to another request. */
        @Synchronized
        fun drop() {
            if (!hasEnded) thread.interrupt()
        }

        @Synchronized
        fun end() {
            hasEnded = true
            Thread.interrupted()
        }
    }

    private val held = LinkedHashSet<Held>()
    private val current = ThreadLocal<Held>()

    /** Platform threads, not virtual ones: waiting for a disk to spin up holds the thread a virtual one runs on. */
    private val threads: ExecutorService = Executors.newCachedThreadPool { Thread(it, REQUEST_THREAD) }

    override fun execute(request: Runnable) = threads.execute {
        val mine = Held(Thread.currentThread())
        current.set(mine)
        changing(mine) { held += mine }
        try {
            request.run()
        } finally {
            synchronized(held) { held -= mine }
            current.remove()
            mine.end()
        }
    }

    /** Says who asks the request this thread answers. */
    fun isFrom(address: String) = current.get()?.let { mine -> synchronized(held) { mine.address = address } }

    /** Sends [bytes], which take up memory until their reader has them. */
    fun send(bytes: ByteArray, to: OutputStream) {
        current.get()?.let { mine -> changing(mine) { mine.bytes = bytes.size.toLong() } }
        for (from in bytes.indices step PIECE_BYTES) sendPiece(bytes, from, minOf(PIECE_BYTES, bytes.size - from), to)
    }

    fun sendPiece(bytes: ByteArray, from: Int, length: Int, to: OutputStream) {
        to.write(bytes, from, length)
        current.get()?.readAt = System.nanoTime()
    }

    private fun changing(mine: Held, change: () -> Unit) = synchronized(held) {
        change()
        while (held.size > most) if (!dropOneOf(held - mine)) break
        while (held.sumOf { it.bytes } > mostBytes) if (!dropOneOf(held.filter { it !== mine && it.bytes > 0 })) break
    }

    private fun dropOneOf(others: Collection<Held>): Boolean {
        // Between addresses with as many, the one with the longest unread.
        val dropped = others.groupBy { it.address }.values.map { its -> its.size to its.minBy { it.readAt } }
            .maxWithOrNull(compareBy({ (size, _) -> size }, { (_, longest) -> -longest.readAt }))?.second ?: return false
        held -= dropped
        // On another thread, since it waits for a read of a disk that doesn't answer, and nobody else should.
        threads.execute(dropped::drop)
        return true
    }

    override fun close() {
        threads.shutdownNow()
    }

    companion object {
        const val REQUEST_THREAD = "request"

        /** Small, since the JDK's server keeps three times as much for each player. */
        const val PIECE_BYTES = 32 * 1024
    }
}
