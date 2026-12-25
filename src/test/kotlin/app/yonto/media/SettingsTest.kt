package app.yonto.media

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SettingsTest {
    private val folder = Files.createTempDirectory("media").toString()

    private fun token(vararg env: Pair<String, String>) = Settings.fromEnvironment(mapOf("MEDIA_DIR" to folder, *env)).token

    @Test
    fun `it starts without a token only when told to be open`() {
        assertEquals("correct-horse", token("TOKEN" to " correct-horse\n"))
        assertNull(token("OPEN" to "true"))
        listOf(emptyArray(), arrayOf("TOKEN" to " "), arrayOf("OPEN" to "false"), arrayOf("OPEN" to "maybe", "TOKEN" to "correct-horse"), arrayOf("TOKEN" to "short"))
            .forEach { assertFailsWith<BadSettings> { token(*it) } }
    }

    @Test
    fun `the address it is reached at has to be a whole one`() {
        fun publicUrl(url: String) = Settings.fromEnvironment(mapOf("MEDIA_DIR" to folder, "OPEN" to "true", "PUBLIC_URL" to url)).publicUrl
        assertEquals("https://example.com:8443/media", publicUrl("https://example.com:8443/media/"))
        listOf("example.com", "ftp://example.com", "https://me:secret@example.com", "https://example.com/?a=b").forEach { assertFailsWith<BadSettings> { publicUrl(it) } }
    }
}
