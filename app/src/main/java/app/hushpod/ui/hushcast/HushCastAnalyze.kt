package app.hushpod.ui.hushcast

import android.content.Context
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.api.db.AppDatabase
import app.hushpod.manager.DownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What a user tap on "Filter this episode", "Filter again" or an Up Next row's filter
 * button does.  One place, so every entry point routes the same way:
 *  - an active worker (switched on, with an address) gets the job, forced to re-process;
 *  - otherwise a downloaded episode is analyzed on the phone, replacing any queued job;
 *  - otherwise the caller has to offer a download first.
 */
object HushCastAnalyze {

    enum class Outcome {
        /** Sent to the desktop or cloud worker. */
        SENT_TO_WORKER,
        /** Running on the phone now. */
        STARTED_ON_DEVICE,
        /** Queued on the phone; "Analyze only while charging" is on and the phone isn't charging. */
        WAITING_FOR_CHARGER,
        /** Not downloaded and no worker: offer to download first. */
        NEEDS_DOWNLOAD
    }

    suspend fun start(
        context: Context,
        db: AppDatabase,
        episodeId: String,
        actionMode: MuteActionMode,
        reprocessStage: String? = null,
        forceCloudReprocess: Boolean = false,
        /** Use this phone although the cloud is set up, because there aren't enough hours. */
        onThisPhone: Boolean = false,
        /** Shown in the notification: why the phone is doing it. */
        note: String? = null
    ): Outcome = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        // Nothing offers this for a file from a folder on the phone; if something asks anyway, leave it alone.
        if (app.hushpod.local.LocalAudio.isLocal(episodeId)) return@withContext Outcome.NEEDS_DOWNLOAD
        // The worker is used only when it's switched on and has an address (same rule everywhere).
        if (!onThisPhone && HushCastPrefs.isWorkerActive(appContext)) {
            val dao = AutoMuteDatabase.getInstance(appContext).dao()
            val existing = dao.getStatus(episodeId)
            dao.upsertStatus(
                (existing ?: EpisodeAnalysisStatusEntity(episodeId = episodeId)).copy(
                    badge = ReadinessBadge.ANALYZING.name,
                    progressPercent = 0,
                    stageLabel = "Queued…",
                    errorMessage = null
                )
            )
            DownloadManager.downloadEpisode(
                context = appContext,
                db = db,
                episodeId = episodeId,
                downloadMethod = DownloadAnalysisMethod.DESKTOP,
                forceReprocess = true,
                forceCloudReprocess = forceCloudReprocess,
                reprocessStage = reprocessStage
            )
            return@withContext Outcome.SENT_TO_WORKER
        }

        val bundle = runCatching { db.podcastEpisodes().getSyncNullable(episodeId) }.getOrNull()
        val file = bundle?.episode?.craftDownloadFile(appContext)
        if (bundle == null || file == null || !file.exists() || file.length() <= 0L) {
            return@withContext Outcome.NEEDS_DOWNLOAD
        }

        val waitingForCharger = HushCastPrefs.isAnalyzeOnlyWhileCharging(appContext) && !isCharging(appContext)
        val hadError = !AutoMuteDatabase.getInstance(appContext).dao().getStatus(episodeId)?.errorMessage.isNullOrBlank()
        if (!waitingForCharger) {
            // Only claim "Analyzing" when the work can actually start now.
            val dao = AutoMuteDatabase.getInstance(appContext).dao()
            val existing = dao.getStatus(episodeId)
            dao.upsertStatus(
                (existing ?: EpisodeAnalysisStatusEntity(episodeId = episodeId)).copy(
                    badge = ReadinessBadge.ANALYZING.name,
                    progressPercent = 0,
                    stageLabel = "Starting to filter…",
                    errorMessage = null
                )
            )
        } else if (onThisPhone) {
            val dao = AutoMuteDatabase.getInstance(appContext).dao()
            dao.getStatus(episodeId)?.let {
                dao.upsertStatus(
                    it.copy(
                        stageLabel = "Not enough cloud hours. This phone will filter it while charging",
                        errorMessage = null
                    )
                )
            }
        }
        // The publisher's transcript, when the feed has one, saves a full Whisper pass.  Bounded so
        // the tap's confirmation never waits long on a slow server.
        val feedTranscript = kotlinx.coroutines.withTimeoutOrNull(FEED_TRANSCRIPT_TIMEOUT_MS) {
            app.hushpod.api.download.FeedTranscriptFetcher.fetchBestForAnalysis(bundle.episode)
        }
        EpisodeAnalysisWorker.enqueueAnalyzeNow(
            context = appContext,
            episodeId = episodeId,
            audioPath = file.absolutePath,
            actionMode = actionMode,
            episodeTitle = bundle.episode.title,
            feedTranscriptRaw = feedTranscript?.raw,
            feedTranscriptMime = feedTranscript?.mime ?: bundle.episode.transcriptType,
            // A different queued job (e.g. auto-download's charging-only one) or an errored job is
            // replaced; an identical one that is already running is kept, so a second tap doesn't restart it.
            force = hadError,
            note = note
        )
        if (waitingForCharger) Outcome.WAITING_FOR_CHARGER else Outcome.STARTED_ON_DEVICE
    }

    /**
     * "Stop filtering": stops on-device analysis and the worker job (the cloud job used to keep
     * running, and billing, after a cancel), then puts the badge back to what's usable.
     */
    suspend fun cancel(context: Context, episodeId: String) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        EpisodeAnalysisWorker.cancelEpisode(appContext, episodeId)
        // Cancels the offload work and the job it's tracking in memory.
        app.hushpod.background.worker.PodcastEpisodeDownloadWorker.stopDownload(appContext, episodeId)
        // After an app restart that in-memory reference is gone, so cancel the saved job id too.
        HushCastPrefs.getWorkerJobId(appContext, episodeId)?.let { jobId ->
            val url = HushCastPrefs.getDesktopWorkerUrl(appContext)
            if (url.isNotBlank()) {
                runCatching {
                    app.hushpod.automute.desktop.DesktopWorkerClient.cancelJob(
                        url,
                        HushCastPrefs.getDesktopWorkerToken(appContext),
                        jobId
                    )
                }
            }
            HushCastPrefs.setWorkerJobId(appContext, episodeId, null)
        }
        val dao = AutoMuteDatabase.getInstance(appContext).dao()
        val status = dao.getStatus(episodeId) ?: return@withContext
        val hasTranscript = status.fileSha256.isNotBlank() && dao.getWordIndex(status.fileSha256) != null
        dao.upsertStatus(
            status.copy(
                badge = if (hasTranscript) ReadinessBadge.READY.name else ReadinessBadge.NOT_PROCESSED.name,
                progressPercent = if (hasTranscript) 100 else 0,
                stageLabel = "Cancelled",
                errorMessage = null,
                // Dates the cancel, so automatic analysis holds off (F1).
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * "Retry" on an episode that "Wait until checked" is holding after its check failed.
     *
     * The hold gate re-reads the analysis status and shows the error again while `errorMessage` is
     * set, so every outcome clears it: a missing download is fetched (and checked on arrival), and a
     * charging-only queue is left queued with the error gone. The returned outcome's [message] tells
     * the listener what happens next. Playback resumes on its own once the check passes.
     */
    suspend fun retryHeldCheck(
        context: Context,
        db: AppDatabase,
        episodeId: String,
        actionMode: MuteActionMode
    ): Outcome = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val outcome = start(appContext, db, episodeId, actionMode)
        val dao = AutoMuteDatabase.getInstance(appContext).dao()
        when (outcome) {
            Outcome.NEEDS_DOWNLOAD -> {
                // forceReprocess writes a fresh "Queued…" status (no error) and checks the file on arrival.
                DownloadManager.downloadEpisode(
                    context = appContext,
                    db = db,
                    episodeId = episodeId,
                    downloadMethod = app.hushpod.automute.engine.DownloadAnalysisMethod.ON_DEVICE,
                    forceReprocess = true
                )
            }
            Outcome.WAITING_FOR_CHARGER -> {
                dao.getStatus(episodeId)?.let { st ->
                    dao.upsertStatus(st.copy(errorMessage = null, stageLabel = "Waiting for charger…"))
                }
            }
            else -> Unit
        }
        outcome
    }

    private const val FEED_TRANSCRIPT_TIMEOUT_MS = 6_000L

    private fun isCharging(context: Context): Boolean =
        context.getSystemService(android.os.BatteryManager::class.java)?.isCharging == true
}
