package app.hushpod.local

import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.LocalOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFolderRulesTest {
    private fun file(path: String, size: Long = 1L) = FoundFile(path, "content://$path", size, 0L)
    private fun folder(name: String, vararg audio: String, folders: List<FoundFolder> = emptyList(), prefix: String = "") =
        FoundFolder(name, name, audio = audio.map { file(prefix + it) }, folders = folders, prefix = prefix)
    private fun tagged(path: String, title: String = "", track: Int? = null, disc: Int? = null, album: String = "") =
        TaggedFile(file(path), FileTags(title = title, album = album, track = track, disc = disc))
    private fun List<TaggedFile>.paths() = map { it.file.path }

    @Test
    fun `a folder of folders becomes one show each, all the way down`() {
        val root = folder(
            "Audiobooks",
            folders = listOf(
                folder("Doyle", prefix = "Doyle/", folders = listOf(folder("Adventures", "1.mp3", prefix = "Doyle/Adventures/"))),
                folder("Dracula", "book.m4b", prefix = "Dracula/"),
                folder("Notes", prefix = "Notes/")
            )
        )
        val shows = LocalFolderRules.shows(root)
        assertEquals(listOf("Adventures", "Dracula"), shows.map { it.name })
        assertEquals(listOf("1.mp3"), shows.first().asRoot().allAudio().map { it.path })
    }

    @Test
    fun `discs stay one book`() {
        val root = folder(
            "Dracula",
            folders = listOf(folder("CD 1", "01.mp3", prefix = "CD 1/"), folder("CD 2", "01.mp3", prefix = "CD 2/"))
        )
        assertEquals(listOf(root), LocalFolderRules.shows(root))
    }

    @Test
    fun `a folder without audio gives nothing`() {
        assertTrue(LocalFolderRules.shows(folder("Photos")).isEmpty())
        assertTrue(LocalFolderRules.isAudio("A.M4B"))
        assertFalse(LocalFolderRules.isAudio("._a.mp3"))
        assertFalse(LocalFolderRules.isAudio("a.aax"))
    }

    @Test
    fun `file names sort by number`() {
        val files = listOf("Chapter 10.mp3", "Chapter 2.mp3", "chapter 1.mp3").map { tagged(it) }
        assertEquals(
            listOf("chapter 1.mp3", "Chapter 2.mp3", "Chapter 10.mp3"),
            LocalFolderRules.inOrder(files, LocalOrder.TRACK).paths()
        )
    }

    @Test
    fun `track numbers win only when every file has its own`() {
        val good = listOf(tagged("a.mp3", track = 2), tagged("b.mp3", track = 1))
        assertEquals(listOf("b.mp3", "a.mp3"), LocalFolderRules.inOrder(good, LocalOrder.TRACK).paths())
        assertEquals(listOf("a.mp3", "b.mp3"), LocalFolderRules.inOrder(good, LocalOrder.NAME).paths())
        val oneMissing = listOf(tagged("a.mp3", track = 2), tagged("b.mp3"))
        assertEquals(listOf("a.mp3", "b.mp3"), LocalFolderRules.inOrder(oneMissing, LocalOrder.TRACK).paths())
        val twice = listOf(tagged("a.mp3", track = 1), tagged("b.mp3", track = 1))
        assertEquals(listOf("a.mp3", "b.mp3"), LocalFolderRules.inOrder(twice, LocalOrder.TRACK).paths())
    }

    @Test
    fun `tracks that start again on each disc follow the discs`() {
        val files = listOf(
            tagged("CD 2/x.mp3", track = 1), tagged("CD 1/y.mp3", track = 2), tagged("CD 1/z.mp3", track = 1)
        )
        assertEquals(
            listOf("CD 1/z.mp3", "CD 1/y.mp3", "CD 2/x.mp3"),
            LocalFolderRules.inOrder(files, LocalOrder.TRACK).paths()
        )
    }

    @Test
    fun `titles come from the tag unless every file carries the book's name`() {
        val own = listOf(tagged("01.mp3", title = "A Scandal"), tagged("02.mp3", title = "The League"))
        assertEquals("A Scandal", LocalFolderRules.titles(own, "Holmes")["01.mp3"])
        val same = listOf(tagged("01 - A_Scandal.mp3", title = "Holmes"), tagged("02.mp3", title = "Holmes"))
        assertEquals(mapOf("01 - A_Scandal.mp3" to "A Scandal", "02.mp3" to "02"), LocalFolderRules.titles(same, "Holmes"))
        assertEquals("1984", LocalFolderRules.titleFromName("1984.mp3"))
    }

    @Test
    fun `the show is named after the album most files share`() {
        val files = listOf(tagged("1.mp3", album = "Holmes"), tagged("2.mp3", album = "Holmes"), tagged("3.mp3"))
        assertEquals("Holmes", LocalFolderRules.showTitle("my_folder", files))
        assertEquals("my folder", LocalFolderRules.showTitle("my_folder", files.drop(2)))
    }

    @Test
    fun `an M4B or the phone's Audiobooks folder makes it an audiobook`() {
        assertEquals(LocalKind.AUDIOBOOK, LocalFolderRules.guessKind(folder("x", "a.m4b"), emptyList(), "Download › x"))
        assertEquals(LocalKind.AUDIOBOOK, LocalFolderRules.guessKind(folder("x", "a.mp3"), emptyList(), "Audiobooks › x"))
        assertEquals(LocalKind.AUDIO, LocalFolderRules.guessKind(folder("x", "a.mp3"), emptyList(), "Download › x"))
    }

    @Test
    fun `the cover is the picture named like one, else the only one`() {
        fun images(vararg names: String) = FoundFolder("x", "x", images = names.map { file(it) })
        assertEquals("Cover.jpg", LocalFolderRules.coverFile(images("a.jpg", "Cover.jpg"))?.path)
        assertEquals("a.jpg", LocalFolderRules.coverFile(images("a.jpg"))?.path)
        assertNull(LocalFolderRules.coverFile(images("a.jpg", "b.jpg")))
    }

    @Test
    fun `a renamed file keeps its place, new and removed ones are told apart`() {
        val changes = LocalFolderDiff.compare(
            mapOf("a.mp3" to 10L, "b.mp3" to 20L, "c.mp3" to 30L),
            listOf(file("a.mp3", 11L), file("b2.mp3", 20L), file("d.mp3", 40L))
        )
        assertEquals(mapOf("a.mp3" to "a.mp3", "b.mp3" to "b2.mp3"), changes.kept.mapValues { it.value.path })
        assertEquals(listOf("d.mp3"), changes.added.map { it.path })
        assertEquals(setOf("c.mp3"), changes.removed)
    }

    @Test
    fun `two files of the same size are not guessed at`() {
        val changes = LocalFolderDiff.compare(mapOf("a.mp3" to 10L), listOf(file("x.mp3", 10L), file("y.mp3", 10L)))
        assertTrue(changes.kept.isEmpty())
        assertEquals(setOf("a.mp3"), changes.removed)
        assertEquals(2, changes.added.size)
    }
}
