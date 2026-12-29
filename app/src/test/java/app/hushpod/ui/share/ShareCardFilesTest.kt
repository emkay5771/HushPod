package app.hushpod.ui.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class ShareCardFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val now = 1_800_000_000_000L

    private fun card(name: String, ageMs: Long) = File(temp.root, name).apply {
        writeText("png")
        setLastModified(now - ageMs)
    }

    @Test
    fun cardsFromADayAgoAreDeletedAndNewOnesStay() {
        card("old.png", ShareCardFiles.KEEP_MS + 1000)
        card("new.png", 60_000)
        ShareCardFiles.cleanUp(temp.root, now)
        assertEquals(listOf("new.png"), temp.root.list()!!.toList())
    }

    @Test
    fun onlyTheNewestCardsAreKept() {
        repeat(20) { card("$it.png", it * 1000L) }
        ShareCardFiles.cleanUp(temp.root, now)
        assertEquals((0 until ShareCardFiles.MAX_FILES - 1).map { "$it.png" }.toSet(), temp.root.list()!!.toSet())
    }

    @Test
    fun aMissingFolderIsFine() {
        ShareCardFiles.cleanUp(File(temp.root, "none"), now)
        assertTrue(temp.root.list()!!.isEmpty())
    }

    @Test
    fun fileNamesAreSafe() {
        assertEquals("hushpod-morning-drive-7.png", ShareCardFiles.fileName("Morning / Drive!", 7))
        assertEquals("hushpod-card-7.png", ShareCardFiles.fileName("朝の番組", 7))
        assertEquals("hushpod-etc-7.png", ShareCardFiles.fileName("../../etc", 7))
        assertTrue(ShareCardFiles.fileName("a".repeat(300), 7).length < 70)
    }

    @Test
    fun theCoverLetterSkipsSignsAndKeepsWholeCharacters() {
        assertEquals("W", ShareCardCanvas.firstLetter("“what if”", Locale.ENGLISH))
        assertEquals("İ", ShareCardCanvas.firstLetter("istanbul", Locale.forLanguageTag("tr")))
        assertEquals(null, ShareCardCanvas.firstLetter("🎧", Locale.ENGLISH))
    }
}
