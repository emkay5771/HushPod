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
import app.hushpod.manager.DownloadManager
import kotlinx.coroutines.flow.first

/**
 * Background pre-warming for Scanner stations:
 * - On unmetered Wi-Fi (or when metered auto-downloads are explicitly allowed) after feed refresh or station save,
 *   auto-downloads & queues Clean Audio analysis for the top `N` (`keepOfflineCount` = 3, 5, 10; `null` = off)
 *   lineup episodes of each active station.
 * - Pauses completely when `scannerEnabled == false`.
 */
object StationPrewarmScheduler {

    private const val TAG = "StationPrewarm"
    private const val UNIQUE_WORK_PREFIX = "scanner_station_prewarm"
    internal const val KEY_STATION_ID = "station_id"
    internal const val KEY_ORIGIN = "podcast_origin"

    fun enqueueAsync(
        context: Context,
        onlyStationId: String? = null,
        onlyForOrigin: String? = null
    ) {
        val appCtx = context.applicationContext
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .build()
        val data = workDataOf(
            KEY_STATION_ID to onlyStationId,
            KEY_ORIGIN to onlyForOrigin
        )
        val req = OneTimeWorkRequestBuilder<StationPrewarmWorker>()
            .setConstraints(constraints)
            .setInputData(data)
            .build()
        val workName = when {
            !onlyStationId.isNullOrBlank() -> "${UNIQUE_WORK_PREFIX}_st_$onlyStationId"
            !onlyForOrigin.isNullOrBlank() -> "${UNIQUE_WORK_PREFIX}_or_${onlyForOrigin.hashCode()}"
            else -> UNIQUE_WORK_PREFIX
        }
        runCatching {
            WorkManager.getInstance(appCtx).enqueueUniqueWork(
                workName,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }.onFailure { Log.w(TAG, "Failed to enqueue pre-warm worker", it) }
    }

    suspend fun prewarmAllStationsIfEligible(
        context: Context,
        db: AppDatabase,
        settingsRepository: SettingsRepository = SettingsRepository(context),
        onlyStationId: String? = null,
        onlyForOrigin: String? = null
    ): Int {
        val appCtx = context.applicationContext
        if (!settingsRepository.scanner.scannerEnabled.first()) return 0

        val allowMetered = settingsRepository.behavior.downloadMetered.first()
        if (!isNetworkEligible(appCtx, allowMetered)) return 0

        val stations: List<StationWithDetails> = if (!onlyStationId.isNullOrBlank()) {
            listOfNotNull(db.stations().getStationSync(onlyStationId))
        } else {
            db.stations().getActiveStationsSync()
        }
        val activeTargets = stations.filter { st ->
            (st.station.keepOfflineCount ?: 0) > 0 &&
                (onlyForOrigin.isNullOrBlank() ||
                    st.station.scopeEnum == StationScope.ALL_SHOWS ||
                    st.shows.any { it.origin == onlyForOrigin })
        }
        if (activeTargets.isEmpty()) return 0

        val subscribedOriginSet = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
        val subscribedPodcasts = db.podcasts().allSync().filter { it.origin in subscribedOriginSet }
        if (subscribedPodcasts.isEmpty()) return 0

        val neededOrigins = if (activeTargets.any { it.station.scopeEnum == StationScope.ALL_SHOWS }) {
            subscribedPodcasts.mapTo(HashSet()) { it.origin }
        } else {
            activeTargets.flatMapTo(HashSet()) { st -> st.shows.map { it.origin } }
                .filterTo(HashSet()) { it in subscribedOriginSet }
        }
        if (neededOrigins.isEmpty()) return 0

        val episodesByOrigin = HashMap<String, List<PodcastEpisodeBundle>>(neededOrigins.size)
        for (chunk in neededOrigins.chunked(250)) {
            for (bundle in db.podcastEpisodes().getUnplayedByOriginsLight(chunk)) {
                episodesByOrigin.getOrPut(bundle.episode.origin) { ArrayList() }.let { list ->
                    (list as MutableList).add(bundle)
                }
            }
        }

        // Same schedule judgement as the Scanner's own lineup, so prewarm picks the episodes that will play.
        val historyByOrigin = PlaybackOrchestrator.loadRecentHistoryByOrigin(db, neededOrigins)

        val autoMuteDao = AutoMuteDatabase.getInstance(appCtx).dao()
        // F4: only the candidate episodes' rows, not the whole status table.
        val statusesById = HashMap<String, app.hushpod.automute.storage.EpisodeAnalysisStatusEntity>()
        for (chunk in episodesByOrigin.values.flatten().map { it.episode.id }.distinct().chunked(500)) {
            autoMuteDao.getStatusesForEpisodes(chunk).associateByTo(statusesById) { it.episodeId }
        }
        val podcastAdPolicies = autoMuteDao.getAllPodcastAdPolicies().associateBy { it.podcastOrigin }
        val globalWordMuting = settingsRepository.hushCast.wordMutingEnabled.first()
        val globalFilters = HushCastPrefs.getFilterSettings(appCtx)
        val globalAdPolicy = settingsRepository.hushCast.adPolicyMode.first()
        val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.first()
        val globalWait = HushCastPrefs.isWaitForFilteringBeforePlay(appCtx)
        val muteActionMode = settingsRepository.hushCast.muteActionMode.first()
        val autoMethod = HushCastPrefs.getAutoDownloadMethod(appCtx)
        val workerActive = HushCastPrefs.getWorkerMode(appCtx) != WorkerMode.OFF
        val chargingOnly = HushCastPrefs.isAnalyzeOnlyWhileCharging(appCtx)
        val chargingNow = !chargingOnly || isDeviceCharging(appCtx)

        var scheduledCount = 0
        val processedEpisodeIds = HashSet<String>()

        for (details in activeTargets) {
            val targetCount = (details.station.keepOfflineCount ?: 0).coerceIn(1, 20)
            // With "Downloaded episodes only" the lineup holds only what's already saved, so pick what to
            // fetch as if it were off: that is how such a station refills itself.
            val pickFrom = if (details.station.downloadedOnly) {
                details.copy(station = details.station.copy(downloadedOnly = false))
            } else {
                details
            }
            val lineup = StationSelectionEngine.buildLineup(
                details = pickFrom,
                subscribedPodcasts = subscribedPodcasts,
                episodesByOrigin = episodesByOrigin,
                historyByOrigin = historyByOrigin,
                continuationLimit = targetCount
            )
            val topCandidates = lineup.allPlayableItems.take(targetCount)
            val stationProfile = StationAudioProfile.fromStation(details.station)

            for (item in topCandidates) {
                val epId = item.bundle.episode.id
                if (!processedEpisodeIds.add(epId)) continue

                val dlState = item.bundle.download?.state
                if (dlState == PodcastEpisodeDownloadState.DOWNLOADING.value) {
                    continue
                }

                val localFile = item.bundle.episode.craftDownloadFile(appCtx, createDir = false)
                val isDownloaded = dlState == PodcastEpisodeDownloadState.DOWNLOADED.value &&
                    localFile.exists() && localFile.length() > 0L

                if (!isDownloaded) {
                    runCatching {
                        DownloadManager.downloadEpisode(
                            context = appCtx,
                            db = db,
                            episodeId = epId,
                            auto = true
                        )
                        scheduledCount++
                    }.onFailure { Log.w(TAG, "Pre-warm download enqueue failed for $epId", it) }
                    continue
                }

                val origin = item.bundle.episode.origin
                val podWord = settingsRepository.hushCast.podcastWordMuting(origin).first()
                val podLevel = HushCastPrefs.getPodcastProfanityLevel(appCtx, origin)
                val podAd = podcastAdPolicies[origin]?.policyMode?.let {
                    runCatching { AdPolicyMode.valueOf(it) }.getOrNull()
                }
                val resolvedPolicy = AudioPolicyResolver.resolve(
                    episodeId = epId,
                    episodeOverride = null,
                    activeStation = stationProfile,
                    podcastWordMuting = podWord,
                    podcastProfanityLevel = podLevel,
                    podcastAdPolicy = podAd,
                    podcastSpeed = null,
                    globalWordMuting = globalWordMuting,
                    globalFilters = globalFilters,
                    globalAdPolicy = globalAdPolicy,
                    globalSpeed = globalSpeed,
                    globalWaitForFiltering = globalWait
                )

                val needsProtection = resolvedPolicy.isAnyProtectionActive || details.station.holdUntilClean
                if (!needsProtection || autoMethod == DownloadAnalysisMethod.SKIP_ANALYSIS) continue
                if (workerActive || !chargingNow) continue

                // A lineup item from outside the prefetched origins (a continuation) is looked up singly.
                val status = if (statusesById.containsKey(epId)) statusesById[epId] else autoMuteDao.getStatus(epId)
                if (status?.badge == ReadinessBadge.READY.name ||
                    status?.badge == ReadinessBadge.ANALYZING.name ||
                    !status?.errorMessage.isNullOrBlank() ||
                    EpisodeAnalysisWorker.isHeldByUserCancel(status)
                ) {
                    continue
                }

                runCatching {
                    val feedTranscript = FeedTranscriptFetcher.fetchBestForAnalysis(item.bundle.episode)
                    EpisodeAnalysisWorker.enqueueAnalyzeNow(
                        context = appCtx,
                        episodeId = epId,
                        audioPath = localFile.absolutePath,
                        actionMode = muteActionMode,
                        episodeTitle = item.bundle.episode.title,
                        feedTranscriptRaw = feedTranscript?.raw,
                        feedTranscriptMime = feedTranscript?.mime ?: item.bundle.episode.transcriptType
                    )
                    scheduledCount++
                }.onFailure { Log.w(TAG, "Pre-warm analysis enqueue failed for $epId", it) }
            }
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
        val stationId = inputData.getString(StationPrewarmScheduler.KEY_STATION_ID)
        val origin = inputData.getString(StationPrewarmScheduler.KEY_ORIGIN)
        StationPrewarmScheduler.prewarmAllStationsIfEligible(
            context = applicationContext,
            db = db,
            onlyStationId = stationId,
            onlyForOrigin = origin
        )
        return Result.success()
    }
}
