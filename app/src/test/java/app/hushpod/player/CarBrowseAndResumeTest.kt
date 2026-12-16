package app.hushpod.player

import androidx.media3.session.CommandButton
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.car.CarIds
import app.hushpod.background.car.CarResume
import app.hushpod.background.car.CarSections
import app.hushpod.background.car.CarSpeedIcon
import app.hushpod.background.car.CarStrings
import app.hushpod.background.car.CarText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android Auto: episode rows inside stations, Up Next while a station plays, resuming, the Speed icon. */
class CarBrowseAndResumeTest {

    // ---- episode ids ----

    @Test
    fun `a plain episode id has no channel`() {
        assertEquals(CarIds.EpisodeRef("abc", null), CarIds.parseEpisode("episode:abc"))
        assertEquals("abc", CarIds.episodeIdOf("episode:abc"))
    }

    @Test
    fun `a row inside a station or playlist keeps its channel`() {
        val stationRow = CarIds.channelEpisode(CarIds.station("6f1c-uuid"), "ep1")
        assertEquals("station:6f1c-uuid/episode:ep1", stationRow)
        assertEquals(CarIds.EpisodeRef("ep1", "station:6f1c-uuid"), CarIds.parseEpisode(stationRow))
        assertEquals("ep1", CarIds.episodeIdOf(stationRow))

        val listRow = CarIds.channelEpisode(CarIds.playlist(-2), "ep2")
        assertEquals(CarIds.EpisodeRef("ep2", "list:-2"), CarIds.parseEpisode(listRow))
        assertEquals(ActivePlaybackSource.Playlist(-2), CarIds.channelSource("list:-2"))
    }

    @Test
    fun `an episode id with a slash stays whole`() {
        assertEquals("a/b:c", CarIds.episodeIdOf("station:s1/episode:a/b:c"))
    }

    @Test
    fun `other ids are not episodes`() {
        assertNull(CarIds.parseEpisode("station:s1"))
        assertNull(CarIds.parseEpisode("list:4"))
        assertNull(CarIds.parseEpisode("podcast:https://feed"))
        assertNull(CarIds.parseEpisode("channel:up_next"))
        assertNull(CarIds.parseEpisode("episode:"))
        assertNull(CarIds.parseEpisode("station:s1/episode:"))
        assertNull(CarIds.parseEpisode("station:/episode:e"))
        assertNull(CarIds.parseEpisode("list:x/episode:e"))
    }

    @Test
    fun `channel lists are told apart from their rows`() {
        assertEquals(ActivePlaybackSource.Station("s1"), CarIds.channelSource("station:s1"))
        assertEquals(ActivePlaybackSource.Playlist(4), CarIds.channelSource("list:4"))
        assertNull(CarIds.channelSource("station:s1/episode:e"))
        assertNull(CarIds.channelSource("list:4/episode:e"))
        assertNull(CarIds.channelSource("list:x"))
        assertNull(CarIds.channelSource("station:"))
        assertTrue(CarIds.isChannelList("station:s1"))
        assertFalse(CarIds.isChannelList("station:s1/episode:e"))
        assertFalse(CarIds.isChannelList("episode:e"))
    }

    @Test
    fun `each source has its car list`() {
        assertEquals(CarIds.CHANNEL_UP_NEXT, CarIds.channel(ActivePlaybackSource.UpNext))
        assertEquals("station:s1", CarIds.channel(ActivePlaybackSource.Station("s1")))
        assertEquals("list:4", CarIds.channel(ActivePlaybackSource.Playlist(4)))
    }

    // ---- Up Next ----

    @Test
    fun `while Up Next plays, its episode is now playing`() {
        val pick = CarSections.upNextPick(
            upNextActive = true,
            playerEpisodeId = "cur",
            queuedIds = listOf("q1", "q2"),
            lastUpNextEpisodeId = null
        )
        assertEquals("cur", pick.nowPlayingId)
        assertEquals(listOf("q1", "q2"), pick.queuedIds)
    }

    @Test
    fun `while a station plays, Up Next starts with the episode left partway`() {
        val pick = CarSections.upNextPick(
            upNextActive = false,
            playerEpisodeId = "station-episode",
            queuedIds = listOf("q1", "left", "q2"),
            lastUpNextEpisodeId = "left"
        )
        assertNull(pick.nowPlayingId)
        assertEquals(listOf("left", "q1", "q2"), pick.queuedIds)
    }

    @Test
    fun `while a station plays with nothing left partway, Up Next is the saved queue`() {
        val pick = CarSections.upNextPick(
            upNextActive = false,
            playerEpisodeId = "station-episode",
            queuedIds = listOf("q1"),
            lastUpNextEpisodeId = null
        )
        assertNull(pick.nowPlayingId)
        assertEquals(listOf("q1"), pick.queuedIds)
    }

    @Test
    fun `after a cold start Up Next starts with the episode left partway, not the next queued`() {
        val pick = CarSections.upNextPick(
            upNextActive = true,
            playerEpisodeId = null,
            queuedIds = listOf("q1", "q2"),
            lastUpNextEpisodeId = "left"
        )
        assertNull(pick.nowPlayingId)
        assertEquals(listOf("left", "q1", "q2"), pick.queuedIds)
    }

    // ---- tab order ----

    @Test
    fun `tabs follow the saved order and keep unknown ones at the end`() {
        val tabs = listOf("primary", "new", "podcasts", "downloads")
        assertEquals(listOf("podcasts", "primary", "new", "downloads"), CarSections.orderTabs(tabs, listOf("podcasts", "primary")) { it })
        assertEquals(tabs, CarSections.orderTabs(tabs, emptyList()) { it })
    }

    @Test
    fun `a saved tab order keeps known keys once and adds the missing ones`() {
        assertEquals(listOf("downloads", "primary", "new", "podcasts"), app.hushpod.CarTabKeys.parse("downloads, bogus,downloads"))
        assertEquals(app.hushpod.CarTabKeys.DEFAULT, app.hushpod.CarTabKeys.parse(""))
    }

    @Test
    fun `a short host still drops Downloads then New, wherever they were moved`() {
        val ordered = CarSections.orderTabs(
            listOf(CarIds.TAB_STATIONS, CarIds.TAB_NEW, CarIds.TAB_PODCASTS, CarIds.TAB_DOWNLOADS),
            listOf(CarIds.TAB_DOWNLOADS, CarIds.TAB_PODCASTS, CarIds.TAB_STATIONS, CarIds.TAB_NEW)
        ) { it }
        assertEquals(listOf(CarIds.TAB_PODCASTS, CarIds.TAB_STATIONS, CarIds.TAB_NEW), CarSections.tabsWithin(ordered, 3) { it })
    }

    // ---- resuming ----

    @Test
    fun `resume skips a finished episode`() {
        assertEquals(
            listOf("q1", "q2"),
            CarResume.upNextOrder(CarResume.LastPlayed("done", played = true), listOf("q1", "q2"))
        )
        assertEquals(listOf("q1"), CarResume.upNextOrder(CarResume.LastPlayed("q1", played = true), listOf("q1")))
    }

    @Test
    fun `resume starts with an unfinished episode, once`() {
        assertEquals(
            listOf("half", "q1", "q2"),
            CarResume.upNextOrder(CarResume.LastPlayed("half", played = false), listOf("q1", "half", "q2"))
        )
        assertEquals(listOf("q1"), CarResume.upNextOrder(null, listOf("q1")))
        assertTrue(CarResume.upNextOrder(CarResume.LastPlayed("done", played = true), emptyList()).isEmpty())
    }

    @Test
    fun `resume position is the saved place unless finished`() {
        assertEquals(754_000L, CarResume.startPositionMs(754, played = false))
        assertEquals(0L, CarResume.startPositionMs(754, played = true))
        assertEquals(0L, CarResume.startPositionMs(null, played = false))
    }

    // ---- Speed button ----

    @Test
    fun `speeds Media3 draws use its icons`() {
        assertEquals(CommandButton.ICON_PLAYBACK_SPEED_0_5, CarSpeedIcon.media3Icon(0.5f))
        assertEquals(CommandButton.ICON_PLAYBACK_SPEED_0_8, CarSpeedIcon.media3Icon(0.8f))
        assertEquals(CommandButton.ICON_PLAYBACK_SPEED_1_0, CarSpeedIcon.media3Icon(1.0f))
        assertEquals(CommandButton.ICON_PLAYBACK_SPEED_1_2, CarSpeedIcon.media3Icon(1.2f))
        assertEquals(CommandButton.ICON_PLAYBACK_SPEED_1_5, CarSpeedIcon.media3Icon(1.5f))
        assertEquals(CommandButton.ICON_PLAYBACK_SPEED_1_8, CarSpeedIcon.media3Icon(1.8f))
        assertEquals(CommandButton.ICON_PLAYBACK_SPEED_2_0, CarSpeedIcon.media3Icon(2.0f))
    }

    @Test
    fun `other speeds have no Media3 icon`() {
        assertNull(CarSpeedIcon.media3Icon(1.25f))
        assertNull(CarSpeedIcon.media3Icon(1.75f))
        assertNull(CarSpeedIcon.media3Icon(0.75f))
        assertNull(CarSpeedIcon.media3Icon(3.0f))
    }

    // ---- translated durations ----

    @Test
    fun `durations use the strings given`() {
        val de = CarStrings(
            episodeNumber = "F. %1\$d",
            timeLeft = "noch %1\$s",
            played = "Gehört",
            adUntil = "%1\$s · bis %2\$s",
            adSkipped = "%1\$s übersprungen (%2\$s)",
            durationHoursMinutes = "%1\$d Std %2\$d Min",
            durationHours = "%1\$d Std",
            durationMinutes = "%1\$d Min"
        )
        assertEquals("1 Std 3 Min", CarText.shortDuration(3780, de))
        assertEquals("2 Std", CarText.shortDuration(7200, de))
        assertEquals("42 Min", CarText.shortDuration(2520, de))
        assertEquals("1h 3m", CarText.shortDuration(3780))
    }
}
