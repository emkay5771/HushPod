package app.hushpod.scanner

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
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

    suspend fun prewarmAllStationsIfEligible(
        context: Context,
        db: AppDatabase,
        settingsRepository: SettingsRepository = SettingsRepository(context),
        onlyStationId: String? = null
    ): Int {
        val appCtx = context.applicationContext
        if (!settingsRepository.scanner.scannerEnabled.first()) return 0

        val allowMetered = settingsRepository.behavior.downloadMetered.first()
        if (!isNetworkEligible(appCtx, allowMetered)) return 0

        val stations: List<StationWithDetails> = if (onlyStationId != null) {
            listOfNotNull(db.stations().getStationSync(onlyStationId))
        } else {
            db.stations().getActiveStationsSync()
        }
        val activeTargets = stations.filter { (it.station.keepOfflineCount ?: 0) > 0 && !it.station.downloadedOnly }
        if (activeTargets.isEmpty()) return 0

        val subscribedOriginSet = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
        val subscribedPodcasts = db.podcasts().allSync().filter { it.origin in subscribedOriginSet }
        if (subscribedPodcasts.isEmpty()) return 0

        val neededOrigins = if (activeTargets.any { it.station.scopeEnum == StationScope.ALL_SHOWS }) {
            subscribedPodcasts.mapTo(HashSet()) { it.origin }
        } else {
            activeTargets.flatMapTo(HashSet()) { st -> st.shows.map { it.origin } }
        }

        val episodesByOrigin = HashMap<String, List<PodcastEpisodeBundle>>(neededOrigins.size)
        for (origin in neededOrigins) {
            if (origin in subscribedOriginSet) {
                episodesByOrigin[origin] = db.podcastEpisodes().get(origin, limit = 60, offset = 0)
            }
        }

        val autoMuteDao = AutoMuteDatabase.getInstance(appCtx).dao()
        val statusesById = autoMuteDao.getAllStatuses().associateBy { it.episodeId }
        val globalWordMuting = settingsRepository.hushCast.wordMutingEnabled.first()
        val globalFilters = HushCastPrefs.getFilterSettings(appCtx)
        val globalAdPolicy = settingsRepository.hushCast.adPolicyMode.first()
        val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.first()
        val globalWait = HushCastPrefs.isWaitForFilteringBeforePlay(appCtx)
        val muteActionMode = settingsRepository.hushCast.muteActionMode.first()
        val autoMethod = HushCastPrefs.getAutoDownloadMethod(appCtx)

        var scheduledCount = 0
        val processedEpisodeIds = HashSet<String>()

        for (details in activeTargets) {
            val targetCount = (details.station.keepOfflineCount ?: 0).coerceIn(1, 20)
            val lineup = StationSelectionEngine.buildLineup(
                details = details,
                subscribedPodcasts = subscribedPodcasts,
                episodesByOrigin = episodesByOrigin,
                continuationLimit = targetCount
            )
            val topCandidates = lineup.allPlayableItems.take(targetCount)
            val stationProfile = StationAudioProfile.fromStation(details.station)
            val resolvedStationPolicy = AudioPolicyResolver.resolve(
                episodeId = null,
                episodeOverride = null,
                activeStation = stationProfile,
                podcastWordMuting = null,
                podcastProfanityLevel = null,
                podcastAdPolicy = null,
                podcastSpeed = null,
                globalWordMuting = globalWordMuting,
                globalFilters = globalFilters,
                globalAdPolicy = globalAdPolicy,
                globalSpeed = globalSpeed,
                globalWaitForFiltering = globalWait
            )

            for (item in topCandidates) {
                val epId = item.bundle.episode.id
                if (!processedEpisodeIds.add(epId)) continue

                val localFile = item.bundle.episode.craftDownloadFile(appCtx, createDir = false)
                val isDownloaded = item.bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value &&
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

                // Already downloaded on disk: ensure Clean Audio analysis has run if station/global protection needs it
                val needsProtection = resolvedStationPolicy.isAnyProtectionActive ||
                    details.station.holdUntilClean ||
                    globalAdPolicy != AdPolicyMode.OFF
                if (!needsProtection || autoMethod == DownloadAnalysisMethod.SKIP_ANALYSIS) continue

                val status = statusesById[epId]
                if (status?.badge == ReadinessBadge.READY.name || status?.badge == ReadinessBadge.ANALYZING.name) {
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

        if (scheduledCount > 0) {
            Log.i(TAG, "Pre-warmed $scheduledCount episode download/analysis job(s) across ${activeTargets.size} station(s)")
        }
        return scheduledCount
    }

    private fun isNetworkEligible(context: Context, allowMetered: Boolean): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (allowMetered) return true
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }
}
