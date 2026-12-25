package app.yonto.content.library

import app.yonto.content.net.normalizeNfc

/** The file that hides the folder it is in whole, as in Emby, whatever is in it. */
const val HIDES_ITS_FOLDER = ".ignore"

/** The file that hides what it lists, a name or a pattern a line, in the folder it is in and below, as in Emby. */
const val HIDES_WHAT_IT_LISTS = ".embyignore"

/** The most of an `.embyignore` that is read; a longer one can't be followed. */
const val MAX_EMBYIGNORE_BYTES = 16 * 1024

/** Whether [name] is one of the files that say what to hide, which a place's listing keeps though a system hides them. */
fun isIgnoreFile(name: String): Boolean = name == HIDES_ITS_FOLDER || name == HIDES_WHAT_IT_LISTS

/** The names and patterns in the `.embyignore` [bytes] are, less its empty lines and comments. */
fun embyIgnoreLines(bytes: ByteArray): List<String> =
    bytes.decodeToString().removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith('#') }

/**
 * What the [lines] of the `.embyignore` in the folder [depth] names below the top one keep out, there and below, with `*`
 * for any part of a name. A line with a `/` in it is of that folder alone, and one that ends in `/` is of folders alone.
 */
class Ignored(private val depth: Int, lines: List<String>) {
    private val rules = lines.map { Rule(plain(it)) }

    /** Whether what is at [names] from the top folder is kept out. */
    fun keepsOut(names: List<String>, isFolder: Boolean): Boolean = names.drop(depth).map(::plain).let { path -> rules.any { it.matches(path, isFolder) } }

    private class Rule(line: String) {
        private val inFolder = '/' in line
        private val onlyFolders = line.endsWith('/')
        private val names = line.trim('/').split('/')

        fun matches(path: List<String>, isFolder: Boolean): Boolean {
            if (onlyFolders && !isFolder) return false
            return if (inFolder) path.size == names.size && path.indices.all { matches(names[it], path[it]) } else matches(names.single(), path.last())
        }
    }

    private companion object {
        /** [text] as it is compared, whatever its case and however a Mac wrote its accents. */
        fun plain(text: String): String = normalizeNfc(text).lowercase()

        /** By hand, since a regular expression with many stars can take for ever on one name. */
        fun matches(pattern: String, name: String): Boolean {
            var at = 0
            var star = -1
            var resumeAt = 0
            var n = 0
            while (n < name.length) {
                when {
                    at < pattern.length && pattern[at] == '*' -> {
                        star = at++
                        resumeAt = n
                    }
                    at < pattern.length && pattern[at] == name[n] -> {
                        at++
                        n++
                    }
                    star >= 0 -> {
                        at = star + 1
                        n = ++resumeAt
                    }
                    else -> return false
                }
            }
            return pattern.drop(at).all { it == '*' }
        }
    }
}
