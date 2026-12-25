package app.yonto.content.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IgnoredTest {
    private fun ignored(vararg lines: String, depth: Int = 0) = Ignored(depth, lines.toList())

    private fun Ignored.hides(path: String, isFolder: Boolean = false) = keepsOut(path.split('/'), isFolder)

    @Test
    fun `a name or a pattern hides at any depth and whatever its case`() {
        val rules = ignored("*-Sample.mkv", "Attic")

        assertTrue(rules.hides("Heat-sample.mkv"))
        assertTrue(rules.hides("Heat (1995)/Heat-SAMPLE.mkv"))
        assertTrue(rules.hides("Box/attic", isFolder = true))
        assertFalse(rules.hides("Heat.mkv"))
        assertFalse(rules.hides("Attic 2", isFolder = true))
    }

    @Test
    fun `a line with a slash in it is of its own folder alone and one that ends in a slash of folders`() {
        assertTrue(ignored("/Attic").hides("Attic", isFolder = true))
        assertFalse(ignored("/Attic").hides("Box/Attic", isFolder = true))
        assertTrue(ignored("Box/*.mkv").hides("Box/Heat.mkv"))
        assertFalse(ignored("Box/*.mkv").hides("Box/More/Heat.mkv"))
        assertTrue(ignored("Attic/").hides("Attic", isFolder = true))
        assertFalse(ignored("Attic/").hides("Attic"))
    }

    @Test
    fun `the names above the folder that has the rules are no part of them`() {
        assertTrue(ignored("/Attic", depth = 1).hides("Films/Attic", isFolder = true))
        assertFalse(ignored("/Films/Attic", depth = 1).hides("Films/Attic", isFolder = true))
    }

    @Test
    fun `an accent matches however it was written`() {
        assertTrue(ignored("Am\u00E9lie*").hides("Ame\u0301lie (2001).mkv"))
        assertFalse(ignored("\uFF0A").hides("Heat.mkv"), "a full-width star is a letter")
    }

    @Test
    fun `comments and empty lines are no rules`() {
        assertEquals(listOf("private-*", "/Attic/"), embyIgnoreLines("\uFEFF# ours alone\r\nprivate-*\r\n\r\n  /Attic/  \n".encodeToByteArray()))
    }

    @Test
    fun `a pattern of many stars is told at once`() {
        assertFalse(ignored("*a".repeat(40) + "b").hides("a".repeat(250)))
    }
}
