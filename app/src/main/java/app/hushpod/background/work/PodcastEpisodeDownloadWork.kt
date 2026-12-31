package app.hushpod.background.work

import android.content.Context
import android.util.Log
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.download.DownloadTracker
import app.hushpod.api.download.HttpDownloadClient
import app.hushpod.api.download.HttpDownloadClientResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

sealed interface DownloadWorkOutcome {
    data object Success : DownloadWorkOutcome
    data object RetryableFailure : DownloadWorkOutcome
    data object PermanentFailure : DownloadWorkOutcome
}

class PodcastEpisodeDownloadWork(
    val context: Context,
    val db: AppDatabase,
    val httpDownloadClient: HttpDownloadClient = HttpDownloadClient()
) {
    companion object {
        private val transferSemaphore = Semaphore(2)
        private val desktopOffloadSemaphore = Semaphore(4)
        private const val PROGRESS_THROTTLE_MS = 500L

        /** Health reads outlive nothing: a detached scope, so a slow worker never delays a result. */
        private val healthScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
        )
    }

    private var lastProgressUpdate = 0L

    /** Set when the cloud turned the episode down because there weren't enough hours. */
    var outOfHours: app.hushpod.billing.OutOfHoursStep? = null
        private set

    /** The cloud job that filtered the episode, and what it used. Null when the server doesn't say. */
    private var usedHours: Pair<String, Int>? = null

    suspend fun doWork(
        episodeId: String,
        downloadMethod: app.hushpod.automute.engine.DownloadAnalysisMethod = app.hushpod.automute.engine.DownloadAnalysisMethod.AUTO,
        isAuto: Boolean = false,
        /** One of [app.hushpod.api.db.model.DownloadStarter]. */
        startedBy: String = "",
        forceReprocess: Boolean = false,
        forceCloudReprocess: Boolean = false,
        reprocessStage: String? = null,
        isFinalAttempt: Boolean = true,
        isRetry: Boolean = false,
        /** Runs once this work holds a download slot (the worker goes foreground here, S12). */
        onSlotAcquired: (suspend () -> Unit)? = null,
        onProgressUpdate: ((title: String, sourceLabel: String, percent: Int) -> Unit)? = null
    ): DownloadWorkOutcome {
        val bundle = db.podcastEpisodes().getSyncNullable(episodeId)
            ?: return DownloadWorkOutcome.PermanentFailure
        val episode = bundle.episode
        val podcastModel = runCatching { db.podcasts().getSync(episode.origin) }.getOrNull()
        val podcastLanguage = podcastModel?.languageCode.orEmpty()

        if (bundle.download == null) {
            return DownloadWorkOutcome.PermanentFailure
        }

        val file = episode.craftDownloadFile(context)
        val wasAlreadyDownloaded =
            bundle.download.state == PodcastEpisodeDownloadState.DOWNLOADED.value && file.exists()

        var outcome: DownloadWorkOutcome = DownloadWorkOutcome.PermanentFailure
        var stateHandled = false

        try {
            DownloadTracker.update(episodeId, 0L, -1L, "Queued…")
            db.podcastEpisodeDownloads()
                .setState(episodeId, PodcastEpisodeDownloadState.DOWNLOADING.value)
            return transferSemaphore.withPermit {
                onSlotAcquired?.let { runCatching { it() } }
                val existingStatus = runCatching {
                    app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context)
                        .dao()
                        .getStatus(episodeId)
                }.getOrNull()
                val resumeAnalyzing = !forceReprocess &&
                    existingStatus?.badge == app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name &&
                    existingStatus.progressPercent > 0
                val initialPct = if (resumeAnalyzing) existingStatus!!.progressPercent.coerceIn(0, 99) else 0
                val initialStage = if (resumeAnalyzing && existingStatus!!.stageLabel.isNotBlank()) {
                    existingStatus.stageLabel
                } else {
                    "Starting up…"
                }
                onProgressUpdate?.invoke(episode.title, initialStage, initialPct)
                if (resumeAnalyzing) {
                    DownloadTracker.update(episodeId, initialPct.toLong(), 100L, initialStage)
                } else {
                    DownloadTracker.update(episodeId, 0L, -1L, initialStage)
                }

                db.podcastEpisodeDownloads()
                    .setState(episodeId, PodcastEpisodeDownloadState.DOWNLOADING.value)

                // One meaning for the worker switch: switched on AND an address set.
                val disableAutoProcess = !forceReprocess && reprocessStage == null &&
                    app.hushpod.SettingsRepository(context).hushCast
                        .isPodcastDisableAutoProcess(episode.origin)
                val effectiveDownloadMethod = if (disableAutoProcess) {
                    app.hushpod.automute.engine.DownloadAnalysisMethod.SKIP_ANALYSIS
                } else {
                    downloadMethod
                }
                val workerActive = app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context)
                val workerMode = app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context)
                val workerUrl = app.hushpod.automute.engine.HushCastPrefs.getDesktopWorkerUrl(context)
                var workerToken = app.hushpod.automute.engine.HushCastPrefs.getDesktopWorkerToken(context)
                if (workerActive && workerMode == app.hushpod.automute.engine.WorkerMode.HUSHCAST_CLOUD && workerToken.isBlank()) {
                    workerToken = app.hushpod.automute.desktop.DesktopWorkerClient.cloudTokenRefresher?.invoke().orEmpty()
                }
                // The last cloud hours are for what the user picks. This phone takes the rest, or they wait.
                val keepHours = workerActive && isAuto &&
                    effectiveDownloadMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.AUTO &&
                    app.hushpod.api.db.model.DownloadStarter.isBackground(startedBy) &&
                    app.hushpod.billing.CloudHours.keepsLastHours(context)
                val shouldTryDesktop = !keepHours && when (effectiveDownloadMethod) {
                    app.hushpod.automute.engine.DownloadAnalysisMethod.DESKTOP,
                    app.hushpod.automute.engine.DownloadAnalysisMethod.AUTO -> workerActive
                    app.hushpod.automute.engine.DownloadAnalysisMethod.ON_DEVICE,
                    app.hushpod.automute.engine.DownloadAnalysisMethod.SKIP_ANALYSIS -> false
                }
                // Set when the worker was asked for but is switched off: the phone does it instead.
                var workerOffFallback = false
                // Once there's a file to filter, the user can choose how to go on.
                var tellOutOfHours: () -> Unit = {}

                if (shouldTryDesktop) {
                    app.hushpod.automute.worker.EpisodeAnalysisWorker.cancelEpisode(context, episodeId)
                    var quotaExceeded = false
                    val offloaded = try {
                        tryDownloadFromDesktopWorker(
                            episodeId = episodeId,
                            audioUrl = episode.audioUrl,
                            title = episode.title,
                            podcastTitle = podcastModel?.title,
                            podcastOrigin = episode.origin,
                            destFile = file,
                            workerUrl = workerUrl,
                            token = workerToken,
                            feedTranscriptUrl = episode.transcriptUrl.ifBlank { null },
                            feedTranscriptMime = episode.transcriptType,
                            feedChaptersUrl = episode.chaptersUrl.ifBlank { null },
                            feedChaptersType = episode.chaptersType.ifBlank { null },
                            language = podcastLanguage.ifBlank { null },
                            forceReprocess = forceReprocess && !isRetry,
                            forceCloudReprocess = forceCloudReprocess,
                            reprocessStage = reprocessStage,
                            isRetry = isRetry,
                            resetStatusOnError = effectiveDownloadMethod != app.hushpod.automute.engine.DownloadAnalysisMethod.DESKTOP || isFinalAttempt,
                            onProgressUpdate = onProgressUpdate
                        )
                    } catch (q: app.hushpod.automute.desktop.DesktopWorkerClient.QuotaExceededException) {
                        quotaExceeded = true
                        false
                    }
                    if (offloaded) {
                        if (workerMode == app.hushpod.automute.engine.WorkerMode.HUSHCAST_CLOUD) {
                            runCatching { recordHours(startedBy, episode.origin, podcastModel?.title) }
                        }
                        outcome = DownloadWorkOutcome.Success
                        stateHandled = true
                        return@withPermit outcome
                    }
                    if (quotaExceeded) {
                        val plans = app.hushpod.billing.HushCastBillingGraph.entitlementRepository(context)
                        runCatching { plans.refreshEntitlement() }
                        val plan = plans.entitlementState.value
                        val cloudOnly = effectiveDownloadMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.DESKTOP
                        val dao = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context).dao()
                        val earlier = existingStatus?.takeIf {
                            wasAlreadyDownloaded && it.fileSha256.isNotBlank() && dao.getWordIndex(it.fileSha256) != null
                        }
                        val step = app.hushpod.billing.outOfHoursStep(
                            isAuto = isAuto,
                            cloudOnly = cloudOnly,
                            alreadyFiltered = earlier != null,
                            usePhone = app.hushpod.automute.engine.HushCastPrefs.isPhoneWhenOutOfHours(context),
                            phoneReady = app.hushpod.automute.engine.ModelManager(context).areWordMuteModelsReady(),
                            hasPlan = plan.hasPlan
                        )
                        Log.i("HushCastDesktop", "Not enough cloud hours for $episodeId (auto=$isAuto): $step")
                        outOfHours = step
                        tellOutOfHours = {
                            outOfHours = app.hushpod.billing.OutOfHours.turnedDown(
                                context = context,
                                episodeId = episodeId,
                                secondsLeft = plan.remainingSeconds,
                                step = step,
                                asked = cloudOnly && !isAuto && plan.hasPlan
                            )
                        }
                        if (earlier != null) {
                            // The attempt replaced the row, so put back what was there.
                            dao.upsertStatus(
                                earlier.copy(
                                    badge = app.hushpod.automute.dsp.ReadinessBadge.READY.name,
                                    progressPercent = 100,
                                    stageLabel = "Ready",
                                    errorMessage = null
                                )
                            )
                        }
                        if (step == app.hushpod.billing.OutOfHoursStep.KEEP_RESULTS ||
                            step == app.hushpod.billing.OutOfHoursStep.STOP
                        ) {
                            tellOutOfHours()
                            db.podcastEpisodeDownloads().setState(
                                episodeId,
                                if (wasAlreadyDownloaded) PodcastEpisodeDownloadState.DOWNLOADED.value
                                else PodcastEpisodeDownloadState.FAILED.value
                            )
                            outcome = DownloadWorkOutcome.PermanentFailure
                            stateHandled = true
                            return@withPermit outcome
                        }
                    }
                    if (outOfHours == null && effectiveDownloadMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.DESKTOP) {
                        db.podcastEpisodeDownloads().setState(
                            episodeId,
                            if (wasAlreadyDownloaded) PodcastEpisodeDownloadState.DOWNLOADED.value
                            else PodcastEpisodeDownloadState.FAILED.value
                        )
                        outcome = DownloadWorkOutcome.RetryableFailure
                        stateHandled = true
                        return@withPermit outcome
                    }
                    Log.w("HushCastDesktop", "Desktop worker unavailable or failed (auto=$isAuto); falling back to on-device download")
                } else if (effectiveDownloadMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.DESKTOP) {
                    Log.w(
                        "HushCastDesktop",
                        "Worker requested for $episodeId but it's switched off or has no address; using this phone"
                    )
                    workerOffFallback = true
                }

                /** Writes a short note on the episode's status row, unless it's already Ready. */
                suspend fun noteStatus(note: String, error: String? = null) {
                    runCatching {
                        val dao = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context).dao()
                        val current = dao.getStatus(episodeId)
                        if (current?.badge == app.hushpod.automute.dsp.ReadinessBadge.READY.name) return@runCatching
                        dao.upsertStatus(
                            (current ?: app.hushpod.automute.storage.EpisodeAnalysisStatusEntity(episodeId = episodeId))
                                .copy(
                                    badge = if (current?.badge == app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name) {
                                        app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED.name
                                    } else {
                                        current?.badge ?: app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED.name
                                    },
                                    progressPercent = 0,
                                    stageLabel = note,
                                    errorMessage = if (outOfHours != null) error else current?.errorMessage,
                                    updatedAt = System.currentTimeMillis()
                                )
                        )
                    }
                }

                /** The audio file is on the phone: register it, read its chapters, start analysis. */
                suspend fun finishLocalFile(): DownloadWorkOutcome {
                    val finalSize = withContext(Dispatchers.IO) { file.length() }
                    db.podcastEpisodeDownloads()
                        .registerDownload(episodeId, file.absolutePath, finalSize)
                    runCatching {
                        app.hushpod.api.chapters.EpisodeChapterHelper.extractAndStoreId3FromFile(
                            context = context,
                            db = db,
                            episodeId = episodeId,
                            uri = android.net.Uri.fromFile(file),
                            durationMs = episode.duration * 1000L
                        )
                    }

                    app.hushpod.background.PlaybackService.notifyEpisodeDownloaded(episodeId)

                    val canAnalyzeOnDevice = app.hushpod.automute.engine.ModelManager(context).areWordMuteModelsReady()
                    val saveUnfiltered = outOfHours?.savesUnfiltered == true
                    if (effectiveDownloadMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.SKIP_ANALYSIS ||
                        !canAnalyzeOnDevice || saveUnfiltered
                    ) {
                        app.hushpod.automute.worker.EpisodeAnalysisWorker.cancelEpisode(context, episodeId)
                        if (workerOffFallback) {
                            noteStatus("Your computer isn't connected. Turn it on in Settings to filter this episode")
                        }
                        if (keepHours) {
                            noteStatus("Your last cloud hours are kept. Filtered when you play it")
                            app.hushpod.billing.CloudHours.tellOnce(context, phoneReady = false)
                        }
                        if (saveUnfiltered) {
                            noteStatus(
                                if (outOfHours == app.hushpod.billing.OutOfHoursStep.WAIT_FOR_FILES) {
                                    "Not enough cloud hours. This phone will filter it when its filter files are ready"
                                } else {
                                    "Not enough cloud hours. Not filtered yet"
                                },
                                error = context.getString(app.hushpod.R.string.hours_out_error)
                            )
                            tellOutOfHours()
                        }
                    } else {
                        if (keepHours) app.hushpod.billing.CloudHours.tellOnce(context, phoneReady = true)
                        val sha256 = withContext(Dispatchers.IO) {
                            app.hushpod.automute.hash.StreamingSha256.hashFile(file)
                        }
                        val existingForHash = runCatching {
                            app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context)
                                .dao()
                                .getStatus(episodeId)
                        }.getOrNull()
                        val alreadyAnalyzedAtCurrentVersion = !forceReprocess &&
                            existingForHash != null &&
                            existingForHash.fileSha256 == sha256 &&
                            existingForHash.pipelineVersion >= app.hushpod.automute.pipeline.AutoMuteAnalyzer.CURRENT_PIPELINE_VERSION &&
                            existingForHash.badge == app.hushpod.automute.dsp.ReadinessBadge.READY.name
                        if (!alreadyAnalyzedAtCurrentVersion) {
                            // The publisher's transcript (falling through to the alternates), so the
                            // analyzer can skip a full Whisper pass.
                            val feedTranscript = app.hushpod.api.download.FeedTranscriptFetcher
                                .fetchBestForAnalysis(episode)
                            val chargingOnly = app.hushpod.automute.engine.HushCastPrefs.isAnalyzeOnlyWhileCharging(context)
                            // The notification says why it's this phone's turn.
                            val note = when {
                                outOfHours != null -> context.getString(app.hushpod.R.string.hours_out_note_phone)
                                keepHours -> context.getString(app.hushpod.R.string.hours_kept_note_phone)
                                else -> null
                            }
                            if (isAuto && chargingOnly) {
                                if (workerOffFallback) {
                                    noteStatus("Your computer isn't connected. This phone will filter it while charging")
                                }
                                if (outOfHours != null) {
                                    noteStatus("Not enough cloud hours. This phone will filter it while charging")
                                }
                                app.hushpod.automute.worker.EpisodeAnalysisWorker.enqueueBackgroundCharging(
                                    context = context,
                                    episodeId = episodeId,
                                    audioPath = file.absolutePath,
                                    knownSha256 = sha256,
                                    episodeTitle = episode.title,
                                    feedTranscriptRaw = feedTranscript?.raw,
                                    feedTranscriptMime = feedTranscript?.mime ?: episode.transcriptType,
                                    note = note
                                )
                            } else {
                                if (workerOffFallback) {
                                    noteStatus("Your computer isn't connected. Filtering on this phone")
                                }
                                if (outOfHours != null) {
                                    noteStatus(
                                        if (chargingOnly) "Not enough cloud hours. This phone will filter it while charging"
                                        else "Not enough cloud hours. Filtering on this phone"
                                    )
                                }
                                app.hushpod.automute.worker.EpisodeAnalysisWorker.enqueueAnalyzeNow(
                                    context = context,
                                    episodeId = episodeId,
                                    audioPath = file.absolutePath,
                                    knownSha256 = sha256,
                                    episodeTitle = episode.title,
                                    feedTranscriptRaw = feedTranscript?.raw,
                                    feedTranscriptMime = feedTranscript?.mime ?: episode.transcriptType,
                                    note = note
                                )
                            }
                        }
                    }
                    return DownloadWorkOutcome.Success
                }

                if ((workerOffFallback || outOfHours != null) && wasAlreadyDownloaded && file.length() > 0L) {
                    // Already on the phone: no need to download the audio again.
                    outcome = finishLocalFile()
                    stateHandled = true
                    return@withPermit outcome
                }

                val tmpFile = File(file.parentFile, "${file.name}.part")
                val result = withContext(Dispatchers.IO) {
                    file.parentFile?.mkdirs()
                    httpDownloadClient.download(
                        url = episode.audioUrl,
                        output = tmpFile,
                        onProgress = { progress, total ->
                            if (total <= 0L) return@download

                            val currentTime = System.currentTimeMillis()
                            if (currentTime - lastProgressUpdate < PROGRESS_THROTTLE_MS) return@download

                            lastProgressUpdate = currentTime
                            DownloadTracker.update(episodeId, progress, total, "Downloading audio")

                            val pct = ((progress * 100L) / total).toInt().coerceIn(0, 100)
                            onProgressUpdate?.invoke(episode.title, "Downloading audio…", pct)
                        }
                    )
                }

                when (result) {
                    is HttpDownloadClientResult.Success -> {
                        withContext(Dispatchers.IO) {
                            if (file.exists()) file.delete()
                            if (!tmpFile.renameTo(file)) {
                                tmpFile.copyTo(file, overwrite = true)
                                tmpFile.delete()
                            }
                        }
                        outcome = finishLocalFile()
                        stateHandled = true
                        outcome
                    }

                    is HttpDownloadClientResult.Failure -> {
                        if (!result.isRetryable) {
                            tmpFile.delete()
                            db.podcastEpisodeDownloads().setState(
                                episodeId,
                                if (wasAlreadyDownloaded) PodcastEpisodeDownloadState.DOWNLOADED.value
                                else PodcastEpisodeDownloadState.FAILED.value
                            )
                            outcome = DownloadWorkOutcome.PermanentFailure
                        } else {
                            // Keep .part file for Range resume on retry
                            db.podcastEpisodeDownloads().setState(
                                episodeId,
                                if (wasAlreadyDownloaded) PodcastEpisodeDownloadState.DOWNLOADED.value
                                else PodcastEpisodeDownloadState.FAILED.value
                            )
                            outcome = DownloadWorkOutcome.RetryableFailure
                        }
                        stateHandled = true
                        outcome
                    }
                }
            }
        } catch (c: CancellationException) {
            throw c
        } finally {
            DownloadTracker.clear(episodeId)
            if (!stateHandled && outcome != DownloadWorkOutcome.Success) {
                runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        db.podcastEpisodeDownloads().setState(
                            episodeId,
                            if (wasAlreadyDownloaded) PodcastEpisodeDownloadState.DOWNLOADED.value
                            else PodcastEpisodeDownloadState.NOT_DOWNLOADED.value
                        )
                    }
                }
            }
        }
    }

    /** Remembers what this episode used, for the list of where the hours went. */
    private suspend fun recordHours(startedBy: String, origin: String, showTitle: String?) {
        val (jobId, seconds) = usedHours ?: return
        val plans = app.hushpod.billing.HushCastBillingGraph.entitlementRepository(context)
        runCatching { plans.refreshEntitlement() }
        val key = app.hushpod.billing.CloudHours.keyFor(startedBy, origin)
        val stationId = app.hushpod.api.db.model.DownloadStarter.stationId(startedBy)
        val name = when {
            stationId != null -> db.stations().getStationSync(stationId)?.station?.name
            app.hushpod.billing.CloudHours.originOf(key) != null -> showTitle
            else -> null
        }
        app.hushpod.billing.CloudHours.record(context, plans.entitlementState.value, key, name, jobId, seconds)
    }

    private fun usesCloud(): Boolean =
        app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context) == app.hushpod.automute.engine.WorkerMode.HUSHCAST_CLOUD

    private fun failedLabel(): String =
        if (usesCloud()) "Couldn't filter in the cloud" else "Couldn't filter on your computer"

    /** Only for a scan the server says has failed: then its hours are back. After a lost connection it may still finish. */
    private fun confirmedFailedLabel(): String =
        if (usesCloud()) "${failedLabel()}. No hours were used" else failedLabel()

    private fun friendlyWorkerStage(rawStage: String, stage: String? = null): String {
        when (stage?.uppercase()) {
            "QUEUED" -> return "Queued…"
            "DOWNLOADING" -> return "Downloading audio…"
            "DECODING" -> return "Preparing audio…"
            "TRANSCRIBING" -> return "Finding words…"
            "ALIGNING" -> return "Lining up the transcript…"
            "SPEAKER_ID" -> return "Telling speakers apart…"
            "EMBEDDING" -> return "Reading the transcript…"
            "TAGGING" -> return "Finding ads…"
            "SUMMARIZING" -> return "Writing the summary and chapters…"
            "READY" -> return "Ready"
            "CANCELLED" -> return "Cancelled"
            "FAILED" -> return confirmedFailedLabel()
        }
        val lower = rawStage.lowercase()
        return when {
            "cached" in lower || "matched existing" in lower -> "Ready"
            "queued" in lower -> "Queued…"
            "reprocessing" in lower || "submitting" in lower -> "Starting to filter…"
            "downloading" in lower -> "Downloading audio…"
            "decoding" in lower || "acoustic" in lower || "loading whisper" in lower -> "Preparing audio…"
            "transcrib" in lower -> "Finding words…"
            "speaker" in lower -> "Telling speakers apart…"
            "embedding" in lower || "ad" in lower || "sponsor" in lower || "classif" in lower -> "Finding ads…"
            "summar" in lower || "chapter" in lower -> "Writing the summary and chapters…"
            "transfer" in lower -> "Saving to your phone…"
            "finaliz" in lower -> "Finishing up…"
            "ready" in lower -> "Ready"
            else -> "Filtering…"
        }
    }

    private suspend fun tryDownloadFromDesktopWorker(
        episodeId: String,
        audioUrl: String,
        title: String,
        podcastTitle: String? = null,
        podcastOrigin: String? = null,
        destFile: File,
        workerUrl: String,
        token: String,
        feedTranscriptUrl: String? = null,
        feedTranscriptMime: String = "",
        feedChaptersUrl: String? = null,
        feedChaptersType: String? = null,
        language: String? = null,
        forceReprocess: Boolean = false,
        forceCloudReprocess: Boolean = false,
        reprocessStage: String? = null,
        isRetry: Boolean = false,
        resetStatusOnError: Boolean = true,
        onProgressUpdate: ((title: String, sourceLabel: String, percent: Int) -> Unit)?
    ): Boolean = desktopOffloadSemaphore.withPermit {
        coroutineScope {
            val autoMuteDb = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context)
            var highestWrittenPct = 0
            suspend fun reportDesktopStatus(pct: Int, stage: String) {
                val clamped = maxOf(highestWrittenPct, pct).coerceIn(0, 99)
                highestWrittenPct = clamped
                autoMuteDb.dao().upsertStatus(
                    app.hushpod.automute.storage.EpisodeAnalysisStatusEntity(
                        episodeId = episodeId,
                        badge = app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name,
                        progressPercent = clamped,
                        stageLabel = stage
                    )
                )
            }
            val statusChannel = kotlinx.coroutines.channels.Channel<Pair<Int, String>>(
                kotlinx.coroutines.channels.Channel.CONFLATED
            )
            val statusWriter = launch(Dispatchers.IO) {
                for ((pct, stage) in statusChannel) {
                    runCatching { reportDesktopStatus(pct, stage) }
                }
            }
            var trackedJobId: String? = null
            var completedSuccessfully = false
            var earlyAudioDeferred: kotlinx.coroutines.Deferred<Boolean>? = null
            var earlyAudioSha: String? = null
            var queueTicker: kotlinx.coroutines.Job? = null
            // V15/V20: the worker's health (version, Modal or Mac, queue).  Read from a 10-minute
            // cache, started before the job is submitted; detached so a slow answer never holds up
            // this work's completion.
            val healthRef = java.util.concurrent.atomic.AtomicReference<app.hushpod.automute.desktop.DesktopHealthResponse?>(null)
            val healthDeferred = healthScope.async {
                app.hushpod.automute.desktop.DesktopWorkerClient.cachedHealth(workerUrl, token)
                    .also { healthRef.set(it) }
            }
            try {
                val existing = runCatching { autoMuteDb.dao().getStatus(episodeId) }.getOrNull()
                val resumeAnalyzing = !forceReprocess &&
                    existing?.badge == app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name &&
                    existing.progressPercent > 5
                var highestPct = if (resumeAnalyzing) existing!!.progressPercent.coerceIn(5, 98) else 5
                highestWrittenPct = highestPct
                val startStage = if (resumeAnalyzing && existing!!.stageLabel.isNotBlank()) {
                    existing.stageLabel
                } else {
                    "Starting to filter…"
                }
                onProgressUpdate?.invoke(title, startStage, highestPct)
                DownloadTracker.update(episodeId, highestPct.toLong(), 100L, startStage)
                if (!resumeAnalyzing) {
                    reportDesktopStatus(highestPct, startStage)
                }

                val sendCloudForce = CloudForcePolicy.shouldSendCloudForce(
                    forceCloudReprocess = forceCloudReprocess,
                    reprocessStage = reprocessStage,
                    isRetry = isRetry
                )
                val jobReq = app.hushpod.automute.desktop.DesktopJobRequest(
                    episodeId = episodeId,
                    audioUrl = audioUrl,
                    title = title,
                    feedTranscriptMime = feedTranscriptMime,
                    feedTranscriptUrl = feedTranscriptUrl,
                    feedChaptersUrl = feedChaptersUrl,
                    feedChaptersType = feedChaptersType,
                    language = language,
                    force = sendCloudForce,
                    reprocessStage = reprocessStage,
                    podcastTitle = podcastTitle,
                    podcastOrigin = podcastOrigin
                )
                // A retry (constraint stop, process death) re-attaches to the job it started instead
                // of spawning a second, billed GPU job — including for stage reprocessing.
                val savedJobId = app.hushpod.automute.engine.HushCastPrefs.getWorkerJobId(context, episodeId)
                val reattached = if (
                    CloudForcePolicy.shouldReattachSavedJob(
                        savedJobId = savedJobId,
                        reprocessStage = reprocessStage,
                        isRetry = isRetry,
                        forceCloudReprocess = forceCloudReprocess
                    )
                ) {
                    runCatching {
                        app.hushpod.automute.desktop.DesktopWorkerClient.getJob(workerUrl, token, savedJobId!!)
                    }.getOrNull()?.takeIf { CloudForcePolicy.isReattachableState(it.state) }
                } else {
                    null
                }
                val job = reattached ?: app.hushpod.automute.desktop.DesktopWorkerClient.submitJob(
                    baseUrl = workerUrl,
                    token = token,
                    request = jobReq
                )
                app.hushpod.automute.engine.HushCastPrefs.setWorkerJobId(context, episodeId, job.jobId)
                Log.i(
                    "HushCastDesktop",
                    "submitJob ep=$episodeId job=${job.jobId} state=${job.state} pct=${job.progressPercent} force=$sendCloudForce"
                )
                trackedJobId = job.jobId
                app.hushpod.automute.desktop.DesktopWorkerClient.trackActiveJob(
                    episodeId = episodeId,
                    baseUrl = workerUrl,
                    token = token,
                    jobId = job.jobId
                )

                var lastPollNotifyMs = 0L
                var lastPollNotifyPct = -1
                var lastFriendlyStage = ""
                val publishLock = kotlinx.coroutines.sync.Mutex()
                suspend fun publishStage(pct: Int, stage: String) = publishLock.withLock {
                    val now = System.currentTimeMillis()
                    if ((pct != lastPollNotifyPct || stage != lastFriendlyStage) &&
                        (now - lastPollNotifyMs >= 500L || pct >= 70 || stage != lastFriendlyStage)
                    ) {
                        lastPollNotifyMs = now
                        lastPollNotifyPct = pct
                        lastFriendlyStage = stage
                        onProgressUpdate?.invoke(title, stage, pct)
                        DownloadTracker.update(episodeId, pct.toLong(), 100L, stage)
                        statusChannel.trySend(pct to stage)
                    }
                }

                fun knownHealth(): app.hushpod.automute.desktop.DesktopHealthResponse? = healthRef.get()

                var outdatedNoted = false
                suspend fun noteIfOutdated() {
                    val health = knownHealth() ?: return
                    if (outdatedNoted || !health.isOutdated()) return
                    outdatedNoted = true
                    Log.w(
                        "HushCastDesktop",
                        "Worker is out of date (pipeline=${health.pipelineVersion} api=${health.apiVersion}, " +
                            "phone wants pipeline=${app.hushpod.automute.pipeline.AutoMuteAnalyzer.CURRENT_PIPELINE_VERSION} " +
                            "api>=${app.hushpod.automute.desktop.DesktopWorkerClient.MIN_WORKER_API_VERSION}); processing anyway"
                    )
                    publishStage(highestPct, app.hushpod.automute.desktop.DesktopWorkerStatusText.OUTDATED_NOTE)
                }

                // V20: a job sitting in QUEUED (cold GPU start, busy Mac) gets an explanation.
                var lastJobState = job.state
                var lastJobQueuePosition = job.queuePosition
                var queuedSinceMs: Long? = if (job.state == "QUEUED") System.currentTimeMillis() else null
                fun queuedLabel(): String? {
                    val since = queuedSinceMs ?: return null
                    if (lastJobState != "QUEUED") return null
                    val health = knownHealth()
                    return app.hushpod.automute.desktop.DesktopWorkerStatusText.queuedLabel(
                        queuedForMs = System.currentTimeMillis() - since,
                        isCloud = health?.isCloud ?: workerUrl.contains("modal.run", ignoreCase = true),
                        jobQueuePosition = lastJobQueuePosition,
                        healthQueuePosition = health?.queuePosition
                    )
                }
                runCatching { kotlinx.coroutines.withTimeoutOrNull(3_000L) { healthDeferred.await() } }
                noteIfOutdated()
                queueTicker = launch {
                    while (true) {
                        kotlinx.coroutines.delay(1_000L)
                        noteIfOutdated()
                        queuedLabel()?.let { label ->
                            if (label != lastFriendlyStage) publishStage(highestPct, label)
                        }
                    }
                }

                val earlyAudioPct = java.util.concurrent.atomic.AtomicInteger(0)
                val serverReady = java.util.concurrent.atomic.AtomicBoolean(false)

                fun formatEtaShort(etaSec: Int?): String? {
                    val s = etaSec ?: return null
                    if (s <= 0) return null
                    return if (s < 60) "~${s}s" else "~${s / 60}m ${s % 60}s"
                }

                val ready = app.hushpod.automute.desktop.DesktopWorkerClient.pollJobUntilReady(
                    baseUrl = workerUrl,
                    token = token,
                    jobId = job.jobId,
                    resubmitRequest = jobReq,
                    onResubmitted = { newJobId ->
                        trackedJobId = newJobId
                        app.hushpod.automute.engine.HushCastPrefs.setWorkerJobId(context, episodeId, newJobId)
                    }
                ) { status ->
                    // V5: Start early Range audio pull as soon as fileSha256 is known
                    val shaEarly = status.fileSha256?.takeIf { it.isNotBlank() }
                    if (shaEarly != null && earlyAudioDeferred == null && reprocessStage == null) {
                        earlyAudioSha = shaEarly
                        earlyAudioDeferred = async(Dispatchers.IO) {
                            runCatching {
                                val alreadyOk = destFile.exists() && destFile.length() > 0L &&
                                    app.hushpod.automute.hash.StreamingSha256.hashFile(destFile) == shaEarly
                                if (!alreadyOk) {
                                    app.hushpod.automute.desktop.DesktopWorkerClient.downloadAudioAndVerifySha256(
                                        baseUrl = workerUrl,
                                        token = token,
                                        expectedSha256 = shaEarly,
                                        destFile = destFile
                                    ) { received, total ->
                                        if (total > 0L) {
                                            val dlPct = ((received * 100L) / total).toInt().coerceIn(0, 100)
                                            earlyAudioPct.set(dlPct)
                                            if (serverReady.get()) {
                                                val postReadyPct = maxOf(highestPct, 88 + (dlPct * 7) / 100).coerceIn(88, 95)
                                                highestPct = postReadyPct
                                                launch {
                                                    publishStage(postReadyPct, "Finishing the download ($dlPct%)…")
                                                }
                                            }
                                        }
                                    }
                                }
                                earlyAudioPct.set(100)
                                true
                            }.getOrDefault(false)
                        }
                    }

                    // Blend server ML progress (80 pts) + parallel early audio pull (10 pts) across 5..95%
                    // so the Live Activity never stalls at 70% when early audio pull finishes in parallel.
                    val rawPct = if (reprocessStage != null) {
                        (5 + ((status.progressPercent * 90) / 100)).coerceIn(5, 95)
                    } else {
                        (5 + ((status.progressPercent * 80) / 100) + ((earlyAudioPct.get() * 10) / 100)).coerceIn(5, 95)
                    }
                    val unifiedPct = maxOf(highestPct, rawPct)
                    highestPct = unifiedPct
                    if (status.state == "QUEUED") {
                        if (queuedSinceMs == null || lastJobState != "QUEUED") queuedSinceMs = System.currentTimeMillis()
                    } else {
                        queuedSinceMs = null
                    }
                    lastJobState = status.state
                    lastJobQueuePosition = status.queuePosition
                    val baseStage = queuedLabel()
                        ?: friendlyWorkerStage(status.stageLabel.ifBlank { status.state }, status.stage)
                    val etaText = if (status.state != "QUEUED" && status.state != "READY") {
                        formatEtaShort(status.etaSec)
                    } else {
                        null
                    }
                    val friendlyStage = if (etaText != null) {
                        "${baseStage.trimEnd('…', '.')} • $etaText"
                    } else {
                        baseStage
                    }
                    publishStage(unifiedPct, friendlyStage)
                }
                queueTicker?.cancel()
                serverReady.set(true)
                // Ready right away means the cloud already had it, so nothing was used this time.
                val alreadyThere = reattached == null && job.state == "READY"
                usedHours = (if (alreadyThere) 0 else ready.billedSeconds)?.let { (trackedJobId ?: job.jobId) to it }
                val sha256 = ready.fileSha256 ?: return@coroutineScope false
                Log.i("HushCastDesktop", "Job ${trackedJobId ?: job.jobId} READY ep=$episodeId sha=${sha256.take(12)}")

                val earlyPulledOk = if (earlyAudioSha == sha256 && earlyAudioDeferred != null) {
                    if (!earlyAudioDeferred!!.isCompleted) {
                        val dlPct = earlyAudioPct.get()
                        publishStage(maxOf(highestPct, 88 + (dlPct * 7) / 100), "Finishing the download ($dlPct%)…")
                    }
                    runCatching { earlyAudioDeferred!!.await() }.getOrDefault(false)
                } else {
                    false
                }
                val localAlreadyMatches = earlyPulledOk || withContext(Dispatchers.IO) {
                    destFile.exists() && destFile.length() > 0L &&
                        runCatching { app.hushpod.automute.hash.StreamingSha256.hashFile(destFile) == sha256 }
                            .getOrDefault(false)
                }

                if (!localAlreadyMatches) {
                    highestPct = maxOf(highestPct, 86)
                    publishStage(highestPct, "Saving audio…")
                    var lastStatusUpdateMs = 0L
                    var lastTransferNotifyMs = 0L
                    var lastTransferNotifyPct = highestPct
                    app.hushpod.automute.desktop.DesktopWorkerClient.downloadAudioAndVerifySha256(
                        baseUrl = workerUrl,
                        token = token,
                        expectedSha256 = sha256,
                        destFile = destFile
                    ) { received, total ->
                        if (total > 0L) {
                            val now = System.currentTimeMillis()
                            val rawPct = (86 + ((received * 10L) / total).toInt()).coerceIn(86, 96)
                            val unifiedPct = maxOf(highestPct, rawPct)
                            highestPct = unifiedPct
                            val dlPct = (received * 100L / total).toInt()
                            if (unifiedPct != lastTransferNotifyPct && (now - lastTransferNotifyMs >= 500L || unifiedPct >= 96)) {
                                lastTransferNotifyMs = now
                                lastTransferNotifyPct = unifiedPct
                                val label = "Saving audio ($dlPct%)"
                                DownloadTracker.update(episodeId, unifiedPct.toLong(), 100L, label)
                                onProgressUpdate?.invoke(title, label, unifiedPct)
                            }
                            if (now - lastStatusUpdateMs >= 500L) {
                                lastStatusUpdateMs = now
                                statusChannel.trySend(unifiedPct to "Saving audio ($dlPct%)")
                            }
                        }
                    }
                }

                publishStage(maxOf(highestPct, 97), "Getting the results…")
                val bundle = app.hushpod.automute.desktop.DesktopWorkerClient.fetchBundle(
                    baseUrl = workerUrl,
                    token = token,
                    sha256 = sha256
                )
                publishStage(maxOf(highestPct, 99), "Saving to your library…")
                statusChannel.close()
                statusWriter.join()
                reportDesktopStatus(99, "Saving to your library…")
                app.hushpod.automute.worker.EpisodeAnalysisWorker.cancelEpisode(context, episodeId)
                val mutePrecision = app.hushpod.automute.engine.HushCastPrefs.getMuteTimingPrecision(context)
                app.hushpod.automute.desktop.DesktopWorkerClient.ingestBundleIntoDb(
                    context = context,
                    db = autoMuteDb,
                    episodeId = episodeId,
                    bundle = bundle,
                    prePadMs = mutePrecision.prePadMs,
                    postPadMs = mutePrecision.postPadMs,
                    defaultActionMode = app.hushpod.background.HushCastEngineBridge.defaultActionMode
                )
                if (outdatedNoted || knownHealth()?.isOutdated() == true) {
                    // Keep the note on the finished row ("Ready (…). Worker is out of date…").
                    runCatching {
                        val dao = autoMuteDb.dao()
                        dao.getStatus(episodeId)?.let { st ->
                            val note = app.hushpod.automute.desktop.DesktopWorkerStatusText.OUTDATED_NOTE
                            dao.upsertStatus(st.copy(stageLabel = "${st.stageLabel}. $note", errorMessage = note))
                        }
                    }
                }
                app.hushpod.automute.worker.EpisodeAnalysisWorker.analysisCompletedEvents.tryEmit(episodeId)

                db.podcastEpisodeDownloads().registerDownload(episodeId, destFile.absolutePath, destFile.length())
                runCatching {
                    app.hushpod.api.chapters.EpisodeChapterHelper.extractAndStoreId3FromFile(
                        context = context,
                        db = db,
                        episodeId = episodeId,
                        uri = android.net.Uri.fromFile(destFile)
                    )
                }
                app.hushpod.background.PlaybackService.notifyEpisodeDownloaded(episodeId)
                completedSuccessfully = true
                app.hushpod.automute.engine.HushCastPrefs.setWorkerJobId(context, episodeId, null)
                // V17: the phone's copy matches the worker's SHA-256, so the worker can drop its
                // copy — unless Web Sync is on: linked browsers play HushPod Cloud's own copy for
                // its 7 days, so skips and bleeps fit exactly.
                val keepForWeb = app.hushpod.api.sync.websync.WebSyncKeyStore(context).isOn &&
                    app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context) ==
                    app.hushpod.automute.engine.WorkerMode.HUSHCAST_CLOUD
                if (keepForWeb) {
                    Log.i("HushCastDesktop", "Keeping cloud audio for linked browsers sha=${sha256.take(12)}")
                } else {
                    withContext(kotlinx.coroutines.NonCancellable) {
                        val deleted = runCatching {
                            app.hushpod.automute.desktop.DesktopWorkerClient.deleteWorkerAudio(workerUrl, token, sha256)
                        }.getOrDefault(false)
                        Log.i("HushCastDesktop", "Worker audio delete sha=${sha256.take(12)} ok=$deleted")
                    }
                }
                true
            } catch (c: CancellationException) {
                queueTicker?.cancel()
                statusChannel.close()
                statusWriter.cancel()
                earlyAudioDeferred?.cancel()
                // Do not cancel the remote job on WorkManager constraint stops so retries can re-attach
                throw c
            } catch (t: Throwable) {
                queueTicker?.cancel()
                statusChannel.close()
                statusWriter.cancel()
                earlyAudioDeferred?.cancel()
                val errMsg = t.message ?: t.javaClass.simpleName
                val isQuota = t is app.hushpod.automute.desktop.DesktopWorkerClient.QuotaExceededException
                val isPermanent = (t as? app.hushpod.automute.desktop.DesktopWorkerClient.DesktopWorkerJobException)?.retryable == false
                val gaveUp = t is IllegalStateException && t.message.orEmpty().startsWith("Timed out")
                if (gaveUp) {
                    // The phone stopped waiting, so stop the worker too (it would keep billing GPU time).
                    trackedJobId?.let { jobId ->
                        withContext(kotlinx.coroutines.NonCancellable) {
                            runCatching { app.hushpod.automute.desktop.DesktopWorkerClient.cancelJob(workerUrl, token, jobId) }
                        }
                    }
                }
                if (isPermanent || gaveUp) {
                    app.hushpod.automute.engine.HushCastPrefs.setWorkerJobId(context, episodeId, null)
                }
                Log.w("HushCastDesktop", "Desktop worker offload failed for $episodeId (permanent=$isPermanent): $errMsg", t)
                if (resetStatusOnError || isPermanent) {
                    val jobFailure = t as? app.hushpod.automute.desktop.DesktopWorkerClient.DesktopWorkerJobException
                    val rowLabel = if (isQuota) {
                        context.getString(app.hushpod.R.string.billing_cloud_hours_used_up)
                    } else if (jobFailure != null) {
                        listOfNotNull(
                            confirmedFailedLabel(),
                            // Whoever runs their own computer can act on the reason. Cloud listeners can't.
                            app.hushpod.automute.desktop.DesktopWorkerStatusText.shortReason(jobFailure.reason)
                                .takeUnless { usesCloud() }
                        ).joinToString(". ")
                    } else {
                        failedLabel()
                    }
                    runCatching {
                        autoMuteDb.dao().upsertStatus(
                            app.hushpod.automute.storage.EpisodeAnalysisStatusEntity(
                                episodeId = episodeId,
                                badge = app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED.name,
                                progressPercent = 0,
                                stageLabel = rowLabel,
                                errorMessage = errMsg
                            )
                        )
                    }
                } else {
                    runCatching {
                        val current = autoMuteDb.dao().getStatus(episodeId)
                        autoMuteDb.dao().upsertStatus(
                            app.hushpod.automute.storage.EpisodeAnalysisStatusEntity(
                                episodeId = episodeId,
                                fileSha256 = current?.fileSha256 ?: "",
                                badge = app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name,
                                progressPercent = current?.progressPercent ?: 0,
                                stageLabel = "Trying again…",
                                errorMessage = errMsg
                            )
                        )
                    }
                }
                if (isQuota) {
                    throw t
                }
                false
            } finally {
                queueTicker?.cancel()
                trackedJobId?.let {
                    app.hushpod.automute.desktop.DesktopWorkerClient.clearActiveJob(episodeId, it)
                }
            }
        }
    }
}