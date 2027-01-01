package app.hushpod.scanner

import android.content.Context
import android.os.Bundle
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.room.withTransaction
import app.hushpod.SettingsKeys
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.api.db.model.ListModel
import app.hushpod.api.db.model.MediaMetadataExtra
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationDismissalModel
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.api.db.model.SystemLists
import app.hushpod.api.download.FeedTranscriptFetcher
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.pipeline.AutoMuteAnalyzer
import app.hushpod.automute.storage.AdSegmentEntity
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.manager.DownloadManager
import app.hushpod.ui.scanner.labelRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * One accent per channel, used by every surface (dial, dock, popover, Now Playing pill, mini-player rail,
 * lineup sheet): Up Next is peach, a playlist without its own colour is sky.
 */
object ChannelAccent {
    const val UP_NEXT = "#F7B98B"
    const val PLAYLIST_DEFAULT = "#93C5FD"

    fun hexFor(station: StationWithDetails?, playlist: ListModel?): String = when {
        station != null -> station.station.accentColor
        playlist != null -> playlist.accentColor ?: PLAYLIST_DEFAULT
        else -> UP_NEXT
    }
}

data class DialChannelDescriptor(
    val source: ActivePlaybackSource,
    val title: String,
    val subtitle: String,
    val iconId: String,
    val accentColor: String,
    val badgeCountText: String,
    val hasUnseen: Boolean,
    val stationDetails: StationWithDetails? = null,
    val playlist: ListModel? = null,
    /** Station lineup built together with the dial, so the Scanner can show any channel's card without another query. */
    val lineup: StationLineupResult? = null,
    /** First few unplayed items for Up Next / playlist channels (same purpose as [lineup]). */
    val previewBundles: List<PodcastEpisodeBundle> = emptyList(),
    /** Newest content time (new drop, Up Next addition, playlist edit). The UI compares it with the channel's
     *  last-tuned time for the unseen dot, so marking a channel seen never needs a lineup rebuild. */
    val newestContentAt: Long = 0L,
    /** A playlist that is playing but isn't shown on the Scanner: on the dial only while it plays. */
    val isGuest: Boolean = false
)

data class ResolvedPlaybackPlaylist(
    val source: ActivePlaybackSource,
    val mediaItems: List<MediaItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val holdingAllUnchecked: Boolean = false,
    /** Non-critical DB/network follow-up (resume save, dismissal pruning, urgent analysis kick-off) to run after playback starts. */
    val postTuneWork: (suspend () -> Unit)? = null
)

/**
 * Coordinates channel tuning (`upnext` | `station:<id>` | `list:<id>`), mid-episode resume,
 * station-scoped dismiss, `hold_until_clean` candidate skipping, fallback rollover, and global completion cleanup.
 */
object PlaybackOrchestrator {

    const val COMMAND_TUNE_SOURCE = "app.hushpod.COMMAND_TUNE_SOURCE"
    const val COMMAND_TUNE_ADJACENT = "app.hushpod.COMMAND_TUNE_ADJACENT"
    const val COMMAND_STATION_DISMISS_CURRENT = "app.hushpod.COMMAND_STATION_DISMISS_CURRENT"
    /** Skip the playing episode (station: until tomorrow; playlist: to the next item). Returns a [SkipResult]. */
    const val COMMAND_SKIP_EPISODE = "app.hushpod.COMMAND_SKIP_EPISODE"
    /** Undo a skip by its [SkipResult.tokenId] ([EXTRA_TOKEN_ID]). */
    const val COMMAND_UNDO_SKIP = "app.hushpod.COMMAND_UNDO_SKIP"
    /** Mark the playing episode played and go on to the next one. Returns a [SkipResult]; undo with [COMMAND_UNDO_SKIP]. */
    const val COMMAND_MARK_PLAYED_AND_NEXT = "app.hushpod.COMMAND_MARK_PLAYED_AND_NEXT"
    const val EXTRA_TOKEN_ID = "token_id"

    const val EXTRA_SOURCE_RAW = "source_raw"
    const val EXTRA_AUTO_PLAY = "auto_play"
    const val EXTRA_DIRECTION = "direction"
    private const val PREVIEW_ROWS = 5
    internal const val RECENT_HISTORY_PER_SHOW = 18

    internal suspend fun loadEpisodesByOriginBatched(
        db: AppDatabase,
        origins: Collection<String>,
        extraEpisodeIds: Collection<String> = emptyList(),
        downloadedOnly: Boolean = false
    ): Map<String, List<PodcastEpisodeBundle>> {
        val cleanOrigins = origins.filter { it.isNotBlank() }.distinct()
        val episodesByOrigin = HashMap<String, MutableList<PodcastEpisodeBundle>>(cleanOrigins.size)
        for (chunk in cleanOrigins.chunked(250)) {
            val rows = if (downloadedOnly) {
                db.podcastEpisodes().getDownloadedUnplayedByOriginsLight(
                    chunk,
                    PodcastEpisodeDownloadState.DOWNLOADED.value
                )
            } else {
                db.podcastEpisodes().getUnplayedByOriginsLight(chunk)
            }
            for (bundle in rows) {
                episodesByOrigin.getOrPut(bundle.episode.origin) { ArrayList() }.add(bundle)
            }
        }
        // Folder shows count as downloaded, and the parts heard lately tell "One part a day" that today's is done.
        val local = cleanOrigins.filter(app.hushpod.local.LocalAudio::isLocal)
        if (local.isNotEmpty()) {
            if (downloadedOnly) {
                for (bundle in db.podcastEpisodes().getUnplayedByOriginsLight(local)) {
                    episodesByOrigin.getOrPut(bundle.episode.origin) { ArrayList() }.add(bundle)
                }
            }
            val sinceSec = System.currentTimeMillis() / 1000L - 2 * 86_400L
            for (bundle in db.localAudio().partsFinishedSince(local, sinceSec)) {
                episodesByOrigin.getOrPut(bundle.episode.origin) { ArrayList() }.add(bundle)
            }
        }
        val cleanIds = extraEpisodeIds.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isNotEmpty()) {
            val existingIds = episodesByOrigin.values.flatten().mapTo(HashSet()) { it.episode.id }
            val missingIds = cleanIds.filter { it !in existingIds }
            for (chunk in missingIds.chunked(250)) {
                for (bundle in db.podcastEpisodes().getByIds(chunk)) {
                    episodesByOrigin.getOrPut(bundle.episode.origin) { ArrayList() }.add(bundle)
                }
            }
        }
        return episodesByOrigin
    }

    /** When each show last had an episode finished, for [StationSelectionEngine.buildLineup]'s `heardAtSecByOrigin`. */
    internal suspend fun loadHeardAtByOrigin(db: AppDatabase): Map<String, Long> {
        // A station's day started at most 25 hours ago, on the day the clocks change.
        val sinceSec = System.currentTimeMillis() / 1000L - 2 * 86_400L
        return db.podcastEpisodePlayStates().showsHeardSince(sinceSec).associate { it.origin to it.heardAtSec }
    }

    /**
     * Each show's latest episodes in every play state, for [StationSelectionEngine.buildLineup]'s
     * `historyByOrigin`: the show's schedule (news detection, "New around 8 AM") comes from what it released,
     * not from the few episodes a listener who keeps up has left unplayed. 18 per show matches the wizard's
     * [loadRecentEpisodesByOriginBatched], so its preview and the real lineup judge shows the same way.
     */
    internal suspend fun loadRecentHistoryByOrigin(
        db: AppDatabase,
        origins: Collection<String>,
        perOriginLimit: Int = RECENT_HISTORY_PER_SHOW
    ): Map<String, List<app.hushpod.api.db.model.PodcastEpisodeModel>> {
        val clean = origins.filter { it.isNotBlank() }.distinct()
        val out = HashMap<String, List<app.hushpod.api.db.model.PodcastEpisodeModel>>(clean.size)
        for (origin in clean) {
            out[origin] = db.podcastEpisodes().getRecentScheduleLight(origin, perOriginLimit)
        }
        return out
    }

    /**
     * Loads up to [perOriginLimit] recent episodes per origin across ALL play states (played and unplayed)
     * strictly for accurate cadence, weekday, and drop-time inference in Station Wizard/Editor.
     */
    internal suspend fun loadRecentEpisodesByOriginBatched(
        db: AppDatabase,
        origins: Collection<String>,
        perOriginLimit: Int = 18
    ): Map<String, List<PodcastEpisodeBundle>> {
        val cleanOrigins = origins.filter { it.isNotBlank() }.distinct()
        val out = HashMap<String, MutableList<PodcastEpisodeBundle>>(cleanOrigins.size)
        for (chunk in cleanOrigins.chunked(250)) {
            for (bundle in db.podcastEpisodes().getRecentByOriginsLight(chunk, perOriginLimit)) {
                out.getOrPut(bundle.episode.origin) { ArrayList() }.add(bundle)
            }
        }
        return out
    }

    internal suspend fun computeReadinessMap(
        context: Context,
        bundles: Collection<PodcastEpisodeBundle>,
        includeSponsorSavings: Boolean,
        checkDiskFiles: Boolean
    ): Map<String, EpisodeCleanReadiness> {
        if (bundles.isEmpty()) return emptyMap()
        val appCtx = context.applicationContext
        val autoMuteDao = AutoMuteDatabase.getInstance(appCtx).dao()
        // Only the rows for these episodes (every tune used to read the whole status table).
        val statusesById = HashMap<String, app.hushpod.automute.storage.EpisodeAnalysisStatusEntity>()
        for (chunk in bundles.map { it.episode.id }.distinct().chunked(500)) {
            autoMuteDao.getStatusesForEpisodes(chunk).associateByTo(statusesById) { it.episodeId }
        }
        val processedMap = AutoMuteAnalyzer.processedUpToMsByEpisode.value
        val adSegmentsByEpisode = if (includeSponsorSavings) {
            val out = HashMap<String, List<AdSegmentEntity>>()
            for (chunk in bundles.map { it.episode.id }.distinct().chunked(250)) {
                for (seg in autoMuteDao.getHighConfidenceAdSegmentsForEpisodes(chunk)) {
                    out.getOrPut(seg.episodeId) { ArrayList() }.let { (it as MutableList).add(seg) }
                }
            }
            out
        } else {
            emptyMap()
        }

        val readinessMap = HashMap<String, EpisodeCleanReadiness>(bundles.size)
        for (bundle in bundles) {
            val epId = bundle.episode.id
            if (epId in readinessMap) continue
            val st = statusesById[epId]
            val badge = st?.badge?.let { runCatching { ReadinessBadge.valueOf(it) }.getOrNull() }
                // The words are all there is to a book, so there's no waiting for its ads.
                ?.let { if (it == ReadinessBadge.WORD_MUTE_READY && app.hushpod.local.LocalAudio.isLocal(epId)) ReadinessBadge.READY else it }
                ?: ReadinessBadge.NOT_PROCESSED
            val playedMs = ((bundle.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
            val savedMs = if (includeSponsorSavings) {
                adSegmentsByEpisode[epId].orEmpty().sumOf { seg ->
                    val start = maxOf(seg.startMs, playedMs)
                    (seg.endMs - start).coerceAtLeast(0L)
                }
            } else {
                0L
            }
            val downloadedOnDisk = if (app.hushpod.local.LocalAudio.isLocal(bundle.episode.origin)) {
                true
            } else if (checkDiskFiles &&
                bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value
            ) {
                val f = bundle.episode.craftDownloadFile(appCtx, createDir = false)
                f.exists() && f.length() > 0L
            } else {
                bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value
            }
            readinessMap[epId] = EpisodeCleanReadiness(
                episodeId = epId,
                badge = badge,
                hasError = !st?.errorMessage.isNullOrBlank(),
                processedUpToMs = processedMap[epId] ?: 0L,
                sponsorSkipSavingsSec = (savedMs / 1000L).toInt().coerceAtLeast(0),
                isDownloadedOnDisk = downloadedOnDisk
            )
        }
        return readinessMap
    }

    /**
     * Resolves a playlist's items in order:
     * - Episode items (`isPodcast == false`) play in list order.
     * - Podcast items (`isPodcast == true`) resolve to that show's next eligible episode via [ShowTypeClassifier].
     */
    suspend fun resolvePlaylistBundles(
        db: AppDatabase,
        listId: Int,
        specificStartEpisodeId: String? = null,
        /** Already-loaded podcasts: the dial passes its copy instead of re-reading the table per playlist. */
        knownPodcasts: List<app.hushpod.api.db.model.PodcastModel>? = null
    ): List<PodcastEpisodeBundle> = withContext(Dispatchers.IO) {
        val smartFilterBundles: List<PodcastEpisodeBundle>? = when (listId) {
            SystemLists.DOWNLOADS.id -> db.podcastEpisodes().getDownloadedUnplayedSync()
            SystemLists.CONTINUE_PLAYING.id -> db.podcastEpisodes().getContinuePlayingSync()
            SystemLists.NEW_EPISODES.id -> db.podcastEpisodes().getNewEpisodesUnplayedSync()
            else -> null
        }
        if (smartFilterBundles != null) {
            if (specificStartEpisodeId != null && smartFilterBundles.none { it.episode.id == specificStartEpisodeId }) {
                val specific = db.podcastEpisodes().getByIds(listOf(specificStartEpisodeId)).firstOrNull()
                if (specific != null) return@withContext listOf(specific) + smartFilterBundles
            }
            return@withContext smartFilterBundles
        }

        val listItems = db.listItems().getAllSync(listId)
        if (listItems.isEmpty()) return@withContext emptyList()

        val directEpIds = listItems.mapNotNull { item ->
            if (!item.listItem.isPodcast) item.listItem.contentId else null
        }.distinct()
        val directById = if (directEpIds.isNotEmpty()) {
            directEpIds.chunked(250).flatMap { db.podcastEpisodes().getByIds(it) }.associateBy { it.episode.id }
        } else {
            emptyMap()
        }

        val showOrigins = listItems.mapNotNull { item ->
            if (item.listItem.isPodcast) item.listItem.contentId else null
        }.distinct()
        val episodesByOrigin = if (showOrigins.isNotEmpty()) {
            loadEpisodesByOriginBatched(db, showOrigins)
        } else {
            emptyMap()
        }
        val historyByOrigin = if (showOrigins.isNotEmpty()) loadRecentHistoryByOrigin(db, showOrigins) else emptyMap()
        val podcastsByOrigin = if (showOrigins.isNotEmpty()) {
            (knownPodcasts?.takeIf { known -> showOrigins.all { o -> known.any { it.origin == o } } } ?: db.podcasts().allSync())
                .filter { it.origin in showOrigins }.associateBy { it.origin }
        } else {
            emptyMap()
        }

        val nowMs = System.currentTimeMillis()
        val usedIds = HashSet<String>()
        val out = ArrayList<PodcastEpisodeBundle>(listItems.size)

        for (item in listItems) {
            if (!item.listItem.isPodcast) {
                val b = directById[item.listItem.contentId] ?: continue
                if (b.playState?.played != true || b.episode.id == specificStartEpisodeId) {
                    if (usedIds.add(b.episode.id)) out += b
                }
            } else {
                val origin = item.listItem.contentId
                val pod = podcastsByOrigin[origin] ?: continue
                val raw = episodesByOrigin[origin].orEmpty()
                    .filter { it.playState?.played != true && !ShowTypeClassifier.isTrailerOrPromo(it.episode) }
                if (raw.isEmpty()) continue
                val unplayedEps = raw.map { it.episode }
                val seenIds = unplayedEps.mapTo(HashSet()) { it.id }
                val scheduleEps = unplayedEps + historyByOrigin[origin].orEmpty().filter { seenIds.add(it.id) }
                val classified = ShowTypeClassifier.classify(pod, scheduleEps, nowMs)
                val nextBundle = when (classified.type) {
                    ResolvedShowType.SERIAL -> raw.sortedWith(
                        compareBy<PodcastEpisodeBundle> { it.episode.season == null }
                            .thenBy { it.episode.season ?: Int.MAX_VALUE }
                            .thenBy { it.episode.episodeNumber == null }
                            .thenBy { it.episode.episodeNumber ?: Int.MAX_VALUE }
                            .thenBy { it.episode.pubDateMs }
                    ).firstOrNull { it.episode.id !in usedIds }
                    ResolvedShowType.NEWS -> raw.maxByOrNull { it.episode.pubDateMs }?.takeIf { b ->
                        val ageOk = !classified.isAutoClassified ||
                            (nowMs - b.episode.pubDateMs <= ShowTypeClassifier.AUTO_NEWS_MAX_AGE_MS)
                        ageOk && b.episode.id !in usedIds
                    }
                    ResolvedShowType.EPISODIC -> raw.sortedByDescending { it.episode.pubDateMs }
                        .firstOrNull { it.episode.id !in usedIds }
                }
                if (nextBundle != null && usedIds.add(nextBundle.episode.id)) {
                    out += nextBundle
                }
            }
        }
        out
    }

    /**
     * Ordered list of channels on the Scanner dial:
     * Slot 0: `Up Next` (`upnext`)
     * Slots 1..M: Active Stations (`station:<id>`)
     * Slots M+1..K: Enabled Playlists (`list:<id>`) when `showPlaylistsOnScanner == true`
     */
    /**
     * Dial order (Up Next, active stations, Scanner playlists) without building any lineup.
     * Stepping to the adjacent channel only needs the order; [getOrderedDialChannels] builds
     * every station's lineup and is far too heavy to run on each ‹ / › press.
     */
    suspend fun getOrderedDialSources(
        db: AppDatabase,
        settingsRepository: SettingsRepository,
        activeSourceRaw: String? = null
    ): List<ActivePlaybackSource> = withContext(Dispatchers.IO) {
        val showPlaylists = settingsRepository.dataStore.data.first()[SettingsKeys.SCANNER_SHOW_PLAYLISTS] ?: true
        buildList {
            add(ActivePlaybackSource.UpNext)
            db.stations().getActiveStationsSync().forEach { add(ActivePlaybackSource.Station(it.station.id)) }
            if (showPlaylists) db.lists().getScannerListsSync().forEach { add(ActivePlaybackSource.Playlist(it.id)) }
            // A playing playlist that isn't on the Scanner is stepped from its own slot, not from CH 0.
            val active = activeSourceRaw?.let { PlaybackStatePrefs.parseSource(it) }
            if (active is ActivePlaybackSource.Playlist && none { it.raw == active.raw } && db.lists().getSync(active.listId) != null) {
                add(active)
            }
        }
    }

    /**
     * The Up Next episode you were partway through when you switched to a station or playlist. It lives only
     * in last_playing (the saved queue holds what comes AFTER it). Null while Up Next itself is playing.
     */
    suspend fun savedUpNextInProgressId(context: Context, db: AppDatabase): String? = withContext(Dispatchers.IO) {
        if (PlaybackStatePrefs.isUpNextActive(context)) return@withContext null
        val id = PlaybackStatePrefs.loadLastPlayingEpisodeId(context)?.takeIf { it.isNotBlank() } ?: return@withContext null
        val bundle = db.podcastEpisodes().getByIds(listOf(id)).firstOrNull() ?: return@withContext null
        if (bundle.playState?.played == true) null else id
    }

    /**
     * Only the Up Next slot of [getOrderedDialChannels]: a change to Up Next (add, remove, reorder, advance)
     * rebuilds this one channel instead of every station's lineup.
     */
    suspend fun buildUpNextChannel(
        db: AppDatabase,
        settingsRepository: SettingsRepository,
        context: Context? = null
    ): DialChannelDescriptor = withContext(Dispatchers.IO) {
        val prefs = settingsRepository.dataStore.data.first()
        val upNextIds = if (context != null) savedUpNextIds(context, db) else db.playbackQueue().getQueueSync().map { it.episodeId }
        upNextChannel(
            db = db,
            upNextIds = upNextIds,
            upNextLastAddedAt = prefs[SettingsKeys.SCANNER_UP_NEXT_LAST_ADDED_AT] ?: 0L,
            seenTimestamps = settingsRepository.scanner.channelSeenTimestamps.first(),
            context = context
        )
    }

    /** [context] translates the title and subtitle (the car shows them); without it they stay English. */
    private suspend fun upNextChannel(
        db: AppDatabase,
        upNextIds: List<String>,
        upNextLastAddedAt: Long,
        seenTimestamps: Map<String, Long>,
        context: Context? = null
    ): DialChannelDescriptor {
        val upNextSeenAt = seenTimestamps[ActivePlaybackSource.UpNext.raw] ?: 0L
        val ids = upNextIds.take(PREVIEW_ROWS)
        val byId = if (ids.isEmpty()) emptyMap() else db.podcastEpisodes().getByIds(ids).associateBy { it.episode.id }
        return DialChannelDescriptor(
            source = ActivePlaybackSource.UpNext,
            title = context?.getString(app.hushpod.R.string.scanner_channel_up_next) ?: "Up Next",
            subtitle = context?.getString(app.hushpod.R.string.scanner_popover_up_next_sub) ?: "Manual queue",
            iconId = "UpNext",
            accentColor = ChannelAccent.UP_NEXT,
            badgeCountText = upNextIds.size.toString(),
            hasUnseen = upNextIds.isNotEmpty() && upNextLastAddedAt > upNextSeenAt,
            newestContentAt = if (upNextIds.isNotEmpty()) upNextLastAddedAt else 0L,
            previewBundles = ids.mapNotNull { byId[it] }
        )
    }

    /** Up Next exactly as it will play when you switch back: the in-progress episode, then the saved queue. */
    suspend fun savedUpNextIds(context: Context, db: AppDatabase): List<String> = withContext(Dispatchers.IO) {
        (listOfNotNull(savedUpNextInProgressId(context, db)) + db.playbackQueue().getQueueSync().map { it.episodeId }).distinct()
    }

    suspend fun getOrderedDialChannels(
        db: AppDatabase,
        settingsRepository: SettingsRepository,
        context: Context? = null,
        activeSourceRaw: String? = null
    ): List<DialChannelDescriptor> = withContext(Dispatchers.IO) {
        val prefs = settingsRepository.dataStore.data.first()
        val showPlaylists = prefs[SettingsKeys.SCANNER_SHOW_PLAYLISTS] ?: true
        val upNextLastAddedAt = prefs[SettingsKeys.SCANNER_UP_NEXT_LAST_ADDED_AT] ?: 0L
        val seenTimestamps = settingsRepository.scanner.channelSeenTimestamps.first()

        // While a station plays, Up Next includes the episode you were partway through.
        val upNextIds = if (context != null) savedUpNextIds(context, db) else db.playbackQueue().getQueueSync().map { it.episodeId }
        val stations = db.stations().getActiveStationsSync()
        val shownPlaylists = if (showPlaylists) db.lists().getScannerListsSync() else emptyList()
        // A playing playlist that isn't on the Scanner gets a temporary slot so every surface names it correctly.
        val activeParsed = activeSourceRaw?.let { PlaybackStatePrefs.parseSource(it) }
        val guestList = (activeParsed as? ActivePlaybackSource.Playlist)
            ?.takeIf { a -> shownPlaylists.none { it.id == a.listId } }
            ?.let { db.lists().getSync(it.listId) }
        val playlists = shownPlaylists + listOfNotNull(guestList)

        val subscribedOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
        val podcasts = db.podcasts().allSync().filter { it.origin in subscribedOrigins }
        val neededOrigins = if (stations.any { it.station.scopeEnum == StationScope.ALL_SHOWS }) {
            podcasts.mapTo(HashSet()) { it.origin }
        } else {
            stations.flatMapTo(HashSet()) { s -> s.shows.map { it.origin } }
        }.filter { it in subscribedOrigins }
        val extraIds = stations.flatMap { s ->
            listOfNotNull(s.station.resumeEpisodeId) + s.detours.map { it.episodeId } + s.dismissals.map { it.episodeId }
        }
        val episodesByOrigin = loadEpisodesByOriginBatched(db, neededOrigins, extraIds)
        val historyByOrigin = loadRecentHistoryByOrigin(db, neededOrigins)
        val heardAtByOrigin = loadHeardAtByOrigin(db)
        val globalSpeed = prefs[SettingsKeys.BEHAVIOR_PLAYER_PLAYBACK_SPEED] ?: 1f
        val podcastSpeeds = HashMap<String, Float>(podcasts.size)
        for (pod in podcasts) {
            val speedKey = floatPreferencesKey("podcast_speed_${pod.origin.hashCode()}")
            val ps = prefs[speedKey] ?: 0f
            if (ps > 0f) podcastSpeeds[pod.origin] = ps
        }

        val bleepedOrigins = db.localAudio().bleepedOrigins().toSet()
        val out = ArrayList<DialChannelDescriptor>(1 + stations.size + playlists.size)

        // Slot 0: Up Next
        out += upNextChannel(db, upNextIds, upNextLastAddedAt, seenTimestamps, context)

        // Stations
        for (details in stations) {
            ensureActive()
            val source = ActivePlaybackSource.Station(details.station.id)
            val lineup = StationSelectionEngine.buildLineup(
                details = details,
                subscribedPodcasts = podcasts,
                episodesByOrigin = episodesByOrigin,
                historyByOrigin = historyByOrigin,
                heardAtSecByOrigin = heardAtByOrigin,
                bleepedOrigins = bleepedOrigins,
                effectiveSpeedForPodcast = { pod ->
                    details.station.speed?.takeIf { it > 0f }
                        ?: podcastSpeeds[pod.origin]?.takeIf { it > 0f }
                        ?: globalSpeed
                },
                continuationLimit = 4
            )
            val seenAt = seenTimestamps[source.raw] ?: 0L
            val newestPubDate = lineup.primaryItems
                .filter { it.kind == LineupEntryKind.FRESH }
                .maxOfOrNull { it.bundle.episode.pubDateMs } ?: 0L
            out += DialChannelDescriptor(
                source = source,
                title = details.station.name,
                subtitle = context?.getString(details.station.modeEnum.labelRes()) ?: details.station.modeEnum.label,
                iconId = details.station.iconId,
                accentColor = details.station.accentColor,
                badgeCountText = lineup.countBadgeText,
                hasUnseen = newestPubDate > seenAt && lineup.primaryItems.isNotEmpty(),
                newestContentAt = if (lineup.primaryItems.isNotEmpty()) newestPubDate else 0L,
                stationDetails = details,
                lineup = lineup
            )
        }

        // Enabled Playlists
        for (list in playlists) {
            ensureActive()
            val source = ActivePlaybackSource.Playlist(list.id)
            val sysList = list.systemList()
            val displayName = sysList?.label?.let { context?.getString(it) } ?: list.name
            val seenAt = seenTimestamps[source.raw] ?: 0L
            val resolvedItems = resolvePlaylistBundles(db, list.id, knownPodcasts = podcasts)
            val newestPub = resolvedItems.maxOfOrNull { it.episode.pubDateMs } ?: 0L
            out += DialChannelDescriptor(
                source = source,
                title = displayName,
                subtitle = context?.getString(app.hushpod.R.string.scanner_popover_playlist_sub) ?: "Playlist",
                iconId = list.iconId ?: when (sysList) {
                    SystemLists.FAVORITES -> "Heart"
                    SystemLists.DOWNLOADS -> "Downloads"
                    SystemLists.CONTINUE_PLAYING -> "ContinuePlaying"
                    SystemLists.NEW_EPISODES -> "NewEpisodes"
                    null -> "Playlist"
                },
                accentColor = list.accentColor ?: ChannelAccent.PLAYLIST_DEFAULT,
                badgeCountText = resolvedItems.size.toString(),
                hasUnseen = resolvedItems.isNotEmpty() && maxOf(list.createdAt, list.updatedAt, newestPub) > seenAt,
                newestContentAt = if (resolvedItems.isNotEmpty()) maxOf(list.createdAt, list.updatedAt, newestPub) else 0L,
                isGuest = list === guestList,
                playlist = list,
                previewBundles = resolvedItems.asSequence().filter { it.playState?.played != true }.take(PREVIEW_ROWS).toList()
            )
        }

        out
    }

    /**
     * Persists outgoing station/playlist resume anchor & current episode playhead before switching channels.
     */
    suspend fun saveOutgoingPlayerState(
        @Suppress("UNUSED_PARAMETER") context: Context,
        db: AppDatabase,
        outgoingSource: ActivePlaybackSource,
        currentEpisodeId: String?,
        currentPositionMs: Long,
        durationMs: Long,
        playbackState: Int
    ) = withContext(Dispatchers.IO) {
        if (currentEpisodeId.isNullOrBlank()) return@withContext
        val isFinished = playbackState == Player.STATE_ENDED ||
            (durationMs > 1000L && (durationMs - currentPositionMs) < app.hushpod.local.LocalAudio.nearEndMs(currentEpisodeId))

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
                val rawLastId = specificStartEpisodeId ?: PlaybackStatePrefs.loadLastPlayingEpisodeId(appCtx)
                val queueIds = queued.map { it.episodeId }
                val allIds = buildList {
                    if (!rawLastId.isNullOrBlank()) add(rawLastId)
                    queueIds.forEach { if (it != rawLastId) add(it) }
                }
                if (allIds.isEmpty()) return@withContext null
                val byId = allIds.chunked(250).flatMap { db.podcastEpisodes().getByIds(it) }.associateBy { it.episode.id }

                val validLastId = if (specificStartEpisodeId != null) {
                    specificStartEpisodeId
                } else {
                    rawLastId?.takeIf { id ->
                        val b = byId[id]
                        b != null && b.playState?.played != true
                    }
                }
                val orderedIds = buildList {
                    if (!validLastId.isNullOrBlank()) add(validLastId)
                    queueIds.forEach { if (it != validLastId) add(it) }
                }
                val orderedBundles = orderedIds.mapNotNull { byId[it] }
                if (orderedBundles.isEmpty()) return@withContext null

                val first = orderedBundles.first()
                val startPosMs = if (first.playState?.played == true) 0L else ((first.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
                ResolvedPlaybackPlaylist(
                    source = ActivePlaybackSource.UpNext,
                    mediaItems = orderedBundles.map {
                        it.createMediaItem(appCtx, activeSource = ActivePlaybackSource.UpNext.raw).withResumeFromState(it)
                    },
                    startIndex = 0,
                    startPositionMs = startPosMs
                )
            }

            is ActivePlaybackSource.Playlist -> {
                val listModel = db.lists().getSync(targetSource.listId) ?: return@withContext null
                val episodeBundles = resolvePlaylistBundles(db, targetSource.listId, specificStartEpisodeId)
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
                    mediaItems = paged.map {
                        it.createMediaItem(appCtx, activeSource = targetSource.raw).withResumeFromState(it)
                    },
                    startIndex = 0,
                    startPositionMs = startPosMs
                )
            }

            is ActivePlaybackSource.Station -> {
                val details = db.stations().getStationSync(targetSource.stationId) ?: return@withContext null

                val subscribedOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
                val podcasts = db.podcasts().allSync().filter { it.origin in subscribedOrigins }
                val neededOrigins = if (details.station.scopeEnum == StationScope.ALL_SHOWS) {
                    podcasts.mapTo(HashSet()) { it.origin }
                } else {
                    details.shows.mapTo(HashSet()) { it.origin }
                }
                val extraIds = buildList {
                    details.station.resumeEpisodeId?.takeIf { it.isNotBlank() }?.let { add(it) }
                    details.detours.forEach { add(it.episodeId) }
                    details.dismissals.forEach { add(it.episodeId) }
                }
                val episodesByOrigin = loadEpisodesByOriginBatched(
                    db = db,
                    origins = neededOrigins,
                    extraEpisodeIds = extraIds,
                    downloadedOnly = details.station.downloadedOnly
                )
                val historyByOrigin = loadRecentHistoryByOrigin(db, neededOrigins)
                val heardAtByOrigin = loadHeardAtByOrigin(db)

                val prefs = settingsRepository.dataStore.data.first()
                val globalWordMuting = prefs[SettingsKeys.HUSHCAST_WORD_MUTING_ENABLED] ?: true
                val globalAdPolicy = runCatching {
                    prefs[SettingsKeys.HUSHCAST_AD_POLICY_MODE]?.let { AdPolicyMode.valueOf(it) }
                }.getOrNull() ?: HushCastEngineBridge.defaultAdPolicy
                val globalSpeed = prefs[SettingsKeys.BEHAVIOR_PLAYER_PLAYBACK_SPEED] ?: 1.0f
                val globalFilters = HushCastPrefs.getFilterSettings(appCtx)
                val globalWait = HushCastPrefs.isWaitForFilteringBeforePlay(appCtx)

                val podcastSpeeds = HashMap<String, Float>(podcasts.size)
                for (pod in podcasts) {
                    val speedKey = floatPreferencesKey("podcast_speed_${pod.origin.hashCode()}")
                    val speed = prefs[speedKey] ?: 0f
                    if (speed > 0f) podcastSpeeds[pod.origin] = speed
                }

                val stationAdEffective = details.station.adPolicy?.let {
                    runCatching { AdPolicyMode.valueOf(it) }.getOrNull()
                } ?: globalAdPolicy
                val needsPreLineupReadiness = details.station.downloadedOnly ||
                    details.station.durationFilterEnum != app.hushpod.api.db.model.StationDurationFilter.ANY
                val preLineupReadinessMap = if (needsPreLineupReadiness) {
                    computeReadinessMap(
                        context = appCtx,
                        bundles = episodesByOrigin.values.flatten(),
                        includeSponsorSavings = stationAdEffective == AdPolicyMode.AUTO_SKIP &&
                            details.station.durationFilterEnum != app.hushpod.api.db.model.StationDurationFilter.ANY,
                        checkDiskFiles = details.station.downloadedOnly
                    )
                } else {
                    emptyMap()
                }

                val lineup = StationSelectionEngine.buildLineup(
                    details = details,
                    subscribedPodcasts = podcasts,
                    episodesByOrigin = episodesByOrigin,
                    historyByOrigin = historyByOrigin,
                    heardAtSecByOrigin = heardAtByOrigin,
                    bleepedOrigins = db.localAudio().bleepedOrigins().toSet(),
                    readinessByEpisodeId = preLineupReadinessMap,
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

                var chosenStartIndex = 0
                var holdingAllUnchecked = false
                var unreadyToKickOff: List<PodcastEpisodeBundle> = emptyList()

                // 4-part hold_until_clean station candidate check:
                // Skip unready/errored leading candidates to the first ready candidate; if 0 are ready, hold on index 0
                // and kick off urgent download/analysis so "On air · Checking audio…" resolves automatically.
                if (stationProfile.waitsForFiltering(globalWait) && specificStartEpisodeId == null) {
                    val autoMuteDao = AutoMuteDatabase.getInstance(appCtx).dao()
                    val podcastAdPolicies = autoMuteDao.getAllPodcastAdPolicies().associateBy { it.podcastOrigin }
                    val candidateReadinessMap = if (needsPreLineupReadiness) {
                        preLineupReadinessMap
                    } else {
                        computeReadinessMap(
                            context = appCtx,
                            bundles = pagedCandidates,
                            includeSponsorSavings = false,
                            checkDiskFiles = true
                        )
                    }
                    val readyIdx = pagedCandidates.indexOfFirst { bundle ->
                        val origin = bundle.episode.origin
                        val podWordKey = booleanPreferencesKey("podcast_word_muting_${origin.hashCode()}")
                        val podWord = prefs[podWordKey]
                        val podLevel = HushCastPrefs.getPodcastProfanityLevel(appCtx, origin)
                        val podAd = podcastAdPolicies[origin]?.policyMode?.let {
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
                        val wordProt = policy.wordMutingEnabled
                        val sponsorProt = policy.adPolicy == AdPolicyMode.AUTO_SKIP
                        val startMs = ((bundle.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
                        val readiness = candidateReadinessMap[bundle.episode.id] ?: EpisodeCleanReadiness(bundle.episode.id)
                        readiness.isReadyForStrictHold(wordProt, sponsorProt, startMs)
                    }

                    if (readyIdx >= 0) {
                        chosenStartIndex = readyIdx
                    } else {
                        chosenStartIndex = 0
                        holdingAllUnchecked = true
                    }
                    unreadyToKickOff = when {
                        !details.station.getsNextReady -> pagedCandidates.take(if (readyIdx == 0) 0 else 1)
                        readyIdx > 0 -> pagedCandidates.take(readyIdx)
                        else -> pagedCandidates.take(2)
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
                val startPosMs = if (first.playState?.played == true) 0L else ((first.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)

                ResolvedPlaybackPlaylist(
                    source = targetSource,
                    mediaItems = orderedForPlayer.map {
                        it.createMediaItem(appCtx, activeSource = targetSource.raw).withResumeFromState(it)
                    },
                    startIndex = 0,
                    startPositionMs = startPosMs,
                    holdingAllUnchecked = holdingAllUnchecked,
                    postTuneWork = {
                        runCatching {
                            db.stations().setResumeEpisodeId(details.station.id, first.episode.id)
                            db.stations().pruneExpiredDismissals(
                                stationId = details.station.id,
                                cutoffEpochMs = System.currentTimeMillis() - 14L * 86_400_000L
                            )
                        }
                        if (unreadyToKickOff.isNotEmpty()) {
                            val muteMode = settingsRepository.hushCast.muteActionMode.first()
                            for (unready in unreadyToKickOff) {
                                kickOffUrgentCleanAudio(appCtx, db, unready, muteMode, stationId = details.station.id)
                            }
                        }
                    }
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
        actionMode: app.hushpod.automute.dsp.MuteActionMode,
        /** The station it plays on, which cleans the download up later. */
        stationId: String? = null
    ) {
        if (app.hushpod.local.LocalAudio.isLocal(bundle.episode.origin)) {
            app.hushpod.local.LocalFilter.sync(context)
            return
        }
        StationPrewarmScheduler.askedToPlay += bundle.episode.id
        val localFile = bundle.episode.craftDownloadFile(context, createDir = false)
        val isDownloaded = bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value &&
            localFile.exists() && localFile.length() > 0L
        if (!isDownloaded) {
            runCatching {
                // The listener asked for this station to play now, so this is not a background auto-download:
                // it follows the user's own download network setting.
                DownloadManager.downloadEpisode(
                    context = context,
                    db = db,
                    episodeId = bundle.episode.id,
                    auto = false,
                    startedBy = DownloadStarter.QUEUE,
                    owner = DownloadStarter.stationOr(stationId, DownloadStarter.QUEUE)
                )
            }
            return
        }
        val autoMuteDao = AutoMuteDatabase.getInstance(context).dao()
        val status = autoMuteDao.getStatus(bundle.episode.id)
        if (status?.badge == ReadinessBadge.READY.name || status?.badge == ReadinessBadge.ANALYZING.name) return
        // The user cancelled this episode's analysis recently (F1): tuning to it doesn't restart it.
        if (EpisodeAnalysisWorker.isHeldByUserCancel(status)) return
        if (app.hushpod.manager.PlaybackAutoPrepare.needsCloud(context)) {
            runCatching {
                DownloadManager.downloadEpisode(
                    context, db, bundle.episode.id,
                    startedBy = DownloadStarter.QUEUE,
                    owner = DownloadStarter.stationOr(stationId, DownloadStarter.QUEUE)
                )
            }
            return
        }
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
     * Skips [episodeId] within [stationId] ONLY (does NOT mark played globally or affect other stations/Up Next)
     * until the station's next day start.
     *
     * The episode's detour ("Play next in station") and the station's resume pointer are left in place: the
     * lineup already passes over skipped episodes, so Undo, "Restore" in Skipped today, and the next day start
     * all bring the episode back exactly where it was.
     */
    suspend fun dismissEpisodeFromStation(
        db: AppDatabase,
        stationId: String,
        episodeId: String,
        nowMs: Long = System.currentTimeMillis(),
        expiresDaily: Boolean = false
    ) = withContext(Dispatchers.IO) {
        db.stations().upsertDismissal(
            StationDismissalModel(
                stationId = stationId,
                episodeId = episodeId,
                dismissedAt = nowMs,
                expiresDaily = expiresDaily
            )
        )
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
     * Global completion cleanup across Up Next, all stations, and auto-removing playlists whenever an episode is finished.
     */
    suspend fun onEpisodeCompletedGlobally(
        db: AppDatabase,
        episodeId: String,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.playbackQueue().remove(episodeId)
            db.stations().onEpisodeCompletedGlobally(episodeId, nowMs)
            db.lists().clearResumeForCompletedEpisode(episodeId)
            db.listItems().removeCompletedEpisodeFromAutoRemoveLists(episodeId)
        }
        HushCastEngineBridge.clearEpisodeAudioOverrideIfMatches(episodeId)
        LineupRefreshBus.invalidate()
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
