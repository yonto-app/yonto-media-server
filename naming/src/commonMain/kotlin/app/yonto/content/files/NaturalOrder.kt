package app.yonto.content.files

/**
 * Digits compare as numbers and the rest ignores case, so `第2集` sorts before `第10集`.
 * Only `0`-`9` are digits: `isDigit()` takes fullwidth and other scripts' too, which breaks
 * the comparator's transitivity against text. Names that differ only in case, or in the
 * zeros of a number, still get one fixed order.
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        val left = chunks(a)
        val right = chunks(b)
        for (i in 0 until minOf(left.size, right.size)) {
            val l = left[i]
            val r = right[i]
            val order = if (l.isNumber() && r.isNumber()) compareNumbers(l.trimStart('0'), r.trimStart('0')) else l.lowercase().compareTo(r.lowercase())
            if (order != 0) return order
        }
        if (left.size != right.size) return left.size.compareTo(right.size)
        return a.compareTo(b)
    }

    private fun String.isNumber() = isNotEmpty() && this[0].isAsciiDigit()

    private fun Char.isAsciiDigit() = this in '0'..'9'

    // Compared as text so a number longer than any Long still orders.
    private fun compareNumbers(x: String, y: String): Int = if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)

    private fun chunks(value: String): List<String> {
        if (value.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var start = 0
        for (i in 1..value.length) {
            if (i == value.length || value[i].isAsciiDigit() != value[start].isAsciiDigit()) {
                out += value.substring(start, i)
                start = i
            }
        }
        return out
    }
}
