package app.hushpod.local

import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastEpisodePlayStateModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.SerializedPacing
import app.hushpod.api.db.model.StationMode
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.ui.local.LocalStationCue
import app.hushpod.ui.local.localStationCue
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPlaybackRulesTest {
    private val book = LocalAudio.ORIGIN_PREFIX + "book"
    private val now = 1_790_000_000_000L
    private val dayStart = now - 6 * 3_600_000L

    private fun part(n: Int, played: Boolean = false, at: Int = 0, heardAgoHours: Int? = null, origin: String = book) =
        PodcastEpisodeBundle(
            episode = PodcastEpisodeModel(
                id = "$origin:$n", guid = "$n", origin = origin, link = "", title = "Part $n", description = "",
                imageUrl = null, author = "", podcastTitle = "Book", imageSeedColor = 0, audioUrl = "content://$n",
                pubDate = if (origin == book) n.toLong() else now / 1_000L - 3_600L, duration = 1_200
            ),
            playState = PodcastEpisodePlayStateModel(
                episodeId = "$origin:$n", state = at, played = played,
                lastUpdate = heardAgoHours?.let { (now - it * 3_600_000L) / 1_000L } ?: 0L
            )
        )

    private fun List<PodcastEpisodeBundle>.ids() = map { it.episode.guid }
    private fun id(n: Int) = "$book:$n"

    @Test
    fun `up next goes on from the listener's place, past what is playing or queued`() {
        val parts = listOf(part(1), part(2, played = true), part(3), part(4), part(5))
        assertEquals("3", BookPlace.next(parts, id(2), null, emptyList())?.episode?.guid)
        assertEquals("5", BookPlace.next(parts, id(3), id(3), listOf(id(4)))?.episode?.guid)
        assertNull(BookPlace.next(parts, id(5), id(5), emptyList()))
        assertNull(BookPlace.next(parts, "elsewhere", null, emptyList()))
    }

    @Test
    fun `continue goes to the part heard last, then to the one after it`() {
        val inTheMiddle = listOf(part(1, played = true, at = 1_200, heardAgoHours = 5), part(2, at = 60, heardAgoHours = 1), part(3))
        assertEquals("2", BookPlace.resume(inTheMiddle)?.episode?.guid)
        val skippedOne = listOf(part(1), part(2, played = true, at = 1_200, heardAgoHours = 1), part(3))
        assertEquals("3", BookPlace.resume(skippedOne)?.episode?.guid)
        assertEquals("1", BookPlace.resume(skippedOne.take(2))?.episode?.guid)
        assertEquals("1", BookPlace.resume(listOf(part(1), part(2)))?.episode?.guid)
        assertNull(BookPlace.resume(listOf(part(1, played = true))))
    }

    private fun candidates(parts: List<PodcastEpisodeBundle>, all: Boolean = false, onAir: Boolean = false, dismissed: Set<String> = emptySet()) =
        StationSelectionEngine.localCandidates(parts, all, onAir, dismissed, dayStart).ids()

    @Test
    fun `one part a day`() {
        assertEquals(listOf("1"), candidates(listOf(part(3), part(1), part(2))))
        assertEquals(listOf("2"), candidates(listOf(part(1, played = true, at = 1_200, heardAgoHours = 20), part(2))))
        val heardToday = listOf(part(1, played = true, at = 1_200, heardAgoHours = 1), part(2))
        assertTrue(candidates(heardToday).isEmpty())
        assertTrue(candidates(listOf(part(1), part(2)), onAir = true).isEmpty())
        // Marking parts as played to catch up isn't listening to one.
        assertEquals(listOf("2"), candidates(listOf(part(1, played = true, heardAgoHours = 1), part(2))))
        // Skipping today's part doesn't bring tomorrow's forward.
        assertTrue(candidates(listOf(part(1), part(2)), dismissed = setOf(id(1))).isEmpty())
    }

    @Test
    fun `all in order`() {
        val parts = listOf(part(3), part(1, played = true, at = 1_200, heardAgoHours = 1), part(2))
        assertEquals(listOf("2", "3"), candidates(parts, all = true))
        assertEquals(listOf("3"), candidates(parts, all = true, dismissed = setOf(id(2))))
    }

    private fun pod(origin: String) = PodcastModel(
        origin = origin, link = "", title = origin, description = "", author = "", imageUrl = "",
        imageSeedColor = 0, languageCode = "en", fileSize = 0L
    )

    private fun lineup(station: StationModel, bleeped: Set<String> = emptySet()): List<String> {
        val feed = "https://example.com/feed"
        val shows = if (station.scopeEnum == StationScope.ALL_SHOWS) emptyList() else listOf(book, feed).mapIndexed { i, o ->
            StationShowModel(stationId = station.id, origin = o, priorityRank = i, serializedPacing = SerializedPacing.ONE_PER_CYCLE.dbValue)
        }
        return StationSelectionEngine.buildLineup(
            details = StationWithDetails(station = station, shows = shows),
            subscribedPodcasts = listOf(pod(book), pod(feed)),
            episodesByOrigin = mapOf(book to listOf(part(1), part(2)), feed to listOf(part(9, origin = feed))),
            nowMs = now,
            bleepedOrigins = bleeped,
            zoneId = ZoneId.of("UTC")
        ).primaryItems.map { it.bundle.episode.guid }
    }

    @Test
    fun `a station plays a book only when it was picked, and a family-friendly one only with bleeps`() {
        val picked = StationModel(
            id = "s", name = "S", scope = StationScope.SELECTED_SHOWS.dbValue, mode = StationMode.MY_ORDER.dbValue, holdUntilClean = false
        )
        assertEquals(setOf("1", "9"), lineup(picked).toSet())
        assertEquals(listOf("9"), lineup(picked.copy(holdUntilClean = true)))
        assertEquals(setOf("1", "9"), lineup(picked.copy(holdUntilClean = true), bleeped = setOf(book)).toSet())
        assertEquals(listOf("9"), lineup(picked.copy(scope = StationScope.ALL_SHOWS.dbValue, mode = StationMode.NEWEST_FIRST.dbValue)))
    }

    @Test
    fun `the station editor says why a book has nothing to play`() {
        val heard = part(1, played = true, at = 1_200, heardAgoHours = 1)
        assertEquals(LocalStationCue.SKIPPED, localStationCue(true, true, true, listOf(part(1))))
        assertEquals(LocalStationCue.NEXT, localStationCue(true, false, true, listOf(part(1))))
        assertEquals(LocalStationCue.TODAY_DONE, localStationCue(false, false, true, listOf(heard, part(2))))
        assertEquals(LocalStationCue.FINISHED, localStationCue(false, false, true, listOf(heard)))
    }

    @Test
    fun `only folder shows and their files count as local`() {
        assertTrue(LocalAudio.isLocal(book) && LocalAudio.isLocal(id(1)))
        assertFalse(LocalAudio.isLocal("https://example.com/feed") || LocalAudio.isLocal(null))
        assertEquals(5_000L, LocalAudio.nearEndMs(id(1)))
        assertEquals(90_000L, LocalAudio.nearEndMs("https://example.com/feed:1"))
    }
}
