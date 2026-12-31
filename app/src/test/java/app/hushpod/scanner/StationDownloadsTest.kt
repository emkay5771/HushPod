package app.hushpod.scanner

import app.hushpod.api.db.model.DownloadStarter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationDownloadsTest {
    private val gb = StationDownloads.GB
    private val plenty = 100 * gb

    private fun episode(id: String, minutes: Int, saved: Boolean = false, notOurs: Boolean = false, bytes: Long? = null) =
        ComingUp(id, minutes * 60, bytes ?: StationDownloads.guessBytes(minutes * 60), saved, notOurs)

    private fun station(id: String, hours: Int, vararg minutes: Int) =
        StationWish(id, hours, minutes.mapIndexed { i, m -> episode("$id$i", m) })

    private fun share(vararg wishes: StationWish, limit: Long? = 3 * gb, free: Long = plenty, inUse: Map<String, Long> = emptyMap()) =
        StationDownloads.share(wishes.toList(), limit, free, inUse)

    @Test
    fun `a station stops once its hours are filled`() {
        val morning = share(station("a", 3, 60, 60, 60, 60)).getValue("a")
        assertEquals(3, morning.episodes.size)
        assertEquals(3 * 3600, morning.seconds)
        assertEquals(StoppedBy.NOTHING, morning.stoppedBy)
    }

    @Test
    fun `the next episode always downloads, however long`() {
        assertEquals(listOf("a0"), share(station("a", 3, 240, 60)).getValue("a").episodes.map { it.id })
    }

    @Test
    fun `short episodes stop at twenty`() {
        val news = share(station("a", 10, *IntArray(50) { 5 })).getValue("a")
        assertEquals(StationDownloads.MAX_EPISODES, news.episodes.size)
        assertEquals(StoppedBy.NOTHING, news.stoppedBy)
    }

    @Test
    fun `every station gets its next episode before any gets a second`() {
        // Room for three one-hour episodes.
        val limit = StationDownloads.guessBytes(3 * 3600)
        val shares = share(station("a", 10, 60, 60, 60), station("b", 10, 60, 60), limit = limit)
        assertEquals(listOf("a0", "a1"), shares.getValue("a").episodes.map { it.id })
        assertEquals(listOf("b0"), shares.getValue("b").episodes.map { it.id })
        assertEquals(StoppedBy.LIMIT, shares.getValue("a").stoppedBy)
        assertEquals(StoppedBy.LIMIT, shares.getValue("b").stoppedBy)
    }

    @Test
    fun `an episode on two stations takes up space once`() {
        val same = episode("same", 60)
        val shares = share(StationWish("a", 1, listOf(same)), StationWish("b", 1, listOf(same)), limit = same.bytes)
        assertEquals(listOf(same), shares.getValue("a").episodes)
        assertEquals(listOf(same), shares.getValue("b").episodes)
    }

    @Test
    fun `your own downloads fill the hours but not the limit`() {
        val yours = episode("yours", 120, saved = true, notOurs = true)
        val next = episode("next", 60)
        val station = share(StationWish("a", 3, listOf(yours, next)), limit = next.bytes).getValue("a")
        assertEquals(listOf(yours, next), station.episodes)
    }

    @Test
    fun `what can't be removed counts toward the limit, once`() {
        val playing = episode("playing", 60, saved = true)
        val both = share(StationWish("a", 1, listOf(playing)), limit = playing.bytes, inUse = mapOf("playing" to playing.bytes))
        assertEquals(listOf(playing), both.getValue("a").episodes)

        val station = share(station("a", 3, 60), limit = gb, inUse = mapOf("other" to gb)).getValue("a")
        assertTrue(station.episodes.isEmpty())
        assertEquals(StoppedBy.LIMIT, station.stoppedBy)
    }

    @Test
    fun `a nearly full phone keeps what it has and downloads nothing`() {
        val saved = episode("saved", 60, saved = true)
        val station = share(
            StationWish("a", 5, listOf(saved, episode("new", 60))),
            free = StationDownloads.KEEP_FREE_BYTES
        ).getValue("a")
        assertEquals(listOf(saved), station.episodes)
        assertEquals(StoppedBy.PHONE_FULL, station.stoppedBy)
    }

    @Test
    fun `no limit still leaves room on the phone`() {
        val hour = StationDownloads.guessBytes(3600)
        val station = share(
            station("a", 10, 60, 60, 60), limit = StationDownloads.limitBytes(StationDownloads.NO_LIMIT),
            free = StationDownloads.KEEP_FREE_BYTES + 2 * hour
        ).getValue("a")
        assertEquals(2, station.episodes.size)
        assertEquals(StoppedBy.PHONE_FULL, station.stoppedBy)
    }

    @Test
    fun `an unknown length still counts`() {
        assertEquals(45 * 60, StationDownloads.lengthOrGuess(0))
        assertTrue(StationDownloads.guessBytes(0) > 0)
        assertEquals(listOf(17, 50, 85), listOf(1, 3, 5).map { StationDownloads.hoursIn(it * gb) })
    }

    private val now = 1_000L * 24 * 60 * 60 * 1000
    private val hourMs = 60 * 60 * 1000L

    private fun saved(id: String, played: Long? = null, wanted: Long = now, inUse: Boolean = false, bytes: Long = gb, pointless: Boolean = false) =
        StationSaved(id, bytes, played?.let { now - it * hourMs }, wanted, inUse, pointless)

    private fun removed(vararg saved: StationSaved, wanted: Set<String> = emptySet(), limit: Long? = null, new: Long = 0L) =
        StationDownloads.toRemove(saved.toList(), wanted, limit, now, new)

    @Test
    fun `finished episodes go after a day`() {
        assertEquals(setOf("old"), removed(saved("old", played = 25), saved("new", played = 23)))
    }

    @Test
    fun `episodes that aren't coming up go after three days`() {
        assertEquals(
            setOf("old"),
            removed(
                saved("old", wanted = now - 73 * hourMs),
                saved("recent", wanted = now - 71 * hourMs),
                saved("coming", wanted = now - 200 * hourMs),
                wanted = setOf("coming")
            )
        )
    }

    @Test
    fun `what a deleted station is still downloading stops right away`() {
        val saved = saved("saved")
        assertEquals(setOf("running"), removed(saved, saved("running", pointless = true)))
        // Another station waits for it, or it's playing.
        assertTrue(removed(saved("shared", pointless = true), wanted = setOf("shared")).isEmpty())
        assertTrue(removed(saved("playing", inUse = true, pointless = true)).isEmpty())
    }

    @Test
    fun `nothing in use is ever removed`() {
        val used = saved("used", played = 100, wanted = 0, inUse = true)
        assertTrue(removed(used).isEmpty())
        assertTrue(removed(used, limit = 1L).isEmpty())
    }

    @Test
    fun `a lower limit removes only what isn't coming up, finished ones first`() {
        val list = arrayOf(
            saved("coming"), saved("left", wanted = now - hourMs), saved("done", played = 1), saved("earlier", wanted = now - 5 * hourMs)
        )
        assertEquals(setOf("done"), removed(*list, wanted = setOf("coming"), limit = 3 * gb))
        assertEquals(setOf("done", "earlier"), removed(*list, wanted = setOf("coming"), limit = 2 * gb))
        assertEquals(setOf("done", "earlier", "left"), removed(*list, wanted = setOf("coming"), limit = 1L))
        assertTrue(removed(*list, wanted = setOf("coming"), limit = null).isEmpty())
    }

    @Test
    fun `leftovers make room for what's coming up`() {
        val list = arrayOf(saved("coming"), saved("left", wanted = now - hourMs))
        assertTrue(removed(*list, wanted = setOf("coming", "next"), limit = 3 * gb, new = gb).isEmpty())
        assertEquals(setOf("left"), removed(*list, wanted = setOf("coming", "next"), limit = 2 * gb, new = gb))
    }

    @Test
    fun `asking for an episode yourself makes it yours`() {
        val station = DownloadStarter.station("a")
        assertEquals("a", DownloadStarter.stationId(station))
        assertEquals(DownloadStarter.YOU, DownloadStarter.owner(station, DownloadStarter.YOU))
        assertEquals(DownloadStarter.SHOW, DownloadStarter.owner(station, DownloadStarter.SHOW))
        assertEquals(DownloadStarter.QUEUE, DownloadStarter.owner(null, DownloadStarter.QUEUE))
        // A station never takes over what's already there.
        for (current in listOf(DownloadStarter.YOU, DownloadStarter.SHOW, DownloadStarter.QUEUE, DownloadStarter.station("b"))) {
            assertEquals(current, DownloadStarter.owner(current, station))
        }
    }

    @Test
    fun `only downloads nobody picked leave the last hours alone`() {
        assertTrue(DownloadStarter.isBackground(DownloadStarter.station("a")))
        assertTrue(DownloadStarter.isBackground(DownloadStarter.SHOW))
        assertFalse(DownloadStarter.isBackground(DownloadStarter.QUEUE))
        assertFalse(DownloadStarter.isBackground(DownloadStarter.YOU))
    }
}
