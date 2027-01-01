package app.hushpod.scanner

import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastEpisodePlayStateModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.PodcastShowTypeOverride
import app.hushpod.api.db.model.StationDetourModel
import app.hushpod.api.db.model.StationDismissalModel
import app.hushpod.api.db.model.StationDurationFilter
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationMode
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationRecencyFilter
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.ProfanityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ScannerDomainAndPortabilityTest {

    private val utc = ZoneId.of("UTC")
    private val fixedNow = Instant.parse("2026-12-14T15:00:00Z").toEpochMilli()
    private val hourMs = 3_600_000L
    private val dayMs = 24L * hourMs

    private fun testPodcast(
        origin: String,
        title: String,
        itunesType: String = "",
        categoriesJson: String = "",
        showTypeOverride: String = PodcastShowTypeOverride.AUTO.dbValue,
        podcastGuid: String = "",
        isPrivateFeed: Boolean = false
    ) = PodcastModel(
        origin = origin,
        link = "https://example.com/$title",
        title = title,
        description = "",
        author = "Host",
        imageUrl = "https://example.com/$title.png",
        imageSeedColor = 0,
        languageCode = "en",
        fileSize = 0L,
        feedUrl = origin,
        itunesType = itunesType,
        categoriesJson = categoriesJson,
        podcastGuid = podcastGuid,
        showTypeOverride = showTypeOverride,
        isPrivateFeed = isPrivateFeed
    )

    private fun testBundle(
        origin: String,
        id: String,
        title: String,
        pubDate: Long,
        durationSec: Int = 1200,
        episodeType: String = "full",
        played: Boolean = false,
        stateSec: Int = 0
    ): PodcastEpisodeBundle {
        val ep = PodcastEpisodeModel(
            id = id,
            guid = id,
            origin = origin,
            link = "",
            title = title,
            description = "",
            imageUrl = null,
            author = "Host",
            pubDate = pubDate,
            duration = durationSec,
            audioUrl = "https://cdn.example.com/$id.mp3",
            podcastTitle = origin,
            imageSeedColor = 0,
            episodeType = episodeType
        )
        val playState = if (played || stateSec > 0) {
            PodcastEpisodePlayStateModel(
                episodeId = id,
                state = stateSec,
                played = played,
                lastUpdate = pubDate
            )
        } else null
        return PodcastEpisodeBundle(episode = ep, playState = playState, download = null)
    }

    @Test
    fun `ShowTypeClassifier distinguishes daily news, serial, evergreen, and explicit overrides`() {
        val newsPod = testPodcast(
            origin = "https://feeds.example.com/daily",
            title = "Morning News",
            categoriesJson = "[\"Daily News\"]"
        )
        val dailyEps = (0 until 6).map { d ->
            testBundle(newsPod.origin, "news-$d", "Briefing Dec ${14 - d}", fixedNow - d * dayMs, durationSec = 900).episode
        }
        assertEquals(ResolvedShowType.NEWS, ShowTypeClassifier.classify(newsPod, dailyEps, fixedNow, utc).type)

        val serialPod = testPodcast(
            origin = "https://feeds.example.com/story",
            title = "Mystery Season 1",
            itunesType = "serial"
        )
        assertEquals(ResolvedShowType.SERIAL, ShowTypeClassifier.classify(serialPod, emptyList(), fixedNow, utc).type)

        val overriddenPod = newsPod.copy(showTypeOverride = PodcastShowTypeOverride.EPISODIC.dbValue)
        val overriddenCls = ShowTypeClassifier.classify(overriddenPod, dailyEps, fixedNow, utc)
        assertEquals(ResolvedShowType.EPISODIC, overriddenCls.type)
        assertFalse(overriddenCls.isAutoClassified)
    }

    @Test
    fun `ShowTypeClassifier classifies frequent long-form News Commentary as NEWS and weekly News as EPISODIC`() {
        val commentaryPod = testPodcast(
            origin = "https://feeds.example.com/commentary",
            title = "Daily Political Commentary",
            categoriesJson = "[\"News\", \"News Commentary\"]"
        )
        val tenDailyLongEps = (0 until 10).map { d ->
            testBundle(
                commentaryPod.origin,
                "com-$d",
                "Long Undated Headline About Current Events Number $d And Reactions From Everyone",
                fixedNow - d * dayMs,
                durationSec = 3600
            )
        }
        val oldBacklog = testBundle(
            commentaryPod.origin,
            "com-old",
            "Very Old Commentary Episode From Six Weeks Ago About Elections",
            fixedNow - 42 * dayMs,
            durationSec = 3600
        )
        assertEquals(
            ResolvedShowType.NEWS,
            ShowTypeClassifier.classify(commentaryPod, tenDailyLongEps.map { it.episode } + oldBacklog.episode, fixedNow, utc).type
        )

        // Skipping the latest episode of this daily NEWS show must NOT backfill the 6-week-old episode.
        val station = StationModel(
            id = "st-news",
            name = "News",
            mode = StationMode.NEWEST_FIRST.dbValue,
            recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
            fallback = StationFallback.RETURN_TO_UP_NEXT.dbValue
        )
        val details = StationWithDetails(
            station = station,
            shows = listOf(StationShowModel(station.id, commentaryPod.origin, 0)),
            dismissals = listOf(
                StationDismissalModel(
                    stationId = station.id,
                    episodeId = "com-0",
                    dismissedAt = fixedNow - 60_000L,
                    expiresDaily = false
                )
            )
        )
        val lineup = StationSelectionEngine.buildLineup(
            details = details,
            subscribedPodcasts = listOf(commentaryPod),
            episodesByOrigin = mapOf(commentaryPod.origin to (tenDailyLongEps + oldBacklog)),
            nowMs = fixedNow,
            zoneId = utc
        )
        assertTrue(lineup.primaryItems.isEmpty())

        // Weekly News podcast (only 2 distinct days in past 14d) stays EPISODIC.
        val weeklyNewsPod = testPodcast(
            origin = "https://feeds.example.com/weekly-news",
            title = "Weekly News Roundup",
            categoriesJson = "[\"News\", \"News Commentary\"]"
        )
        val weeklyEps = listOf(
            testBundle(weeklyNewsPod.origin, "w-0", "This Week In Politics", fixedNow - 1 * dayMs, durationSec = 3600).episode,
            testBundle(weeklyNewsPod.origin, "w-1", "Last Week In Politics", fixedNow - 8 * dayMs, durationSec = 3600).episode
        )
        assertEquals(
            ResolvedShowType.EPISODIC,
            ShowTypeClassifier.classify(weeklyNewsPod, weeklyEps, fixedNow, utc).type
        )
    }

    @Test
    fun `StationSelectionEngine honors resume, detours, show type ordering, dismissals, and non-ANYTIME fallback`() {
        val newsOrigin = "https://feeds.example.com/news"
        val serialOrigin = "https://feeds.example.com/serial"
        val newsPod = testPodcast(newsOrigin, "Daily Brief", showTypeOverride = PodcastShowTypeOverride.NEWS.dbValue)
        val serialPod = testPodcast(serialOrigin, "Story Arc", showTypeOverride = PodcastShowTypeOverride.SERIAL.dbValue)

        val newsLatest = testBundle(newsOrigin, "n-latest", "Today Brief", fixedNow - 2 * hourMs, durationSec = 600)
        val newsOlder = testBundle(newsOrigin, "n-older", "Yesterday Brief", fixedNow - 26 * hourMs, durationSec = 600)
        val serialEp1 = testBundle(serialOrigin, "s-1", "Chapter 1", fixedNow - 10 * dayMs, durationSec = 1800)
        val serialEp2 = testBundle(serialOrigin, "s-2", "Chapter 2", fixedNow - 3 * dayMs, durationSec = 1800)
        val detourEp = testBundle(serialOrigin, "s-detour", "Bonus Special", fixedNow - 1 * dayMs, durationSec = 900)

        val station = StationModel(
            id = "st-commute",
            name = "Morning Commute",
            scope = StationScope.SELECTED_SHOWS.dbValue,
            mode = StationMode.MY_ORDER.dbValue,
            recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
            fallback = StationFallback.KEEP_PLAYING.dbValue,
            resumeEpisodeId = "s-1"
        )
        val details = StationWithDetails(
            station = station,
            shows = listOf(
                StationShowModel(stationId = station.id, origin = newsOrigin, priorityRank = 0),
                StationShowModel(stationId = station.id, origin = serialOrigin, priorityRank = 1)
            ),
            dismissals = listOf(
                StationDismissalModel(stationId = station.id, episodeId = "n-latest", dismissedAt = fixedNow - hourMs)
            ),
            detours = listOf(
                StationDetourModel(stationId = station.id, episodeId = "s-detour", positionOrder = 0, addedAt = fixedNow - 1000L)
            )
        )

        val lineup = StationSelectionEngine.buildLineup(
            details = details,
            subscribedPodcasts = listOf(newsPod, serialPod),
            episodesByOrigin = mapOf(
                newsOrigin to listOf(newsLatest, newsOlder),
                serialOrigin to listOf(serialEp2, detourEp, serialEp1)
            ),
            nowMs = fixedNow,
            zoneId = utc
        )

        // 1. Station resume anchor ("s-1") comes first, followed by detour ("s-detour").
        //    "n-latest" was dismissed today (and NEWS only plays latest), and the on-air "s-1" is the serial's
        //    one chapter for today, so "s-2" waits for tomorrow, though the station keeps playing.
        assertEquals(LineupEntryKind.RESUME, lineup.primaryItems[0].kind)
        assertEquals("s-1", lineup.primaryItems[0].bundle.episode.id)
        assertEquals(LineupEntryKind.DETOUR, lineup.primaryItems[1].kind)
        assertEquals("s-detour", lineup.primaryItems[1].bundle.episode.id)
        assertEquals(2, lineup.primaryItems.size)
        assertTrue(lineup.continuationItems.none { it.bundle.episode.id == "s-2" })
        assertEquals(1, lineup.dismissedToday.size)
        assertEquals("n-latest", lineup.dismissedToday.first().bundle.episode.id)

        // Non-ANYTIME recency disables infinite KEEP_PLAYING continuation -> STOP
        val cappedStation = station.copy(recencyFilter = StationRecencyFilter.TODAY.dbValue)
        assertEquals(StationFallback.STOP, StationSelectionEngine.resolveEffectiveFallback(cappedStation))
    }

    @Test
    fun `EpisodeCleanReadiness enforces 4-part strict hold_until_clean rules`() {
        val unanalyzed = EpisodeCleanReadiness("ep1", badge = ReadinessBadge.NOT_PROCESSED)
        assertFalse(unanalyzed.isReadyForStrictHold(wordProtectionActive = true, sponsorProtectionActive = false))
        assertTrue(unanalyzed.isReadyForStrictHold(wordProtectionActive = false, sponsorProtectionActive = false))

        // Word-mute ready satisfies word-only protection, but NOT sponsor-skipping protection
        val wordReady = EpisodeCleanReadiness("ep2", badge = ReadinessBadge.WORD_MUTE_READY)
        assertTrue(wordReady.isReadyForStrictHold(wordProtectionActive = true, sponsorProtectionActive = false))
        assertFalse(wordReady.isReadyForStrictHold(wordProtectionActive = true, sponsorProtectionActive = true))

        // Progressive processedUpToMs >= startPosition + 5s satisfies word-only protection
        val progressive = EpisodeCleanReadiness("ep3", badge = ReadinessBadge.ANALYZING, processedUpToMs = 15_000L)
        assertTrue(progressive.isReadyForStrictHold(wordProtectionActive = true, sponsorProtectionActive = false, startPositionMs = 5_000L))

        // Errors never pass unchecked audio
        val errored = EpisodeCleanReadiness("ep4", badge = ReadinessBadge.READY, hasError = true)
        assertFalse(errored.isReadyForStrictHold(wordProtectionActive = true, sponsorProtectionActive = false))
    }

    @Test
    fun `AudioPolicyResolver resolves 4-tier precedence and Original audio preset`() {
        val globalFilters = FilterSettings(profanity = ProfanityLevel.STANDARD, explicit = false, religious = false)
        val kidStation = StationAudioProfile(
            stationId = "carpool",
            stationName = "Family Carpool",
            filterLevel = ProfanityLevel.STRICT,
            filterExplicit = true,
            filterReligious = true,
            adPolicy = AdPolicyMode.AUTO_SKIP,
            speed = 1.0f,
            wait = app.hushpod.api.db.model.StationWait.WAIT
        )

        // Tier 2 (Station) overrides Tier 3 (Podcast) and Tier 4 (Global)
        val stationResolved = AudioPolicyResolver.resolve(
            episodeId = "ep-1",
            episodeOverride = null,
            activeStation = kidStation,
            podcastWordMuting = false,
            podcastProfanityLevel = ProfanityLevel.OFF,
            podcastAdPolicy = AdPolicyMode.OFF,
            podcastSpeed = 1.8f,
            globalWordMuting = true,
            globalFilters = globalFilters,
            globalAdPolicy = AdPolicyMode.MARK_ONLY,
            globalSpeed = 1.2f,
            globalWaitForFiltering = false
        )
        assertTrue(stationResolved.wordMutingEnabled)
        assertEquals(ProfanityLevel.STRICT, stationResolved.filterSettings.profanity)
        assertTrue(stationResolved.filterSettings.explicit)
        assertTrue(stationResolved.filterSettings.religious)
        assertEquals(AdPolicyMode.AUTO_SKIP, stationResolved.adPolicy)
        assertEquals(1.0f, stationResolved.speed, 0.001f)
        assertTrue(stationResolved.holdUntilClean)
        assertEquals(PolicySourceTier.STATION, stationResolved.filterTier)

        // Tier 1 (Episode One-Off) overrides Tier 2 (Station)
        val epOverride = EpisodeAudioOverride(
            episodeId = "ep-1",
            wordMutingEnabled = false,
            adPolicy = AdPolicyMode.MARK_ONLY,
            speed = 1.5f
        )
        val epResolved = AudioPolicyResolver.resolve(
            episodeId = "ep-1",
            episodeOverride = epOverride,
            activeStation = kidStation,
            podcastWordMuting = null,
            podcastProfanityLevel = null,
            podcastAdPolicy = null,
            podcastSpeed = null,
            globalWordMuting = true,
            globalFilters = globalFilters,
            globalAdPolicy = AdPolicyMode.AUTO_SKIP,
            globalSpeed = 1.0f,
            globalWaitForFiltering = false
        )
        assertFalse(epResolved.wordMutingEnabled)
        assertEquals(AdPolicyMode.MARK_ONLY, epResolved.adPolicy)
        assertEquals(1.5f, epResolved.speed, 0.001f)
        assertEquals(PolicySourceTier.EPISODE_ONE_OFF, epResolved.filterTier)

        // Station "Original audio" preset disables word muting and ad skipping
        val originalStation = StationAudioProfile(
            stationId = "raw",
            stationName = "Raw Music",
            filterLevel = ProfanityLevel.OFF,
            filterExplicit = false,
            filterReligious = false,
            adPolicy = AdPolicyMode.OFF
        )
        val rawResolved = AudioPolicyResolver.resolve(
            episodeId = "ep-2",
            episodeOverride = null,
            activeStation = originalStation,
            podcastWordMuting = true,
            podcastProfanityLevel = ProfanityLevel.STRICT,
            podcastAdPolicy = AdPolicyMode.AUTO_SKIP,
            podcastSpeed = null,
            globalWordMuting = true,
            globalFilters = globalFilters,
            globalAdPolicy = AdPolicyMode.AUTO_SKIP,
            globalSpeed = 1.0f,
            globalWaitForFiltering = false
        )
        assertFalse(rawResolved.wordMutingEnabled)
        assertEquals(AdPolicyMode.OFF, rawResolved.adPolicy)
        assertFalse(rawResolved.isAnyProtectionActive)
    }

    @Test
    fun `StationPortabilityManager round-trips share URLs, strips private feeds, and matches GUIDs`() {
        val publicPod = testPodcast(
            origin = "https://feeds.megaphone.fm/the-vergecast-podcast-feed",
            title = "The Vergecast",
            podcastGuid = "917393e3-1b1e-5cef-ace4-edaa54e1f810"
        )
        val privatePatreonPod = testPodcast(
            origin = "https://www.patreon.com/rss/myshow?auth=9f8e7d6c5b4a3210fedcba98",
            title = "Bonus Member Feed"
        )
        val privateFlaggedPod = testPodcast(
            origin = "https://feeds.example.com/clean-slug",
            title = "Flagged Private Feed",
            isPrivateFeed = true
        )

        assertFalse(StationPortabilityManager.isPrivatePodcast(publicPod))
        assertTrue(StationPortabilityManager.isPrivatePodcast(privatePatreonPod))
        assertTrue(StationPortabilityManager.isPrivatePodcast(privateFlaggedPod))

        val station = StationModel(
            id = "st-share",
            name = "Tech & Commute",
            iconId = "Coffee",
            accentColor = "#93C5FD",
            mode = StationMode.SHORTEST_FIRST.dbValue,
            durationFilter = StationDurationFilter.UNDER_20M.dbValue,
            filterLevel = ProfanityLevel.STRICT.name,
            filterExplicit = true,
            filterReligious = true,
            adPolicy = AdPolicyMode.AUTO_SKIP.name,
            speed = 1.25f,
            holdUntilClean = true
        )
        val details = StationWithDetails(
            station = station,
            shows = listOf(
                StationShowModel(station.id, publicPod.origin, 0),
                StationShowModel(station.id, privatePatreonPod.origin, 1),
                StationShowModel(station.id, privateFlaggedPod.origin, 2)
            ),
            dismissals = emptyList(),
            detours = emptyList()
        )
        val podsMap = listOf(publicPod, privatePatreonPod, privateFlaggedPod).associateBy { it.origin }

        val exported = StationPortabilityManager.exportStation(details, podsMap)
        assertEquals(2, exported.strippedPrivateFeedCount)
        assertEquals(1, exported.payload.shows.size)
        assertEquals("The Vergecast", exported.payload.shows.first().title)

        // Round-trip both https://hushpod.app/s#<fragment> and pretty .hushstation.json
        val decodedFromUrl = StationPortabilityManager.decodePayload(exported.shareUrl)
        assertNotNull(decodedFromUrl)
        assertEquals("Tech & Commute", decodedFromUrl!!.name)
        assertEquals(1, decodedFromUrl.shows.size)
        assertEquals(ProfanityLevel.STRICT.name, decodedFromUrl.audioProfile?.filterLevel)
        assertTrue(decodedFromUrl.audioProfile?.holdUntilClean == true)

        val decodedFromJson = StationPortabilityManager.decodePayload(exported.prettyJson)
        assertNotNull(decodedFromJson)
        assertEquals("Tech & Commute", decodedFromJson!!.name)

        // GUID match succeeds even if recipient subscribed via a different mirror URL!
        val recipientMirrorPod = publicPod.copy(
            origin = "https://mirror.newcdn.example.org/vergecast.xml",
            feedUrl = "https://mirror.newcdn.example.org/vergecast.xml"
        )
        val matches = StationPortabilityManager.matchImportedShows(
            shows = decodedFromUrl.shows,
            subscribedPodcasts = listOf(recipientMirrorPod)
        )
        assertEquals(1, matches.size)
        assertEquals(recipientMirrorPod.origin, matches.first().matchedPodcast?.origin)

        // OPML nested station outline round-trip
        val opmlOutlines = StationPortabilityManager.buildOpmlOutlinesWithStations(
            podcasts = listOf(publicPod, privatePatreonPod),
            stations = listOf(details)
        )
        val groups = StationPortabilityManager.extractOpmlStationGroups(opmlOutlines)
        assertEquals(1, groups.size)
        assertEquals("Tech & Commute", groups.first().first)
        // Private feed is omitted from OPML station folder export too
        assertEquals(listOf(publicPod.origin), groups.first().second)
    }

    @Test
    fun `Catch up plays the latest news first, then the backlog oldest first`() {
        val showOrigin = "https://feeds.example.com/interviews"
        val newsA = "https://feeds.example.com/news-a"
        val newsB = "https://feeds.example.com/news-b"
        val showPod = testPodcast(showOrigin, "Long Talks", showTypeOverride = PodcastShowTypeOverride.EPISODIC.dbValue)
        val newsAPod = testPodcast(newsA, "Morning Brief", showTypeOverride = PodcastShowTypeOverride.NEWS.dbValue)
        val newsBPod = testPodcast(newsB, "World Update", showTypeOverride = PodcastShowTypeOverride.NEWS.dbValue)

        val station = StationModel(
            id = "st-catch-up",
            name = "Catch up",
            scope = StationScope.SELECTED_SHOWS.dbValue,
            mode = StationMode.CATCH_UP.dbValue,
            recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
            fallback = StationFallback.KEEP_PLAYING.dbValue
        )
        val details = StationWithDetails(
            station = station,
            shows = listOf(
                StationShowModel(stationId = station.id, origin = showOrigin, priorityRank = 0),
                StationShowModel(stationId = station.id, origin = newsA, priorityRank = 1),
                StationShowModel(stationId = station.id, origin = newsB, priorityRank = 2)
            ),
            dismissals = emptyList(),
            detours = emptyList()
        )
        fun lineupIds(newsAPlayed: Boolean): List<String> {
            val lineup = StationSelectionEngine.buildLineup(
                details = details,
                subscribedPodcasts = listOf(showPod, newsAPod, newsBPod),
                episodesByOrigin = mapOf(
                    showOrigin to listOf(
                        testBundle(showOrigin, "talk-new", "Recent talk", fixedNow - 3 * dayMs),
                        testBundle(showOrigin, "talk-old", "Old talk", fixedNow - 200 * dayMs)
                    ),
                    newsA to listOf(
                        testBundle(newsA, "a-today", "Today", fixedNow - 2 * hourMs, durationSec = 600, played = newsAPlayed),
                        testBundle(newsA, "a-yesterday", "Yesterday", fixedNow - 26 * hourMs, durationSec = 600)
                    ),
                    newsB to listOf(
                        testBundle(newsB, "b-today", "Today", fixedNow - 5 * hourMs, durationSec = 600)
                    )
                ),
                nowMs = fixedNow,
                zoneId = utc
            )
            return (lineup.primaryItems + lineup.continuationItems).map { it.bundle.episode.id }
        }

        // News first in show order, then the backlog oldest first; never yesterday's news.
        assertEquals(listOf("a-today", "b-today", "talk-old", "talk-new"), lineupIds(newsAPlayed = false))
        // Once today's episode is heard, that show waits for the next one instead of falling back.
        assertEquals(listOf("b-today", "talk-old", "talk-new"), lineupIds(newsAPlayed = true))
    }

    @Test
    fun `My order gives each show one turn, carrying on after the on-air show`() {
        val ben = "https://feeds.example.com/ben"
        val verge = "https://feeds.example.com/verge"
        val wave = "https://feeds.example.com/wave"
        val pods = listOf(ben, verge, wave).map { testPodcast(it, it.substringAfterLast('/'), showTypeOverride = PodcastShowTypeOverride.EPISODIC.dbValue) }
        val station = StationModel(
            id = "st-news",
            name = "News",
            scope = StationScope.SELECTED_SHOWS.dbValue,
            mode = StationMode.MY_ORDER.dbValue,
            recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
            fallback = StationFallback.RETURN_TO_UP_NEXT.dbValue
        )
        fun lineupIds(resume: String?, benLatestPlayed: Boolean): List<String> {
            val details = StationWithDetails(
                station = station.copy(resumeEpisodeId = resume),
                shows = listOf(ben, verge, wave).mapIndexed { i, o -> StationShowModel(stationId = station.id, origin = o, priorityRank = i) },
                dismissals = emptyList(),
                detours = emptyList()
            )
            // Unplayed episodes only, as the app passes them; ben-2567 was heard earlier.
            val benEps = listOfNotNull(
                testBundle(ben, "$ben:2568", "Ep. 2568", fixedNow - 2 * hourMs, durationSec = 3600, stateSec = 700)
                    .takeIf { !benLatestPlayed },
                testBundle(ben, "$ben:2566", "Ep. 2566", fixedNow - 2 * dayMs, durationSec = 3600, stateSec = 1700),
                testBundle(ben, "$ben:2565", "Ep. 2565", fixedNow - 3 * dayMs, durationSec = 3600)
            )
            val lineup = StationSelectionEngine.buildLineup(
                details = details,
                subscribedPodcasts = pods,
                episodesByOrigin = mapOf(
                    ben to benEps,
                    verge to listOf(testBundle(verge, "$verge:1", "Talk to your computer", fixedNow - 13 * hourMs, durationSec = 4000)),
                    wave to listOf(testBundle(wave, "$wave:1", "Phones", fixedNow - 20 * hourMs, durationSec = 4000))
                ),
                nowMs = fixedNow,
                zoneId = utc
            )
            return lineup.primaryItems.map { it.bundle.episode.id.substringAfterLast('/') }
        }

        // Nothing started yet: one episode per show, in order.
        assertEquals(listOf("ben:2568", "verge:1", "wave:1"), lineupIds(resume = null, benLatestPlayed = false))
        // Ben's latest on air: the others come next and Ben's next one waits for the next round.
        assertEquals(listOf("ben:2568", "verge:1", "wave:1", "ben:2566"), lineupIds(resume = "$ben:2568", benLatestPlayed = false))
        // Ben's latest finished and The Vergecast started: it carries on from there, not back to Ben.
        assertEquals(listOf("verge:1", "wave:1", "ben:2566"), lineupIds(resume = "$verge:1", benLatestPlayed = true))
        // A finished episode whose pointer wasn't replaced yet still moves the turn on.
        assertEquals(listOf("verge:1", "wave:1", "ben:2566"), lineupIds(resume = "$ben:2568", benLatestPlayed = true))
    }
}
