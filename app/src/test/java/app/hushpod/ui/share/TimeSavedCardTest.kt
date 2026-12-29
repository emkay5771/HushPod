package app.hushpod.ui.share

import app.hushpod.api.db.model.PodcastModel
import app.hushpod.automute.storage.ReclaimedMoment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId

class TimeSavedCardTest {
    private val newYork = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 12, 29)

    private fun month(year: Int, month: Int) = TimeSavedPeriod.Month(YearMonth.of(year, month))

    private fun skip(at: String, ms: Long, podcast: String = "a", episode: String = "e", zone: ZoneId = newYork) =
        ReclaimedMoment(LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli(), ms, podcast, episode)

    private fun podcast(origin: String, privateFeed: Boolean = false) = PodcastModel(
        origin = origin, link = "", title = "Title of $origin", description = "", author = "",
        imageUrl = "https://example.com/cover.png", imageSeedColor = 0, languageCode = "en", fileSize = 0L,
        feedUrl = origin, isPrivateFeed = privateFeed
    )

    @Test
    fun monthsHaveOneBarForEachDay() {
        assertEquals(31, month(2026, 12).barCount)
        assertEquals(28, month(2026, 2).barCount)
        assertEquals(29, month(2028, 2).barCount)
        assertEquals(12, TimeSavedPeriod.WholeYear(Year.of(2026)).barCount)
    }

    @Test
    fun monthsWithAClockChangeAreAnHourShorterOrLonger() {
        val hour = 3_600_000L
        assertEquals(31 * 24 * hour - hour, month(2026, 3).endMs(newYork) - month(2026, 3).startMs(newYork))
        assertEquals(30 * 24 * hour + hour, month(2026, 11).endMs(newYork) - month(2026, 11).startMs(newYork))
        assertEquals(month(2026, 4).startMs(newYork), month(2026, 3).endMs(newYork))
    }

    @Test
    fun timeAroundMidnightCountsForThePhonesOwnDay() {
        val summary = summarizeTimeSaved(
            month(2026, 3),
            listOf(
                skip("2026-02-28T23:59:59", 1),
                skip("2026-03-01T00:00:00", 2),
                // The clock change on March 8, on both sides of the missing hour.
                skip("2026-03-07T23:59:59", 4),
                skip("2026-03-08T01:59:59", 8),
                skip("2026-03-08T23:59:59", 16),
                skip("2026-03-31T23:59:59", 32),
                skip("2026-04-01T00:00:00", 64)
            ),
            newYork, today
        )
        assertEquals(31, summary.bars.size)
        assertEquals(2L, summary.bars[0])
        assertEquals(4L, summary.bars[6])
        assertEquals(24L, summary.bars[7])
        assertEquals(32L, summary.bars[30])
        assertEquals(62L, summary.totalMs)
    }

    @Test
    fun theSameMomentCanBeAnotherDayInAnotherTimeZone() {
        val moment = skip("2026-12-31T20:00:00", 5)
        assertEquals(5L, summarizeTimeSaved(month(2026, 12), listOf(moment), newYork, today).totalMs)
        val berlin = ZoneId.of("Europe/Berlin")
        assertEquals(0L, summarizeTimeSaved(month(2026, 12), listOf(moment), berlin, today).totalMs)
        assertEquals(5L, summarizeTimeSaved(month(2027, 1), listOf(moment), berlin, today).totalMs)
    }

    @Test
    fun aYearHasOneBarForEachMonth() {
        val summary = summarizeTimeSaved(
            TimeSavedPeriod.WholeYear(Year.of(2025)),
            listOf(skip("2025-01-01T00:00:00", 1), skip("2025-02-28T12:00:00", 2), skip("2025-12-31T23:59:59", 4)),
            newYork, today
        )
        assertEquals(listOf(1L, 2L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 4L), summary.bars)
    }

    @Test
    fun daysThatHaventComeYetAreNotQuietDays() {
        val now = summarizeTimeSaved(month(2026, 12), listOf(skip("2026-12-03T10:00:00", 9)), newYork, today)
        assertEquals(29, now.bars.size)
        val past = summarizeTimeSaved(month(2026, 11), listOf(skip("2026-11-03T10:00:00", 9)), newYork, today)
        assertEquals(30, past.bars.size)
    }

    @Test
    fun anEmptyMonthHasNoTimeAndNoPodcasts() {
        val summary = summarizeTimeSaved(month(2026, 10), emptyList(), newYork, today)
        assertEquals(0L, summary.totalMs)
        assertTrue(summary.bars.all { it == 0L })
        assertTrue(summary.podcasts.isEmpty())
        assertEquals(0, moreEpisodes(summary.totalMs, emptyList()))
    }

    @Test
    fun podcastsAreInOrderOfTimeSaved() {
        val summary = summarizeTimeSaved(
            month(2026, 12),
            listOf(
                skip("2026-12-01T10:00:00", 5, "a", "1"),
                skip("2026-12-02T10:00:00", 9, "b", "2"),
                skip("2026-12-03T10:00:00", 6, "a", "1"),
                skip("2026-12-04T10:00:00", 3, "", "3")
            ),
            newYork, today
        )
        assertEquals(listOf("a", "b"), summary.podcasts)
        assertEquals(setOf("1", "2", "3"), summary.episodeIds)
    }

    @Test
    fun privateFeedsAreLeftOut() {
        val open = podcast("https://example.com/feed")
        val marked = podcast("https://example.com/members", privateFeed = true)
        val login = podcast("https://me:secret@example.com/feed")
        val result = podcastsForCard(
            listOf(marked.origin, open.origin, login.origin, "https://example.com/gone"),
            listOf(open, marked, login)
        )
        assertEquals(listOf(open), result.shown)
        // The most time came from a private feed, so the card can't say it came from the next one.
        assertNull(result.top)
    }

    @Test
    fun atMostThreeCovers() {
        val all = (1..5).map { podcast("https://example.com/$it") }
        val result = podcastsForCard(all.map { it.origin }, all)
        assertEquals(all.take(3), result.shown)
        assertEquals(all.first(), result.top)
    }

    @Test
    fun moreEpisodesUsesTheLengthOfRealEpisodes() {
        val fourHours = 4 * 3_600_000L
        assertEquals(8, moreEpisodes(fourHours, listOf(1500, 2100, 0)))
        assertEquals(0, moreEpisodes(60_000L, listOf(1800)))
        assertEquals(0, moreEpisodes(fourHours, listOf(0)))
    }

    @Test
    fun theBigNumberLeavesOutEmptyParts() {
        fun parts(ms: Long) = timeParts(ms, "h", "m", "s").joinToString(" ") { it.first + it.second }
        assertEquals("4h 12m", parts((4 * 60 + 12) * 60_000L))
        assertEquals("3h", parts(3 * 3_600_000L))
        assertEquals("12m", parts(12 * 60_000L + 40_000L))
        assertEquals("45s", parts(45_000L))
    }
}
