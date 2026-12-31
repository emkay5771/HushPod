package app.hushpod.automute.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.EpisodeAudio
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.pipeline.AutoMuteAnalyzer
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker for on-device episode analysis.
 * Uses per-episode unique work + a process-wide Semaphore(1) so one episode's failure or
 * cancellation never aborts other queued episodes (E6).
 */
class EpisodeAnalysisWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val episodeId = inputData.getString(KEY_EPISODE_ID) ?: return Result.failure()
        val audioPath = inputData.getString(KEY_AUDIO_PATH) ?: return Result.failure()
        val episodeTitle = inputData.getString(KEY_EPISODE_TITLE).orEmpty()
        val knownSha256 = inputData.getString(KEY_KNOWN_SHA256)
        val quickMode = inputData.getBoolean(KEY_QUICK_MODE, false)
        val feedTranscriptRaw = readFeedTranscriptFromInput(inputData, deleteTempFile = false)
        val feedTranscriptMime = inputData.getString(KEY_FEED_TRANSCRIPT_MIME).orEmpty()
        val actionMode = runCatching {
            MuteActionMode.valueOf(inputData.getString(KEY_ACTION_MODE) ?: MuteActionMode.HARD_SILENCE.name)
        }.getOrDefault(MuteActionMode.HARD_SILENCE)

        val db = AutoMuteDatabase.getInstance(applicationContext)
        val audio = EpisodeAudio.of(applicationContext, audioPath)
        val displayTitle = episodeTitle.ifBlank { "Filtering an episode" }
        val note = inputData.getString(KEY_NOTE)?.takeIf { it.isNotBlank() }
        val notificationId = NOTIFICATION_ID_BASE + (episodeId.hashCode() and 0x0FFF)

        if (inputData.getBoolean(KEY_REALIGN_ONLY, false)) {
            if (!audio.exists()) return Result.success()
            return analysisSemaphore.withPermit { runRealign(db, episodeId, audio, actionMode) }
        }

        if (!audio.exists()) {
            db.dao().upsertStatus(
                EpisodeAnalysisStatusEntity(
                    episodeId = episodeId,
                    fileSha256 = knownSha256 ?: "",
                    badge = ReadinessBadge.NOT_PROCESSED.name,
                    progressPercent = 0,
                    stageLabel = "Audio not downloaded",
                    // A file in the user's own folder can't be downloaded again, so this is an error to them.
                    errorMessage = if (audio.isContent) "The file can't be opened" else null
                )
            )
            deleteStagedTranscriptFile(inputData)
            tellEnded(episodeId)
            return Result.failure()
        }

        inputData.getString(KEY_AFTER)?.let { first ->
            WorkManager.getInstance(applicationContext).getWorkInfosForUniqueWorkFlow(uniqueWorkName(first))
                .first { infos -> infos.all { it.state.isFinished } }
        }

        return analysisSemaphore.withPermit {
            makingWayFor.remove(episodeId)
            queuedBehind = countQueuedBehind()
            runCatching {
                setForeground(createForegroundInfo(notificationId, displayTitle, note ?: "Filtering…", 0))
            }

            val analyzer = AutoMuteAnalyzer(applicationContext, db)
            android.util.Log.i("HushCastPerf", "Worker start: ep=$episodeId quick=$quickMode bytes=${audio.length()}")

            var lastNotifPct = 0
            var lastNotifStage = ""
            var lastNotifMs = 0L
            var lastQueueCountMs = android.os.SystemClock.uptimeMillis()
            try {
                analyzer.analyzeEpisode(
                    episodeId = episodeId,
                    audio = audio,
                    knownSha256 = knownSha256,
                    quickWordMuteOnly = quickMode,
                    feedTranscriptRaw = feedTranscriptRaw,
                    feedTranscriptMime = feedTranscriptMime,
                    defaultActionMode = actionMode,
                    onProgress = { p ->
                        // F2: progress arrived several times a second (7 posts in one second as
                        // analysis started) and the system sheds posts past 5/s. Post only when
                        // something visible changed: progress at most once a second, a new stage
                        // at most 4 times a second.
                        val clampedPct = maxOf(lastNotifPct, p.percent.coerceIn(0, 100))
                        val now = android.os.SystemClock.uptimeMillis()
                        val stageChanged = p.stage != lastNotifStage
                        val changed = stageChanged || clampedPct != lastNotifPct
                        if (changed && now - lastNotifMs >= (if (stageChanged) 250L else 1_000L)) {
                            lastNotifPct = clampedPct
                            lastNotifStage = p.stage
                            lastNotifMs = now
                            if (now - lastQueueCountMs >= 10_000L) {
                                lastQueueCountMs = now
                                queuedBehind = countQueuedBehind()
                            }
                            runCatching {
                                setForegroundAsync(createForegroundInfo(notificationId, displayTitle, note ?: p.stage, clampedPct))
                            }
                        }
                    }
                )
                android.util.Log.i("HushCastPerf", "Worker success: ep=$episodeId")
                analysisCompletedEvents.tryEmit(episodeId)
                deleteStagedTranscriptFile(inputData)
                tellEnded(episodeId)
                Result.success()
            } catch (c: CancellationException) {
                val makingWay = makingWayFor.remove(episodeId)
                val reason = if (Build.VERSION.SDK_INT >= 31) stopReason else WorkInfo.STOP_REASON_NOT_STOPPED
                val reasonLabel = stopReasonName(reason)
                val isPausedBySystem = makingWay || reason == WorkInfo.STOP_REASON_CONSTRAINT_CHARGING ||
                    reason == WorkInfo.STOP_REASON_TIMEOUT ||
                    reason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT ||
                    reason == WorkInfo.STOP_REASON_QUOTA ||
                    reason == WorkInfo.STOP_REASON_DEVICE_STATE
                android.util.Log.w("HushCastPerf", "Worker stopped: ep=$episodeId reason=$reason ($reasonLabel) paused=$isPausedBySystem")
                withContext(NonCancellable) {
                    val existing = runCatching { db.dao().getStatus(episodeId) }.getOrNull()
                    // A stopped re-run of a Ready episode keeps its old, still-valid results.
                    if (existing?.badge == ReadinessBadge.READY.name) return@withContext
                    val preservedWordMute = existing?.badge == ReadinessBadge.WORD_MUTE_READY.name
                    val label = when {
                        isPausedBySystem && preservedWordMute -> "Paused ($reasonLabel) — words ready"
                        isPausedBySystem -> "Paused ($reasonLabel) — resuming"
                        preservedWordMute -> "Cancelled (words ready)"
                        else -> "Cancelled"
                    }
                    db.dao().upsertStatus(
                        EpisodeAnalysisStatusEntity(
                            episodeId = episodeId,
                            fileSha256 = existing?.fileSha256?.ifBlank { knownSha256 ?: "" } ?: (knownSha256 ?: ""),
                            badge = if (preservedWordMute) ReadinessBadge.WORD_MUTE_READY.name else ReadinessBadge.NOT_PROCESSED.name,
                            progressPercent = if (preservedWordMute) 100 else (existing?.progressPercent ?: 0),
                            stageLabel = label,
                            peakRssMb = existing?.peakRssMb ?: 0,
                            errorMessage = null
                        )
                    )
                }
                throw c
            } catch (t: Throwable) {
                android.util.Log.e("HushCastPerf", "Worker failed: ep=$episodeId ${t.javaClass.simpleName}: ${t.message}", t)
                val existing = runCatching { db.dao().getStatus(episodeId) }.getOrNull()
                if (existing?.badge == ReadinessBadge.READY.name) {
                    // A failed re-run never downgrades a Ready episode; its old results stay in use.
                    deleteStagedTranscriptFile(inputData)
                    return@withPermit Result.failure()
                }
                val preservedWordMute = existing?.badge == ReadinessBadge.WORD_MUTE_READY.name
                db.dao().upsertStatus(
                    EpisodeAnalysisStatusEntity(
                        episodeId = episodeId,
                        fileSha256 = existing?.fileSha256?.ifBlank { knownSha256 ?: "" } ?: (knownSha256 ?: ""),
                        badge = if (preservedWordMute) ReadinessBadge.WORD_MUTE_READY.name else ReadinessBadge.NOT_PROCESSED.name,
                        progressPercent = if (preservedWordMute) 100 else 0,
                        stageLabel = if (preservedWordMute) "Couldn't find ads. Words are still muted" else "Couldn't filter this episode",
                        peakRssMb = existing?.peakRssMb ?: 0,
                        errorMessage = t.message ?: t.javaClass.simpleName
                    )
                )
                deleteStagedTranscriptFile(inputData)
                tellEnded(episodeId)
                Result.failure()
            }
        }
    }

    private suspend fun tellEnded(episodeId: String) {
        runCatching { onEpisodeEnded?.invoke(applicationContext, episodeId) }
            .onFailure { android.util.Log.w("HushCastPerf", "After ep=$episodeId: ${it.message}") }
    }

    /** Re-aligns SRT/VTT cues that rules added since analysis match; never touches the badge. */
    private suspend fun runRealign(
        db: AutoMuteDatabase,
        episodeId: String,
        audio: EpisodeAudio,
        actionMode: MuteActionMode
    ): Result = try {
        val overrideSettings = inputData.getString(KEY_FILTER_PROFANITY)?.let { rawLevel ->
            runCatching { app.hushpod.automute.matcher.ProfanityLevel.valueOf(rawLevel) }.getOrNull()?.let { lvl ->
                app.hushpod.automute.matcher.FilterSettings(
                    profanity = lvl,
                    explicit = inputData.getBoolean(KEY_FILTER_EXPLICIT, false),
                    religious = inputData.getBoolean(KEY_FILTER_RELIGIOUS, false)
                )
            }
        }
        val n = AutoMuteAnalyzer(applicationContext, db).realignApproximateMatches(
            episodeId = episodeId,
            audio = audio,
            defaultActionMode = actionMode,
            overrideSettings = overrideSettings
        )
        if (n > 0) analysisCompletedEvents.tryEmit(episodeId)
        android.util.Log.i("HushCastPerf", "Realign: ep=$episodeId cues=$n")
        Result.success()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        // The approximate (widened) windows stay in place; the next play or analysis tries again.
        android.util.Log.w("HushCastPerf", "Realign failed: ep=$episodeId ${t.javaClass.simpleName}: ${t.message}")
        Result.success()
    }

    /** Other analyses waiting behind this one (they each post their own notification when they start). */
    @Volatile
    private var queuedBehind = 0

    private fun countQueuedBehind(): Int = runCatching {
        WorkManager.getInstance(applicationContext)
            .getWorkInfosByTag(ANALYSIS_QUEUE_NAME).get(2, TimeUnit.SECONDS)
            .count { it.id != id && !it.state.isFinished && REALIGN_TAG !in it.tags }
    }.getOrDefault(0)

    private fun createForegroundInfo(
        notificationId: Int,
        episodeTitle: String,
        stage: String,
        progress: Int
    ): ForegroundInfo {
        ensureNotificationChannel(applicationContext)

        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val launchPendingIntent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?.let {
                PendingIntent.getActivity(
                    applicationContext,
                    notificationId,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
        val clamped = progress.coerceIn(0, 100)
        val titleText = episodeTitle.ifBlank { "Filtering an episode" }
        val chipText = if (clamped > 0) "$clamped%" else "HushPod"

        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(titleText)
            .setContentText(stage)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(chipText)
            .setProgress(100, clamped, clamped == 0)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
        // F1: four episodes queue behind one lock, so cancelling the running one let the next one
        // start and post its own notification half a second later, which read as Cancel not
        // working. With others waiting, say so and offer to stop them all.
        val waiting = queuedBehind
        if (waiting > 0) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop all",
                AnalysisStopAllReceiver.pendingIntent(applicationContext)
            )
        }
        val subText = listOfNotNull(
            if (clamped > 0) "$clamped%" else null,
            if (waiting > 0) "$waiting more queued" else null
        ).joinToString(" · ")
        if (subText.isNotEmpty()) {
            builder.setSubText(subText)
        }
        if (launchPendingIntent != null) {
            builder.setContentIntent(launchPendingIntent)
        }

        if (Build.VERSION.SDK_INT >= 36) {
            val style = NotificationCompat.ProgressStyle()
                .setProgress(clamped)
                .setProgressIndeterminate(clamped == 0)
                .setProgressSegments(
                    listOf(
                        NotificationCompat.ProgressStyle.Segment(5).setColor(0xFF5C6BC0.toInt()),
                        NotificationCompat.ProgressStyle.Segment(55).setColor(0xFF26A69A.toInt()),
                        NotificationCompat.ProgressStyle.Segment(30).setColor(0xFFFFA726.toInt()),
                        NotificationCompat.ProgressStyle.Segment(10).setColor(0xFF66BB6A.toInt()),
                    )
                )
                .setProgressPoints(
                    listOf(
                        NotificationCompat.ProgressStyle.Point(5).setColor(0xFF5C6BC0.toInt()),
                        NotificationCompat.ProgressStyle.Point(60).setColor(0xFF26A69A.toInt()),
                        NotificationCompat.ProgressStyle.Point(90).setColor(0xFFFFA726.toInt()),
                    )
                )
            builder.setStyle(style)
        }

        val notification = builder.build()

        return if (Build.VERSION.SDK_INT >= 35) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        }
    }

    companion object {
        private const val LEGACY_CHANNEL_ID = "hushcast_analysis"
        const val CHANNEL_ID = "hushcast_analysis_live"

        @Volatile
        private var channelCreated = false

        private fun ensureNotificationChannel(context: Context) {
            if (channelCreated) return
            synchronized(this) {
                if (channelCreated) return
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                // Delete legacy IMPORTANCE_LOW channel so users don't see duplicates in settings.
                runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Filtering on this phone",
                    // Android 16 (API 36) requires IMPORTANCE_DEFAULT+ to promote Live Activity
                    // notifications to the Lock Screen and Always-On Display.
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                manager.createNotificationChannel(channel)
                channelCreated = true
            }
        }
        const val KEY_EPISODE_ID = "episode_id"
        const val KEY_AUDIO_PATH = "audio_path"
        const val KEY_EPISODE_TITLE = "episode_title"
        const val KEY_KNOWN_SHA256 = "known_sha256"
        const val KEY_QUICK_MODE = "quick_mode"
        const val KEY_ACTION_MODE = "action_mode"
        const val KEY_FEED_TRANSCRIPT_RAW = "feed_transcript_raw"
        const val KEY_FEED_TRANSCRIPT_PATH = "feed_transcript_path"
        const val KEY_FEED_TRANSCRIPT_MIME = "feed_transcript_mime"
        const val KEY_REALIGN_ONLY = "realign_only"
        /** Why the phone is doing this one, in the user's language. Shown instead of the step. */
        const val KEY_NOTE = "note"

        /** The episode that goes first. Android starts everything in the queue at once, in no order. */
        const val KEY_AFTER = "after"
        const val AFTER_TAG_PREFIX = "after:"

        /** Tag prefix carrying [requestSignature] on every analysis request (R2). */
        internal const val SIGNATURE_TAG_PREFIX = "sig:"
        internal const val CONSTRAINTS_NONE = "none"
        internal const val CONSTRAINTS_CHARGING = "charging"
        internal const val CONSTRAINTS_CHARGING_UNMETERED = "charging+unmetered"

        /** Checks and enqueues one request at a time, so two quick taps can't race. */
        private val enqueueExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "HushCast-Enqueue").apply { isDaemon = true }
        }

        /** What makes two analysis requests the same job (R2). */
        internal fun requestSignature(
            audioPath: String,
            quickMode: Boolean,
            actionMode: MuteActionMode,
            constraints: String
        ): String = "$SIGNATURE_TAG_PREFIX$audioPath|quick=$quickMode|mode=${actionMode.name}|$constraints"

        /**
         * R2: keep the pending (or running) request only when it is the same request; otherwise
         * replace it.  [force] always replaces.  With nothing pending, KEEP simply enqueues.
         */
        internal fun analyzeNowPolicy(
            existing: List<Pair<WorkInfo.State, Set<String>>>,
            signature: String,
            force: Boolean
        ): ExistingWorkPolicy {
            if (force) return ExistingWorkPolicy.REPLACE
            val unfinished = existing.filter { !it.first.isFinished }
            if (unfinished.isEmpty()) return ExistingWorkPolicy.KEEP
            return if (unfinished.all { signature in it.second }) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE
        }

        private fun stopReasonName(reason: Int): String = when (reason) {
            WorkInfo.STOP_REASON_NOT_STOPPED -> "active"
            WorkInfo.STOP_REASON_CANCELLED_BY_APP -> "cancelled"
            WorkInfo.STOP_REASON_PREEMPT -> "preempted"
            WorkInfo.STOP_REASON_TIMEOUT -> "timeout"
            WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT -> "fgs_timeout"
            WorkInfo.STOP_REASON_CONSTRAINT_CHARGING -> "needs_charging"
            WorkInfo.STOP_REASON_QUOTA -> "quota"
            WorkInfo.STOP_REASON_DEVICE_STATE -> "device_idle"
            else -> "system_$reason"
        }

        /**
         * Runs inside the worker once an episode is done or has failed, so what comes next is queued even when the app
         * isn't open. Not after a stop.
         */
        @Volatile
        var onEpisodeEnded: (suspend (Context, String) -> Unit)? = null

        /** Stopped by the app for something more urgent, which isn't the user's Cancel. */
        private val makingWayFor = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        const val ANALYSIS_QUEUE_NAME = "hushcast_analysis_queue"
        private const val NOTIFICATION_ID_BASE = 41001
        private val analysisSemaphore = Semaphore(1)

        private fun uniqueWorkName(episodeId: String) = "hushcast_analysis_$episodeId"

        private fun stageTranscriptFile(context: Context, episodeId: String, raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val dir = File(context.cacheDir, "transcripts").apply { mkdirs() }
                val safeName = episodeId.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
                val file = File(dir, "$safeName.txt")
                file.writeText(raw)
                file.absolutePath
            }.getOrNull()
        }

        internal fun deleteStagedTranscriptFile(inputData: androidx.work.Data) {
            val path = inputData.getString(KEY_FEED_TRANSCRIPT_PATH)?.takeIf { it.isNotBlank() } ?: return
            runCatching { File(path).delete() }
        }

        internal fun readFeedTranscriptFromInput(inputData: androidx.work.Data, deleteTempFile: Boolean = true): String? {
            val inlineRaw = inputData.getString(KEY_FEED_TRANSCRIPT_RAW)
            if (!inlineRaw.isNullOrBlank()) return inlineRaw
            val path = inputData.getString(KEY_FEED_TRANSCRIPT_PATH)?.takeIf { it.isNotBlank() } ?: return null
            val file = File(path)
            if (!file.exists()) return null
            return runCatching {
                file.readText()
            }.also {
                if (deleteTempFile) runCatching { file.delete() }
            }.getOrNull()
        }

        fun enqueueBackgroundCharging(
            context: Context,
            episodeId: String,
            audioPath: String,
            knownSha256: String? = null,
            quickMode: Boolean = false,
            actionMode: MuteActionMode = MuteActionMode.HARD_SILENCE,
            episodeTitle: String? = null,
            feedTranscriptRaw: String? = null,
            feedTranscriptMime: String = "",
            note: String? = null
        ) {
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .build()
            val transcriptPath = stageTranscriptFile(context, episodeId, feedTranscriptRaw)

            val request = OneTimeWorkRequestBuilder<EpisodeAnalysisWorker>()
                .addTag(ANALYSIS_QUEUE_NAME)
                .addTag("episode:$episodeId")
                .addTag(requestSignature(audioPath, quickMode, actionMode, CONSTRAINTS_CHARGING))
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                .setInputData(
                    workDataOf(
                        KEY_EPISODE_ID to episodeId,
                        KEY_AUDIO_PATH to audioPath,
                        KEY_EPISODE_TITLE to episodeTitle,
                        KEY_KNOWN_SHA256 to knownSha256,
                        KEY_QUICK_MODE to quickMode,
                        KEY_ACTION_MODE to actionMode.name,
                        KEY_FEED_TRANSCRIPT_PATH to transcriptPath,
                        KEY_FEED_TRANSCRIPT_MIME to feedTranscriptMime,
                        KEY_NOTE to note
                    )
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(episodeId),
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueAnalyzeNow(
            context: Context,
            episodeId: String,
            audioPath: String,
            knownSha256: String? = null,
            quickMode: Boolean = false,
            actionMode: MuteActionMode = MuteActionMode.HARD_SILENCE,
            episodeTitle: String? = null,
            feedTranscriptRaw: String? = null,
            feedTranscriptMime: String = "",
            force: Boolean = false,
            note: String? = null,
            chargingOnly: Boolean = HushCastPrefs.isAnalyzeOnlyWhileCharging(context),
            after: String? = null
        ) {
            val transcriptPath = stageTranscriptFile(context, episodeId, feedTranscriptRaw)
            val builder = OneTimeWorkRequestBuilder<EpisodeAnalysisWorker>()
                .addTag(ANALYSIS_QUEUE_NAME)
                .addTag("episode:$episodeId")
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                .setInputData(
                    workDataOf(
                        KEY_EPISODE_ID to episodeId,
                        KEY_AUDIO_PATH to audioPath,
                        KEY_EPISODE_TITLE to episodeTitle,
                        KEY_KNOWN_SHA256 to knownSha256,
                        KEY_QUICK_MODE to quickMode,
                        KEY_ACTION_MODE to actionMode.name,
                        KEY_FEED_TRANSCRIPT_PATH to transcriptPath,
                        KEY_FEED_TRANSCRIPT_MIME to feedTranscriptMime,
                        KEY_NOTE to note,
                        KEY_AFTER to after
                    )
                )
            if (after != null) builder.addTag("$AFTER_TAG_PREFIX$after")
            if (chargingOnly) {
                builder.setConstraints(
                    Constraints.Builder()
                        .setRequiresCharging(true)
                        .build()
                )
            } else {
                builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            val signature = requestSignature(
                audioPath, quickMode, actionMode, if (chargingOnly) CONSTRAINTS_CHARGING else CONSTRAINTS_NONE
            )
            builder.addTag(signature)
            val request = builder.build()
            val wm = WorkManager.getInstance(context)
            val name = uniqueWorkName(episodeId)
            // R2: KEEP only an identical pending request (a second tap must not cancel a running
            // analysis); a different one, such as auto-download's charging-only job, is replaced.
            enqueueExecutor.execute {
                val existing = runCatching { wm.getWorkInfosForUniqueWork(name).get() }.getOrDefault(emptyList())
                val policy = analyzeNowPolicy(existing.map { it.state to it.tags }, signature, force)
                runCatching { wm.enqueueUniqueWork(name, policy, request).result.get() }
                    .onFailure { android.util.Log.w("HushCastPerf", "Enqueue failed: ep=$episodeId ${it.message}") }
            }
        }

        /**
         * Call when an episode starts playing (and after rules change while it plays).  If a rule
         * now matches SRT/VTT words whose times are only estimates, a short job runs Whisper
         * within +-2 s of those cues and fixes their times.  Does nothing otherwise; the check
         * runs off the calling thread.
         */
        private const val KEY_FILTER_PROFANITY = "filter_profanity"
        private const val KEY_FILTER_EXPLICIT = "filter_explicit"
        private const val KEY_FILTER_RELIGIOUS = "filter_religious"

        fun enqueueRealignIfNeeded(
            context: Context,
            episodeId: String,
            audioPath: String,
            actionMode: MuteActionMode = MuteActionMode.HARD_SILENCE,
            overrideSettings: app.hushpod.automute.matcher.FilterSettings? = null
        ) {
            val app = context.applicationContext
            enqueueExecutor.execute {
                if (!File(audioPath).exists()) return@execute
                val needed = runCatching {
                    runBlocking { AutoMuteAnalyzer(app).needsRealign(episodeId, actionMode, overrideSettings) }
                }.getOrDefault(false)
                if (!needed) return@execute
                val request = OneTimeWorkRequestBuilder<EpisodeAnalysisWorker>()
                    .addTag(ANALYSIS_QUEUE_NAME)
                    .addTag(REALIGN_TAG)
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setInputData(
                        workDataOf(
                            KEY_EPISODE_ID to episodeId,
                            KEY_AUDIO_PATH to audioPath,
                            KEY_ACTION_MODE to actionMode.name,
                            KEY_REALIGN_ONLY to true,
                            KEY_FILTER_PROFANITY to overrideSettings?.profanity?.name,
                            KEY_FILTER_EXPLICIT to (overrideSettings?.explicit ?: false),
                            KEY_FILTER_RELIGIOUS to (overrideSettings?.religious ?: false)
                        )
                    )
                    .build()
                WorkManager.getInstance(app).enqueueUniqueWork(
                    "hushcast_realign_$episodeId",
                    ExistingWorkPolicy.KEEP,
                    request
                )
            }
        }

        const val REALIGN_TAG = "hushcast_realign"

        /** Stops [episodeId] so another can go first. What it has done is kept, and it can be queued again any time. */
        fun makeWay(context: Context, episodeId: String) {
            val app = context.applicationContext
            enqueueExecutor.execute {
                val wm = WorkManager.getInstance(app)
                makingWayFor += episodeId
                val running = runCatching { wm.getWorkInfosForUniqueWork(uniqueWorkName(episodeId)).get() }
                    .getOrDefault(emptyList()).any { it.state == WorkInfo.State.RUNNING }
                // Never started, so there's nothing for the worker to clear.
                if (!running) makingWayFor -= episodeId
                runCatching { wm.cancelUniqueWork(uniqueWorkName(episodeId)).result.get() }
            }
        }

        /** Waits until everything asked for so far is in WorkManager's queue, or out of it. Not on the main thread. */
        fun awaitQueue() {
            runCatching { enqueueExecutor.submit {}.get(10, TimeUnit.SECONDS) }
        }

        fun cancelEpisode(context: Context, episodeId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(episodeId))
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(ANALYSIS_QUEUE_NAME)
        }

        /**
         * How long automatic analysis (on play, on tune, the charging prewarm) leaves an episode
         * alone after the user cancels it (F1). Before this, the next play or tune re-queued a
         * cancelled episode within seconds. The explicit Analyze buttons are not held.
         */
        const val USER_CANCEL_HOLD_MS = 12L * 60L * 60L * 1000L

        fun isHeldByUserCancel(
            status: EpisodeAnalysisStatusEntity?,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean = status != null &&
            status.stageLabel.startsWith("Cancelled") &&
            nowMs - status.updatedAt in 0 until USER_CANCEL_HOLD_MS

        fun isRerunEligible(
            isCharging: Boolean,
            isUnmeteredWifi: Boolean,
            isWorkerConfigured: Boolean
        ): Boolean = (isCharging && isUnmeteredWifi) || isWorkerConfigured

        fun findStaleEpisodesForRerun(
            statuses: List<EpisodeAnalysisStatusEntity>,
            currentPipelineVersion: Int = AutoMuteAnalyzer.CURRENT_PIPELINE_VERSION
        ): List<EpisodeAnalysisStatusEntity> = statuses.filter {
            it.badge == ReadinessBadge.READY.name &&
                it.pipelineVersion < currentPipelineVersion &&
                it.fileSha256.isNotBlank()
        }

        fun enqueueBackgroundRerun(
            context: Context,
            episodeId: String,
            audioPath: String,
            knownSha256: String,
            actionMode: MuteActionMode = MuteActionMode.HARD_SILENCE,
            episodeTitle: String? = null,
            feedTranscriptRaw: String? = null,
            feedTranscriptMime: String = ""
        ) {
            // On-device re-runs only ever happen while charging on unmetered Wi-Fi.  When a worker is
            // active, the caller re-processes through the worker instead of calling this.
            val constraintsBuilder = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiredNetworkType(NetworkType.UNMETERED)
            val transcriptPath = stageTranscriptFile(context, episodeId, feedTranscriptRaw)
            val request = OneTimeWorkRequestBuilder<EpisodeAnalysisWorker>()
                .addTag(ANALYSIS_QUEUE_NAME)
                .addTag("episode:$episodeId")
                .addTag(requestSignature(audioPath, false, actionMode, CONSTRAINTS_CHARGING_UNMETERED))
                .setConstraints(constraintsBuilder.build())
                .setInputData(
                    workDataOf(
                        KEY_EPISODE_ID to episodeId,
                        KEY_AUDIO_PATH to audioPath,
                        KEY_EPISODE_TITLE to episodeTitle,
                        KEY_KNOWN_SHA256 to knownSha256,
                        KEY_QUICK_MODE to false,
                        KEY_ACTION_MODE to actionMode.name,
                        KEY_FEED_TRANSCRIPT_PATH to transcriptPath,
                        KEY_FEED_TRANSCRIPT_MIME to feedTranscriptMime
                    )
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(episodeId),
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        val analysisCompletedEvents = MutableSharedFlow<String>(
            extraBufferCapacity = 16
        )
    }
}
