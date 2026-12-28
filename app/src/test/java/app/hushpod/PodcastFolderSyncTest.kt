package app.hushpod

import org.junit.Assert.assertEquals
import org.junit.Test

/** A folder saved in a linked browser, put into the phone's own grid. */
class PodcastFolderSyncTest {
    private val grid = PodcastGridState(
        folders = listOf(PodcastFolder("f1", "Morning", 0, listOf("a", "b")), PodcastFolder("f2", "Night", 1, listOf("c"))),
        customOrder = listOf("folder:f1", "podcast:d", "folder:f2"),
    )

    @Test
    fun aShowMovedIntoAFolderLeavesItsOldOne() {
        val next = grid.withFolder(PodcastFolder("f2", "Night", 1, listOf("c", "b", "d")), position = 1)
        assertEquals(listOf("a"), next.folders[0].origins)
        assertEquals(listOf("c", "b", "d"), next.folders[1].origins)
        assertEquals("a show in a folder has no place of its own", listOf("folder:f1", "folder:f2"), next.customOrder)
    }

    @Test
    fun aShowTakenOutOfAFolderIsBackInTheGrid() {
        val next = grid.withFolder(PodcastFolder("f1", "Morning", 0, listOf("a")), position = 0)
        assertEquals(listOf("folder:f1", "podcast:d", "folder:f2", "podcast:b"), next.customOrder)
    }

    @Test
    fun aNewFolderGoesWhereItWasPutAndTheRestStay() {
        val next = grid.withFolder(PodcastFolder("f3", "Weekend", 2, emptyList()), position = 99)
        assertEquals(listOf("f1", "f2", "f3"), next.folders.map { it.id })
        assertEquals("folder:f3", next.customOrder.last())
    }
}
