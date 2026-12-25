package app.yonto.media

import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer

/**
 * What the `.embyignore` of the folder [depth] names from the folder served keeps out, there and below: a name or a
 * pattern a line, with `*` for any of it. A line with a `/` in it is of that folder alone.
 */
class Ignored private constructor(private val depth: Int, private val rules: List<Rule>) {
    private class Rule(line: String) {
        private val inFolder = '/' in line
        private val onlyFolders = line.endsWith('/')
        private val names = line.trim('/').split('/')

        fun matches(path: List<String>, isFolder: Boolean): Boolean {
            if (onlyFolders && !isFolder) return false
            return if (inFolder) path.size == names.size && path.indices.all { matches(names[it], path[it]) } else matches(names.single(), path.last())
        }
    }

    /** Whether what is at [names] from the folder served is kept out. */
    fun keepsOut(names: List<String>, isFolder: Boolean): Boolean = names.drop(depth).map(::plain).let { path -> rules.any { it.matches(path, isFolder) } }

    companion object {
        private const val MAX_BYTES = 16 * 1024

        /** Whether one of [entries] hides their folder whole, as an `.ignore` does in Emby whatever is in it. */
        fun hides(entries: List<Path>): Boolean = entries.any { it.fileName.toString() == ".ignore" }

        /** @throws IOException when there are rules that can't be read, since what they hide would show. */
        fun of(entries: List<Path>, depth: Int, root: Path): Ignored? {
            val file = entries.firstOrNull { it.fileName.toString() == ".embyignore" } ?: return null
            val real = file.realPathInside(root)?.takeIf(Files::isRegularFile) ?: throw FileSystemException(file.toString(), null, "no file in the folder served")
            val bytes = Files.newInputStream(real).use { it.readNBytes(MAX_BYTES + 1) }
            if (bytes.size > MAX_BYTES) throw FileSystemException(file.toString(), null, "too long to read")
            val lines = bytes.decodeToString().removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith('#') }
            return if (lines.isEmpty()) null else Ignored(depth, lines.map { Rule(plain(it)) })
        }

        /** [text] as it is compared, whatever its case and however a Mac wrote its accents. */
        private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase()

        /** By hand, since a regular expression with many stars can take for ever on one name. */
        private fun matches(pattern: String, name: String): Boolean {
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
