package app.hushpod.manager

import android.content.Context
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.download.FeedTranscriptFetcher
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import kotlinx.coroutines.flow.first

/**
 * What playing or queueing an episode does with your download and Clean Audio settings, the same for Up Next,
 * stations and playlists:
 *  - not downloaded, and "Auto-download queued episodes" is on (or Clean Audio is active and HushPod's
 *    auto-download for what you play is on): download it, as an automatic download (its network rules apply);
 *  - otherwise, with Clean Audio active and automatic analysis not set to Skip: a downloaded episode is checked
 *    on the phone, and with a desktop or cloud worker paired, a streamed one is handed to the worker.
 * Nothing is repeated: an episode already downloading, checked, being checked, or whose check you cancelled
 * is left alone. A download whose file is gone counts as not downloaded.
 *
 * @param protectionActive whether Clean Audio applies to this episode where it plays (word muting or ad
 *   skipping on), so a station set to Original audio never starts a check.
 */
object PlaybackAutoPrepare {

    suspend fun prepare(
        context: Context,
        db: AppDatabase,
        bundle: PodcastEpisodeBundle,
        protectionActive: Boolean
    ) {
        val appCtx = context.applicationContext
        val repo = SettingsRepository(appCtx)
        val downloadState = bundle.download?.state
        // Downloaded means the file is there: a download whose file was removed counts as not downloaded.
        val localFile = bundle.episode.craftDownloadFile(appCtx, createDir = false)
        val isDownloaded = downloadState == PodcastEpisodeDownloadState.DOWNLOADED.value &&
            localFile.exists() && localFile.length() > 0L
        val isDownloading = downloadState == PodcastEpisodeDownloadState.DOWNLOADING.value
        val queueAutoDl = repo.behavior.autoDownloadQueue.first()
        val hushAutoDl = repo.hushCast.autoDownloadUpNext.first() && protectionActive

        if (!isDownloaded && (queueAutoDl || hushAutoDl)) {
            if (!isDownloading) {
                DownloadManager.downloadEpisode(context = appCtx, db = db, episodeId = bundle.episode.id, auto = true)
            }
            return
        }

        if (!protectionActive) return
        if (HushCastPrefs.getAutoDownloadMethod(appCtx) == DownloadAnalysisMethod.SKIP_ANALYSIS) return

        val status = AutoMuteDatabase.getInstance(appCtx).dao().getStatus(bundle.episode.id)
        if (status?.badge == ReadinessBadge.READY.name ||
            status?.badge == ReadinessBadge.ANALYZING.name ||
            // The user cancelled this one recently: playing it doesn't restart the check.
            EpisodeAnalysisWorker.isHeldByUserCancel(status)
        ) {
            return
        }

        val localPath = if (isDownloaded) localFile.absolutePath else null
        if (localPath != null) {
            val feedTranscript = FeedTranscriptFetcher.fetchBestForAnalysis(bundle.episode)
            EpisodeAnalysisWorker.enqueueAnalyzeNow(
                context = appCtx,
                episodeId = bundle.episode.id,
                audioPath = localPath,
                actionMode = repo.hushCast.muteActionMode.first(),
                episodeTitle = bundle.episode.title,
                feedTranscriptRaw = feedTranscript?.raw,
                feedTranscriptMime = feedTranscript?.mime ?: bundle.episode.transcriptType
            )
        } else if (HushCastPrefs.isWorkerActive(appCtx) && !isDownloading) {
            DownloadManager.downloadEpisode(context = appCtx, db = db, episodeId = bundle.episode.id, auto = true)
        }
    }
}
