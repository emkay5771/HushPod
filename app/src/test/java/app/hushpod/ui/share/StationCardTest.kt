package app.hushpod.ui.share

import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.StationPortabilityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationCardTest {
    private fun podcast(name: String, privateFeed: Boolean = false) = PodcastModel(
        origin = "https://example.com/$name", link = "", title = name, description = "", author = "",
        imageUrl = "https://example.com/$name.png", imageSeedColor = 0, languageCode = "en", fileSize = 0L,
        feedUrl = "https://example.com/$name", isPrivateFeed = privateFeed
    )

    private fun content(scope: StationScope, podcasts: List<PodcastModel>): StationCardContent {
        val details = StationWithDetails(
            station = StationModel(id = "s", name = " Morning ", scope = scope.dbValue),
            shows = if (scope == StationScope.ALL_SHOWS) emptyList() else podcasts.mapIndexed { index, it ->
                StationShowModel(stationId = "s", origin = it.origin, priorityRank = index)
            }
        )
        val payload = StationPortabilityManager.exportStation(details, podcasts.associateBy { it.origin }).payload
        return stationCardContent(payload, scope)
    }

    @Test
    fun privateFeedsNeverReachThePicture() {
        val card = content(StationScope.SELECTED_SHOWS, listOf(podcast("Members", privateFeed = true), podcast("Open")))
        assertEquals(listOf("Open" to "https://example.com/Open.png"), card.covers)
        assertEquals(1, card.podcastCount)
        assertEquals("Morning", card.name)
    }

    @Test
    fun aStationOfOnlyPrivateFeedsHasNoCovers() {
        val card = content(StationScope.SELECTED_SHOWS, listOf(podcast("Members", privateFeed = true)))
        assertTrue(card.covers.isEmpty())
        assertEquals(0, card.podcastCount)
    }

    @Test
    fun atMostFiveCoversButTheRealCount() {
        val card = content(StationScope.SELECTED_SHOWS, (1..7).map { podcast("P$it") })
        assertEquals(listOf("P1", "P2", "P3", "P4", "P5"), card.covers.map { it.first })
        assertEquals(7, card.podcastCount)
    }

    @Test
    fun aStationOfEveryPodcastShowsNoCovers() {
        assertTrue(content(StationScope.ALL_SHOWS, listOf(podcast("A"), podcast("B"))).covers.isEmpty())
    }

    @Test
    fun textIsReadableOnEveryStationColor() {
        for (hex in listOf("#D0BCFF", "#8FD8F5", "#FFB783", "#FFFFFF", "#000000", "#808080", "#0000FF", "#FFFF00", "broken")) {
            val colors = stationCardColors(hex)
            assertTrue(hex, ScannerPalette.contrastRatio(colors.text, colors.background) >= 7.0)
            assertTrue(hex, ScannerPalette.contrastRatio(colors.accent, colors.background) >= 4.5)
        }
        assertFalse(stationCardColors("#8FD8F5").background == stationCardColors("#FFB783").background)
    }
}
