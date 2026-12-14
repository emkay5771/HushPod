package app.hushpod.scanner

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.room.withTransaction
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.ListModel
import app.hushpod.api.db.model.MediaMetadataExtra
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationDismissalModel
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.api.download.FeedTranscriptFetcher
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.pipeline.AutoMuteAnalyzer
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.manager.DownloadManager
import app.hushpod.utils.getEpisodeId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class DialChannelDescriptor(
    val source: ActivePlaybackSource,
    val title: String,
    val subtitle: String,
    val iconId: String,
    val accentColor: String,
    val badgeCountText: String,
    val hasUnseen: Boolean,
    val stationDetails: StationWithDetails? = null,
    val playlist: ListModel? = null
)

data class ResolvedPlaybackPlaylist(
    val source: ActivePlaybackSource,
    val mediaItems: List<MediaItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val holdingAllUnchecked: Boolean = false
)

/**
 * Coordinates channel tuning (`upnext` | `station:<id>` | `list:<id>`), mid-episode resume,
 * station-scoped dismiss, `hold_until_clean` candidate skipping, fallback rollover, and global completion cleanup.
 */
object PlaybackOrchestrator {

    const val COMMAND_TUNE_SOURCE = "app.hushpod.COMMAND_TUNE_SOURCE"
    const val COMMAND_TUNE_ADJACENT = "app.hushpod.COMMAND_TUNE_ADJACENT"
    const val COMMAND_STATION_DISMISS_CURRENT = "app.hushpod.COMMAND_STATION_DISMISS_CURRENT"

    const val EXTRA_SOURCE_RAW = "source_raw"
    const val EXTRA_AUTO_PLAY = "auto_play"
    const val EXTRA_DIRECTION = "direction"

    /**
     * Ordered list of channels on the Scanner dial:
     * Slot 0: `Up Next` (`upnext`)
     * Slots 1..M: Active Stations (`station:<id>`)
     * Slots M+1..K: Enabled Playlists (`list:<id>`) when `showPlaylistsOnScanner == true`
     */
    suspend fun getOrderedDialChannels(
        db: AppDatabase,
        settingsRepository: SettingsRepository
    ): List<DialChannelDescriptor> = withContext(Dispatchers.IO) {
        val showPlaylists = settingsRepository.scanner.showPlaylistsOnScanner.first()
        val seenTimestamps = settingsRepository.scanner.channelSeenTimestamps.first()

        val upNextRows = db.playbackQueue().getQueueSync()
        val stations = db.stations().getActiveStationsSync()
        val playlists = if (showPlaylists) db.lists().getScannerListsSync() else emptyList()

        val subscribedOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
        val podcasts = db.podcasts().allSync().filter { it.origin in subscribedOrigins }
        val neededOrigins = if (stations.any { it.station.scopeEnum == StationScope.ALL_SHOWS }) {
            podcasts.mapTo(HashSet()) { it.origin }
        } else {
            stations.flatMapTo(HashSet()) { s -> s.shows.map { it.origin } }
        }
        val episodesByOrigin = HashMap<String, List<PodcastEpisodeBundle>>(neededOrigins.size)
        for (origin in neededOrigins) {
            if (origin in subscribedOrigins) {
                episodesByOrigin[origin] = db.podcastEpisodes().get(origin, limit = 40, offset = 0)
            }
        }

        val out = ArrayList<DialChannelDescriptor>(1 + stations.size + playlists.size)

        // Slot 0: Up Next
        out += DialChannelDescriptor(
            source = ActivePlaybackSource.UpNext,
            title = "Up Next",
            subtitle = "Manual queue",
            iconId = "UpNext",
            accentColor = "#F7B98B",
            badgeCountText = upNextRows.size.toString(),
            hasUnseen = false
        )

        // Stations
        for (details in stations) {
            val source = ActivePlaybackSource.Station(details.station.id)
            val lineup = StationSelectionEngine.buildLineup(
                details = details,
                subscribedPodcasts = podcasts,
                episodesByOrigin = episodesByOrigin,
                continuationLimit = 4
            )
            val seenAt = seenTimestamps[source.raw] ?: 0L
            val newestPubDate = lineup.primaryItems
                .filter { it.kind == LineupEntryKind.FRESH }
                .maxOfOrNull { it.bundle.episode.pubDate } ?: 0L
            out += DialChannelDescriptor(
                source = source,
                title = details.station.name,
                subtitle = details.station.modeEnum.label,
                iconId = details.station.iconId,
                accentColor = details.station.accentColor,
                badgeCountText = lineup.countBadgeText,
                hasUnseen = newestPubDate > seenAt && lineup.primaryItems.isNotEmpty(),
                stationDetails = details
            )
        }

        // Enabled Playlists
        for (list in playlists) {
            val source = ActivePlaybackSource.Playlist(list.id)
            val displayName = if (list.isSystemList && list.id == -2) "Favorites" else list.name
            val seenAt = seenTimestamps[source.raw] ?: 0L
            out += DialChannelDescriptor(
                source = source,
                title = displayName,
                subtitle = "Playlist",
                iconId = list.iconId ?: if (list.id == -2) "Heart" else "Playlist",
                accentColor = list.accentColor ?: "#93C5FD",
                badgeCountText = list.itemCount.toString(),
                hasUnseen = list.updatedAt > seenAt && list.itemCount > 0,
                playlist = list
            )
        }

        out
    }

    /**
     * Persists outgoing station/playlist resume anchor & current episode playhead before switching channels.
     */
    suspend fun saveOutgoingPlayerState(
        context: Context,
        db: AppDatabase,
        outgoingSource: ActivePlaybackSource,
        currentEpisodeId: String?,
        currentPositionMs: Long,
        durationMs: Long,
        playbackState: Int
    ) = withContext(Dispatchers.IO) {
        if (currentEpisodeId.isNullOrBlank()) return@withContext
        val isFinished = playbackState == Player.STATE_ENDED ||
            (durationMs > 1000L && (durationMs - currentPositionMs) < 90_000L)

        if (!isFinished && currentPositionMs > 0L) {
            val sec = (currentPositionMs / 1000L).toInt().coerceAtLeast(1)
            db.podcastEpisodePlayStates().initStateIgnore(currentEpisodeId)
            db.podcastEpisodePlayStates().saveState(currentEpisodeId, sec)
        }

        when (outgoingSource) {
            is ActivePlaybackSource.Station -> {
                db.stations().setResumeEpisodeId(
                    stationId = outgoingSource.stationId,
                    episodeId = if (isFinished) null else currentEpisodeId
                )
            }
            is ActivePlaybackSource.Playlist -> {
                db.lists().setResumeEpisodeId(
                    id = outgoingSource.listId,
                    episodeId = if (isFinished) null else currentEpisodeId
                )
            }
            is ActivePlaybackSource.UpNext -> Unit
        }
    }

    /**
     * Builds the playable Media3 playlist for [targetSource] (capped to 50 items per page),
     * applying `hold_until_clean` candidate selection when tuning a station.
     */
    suspend fun buildPlaylistForSource(
        context: Context,
        db: AppDatabase,
        settingsRepository: SettingsRepository,
        targetSource: ActivePlaybackSource,
        specificStartEpisodeId: String? = null,
        visitedRolloverStations: Set<String> = emptySet()
    ): ResolvedPlaybackPlaylist? = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        when (targetSource) {
            is ActivePlaybackSource.UpNext -> {
                val queued = db.playbackQueue().getQueueSync()
                val lastId = specificStartEpisodeId
                    ?: PlaybackStatePrefs.loadLastPlayingEpisodeId(appCtx)
                    ?: queued.firstOrNull()?.episodeId

                val ids = buildList {
                    if (!lastId.isNullOrBlank()) add(lastId)
                    queued.forEach { if (it.episodeId != lastId) add(it.episodeId) }
                }
                if (ids.isEmpty()) return@withContext null
                val byId = db.podcastEpisodes().getByIds(ids).associateBy { it.episode.id }
                val orderedBundles = ids.mapNotNull { byId[it] }
                if (orderedBundles.isEmpty()) return@withContext null

                val first = orderedBundles.first()
                val startPosMs = if (first.playState?.played == true) 0L else ((first.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
                ResolvedPlaybackPlaylist(
                    source = ActivePlaybackSource.UpNext,
                    mediaItems = orderedBundles.map { it.createMediaItem(appCtx).withResumeFromState(it) },
                    startIndex = 0,
                    startPositionMs = startPosMs
                )
            }

            is ActivePlaybackSource.Playlist -> {
                val listModel = db.lists().getSync(targetSource.listId) ?: return@withContext null
                val listItems = db.listItems().getAllSync(targetSource.listId)
                val episodeBundles = listItems.mapNotNull { item ->
                    if (item.listItem.isPodcast) null else item.episode?.let { ep ->
                        db.podcastEpisodes().getSyncNullable(ep.id)
                    }
                }.filter { bundle ->
                    // Unplayed episodes, or the explicitly requested/resumed episode
                    bundle.playState?.played != true || bundle.episode.id == specificStartEpisodeId
                }

                if (episodeBundles.isEmpty()) return@withContext null

                val anchorId = specificStartEpisodeId ?: listModel.resumeEpisodeId
                val startIdx = anchorId?.let { id ->
                    episodeBundles.indexOfFirst { it.episode.id == id }.takeIf { it >= 0 }
                } ?: 0

                val paged = episodeBundles.drop(startIdx).take(StationSelectionEngine.PAGE_LIMIT)
                if (paged.isEmpty()) return@withContext null
                val first = paged.first()
                db.lists().setResumeEpisodeId(listModel.id, first.episode.id)
                val startPosMs = if (first.playState?.played == true) 0L else ((first.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
                ResolvedPlaybackPlaylist(
                    source = targetSource,
                    mediaItems = paged.map { it.createMediaItem(appCtx).withResumeFromState(it) },
                    startIndex = 0,
                    startPositionMs = startPosMs
                )
            }

            is ActivePlaybackSource.Station -> {
                val details = db.stations().getStationSync(targetSource.stationId) ?: return@withContext null
                db.stations().pruneExpiredDismissals(
                    stationId = details.station.id,
                    cutoffEpochMs = System.currentTimeMillis() - 14L * 86_400_000L
                )

                val subscribedOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
                val podcasts = db.podcasts().allSync().filter { it.origin in subscribedOrigins }
                val neededOrigins = if (details.station.scopeEnum == StationScope.ALL_SHOWS) {
                    podcasts.mapTo(HashSet()) { it.origin }
                } else {
                    (details.shows.map { it.origin } +
                        details.detours.mapNotNull { db.podcastEpisodes().getSyncNullable(it.episodeId)?.episode?.origin })
                        .toHashSet()
                }
                val episodesByOrigin = HashMap<String, List<PodcastEpisodeBundle>>(neededOrigins.size)
                for (origin in neededOrigins) {
                    episodesByOrigin[origin] = db.podcastEpisodes().get(origin, limit = 100, offset = 0)
                }

                val autoMuteDao = AutoMuteDatabase.getInstance(appCtx).dao()
                val statusesById = autoMuteDao.getAllStatuses().associateBy { it.episodeId }
                val processedMap = AutoMuteAnalyzer.processedUpToMsByEpisode.value

                val readinessMap = HashMap<String, EpisodeCleanReadiness>()
                episodesByOrigin.values.flatten().forEach { bundle ->
                    val epId = bundle.episode.id
                    val st = statusesById[epId]
                    val badge = st?.badge?.let { runCatching { ReadinessBadge.valueOf(it) }.getOrNull() }
                        ?: ReadinessBadge.NOT_PROCESSED
                    val localFile = bundle.episode.craftDownloadFile(appCtx, createDir = false)
                    readinessMap[epId] = EpisodeCleanReadiness(
                        episodeId = epId,
                        badge = badge,
                        hasError = !st?.errorMessage.isNullOrBlank(),
                        processedUpToMs = processedMap[epId] ?: 0L,
                        isDownloadedOnDisk = localFile.exists() && localFile.length() > 0L
                    )
                }

                val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.first()
                val podcastSpeeds = HashMap<String, Float>()
                for (pod in podcasts) {
                    podcastSpeeds[pod.origin] = settingsRepository.behavior.podcastPlaybackSpeed(pod.origin).first()
                }

                val lineup = StationSelectionEngine.buildLineup(
                    details = details,
                    subscribedPodcasts = podcasts,
                    episodesByOrigin = episodesByOrigin,
                    readinessByEpisodeId = readinessMap,
                    effectiveSpeedForPodcast = { pod ->
                        details.station.speed?.takeIf { it > 0f }
                            ?: podcastSpeeds[pod.origin]?.takeIf { it > 0f }
                            ?: globalSpeed
                    },
                    continuationLimit = StationSelectionEngine.PAGE_LIMIT
                )

                var candidates = lineup.allPlayableItems.map { it.bundle }
                if (specificStartEpisodeId != null) {
                    val idx = candidates.indexOfFirst { it.episode.id == specificStartEpisodeId }
                    if (idx > 0) {
                        val picked = candidates[idx]
                        candidates = listOf(picked) + candidates.filterIndexed { i, _ -> i != idx }
                    } else if (idx < 0) {
                        db.podcastEpisodes().getSyncNullable(specificStartEpisodeId)?.let { b ->
                            candidates = listOf(b) + candidates
                        }
                    }
                }

                // Empty station lineup -> apply station fallback (ROLLOVER_STATION / RETURN_TO_UP_NEXT / STOP)
                if (candidates.isEmpty()) {
                    return@withContext resolveEmptyStationFallback(
                        context = appCtx,
                        db = db,
                        settingsRepository = settingsRepository,
                        station = details.station,
                        effectiveFallback = lineup.effectiveFallback,
                        visitedRolloverStations = visitedRolloverStations + details.station.id
                    )
                }

                val pagedCandidates = candidates.take(StationSelectionEngine.PAGE_LIMIT)
                val stationProfile = StationAudioProfile.fromStation(details.station)
                val globalWordMuting = settingsRepository.hushCast.wordMutingEnabled.first()
                val globalFilters = HushCastPrefs.getFilterSettings(appCtx)
                val globalAdPolicy = settingsRepository.hushCast.adPolicyMode.first()
                val globalWait = HushCastPrefs.isWaitForFilteringBeforePlay(appCtx)

                var chosenStartIndex = 0
                var holdingAllUnchecked = false

                // 4-part hold_until_clean station candidate check:
                // Skip unready/errored leading candidates to the first ready candidate; if 0 are ready, hold on index 0
                // and kick off urgent download/analysis so "On air · Checking audio…" resolves automatically.
                if (details.station.holdUntilClean && specificStartEpisodeId == null) {
                    val readyIdx = pagedCandidates.indexOfFirst { bundle ->
                        val origin = bundle.episode.origin
                        val podWord = settingsRepository.hushCast.podcastWordMuting(origin).first()
                        val podLevel = HushCastPrefs.getPodcastProfanityLevel(appCtx, origin)
                        val podAd = autoMuteDao.getPodcastAdPolicy(origin)?.policyMode?.let {
                            runCatching { AdPolicyMode.valueOf(it) }.getOrNull()
                        }
                        val policy = AudioPolicyResolver.resolve(
                            episodeId = bundle.episode.id,
                            episodeOverride = HushCastEngineBridge.episodeAudioOverrideFlow.value,
                            activeStation = stationProfile,
                            podcastWordMuting = podWord,
                            podcastProfanityLevel = podLevel,
                            podcastAdPolicy = podAd,
                            podcastSpeed = podcastSpeeds[origin],
                            globalWordMuting = globalWordMuting,
                            globalFilters = globalFilters,
                            globalAdPolicy = globalAdPolicy,
                            globalSpeed = globalSpeed,
                            globalWaitForFiltering = globalWait
                        )
                        val wordProt = policy.wordMutingEnabled && (
                            policy.filterSettings.profanity != app.hushpod.automute.matcher.ProfanityLevel.OFF ||
                                policy.filterSettings.explicit ||
                                policy.filterSettings.religious
                            )
                        val sponsorProt = policy.adPolicy != AdPolicyMode.OFF
                        val startMs = ((bundle.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
                        val readiness = readinessMap[bundle.episode.id] ?: EpisodeCleanReadiness(bundle.episode.id)
                        readiness.isReadyForStrictHold(wordProt, sponsorProt, startMs)
                    }

                    if (readyIdx >= 0) {
                        chosenStartIndex = readyIdx
                    } else {
                        chosenStartIndex = 0
                        holdingAllUnchecked = true
                    }
                    // Ensure unready leading candidates begin downloading/analyzing immediately
                    val muteMode = settingsRepository.hushCast.muteActionMode.first()
                    val toKickOff = if (readyIdx > 0) pagedCandidates.take(readyIdx) else pagedCandidates.take(2)
                    for (unready in toKickOff) {
                        kickOffUrgentCleanAudio(appCtx, db, unready, muteMode)
                    }
                }

                // Reorder so chosenStartIndex plays first, followed by remaining ready & deferred candidates
                val orderedForPlayer = if (chosenStartIndex > 0) {
                    listOf(pagedCandidates[chosenStartIndex]) +
                        pagedCandidates.filterIndexed { i, _ -> i != chosenStartIndex }
                } else {
                    pagedCandidates
                }

                val first = orderedForPlayer.first()
                db.stations().setResumeEpisodeId(details.station.id, first.episode.id)
                val startPosMs = if (first.playState?.played == true) 0L else ((first.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)

                ResolvedPlaybackPlaylist(
                    source = targetSource,
                    mediaItems = orderedForPlayer.map { it.createMediaItem(appCtx).withResumeFromState(it) },
                    startIndex = 0,
                    startPositionMs = startPosMs,
                    holdingAllUnchecked = holdingAllUnchecked
                )
            }
        }
    }

    private suspend fun resolveEmptyStationFallback(
        context: Context,
        db: AppDatabase,
        settingsRepository: SettingsRepository,
        station: app.hushpod.api.db.model.StationModel,
        effectiveFallback: StationFallback,
        visitedRolloverStations: Set<String>
    ): ResolvedPlaybackPlaylist? {
        return when (effectiveFallback) {
            StationFallback.ROLLOVER_STATION -> {
                val targetId = station.rolloverStationId?.takeIf { it.isNotBlank() && it !in visitedRolloverStations }
                    ?: return null
                buildPlaylistForSource(
                    context = context,
                    db = db,
                    settingsRepository = settingsRepository,
                    targetSource = ActivePlaybackSource.Station(targetId),
                    visitedRolloverStations = visitedRolloverStations
                )
            }
            StationFallback.RETURN_TO_UP_NEXT -> {
                buildPlaylistForSource(
                    context = context,
                    db = db,
                    settingsRepository = settingsRepository,
                    targetSource = ActivePlaybackSource.UpNext
                )
            }
            StationFallback.KEEP_PLAYING, StationFallback.STOP -> null
        }
    }

    suspend fun kickOffUrgentCleanAudio(
        context: Context,
        db: AppDatabase,
        bundle: PodcastEpisodeBundle,
        actionMode: app.hushpod.automute.dsp.MuteActionMode
    ) {
        val localFile = bundle.episode.craftDownloadFile(context, createDir = false)
        val isDownloaded = bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value &&
            localFile.exists() && localFile.length() > 0L
        if (!isDownloaded) {
            runCatching {
                DownloadManager.downloadEpisode(
                    context = context,
                    db = db,
                    episodeId = bundle.episode.id,
                    auto = true
                )
            }
            return
        }
        val autoMuteDao = AutoMuteDatabase.getInstance(context).dao()
        val status = autoMuteDao.getStatus(bundle.episode.id)
        if (status?.badge == ReadinessBadge.READY.name || status?.badge == ReadinessBadge.ANALYZING.name) return
        runCatching {
            val feedTranscript = FeedTranscriptFetcher.fetchBestForAnalysis(bundle.episode)
            EpisodeAnalysisWorker.enqueueAnalyzeNow(
                context = context,
                episodeId = bundle.episode.id,
                audioPath = localFile.absolutePath,
                actionMode = actionMode,
                episodeTitle = bundle.episode.title,
                feedTranscriptRaw = feedTranscript?.raw,
                feedTranscriptMime = feedTranscript?.mime ?: bundle.episode.transcriptType
            )
        }
    }

    /**
     * Dismisses [episodeId] within [stationId] ONLY (does NOT mark played globally or affect other stations/Up Next).
     */
    suspend fun dismissEpisodeFromStation(
        db: AppDatabase,
        stationId: String,
        episodeId: String,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.stations().upsertDismissal(
                StationDismissalModel(
                    stationId = stationId,
                    episodeId = episodeId,
                    dismissedAt = nowMs
                )
            )
            db.stations().removeDetourEpisode(stationId, episodeId)
            val current = db.stations().getStationSync(stationId)?.station
            if (current?.resumeEpisodeId == episodeId) {
                db.stations().setResumeEpisodeId(stationId, null, nowMs)
            }
        }
    }

    /**
     * Restores a dismissed episode back into [stationId]'s lineup for today.
     */
    suspend fun restoreDismissedEpisode(
        db: AppDatabase,
        stationId: String,
        episodeId: String
    ) = withContext(Dispatchers.IO) {
        db.stations().removeDismissal(stationId, episodeId)
    }

    /**
     * Global completion cleanup across all stations and auto-removing playlists whenever an episode is finished.
     */
    suspend fun onEpisodeCompletedGlobally(
        db: AppDatabase,
        episodeId: String,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.stations().onEpisodeCompletedGlobally(episodeId, nowMs)
            db.lists().clearResumeForCompletedEpisode(episodeId, nowMs)
            db.listItems().removeCompletedEpisodeFromAutoRemoveLists(episodeId)
        }
        HushCastEngineBridge.clearEpisodeAudioOverrideIfMatches(episodeId)
    }

    private fun MediaItem.withResumeFromState(bundle: PodcastEpisodeBundle): MediaItem {
        val resumeMs = if (bundle.playState?.played == true) 0L else ((bundle.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
        if (resumeMs <= 0L) return this
        val extras = Bundle(mediaMetadata.extras ?: Bundle()).apply {
            putLong(MediaMetadataExtra.RESUME_AT.name, resumeMs)
        }
        return buildUpon()
            .setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }
}
