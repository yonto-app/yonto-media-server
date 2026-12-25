package app.yonto.content.library

/** What [xmlEvents] hears, with names in lower case and without their prefix. */
interface XmlEvents {
    /** An element opened; false stops the read. */
    fun open(name: String, attributes: Map<String, String>, selfClosing: Boolean): Boolean

    fun text(value: String)

    fun close(name: String)
}

/**
 * A forgiving XML tokenizer, one pass over its input, for what media managers and file servers write, which is
 * not always well formed: text before the root (the old style put a link there), several roots, an unclosed tag,
 * a bare `&`. It builds no tree and defines no entity, so a DOCTYPE costs nothing and expands to nothing.
 */
fun xmlEvents(source: String, events: XmlEvents) {
    var i = 0
    val end = source.length
    while (i < end) {
        val lt = source.indexOf('<', i).let { if (it < 0) end else it }
        if (lt > i) events.text(decodeEntities(source.substring(i, lt)))
        if (lt >= end) return
        i = when {
            source.startsWith("<!--", lt) -> skipPast(source, "-->", lt + 4)
            source.startsWith("<![CDATA[", lt) -> {
                val close = source.indexOf("]]>", lt + 9).let { if (it < 0) end else it }
                events.text(source.substring(lt + 9, close))
                minOf(end, close + 3)
            }
            source.startsWith("<!", lt) -> skipDeclaration(source, lt)
            source.startsWith("<?", lt) -> skipPast(source, "?>", lt + 2)
            source.startsWith("</", lt) -> {
                val close = source.indexOf('>', lt).let { if (it < 0) end else it }
                events.close(nameOf(source.substring(lt + 2, close)))
                minOf(end, close + 1)
            }
            lt + 1 < end && (source[lt + 1].isLetter() || source[lt + 1] == '_') -> {
                val close = tagEnd(source, lt)
                val body = source.substring(lt + 1, close)
                val selfClosing = body.endsWith("/")
                val inner = body.removeSuffix("/")
                val nameEnd = inner.indexOfFirst { it.isWhitespace() }.let { if (it < 0) inner.length else it }
                if (!events.open(nameOf(inner.substring(0, nameEnd)), attributesOf(inner.substring(nameEnd)), selfClosing)) return
                minOf(end, close + 1)
            }
            else -> {
                events.text("<")
                lt + 1
            }
        }
    }
}

private fun skipPast(source: String, marker: String, from: Int): Int =
    source.indexOf(marker, from).let { if (it < 0) source.length else it + marker.length }

// A DOCTYPE may hold an internal subset in brackets, with `>` inside it.
private fun skipDeclaration(source: String, from: Int): Int {
    var depth = 0
    var i = from + 2
    while (i < source.length) {
        when (source[i]) {
            '[' -> depth++
            ']' -> depth--
            '>' -> if (depth <= 0) return i + 1
        }
        i++
    }
    return source.length
}

private const val NO_QUOTE = '\u0000'

// The `>` that ends a tag, not one inside a quoted attribute.
private fun tagEnd(source: String, from: Int): Int {
    var quote = NO_QUOTE
    var i = from + 1
    while (i < source.length) {
        val c = source[i]
        when {
            quote != NO_QUOTE -> if (c == quote) quote = NO_QUOTE
            c == '"' || c == '\'' -> quote = c
            c == '>' -> return i
        }
        i++
    }
    return source.length
}

private fun nameOf(raw: String): String = raw.trim().substringAfterLast(':').lowercase()

private const val MAX_ATTRIBUTES_CHARS = 4_096

// Scanned by hand: a pattern over hostile input backtracks quadratically, and a tag longer than any real one has no attributes read.
private fun attributesOf(text: String): Map<String, String> {
    if (text.length > MAX_ATTRIBUTES_CHARS) return emptyMap()
    val found = HashMap<String, String>()
    var i = 0
    while (i < text.length) {
        while (i < text.length && !isNameChar(text[i])) i++
        val nameStart = i
        while (i < text.length && isNameChar(text[i])) i++
        if (nameStart == i) break
        val name = text.substring(nameStart, i)
        while (i < text.length && text[i].isWhitespace()) i++
        if (i >= text.length || text[i] != '=') continue
        i++
        while (i < text.length && text[i].isWhitespace()) i++
        if (i >= text.length || (text[i] != '"' && text[i] != '\'')) continue
        val quote = text[i]
        val end = text.indexOf(quote, i + 1).let { if (it < 0) text.length else it }
        found[name.substringAfterLast(':').lowercase()] = decodeEntities(text.substring(i + 1, end))
        i = end + 1
    }
    return found
}

private fun isNameChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == ':' || c == '.' || c == '-'

private val ENTITY = Regex("&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|lt|gt|amp|quot|apos);")

private fun decodeEntities(text: String): String {
    if ('&' !in text) return text
    return ENTITY.replace(text) { match ->
        when (val name = match.groupValues[1]) {
            "lt" -> "<"
            "gt" -> ">"
            "amp" -> "&"
            "quot" -> "\""
            "apos" -> "'"
            else -> {
                val code = if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull()
                code?.takeIf { it in 1..0x10FFFF && it !in 0xD800..0xDFFF }?.let(::codePointString) ?: ""
            }
        }
    }
}

private fun codePointString(code: Int): String =
    if (code < 0x10000) {
        code.toChar().toString()
    } else {
        val offset = code - 0x10000
        charArrayOf((0xD800 + (offset shr 10)).toChar(), (0xDC00 + (offset and 0x3FF)).toChar()).concatToString()
    }
