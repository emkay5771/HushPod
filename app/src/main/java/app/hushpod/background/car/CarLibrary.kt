package app.hushpod.background.car

import kotlinx.coroutines.flow.firstOrNull

import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import app.hushpod.R
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.PodcastModel

/**
 * The car's browse tree, search and voice lookups. Call from a background thread.
 *
 * Tabs: Up Next, New (Continue listening + New episodes), Podcasts (grid), Downloads.
 */
@UnstableApi
class CarLibrary(
    private val db: AppDatabase,
    private val items: CarMediaItems,
    private val context: android.content.Context? = null,
    /** The episode loaded in the player, if any. */
    private val currentEpisodeId: () -> String?
) {

    companion object {
        const val MAX_PODCASTS = 100
        const val MAX_PODCAST_EPISODES = 200
        const val MAX_DOWNLOADS = 100
        const val MAX_SEARCH_PODCASTS = 10
        const val MAX_SEARCH_EPISODES = 30
    }

    /** The host's tab limit, from its root request. */
    @Volatile
    var rootLimit: Int = 4

    private suspend fun isScannerEnabled(): Boolean {
        val ctx = context ?: return false
        return app.hushpod.SettingsRepository(ctx).scanner.scannerEnabled.firstOrNull() ?: true
    }

    suspend fun children(parentId: String): List<MediaItem> = when (parentId) {
        CarIds.ROOT -> items.tabs(rootLimit, scannerEnabled = isScannerEnabled())
        CarIds.TAB_STATIONS -> stationsTab()
        CarIds.TAB_UP_NEXT -> upNext()
        CarIds.TAB_NEW -> newTab()
        CarIds.TAB_PODCASTS, CarIds.LEGACY_LOCAL -> podcasts()
        CarIds.TAB_DOWNLOADS -> downloads()
        CarIds.LEGACY_CONTINUE -> episodeRows(continuing(), mixed = true)
        CarIds.CHANNEL_UP_NEXT -> upNext()
        else -> when {
            parentId.startsWith(CarIds.STATION_PREFIX) ->
                channelEpisodes(app.hushpod.background.ActivePlaybackSource.Station(parentId.removePrefix(CarIds.STATION_PREFIX)))
            parentId.startsWith(CarIds.LIST_PREFIX) -> {
                val listId = parentId.removePrefix(CarIds.LIST_PREFIX).toIntOrNull()
                if (listId != null) channelEpisodes(app.hushpod.background.ActivePlaybackSource.Playlist(listId)) else emptyList()
            }
            parentId.startsWith(CarIds.PODCAST_PREFIX) ->
                podcastEpisodes(parentId.removePrefix(CarIds.PODCAST_PREFIX))
            else -> emptyList()
        }
    }

    private suspend fun channelEpisodes(source: app.hushpod.background.ActivePlaybackSource): List<MediaItem> {
        val ctx = context ?: return emptyList()
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val playlist = app.hushpod.scanner.PlaybackOrchestrator.buildPlaylistForSource(ctx, db, settingsRepo, source)
            ?: return emptyList()
        val epIds = playlist.mediaItems.mapNotNull {
            it.mediaMetadata.extras?.getString(app.hushpod.api.db.model.MediaMetadataExtra.EPISODE_ID.name)
        }
        if (epIds.isEmpty()) return emptyList()
        val byId = db.podcastEpisodes().getByIds(epIds).associateBy { it.episode.id }
        val ordered = epIds.mapNotNull { byId[it] }
        return episodeRows(ordered, mixed = true)
    }

    /** One item by id, for the car's "get item" requests. */
    suspend fun item(mediaId: String): MediaItem? = when {
        mediaId == CarIds.ROOT -> items.root()
        mediaId.startsWith("tab:") -> items.tabs(scannerEnabled = isScannerEnabled()).firstOrNull { it.mediaId == mediaId }
        mediaId == CarIds.CHANNEL_UP_NEXT ||
            mediaId.startsWith(CarIds.STATION_PREFIX) ||
            mediaId.startsWith(CarIds.LIST_PREFIX) -> singleStationChannelItem(mediaId)
        mediaId.startsWith(CarIds.PODCAST_PREFIX) ->
            db.podcasts().getSync(mediaId.removePrefix(CarIds.PODCAST_PREFIX))?.let { items.podcast(it) }
        mediaId.startsWith(CarIds.EPISODE_PREFIX) ->
            db.podcastEpisodes().getSyncNullable(mediaId.removePrefix(CarIds.EPISODE_PREFIX))
                ?.let { episodeRows(listOf(it), mixed = true).firstOrNull() }
        else -> null
    }

    private suspend fun singleStationChannelItem(mediaId: String): MediaItem? {
        val ctx = context ?: return null
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val channels = app.hushpod.scanner.PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepo)
        val targetSourceRaw = when {
            mediaId == CarIds.CHANNEL_UP_NEXT -> app.hushpod.background.ActivePlaybackSource.UpNext.raw
            mediaId.startsWith(CarIds.STATION_PREFIX) -> mediaId
            mediaId.startsWith(CarIds.LIST_PREFIX) -> mediaId
            else -> return null
        }
        val ch = channels.firstOrNull { it.source.raw == targetSourceRaw } ?: return null
        val podcastsByOrigin = db.podcasts().allSync().associateBy { it.origin }
        val activeRaw = app.hushpod.background.PlaybackStatePrefs.loadActiveSource(ctx)
        return buildStationChannelMediaItem(ctx, ch, podcastsByOrigin, activeRaw)
    }

    private suspend fun stationsTab(): List<MediaItem> {
        val ctx = context ?: return upNext()
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val channels = app.hushpod.scanner.PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepo)
        val podcastsByOrigin = db.podcasts().allSync().associateBy { it.origin }
        val activeRaw = app.hushpod.background.PlaybackStatePrefs.loadActiveSource(ctx)

        return channels.map { ch ->
            buildStationChannelMediaItem(ctx, ch, podcastsByOrigin, activeRaw)
        }
    }

    private suspend fun buildStationChannelMediaItem(
        ctx: android.content.Context,
        ch: app.hushpod.scanner.DialChannelDescriptor,
        podcastsByOrigin: Map<String, PodcastModel>,
        activeRaw: String
    ): MediaItem {
        val isOnAir = ch.source.raw == activeRaw
        val sub = buildString {
            if (isOnAir) append("On air · ")
            append(ch.subtitle)
            if (ch.badgeCountText != "0") append(" · ${ch.badgeCountText} ep")
        }
        return when (val src = ch.source) {
            is app.hushpod.background.ActivePlaybackSource.UpNext -> {
                items.stationChannel(
                    mediaId = CarIds.CHANNEL_UP_NEXT,
                    title = ch.title,
                    subtitle = sub,
                    artworkUri = items.resourceUri(R.drawable.ic_car_up_next),
                    groupTitle = items.string(R.string.car_tab_stations)
                )
            }
            is app.hushpod.background.ActivePlaybackSource.Station -> {
                val artUrls = ch.stationDetails?.orderedShows
                    ?.mapNotNull { podcastsByOrigin[it.origin]?.imageUrl }
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                    .ifEmpty { podcastsByOrigin.values.map { it.imageUrl }.filter { it.isNotBlank() }.take(4) }
                val mosaicUri = StationMosaicProvider.getOrCreateMosaicUri(
                    context = ctx,
                    stationKey = src.stationId,
                    accentColorHex = ch.accentColor,
                    artworkUrls = artUrls
                )
                items.stationChannel(
                    mediaId = CarIds.station(src.stationId),
                    title = ch.title,
                    subtitle = sub,
                    artworkUri = mosaicUri,
                    groupTitle = items.string(R.string.car_tab_stations)
                )
            }
            is app.hushpod.background.ActivePlaybackSource.Playlist -> {
                val artUrls = ch.playlist?.getImageUrls().orEmpty()
                val mosaicUri = StationMosaicProvider.getOrCreateMosaicUri(
                    context = ctx,
                    stationKey = "list_${src.listId}",
                    accentColorHex = ch.accentColor,
                    artworkUrls = artUrls
                )
                items.stationChannel(
                    mediaId = CarIds.playlist(src.listId),
                    title = ch.title,
                    subtitle = sub,
                    artworkUri = mosaicUri,
                    groupTitle = items.string(R.string.car_tab_stations)
                )
            }
        }
    }

    /** Matches a voice query against active Scanner stations and enabled playlists first when Scanner is enabled. */
    suspend fun resolveVoiceChannel(query: String): app.hushpod.background.ActivePlaybackSource? {
        val ctx = context ?: return null
        if (!isScannerEnabled()) return null
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val channels = app.hushpod.scanner.PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepo)
        val cleaned = query.replace(Regex("""\b(?:station|radio|playlist|channel)\b""", RegexOption.IGNORE_CASE), " ").trim()
        return CarVoice.matchPodcast(cleaned.ifBlank { query }, channels.map { it.source to it.title })
    }

    private suspend fun upNext(): List<MediaItem> {
        val currentId = currentEpisodeId()
        val queuedIds = db.playbackQueue().getQueueSync().map { it.episodeId }
        val allIds = (listOfNotNull(currentId) + queuedIds).distinct()
        if (allIds.isEmpty()) return emptyList()
        val byId = db.podcastEpisodes().getByIds(allIds).associateBy { it.episode.id }
        val rows = CarSections.upNext(
            current = currentId?.let { byId[it] },
            queued = queuedIds.mapNotNull { byId[it] },
            id = { it.episode.id },
            nowPlayingTitle = items.string(R.string.car_section_now_playing),
            upNextTitle = items.string(R.string.route_up_next)
        )
        return episodeRows(rows, mixed = true)
    }

    private suspend fun continuing(): List<PodcastEpisodeBundle> =
        db.podcastEpisodePlayStates().getRecentlyPlayingSync(CarSections.MAX_CONTINUE)
            .map { it.toPodcastEpisodeBundle() }

    private suspend fun newTab(): List<MediaItem> {
        val rows = CarSections.newTab(
            continuing = continuing(),
            newEpisodes = db.podcastEpisodes().getNew(limit = CarSections.MAX_NEW + CarSections.MAX_CONTINUE, offset = 0),
            id = { it.episode.id },
            continueTitle = items.string(R.string.car_section_continue),
            newTitle = items.string(R.string.route_new_episodes)
        )
        return episodeRows(rows, mixed = true)
    }

    private suspend fun podcasts(): List<MediaItem> =
        db.podcastSubscriptions().getByNewEpisodes(limit = MAX_PODCASTS, offset = 0)
            .map { items.podcast(it.podcast) }

    private suspend fun downloads(): List<MediaItem> = episodeRows(
        db.podcastEpisodes().getDownloadedForCar(PodcastEpisodeDownloadState.DOWNLOADED.value, MAX_DOWNLOADS),
        mixed = true
    )

    private suspend fun podcastEpisodes(origin: String): List<MediaItem> {
        val podcast = db.podcasts().getSync(origin)
        return if (podcast != null && podcast.isSerial()) {
            val rows = CarSections.serial(
                episodes = db.podcastEpisodes().getForCarSerial(origin, MAX_PODCAST_EPISODES),
                season = { it.episode.season },
                seasonTitle = { items.string(R.string.car_section_season, it) },
                otherTitle = items.string(R.string.car_section_other)
            )
            episodeRows(rows, mixed = false)
        } else {
            episodeRows(db.podcastEpisodes().get(origin = origin, limit = MAX_PODCAST_EPISODES, offset = 0), mixed = false)
        }
    }

    suspend fun search(query: String): List<MediaItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val channelMatches = if (isScannerEnabled()) {
            stationsTab().filter {
                it.mediaMetadata.title?.toString()?.contains(q, ignoreCase = true) == true
            }
        } else emptyList()
        val podcastsTitle = items.string(R.string.car_tab_podcasts)
        val podcasts = db.podcastSubscriptions().getByNewEpisodes(limit = 500, offset = 0)
            .map { it.podcast }
            .filter { it.fetchTitle().contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true) }
            .take(MAX_SEARCH_PODCASTS)
            .map { items.podcast(it, groupTitle = podcastsTitle) }
        val episodesTitle = items.string(R.string.car_section_episodes)
        val episodes = episodeRows(
            db.podcastEpisodes().searchForCar(q, MAX_SEARCH_EPISODES).map { CarSections.Row(it, episodesTitle) },
            mixed = true
        )
        return channelMatches + podcasts + episodes
    }

    /**
     * The episode a voice request means, or null when nothing matches.
     * A podcast's name wins over an episode title.
     */
    suspend fun resolveVoice(query: String): PodcastEpisodeBundle? {
        val subs = db.podcastSubscriptions().getByNewEpisodes(limit = 500, offset = 0).map { it.podcast }
        val origin = CarVoice.matchPodcast(query, subs.map { it.origin to it.fetchTitle() })
        if (origin != null) {
            val podcast = subs.first { it.origin == origin }
            val episodes = db.podcastEpisodes().get(origin = origin, limit = MAX_PODCAST_EPISODES, offset = 0)
            val serialOrder = if (podcast.isSerial()) {
                db.podcastEpisodes().getForCarSerial(origin, MAX_PODCAST_EPISODES).map { it.episode.id }
            } else emptyList()
            val id = CarVoice.pickEpisode(
                episodes.map {
                    CarVoice.Candidate(
                        id = it.episode.id,
                        pubDate = it.episode.pubDate,
                        positionSec = it.playState?.state ?: 0,
                        played = it.playState?.played == true,
                        lastUpdate = it.playState?.lastUpdate ?: 0L
                    )
                },
                serialOrder
            )
            if (id != null) return episodes.first { it.episode.id == id }
        }
        val q = query.trim()
        if (q.length < 2) return null
        return db.podcastEpisodes().searchForCar(q, 1).firstOrNull()
    }

    private suspend fun episodeRows(list: List<PodcastEpisodeBundle>, mixed: Boolean): List<MediaItem> =
        episodeRows(list.map { CarSections.Row(it, null) }, mixed)

    @JvmName("episodeRowsGrouped")
    private suspend fun episodeRows(rows: List<CarSections.Row<PodcastEpisodeBundle>>, mixed: Boolean): List<MediaItem> {
        if (rows.isEmpty()) return emptyList()
        val queued = db.playbackQueue().getQueueSync().mapTo(HashSet()) { it.episodeId }
        val current = currentEpisodeId()
        // The podcast's display name (renames, and no stale per-episode copies).
        val names: Map<String, String> = if (mixed) {
            rows.map { it.item.episode.origin }.distinct()
                .associateWith { origin -> db.podcasts().getSync(origin)?.fetchTitle() ?: "" }
        } else emptyMap()
        return rows.map { row ->
            val b = row.item
            val id = b.episode.id
            items.episode(
                b,
                podcastName = if (mixed) names[b.episode.origin]?.takeIf { it.isNotBlank() } ?: b.episode.podcastTitle else null,
                actions = CarRowActions.forEpisode(
                    CarRowState(
                        inUpNext = id in queued,
                        isCurrent = id == current,
                        downloadState = b.download?.state,
                        played = b.playState?.played == true
                    )
                ),
                groupTitle = row.group
            )
        }
    }
}

private fun PodcastModel.isSerial() = itunesType.equals("serial", ignoreCase = true)
