package app.hushpod.scanner

import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastEpisodePlayStateModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.SerializedPacing
import app.hushpod.api.db.model.ShowOrderingOverride
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationMode
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationRecencyFilter
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.ProfanityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerPhase1RegressionTest {

    private fun pod(origin: String, title: String = origin, itunesType: String = "") = PodcastModel(
        origin = origin,
        link = "https://example.com/$origin",
        title = title,
        description = "",
        author = "Host",
        imageUrl = "https://example.com/$origin.png",
        imageSeedColor = 0,
        languageCode = "en",
        fileSize = 0L,
        feedUrl = "https://example.com/$origin/rss.xml",
        itunesType = itunesType
    )

    private fun ep(
        id: String,
        origin: String,
        title: String,
        pubDate: Long,
        duration: Int = 1200,
        season: Int? = null,
        epNum: Int? = null,
        played: Boolean = false,
        lastUpdate: Long = 0L
    ): PodcastEpisodeBundle = PodcastEpisodeBundle(
        episode = PodcastEpisodeModel(
            id = id,
            guid = id,
            origin = origin,
            link = "https://example.com/$id",
            title = title,
            description = "",
            imageUrl = null,
            author = "Host",
            podcastTitle = origin,
            imageSeedColor = 0,
            audioUrl = "https://example.com/$id.mp3",
            pubDate = pubDate,
            duration = duration,
            season = season,
            episodeNumber = epNum
        ),
        playState = PodcastEpisodePlayStateModel(
            episodeId = id,
            state = 0,
            played = played,
            lastUpdate = lastUpdate
        )
    )

    @Test
    fun newestFirst_isTransitiveAcrossMixedMultiPartAndSingleEpisodes() {
        val now = 1_700_000_000_000L
        val pods = (1..42).map { pod("p$it", "Show $it") }
        val epMap = HashMap<String, List<PodcastEpisodeBundle>>()
        for (i in 1..42) {
            val list = ArrayList<PodcastEpisodeBundle>()
            for (j in 1..4) {
                val title = when (j) {
                    1 -> "Arc A Part 1"
                    2 -> "Arc A Part 2"
                    3 -> "Arc A Part 3"
                    else -> "Standalone $i-$j"
                }
                list += ep(
                    id = "ep_${i}_$j",
                    origin = "p$i",
                    title = title,
                    pubDate = now - (i * 100L + j * 10L) * 60_000L
                )
            }
            epMap["p$i"] = list
        }

        val st = StationModel(
            id = "s1",
            name = "Mixed",
            scope = StationScope.ALL_SHOWS.dbValue,
            mode = StationMode.NEWEST_FIRST.dbValue
        )
        // Would throw IllegalArgumentException if comparator violated transitivity
        val lineup = StationSelectionEngine.buildLineup(
            details = StationWithDetails(station = st, shows = emptyList()),
            subscribedPodcasts = pods,
            episodesByOrigin = epMap,
            nowMs = now
        )
        assertTrue(lineup.primaryItems.size >= 40)
    }

    @Test
    fun pubDateStoredInSeconds_isReadAsMilliseconds() {
        // podcastEpisode.pubDate holds epoch SECONDS (parsePubDate returns epochSecond).
        val now = 1_765_700_000_000L
        val twoHoursAgoSec = (now - 2L * 3_600_000L) / 1000L
        val tenDaysAgoSec = (now - 10L * 86_400_000L) / 1000L
        val pods = listOf(pod("p1"))
        val epMap = mapOf(
            "p1" to listOf(
                ep("fresh", "p1", "Today's episode", twoHoursAgoSec),
                ep("old", "p1", "Older episode", tenDaysAgoSec)
            )
        )
        val st = StationModel(
            id = "s_today",
            name = "Today",
            scope = StationScope.ALL_SHOWS.dbValue,
            mode = StationMode.NEWEST_FIRST.dbValue,
            recencyFilter = StationRecencyFilter.LAST_24H.dbValue
        )
        val lineup = StationSelectionEngine.buildLineup(
            details = StationWithDetails(station = st, shows = emptyList()),
            subscribedPodcasts = pods,
            episodesByOrigin = epMap,
            nowMs = now
        )
        assertEquals(listOf("fresh"), lineup.primaryItems.map { it.bundle.episode.id })
        assertEquals(now - 2L * 3_600_000L, normalizePubDateMs(twoHoursAgoSec))
        assertEquals(now, normalizePubDateMs(now))
        assertEquals(0L, normalizePubDateMs(0L))
    }

    @Test
    fun keepPlayingAnytime_showsActualCountBadge() {
        val now = 1_700_000_000_000L
        val pods = listOf(pod("p1"))
        val epMap = mapOf("p1" to listOf(ep("e1", "p1", "Ep 1", now - 10_000L)))
        val st = StationModel(
            id = "s_inf",
            name = "Endless",
            scope = StationScope.ALL_SHOWS.dbValue,
            mode = StationMode.NEWEST_FIRST.dbValue,
            recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
            fallback = StationFallback.KEEP_PLAYING.dbValue
        )
        val lineup = StationSelectionEngine.buildLineup(
            details = StationWithDetails(station = st, shows = emptyList()),
            subscribedPodcasts = pods,
            episodesByOrigin = epMap,
            nowMs = now
        )
        assertEquals("1", lineup.countBadgeText)
    }

    /** A serial show with episodes 2 and 3 left, as the app loads it: finished episodes aren't in the list. */
    private fun serialLineup(
        heardAtMs: Long?,
        now: Long = 1_700_050_000_000L,
        mode: StationMode = StationMode.MY_ORDER,
        pacing: SerializedPacing = SerializedPacing.ONE_PER_CYCLE,
        fallback: StationFallback = StationFallback.STOP,
        includeLaterDays: Boolean = false
    ): StationLineupResult {
        val day = 86_400_000L
        val st = StationModel(
            id = "st_serial",
            name = "Serial",
            scope = StationScope.SELECTED_SHOWS.dbValue,
            mode = mode.dbValue,
            fallback = fallback.dbValue,
            dayStartHour = 4
        )
        return StationSelectionEngine.buildLineup(
            details = StationWithDetails(
                station = st,
                shows = listOf(
                    StationShowModel(stationId = st.id, origin = "serial1", priorityRank = 0, serializedPacing = pacing.dbValue)
                )
            ),
            subscribedPodcasts = listOf(pod("serial1", "Story", itunesType = "serial")),
            episodesByOrigin = mapOf(
                "serial1" to listOf(
                    ep("s_e2", "serial1", "Ep 2", (now - 20 * day) / 1_000L, season = 1, epNum = 2),
                    ep("s_e3", "serial1", "Ep 3", (now - 10 * day) / 1_000L, season = 1, epNum = 3)
                )
            ),
            heardAtSecByOrigin = heardAtMs?.let { mapOf("serial1" to it / 1_000L) }.orEmpty(),
            includeLaterDays = includeLaterDays,
            nowMs = now,
            zoneId = java.time.ZoneId.of("UTC")
        )
    }

    private fun StationLineupResult.primaryIds() = primaryItems.map { it.bundle.episode.id }
    private fun StationLineupResult.allIds() = allPlayableItems.map { it.bundle.episode.id }

    @Test
    fun oneEpisodeADay_stopsOnceTodaysWasHeard() {
        val now = 1_700_050_000_000L // 12:06 UTC; the station's day began at 04:00
        val hour = 3_600_000L

        val fresh = serialLineup(heardAtMs = null)
        assertEquals(listOf("s_e2"), fresh.primaryIds())
        assertTrue(fresh.moreTomorrowOrigins.isEmpty())

        val heardToday = serialLineup(heardAtMs = now - hour)
        assertTrue(heardToday.allPlayableItems.isEmpty())
        assertEquals(setOf("serial1"), heardToday.moreTomorrowOrigins)

        // 03:06 the same date is still yesterday for a station whose day starts at 4.
        assertEquals(listOf("s_e2"), serialLineup(heardAtMs = now - 9 * hour).primaryIds())
        // The next day, the next one.
        assertEquals(listOf("s_e2"), serialLineup(heardAtMs = now - hour, now = now + 24 * hour).primaryIds())
    }

    @Test
    fun oneEpisodeADay_stopsForTheDayAlsoWhenTheStationKeepsPlaying() {
        val keep = StationFallback.KEEP_PLAYING
        // Before today's is heard, the later ones must not be queued up behind it.
        assertEquals(listOf("s_e2"), serialLineup(heardAtMs = null, fallback = keep).allIds())

        val heardToday = serialLineup(heardAtMs = 1_700_050_000_000L - 1_000L, fallback = keep)
        assertTrue(heardToday.allPlayableItems.isEmpty())
        assertFalse(heardToday.hasInfiniteContinuation)
        assertEquals(setOf("serial1"), heardToday.moreTomorrowOrigins)

        val all = serialLineup(heardAtMs = null, fallback = keep, pacing = SerializedPacing.CONTINUOUS)
        assertEquals(listOf("s_e2", "s_e3"), all.allIds())
    }

    @Test
    fun oneEpisodeADay_laterDaysAreStillPreparedAhead() {
        val ahead = serialLineup(heardAtMs = null, fallback = StationFallback.KEEP_PLAYING, includeLaterDays = true)
        assertEquals(listOf("s_e2", "s_e3"), ahead.allIds())
    }

    @Test
    fun allInOrderAndCatchUp_goOnAfterAnEpisodeWasHeardToday() {
        val heard = 1_700_050_000_000L - 1_000L
        val all = serialLineup(heardAtMs = heard, pacing = SerializedPacing.CONTINUOUS)
        assertEquals(listOf("s_e2", "s_e3"), all.primaryIds())
        assertTrue(all.moreTomorrowOrigins.isEmpty())
        assertEquals(listOf("s_e2", "s_e3"), serialLineup(heardAtMs = heard, mode = StationMode.CATCH_UP).primaryIds())
    }

    @Test
    fun showTypeClassifier_detectsTrailingNumeralAndPartPrefixWithoutCollision() {
        val e1 = ShowTypeClassifier.extractMultiPartKey("p1", "Deep Dive: History Part 1: Origins")
        val e2 = ShowTypeClassifier.extractMultiPartKey("p1", "Deep Dive: History Part 2: Expansion")
        val unrelated = ShowTypeClassifier.extractMultiPartKey("p1", "Part 1: Something Else")
        assertNotNull(e1)
        assertNotNull(e2)
        assertEquals(e1?.normalizedStem, e2?.normalizedStem)
        if (unrelated != null) {
            assertNotEquals(e1?.normalizedStem, unrelated.normalizedStem)
        }

        val trailing1 = ShowTypeClassifier.extractMultiPartKey("p1", "The Great War 1")
        val trailing2 = ShowTypeClassifier.extractMultiPartKey("p1", "The Great War 2")
        assertNotNull(trailing1)
        assertNotNull(trailing2)
        assertEquals(trailing1?.normalizedStem, trailing2?.normalizedStem)
    }

    @Test
    fun audioPolicyResolver_adsOnlyPreservesWordMutingOffAndCustomWordsCountAsProtection() {
        val stAdsOnly = StationModel(
            id = "s_ads",
            name = "Ads Only",
            filterLevel = ProfanityLevel.OFF.name,
            filterExplicit = false,
            filterReligious = false,
            adPolicy = AdPolicyMode.AUTO_SKIP.name
        )
        val resolvedAdsOnly = AudioPolicyResolver.resolve(
            episodeId = "e1",
            episodeOverride = null,
            activeStation = StationAudioProfile.fromStation(stAdsOnly),
            podcastWordMuting = null,
            podcastProfanityLevel = null,
            podcastAdPolicy = null,
            podcastSpeed = null,
            globalWordMuting = true,
            globalFilters = FilterSettings(),
            globalAdPolicy = AdPolicyMode.OFF,
            globalSpeed = 1.0f,
            globalWaitForFiltering = false
        )
        assertEquals(ProfanityLevel.OFF, resolvedAdsOnly.filterSettings.profanity)
        assertFalse(resolvedAdsOnly.filterSettings.explicit)
        assertFalse(resolvedAdsOnly.filterSettings.religious)
        assertEquals(AdPolicyMode.AUTO_SKIP, resolvedAdsOnly.adPolicy)
        assertTrue(resolvedAdsOnly.isAnyProtectionActive)

        val resolvedAdsOnlyNoGlobal = AudioPolicyResolver.resolve(
            episodeId = "e1",
            episodeOverride = null,
            activeStation = StationAudioProfile.fromStation(stAdsOnly),
            podcastWordMuting = null,
            podcastProfanityLevel = null,
            podcastAdPolicy = null,
            podcastSpeed = null,
            globalWordMuting = false,
            globalFilters = FilterSettings(),
            globalAdPolicy = AdPolicyMode.OFF,
            globalSpeed = 1.0f,
            globalWaitForFiltering = false
        )
        assertFalse(resolvedAdsOnlyNoGlobal.wordMutingEnabled)
        assertEquals(AdPolicyMode.AUTO_SKIP, resolvedAdsOnlyNoGlobal.adPolicy)
        assertTrue(resolvedAdsOnlyNoGlobal.isAnyProtectionActive)

        val resolvedCustomWords = AudioPolicyResolver.resolve(
            episodeId = "e2",
            episodeOverride = null,
            activeStation = null,
            podcastWordMuting = null,
            podcastProfanityLevel = null,
            podcastAdPolicy = null,
            podcastSpeed = null,
            globalWordMuting = true,
            globalFilters = FilterSettings(profanity = ProfanityLevel.OFF, explicit = true),
            globalAdPolicy = AdPolicyMode.OFF,
            globalSpeed = 1.0f,
            globalWaitForFiltering = false
        )
        assertTrue(resolvedCustomWords.isAnyProtectionActive)
    }

    @Test
    fun portability_sanitizesPrivateUrlsAndRetainsGuidOverrides() {
        assertTrue(StationPortabilityManager.isPrivateFeedUrl("https://api.patreon.com/rss/abc?auth=secret123"))
        assertTrue(StationPortabilityManager.isPrivateFeedUrl("https://example.substack.com/private/feed.xml"))
        assertTrue(StationPortabilityManager.isPrivateFeedUrl("https://feeds.example.com/550e8400-e29b-41d4-a716-446655440000/rss"))
        assertFalse(StationPortabilityManager.isPrivateFeedUrl("https://feeds.npr.org/510289/podcast.xml"))

        val payload = HushStationSharePayload(
            name = "Shared",
            shows = listOf(
                HushStationShowDto(
                    title = "Show 1",
                    feedUrl = "https://feeds.npr.org/510289/podcast.xml",
                    orderingOverride = ShowOrderingOverride.OLDEST_FIRST.dbValue,
                    serializedPacing = SerializedPacing.ONE_PER_CYCLE.dbValue
                )
            )
        )
        val (_, shows) = StationPortabilityManager.toStationEntities(
            payload = payload,
            resolvedOriginsInOrder = listOf("origin-guid-matched"),
            sortOrder = 0,
            matchedDtosByOrigin = mapOf("origin-guid-matched" to payload.shows.first())
        )
        assertEquals(ShowOrderingOverride.OLDEST_FIRST.dbValue, shows.first().orderingOverride)
        assertEquals(SerializedPacing.ONE_PER_CYCLE.dbValue, shows.first().serializedPacing)
        assertNull(StationPortabilityManager.decodePayload("not a valid payload"))
    }

    @Test
    fun dialDetentAccumulator_preventsJitterAndUsesNaturalDirection() {
        fun consumeDetents(deltas: List<Float>, stepPx: Float): List<Int> {
            var accum = 0f
            val steps = mutableListOf<Int>()
            for (d in deltas) {
                accum += d
                while (accum <= -stepPx) {
                    accum += stepPx
                    steps.add(1) // drag left -> next channel (+1)
                }
                while (accum >= stepPx) {
                    accum -= stepPx
                    steps.add(-1) // drag right -> previous channel (-1)
                }
            }
            return steps
        }

        // Sub-pixel / small jitter around 0 must NEVER fire a detent
        assertEquals(emptyList<Int>(), consumeDetents(listOf(-0.1f, 0.2f, -1.5f, 1.5f, -10f, 10f), stepPx = 42f))
        // Dragging left by 2 full steps advances +1 twice
        assertEquals(listOf(1, 1), consumeDetents(listOf(-20f, -25f, -45f), stepPx = 42f))
        // Dragging right by 1 full step steps -1 once
        assertEquals(listOf(-1), consumeDetents(listOf(22f, 22f), stepPx = 42f))
    }

    @Test
    fun scannerPalette_lightModeProducesDistinctHighContrastTokens() {
        val dark = ScannerPalette.derive("#D0BCFF", isDark = true)
        val light = ScannerPalette.derive("#D0BCFF", isDark = false)
        assertTrue(dark.accentHex != light.accentHex)
        assertTrue(dark.containerHex != light.containerHex)
        // On-color is whichever ink reads best on the fill (WCAG AA), not always white.
        assertTrue(ScannerPalette.contrastRatio(light.accentOnArgb, light.accentArgb) >= ScannerPalette.MIN_TEXT_CONTRAST)
    }

    @Test
    fun dismissal_persistentStaysHiddenAfterDayStart_whileDailyExpires() {
        val now = 1_700_100_000_000L
        val oldTime = now - 3L * 24L * 3_600_000L
        val pods = listOf(pod("p1"))
        val epMap = mapOf(
            "p1" to listOf(
                ep("ep_persist", "p1", "Persistent skip", now - 20_000L),
                ep("ep_daily", "p1", "Daily snooze", now - 10_000L)
            )
        )
        val st = StationModel(
            id = "s_dism",
            name = "Test",
            scope = StationScope.ALL_SHOWS.dbValue,
            mode = StationMode.NEWEST_FIRST.dbValue,
            fallback = StationFallback.STOP.dbValue
        )
        val lineup = StationSelectionEngine.buildLineup(
            details = StationWithDetails(
                station = st,
                dismissals = listOf(
                    app.hushpod.api.db.model.StationDismissalModel(
                        stationId = st.id,
                        episodeId = "ep_persist",
                        dismissedAt = oldTime,
                        expiresDaily = false
                    ),
                    app.hushpod.api.db.model.StationDismissalModel(
                        stationId = st.id,
                        episodeId = "ep_daily",
                        dismissedAt = oldTime,
                        expiresDaily = true
                    )
                )
            ),
            subscribedPodcasts = pods,
            episodesByOrigin = epMap,
            nowMs = now
        )
        val primaryIds = lineup.primaryItems.map { it.bundle.episode.id }
        assertTrue("ep_daily" in primaryIds)
        assertTrue("ep_persist" !in primaryIds)
    }

    @Test
    fun audioPolicy_stationInheritsGlobalWaitForFiltering_exceptOriginalAudio() {
        val defaultStation = StationAudioProfile(
            stationId = "s1",
            stationName = "Default",
            wait = app.hushpod.api.db.model.StationWait.SAME_AS_APP
        )
        val originalAudioStation = StationAudioProfile(
            stationId = "s2",
            stationName = "Raw",
            filterLevel = app.hushpod.automute.matcher.ProfanityLevel.OFF,
            filterExplicit = false,
            filterReligious = false,
            adPolicy = app.hushpod.automute.dsp.AdPolicyMode.OFF,
            wait = app.hushpod.api.db.model.StationWait.SAME_AS_APP
        )
        val resolvedDefault = AudioPolicyResolver.resolve(
            episodeId = "e1",
            episodeOverride = null,
            activeStation = defaultStation,
            podcastWordMuting = null,
            podcastProfanityLevel = null,
            podcastAdPolicy = null,
            podcastSpeed = null,
            globalWordMuting = true,
            globalFilters = app.hushpod.automute.matcher.FilterSettings(),
            globalAdPolicy = app.hushpod.automute.dsp.AdPolicyMode.AUTO_SKIP,
            globalSpeed = 1.0f,
            globalWaitForFiltering = true
        )
        val resolvedOriginal = AudioPolicyResolver.resolve(
            episodeId = "e1",
            episodeOverride = null,
            activeStation = originalAudioStation,
            podcastWordMuting = null,
            podcastProfanityLevel = null,
            podcastAdPolicy = null,
            podcastSpeed = null,
            globalWordMuting = true,
            globalFilters = app.hushpod.automute.matcher.FilterSettings(),
            globalAdPolicy = app.hushpod.automute.dsp.AdPolicyMode.AUTO_SKIP,
            globalSpeed = 1.0f,
            globalWaitForFiltering = true
        )
        assertTrue(resolvedDefault.holdUntilClean)
        assertEquals(false, resolvedOriginal.holdUntilClean)
    }
}
