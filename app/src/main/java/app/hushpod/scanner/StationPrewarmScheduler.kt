package app.hushpod.scanner

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.api.download.FeedTranscriptFetcher
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.billing.CloudHours
import app.hushpod.manager.DownloadManager
import app.hushpod.manager.PlaybackAutoPrepare
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Gets what's coming up on stations ready before you play it, over Wi-Fi unless mobile data is allowed for automatic
 * downloads. How much is in [StationDownloads]. Every pass looks at all stations, because they share one limit, and
 * also removes what stations no longer need. With Stations switched off, only the removing is left.
 */
object StationPrewarmScheduler {

    private const val TAG = "StationPrewarm"
    private const val UNIQUE_WORK = "scanner_station_prewarm"
    internal const val KEY_ORIGIN = "podcast_origin"
    private val onePass = Mutex()

    /** Episodes playing or waiting to play since the app started: their downloads are never stopped halfway. */
    val askedToPlay: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * @param onlyForOrigin skip the pass unless a station plays this show.
     * @param now don't wait for Wi-Fi: the pass can still make room, and checks the network before it downloads.
     */
    fun enqueueAsync(context: Context, onlyForOrigin: String? = null, now: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (now) NetworkType.NOT_REQUIRED else NetworkType.UNMETERED)
            .build()
        val req = OneTimeWorkRequestBuilder<StationPrewarmWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(KEY_ORIGIN to onlyForOrigin))
            .build()
        val workName = when {
            now -> "${UNIQUE_WORK}_now"
            !onlyForOrigin.isNullOrBlank() -> "${UNIQUE_WORK}_or_${onlyForOrigin.hashCode()}"
            else -> UNIQUE_WORK
        }
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(workName, ExistingWorkPolicy.REPLACE, req)
        }.onFailure { Log.w(TAG, "Failed to enqueue pre-warm worker", it) }
    }

    suspend fun prewarmAllStationsIfEligible(
        context: Context,
        db: AppDatabase,
        settingsRepository: SettingsRepository = SettingsRepository(context),
        onlyForOrigin: String? = null
    ): Int = onePass.withLock {
        val appCtx = context.applicationContext
        val stationsOn = settingsRepository.scanner.scannerEnabled.first()
        val stations = if (stationsOn) db.stations().getActiveStationsSync() else emptyList()
        if (!onlyForOrigin.isNullOrBlank() && stations.none { it.keepsReady && it.plays(onlyForOrigin) }) return 0

        val limit = StationDownloads.limitBytes(settingsRepository.behavior.stationStorageGb.first())
        val plan = plan(appCtx, db, settingsRepository, stations, limit)
        val online = isNetworkEligible(appCtx, settingsRepository.behavior.downloadMetered.first())
        cleanUp(appCtx, db, plan, stations.filter { it.station.getsNextReady }, limit, makeRoom = online)
        if (!online || plan.shares.isEmpty()) return 0
        getReady(appCtx, db, settingsRepository, plan)
    }

    private val StationWithDetails.keepsReady: Boolean get() = (station.keepOfflineCount ?: 0) > 0

    private fun StationWithDetails.plays(origin: String): Boolean =
        station.scopeEnum == StationScope.ALL_SHOWS || shows.any { it.origin == origin }

    /** @param shares by station ID. Stations that don't download ahead aren't in it. */
    class Plan(
        val stations: List<StationWithDetails>,
        val items: Map<String, PodcastEpisodeBundle>,
        val shares: Map<String, StationShare>
    ) {
        val wantedIds: Set<String> get() = shares.values.flatMapTo(HashSet()) { share -> share.episodes.map { it.id } }
    }

    /** What each of [stations] has on the phone, or would download now. Changes nothing. */
    suspend fun plan(
        context: Context,
        db: AppDatabase,
        settingsRepository: SettingsRepository,
        stations: List<StationWithDetails>,
        limitBytes: Long?
    ): Plan {
        val targets = stations.filter { it.keepsReady }
        val nothing = Plan(targets, emptyMap(), emptyMap())
        if (targets.isEmpty()) return nothing

        val subscribedOriginSet = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
        val subscribedPodcasts = db.podcasts().allSync().filter { it.origin in subscribedOriginSet }
        val neededOrigins = if (targets.any { it.station.scopeEnum == StationScope.ALL_SHOWS }) {
            subscribedPodcasts.mapTo(HashSet()) { it.origin }
        } else {
            targets.flatMapTo(HashSet()) { st -> st.shows.map { it.origin } }
                .filterTo(HashSet()) { it in subscribedOriginSet }
        }
        if (neededOrigins.isEmpty()) return nothing

        val episodesByOrigin = HashMap<String, MutableList<PodcastEpisodeBundle>>(neededOrigins.size)
        for (chunk in neededOrigins.chunked(250)) {
            for (bundle in db.podcastEpisodes().getUnplayedByOriginsLight(chunk)) {
                episodesByOrigin.getOrPut(bundle.episode.origin) { ArrayList() }.add(bundle)
            }
        }
        // Same schedule judgement as the Scanner's own lineup, so this picks the episodes that will play.
        val historyByOrigin = PlaybackOrchestrator.loadRecentHistoryByOrigin(db, neededOrigins)
        val bleepedOrigins = db.localAudio().bleepedOrigins().toSet()

        val items = HashMap<String, PodcastEpisodeBundle>()
        val wishes = targets.map { details ->
            // With "Downloaded episodes only" the lineup holds only what's already saved, so pick what to
            // fetch as if it were off: that is how such a station refills itself.
            val pickFrom = if (details.station.downloadedOnly) {
                details.copy(station = details.station.copy(downloadedOnly = false))
            } else {
                details
            }
            // "One episode a day" is left out here (no `heardAtSecByOrigin`, and later days included): the episodes to
            // get ready are also those for tomorrow and after.
            val lineup = StationSelectionEngine.buildLineup(
                details = pickFrom,
                subscribedPodcasts = subscribedPodcasts,
                episodesByOrigin = episodesByOrigin,
                historyByOrigin = historyByOrigin,
                includeLaterDays = true,
                bleepedOrigins = bleepedOrigins,
                continuationLimit = StationDownloads.MAX_EPISODES
            )
            val next = lineup.allPlayableItems.asSequence()
                .map { it.bundle }
                .filterNot { app.hushpod.local.LocalAudio.isLocal(it.episode.id) }
                .take(StationDownloads.MAX_EPISODES)
                .onEach { items[it.episode.id] = it }
                .map { comingUp(context, it) }
                .toList()
            StationWish(details.station.id, details.station.keepOfflineCount ?: 0, next)
        }
        val inUse = savedByStations(db, targets).filter { it.inUse }.associate { it.id to it.bytes }
        val shares = StationDownloads.share(wishes, limitBytes, freeBytes(context), inUse)
        return Plan(targets, items, shares)
    }

    private fun comingUp(context: Context, bundle: PodcastEpisodeBundle): ComingUp {
        val saved = isSaved(context, bundle)
        val download = bundle.download
        return ComingUp(
            id = bundle.episode.id,
            seconds = StationDownloads.lengthOrGuess(bundle.episode.duration),
            bytes = download?.size?.takeIf { saved && it > 0L } ?: StationDownloads.guessBytes(bundle.episode.duration),
            saved = saved,
            notOurs = download != null && DownloadStarter.stationId(download.startedBy) == null
        )
    }

    private fun isSaved(context: Context, bundle: PodcastEpisodeBundle): Boolean {
        if (bundle.download?.state != PodcastEpisodeDownloadState.DOWNLOADED.value) return false
        val file = bundle.episode.craftDownloadFile(context, createDir = false)
        return file.exists() && file.length() > 0L
    }

    fun freeBytes(context: Context): Long =
        runCatching { android.os.StatFs(context.noBackupFilesDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    private suspend fun savedByStations(db: AppDatabase, stations: List<StationWithDetails>): List<StationSaved> {
        val mine = db.podcastEpisodeDownloads().byStationsSync()
        if (mine.isEmpty()) return emptyList()
        val kept = db.podcastEpisodeDownloads().queuedOrListedIds().toHashSet()
        app.hushpod.background.HushCastEngineBridge.currentEpisodeId?.let { kept += it }
        val now = System.currentTimeMillis()
        val stationIds = stations.mapTo(HashSet()) { it.station.id }
        return mine.map { bundle ->
            val play = bundle.playState
            val lastPlayedMs = (play?.lastUpdate ?: 0L) * 1000L
            val halfHeard = play != null && !play.played && play.state > 0 && StationDownloads.isRecent(lastPlayedMs, now)
            StationSaved(
                id = bundle.download.episodeId,
                bytes = bundle.download.size,
                playedAtMs = lastPlayedMs.takeIf { play?.played == true },
                wantedAtMs = bundle.download.wantedAt,
                inUse = halfHeard || bundle.download.episodeId in kept,
                pointless = bundle.download.state == PodcastEpisodeDownloadState.DOWNLOADING.value &&
                    bundle.download.episodeId !in askedToPlay &&
                    DownloadStarter.stationId(bundle.download.startedBy) !in stationIds
            )
        }
    }

    /**
     * @param downloading the stations that get episodes ready. What the others were still downloading stops.
     * @param makeRoom also remove leftovers that are in the way of what's about to download.
     */
    private suspend fun cleanUp(
        context: Context,
        db: AppDatabase,
        plan: Plan,
        downloading: List<StationWithDetails>,
        limitBytes: Long?,
        makeRoom: Boolean
    ) {
        val downloads = db.podcastEpisodeDownloads()
        val now = System.currentTimeMillis()
        val wanted = plan.wantedIds
        wanted.chunked(500).forEach { downloads.setWanted(it, now) }

        val newBytes = plan.shares.values.flatMap { it.episodes }.distinctBy { it.id }
            .filter { !it.saved && !it.notOurs }
            .sumOf { it.bytes }
        val remove = StationDownloads.toRemove(
            savedByStations(db, downloading), wanted, limitBytes, now, newBytes = if (makeRoom) newBytes else 0L
        )
        for (id in remove) {
            val episode = db.podcastEpisodes().getSyncNullable(id)?.episode
            if (episode == null) downloads.delete(id) else DownloadManager.deleteEpisodeDownload(context, db, episode)
        }
        if (remove.isNotEmpty()) Log.i(TAG, "Removed ${remove.size} station download(s)")
    }

    private suspend fun getReady(
        appCtx: Context,
        db: AppDatabase,
        settingsRepository: SettingsRepository,
        plan: Plan
    ): Int {
        val autoMuteDao = AutoMuteDatabase.getInstance(appCtx).dao()
        val podcastAdPolicies = autoMuteDao.getAllPodcastAdPolicies().associateBy { it.podcastOrigin }
        val globalWordMuting = settingsRepository.hushCast.wordMutingEnabled.first()
        val globalFilters = HushCastPrefs.getFilterSettings(appCtx)
        val globalAdPolicy = settingsRepository.hushCast.adPolicyMode.first()
        val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.first()
        val globalWait = HushCastPrefs.isWaitForFilteringBeforePlay(appCtx)
        val muteActionMode = settingsRepository.hushCast.muteActionMode.first()
        val autoMethod = HushCastPrefs.getAutoDownloadMethod(appCtx)
        val workerActive = HushCastPrefs.getWorkerMode(appCtx) != WorkerMode.OFF
        // Saved without filtering while only the last cloud hours were left. With new hours they can be made ready.
        val cloudAgain = PlaybackAutoPrepare.needsCloud(appCtx) && !CloudHours.keepsLastHours(appCtx)
        val chargingNow = !HushCastPrefs.isAnalyzeOnlyWhileCharging(appCtx) || isDeviceCharging(appCtx)

        var scheduledCount = 0
        val processedEpisodeIds = HashSet<String>()
        // Every station's next episode first, then every second one.
        val inTurn = (0 until StationDownloads.MAX_EPISODES).flatMap { turn ->
            plan.stations.mapNotNull { details ->
                plan.shares[details.station.id]?.episodes?.getOrNull(turn)?.let { details to it }
            }
        }
        for ((details, episode) in inTurn) {
            val epId = episode.id
            if (!processedEpisodeIds.add(epId)) continue
            val bundle = plan.items[epId] ?: continue
            if (bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADING.value) continue

            if (!episode.saved) {
                runCatching {
                    DownloadManager.downloadEpisode(
                        context = appCtx,
                        db = db,
                        episodeId = epId,
                        auto = true,
                        startedBy = DownloadStarter.station(details.station.id)
                    )
                    scheduledCount++
                }.onFailure { Log.w(TAG, "Pre-warm download enqueue failed for $epId", it) }
                continue
            }

            val origin = bundle.episode.origin
            val resolvedPolicy = AudioPolicyResolver.resolve(
                episodeId = epId,
                episodeOverride = null,
                activeStation = StationAudioProfile.fromStation(details.station),
                podcastWordMuting = settingsRepository.hushCast.podcastWordMuting(origin).first(),
                podcastProfanityLevel = HushCastPrefs.getPodcastProfanityLevel(appCtx, origin),
                podcastAdPolicy = podcastAdPolicies[origin]?.policyMode?.let {
                    runCatching { AdPolicyMode.valueOf(it) }.getOrNull()
                },
                podcastSpeed = null,
                globalWordMuting = globalWordMuting,
                globalFilters = globalFilters,
                globalAdPolicy = globalAdPolicy,
                globalSpeed = globalSpeed,
                globalWaitForFiltering = globalWait
            )
            val needsProtection = resolvedPolicy.isAnyProtectionActive || details.station.holdUntilClean
            if (!needsProtection || autoMethod == DownloadAnalysisMethod.SKIP_ANALYSIS) continue
            val canFilterNow = if (workerActive) cloudAgain else chargingNow
            if (!canFilterNow) continue

            val status = autoMuteDao.getStatus(epId)
            if (status?.badge == ReadinessBadge.READY.name ||
                status?.badge == ReadinessBadge.ANALYZING.name ||
                !status?.errorMessage.isNullOrBlank() ||
                EpisodeAnalysisWorker.isHeldByUserCancel(status)
            ) {
                continue
            }

            if (cloudAgain) {
                runCatching {
                    DownloadManager.downloadEpisode(
                        context = appCtx,
                        db = db,
                        episodeId = epId,
                        auto = true,
                        startedBy = DownloadStarter.station(details.station.id)
                    )
                    scheduledCount++
                }.onFailure { Log.w(TAG, "Filtering a saved episode failed for $epId", it) }
                continue
            }

            runCatching {
                val feedTranscript = FeedTranscriptFetcher.fetchBestForAnalysis(bundle.episode)
                EpisodeAnalysisWorker.enqueueAnalyzeNow(
                    context = appCtx,
                    episodeId = epId,
                    audioPath = bundle.episode.craftDownloadFile(appCtx, createDir = false).absolutePath,
                    actionMode = muteActionMode,
                    episodeTitle = bundle.episode.title,
                    feedTranscriptRaw = feedTranscript?.raw,
                    feedTranscriptMime = feedTranscript?.mime ?: bundle.episode.transcriptType
                )
                scheduledCount++
            }.onFailure { Log.w(TAG, "Pre-warm analysis enqueue failed for $epId", it) }
        }
        return scheduledCount
    }

    private fun isDeviceCharging(context: Context): Boolean {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun isNetworkEligible(context: Context, allowMetered: Boolean): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING).not() &&
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        ) {
            return false
        }
        val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        return isUnmetered || allowMetered
    }
}

class StationPrewarmWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val db = app.hushpod.manager.DatabaseManager.build(applicationContext)
        val origin = inputData.getString(StationPrewarmScheduler.KEY_ORIGIN)
        StationPrewarmScheduler.prewarmAllStationsIfEligible(
            context = applicationContext,
            db = db,
            onlyForOrigin = origin
        )
        return Result.success()
    }
}
