package app.hushpod.api.sync.websync

import android.content.Context
import androidx.room.withTransaction
import app.hushpod.PodcastFolder
import app.hushpod.PodcastGridOrganization
import app.hushpod.SettingsRepository
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastEpisodePlayStateModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationModel
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.automute.storage.MuteRuleEntity
import app.hushpod.automute.storage.loadResolvedMuteWindows
import app.hushpod.automute.storage.toDomain
import app.hushpod.automute.worker.RuleReevaluationWorker
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.manager.AddPodcastResult
import app.hushpod.manager.DatabaseManager
import app.hushpod.manager.PlaybackAutoPrepare
import app.hushpod.manager.PodcastManager
import app.hushpod.scanner.AudioPolicyResolver
import app.hushpod.scanner.PlaybackOrchestrator
import app.hushpod.scanner.ResolvedAudioPolicy
import app.hushpod.scanner.StationAudioProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Web Sync's view of the phone's library, player and filter settings. Used for one sync run. */
class RoomWebSyncLocal(
    context: Context,
    private val state: WebSyncState,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : WebSyncLocal {
    private val appContext = context.applicationContext
    private val db = DatabaseManager.build(appContext)
    private val scans = AutoMuteDatabase.getInstance(appContext).dao()
    private val settings = SettingsRepository(appContext)
    private val podcasts = PodcastManager(db)

    // ---- What this phone has ----

    override suspend fun records(types: Set<String>): List<LocalRecord> = buildList {
        if (WebSyncRecords.SUBSCRIPTION in types) addAll(subscriptions())
        if (WebSyncRecords.FOLDER in types) addAll(folders())
        if (WebSyncRecords.STATION in types) addAll(stations().map { stationRecord(it) })
        if (WebSyncRecords.PLAYBACK in types) addAll(playback())
        if (WebSyncRecords.SEGMENTS in types) addAll(segments())
        if (WebSyncRecords.FILTER_PROFILE in types) add(filterProfile())
    }

    private suspend fun subscriptions(): List<LocalRecord> =
        db.podcastSubscriptions().allSortedByLastUpdate().map { it.podcast }.filter { isFeed(it.origin) }.map { podcast ->
            val feedUrl = sharedFeedUrl(podcast.origin)
            record(
                WebSyncRecords.SUBSCRIPTION,
                feedUrl,
                JSONObject()
                    .put("schema_version", 1)
                    .put("feedUrl", feedUrl)
                    .put("title", podcast.overrideTitle.ifBlank { podcast.title })
                    .put("author", podcast.author)
                    .put("imageUrl", podcast.imageUrl),
            )
        }

    private suspend fun folders(): List<LocalRecord> {
        PodcastGridOrganization.init(appContext) // A sync can run before any screen has loaded them.
        return PodcastGridOrganization.state.value.folders.mapIndexed { index, folder ->
            record(
                WebSyncRecords.FOLDER,
                folder.id,
                JSONObject()
                    .put("schema_version", 1)
                    .put("id", folder.id)
                    .put("name", folder.name)
                    .put("colorIndex", folder.colorIndex)
                    .put("sortOrder", index)
                    .put("feedUrls", JSONArray(folder.origins.filter(::isFeed).map(::sharedFeedUrl))),
            )
        }
    }

    private class StationUpNext(val station: StationModel, val episodes: List<PodcastEpisodeBundle>)

    /** Kept for one sync run, until something is saved that could change it. */
    private var stationsRead: List<StationUpNext>? = null

    /** Each station with the episodes it would play next, picked the same way as on the Scanner. */
    private suspend fun stations(): List<StationUpNext> = stationsRead ?: run {
        if (db.stations().getActiveStationsSync().isEmpty()) return@run emptyList()
        PlaybackOrchestrator.getOrderedDialChannels(db, settings).mapNotNull { channel ->
            val station = channel.stationDetails?.station ?: return@mapNotNull null
            StationUpNext(station, channel.lineup?.allPlayableItems.orEmpty().take(MAX_STATION_EPISODES).map { it.bundle })
        }
    }.also { stationsRead = it }

    private suspend fun stationRecord(upNext: StationUpNext): LocalRecord {
        val station = upNext.station
        val profile = StationAudioProfile.fromStation(station)
        val ownFilters = profile.filterLevel != null || profile.filterExplicit != null ||
            profile.filterReligious != null || profile.adPolicy != null
        // Each episode's own skip and mute times add up, and one record can only be so big.
        val episodes = if (ownFilters) upNext.episodes.take(MAX_OWN_FILTER_EPISODES) else upNext.episodes
        val scanned = finishedScans(episodes.map { it.episode.id })
        val payload = JSONObject()
            .put("schema_version", 1)
            .put("id", station.id)
            .put("name", station.name)
            .put("accentColor", station.accentColor)
            .put("sortOrder", station.sortOrder)
            .put("ownFilters", ownFilters)
            .put("episodes", JSONArray(episodes.mapNotNull { episodeJson(it.episode, scanned[it.episode.id]) }))
        if (ownFilters) {
            // The normal scan record has the filters used outside any station, so these go along with it.
            val segments = JSONObject()
            for (bundle in episodes) {
                val sha = scanned[bundle.episode.id]?.fileSha256 ?: continue
                segments.put(sha, segmentsJson(bundle.episode, sha, audioPolicy(bundle.episode, profile)))
            }
            payload.put("segments", segments)
        }
        return record(WebSyncRecords.STATION, station.id, payload)
    }

    private suspend fun playback(): List<LocalRecord> {
        val sinceSec = (nowMs() - PLAYBACK_WINDOW_MS) / 1000
        return db.podcastEpisodePlayStates().getChangedSince(sinceSec, MAX_PLAYBACK).mapNotNull { bundle ->
            val episode = bundle.episode
            val guid = sharedGuid(episode)
            if (!isFeed(episode.origin) || guid.isBlank()) return@mapNotNull null
            val feedUrl = sharedFeedUrl(episode.origin)
            val listenedAt = bundle.playState.lastUpdate * 1000
            record(
                WebSyncRecords.PLAYBACK,
                WebSyncRecords.playbackKey(feedUrl, guid),
                JSONObject()
                    .put("feedUrl", feedUrl)
                    .put("guid", guid)
                    .put("title", episode.title)
                    .put("showTitle", episode.podcastTitle)
                    .put("imageUrl", episode.imageUrl.orEmpty())
                    .put("audioUrl", episode.audioUrl)
                    .put("positionMs", bundle.playState.state * 1000L)
                    .put("durationMs", durationMs(episode))
                    .put("played", bundle.playState.played)
                    .put("approximate", false)
                    .put("listenedAt", listenedAt),
                clientTs = listenedAt,
            )
        }
    }

    /** Finished scans the browser is likely to need: Up Next, stations, what's playing, and the last month. */
    suspend fun scansToShare(): List<EpisodeAnalysisStatusEntity> {
        val stationIds = stations().flatMap { s -> s.episodes.map { it.episode.id } }
        val soon = (queueIds() + stationIds + listOfNotNull(PlaybackStatePrefs.loadLastPlayingEpisodeId(appContext))).toSet()
        val since = nowMs() - SCAN_WINDOW_MS
        return scans.getAllStatuses()
            .filter { it.badge == ReadinessBadge.READY.name && it.fileSha256.length == SHA256_LENGTH }
            .filter { it.episodeId in soon || it.updatedAt >= since }
            .sortedWith(compareByDescending<EpisodeAnalysisStatusEntity> { it.episodeId in soon }.thenByDescending { it.updatedAt })
            .distinctBy { it.fileSha256 }
            .take(MAX_SCANS)
    }

    private suspend fun segments(): List<LocalRecord> = scansToShare().mapNotNull { status ->
        val episode = db.podcastEpisodes().getSyncNullable(status.episodeId)?.episode ?: return@mapNotNull null
        if (!isFeed(episode.origin)) return@mapNotNull null
        val policy = audioPolicy(episode)
        val sha = status.fileSha256
        val durationMs = scans.getWordIndexDurationSec(sha)?.takeIf { it > 0 }?.let { (it * 1000).toLong() }
            ?: durationMs(episode)
        val chapters = db.episodeChapters().getByEpisodeSync(episode.id)
        val payload = JSONObject()
            .put("schema_version", 1)
            .put("original_feed_url", sharedFeedUrl(episode.origin))
            .put("episode_guid", sharedGuid(episode))
            .put("file_sha256", sha)
            .put("final_audio_url", episode.audioUrl)
            .put("audio_duration_ms", durationMs)
            .put("scan_version", status.pipelineVersion)
            .put(
                "filter_settings",
                filterJson(policy.filterSettings)
                    .put("wordMuting", policy.wordMutingEnabled)
                    .put("adPolicy", policy.adPolicy.name),
            )
            .put("segments", segmentsJson(episode, sha, policy))
        if (chapters.isNotEmpty()) {
            payload.put(
                "chapters",
                JSONArray(
                    chapters.map { chapter ->
                        JSONObject()
                            .put("start_ms", chapter.startMs)
                            .put("title", chapter.title)
                            .put("source", chapter.source)
                    },
                ),
            )
        }
        record(
            WebSyncRecords.SEGMENTS,
            sha,
            payload,
            scanVersion = status.pipelineVersion,
        )
    }

    /** What to bleep and skip in this file under [policy]. */
    private suspend fun segmentsJson(episode: PodcastEpisodeModel, sha: String, policy: ResolvedAudioPolicy): JSONArray {
        val mutes = if (policy.wordMutingEnabled) {
            scans.loadResolvedMuteWindows(sha, settings.hushCast.muteActionMode.first(), policy.filterSettings)
        } else {
            emptyList()
        }
        return WebSyncScans.segments(
            mutes = mutes,
            ads = scans.getAdSegments(sha).map { it.toDomain() },
            adPolicy = policy.adPolicy,
            skipScope = settings.hushCast.adAutoSkipScope.first(),
            skipClasses = settings.hushCast.podcastAutoSkipClasses(episode.origin).first()
                ?: settings.hushCast.adAutoSkipClasses.first(),
        )
    }

    private suspend fun filterProfile(): LocalRecord = record(
        WebSyncRecords.FILTER_PROFILE,
        WebSyncRecords.FILTER_PROFILE_KEY,
        JSONObject()
            .put("schema_version", 1)
            .put("settings", filterJson(HushCastPrefs.getFilterSettings(appContext)))
            .put("wordMuting", settings.hushCast.wordMutingEnabled.first())
            .put("muteAction", WebSyncScans.actionFor(settings.hushCast.muteActionMode.first()))
            .put("muteSound", WebSyncScans.soundFor(settings.hushCast.wordSound.first()))
            .put("adPolicy", settings.hushCast.adPolicyMode.first().name)
            // A browser that filters an episode itself needs these to skip the same parts as this phone.
            .put("adSkipScope", settings.hushCast.adAutoSkipScope.first().name)
            .put("adSkipClasses", JSONArray(settings.hushCast.adAutoSkipClasses.first().sorted()))
            .put("shows", showFilters())
            .put(
                "filtersOn",
                WebSyncScans.filtersOn(HushCastPrefs.getWorkerMode(appContext), HushCastPrefs.isWorkerActive(appContext)),
            )
            .put(
                "customRules",
                JSONArray(
                    scans.getAllRules().sortedBy { it.id }.map {
                        JSONObject()
                            .put("id", it.id)
                            .put("pattern", it.pattern)
                            .put("isRegex", it.isRegex)
                            .put("matchPlurals", it.matchPlurals)
                            .put("category", it.category)
                            .put("enabled", it.enabled)
                    },
                ),
            ),
    )

    /** Shows with filters of their own, by the address the other devices know them by. */
    private suspend fun showFilters(): JSONObject {
        val origins = db.podcastSubscriptions().allSortedByLastUpdate().map { it.podcast.origin }.filter(::isFeed).sorted()
        val choices = settings.hushCast.showFilterChoices(origins)
        val adPolicies = scans.getAllPodcastAdPolicies().associate { it.podcastOrigin to it.policyMode }
        val out = JSONObject()
        for (origin in origins) {
            val own = WebSyncScans.showFilters(
                wordMuting = choices[origin]?.wordMuting,
                profanity = HushCastPrefs.getPodcastProfanityLevel(appContext, origin),
                adPolicy = adPolicies[origin]?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() },
                skipClasses = choices[origin]?.autoSkipClasses,
            ) ?: continue
            out.put(sharedFeedUrl(origin), own)
        }
        return out
    }

    // ---- Saving what another device changed ----

    override suspend fun apply(
        type: String,
        rawKey: String,
        payload: JSONObject,
        deleted: Boolean,
    ): WebSyncLocal.Applied = when (type) {
        WebSyncRecords.SUBSCRIPTION -> if (deleted) unfollow(rawKey) else follow(rawKey)
        WebSyncRecords.FOLDER -> saveFolder(rawKey, payload, deleted)
        WebSyncRecords.PLAYBACK -> if (deleted) WebSyncLocal.Applied.KEPT_LOCAL else savePlayback(payload)
        WebSyncRecords.FILTER_PROFILE -> restoreFilters(payload, deleted)
        // Stations are made on the phone. A scan made in a browser stays as it is: the phone gets its own copy of
        // that result from the cloud when it needs the episode, and its record then takes over.
        else -> WebSyncLocal.Applied.KEPT_LOCAL
    }.also { stationsRead = null }

    private suspend fun saveFolder(id: String, payload: JSONObject, deleted: Boolean): WebSyncLocal.Applied {
        PodcastGridOrganization.init(appContext)
        if (deleted) {
            PodcastGridOrganization.deleteFolder(appContext, id)
            return WebSyncLocal.Applied.SAVED
        }
        val before = PodcastGridOrganization.state.value.folders.firstOrNull { it.id == id }
        val shows = payload.optJSONArray("feedUrls")?.strings().orEmpty().filter(::isFeed).map { localOrigin(it) }
        PodcastGridOrganization.saveSyncedFolder(
            appContext,
            PodcastFolder(
                id = id,
                name = payload.optString("name").trim().take(MAX_FOLDER_NAME).ifEmpty { before?.name ?: "Folder" },
                colorIndex = payload.optInt("colorIndex", before?.colorIndex ?: 0),
                // Shows that can't be synced, such as local files, stay where they are.
                origins = shows + before?.origins.orEmpty().filterNot(::isFeed),
            ),
            position = payload.optInt("sortOrder", Int.MAX_VALUE),
        )
        return WebSyncLocal.Applied.SAVED
    }

    private suspend fun follow(feedUrl: String): WebSyncLocal.Applied {
        if (!isFeed(feedUrl)) return WebSyncLocal.Applied.KEPT_LOCAL
        val saved = orLater { podcasts.addPodcast(feedUrl, seedColor = null) } ?: return WebSyncLocal.Applied.LATER
        val origin = when (saved) {
            is AddPodcastResult.Created -> saved.podcast.origin
            is AddPodcastResult.Duplicate -> saved.duplicate.origin
        }
        if (origin != feedUrl) {
            val alreadyShared = state.synced[WebSyncState.recordId(WebSyncRecords.SUBSCRIPTION, sharedFeedUrl(origin))]
            // The same show is already synced under its own address: this one is a second name for it.
            if (alreadyShared?.localHash != null) return WebSyncLocal.Applied.KEPT_LOCAL
            state.feedAliases[origin] = feedUrl
            PodcastGridOrganization.init(appContext)
            PodcastGridOrganization.replaceOrigin(appContext, old = feedUrl, new = origin)
        }
        return WebSyncLocal.Applied.SAVED
    }

    private suspend fun unfollow(feedUrl: String): WebSyncLocal.Applied {
        db.podcastSubscriptions().unsubscribe(localOrigin(feedUrl))
        return WebSyncLocal.Applied.SAVED
    }

    private suspend fun savePlayback(payload: JSONObject): WebSyncLocal.Applied {
        // An episode this phone hasn't seen yet arrives with the show or with Up Next.
        val episode = findEpisode(payload)?.episode ?: return WebSyncLocal.Applied.LATER
        val listenedAtSec = payload.optLong("listenedAt") / 1000
        val positionMs = payload.optLong("positionMs").coerceIn(0, MAX_POSITION_MS)
        val played = payload.optBoolean("played")
        val before = db.podcastEpisodePlayStates().getNullable(episode.id)
        if ((before?.lastUpdate ?: 0) >= listenedAtSec) return WebSyncLocal.Applied.KEPT_LOCAL
        if (!played && WebSyncPlayer.current?.moveIfPaused(episode.id, positionMs) == false) {
            return WebSyncLocal.Applied.KEPT_LOCAL
        }

        val savedNow = db.withTransaction {
            val playStates = db.podcastEpisodePlayStates()
            playStates.initStateIgnore(episode.id)
            // Listening may have carried on here while this was being looked up.
            if ((playStates.getNullable(episode.id)?.lastUpdate ?: 0) != (before?.lastUpdate ?: 0)) return@withTransaction false
            playStates.set(episode.id, (positionMs / 1000).toInt(), played, listenedAtSec)
            true
        }
        if (!savedNow) return WebSyncLocal.Applied.KEPT_LOCAL
        if (played && before?.played != true) {
            WebSyncPlayer.current?.let { player ->
                player.upNextIds()?.let { ids -> if (episode.id in ids) player.replaceUpNext(ids, ids - episode.id, emptyMap()) }
            }
            PlaybackOrchestrator.onEpisodeCompletedGlobally(db, episode.id)
        }
        return WebSyncLocal.Applied.SAVED
    }

    /**
     * After a lost phone is recovered, the new phone gets the old one's words and filter levels back.
     * At any other time this phone's own filters are the ones that count.
     */
    private suspend fun restoreFilters(payload: JSONObject, deleted: Boolean): WebSyncLocal.Applied {
        val firstSync = WebSyncState.recordId(WebSyncRecords.FILTER_PROFILE, WebSyncRecords.FILTER_PROFILE_KEY) !in state.synced
        val untouched = scans.getAllRules().isEmpty() && HushCastPrefs.getFilterSettings(appContext) == FilterSettings()
        if (deleted || !firstSync || !untouched) return WebSyncLocal.Applied.KEPT_LOCAL

        payload.optJSONObject("settings")?.let { saved ->
            val level = runCatching { ProfanityLevel.valueOf(saved.optString("profanity")) }.getOrNull()
            if (level != null) {
                HushCastPrefs.setFilterSettings(
                    appContext,
                    FilterSettings(level, saved.optBoolean("explicit"), saved.optBoolean("religious")),
                )
            }
        }
        val rules = payload.optJSONArray("customRules")?.objects().orEmpty().filter { it.optString("pattern").isNotBlank() }
        scans.upsertRulesIfNew(
            rules.map {
                MuteRuleEntity(
                    pattern = it.getString("pattern"),
                    isRegex = it.optBoolean("isRegex"),
                    matchPlurals = it.optBoolean("matchPlurals", true),
                    enabled = it.optBoolean("enabled", true),
                    category = it.optString("category", "Custom"),
                )
            },
        )
        RuleReevaluationWorker.enqueue(appContext, defaultActionMode = settings.hushCast.muteActionMode.first())
        return WebSyncLocal.Applied.SAVED
    }

    // ---- Now Playing and Up Next ----

    private var queueIdsRead: List<String> = emptyList()
    private val episodeIdByKey = HashMap<String, String>()

    private suspend fun queueIds(): List<String> =
        WebSyncPlayer.current?.upNextIds() ?: db.playbackQueue().getQueueSync().map { it.episodeId }

    override suspend fun currentEpisode(): WebSyncLocal.CurrentEpisode? {
        val id = loadedEpisodeId() ?: return null
        if (db.podcastEpisodePlayStates().getNullable(id)?.played == true) return null
        val episode = db.podcastEpisodes().getSyncNullable(id)?.episode ?: return null
        val scan = finishedScans(listOf(id))[id]
        val item = episodeJson(episode, scan)?.let(SyncQueueItem::parse) ?: return null
        return WebSyncLocal.CurrentEpisode(item, PlaybackStatePrefs.loadPlayedAt(appContext, id))
    }

    override suspend fun lastPlayedAtMs(): Long = PlaybackStatePrefs.loadLastPlayedAt(appContext)

    override suspend fun isBusy(): Boolean =
        !PlaybackStatePrefs.isUpNextActive(appContext) || WebSyncPlayer.current?.isBusy() == true

    override suspend fun find(item: SyncQueueItem): Boolean = findOrFetchEpisode(JSONObject(item.json)) != null

    override suspend fun showPaused(item: SyncQueueItem): Boolean {
        val next = findEpisode(JSONObject(item.json)) ?: return false
        val id = next.episode.id
        // It's downloaded and filtered when it's played here, not because it was played somewhere else. Saved
        // before it's in the player, where Play can be pressed at once. The same goes for the one it replaces,
        // which stays in Up Next.
        val isNew = PlaybackStatePrefs.addPickedUpEpisodeId(appContext, id, upNext = queueIds() + listOfNotNull(loadedEpisodeId()))
        if (!moveOnTo(next)) {
            if (isNew) PlaybackStatePrefs.takePickedUpEpisodeId(appContext, id)
            return false
        }
        WebSyncPlayer.pickedUp.tryEmit(Unit)
        return true
    }

    override suspend fun dropFinished(atMs: Long): Boolean {
        val loaded = loadedEpisodeId() ?: return true
        if (db.podcastEpisodePlayStates().getNullable(loaded)?.played != true) return true
        val next = queueIds().firstNotNullOfOrNull { id -> id.takeIf { it != loaded }?.let { db.podcastEpisodes().getSyncNullable(it) } }
        if (!moveOnTo(next)) return false
        // It left Up Next, so the other devices need to see it as the current one instead.
        if (next != null) PlaybackStatePrefs.savePlayedAt(appContext, next.episode.id, atMs)
        return true
    }

    private suspend fun loadedEpisodeId(): String? =
        (WebSyncPlayer.current?.currentEpisodeId() ?: PlaybackStatePrefs.loadLastPlayingEpisodeId(appContext))?.takeIf { it.isNotBlank() }

    /** Shows [next] in place of the paused episode, which goes on top of Up Next unless it's finished. */
    private suspend fun moveOnTo(next: PodcastEpisodeBundle?): Boolean {
        val player = WebSyncPlayer.current
        val inPlayer = player?.currentEpisodeId()
        val before = loadedEpisodeId()?.takeIf { it != next?.episode?.id }
        val keep = before?.let { db.podcastEpisodes().getSyncNullable(it) }?.takeUnless(::isFinished)
        val source = ActivePlaybackSource.UpNext.raw

        if (player != null && inPlayer != null) {
            val position = next?.playState?.takeUnless { it.played }?.state ?: 0
            val leftAtMs = player.swapPaused(
                expected = inPlayer,
                next = next?.createMediaItem(appContext, source),
                positionMs = position * 1000L,
                keep = keep?.let { { ms -> it.episode.createMediaItem(appContext, it.playState.at(it.episode.id, ms), source) } },
            ) ?: return false
            // Pausing saved its position already, but not where it was moved to since then.
            if (keep != null && keep.playState.at(keep.episode.id, leftAtMs) != keep.playState) {
                db.podcastEpisodePlayStates().initStateIgnore(keep.episode.id)
                db.podcastEpisodePlayStates().saveState(keep.episode.id, (leftAtMs / 1000).toInt())
            }
        } else {
            db.withTransaction {
                val queued = db.playbackQueue().getQueueSync().map { it.episodeId }
                db.playbackQueue().replaceQueue((listOfNotNull(keep?.episode?.id) + queued).distinct().filter { it != next?.episode?.id })
            }
            PlaybackStatePrefs.replaceLastPlayingEpisodeId(appContext, next?.episode?.id)
            if (player != null && next != null) {
                val saved = PlaybackOrchestrator.buildPlaylistForSource(appContext, db, settings, ActivePlaybackSource.UpNext) ?: return false
                if (!player.loadIfEmpty(saved.mediaItems, saved.startPositionMs)) return false
            }
        }
        return true
    }

    /** This state with the player's position, unless that's only a rounding apart or the player had none. */
    private fun PodcastEpisodePlayStateModel?.at(episodeId: String, positionMs: Long): PodcastEpisodePlayStateModel? {
        val seconds = (positionMs / 1000).toInt()
        if (seconds < 1 || (this != null && abs(seconds - state) <= 2)) return this
        return this?.copy(state = seconds) ?: PodcastEpisodePlayStateModel(episodeId, state = seconds)
    }

    /** The same rule as when another episode is played on the phone. */
    private fun isFinished(bundle: PodcastEpisodeBundle): Boolean {
        val state = bundle.playState ?: return false
        val duration = bundle.episode.duration
        return state.played || (state.state > 0 && duration > 0 && duration - state.state < FINISHED_MARGIN_SEC)
    }

    override suspend fun queue(): List<SyncQueueItem> {
        queueIdsRead = queueIds()
        val scanned = finishedScans(queueIdsRead)
        return queueIdsRead.mapNotNull { id ->
            val bundle = db.podcastEpisodes().getSyncNullable(id) ?: return@mapNotNull null
            val json = episodeJson(bundle.episode, scanned[id]) ?: return@mapNotNull null
            SyncQueueItem.parse(json)?.also { episodeIdByKey[it.key] = id }
        }
    }

    private suspend fun finishedScans(episodeIds: List<String>): Map<String, EpisodeAnalysisStatusEntity> =
        episodeIds.distinct().chunked(SQL_LIST_LIMIT).flatMap { scans.getStatusesForEpisodes(it) }
            .filter { it.badge == ReadinessBadge.READY.name && it.fileSha256.length == SHA256_LENGTH }
            .associateBy { it.episodeId }

    /** An episode as Up Next and stations list it, or null if other devices couldn't find it. */
    private fun episodeJson(episode: PodcastEpisodeModel, scan: EpisodeAnalysisStatusEntity?): JSONObject? {
        val guid = sharedGuid(episode)
        if (!isFeed(episode.origin) || guid.isBlank()) return null
        return JSONObject()
            .put("episodeId", episode.id)
            .put("guid", guid)
            .put("feedUrl", sharedFeedUrl(episode.origin))
            .put("title", episode.title)
            .put("showTitle", episode.podcastTitle)
            .put("audioUrl", episode.audioUrl)
            .put("imageUrl", episode.imageUrl.orEmpty())
            .put("durationMs", durationMs(episode))
            .put("fileSha256", scan?.fileSha256 ?: JSONObject.NULL)
            .put("scanned", scan != null)
    }

    override suspend fun replaceQueue(expected: List<String>, items: List<SyncQueueItem>): WebSyncLocal.QueueSaved {
        val missing = HashSet<String>()
        val added = ArrayList<PodcastEpisodeBundle>()
        val wanted = items.mapNotNull { item ->
            episodeIdByKey[item.key]?.let { return@mapNotNull it }
            val bundle = findOrFetchEpisode(JSONObject(item.json))
            if (bundle == null) missing += item.key else added += bundle
            bundle?.episode?.id
        }.distinct()
        // Up Next can hold entries that aren't synced, such as a local file. They stay, after the one before them.
        val ids = QueueMerge.weave(wanted, queueIdsRead.filter { it in wanted || it !in episodeIdByKey.values })

        val player = WebSyncPlayer.current
        val saved = if (player?.upNextIds() != null) {
            val source = ActivePlaybackSource.UpNext.raw
            player.replaceUpNext(queueIdsRead, ids, added.associate { it.episode.id to it.createMediaItem(appContext, source) })
        } else {
            db.withTransaction {
                val unchanged = db.playbackQueue().getQueueSync().map { it.episodeId } == queueIdsRead
                if (unchanged) db.playbackQueue().replaceQueue(ids)
                unchanged
            }
        }
        if (!saved) return WebSyncLocal.QueueSaved.ChangedMeanwhile

        // Download and check them the same way as when they're added on the phone.
        added.forEach { bundle ->
            orLater {
                PlaybackAutoPrepare.prepare(appContext, db, bundle, audioPolicy(bundle.episode).isAnyProtectionActive)
            }
        }
        return WebSyncLocal.QueueSaved.Saved(missing)
    }

    // ---- Finding shows and episodes ----

    private fun isFeed(url: String) = url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

    /** The address the other devices know this show by. */
    private fun sharedFeedUrl(origin: String) = state.feedAliases[origin] ?: origin

    private suspend fun localOrigin(feedUrl: String): String =
        state.feedAliases.entries.firstOrNull { it.value == feedUrl }?.key
            ?: podcasts.findExisting(feedUrl)?.origin
            ?: feedUrl

    /** Some feeds give no ID; the browser uses the audio address for those, and so does this. */
    private fun sharedGuid(episode: PodcastEpisodeModel) = episode.guid.ifBlank { episode.audioUrl }

    private fun durationMs(episode: PodcastEpisodeModel) = episode.duration.coerceAtLeast(0) * 1000L

    private suspend fun findEpisode(item: JSONObject): PodcastEpisodeBundle? {
        val origin = localOrigin(item.optString("feedUrl"))
        val guid = item.optString("guid")
        val audioUrl = item.optString("audioUrl")
        return guid.takeIf { it.isNotBlank() }?.let { db.podcastEpisodes().getSyncByOriginAndGuid(origin, it) }
            ?: audioUrl.takeIf { it.isNotBlank() }?.let { db.podcastEpisodes().getSyncByOriginAndAudioUrl(origin, it) }
    }

    private val feeds = HashMap<String, Pair<PodcastModel, List<PodcastEpisodeModel>>?>()

    /** Gets an episode the phone hasn't seen from its feed, without following the show. */
    private suspend fun findOrFetchEpisode(item: JSONObject): PodcastEpisodeBundle? {
        findEpisode(item)?.let { return it }
        val feedUrl = item.optString("feedUrl").takeIf(::isFeed) ?: return null
        if (feedUrl !in feeds) feeds[feedUrl] = orLater { podcasts.fetchPodcastFeed(localOrigin(feedUrl)) }
        val (podcast, episodes) = feeds[feedUrl] ?: return null
        val guid = item.optString("guid")
        val audioUrl = item.optString("audioUrl")
        val episode = episodes.firstOrNull { it.guid.isNotBlank() && it.guid == guid }
            ?: episodes.firstOrNull { it.audioUrl.isNotBlank() && (it.audioUrl == audioUrl || it.audioUrl == guid) }
            ?: return null
        podcasts.ensureEpisodePersistedWithoutSubscribing(podcast, episode, seedColor = null)
        return findEpisode(item) ?: db.podcastEpisodes().getSyncNullable(episode.id)
    }

    // ---- Filters ----

    /** The filters for this episode, in [station] or outside any station. */
    private suspend fun audioPolicy(episode: PodcastEpisodeModel, station: StationAudioProfile? = null): ResolvedAudioPolicy {
        val origin = episode.origin
        return AudioPolicyResolver.resolve(
            episodeId = episode.id,
            episodeOverride = null,
            activeStation = station,
            podcastWordMuting = settings.hushCast.podcastWordMuting(origin).first(),
            podcastProfanityLevel = HushCastPrefs.getPodcastProfanityLevel(appContext, origin),
            podcastAdPolicy = scans.getPodcastAdPolicy(origin)?.policyMode?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() },
            podcastSpeed = null,
            globalWordMuting = settings.hushCast.wordMutingEnabled.first(),
            globalFilters = HushCastPrefs.getFilterSettings(appContext),
            globalAdPolicy = settings.hushCast.adPolicyMode.first(),
            globalSpeed = 1f,
            globalWaitForFiltering = false,
        )
    }

    private fun filterJson(filters: FilterSettings) = JSONObject()
        .put("profanity", filters.profanity.name)
        .put("explicit", filters.explicit)
        .put("religious", filters.religious)

    private fun record(type: String, rawKey: String, payload: JSONObject, clientTs: Long? = null, scanVersion: Int? = null) =
        LocalRecord(type, rawKey, payload.put(WebSyncRecords.RAW_KEY, rawKey).toString(), clientTs, scanVersion)

    /** Null when a feed didn't answer or couldn't be read. Being stopped is not a failure. */
    private suspend fun <T> orLater(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("WebSync", "Will try again later: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val DAY_MS = 24 * 3_600_000L
        const val PLAYBACK_WINDOW_MS = 90 * DAY_MS
        const val MAX_PLAYBACK = 1000
        const val SCAN_WINDOW_MS = 30 * DAY_MS
        const val MAX_SCANS = 200
        const val MAX_STATION_EPISODES = 20
        const val MAX_OWN_FILTER_EPISODES = 10
        const val MAX_FOLDER_NAME = 60
        const val SHA256_LENGTH = 64
        const val SQL_LIST_LIMIT = 500
        const val FINISHED_MARGIN_SEC = 90
        const val MAX_POSITION_MS = 48 * 3_600_000L
    }
}
