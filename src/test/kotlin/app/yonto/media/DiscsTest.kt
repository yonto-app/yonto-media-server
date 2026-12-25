package app.yonto.media

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals

class DiscsTest {
    @Test
    fun `a disc is a film where its longest playlist plays one clip, and left out where it plays several`() = Harness(fill = {
        it.disc("One Clip (1999)", "00000" to listOf("00003"), "00001" to listOf("00001", "00002"), seconds = mapOf("00003" to 7200, "00001" to 60, "00002" to 60))
        it.disc("Several (2001)", "00000" to listOf("00001", "00002"), seconds = mapOf("00001" to 3600, "00002" to 3600))
    }).serve { server ->
        assertEquals(listOf("One Clip"), server.titles("/v1/categories/films/media?page=1"))
        assertEquals("00003", server.get(server.addressOf("clip"), *emptyArray()).body().decodeToString())
    }

    @Test
    fun `a disc whose film has many clips and tracks is not taken for a short clip of it`() {
        val clips = (1..200).map { "%05d".format(it) }
        Harness(fill = {
            it.disc("Long (2003)", "00000" to clips, "00001" to listOf("00999"), seconds = clips.associateWith { 30 } + ("00999" to 60), trackBytes = 700)
        }).serve { server ->
            assertEquals(emptyList(), server.titles("/v1/search?q=long"))
        }
    }

    @Test
    fun `a disc that can't be read for a while keeps its film`() = Harness(fill = { it.disc("One Clip (1999)", "00000" to listOf("00001"), seconds = mapOf("00001" to 60)) }).serve { server ->
        assertEquals(listOf("One Clip"), server.titles("/v1/search?q=clip"))
        val stream = server.folder.resolve("One Clip (1999)/BDMV/STREAM")
        Files.setPosixFilePermissions(stream, PosixFilePermissions.fromString("---------"))
        server.now += Scans.STALE_MILLIS

        assertEquals(listOf("One Clip"), server.titles("/v1/search?q=clip"))
        Files.setPosixFilePermissions(stream, PosixFilePermissions.fromString("rwxr-xr-x"))
    }

    @Test
    fun `a disc still being copied is a film once it is whole`() = Harness(fill = { it.video("Copied (1999)/BDMV/STREAM/00001.m2ts") }).serve { server ->
        assertEquals(listOf("Other videos"), server.categories())
        server.folder.video("Copied (1999)/BDMV/index.bdmv")
        server.now += Scans.STALE_MILLIS

        assertEquals(listOf("Copied"), server.titles("/v1/search?q=copied"))
        assertEquals(listOf("Films"), server.categories())
    }

    private fun Harness.categories() = json("/v1/categories").getValue("categories").jsonArray.map { it.jsonObject.text("name") }

    private fun Path.disc(name: String, vararg playlists: Pair<String, List<String>>, seconds: Map<String, Int>, trackBytes: Int = 0) {
        val bdmv = Files.createDirectories(resolve("$name/BDMV"))
        bdmv.video("index.bdmv")
        seconds.keys.forEach { bdmv.video("STREAM/$it.m2ts", it.toByteArray()) }
        playlists.forEach { (playlist, clips) -> bdmv.video("PLAYLIST/$playlist.mpls", playlistOf(clips.map { it to seconds.getValue(it) }, trackBytes)) }
    }

    /** A playlist as a disc has it, each clip played from its start, less all a player of one clip never reads. */
    private fun playlistOf(clips: List<Pair<String, Int>>, trackBytes: Int): ByteArray = ByteBuffer.allocate(40 + 10 + clips.size * (22 + trackBytes)).apply {
        put("MPLS0200".toByteArray()).putInt(40).position(46)
        putShort(clips.size.toShort()).putShort(0)
        clips.forEach { (clip, length) -> putShort((20 + trackBytes).toShort()).put("${clip}M2TS".toByteArray()).putShort(1).put(0).putInt(0).putInt(length * 45_000).put(ByteArray(trackBytes)) }
    }.array()
}
