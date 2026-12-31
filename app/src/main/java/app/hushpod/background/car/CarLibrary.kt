package app.hushpod.background.car

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull

import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import app.hushpod.R
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.scanner.PlaybackOrchestrator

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
        /** Rows in a podcast's list. The car loads every row (and its artwork) before showing the list. */
        const val MAX_PODCAST_EPISODES = 50
        /** Episodes a voice request picks from ("play Serial" can mean an old episode of a serial show). */
        const val MAX_VOICE_EPISODES = 200
        const val MAX_DOWNLOADS = 100
        const val MAX_SEARCH_PODCASTS = 10
        const val MAX_SEARCH_EPISODES = 30
        private const val MAX_OPENED_CHANNEL_LISTS = 16
    }

    /** The host's tab limit, from its root request. */
    @Volatile
    var rootLimit: Int = 4

    /** Station and playlist lists the car has opened (newest last), so they can be refreshed when playback moves on. */
    private val openedChannelLists = LinkedHashSet<String>()

    fun openedChannelLists(): List<String> = synchronized(openedChannelLists) { openedChannelLists.toList() }

    private fun rememberChannelList(mediaId: String) = synchronized(openedChannelLists) {
        openedChannelLists.remove(mediaId)
        openedChannelLists.add(mediaId)
        while (openedChannelLists.size > MAX_OPENED_CHANNEL_LISTS) openedChannelLists.remove(openedChannelLists.first())
    }

    private suspend fun isScannerEnabled(): Boolean {
        val ctx = context ?: return false
        return app.hushpod.SettingsRepository(ctx).scanner.scannerEnabled.firstOrNull() ?: true
    }

    private suspend fun carTabOrder(): List<String> {
        val ctx = context ?: return app.hushpod.CarTabKeys.DEFAULT
        return app.hushpod.SettingsRepository(ctx).car.tabOrder.firstOrNull() ?: app.hushpod.CarTabKeys.DEFAULT
    }

    private suspend fun hidePlayedInPodcasts(): Boolean {
        val ctx = context ?: return false
        return app.hushpod.SettingsRepository(ctx).car.hidePlayedInPodcasts.firstOrNull() ?: false
    }

    suspend fun children(parentId: String): List<MediaItem> = when (parentId) {
        CarIds.ROOT -> items.tabs(rootLimit, scannerEnabled = isScannerEnabled(), order = carTabOrder())
        CarIds.TAB_STATIONS -> stationsTab()
        CarIds.TAB_UP_NEXT -> upNext()
        CarIds.TAB_NEW -> newTab()
        CarIds.TAB_PODCASTS, CarIds.LEGACY_LOCAL -> podcasts()
        CarIds.TAB_DOWNLOADS -> downloads()
        CarIds.LEGACY_CONTINUE -> episodeRows(continuing(), mixed = true)
        CarIds.CHANNEL_UP_NEXT -> upNext()
        else -> {
            val channel = CarIds.channelSource(parentId)
            when {
                channel != null -> {
                    rememberChannelList(parentId)
                    channelEpisodes(channel)
                }
                parentId.startsWith(CarIds.PODCAST_PREFIX) ->
                    podcastEpisodes(parentId.removePrefix(CarIds.PODCAST_PREFIX))
                else -> emptyList()
            }
        }
    }

    /**
     * A station's or playlist's episodes in play order. Each row's id names the channel too, so tapping it
     * plays that episode within the channel instead of leaving it.
     */
    private suspend fun channelEpisodes(source: ActivePlaybackSource): List<MediaItem> {
        val ctx = context ?: return emptyList()
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val playlist = PlaybackOrchestrator.buildPlaylistForSource(ctx, db, settingsRepo, source)
            ?: return emptyList()
        val epIds = playlist.mediaItems.mapNotNull {
            it.mediaMetadata.extras?.getString(app.hushpod.api.db.model.MediaMetadataExtra.EPISODE_ID.name)
        }
        if (epIds.isEmpty()) return emptyList()
        val byId = db.podcastEpisodes().getByIds(epIds).associateBy { it.episode.id }
        val ordered = epIds.mapNotNull { byId[it] }
        // A station with nothing left can hand over to another station or to Up Next: its rows then play there.
        val playsIn = playlist.source
        return episodeRows(ordered.map { CarSections.Row(it, null) }, mixed = true) { id ->
            if (playsIn is ActivePlaybackSource.UpNext) CarIds.episode(id)
            else CarIds.channelEpisode(CarIds.channel(playsIn), id)
        }
    }

    /** One item by id, for the car's "get item" requests. */
    suspend fun item(mediaId: String): MediaItem? {
        CarIds.parseEpisode(mediaId)?.let { ref ->
            val bundle = db.podcastEpisodes().getSyncNullable(ref.episodeId) ?: return null
            return episodeRows(listOf(CarSections.Row(bundle, null)), mixed = true) { mediaId }.firstOrNull()
        }
        return when {
            mediaId == CarIds.ROOT -> items.root()
            mediaId.startsWith("tab:") -> items.tabs(scannerEnabled = isScannerEnabled(), order = carTabOrder()).firstOrNull { it.mediaId == mediaId }
            mediaId == CarIds.CHANNEL_UP_NEXT || CarIds.isChannelList(mediaId) -> singleStationChannelItem(mediaId)
            mediaId.startsWith(CarIds.PODCAST_PREFIX) ->
                db.podcasts().getSync(mediaId.removePrefix(CarIds.PODCAST_PREFIX))?.let { items.podcast(it) }
            else -> null
        }
    }

    private suspend fun singleStationChannelItem(mediaId: String): MediaItem? {
        val ctx = context ?: return null
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val activeRaw = PlaybackStatePrefs.loadActiveSource(ctx)
        val channels = PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepo, ctx, activeRaw)
        val targetSourceRaw = when {
            mediaId == CarIds.CHANNEL_UP_NEXT -> ActivePlaybackSource.UpNext.raw
            else -> CarIds.channelSource(mediaId)?.raw ?: return null
        }
        val ch = channels.firstOrNull { it.source.raw == targetSourceRaw } ?: return null
        val podcastsByOrigin = db.podcasts().allSync().associateBy { it.origin }
        return buildStationChannelMediaItem(ctx, ch, podcastsByOrigin, activeRaw)
    }

    private suspend fun stationsTab(): List<MediaItem> {
        val ctx = context ?: return upNext()
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val activeRaw = PlaybackStatePrefs.loadActiveSource(ctx)
        // With the active source, a playing playlist that isn't on the Scanner still gets its tile.
        val channels = PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepo, ctx, activeRaw)
        val podcastsByOrigin = db.podcasts().allSync().associateBy { it.origin }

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
        val count = when (ch.badgeCountText) {
            "", "0" -> null
            "∞" -> items.string(R.string.car_station_episodes_unlimited)
            else -> ch.badgeCountText.toIntOrNull()?.let { items.quantityString(R.plurals.car_station_episodes, it, it) }
        }
        val details = listOfNotNull(ch.subtitle.takeIf { it.isNotBlank() }, count).joinToString(items.strings.separator)
        val sub = if (isOnAir) items.string(R.string.car_station_on_air, details) else details
        // Sections follow the dial: Up Next on its own at the top, then "Stations", then "Playlists".
        return when (val src = ch.source) {
            is app.hushpod.background.ActivePlaybackSource.UpNext -> {
                // Like the stations: a mosaic of the shows queued up, or the Up Next glyph when it's empty.
                // On air, the preview leaves out the playing episode, so its show leads the mosaic.
                val playing = if (isOnAir) currentEpisodeId()?.let { db.podcastEpisodes().getSyncNullable(it) } else null
                val artUrls = (listOfNotNull(playing) + ch.previewBundles)
                    .mapNotNull { b -> podcastsByOrigin[b.episode.origin]?.imageUrl ?: b.episode.imageUrl }
                    .filter { it.isNotBlank() }
                    .distinct()
                val mosaicUri = if (artUrls.isEmpty()) null else StationMosaicProvider.getOrCreateMosaicUri(
                    context = ctx,
                    stationKey = "up_next",
                    accentColorHex = ch.accentColor,
                    artworkUrls = artUrls
                )
                items.stationChannel(
                    mediaId = CarIds.CHANNEL_UP_NEXT,
                    title = ch.title,
                    subtitle = sub,
                    artworkUri = mosaicUri ?: items.resourceUri(R.drawable.ic_car_up_next)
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
                    groupTitle = items.string(R.string.car_section_playlists)
                )
            }
        }
    }

    /** Matches a voice query against active Scanner stations and enabled playlists first when Scanner is enabled. */
    suspend fun resolveVoiceChannel(query: String): app.hushpod.background.ActivePlaybackSource? {
        val ctx = context ?: return null
        if (!isScannerEnabled()) return null
        val settingsRepo = app.hushpod.SettingsRepository(ctx)
        val channels = PlaybackOrchestrator.getOrderedDialChannels(
            db, settingsRepo, ctx, PlaybackStatePrefs.loadActiveSource(ctx)
        )
        val cleaned = query.replace(Regex("""\b(?:station|radio|playlist|channel)\b""", RegexOption.IGNORE_CASE), " ").trim()
        return CarVoice.matchPodcast(cleaned.ifBlank { query }, channels.map { it.source to it.title })
    }

    /**
     * Up Next as its tile plays it. While a station or playlist plays, the player's episode isn't Up Next's,
     * so the list starts with the Up Next episode you left partway through. After a cold start (Up Next,
     * nothing loaded) it starts with the episode Play would resume, not the next one in the queue.
     */
    private suspend fun upNext(): List<MediaItem> {
        val ctx = context
        val upNextActive = ctx == null || PlaybackStatePrefs.isUpNextActive(ctx)
        val playerEpisodeId = currentEpisodeId()
        val lastUpNextEpisodeId = when {
            ctx == null -> null
            !upNextActive -> PlaybackOrchestrator.savedUpNextInProgressId(ctx, db)
            // The saved queue holds only what comes after the current episode; the player has none yet.
            playerEpisodeId == null -> db.podcastHistory().getLast().first()?.episode?.id
                ?.let { db.podcastEpisodes().getSyncNullable(it) }
                ?.takeIf { it.playState?.played != true }
                ?.episode?.id
            else -> null
        }
        val pick = CarSections.upNextPick(
            upNextActive = upNextActive,
            playerEpisodeId = playerEpisodeId,
            queuedIds = db.playbackQueue().getQueueSync().map { it.episodeId },
            lastUpNextEpisodeId = lastUpNextEpisodeId
        )
        val allIds = (listOfNotNull(pick.nowPlayingId) + pick.queuedIds).distinct()
        if (allIds.isEmpty()) return emptyList()
        val byId = db.podcastEpisodes().getByIds(allIds).associateBy { it.episode.id }
        val rows = CarSections.upNext(
            current = pick.nowPlayingId?.let { byId[it] },
            queued = pick.queuedIds.mapNotNull { byId[it] },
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
            .map { items.podcast(it.podcast, newCount = it.subscription.newEpisodes) }

    private suspend fun downloads(): List<MediaItem> = episodeRows(
        db.podcastEpisodes().getDownloadedForCar(PodcastEpisodeDownloadState.DOWNLOADED.value, MAX_DOWNLOADS),
        mixed = true
    )

    private suspend fun podcastEpisodes(origin: String): List<MediaItem> {
        val podcast = db.podcasts().getSync(origin)
        val dao = db.podcastEpisodes()
        // "Hide played episodes" (phone Settings > Android Auto); a show with nothing unplayed lists everything.
        val hidePlayed = hidePlayedInPodcasts()
        return if (podcast != null && podcast.isSerial()) {
            val episodes = (if (hidePlayed) dao.getUnplayedForCarSerial(origin, MAX_PODCAST_EPISODES) else emptyList())
                .ifEmpty { dao.getForCarSerial(origin, MAX_PODCAST_EPISODES) }
            val rows = CarSections.serial(
                episodes = episodes,
                season = { it.episode.season },
                seasonTitle = { items.string(R.string.car_section_season, it) },
                otherTitle = items.string(R.string.car_section_other)
            )
            episodeRows(rows, mixed = false)
        } else {
            val episodes = (if (hidePlayed) dao.getUnplayedForCar(origin, MAX_PODCAST_EPISODES) else emptyList())
                .ifEmpty { dao.get(origin = origin, limit = MAX_PODCAST_EPISODES, offset = 0) }
            episodeRows(episodes, mixed = false)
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
            pickPodcastEpisode(subs.first { it.origin == origin })?.let { return it }
        }
        val q = query.trim()
        if (q.length < 2) return null
        return db.podcastEpisodes().searchForCar(q, 1).firstOrNull()
    }

    /**
     * The episode a podcast plays when it's played as a whole (its tile's play button, or "play <podcast>"): the
     * one in progress, else the next unplayed (in series order for serial shows). Null when there's nothing left.
     */
    suspend fun pickPodcastEpisode(podcast: PodcastModel): PodcastEpisodeBundle? {
        val origin = podcast.origin
        val episodes = db.podcastEpisodes().get(origin = origin, limit = MAX_VOICE_EPISODES, offset = 0)
        val serialOrder = if (podcast.isSerial()) {
            db.podcastEpisodes().getForCarSerial(origin, MAX_VOICE_EPISODES).map { it.episode.id }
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
        ) ?: return null
        return episodes.firstOrNull { it.episode.id == id }
    }

    /** [pickPodcastEpisode] for a podcast tile's id ("podcast:<origin>"); null for any other id. */
    suspend fun pickPodcastEpisode(mediaId: String): PodcastEpisodeBundle? {
        if (!mediaId.startsWith(CarIds.PODCAST_PREFIX)) return null
        val podcast = db.podcasts().getSync(mediaId.removePrefix(CarIds.PODCAST_PREFIX)) ?: return null
        return pickPodcastEpisode(podcast)
    }

    private suspend fun episodeRows(list: List<PodcastEpisodeBundle>, mixed: Boolean): List<MediaItem> =
        episodeRows(list.map { CarSections.Row(it, null) }, mixed)

    /** @param mediaId each row's media id from its episode id (plain "episode:<id>" unless a channel scopes it). */
    @JvmName("episodeRowsGrouped")
    private suspend fun episodeRows(
        rows: List<CarSections.Row<PodcastEpisodeBundle>>,
        mixed: Boolean,
        mediaId: (String) -> String = CarIds::episode
    ): List<MediaItem> {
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
                        // Already on the phone: no download button.
                        downloadState = if (app.hushpod.local.LocalAudio.isLocal(b.episode.origin)) {
                            PodcastEpisodeDownloadState.DOWNLOADED.value
                        } else {
                            b.download?.state
                        },
                        played = b.playState?.played == true
                    )
                ),
                groupTitle = row.group,
                mediaId = mediaId(id)
            )
        }
    }
}

private fun PodcastModel.isSerial() = itunesType.equals("serial", ignoreCase = true)
