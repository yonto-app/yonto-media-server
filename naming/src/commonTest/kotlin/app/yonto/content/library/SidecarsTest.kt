package app.yonto.content.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SidecarsTest {
    private class Named(override val name: String) : Sidecar {
        override val id = name
        override val sizeBytes: Long? = null
        override val modifiedMs: Long? = null
        override val nfo: Nfo? = null
    }

    private fun sidecars(vararg names: String) = NamedSidecars(names.map(::Named))

    @Test
    fun `the scan keeps the names Kodi Jellyfin and Emby write and nothing else`() {
        listOf("poster.jpg", "Folder.JPG", "cover.png", "fanart.webp", "backdrop.jpeg", "background.jpg", "Alien-poster.jpg", "Alien (1979)-fanart.png", "Alien-backdrop.jpg", "season01-poster.jpg", "season-specials-poster.png", "movie.nfo", "TVSHOW.NFO", "Alien.nfo")
            .forEach { assertTrue(isSidecarName(it), it) }
        listOf("IMG_2041.jpg", "photo.png", "poster.gif", "poster.txt", "poster", "Alien.mkv", "Alien.srt", "thumb.jpg", "Alien-clearlogo.png", "poster.jpg.bak", "Alien.jpg", "Alien-thumb.jpg")
            .forEach { assertFalse(isSidecarName(it), it) }
        assertTrue(isSidecarName("Alien.JPG", setOf("alien")))
        assertTrue(isSidecarName("Alien-thumb.png", setOf("alien")))
        assertFalse(isSidecarName("Heat.jpg", setOf("alien")))
        assertFalse(isSidecarName("Heat-thumb.jpg", setOf("alien")))
    }

    @Test
    fun `a film's own poster comes first then poster folder and cover`() {
        val all = sidecars("cover.jpg", "folder.jpg", "poster.jpg", "Alien-poster.jpg")

        assertEquals("Alien-poster.jpg", all.posterFor("Alien", true)?.name)
        assertEquals("poster.jpg", all.posterFor("Heat", true)?.name)
        assertEquals("folder.jpg", sidecars("cover.jpg", "folder.jpg").posterFor(null, true)?.name)
        assertEquals("cover.jpg", sidecars("cover.jpg").posterFor(null, true)?.name)
    }

    @Test
    fun `a folder's poster is used only where the folder is the title's`() {
        val all = sidecars("poster.jpg", "fanart.jpg", "Alien-poster.jpg", "Alien-fanart.jpg")

        assertNull(sidecars("poster.jpg").posterFor("Alien", folderIsTheWorks = false))
        assertEquals("Alien-poster.jpg", all.posterFor("Alien", false)?.name)
        assertEquals("Alien-fanart.jpg", all.backdropFor("Alien", false)?.name)
        assertNull(sidecars("fanart.jpg").backdropFor("Alien", false))
    }

    @Test
    fun `formats keep an order of jpg jpeg png then webp`() {
        assertEquals("poster.jpg", sidecars("poster.webp", "poster.png", "poster.jpeg", "poster.jpg").posterFor(null, true)?.name)
        assertEquals("poster.jpeg", sidecars("poster.webp", "poster.png", "poster.jpeg").posterFor(null, true)?.name)
        assertEquals("poster.png", sidecars("poster.webp", "poster.png").posterFor(null, true)?.name)
    }

    @Test
    fun `a backdrop is fanart then backdrop then background`() {
        assertEquals("fanart.jpg", sidecars("background.jpg", "backdrop.jpg", "fanart.jpg").backdropFor(null, true)?.name)
        assertEquals("backdrop.jpg", sidecars("background.jpg", "backdrop.jpg").backdropFor(null, true)?.name)
    }

    @Test
    fun `a season poster is the lowest season with specials after the numbered ones`() {
        assertEquals("season01-poster.jpg", sidecars("season02-poster.jpg", "season-specials-poster.jpg", "season01-poster.jpg").seasonPoster()?.name)
        assertEquals("season03-poster.jpg", sidecars("season-specials-poster.jpg", "season03-poster.jpg", "season00-poster.jpg").seasonPoster()?.name)
        assertEquals("season-specials-poster.jpg", sidecars("season-specials-poster.jpg").seasonPoster()?.name)
        assertNull(sidecars("poster.jpg").seasonPoster())
    }

    @Test
    fun `a picture is found whatever the case of its letters in any script`() {
        assertEquals("οδος-poster.jpg", sidecars("οδος-poster.jpg").posterFor("ΟΔΟΣ", false)?.name)
        assertEquals("Élan.JPG", sidecars("Élan.JPG").posterFor("élan", false)?.name)
    }
}
