package app.yonto.media

import com.sun.net.httpserver.HttpExchange
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.ClosedByInterruptException
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** Sends files as they are, whole or the part a player asks for, a piece at a time whatever their size. */
class FileSender(private val connections: Connections, private val log: (String) -> Unit) {
    /** Whether [media] is where it was scanned, and not another that has taken its place since. */
    fun isThere(media: MediaFile, served: Served): Boolean = try {
        fileOf(media, served)?.let(Files::size) == media.size
    } catch (_: IOException) {
        false
    }

    // Looked up at each request, since a link may lead somewhere else than when it was scanned.
    private fun fileOf(media: MediaFile, served: Served): Path? = served.fileAt(media.path)?.takeIf(Files::isRegularFile)

    fun send(exchange: HttpExchange, media: MediaFile, served: Served) {
        val file = fileOf(media, served)
        if (file == null) {
            log("Asked for ${shown(media.path)}, which is gone, can't be reached or is a link out of the folder")
            throw Refused(404, "not_found")
        }
        val channel = try {
            FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            throw Refused(404, "not_found")
        } catch (_: AccessDeniedException) {
            log("This server isn't allowed to read ${shown(media.path)}")
            throw Refused(403, "unreadable")
        } catch (failure: IOException) {
            log("Couldn't open ${shown(media.path)}: ${failure::class.simpleName}")
            throw Refused(503, "unreadable")
        }
        channel.use { send(exchange, media, it, tag = "\"${it.size()}-${Files.getLastModifiedTime(file).toMillis()}\"") }
    }

    private fun send(exchange: HttpExchange, media: MediaFile, channel: FileChannel, tag: String) {
        val size = channel.size()
        val headers = exchange.responseHeaders
        headers["Accept-Ranges"] = "bytes"
        headers["ETag"] = tag
        headers["Content-Type"] = media.mimeType
        // A file replaced since the player's last part is sent whole, so it never joins two films.
        val asked = exchange.requestHeaders.getFirst("Range")?.takeIf { (exchange.requestHeaders.getFirst("If-Range") ?: tag) == tag }
        when (val range = ByteRange.of(asked, size)) {
            ByteRange.PastTheEnd -> {
                headers["Content-Range"] = "bytes */$size"
                throw Refused(416, "range_not_satisfiable")
            }
            is ByteRange.Part -> {
                headers["Content-Range"] = "bytes ${range.first}-${range.last}/$size"
                body(exchange, 206, media, channel, range.first, range.last - range.first + 1)
            }
            null -> body(exchange, 200, media, channel, 0, size)
        }
    }

    private fun body(exchange: HttpExchange, status: Int, media: MediaFile, channel: FileChannel, first: Long, length: Long) {
        // To the JDK's server a length of 0 is one it isn't told, and -1 is no body.
        if (exchange.requestMethod == "HEAD" || length == 0L) {
            exchange.responseHeaders["Content-Length"] = length.toString()
            exchange.sendResponseHeaders(status, -1)
        } else {
            exchange.sendResponseHeaders(status, length)
            copy(media, channel, first, length, exchange.responseBody)
            exchange.responseBody.close()
        }
    }

    private fun copy(media: MediaFile, channel: FileChannel, first: Long, length: Long, to: OutputStream) {
        val piece = ByteBuffer.allocate(Connections.PIECE_BYTES)
        var sent = 0L
        while (sent < length) {
            piece.clear().limit(minOf(Connections.PIECE_BYTES.toLong(), length - sent).toInt())
            val read = try {
                channel.read(piece, first + sent)
            } catch (dropped: ClosedByInterruptException) {
                throw dropped
            } catch (broken: IOException) {
                log("Couldn't read ${shown(media.path)}: $broken")
                throw broken
            }
            // The length promised can't be kept, so the connection ends here.
            if (read < 0) throw EOFException("${media.path} was cut short")
            connections.sendPiece(piece.array(), 0, read, to)
            sent += read
        }
    }
}

/** What a `Range` header asks of a file. */
sealed interface ByteRange {
    data class Part(val first: Long, val last: Long) : ByteRange
    data object PastTheEnd : ByteRange

    companion object {
        private val ONE_RANGE = Regex("bytes=(\\d{0,18})-(\\d{0,18})")

        /** Null for the whole file: no header, or one that can be ignored, as several ranges at once can. */
        fun of(header: String?, size: Long): ByteRange? {
            val (first, last) = header?.let { ONE_RANGE.matchEntire(it.trim()) }?.destructured?.let { (a, b) -> a.toLongOrNull() to b.toLongOrNull() } ?: return null
            return when {
                first == null && last == null -> null
                first != null && last != null && last < first -> null
                first == null && (last == 0L || size == 0L) || first != null && first >= size -> PastTheEnd
                first == null -> Part(maxOf(0, size - last!!), size - 1)
                else -> Part(first, minOf(last ?: Long.MAX_VALUE, size - 1))
            }
        }
    }
}
