package app.hushpod.scanner

import app.hushpod.local.LocalAudio
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.SerializedPacing
import app.hushpod.api.db.model.ShowOrderingOverride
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
import app.hushpod.automute.matcher.ProfanityLevel
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

data class EpisodeCleanReadiness(
    val episodeId: String,
    val badge: ReadinessBadge = ReadinessBadge.NOT_PROCESSED,
    val hasError: Boolean = false,
    val processedUpToMs: Long = 0L,
    val sponsorSkipSavingsSec: Int = 0,
    val isDownloadedOnDisk: Boolean = false
) {
    /**
     * 4-part `hold_until_clean` readiness check for station tuning / candidate selection:
     * - Errors never pass unchecked audio.
     * - When sponsor skipping (`adPolicy != OFF`) is active, requires [ReadinessBadge.READY].
     * - When only word filtering is active, requires [ReadinessBadge.READY], [ReadinessBadge.WORD_MUTE_READY],
     *   or progressive `processedUpToMs >= minPlayableMs`.
     */
    fun isReadyForStrictHold(
        wordProtectionActive: Boolean,
        sponsorProtectionActive: Boolean,
        startPositionMs: Long = 0L
    ): Boolean {
        if (!wordProtectionActive && !sponsorProtectionActive) return true
        if (hasError) return false
        if (sponsorProtectionActive) {
            return badge == ReadinessBadge.READY
        }
        // Word protection only:
        if (badge == ReadinessBadge.READY || badge == ReadinessBadge.WORD_MUTE_READY) return true
        return processedUpToMs >= (startPositionMs + 5_000L)
    }
}

enum class LineupEntryKind {
    RESUME,
    DETOUR,
    FRESH,
    CONTINUATION
}

data class StationLineupItem(
    val bundle: PodcastEpisodeBundle,
    val podcast: PodcastModel,
    val kind: LineupEntryKind,
    val showType: ResolvedShowType,
    val freshBadge: String? = null,
    /** When today's episode of this show should arrive, for the "New around 8 AM · Skip to wait for it" chip. */
    val expectedNewAt: LocalTime? = null,
    val continuationReason: String? = null,
    val adjustedRemainingSec: Int = 0
)

data class DismissedTodayItem(
    val bundle: PodcastEpisodeBundle,
    val podcast: PodcastModel?,
    val dismissedAt: Long,
    val expiresDaily: Boolean = false
)

data class StationLineupResult(
    val station: StationModel,
    val dayStartCutoffMs: Long,
    val primaryItems: List<StationLineupItem>,
    val continuationItems: List<StationLineupItem>,
    val dismissedToday: List<DismissedTodayItem>,
    val effectiveFallback: StationFallback,
    val hasInfiniteContinuation: Boolean,
    val totalPrimaryAdjustedSec: Int,
    val hasMoreContinuationBeyondPage: Boolean = false,
    /** "One episode a day" shows with more to play, but not before tomorrow. */
    val moreTomorrowOrigins: Set<String> = emptySet()
) {
    val allPlayableItems: List<StationLineupItem>
        get() = primaryItems + continuationItems

    val countBadgeText: String
        get() {
            val total = primaryItems.size + continuationItems.size
            return when {
                total == 0 -> "0"
                hasMoreContinuationBeyondPage -> "${total}+"
                else -> total.toString()
            }
        }
}

data class StarterStationTemplate(
    val id: String,
    val name: String,
    val subtitle: String,
    val iconId: String,
    val accentColor: String,
    val build: (List<PodcastModel>, Map<String, List<PodcastEpisodeBundle>>, Int) -> Pair<StationModel, List<StationShowModel>>
)

/**
 * Pure, deterministic lineup selection engine for Scanner stations.
 */
object StationSelectionEngine {

    const val PAGE_LIMIT = 50
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24L * HOUR_MS

    /**
     * Start of the current station "radio day" anchored at `dayStartHour` (0..23) in [zoneId].
     * For example, if `dayStartHour == 4` and local time is 2:30 AM Tuesday, the current radio day
     * started at 4:00 AM Monday.
     */
    fun computeDayStartCutoffMs(
        nowMs: Long,
        dayStartHour: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val safeHour = dayStartHour.coerceIn(0, 23)
        val zonedNow = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val candidateToday = zonedNow.toLocalDate()
            .atTime(LocalTime.of(safeHour, 0))
            .atZone(zoneId)
        val start = if (zonedNow.isBefore(candidateToday)) {
            candidateToday.minusDays(1)
        } else {
            candidateToday
        }
        return start.toInstant().toEpochMilli()
    }

    fun resolveEffectiveFallback(station: StationModel): StationFallback {
        val requested = station.fallbackEnum
        // Non-ANYTIME recency explicitly caps the time window and disables KEEP_PLAYING continuation.
        if (station.recencyFilterEnum != StationRecencyFilter.ANYTIME && requested == StationFallback.KEEP_PLAYING) {
            return StationFallback.STOP
        }
        return requested
    }

    fun buildLineup(
        details: StationWithDetails,
        subscribedPodcasts: List<PodcastModel>,
        episodesByOrigin: Map<String, List<PodcastEpisodeBundle>>,
        readinessByEpisodeId: Map<String, EpisodeCleanReadiness> = emptyMap(),
        /**
         * Each show's latest episodes in every play state ([PlaybackOrchestrator.loadRecentHistoryByOrigin]).
         * [episodesByOrigin] holds only unplayed episodes, so a listener who keeps up with a daily show leaves
         * almost nothing there: without this, the show's schedule (news detection, "New around 8 AM") is
         * judged from what is left to play instead of what the show released.
         */
        historyByOrigin: Map<String, List<app.hushpod.api.db.model.PodcastEpisodeModel>> = emptyMap(),
        /**
         * When each show last had an episode finished, in seconds ([PlaybackOrchestrator.loadHeardAtByOrigin]).
         * [episodesByOrigin] can't tell: a finished episode is no longer in it. "One episode a day" needs this.
         */
        heardAtSecByOrigin: Map<String, Long> = emptyMap(),
        /**
         * Also offers what "One episode a day" holds back until later days. For getting episodes ready ahead of
         * time only, never for playing.
         */
        includeLaterDays: Boolean = false,
        /** Folder shows with Bleep words on. The others don't play on a station that filters everything first. */
        bleepedOrigins: Set<String> = emptySet(),
        effectiveSpeedForPodcast: (PodcastModel) -> Float = { details.station.speed ?: 1.0f },
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        continuationLimit: Int = PAGE_LIMIT
    ): StationLineupResult {
        val station = details.station
        val dayStartCutoffMs = computeDayStartCutoffMs(nowMs, station.dayStartHour, zoneId)
        val effectiveFallback = resolveEffectiveFallback(station)

        val podcastsByOrigin = subscribedPodcasts.associateBy { it.origin }
        val activeDismissals = details.dismissals.filter { !it.expiresDaily || it.dismissedAt >= dayStartCutoffMs }
        val dismissedIds = activeDismissals.mapTo(HashSet()) { it.episodeId }

        // Only the episodes this station looks up by id (dismissals, the resume pointer, detours) are indexed.
        // Copying every episode into a map per station cost ~60k puts per dial build with 8 stations.
        val wantedIds = HashSet<String>(dismissedIds.size + details.detours.size + 1).apply {
            addAll(dismissedIds)
            station.resumeEpisodeId?.let { add(it) }
            details.detours.forEach { add(it.episodeId) }
        }
        val allEpisodesById = HashMap<String, PodcastEpisodeBundle>(wantedIds.size * 2)
        if (wantedIds.isNotEmpty()) {
            for (list in episodesByOrigin.values) {
                for (b in list) if (b.episode.id in wantedIds) allEpisodesById[b.episode.id] = b
            }
        }

        val dismissedToday = activeDismissals
            .sortedByDescending { it.dismissedAt }
            .mapNotNull { d ->
                val bundle = allEpisodesById[d.episodeId] ?: return@mapNotNull null
                DismissedTodayItem(
                    bundle = bundle,
                    podcast = podcastsByOrigin[bundle.episode.origin],
                    dismissedAt = d.dismissedAt,
                    expiresDaily = d.expiresDaily
                )
            }

        // Folder shows (audiobooks) only play where the listener put them, and where every episode is filtered first
        // only with bleeping on.
        fun canPlayLocal(origin: String) =
            !LocalAudio.isLocal(origin) || !station.holdUntilClean || origin in bleepedOrigins
        val stationShows: List<StationShowModel> = when (station.scopeEnum) {
            StationScope.ALL_SHOWS -> {
                val explicitByOrigin = details.shows.associateBy { it.origin }
                subscribedPodcasts
                    .filterNot { LocalAudio.isLocal(it.origin) }
                    .sortedBy { it.fetchTitle().lowercase(Locale.ROOT) }
                    .mapIndexed { idx, pod ->
                        val prev = explicitByOrigin[pod.origin]
                        StationShowModel(
                            stationId = station.id,
                            origin = pod.origin,
                            priorityRank = prev?.priorityRank ?: idx,
                            orderingOverride = prev?.orderingOverride ?: ShowOrderingOverride.AUTO.dbValue,
                            serializedPacing = prev?.serializedPacing ?: SerializedPacing.ONE_PER_CYCLE.dbValue
                        )
                    }
                    .sortedBy { it.priorityRank }
            }
            StationScope.SELECTED_SHOWS -> details.orderedShows.filter { it.origin in podcastsByOrigin && canPlayLocal(it.origin) }
        }

        // Per-show episode lists, made only for the shows this station uses.
        val episodesOnlyCache = HashMap<String, List<app.hushpod.api.db.model.PodcastEpisodeModel>>()
        fun episodesOnlyFor(origin: String): List<app.hushpod.api.db.model.PodcastEpisodeModel> =
            episodesOnlyCache.getOrPut(origin) {
                val unplayed = episodesByOrigin[origin].orEmpty().map { it.episode }
                val history = historyByOrigin[origin].orEmpty()
                if (history.isEmpty()) {
                    unplayed
                } else {
                    val seen = HashSet<String>(unplayed.size + history.size)
                    (unplayed + history).filter { seen.add(it.id) }
                }
            }
        val classifiedByOrigin = HashMap<String, ClassifiedShow>(stationShows.size)
        for (show in stationShows) {
            val pod = podcastsByOrigin[show.origin] ?: continue
            val eps = episodesOnlyFor(show.origin)
            classifiedByOrigin[show.origin] = ShowTypeClassifier.classify(pod, eps, nowMs, zoneId)
        }

        fun isDownloaded(bundle: PodcastEpisodeBundle): Boolean {
            if (LocalAudio.isLocal(bundle.episode.origin)) return true
            if (bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value) return true
            return readinessByEpisodeId[bundle.episode.id]?.isDownloadedOnDisk == true
        }

        fun passesBaseEligibility(bundle: PodcastEpisodeBundle): Boolean {
            if (bundle.playState?.played == true) return false
            if (bundle.episode.id in dismissedIds) return false
            if (ShowTypeClassifier.isTrailerOrPromo(bundle.episode)) return false
            if (station.downloadedOnly && !isDownloaded(bundle)) return false
            val durFilter = station.durationFilterEnum
            if (durFilter != StationDurationFilter.ANY) {
                val dur = bundle.episode.duration
                if (dur <= 0 || !durFilter.matches(dur)) return false
            }
            return true
        }

        fun passesRecency(bundle: PodcastEpisodeBundle, classified: ClassifiedShow): Boolean {
            // Serial shows never skip episodes due to recency_filter.
            if (classified.type == ResolvedShowType.SERIAL) return true
            if (classified.type == ResolvedShowType.NEWS && classified.isAutoClassified) {
                if (nowMs - bundle.episode.pubDateMs > ShowTypeClassifier.AUTO_NEWS_MAX_AGE_MS) return false
            }
            return when (station.recencyFilterEnum) {
                StationRecencyFilter.ANYTIME -> true
                StationRecencyFilter.TODAY -> bundle.episode.pubDateMs >= dayStartCutoffMs
                StationRecencyFilter.LAST_24H -> (nowMs - bundle.episode.pubDateMs) <= DAY_MS
                StationRecencyFilter.PAST_WEEK -> (nowMs - bundle.episode.pubDateMs) <= 7L * DAY_MS
                StationRecencyFilter.PAST_MONTH -> (nowMs - bundle.episode.pubDateMs) <= 30L * DAY_MS
            }
        }

        fun computeAdjustedRemainingSec(bundle: PodcastEpisodeBundle, podcast: PodcastModel): Int {
            val rawDuration = bundle.episode.duration.coerceAtLeast(0)
            if (rawDuration <= 0) return 0
            val playedSec = if (bundle.playState?.played == true) rawDuration else (bundle.playState?.state ?: 0).coerceAtLeast(0)
            val sponsorSaved = readinessByEpisodeId[bundle.episode.id]?.sponsorSkipSavingsSec?.coerceAtLeast(0) ?: 0
            val contentLeft = (rawDuration - playedSec - sponsorSaved).coerceAtLeast(0)
            val speed = effectiveSpeedForPodcast(podcast).takeIf { !it.isNaN() && it > 0f } ?: 1.0f
            return (contentLeft / speed).toInt().coerceAtLeast(if (contentLeft > 0) 1 else 0)
        }

        fun makeItem(
            bundle: PodcastEpisodeBundle,
            podcast: PodcastModel,
            kind: LineupEntryKind,
            showType: ResolvedShowType,
            continuationReason: String? = null
        ): StationLineupItem {
            val ageMs = (nowMs - bundle.episode.pubDateMs).coerceAtLeast(0L)
            // A file's date is only its place in the book.
            val isLocal = LocalAudio.isLocal(podcast.origin)
            val freshBadge = if (!isLocal && bundle.episode.pubDateMs >= dayStartCutoffMs && ageMs <= 18L * HOUR_MS) {
                val hours = (ageMs / HOUR_MS).toInt()
                if (hours <= 0) "New today · Just now" else "New today · ${hours}h ago"
            } else null

            val expectedNewAt = if (!isLocal && freshBadge == null && kind == LineupEntryKind.FRESH) {
                val showEpisodes = episodesOnlyFor(podcast.origin)
                ShowTypeClassifier.estimateUpcomingDropTime(bundle.episode, showEpisodes, nowMs, zoneId)
            } else null

            return StationLineupItem(
                bundle = bundle,
                podcast = podcast,
                kind = kind,
                showType = showType,
                freshBadge = freshBadge,
                expectedNewAt = expectedNewAt,
                continuationReason = continuationReason,
                adjustedRemainingSec = computeAdjustedRemainingSec(bundle, podcast)
            )
        }

        val usedEpisodeIds = HashSet<String>()
        val primaryItems = ArrayList<StationLineupItem>()

        // 1. Mid-episode resume anchor (stays On Air if still unplayed & not dismissed)
        val resumeId = station.resumeEpisodeId?.takeIf { it.isNotBlank() }
        if (resumeId != null && resumeId !in dismissedIds) {
            val resumeBundle = allEpisodesById[resumeId]
            val resumePod = resumeBundle?.let {
                podcastsByOrigin[it.episode.origin] ?: PodcastModel(
                    origin = it.episode.origin,
                    link = it.episode.link,
                    title = it.episode.podcastTitle,
                    description = "",
                    author = it.episode.author,
                    imageUrl = it.episode.imageUrl.orEmpty(),
                    imageSeedColor = it.episode.imageSeedColor,
                    languageCode = "",
                    fileSize = 0L
                )
            }
            if (resumeBundle != null &&
                resumePod != null &&
                resumeBundle.playState?.played != true &&
                canPlayLocal(resumePod.origin) &&
                (!station.downloadedOnly || isDownloaded(resumeBundle))
            ) {
                val stType = classifiedByOrigin[resumePod.origin]?.type
                    ?: ShowTypeClassifier.classify(resumePod, episodesOnlyFor(resumePod.origin), nowMs, zoneId).type
                usedEpisodeIds += resumeId
                primaryItems += makeItem(resumeBundle, resumePod, LineupEntryKind.RESUME, stType)
            }
        }

        // The show whose turn it is: the one the station last started (on air now, or just ended and not yet
        // replaced). My order carries on from the show after it, so one show never takes two turns in a row.
        // Ids are "<origin>:<key>"; a finished episode isn't in the unplayed lists, so fall back to the prefix.
        val resumeOnAir = primaryItems.any { it.kind == LineupEntryKind.RESUME }
        val turnOrigin: String? = resumeId?.let { id ->
            allEpisodesById[id]?.episode?.origin
                ?: historyByOrigin.entries.firstOrNull { (_, eps) -> eps.any { it.id == id } }?.key
                ?: stationShows.map { it.origin }.filter { id.startsWith("$it:") }.maxByOrNull { it.length }
        }

        // 2. Explicit Station Detours ("Play next in [Station]") — bypass show scope/recency/duration filters unless played/dismissed
        for (detour in details.orderedDetours) {
            if (detour.episodeId in usedEpisodeIds || detour.episodeId in dismissedIds) continue
            val bundle = allEpisodesById[detour.episodeId] ?: continue
            if (bundle.playState?.played == true) continue
            if (!canPlayLocal(bundle.episode.origin)) continue
            if (station.downloadedOnly && !isDownloaded(bundle)) continue
            val pod = podcastsByOrigin[bundle.episode.origin]
                ?: PodcastModel(
                    origin = bundle.episode.origin,
                    link = bundle.episode.link,
                    title = bundle.episode.podcastTitle,
                    description = "",
                    author = bundle.episode.author,
                    imageUrl = bundle.episode.imageUrl.orEmpty(),
                    imageSeedColor = bundle.episode.imageSeedColor,
                    languageCode = "",
                    fileSize = 0L
                )
            val stType = classifiedByOrigin[pod.origin]?.type ?: ResolvedShowType.EPISODIC
            usedEpisodeIds += bundle.episode.id
            primaryItems += makeItem(bundle, pod, LineupEntryKind.DETOUR, stType)
        }

        // Helper: sort a serial show's unplayed eligible episodes in story order (season -> epNum -> multi-part -> pubDate ASC)
        fun serialOrderedCandidates(origin: String, bundles: List<PodcastEpisodeBundle>): List<PodcastEpisodeBundle> {
            return orderMultiPartEarlierFirst(
                origin,
                bundles.sortedWith(
                    compareBy<PodcastEpisodeBundle> { it.episode.season == null }
                        .thenBy { it.episode.season ?: Int.MAX_VALUE }
                        .thenBy { it.episode.episodeNumber == null }
                        .thenBy { it.episode.episodeNumber ?: Int.MAX_VALUE }
                        .thenBy { it.episode.pubDateMs }
                )
            )
        }

        // Per-show fresh candidates
        data class PerShowCandidates(
            val show: StationShowModel,
            val podcast: PodcastModel,
            val classified: ClassifiedShow,
            val freshCandidates: List<PodcastEpisodeBundle>,
            val continuationCandidates: List<PodcastEpisodeBundle>
        )

        fun heardToday(origin: String) = (heardAtSecByOrigin[origin] ?: 0L) * 1_000L >= dayStartCutoffMs

        val moreTomorrowOrigins = HashSet<String>()
        val perShowList = ArrayList<PerShowCandidates>(stationShows.size)
        for (show in stationShows) {
            val pod = podcastsByOrigin[show.origin] ?: continue
            val classified = classifiedByOrigin[show.origin] ?: continue
            val rawBundles = episodesByOrigin[show.origin].orEmpty()
                .sortedByDescending { it.episode.pubDateMs }

            if (LocalAudio.isLocal(show.origin)) {
                val fresh = localCandidates(
                    parts = rawBundles.filter { it.episode.id !in usedEpisodeIds },
                    allInOrder = show.serializedPacingEnum == SerializedPacing.CONTINUOUS,
                    onAirToday = resumeOnAir && turnOrigin == show.origin,
                    dismissedIds = dismissedIds,
                    dayStartCutoffMs = dayStartCutoffMs
                )
                if (fresh.isEmpty() && heardToday(show.origin) && rawBundles.any { it.playState?.played != true }) {
                    moreTomorrowOrigins += show.origin
                }
                perShowList += PerShowCandidates(show, pod, classified, fresh, emptyList())
                continue
            }

            when (classified.type) {
                ResolvedShowType.NEWS -> {
                    // News shows consider ONLY the single latest non-trailer episode in the feed.
                    // If that latest episode is already played, dismissed, or ineligible, News never falls back to older news.
                    val latestNonTrailer = rawBundles.firstOrNull { !ShowTypeClassifier.isTrailerOrPromo(it.episode) }
                    val fresh = if (latestNonTrailer != null &&
                        latestNonTrailer.episode.id !in usedEpisodeIds &&
                        passesBaseEligibility(latestNonTrailer) &&
                        passesRecency(latestNonTrailer, classified)
                    ) {
                        listOf(latestNonTrailer)
                    } else {
                        emptyList()
                    }
                    perShowList += PerShowCandidates(show, pod, classified, fresh, emptyList())
                }

                ResolvedShowType.SERIAL -> {
                    val eligibleAll = serialOrderedCandidates(
                        pod.origin,
                        rawBundles.filter { it.episode.id !in usedEpisodeIds && passesBaseEligibility(it) }
                    )
                    val pacing = show.serializedPacingEnum
                    val playedOneToday = heardToday(show.origin)
                    // The on-air episode is this show's one for today, like one already played today.
                    val onAirToday = resumeOnAir && turnOrigin == show.origin
                    val fresh = when {
                        station.modeEnum == StationMode.CATCH_UP -> eligibleAll
                        pacing == SerializedPacing.CONTINUOUS -> eligibleAll
                        playedOneToday || onAirToday -> emptyList()
                        else -> eligibleAll.take(1)
                    }
                    if (fresh.isEmpty() && playedOneToday && eligibleAll.isNotEmpty()) moreTomorrowOrigins += show.origin
                    // What's left waits for its own day, also when the station keeps playing: after today's episode
                    // there is nothing more from this show until tomorrow.
                    val cont = if (includeLaterDays) {
                        val freshIds = fresh.mapTo(HashSet()) { it.episode.id }
                        eligibleAll.filterNot { it.episode.id in freshIds }
                    } else {
                        emptyList()
                    }
                    perShowList += PerShowCandidates(show, pod, classified, fresh, cont)
                }

                ResolvedShowType.EPISODIC -> {
                    val eligibleBase = rawBundles.filter { it.episode.id !in usedEpisodeIds && passesBaseEligibility(it) }
                    val recencyMatched = eligibleBase.filter { passesRecency(it, classified) }
                    val overrideOrder = show.orderingOverrideEnum

                    val (fresh, cont) = when {
                        station.modeEnum == StationMode.CATCH_UP -> {
                            val chrono = orderMultiPartEarlierFirst(pod.origin, recencyMatched.sortedBy { it.episode.pubDateMs })
                            chrono to emptyList()
                        }
                        overrideOrder == ShowOrderingOverride.OLDEST_FIRST -> {
                            val chrono = orderMultiPartEarlierFirst(pod.origin, recencyMatched.sortedBy { it.episode.pubDateMs })
                            chrono.take(1) to chrono.drop(1)
                        }
                        station.recencyFilterEnum == StationRecencyFilter.ANYTIME &&
                            (station.modeEnum == StationMode.MY_ORDER ||
                                station.modeEnum == StationMode.NEWEST_FIRST ||
                                station.modeEnum == StationMode.SHORTEST_FIRST) -> {
                            // Cadence-aware under ANYTIME: latest unplayed episode per show is "fresh"
                            // (with multi-part earlier-part-first check so Part 1 plays before Part 2!).
                            val multiOrdered = fixLatestMultiPartFirst(pod.origin, recencyMatched)
                            val top = multiOrdered.take(1)
                            val topIds = top.mapTo(HashSet()) { it.episode.id }
                            top to multiOrdered.filterNot { it.episode.id in topIds }
                        }
                        else -> {
                            // Explicit recency filter (e.g. TODAY / PAST_WEEK): all recency-matching unplayed episodes are fresh candidates
                            val multiOrdered = fixLatestMultiPartFirst(pod.origin, recencyMatched)
                            val freshIds = multiOrdered.mapTo(HashSet()) { it.episode.id }
                            val older = eligibleBase.filterNot { it.episode.id in freshIds }
                            multiOrdered to older
                        }
                    }
                    perShowList += PerShowCandidates(show, pod, classified, fresh, cont)
                }
            }
        }

        // My order walks the shows starting after the one whose turn it is; that show comes last, so its next
        // episode waits for the next round instead of playing right after this one.
        fun <T> rotatedAfterTurn(list: List<T>, origin: (T) -> String): List<T> {
            val idx = turnOrigin?.let { o -> list.indexOfFirst { origin(it) == o } } ?: -1
            return if (idx < 0) list else list.drop(idx + 1) + list.take(idx + 1)
        }

        // 3. Mode ordering of fresh candidates
        val modeOrderedFresh: List<StationLineupItem> = when (station.modeEnum) {
            StationMode.MY_ORDER -> {
                // Walk shows in user priority order round-by-round (if a show has multiple fresh candidates, e.g. CONTINUOUS serial or TODAY filter)
                val out = ArrayList<StationLineupItem>()
                val walk = rotatedAfterTurn(perShowList) { it.show.origin }
                val maxDepth = walk.maxOfOrNull { it.freshCandidates.size } ?: 0
                for (round in 0 until maxDepth) {
                    for (entry in walk) {
                        if (entry.show.serializedPacingEnum == SerializedPacing.CONTINUOUS &&
                            entry.classified.type == ResolvedShowType.SERIAL
                        ) {
                            if (round == 0) {
                                for (b in entry.freshCandidates) {
                                    if (usedEpisodeIds.add(b.episode.id)) {
                                        out += makeItem(b, entry.podcast, LineupEntryKind.FRESH, entry.classified.type)
                                    }
                                }
                            }
                        } else {
                            val b = entry.freshCandidates.getOrNull(round) ?: continue
                            if (usedEpisodeIds.add(b.episode.id)) {
                                out += makeItem(b, entry.podcast, LineupEntryKind.FRESH, entry.classified.type)
                            }
                        }
                    }
                }
                out
            }

            StationMode.NEWEST_FIRST -> {
                val flat = ArrayList<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>>()
                for (entry in perShowList) {
                    for (b in entry.freshCandidates) {
                        flat += Triple(b, entry.podcast, entry.classified.type)
                    }
                }
                // Transitive global sort by pubDate DESC, then preserve same-show serial & multi-part order in-place.
                val sortedDesc = flat.sortedByDescending { it.first.episode.pubDateMs }
                val ordered = preserveShowStoryAndArcOrder(sortedDesc, serialOrder = true)
                ordered.mapNotNull { (b, pod, type) ->
                    if (usedEpisodeIds.add(b.episode.id)) makeItem(b, pod, LineupEntryKind.FRESH, type) else null
                }
            }

            StationMode.SHORTEST_FIRST -> {
                val flat = ArrayList<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>>()
                for (entry in perShowList) {
                    for (b in entry.freshCandidates) {
                        flat += Triple(b, entry.podcast, entry.classified.type)
                    }
                }
                val sorted = flat.sortedWith(
                    compareBy<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>> {
                        // Unknown / <= 0 durations always sort last in SHORTEST_FIRST
                        it.first.episode.duration <= 0
                    }.thenBy {
                        val d = it.first.episode.duration
                        if (d <= 0) Int.MAX_VALUE else d
                    }.thenByDescending {
                        it.first.episode.pubDateMs
                    }
                )
                val ordered = preserveShowStoryAndArcOrder(sorted, serialOrder = true)
                ordered.mapNotNull { (b, pod, type) ->
                    if (usedEpisodeIds.add(b.episode.id)) makeItem(b, pod, LineupEntryKind.FRESH, type) else null
                }
            }

            StationMode.CATCH_UP -> {
                // Today's news first, in show order: each news show's latest episode, with the same rules as the
                // other play styles (latest only, never an older one, gone once stale). Sorted in by date it would
                // land behind the whole backlog and only play once stale.
                val news = perShowList
                    .filter { it.classified.type == ResolvedShowType.NEWS }
                    .flatMap { entry -> entry.freshCandidates.map { Triple(it, entry.podcast, entry.classified.type) } }
                // Then the backlog of EPISODIC + SERIAL shows, oldest first.
                val flat = ArrayList<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>>()
                for (entry in perShowList) {
                    if (entry.classified.type == ResolvedShowType.NEWS) continue
                    for (b in entry.freshCandidates) {
                        flat += Triple(b, entry.podcast, entry.classified.type)
                    }
                }
                val sorted = flat.sortedWith(
                    compareBy<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>> { it.first.episode.pubDateMs }
                        .thenBy { it.first.episode.season ?: Int.MAX_VALUE }
                        .thenBy { it.first.episode.episodeNumber ?: Int.MAX_VALUE }
                )
                val ordered = news + preserveShowStoryAndArcOrder(sorted, serialOrder = true)
                ordered.mapNotNull { (b, pod, type) ->
                    if (usedEpisodeIds.add(b.episode.id)) makeItem(b, pod, LineupEntryKind.FRESH, type) else null
                }
            }
        }

        primaryItems += modeOrderedFresh

        // 4. KEEP_PLAYING continuation backlog ("Then more unplayed episodes")
        val continuationItems = ArrayList<StationLineupItem>()
        var hasMoreContinuationBeyondPage = false
        if (effectiveFallback == StationFallback.KEEP_PLAYING && continuationLimit > 0) {
            val nonNews = rotatedAfterTurn(
                perShowList.filter { it.classified.type != ResolvedShowType.NEWS && it.continuationCandidates.isNotEmpty() }
            ) { it.show.origin }
            when (station.modeEnum) {
                StationMode.MY_ORDER -> {
                    val maxDepth = nonNews.maxOfOrNull { it.continuationCandidates.size } ?: 0
                    outer@ for (round in 0 until maxDepth) {
                        for (entry in nonNews) {
                            val b = entry.continuationCandidates.getOrNull(round) ?: continue
                            if (b.episode.id in usedEpisodeIds) continue
                            if (continuationItems.size >= continuationLimit) {
                                hasMoreContinuationBeyondPage = true
                                break@outer
                            }
                            usedEpisodeIds += b.episode.id
                            val reason = if (entry.classified.type == ResolvedShowType.SERIAL) "Next in series" else "Older unplayed"
                            continuationItems += makeItem(b, entry.podcast, LineupEntryKind.CONTINUATION, entry.classified.type, reason)
                        }
                    }
                }
                else -> {
                    val flat = ArrayList<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>>()
                    for (entry in nonNews) {
                        for (b in entry.continuationCandidates) {
                            if (b.episode.id !in usedEpisodeIds) {
                                flat += Triple(b, entry.podcast, entry.classified.type)
                            }
                        }
                    }
                    val sorted = when (station.modeEnum) {
                        StationMode.SHORTEST_FIRST -> flat.sortedWith(
                            compareBy<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>> { it.first.episode.duration <= 0 }
                                .thenBy { if (it.first.episode.duration <= 0) Int.MAX_VALUE else it.first.episode.duration }
                                .thenByDescending { it.first.episode.pubDateMs }
                        )
                        StationMode.CATCH_UP -> flat.sortedBy { it.first.episode.pubDateMs }
                        else -> flat.sortedByDescending { it.first.episode.pubDateMs }
                    }
                    for ((b, pod, type) in sorted) {
                        if (b.episode.id in usedEpisodeIds) continue
                        if (continuationItems.size >= continuationLimit) {
                            hasMoreContinuationBeyondPage = true
                            break
                        }
                        usedEpisodeIds += b.episode.id
                        val reason = if (type == ResolvedShowType.SERIAL) "Next in series" else "Older unplayed"
                        continuationItems += makeItem(b, pod, LineupEntryKind.CONTINUATION, type, reason)
                    }
                }
            }
        }

        val totalPrimarySec = primaryItems.sumOf { it.adjustedRemainingSec }
        return StationLineupResult(
            station = station,
            dayStartCutoffMs = dayStartCutoffMs,
            primaryItems = primaryItems,
            continuationItems = continuationItems,
            dismissedToday = dismissedToday,
            effectiveFallback = effectiveFallback,
            hasInfiniteContinuation = effectiveFallback == StationFallback.KEEP_PLAYING &&
                (continuationItems.isNotEmpty() || hasMoreContinuationBeyondPage),
            totalPrimaryAdjustedSec = totalPrimarySec,
            hasMoreContinuationBeyondPage = hasMoreContinuationBeyondPage,
            moreTomorrowOrigins = moreTomorrowOrigins
        )
    }

    /**
     * What a folder show gives a station: its unplayed parts in order. A book is never shuffled, thinned by length
     * or left out for its date, and "One part a day" holds in every play style: after today's part there is nothing
     * more until tomorrow, not even when the station keeps playing. A part skipped today doesn't bring the next one
     * forward either, because that would tell the story out of order.
     */
    internal fun localCandidates(
        parts: List<PodcastEpisodeBundle>,
        allInOrder: Boolean,
        onAirToday: Boolean,
        dismissedIds: Set<String>,
        dayStartCutoffMs: Long
    ): List<PodcastEpisodeBundle> {
        val unplayed = parts.filter { it.playState?.played != true }.sortedBy { it.episode.pubDateMs }
        if (allInOrder) return unplayed.filter { it.episode.id !in dismissedIds }
        val heardToday = parts.any { p ->
            val state = p.playState ?: return@any false
            // Listened to, not only marked as played to catch up. `lastUpdate` is in seconds.
            state.played && state.state > 0 && state.lastUpdate * 1_000L >= dayStartCutoffMs
        }
        if (heardToday || onAirToday) return emptyList()
        return listOfNotNull(unplayed.firstOrNull()?.takeIf { it.episode.id !in dismissedIds })
    }

    /**
     * Reorders multi-part groups within a chronological list so Part 1 always precedes Part 2
     * (bounded within a 45-day window per arc).
     */
    private fun orderMultiPartEarlierFirst(
        origin: String,
        bundles: List<PodcastEpisodeBundle>
    ): List<PodcastEpisodeBundle> {
        // A folder's files have their order already; "Part 1" in two chapter titles isn't a hint there.
        if (bundles.size <= 1 || LocalAudio.isLocal(origin)) return bundles
        val byStem = LinkedHashMap<String, MutableList<Pair<Int, PodcastEpisodeBundle>>>()
        for (b in bundles) {
            val key = ShowTypeClassifier.extractMultiPartKey(origin, b.episode.title) ?: continue
            byStem.getOrPut(key.normalizedStem) { ArrayList() }.add(key.partNumber to b)
        }
        val sortedByStem = byStem.filterValues { it.size > 1 }.mapValues { (_, list) ->
            ArrayDeque(list.sortedWith(compareBy<Pair<Int, PodcastEpisodeBundle>> { it.first }.thenBy { it.second.episode.pubDateMs }).map { it.second })
        }
        if (sortedByStem.isEmpty()) return bundles

        return bundles.map { b ->
            val key = ShowTypeClassifier.extractMultiPartKey(origin, b.episode.title)
            val queue = key?.let { sortedByStem[it.normalizedStem] }
            if (queue != null && queue.isNotEmpty()) queue.removeFirst() else b
        }
    }

    /**
     * Post-sort in-place reordering across occupied slot indices:
     * - For SERIAL shows, orders that show's items by season -> episodeNumber -> multi-part -> pubDate ASC.
     * - For EPISODIC multi-part arcs (within 45 days), orders Part 1 -> Part 2 -> ...
     */
    private fun preserveShowStoryAndArcOrder(
        items: List<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>>,
        serialOrder: Boolean
    ): List<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>> {
        if (items.size <= 1) return items
        val result = items.toMutableList()
        if (serialOrder) {
            val serialSlotsByOrigin = LinkedHashMap<String, MutableList<Int>>()
            items.forEachIndexed { idx, (_, pod, type) ->
                if (type == ResolvedShowType.SERIAL) {
                    serialSlotsByOrigin.getOrPut(pod.origin) { ArrayList() }.add(idx)
                }
            }
            for ((origin, slots) in serialSlotsByOrigin) {
                if (slots.size <= 1) continue
                val ordered = orderMultiPartEarlierFirst(
                    origin,
                    slots.map { result[it].first }.sortedWith(
                        compareBy<PodcastEpisodeBundle> { it.episode.season == null }
                            .thenBy { it.episode.season ?: Int.MAX_VALUE }
                            .thenBy { it.episode.episodeNumber == null }
                            .thenBy { it.episode.episodeNumber ?: Int.MAX_VALUE }
                            .thenBy { it.episode.pubDateMs }
                    )
                ).associateBy { it.episode.id }
                val slotByEpisodeId = slots.associate { result[it].first.episode.id to result[it] }
                val sortedItems = ordered.keys.mapNotNull { slotByEpisodeId[it] }
                slots.forEachIndexed { i, slotIdx ->
                    sortedItems.getOrNull(i)?.let { result[slotIdx] = it }
                }
            }
        }
        // Multi-part arcs across non-serial shows
        val arcSlotsByStem = LinkedHashMap<String, MutableList<Int>>()
        result.forEachIndexed { idx, (b, pod, type) ->
            if (type != ResolvedShowType.SERIAL) {
                val key = ShowTypeClassifier.extractMultiPartKey(pod.origin, b.episode.title)
                if (key != null) {
                    arcSlotsByStem.getOrPut(key.normalizedStem) { ArrayList() }.add(idx)
                }
            }
        }
        for ((stem, slots) in arcSlotsByStem) {
            if (slots.size <= 1) continue
            val anchorPub = result[slots.first()].first.episode.pubDateMs
            if (slots.any { kotlin.math.abs(result[it].first.episode.pubDateMs - anchorPub) > 45L * DAY_MS }) continue
            val origin = result[slots.first()].second.origin
            val ordered = slots.map { result[it] }.sortedWith(
                compareBy<Triple<PodcastEpisodeBundle, PodcastModel, ResolvedShowType>> {
                    ShowTypeClassifier.extractMultiPartKey(origin, it.first.episode.title)?.partNumber ?: Int.MAX_VALUE
                }.thenBy { it.first.episode.pubDateMs }
            )
            slots.forEachIndexed { i, slotIdx -> result[slotIdx] = ordered[i] }
        }
        return result
    }

    /**
     * For newest-first episodic feeds: if the newest unplayed episode is e.g. "Part 2" and "Part 1"
     * is also unplayed within the same multi-part stem, promotes Part 1 ahead of Part 2!
     */
    private fun fixLatestMultiPartFirst(
        origin: String,
        newestFirstBundles: List<PodcastEpisodeBundle>
    ): List<PodcastEpisodeBundle> {
        if (newestFirstBundles.size <= 1) return newestFirstBundles
        val out = ArrayList<PodcastEpisodeBundle>(newestFirstBundles.size)
        val emitted = HashSet<String>(newestFirstBundles.size)
        val keyed = newestFirstBundles.associateWith { b ->
            ShowTypeClassifier.extractMultiPartKey(origin, b.episode.title)
        }
        for (b in newestFirstBundles) {
            if (b.episode.id in emitted) continue
            val key = keyed[b]
            if (key != null) {
                val sameArc = newestFirstBundles
                    .filter { other ->
                        other.episode.id !in emitted &&
                            keyed[other]?.normalizedStem == key.normalizedStem &&
                            kotlin.math.abs(other.episode.pubDateMs - b.episode.pubDateMs) <= 45L * DAY_MS
                    }
                    .sortedWith(compareBy<PodcastEpisodeBundle> { keyed[it]?.partNumber ?: Int.MAX_VALUE }.thenBy { it.episode.pubDateMs })
                for (arcItem in sameArc) {
                    if (emitted.add(arcItem.episode.id)) out += arcItem
                }
            } else if (emitted.add(b.episode.id)) {
                out += b
            }
        }
        return out
    }

    // ---- 5 Starter Station Templates ----

    val STARTER_TEMPLATES: List<StarterStationTemplate> = listOf(
        StarterStationTemplate(
            id = "morning_commute",
            name = "Morning Commute",
            subtitle = "Daily news & morning drops · Balanced · 1.5×",
            iconId = "Coffee",
            accentColor = "#D0BCFF",
            build = { podcasts, episodesByOrigin, sortOrder ->
                val nowMs = System.currentTimeMillis()
                val zone = ZoneId.systemDefault()
                val matched = podcasts.filter { pod ->
                    val eps = episodesByOrigin[pod.origin].orEmpty().map { it.episode }
                    val cls = ShowTypeClassifier.classify(pod, eps, nowMs, zone)
                    val cats = pod.categoriesJson.lowercase(Locale.ROOT)
                    val morningDrops = eps.take(10).count {
                        val h = Instant.ofEpochMilli(it.pubDateMs).atZone(zone).hour
                        h in 3..11
                    }
                    cls.type == ResolvedShowType.NEWS ||
                        cats.contains("news") ||
                        (cls.distinctReleaseDays14d >= 8 && morningDrops >= 3)
                }.ifEmpty { podcasts.take(5) }

                val station = StationModel(
                    id = UUID.randomUUID().toString(),
                    name = "Morning Commute",
                    iconId = "Coffee",
                    accentColor = "#D0BCFF",
                    sortOrder = sortOrder,
                    scope = StationScope.SELECTED_SHOWS.dbValue,
                    mode = StationMode.MY_ORDER.dbValue,
                    durationFilter = StationDurationFilter.ANY.dbValue,
                    recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
                    dayStartHour = 4,
                    keepOfflineCount = 5,
                    fallback = StationFallback.KEEP_PLAYING.dbValue,
                    filterLevel = ProfanityLevel.STANDARD.name,
                    filterExplicit = false,
                    filterReligious = false,
                    adPolicy = AdPolicyMode.AUTO_SKIP.name,
                    speed = 1.5f,
                    holdUntilClean = false
                )
                val shows = matched.mapIndexed { idx, p ->
                    StationShowModel(stationId = station.id, origin = p.origin, priorityRank = idx)
                }
                station to shows
            }
        ),
        StarterStationTemplate(
            id = "afternoon_commute",
            name = "Afternoon Commute",
            subtitle = "Weekly deep-dives (>45m) · Balanced · 1.5×",
            iconId = "Car",
            accentColor = "#F7B98B",
            build = { podcasts, episodesByOrigin, sortOrder ->
                val nowMs = System.currentTimeMillis()
                val zone = ZoneId.systemDefault()
                val matched = podcasts.filter { pod ->
                    val eps = episodesByOrigin[pod.origin].orEmpty().map { it.episode }
                    val cls = ShowTypeClassifier.classify(pod, eps, nowMs, zone)
                    val knownDurs = eps.take(10).map { it.duration }.filter { it > 0 }.sorted()
                    val medianDur = if (knownDurs.isNotEmpty()) knownDurs[knownDurs.size / 2] else 0
                    cls.type != ResolvedShowType.NEWS && cls.distinctReleaseDays14d in 1..6 && medianDur >= 40 * 60
                }.ifEmpty { podcasts.take(6) }

                val station = StationModel(
                    id = UUID.randomUUID().toString(),
                    name = "Afternoon Commute",
                    iconId = "Car",
                    accentColor = "#F7B98B",
                    sortOrder = sortOrder,
                    scope = StationScope.SELECTED_SHOWS.dbValue,
                    mode = StationMode.NEWEST_FIRST.dbValue,
                    durationFilter = StationDurationFilter.ANY.dbValue,
                    recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
                    keepOfflineCount = 5,
                    fallback = StationFallback.KEEP_PLAYING.dbValue,
                    filterLevel = ProfanityLevel.STANDARD.name,
                    filterExplicit = false,
                    filterReligious = false,
                    adPolicy = AdPolicyMode.AUTO_SKIP.name,
                    speed = 1.5f,
                    holdUntilClean = false
                )
                val shows = matched.mapIndexed { idx, p ->
                    StationShowModel(stationId = station.id, origin = p.origin, priorityRank = idx)
                }
                station to shows
            }
        ),
        StarterStationTemplate(
            id = "quick_listens",
            name = "Quick Listens (< 20m)",
            subtitle = "All shows · Shortest first · Under 20m · 1.2×",
            iconId = "Bolt",
            accentColor = "#93C5FD",
            build = { _, _, sortOrder ->
                val station = StationModel(
                    id = UUID.randomUUID().toString(),
                    name = "Quick Listens",
                    iconId = "Bolt",
                    accentColor = "#93C5FD",
                    sortOrder = sortOrder,
                    scope = StationScope.ALL_SHOWS.dbValue,
                    mode = StationMode.SHORTEST_FIRST.dbValue,
                    durationFilter = StationDurationFilter.UNDER_20M.dbValue,
                    recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
                    keepOfflineCount = 5,
                    fallback = StationFallback.KEEP_PLAYING.dbValue,
                    filterLevel = ProfanityLevel.STANDARD.name,
                    filterExplicit = false,
                    filterReligious = false,
                    adPolicy = AdPolicyMode.AUTO_SKIP.name,
                    speed = 1.2f,
                    holdUntilClean = false
                )
                station to emptyList()
            }
        ),
        StarterStationTemplate(
            id = "family_carpool",
            name = "Family Carpool",
            subtitle = "Kid-safe · Family-friendly · Wait until checked",
            iconId = "Heart",
            accentColor = "#A7F3D0",
            build = { podcasts, _, sortOrder ->
                // Never explicit shows: kids/family shows, else any clean show, else no shows at all.
                val kidsShows = podcasts.filter {
                    val cats = it.categoriesJson.lowercase(Locale.ROOT)
                    !it.explicit && (cats.contains("kids") || cats.contains("family"))
                }
                val cleanShows = kidsShows.ifEmpty {
                    podcasts.filter { !it.explicit }
                }

                val station = StationModel(
                    id = UUID.randomUUID().toString(),
                    name = "Family Carpool",
                    iconId = "Heart",
                    accentColor = "#A7F3D0",
                    sortOrder = sortOrder,
                    scope = StationScope.SELECTED_SHOWS.dbValue,
                    mode = StationMode.MY_ORDER.dbValue,
                    durationFilter = StationDurationFilter.ANY.dbValue,
                    recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
                    keepOfflineCount = 5,
                    fallback = StationFallback.KEEP_PLAYING.dbValue,
                    filterLevel = ProfanityLevel.STRICT.name,
                    filterExplicit = true,
                    filterReligious = true,
                    adPolicy = AdPolicyMode.AUTO_SKIP.name,
                    speed = 1.0f,
                    holdUntilClean = true
                )
                val shows = cleanShows.mapIndexed { idx, p ->
                    StationShowModel(stationId = station.id, origin = p.origin, priorityRank = idx)
                }
                station to shows
            }
        ),
        StarterStationTemplate(
            id = "offline_ready",
            name = "Offline Ready",
            subtitle = "All downloaded episodes · Newest first",
            iconId = "Headphones",
            accentColor = "#C4B5FD",
            build = { _, _, sortOrder ->
                val station = StationModel(
                    id = UUID.randomUUID().toString(),
                    name = "Offline Ready",
                    iconId = "Headphones",
                    accentColor = "#C4B5FD",
                    sortOrder = sortOrder,
                    scope = StationScope.ALL_SHOWS.dbValue,
                    mode = StationMode.NEWEST_FIRST.dbValue,
                    durationFilter = StationDurationFilter.ANY.dbValue,
                    recencyFilter = StationRecencyFilter.ANYTIME.dbValue,
                    downloadedOnly = true,
                    keepOfflineCount = null,
                    fallback = StationFallback.KEEP_PLAYING.dbValue,
                    filterLevel = null,
                    filterExplicit = null,
                    filterReligious = null,
                    adPolicy = null,
                    speed = null,
                    holdUntilClean = false
                )
                station to emptyList()
            }
        )
    )
}
