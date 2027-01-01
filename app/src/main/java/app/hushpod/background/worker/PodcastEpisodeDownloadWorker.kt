package app.hushpod.background.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.hushpod.SettingsRepository
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.background.work.DownloadWorkOutcome
import app.hushpod.background.work.PodcastEpisodeDownloadWork
import app.hushpod.manager.DatabaseManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

const val KEY_EPISODE_ID = "KEY_EPISODE_ID"
const val KEY_DOWNLOAD_METHOD = "KEY_DOWNLOAD_METHOD"
const val KEY_IS_AUTO = "KEY_IS_AUTO"
const val KEY_FORCE_REPROCESS = "KEY_FORCE_REPROCESS"
const val KEY_FORCE_CLOUD_REPROCESS = "KEY_FORCE_CLOUD_REPROCESS"
const val KEY_REPROCESS_STAGE = "KEY_REPROCESS_STAGE"
const val KEY_STARTED_BY = "KEY_STARTED_BY"

class PodcastEpisodeDownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val db by lazy { DatabaseManager.build(context) }

    override suspend fun doWork(): Result {
        val episodeId = inputData.getString(KEY_EPISODE_ID) ?: return Result.failure()
        val method = inputData.getString(KEY_DOWNLOAD_METHOD)?.let { raw ->
            runCatching { app.hushpod.automute.engine.DownloadAnalysisMethod.valueOf(raw) }.getOrNull()
        } ?: app.hushpod.automute.engine.DownloadAnalysisMethod.AUTO
        val isAuto = inputData.getBoolean(KEY_IS_AUTO, false)
        val forceReprocess = inputData.getBoolean(KEY_FORCE_REPROCESS, false)
        val forceCloudReprocess = inputData.getBoolean(KEY_FORCE_CLOUD_REPROCESS, false)
        val reprocessStage = inputData.getString(KEY_REPROCESS_STAGE)
        android.util.Log.i(
            "HushCastDesktop",
            "Worker start ep=$episodeId attempt=$runAttemptCount method=$method auto=$isAuto force=$forceReprocess forceCloud=$forceCloudReprocess stage=$reprocessStage"
        )

        return try {
            ensureNotificationChannels(applicationContext)

            val notifLock = Any()
            var lastTitle = ""
            var lastNotifPct = 0
            var lastNotifMs = 0L
            var lastNotifStage = ""
            val isAnalysis = method != app.hushpod.automute.engine.DownloadAnalysisMethod.SKIP_ANALYSIS
            val worker = PodcastEpisodeDownloadWork(applicationContext, db)
            val isFinalAttempt = runAttemptCount >= 4
            val outcome = worker.doWork(
                episodeId = episodeId,
                downloadMethod = method,
                isAuto = isAuto,
                startedBy = inputData.getString(KEY_STARTED_BY).orEmpty(),
                forceReprocess = forceReprocess,
                forceCloudReprocess = forceCloudReprocess,
                reprocessStage = reprocessStage,
                isFinalAttempt = isFinalAttempt,
                isRetry = runAttemptCount > 0,
                // S12: only show the foreground notification once a download slot is ours, not
                // while this work waits behind other downloads.
                onSlotAcquired = {
                    runCatching {
                        setForeground(
                            createDownloadForegroundInfo(
                                episodeId = episodeId,
                                title = applicationContext.getString(app.hushpod.R.string.background_downloading),
                                sourceLabel = "Preparing download…",
                                percent = 0,
                                isAnalysis = isAnalysis
                            )
                        )
                    }
                }
            ) { title, sourceLabel, pct ->
                val clampedPct = synchronized(notifLock) {
                    if (title.isNotBlank()) lastTitle = title
                    val nextPct = maxOf(lastNotifPct, pct.coerceIn(0, 100))
                    val now = System.currentTimeMillis()
                    val stageChanged = sourceLabel != lastNotifStage
                    if (!stageChanged && nextPct == lastNotifPct) {
                        return@doWork
                    }
                    // ≤1 post/s for progress, ≤4/s for stage changes (F2: four parallel downloads
                    // at 400 ms each pushed the app past the system's 5 posts/s limit).
                    if (now - lastNotifMs < (if (stageChanged) 250L else 1000L) && nextPct < 97) {
                        return@doWork
                    }
                    lastNotifMs = now
                    lastNotifPct = nextPct
                    lastNotifStage = sourceLabel
                    nextPct
                }
                runCatching {
                    setForegroundAsync(
                        createDownloadForegroundInfo(
                            episodeId = episodeId,
                            title = title,
                            sourceLabel = sourceLabel,
                            percent = clampedPct,
                            isAnalysis = isAnalysis
                        )
                    )
                }
            }

            activeDownloads.remove(episodeId)
            when (outcome) {
                DownloadWorkOutcome.Success -> {
                    android.util.Log.i("HushCastDesktop", "Worker success ep=$episodeId attempt=$runAttemptCount")
                    // A station gets several ready at once, and nobody is waiting for those.
                    val quiet = worker.outOfHours == null &&
                        DownloadStarter.stationId(inputData.getString(KEY_STARTED_BY).orEmpty()) != null
                    if (!quiet) runCatching {
                        val resolvedTitle = lastTitle.ifBlank {
                            db.podcastEpisodes().getSyncNullable(episodeId)?.episode?.title.orEmpty()
                        }
                        postDownloadCompleteNotification(episodeId, resolvedTitle, method, worker.outOfHours)
                    }
                    Result.success()
                }

                DownloadWorkOutcome.RetryableFailure -> {
                    if (!isFinalAttempt) {
                        android.util.Log.w("HushCastDesktop", "Worker retrying ep=$episodeId attempt=$runAttemptCount")
                        Result.retry()
                    } else {
                        android.util.Log.e("HushCastDesktop", "Worker failed (max attempts) ep=$episodeId")
                        db.podcastEpisodeDownloads().setState(episodeId, PodcastEpisodeDownloadState.FAILED.value)
                        Result.failure()
                    }
                }

                DownloadWorkOutcome.PermanentFailure -> {
                    android.util.Log.e("HushCastDesktop", "Worker permanent failure ep=$episodeId")
                    Result.failure()
                }
            }
        } catch (c: CancellationException) {
            val reason = if (android.os.Build.VERSION.SDK_INT >= 31) stopReason else androidx.work.WorkInfo.STOP_REASON_NOT_STOPPED
            android.util.Log.w("HushCastDesktop", "Worker cancelled ep=$episodeId attempt=$runAttemptCount stopReason=$reason")
            val isPausedBySystem = reason == androidx.work.WorkInfo.STOP_REASON_TIMEOUT ||
                reason == androidx.work.WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT ||
                reason == androidx.work.WorkInfo.STOP_REASON_QUOTA ||
                reason == androidx.work.WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY ||
                reason == androidx.work.WorkInfo.STOP_REASON_CONSTRAINT_CHARGING ||
                reason == androidx.work.WorkInfo.STOP_REASON_CONSTRAINT_BATTERY_NOT_LOW ||
                reason == androidx.work.WorkInfo.STOP_REASON_DEVICE_STATE
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching {
                    // If this worker was cancelled because ExistingWorkPolicy.REPLACE enqueued a
                    // newer worker for the same episode, leave the new work's ANALYZING status alone.
                    val replacedByNewerWork = WorkManager.getInstance(applicationContext)
                        .getWorkInfosForUniqueWorkFlow(generateUniqueWorkName(episodeId))
                        .first()
                        .any { it.id != this@PodcastEpisodeDownloadWorker.id && !it.state.isFinished }
                    if (replacedByNewerWork) {
                        android.util.Log.i("HushCastDesktop", "Worker replaced ep=$episodeId; keeping ANALYZING status")
                        return@runCatching
                    }
                    val autoMuteDao = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(applicationContext).dao()
                    val existing = autoMuteDao.getStatus(episodeId)
                    if (existing != null && existing.badge == app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name) {
                        if (isPausedBySystem) {
                            autoMuteDao.upsertStatus(
                                existing.copy(
                                    stageLabel = "Paused (waiting to resume)"
                                )
                            )
                        } else {
                            autoMuteDao.upsertStatus(
                                existing.copy(
                                    badge = app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED.name,
                                    progressPercent = 0,
                                    stageLabel = "Cancelled"
                                )
                            )
                        }
                    }
                }
            }
            throw c
        } catch (e: Exception) {
            e.printStackTrace()
            if (runAttemptCount < 4) {
                Result.retry()
            } else {
                runCatching {
                    db.podcastEpisodeDownloads().setState(episodeId, PodcastEpisodeDownloadState.FAILED.value)
                    val autoMuteDao = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(applicationContext).dao()
                    val st = autoMuteDao.getStatus(episodeId)
                    if (st?.badge == app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name) {
                        autoMuteDao.upsertStatus(
                            st.copy(
                                badge = app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED.name,
                                progressPercent = 0,
                                stageLabel = "Couldn't filter this episode",
                                errorMessage = e.message ?: e.javaClass.simpleName
                            )
                        )
                    }
                }
                Result.failure()
            }
        }
    }

    private fun createDownloadForegroundInfo(
        episodeId: String,
        title: String,
        sourceLabel: String,
        percent: Int,
        isAnalysis: Boolean = true
    ): ForegroundInfo {
        ensureNotificationChannels(applicationContext)
        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val launchPendingIntent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?.let {
                PendingIntent.getActivity(
                    applicationContext,
                    episodeId.hashCode(),
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
        val clamped = percent.coerceIn(0, 100)
        val displayTitle = title.ifBlank { applicationContext.getString(app.hushpod.R.string.background_downloading) }
        activeDownloads[episodeId] = ActiveDownloadState(
            title = displayTitle,
            sourceLabel = sourceLabel,
            percent = clamped,
            isAnalysis = isAnalysis
        )
        val snapshot = activeDownloads.values.toList()
        val activeCount = snapshot.size.coerceAtLeast(1)
        val isConsolidated = activeCount > 1
        val effectivePercent = if (isConsolidated) {
            snapshot.map { it.percent }.average().toInt().coerceIn(0, 100)
        } else clamped
        val anyAnalysis = isAnalysis || snapshot.any { it.isAnalysis }
        val notifTitle = if (isConsolidated) {
            val many = if (anyAnalysis) app.hushpod.R.plurals.filter_notification_many else app.hushpod.R.plurals.background_downloading_many
            applicationContext.resources.getQuantityString(many, activeCount, activeCount)
        } else {
            displayTitle
        }
        val notifText = if (isConsolidated) {
            applicationContext.getString(app.hushpod.R.string.background_more_active, displayTitle, activeCount - 1)
        } else {
            app.hushpod.ui.hushcast.filterStepText(applicationContext, sourceLabel)
        }
        val isQueued = !isConsolidated && (
            sourceLabel.contains("queue", ignoreCase = true) ||
                sourceLabel.contains("waiting", ignoreCase = true)
            )
        val chipText = when {
            effectivePercent > 0 -> "$effectivePercent%"
            isQueued -> applicationContext.getString(app.hushpod.R.string.background_queue_chip)
            else -> "…"
        }
        val builder = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL_ID)
            .setContentTitle(notifTitle)
            .setContentText(notifText)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(chipText)
            .setProgress(100, effectivePercent, effectivePercent == 0)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, applicationContext.getString(app.hushpod.R.string.common_action_cancel), cancelIntent)
        if (effectivePercent > 0) {
            builder.setSubText("$effectivePercent%")
        }
        if (launchPendingIntent != null) {
            builder.setContentIntent(launchPendingIntent)
        }

        if (android.os.Build.VERSION.SDK_INT >= 36) {
            val style = NotificationCompat.ProgressStyle()
                .setProgress(effectivePercent)
                .setProgressIndeterminate(effectivePercent == 0)
            if (anyAnalysis) {
                // 4 pipeline phases summing to 100:
                // 0..20 Audio & Queue | 20..65 Transcribe | 65..88 Align/Speakers/Ads | 88..100 Chapters & Save
                style
                    .setProgressSegments(
                        listOf(
                            NotificationCompat.ProgressStyle.Segment(20).setColor(0xFF5C6BC0.toInt()),
                            NotificationCompat.ProgressStyle.Segment(45).setColor(0xFF26A69A.toInt()),
                            NotificationCompat.ProgressStyle.Segment(23).setColor(0xFFFFA726.toInt()),
                            NotificationCompat.ProgressStyle.Segment(12).setColor(0xFF66BB6A.toInt()),
                        )
                    )
                    .setProgressPoints(
                        listOf(
                            NotificationCompat.ProgressStyle.Point(20).setColor(0xFF5C6BC0.toInt()),
                            NotificationCompat.ProgressStyle.Point(65).setColor(0xFF26A69A.toInt()),
                            NotificationCompat.ProgressStyle.Point(88).setColor(0xFFFFA726.toInt()),
                        )
                    )
            }
            builder.setStyle(style)
        }

        val notification = builder.build()
        val notificationId = CONSOLIDATED_DOWNLOAD_NOTIFICATION_ID
        val serviceType = if (anyAnalysis && android.os.Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        return ForegroundInfo(
            notificationId,
            notification,
            serviceType
        )
    }

    /** Says what happens next, and that it's because of the hours. */
    private fun outOfHoursNotice(step: app.hushpod.billing.OutOfHoursStep): Int = when (step) {
        app.hushpod.billing.OutOfHoursStep.FILTER_ON_PHONE ->
            if (app.hushpod.automute.engine.HushCastPrefs.isAnalyzeOnlyWhileCharging(applicationContext)) {
                app.hushpod.R.string.hours_out_notice_charging
            } else {
                app.hushpod.R.string.hours_out_notice_phone
            }
        app.hushpod.billing.OutOfHoursStep.WAIT_FOR_FILES -> app.hushpod.R.string.hours_out_notice_files
        app.hushpod.billing.OutOfHoursStep.ASK -> app.hushpod.R.string.hours_out_notice_choose
        else -> app.hushpod.R.string.hours_out_notice_saved
    }

    private suspend fun postDownloadCompleteNotification(
        episodeId: String,
        title: String,
        method: app.hushpod.automute.engine.DownloadAnalysisMethod,
        outOfHours: app.hushpod.billing.OutOfHoursStep? = null
    ) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannels(applicationContext)

        val statusText = when {
            outOfHours != null -> applicationContext.getString(outOfHoursNotice(outOfHours))
            method == app.hushpod.automute.engine.DownloadAnalysisMethod.SKIP_ANALYSIS -> applicationContext.getString(app.hushpod.R.string.background_download_complete)
            else -> {
                val stage = runCatching {
                    app.hushpod.automute.storage.AutoMuteDatabase.getInstance(applicationContext)
                        .dao()
                        .getStatus(episodeId)
                        ?.stageLabel
                }.getOrNull()
                if (!stage.isNullOrBlank() && stage.startsWith("Ready", ignoreCase = true)) {
                    applicationContext.getString(app.hushpod.R.string.filter_notification_ready)
                } else {
                    applicationContext.getString(app.hushpod.R.string.background_download_complete)
                }
            }
        }

        val launchIntent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                applicationContext,
                episodeId.hashCode(),
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val builder = NotificationCompat.Builder(applicationContext, DOWNLOAD_COMPLETE_CHANNEL_ID)
            .setContentTitle(title.ifBlank { applicationContext.getString(app.hushpod.R.string.background_episode_ready) })
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (pendingIntent != null) {
            builder.setContentIntent(pendingIntent)
        }

        val notifId = 58000 + (episodeId.hashCode() and 0x3FFF)
        manager.notify(notifId, builder.build())
    }

    companion object {
        internal const val DOWNLOAD_CHANNEL_ID = "episode_downloads_live"
        internal const val DOWNLOAD_COMPLETE_CHANNEL_ID = "episode_downloads_complete"

        @Volatile
        private var channelsCreated = false

        /** S12: the download channels are created once per process, not on every progress update. */
        internal fun ensureNotificationChannels(context: Context) {
            if (channelsCreated) return
            synchronized(this) {
                if (channelsCreated) return
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val downloadChannel = NotificationChannel(
                    DOWNLOAD_CHANNEL_ID,
                    context.getString(app.hushpod.R.string.filter_notification_channel),
                    // Android 16 (API 36) requires IMPORTANCE_DEFAULT+ to promote Live Activity
                    // progress chips; silence sound/vibration so updates stay unobtrusive.
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                }
                manager.createNotificationChannels(
                    listOf(
                        downloadChannel,
                        NotificationChannel(
                            DOWNLOAD_COMPLETE_CHANNEL_ID,
                            context.getString(app.hushpod.R.string.background_channel_complete),
                            NotificationManager.IMPORTANCE_DEFAULT
                        )
                    )
                )
                channelsCreated = true
            }
        }

        fun generateUniqueWorkName(episodeId: String): String {
            return "app.hushpod.background.worker.PodcastEpisodeDownloadWorker:$episodeId"
        }

        suspend fun enqueueDownload(
            context: Context,
            episodeId: String,
            settingsRepository: SettingsRepository = SettingsRepository(context),
            auto: Boolean = false,
            downloadMethod: app.hushpod.automute.engine.DownloadAnalysisMethod? = null,
            forceReprocess: Boolean = false,
            forceCloudReprocess: Boolean = false,
            reprocessStage: String? = null,
            startedBy: String = ""
        ) {
            val downloadMetered = settingsRepository.behavior.downloadMetered.first()
            val downloadInRoaming = settingsRepository.behavior.downloadInRoaming.first()
            val applySettingsForAutoDownloads =
                settingsRepository.behavior.applySettingsForAutoDownloads.first()

            val effectiveMethod = downloadMethod
                ?: if (auto) app.hushpod.automute.engine.HushCastPrefs.getAutoDownloadMethod(context)
                else app.hushpod.automute.engine.DownloadAnalysisMethod.AUTO

            val podcastData = workDataOf(
                KEY_EPISODE_ID to episodeId,
                KEY_DOWNLOAD_METHOD to effectiveMethod.name,
                KEY_IS_AUTO to auto,
                KEY_FORCE_REPROCESS to forceReprocess,
                KEY_FORCE_CLOUD_REPROCESS to forceCloudReprocess,
                KEY_REPROCESS_STAGE to reprocessStage,
                KEY_STARTED_BY to startedBy
            )

            val networkType = when (downloadMetered) {
                false -> NetworkType.UNMETERED
                else -> when (downloadInRoaming) {
                    true -> NetworkType.CONNECTED
                    false -> NetworkType.NOT_ROAMING
                }
            }

            val downloadRequest = OneTimeWorkRequestBuilder<PodcastEpisodeDownloadWorker>()
                .setInputData(podcastData)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(
                            networkType = if (auto && !applySettingsForAutoDownloads)
                                NetworkType.UNMETERED
                            else
                                networkType
                        )
                        .build()
                ).build()

            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(
                    generateUniqueWorkName(episodeId),
                    if (forceReprocess) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                    downloadRequest
                )
        }

        fun stopDownload(
            context: Context,
            episodeId: String
        ) {
            activeDownloads.remove(episodeId)
            app.hushpod.api.download.DownloadTracker.clear(episodeId)
            WorkManager
                .getInstance(context)
                .cancelUniqueWork(generateUniqueWorkName(episodeId))
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                app.hushpod.automute.desktop.DesktopWorkerClient.cancelActiveJobForEpisode(episodeId)
            }
        }

        private data class ActiveDownloadState(
            val title: String,
            val sourceLabel: String,
            val percent: Int,
            val isAnalysis: Boolean
        )

        private const val CONSOLIDATED_DOWNLOAD_NOTIFICATION_ID = 41000
        private val activeDownloads = java.util.concurrent.ConcurrentHashMap<String, ActiveDownloadState>()
    }
}