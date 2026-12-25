package app.yonto.content.library

import app.yonto.content.files.DiscLayout
import app.yonto.content.files.FileEntry
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LibraryGroupingTest {

    private val folderNames = listOf(
        "Films", "Series", "Movies", "Downloads", "Show A", "Show A (2005)", "Doctor Who (1963)", "Doctor Who (2005)", "Season 1",
        "Season 02", "第二季", "Specials", "Extras", "Featurettes", ".hidden", "Frieren", "Dune (2021)", "Dune", "The Matrix (1999)",
        "Collection", "Rocky", "Show - Anthology", "2", "10",
    )

    private val fileNames = listOf(
        "Dune.2021.mkv", "Dune.mkv", "Dune (1984).mkv", "dune.2021.1080p.mkv", "Show A S01E01.mkv", "Show.A.S01E02.mkv",
        "Show.A.S02E01.The.Title.mkv", "show a s01e01.720p.mkv", "Show A (2005) S01E03.mkv", "01.mkv", "02.mkv", "03.mkv", "04.mkv",
        "1.mkv", "2.mkv", "1071.mkv", "1072.mkv", "1073.mkv", "300.mkv", "Frieren 01.mkv", "Frieren 02.mkv", "Frieren 03.mkv",
        "Frieren 05.mkv", "Rocky 1.mkv", "Rocky 2.mkv", "Rocky 3.mkv", "Rocky 4.mkv", "Show - 1.mkv", "Show - 2.mkv", "Show - 3.mkv",
        "Show - 10.mkv", "Doctor Who (1963) S01E01.mkv", "Doctor Who (2005) S01E01.mkv", "Doctor.Who.S02E01.mkv", "The Matrix.1999.mkv",
        "Matrix.1999.mkv", "The.Matrix.mkv", "A Matrix.2003.mkv", "sample.mkv", "trailer.mkv", "IMG_0001.mp4", "notes.txt", ".hidden.mkv",
        "Daily.Show.2020.03.14.mkv", "Daily.Show.2020.03.15.mkv", "E01.mkv", "Movie (2010) - 1.mkv", "Movie (2010) - 2.mkv",
        "Movie (2010) - 3.mkv", "(2019) Odd.mkv", "-Odd.mkv", "Alien.1979.mkv", "Aliens.1986.mkv", "alien.1979.2160p.mkv",
    )

    /** Videos in up to three folders deep, a few of them discs, some named alike in one folder with ids of their own. */
    private fun randomFiles(random: Random, count: Int = random.nextInt(1, 60), ids: Iterator<Int> = generateSequence(0) { it + 1 }.iterator()): List<ScannedFile> {
        val folders = List(random.nextInt(1, 12)) { List(random.nextInt(0, 4)) { folderNames.random(random) } }
        return List(count) {
            val above = folders.random(random)
            val id = "id${ids.next()}"
            if (random.nextInt(20) == 0) {
                ScannedFile(above, FileEntry(id, above.lastOrNull() ?: "Disc Title", isFolder = false), "folder:$above", DiscLayout.BLU_RAY)
            } else {
                ScannedFile(above, FileEntry(id, fileNames.random(random), isFolder = false, modifiedMs = random.nextLong(100)), "folder:$above")
            }
        }
    }

    /** [files] in batches of a folder or of part of one, the folders in a random order. */
    private fun batchesOf(files: List<ScannedFile>, random: Random): List<List<ScannedFile>> =
        files.groupBy { it.folders }.values.shuffled(random).flatMap { folder ->
            if (random.nextBoolean()) listOf(folder) else folder.shuffled(random).chunked(random.nextInt(1, folder.size + 1))
        }

    @Test
    fun `a library grouped a folder at a time is the one built whole at every batch and in any order`() {
        repeat(400) { seed ->
            val random = Random(seed)
            val files = randomFiles(random)
            val grouping = LibraryGrouping()
            val put = mutableListOf<ScannedFile>()
            for (batch in batchesOf(files, random)) {
                grouping.put(batch)
                put += batch
                assertEquals(buildLibrary(put), grouping.library(null), "seed $seed after ${put.size} of ${files.size}")
            }
        }
    }

    @Test
    fun `files put again in other folders or under other names and files gone are where the whole build has them`() {
        repeat(300) { seed ->
            val random = Random(seed)
            val ids = generateSequence(0) { it + 1 }.iterator()
            val before = randomFiles(random, ids = ids)
            val grouping = LibraryGrouping().apply { put(before) }
            // Each of these, a file with an id there was, is that file moved or renamed.
            val moved = randomFiles(random, before.size).mapIndexed { n, file -> file.copy(entry = file.entry.copy(id = before[n].entry.id)) }
                .filter { random.nextInt(3) == 0 }
            val after = (before.associateBy { it.entry.id } + moved.associateBy { it.entry.id }).values.toList() + randomFiles(random, ids = ids)
            for (batch in batchesOf(after, random)) grouping.put(batch)
            assertEquals(buildLibrary(after), grouping.library(null), "seed $seed, put")

            val kept = after.filter { random.nextInt(4) != 0 }
            grouping.setAll(kept)
            assertEquals(buildLibrary(kept), grouping.library(null), "seed $seed, set")
        }
    }

    @Test
    fun `a file a drive keeps in two folders or reports twice is shown once`() {
        repeat(200) { seed ->
            val random = Random(seed)
            val files = randomFiles(random)
            val twice = files.filter { random.nextInt(4) == 0 }.map { if (random.nextBoolean()) it else it.copy(folders = it.folders + "Also") }
            val all = (files + twice).shuffled(random)
            val grouping = LibraryGrouping()
            batchesOf(all, random).forEach(grouping::put)

            grouping.setAll(all)

            assertEquals(buildLibrary(all), grouping.library(null), "seed $seed")
        }
        val dune = ScannedFile(listOf("Films"), FileEntry("d", "Dune.2021.mkv", isFolder = false))
        assertEquals(1, LibraryGrouping().apply { put(listOf(dune, dune.copy())) }.library(null).films.single().files.size)
    }

    @Test
    fun `a title no change reached is the one there was`() {
        val alien = ScannedFile(listOf("Films", "Alien (1979)"), FileEntry("a", "Alien.1979.mkv", isFolder = false))
        val grouping = LibraryGrouping().apply { put(listOf(alien)) }
        val before = grouping.library(null).films.single()

        grouping.put(listOf(ScannedFile(listOf("Films", "Heat (1995)"), FileEntry("h", "Heat.1995.mkv", isFolder = false))))

        assertSame(before, grouping.library(null).films.first { it.title == "Alien" })
    }

    @Test
    fun `a list is patched in its order`() {
        val list = listOf(1, 3, 5, 7)

        assertEquals(listOf(0, 1, 4, 5, 6, 8), list.patched(gone = listOf(3, 7), added = listOf(8, 0, 6, 4), naturalOrder()))
        assertEquals(listOf(1, 3, 5, 7), list.patched(gone = listOf(3), added = listOf(3), naturalOrder()))
    }
}
