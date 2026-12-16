package app.hushpod.scanner

import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastEpisodePlayStateModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ScannerSkipReturnAndWaitHintTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val today: LocalDate = LocalDate.of(2026, 12, 15)

    private fun at(time: String, date: LocalDate = today): Long =
        ZonedDateTime.of(date, LocalTime.parse(time), zone).toInstant().toEpochMilli()

    // ---- When a skip ends (the station's next day start) ----

    @Test
    fun midnightStation_returnsTomorrow() {
        val ret = SkipReturn.at(at("15:00"), dayStartHour = 0, zoneId = zone)
        assertEquals(0, ret.hour)
        assertTrue(ret.isMidnight)
        assertTrue(ret.isTomorrow)
    }

    @Test
    fun fivePmStation_beforeFive_returnsLaterToday() {
        val ret = SkipReturn.at(at("10:00"), dayStartHour = 17, zoneId = zone)
        assertEquals(17, ret.hour)
        assertFalse(ret.isMidnight)
        assertFalse(ret.isTomorrow)
    }

    @Test
    fun fivePmStation_afterFive_returnsTomorrow() {
        val ret = SkipReturn.at(at("18:30"), dayStartHour = 17, zoneId = zone)
        assertEquals(17, ret.hour)
        assertTrue(ret.isTomorrow)
    }

    @Test
    fun fourAmStation_atTwoAm_returnsLaterToday() {
        val ret = SkipReturn.at(at("02:00"), dayStartHour = 4, zoneId = zone)
        assertEquals(4, ret.hour)
        assertFalse(ret.isTomorrow)
    }

    // ---- "New around 8 AM" ----

    private fun model(id: String, pubDateMs: Long, origin: String = "daily") = PodcastEpisodeModel(
        id = id,
        guid = id,
        origin = origin,
        link = "https://example.com/$id",
        title = "Episode $id",
        description = "",
        imageUrl = null,
        author = "Host",
        podcastTitle = origin,
        imageSeedColor = 0,
        audioUrl = "https://example.com/$id.mp3",
        // Stored in seconds, like the feed parser does.
        pubDate = pubDateMs / 1000L,
        duration = 1500
    )

    /** One episode a day at [time] for the 10 days before today (yesterday first). */
    private fun dailyHistory(time: String): List<PodcastEpisodeModel> =
        (1..10).map { daysAgo -> model("d$daysAgo", at(time, today.minusDays(daysAgo.toLong()))) }

    @Test
    fun dailyShow_beforeItsUsualTime_givesTheTime() {
        val history = dailyHistory("08:00")
        val yesterday = history.first()
        assertEquals(
            LocalTime.of(8, 0),
            ShowTypeClassifier.estimateUpcomingDropTime(yesterday, history, at("06:00"), zone)
        )
    }

    @Test
    fun dailyShow_afterItsUsualTime_givesNothing() {
        val history = dailyHistory("08:00")
        assertNull(ShowTypeClassifier.estimateUpcomingDropTime(history.first(), history, at("09:00"), zone))
    }

    @Test
    fun roundedTimeAlreadyPassed_givesNothing() {
        // Median 8:07 rounds to 8:00, which has passed at 8:05.
        val history = dailyHistory("08:07")
        assertNull(ShowTypeClassifier.estimateUpcomingDropTime(history.first(), history, at("08:05"), zone))
    }

    @Test
    fun timeRoundingPastMidnight_givesNothing() {
        // 23:53 rounds to midnight, which is tomorrow.
        val history = dailyHistory("23:53")
        assertNull(ShowTypeClassifier.estimateUpcomingDropTime(history.first(), history, at("20:00"), zone))
    }

    @Test
    fun episodeAlreadyOutToday_givesNothing() {
        val history = listOf(model("t", at("05:00"))) + dailyHistory("08:00")
        assertNull(ShowTypeClassifier.estimateUpcomingDropTime(history[1], history, at("06:00"), zone))
    }

    // ---- The lineup judges the schedule from history, not just what's unplayed ----

    private fun bundle(m: PodcastEpisodeModel, played: Boolean) = PodcastEpisodeBundle(
        episode = m,
        playState = PodcastEpisodePlayStateModel(episodeId = m.id, state = 0, played = played, lastUpdate = 0L)
    )

    private val dailyPod = PodcastModel(
        origin = "daily",
        link = "https://example.com/daily",
        title = "Daily News",
        description = "",
        author = "Host",
        imageUrl = "https://example.com/daily.png",
        imageSeedColor = 0,
        languageCode = "en",
        fileSize = 0L,
        feedUrl = "https://example.com/daily/rss.xml"
    )

    private fun lineupFor(withHistory: Boolean): StationLineupResult {
        val history = dailyHistory("08:00")
        // A listener who keeps up: only yesterday's episode is left unplayed.
        val unplayed = listOf(bundle(history.first(), played = false))
        val station = StationModel(id = "s", name = "Morning", scope = StationScope.ALL_SHOWS.dbValue)
        return StationSelectionEngine.buildLineup(
            details = StationWithDetails(station = station, shows = emptyList()),
            subscribedPodcasts = listOf(dailyPod),
            episodesByOrigin = mapOf("daily" to unplayed),
            historyByOrigin = if (withHistory) mapOf("daily" to history) else emptyMap(),
            nowMs = at("06:00"),
            zoneId = zone
        )
    }

    @Test
    fun keptUpListener_stillSeesNewAround() {
        val item = lineupFor(withHistory = true).allPlayableItems.first { it.bundle.episode.id == "d1" }
        assertEquals(LocalTime.of(8, 0), item.expectedNewAt)
    }

    @Test
    fun withoutHistory_oneUnplayedEpisodeCannotShowASchedule() {
        val item = lineupFor(withHistory = false).allPlayableItems.first { it.bundle.episode.id == "d1" }
        assertNull(item.expectedNewAt)
    }
}
