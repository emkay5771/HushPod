package app.hushpod.ui.vm

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.MediaMetadataExtra
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.background.COMMAND_CYCLE_SPEED
import app.hushpod.background.COMMAND_SET_SEEK_BACK_INCREMENT
import app.hushpod.background.COMMAND_SET_SEEK_FORWARD_INCREMENT
import app.hushpod.background.COMMAND_SLEEP_TIMER_SET
import app.hushpod.background.EXTRA_SLEEP_TIMER_END_MS
import app.hushpod.background.EXTRA_SLEEP_TIMER_MODE
import app.hushpod.background.EXTRA_SLEEP_TIMER_TRIGGER
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.background.SleepTimerModes
import app.hushpod.manager.DatabaseManager
import app.hushpod.manager.DownloadManager
import app.hushpod.utils.getEpisodeId
import app.hushpod.utils.getImageSeedColor
import app.hushpod.utils.getOrigin
import app.hushpod.utils.isDownload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The sleep timer's countdown (item 6).  "End of chapter" and "End of episode" stop at a playback
 * position, so their time left comes from the position, the target and the speed: it holds still
 * while paused instead of running down a wall-clock estimate to "0 min".
 */
object SleepTimerCountdown {
    /** The position a position-based timer stops at, or null when there is none (or it's unknown). */
    fun targetEndMs(mode: String?, chapterEndMs: Long, durationMs: Long): Long? = when (mode) {
        SleepTimerModes.END_OF_EPISODE -> durationMs.takeIf { it > 1L }
        SleepTimerModes.END_OF_CHAPTER -> chapterEndMs.takeIf { it >= 0L }
        else -> null
    }

    /** Listening time (wall-clock ms) from [positionMs] to [endMs] at [speed], minus ranges that are skipped. */
    fun remainingWallMs(
        positionMs: Long,
        endMs: Long,
        speed: Float,
        skipRanges: List<app.hushpod.automute.dsp.SkipAwareSeekCalculator.SkipRange> = emptyList()
    ): Long {
        val safeSpeed = if (speed.isNaN() || speed <= 0f) 1f else speed
        return app.hushpod.automute.dsp.SkipAwareSeekCalculator.computeWallRemainingMs(
            fromMs = positionMs.coerceAtLeast(0L),
            targetEndMs = endMs,
            speed = safeSpeed,
            skipRanges = skipRanges
        )
    }

    /** Minutes to show for [remainingMs]: rounded up, so "1 min" stays until the timer actually ends. */
    fun displayMinutes(remainingMs: Long): Int =
        if (remainingMs <= 0L) 0 else ((remainingMs + 59_999L) / 60_000L).toInt()

    /** Minutes left on a plain timer that ends at wall-clock [triggerMs]. */
    fun wallClockMinutes(triggerMs: Long, nowMs: Long): Int =
        (((triggerMs - nowMs) / 1000L) / 60f).roundToInt().coerceAtLeast(0)
}

interface SourceTypeState {
    object Unknown : SourceTypeState
    object Streaming : SourceTypeState
    object Downloaded : SourceTypeState
}

class MediaPlayerViewModel(application: Application) : AndroidViewModel(application) {

    val db: AppDatabase by lazy { DatabaseManager.build(application) }

    private var mediaController: MediaController? = null

    var isPlayerVisible by mutableStateOf(false)
    var openPlayerSheetNonce by mutableLongStateOf(0L)

    var isPlaying by mutableStateOf(false)
    var playWhenReady by mutableStateOf(false)
    var isLoading by mutableStateOf(false)
    var playbackState by mutableIntStateOf(1)
    var playerError by mutableStateOf<String?>(null)

    var seekBackIncrement by mutableLongStateOf(10000)
    var seekForwardIncrement by mutableLongStateOf(10000)

    var speed by mutableFloatStateOf(1f)

    var lastProgressUpdate by mutableLongStateOf(0L)
    var currentDuration by mutableLongStateOf(1L)
    var currentPosition by mutableLongStateOf(1L)

    // unix millis when sleep timer should trigger
    var sleepTimerTrigger by mutableStateOf<Long?>(null)
    var sleepTimerPresetKey by mutableStateOf<String?>(null)
    /** [SleepTimerModes] of the running timer (from the service), null when none. */
    var sleepTimerMode by mutableStateOf<String?>(null)
    /** "End of chapter" stop position, -1 when unused. */
    var sleepTimerEndPositionMs by mutableLongStateOf(-1L)

    /** True while a position-based sleep timer (end of chapter/episode) is waiting on a pause. */
    val isSleepTimerHeldByPause: Boolean
        get() = sleepTimerTrigger != null && SleepTimerModes.isPositionBased(sleepTimerMode) && !isPlaying

    var metadataOrigin by mutableStateOf<String?>(null)
    var metadataEpisodeId by mutableStateOf<String?>(null)
    var metadataImageSeedColor by mutableStateOf<Int?>(null)

    var mediaMetadata by mutableStateOf<MediaMetadata?>(null)
    var mediaSourceType by mutableStateOf<SourceTypeState>(SourceTypeState.Unknown)

    val queue = mutableStateListOf<String>()
    val queueIndex = mutableStateListOf<Int>()
    val queueItems = mutableStateListOf<MediaItem>()
    val queueSet: Set<String> get() = queue.toSet()

    private var hasRestoredQueue = false
    private var isRestoringQueue = false
    private var appContext: Context? = application.applicationContext
    private var persistQueueJob: Job? = null

    private fun saveLastPlayingEpisodeId(episodeId: String?) {
        val ctx = appContext ?: return
        app.hushpod.background.PlaybackStatePrefs.saveLastPlayingEpisodeId(ctx, episodeId)
    }

    private fun loadLastPlayingEpisodeId(context: Context): String? {
        return app.hushpod.background.PlaybackStatePrefs.loadLastPlayingEpisodeId(context)
    }

    val canResumeCurrentEpisode: Boolean
        get() {
            val mediaItem = mediaController?.currentMediaItem ?: return false
            return mediaItem.localConfiguration?.uri != null
        }

    fun tuneSource(sourceRaw: String, autoPlay: Boolean = true) {
        mediaController?.sendCustomCommand(
            SessionCommand(
                app.hushpod.scanner.PlaybackOrchestrator.COMMAND_TUNE_SOURCE,
                Bundle().apply {
                    putString(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_SOURCE_RAW, sourceRaw)
                    putBoolean(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY, autoPlay)
                }
            ),
            Bundle.EMPTY
        )
    }

    fun tuneAdjacentChannel(direction: Int, autoPlay: Boolean = playWhenReady) {
        mediaController?.sendCustomCommand(
            SessionCommand(
                app.hushpod.scanner.PlaybackOrchestrator.COMMAND_TUNE_ADJACENT,
                Bundle().apply {
                    putInt(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_DIRECTION, direction)
                    putBoolean(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY, autoPlay)
                }
            ),
            Bundle.EMPTY
        )
    }

    fun dismissCurrentStationEpisode() {
        mediaController?.sendCustomCommand(
            SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_STATION_DISMISS_CURRENT, Bundle.EMPTY),
            Bundle.EMPTY
        )
    }

    /**
     * Skip episode: one behaviour for the Scanner, Now Playing and the lineup sheet. Station: skipped until
     * tomorrow; playlist: on to the next item. Returns what "Skipped… · Undo" needs, or null if nothing was skipped.
     */
    suspend fun skipEpisode(): app.hushpod.scanner.SkipResult? {
        val controller = mediaController ?: return null
        val result = runCatching {
            controller.sendCustomCommand(
                SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_SKIP_EPISODE, Bundle.EMPTY),
                Bundle.EMPTY
            ).await()
        }.getOrNull() ?: return null
        if (result.resultCode != androidx.media3.session.SessionResult.RESULT_SUCCESS) return null
        return app.hushpod.scanner.SkipResult.fromBundle(result.extras)
    }

    /**
     * Mark played & play next: the playing episode is marked played and the next one starts (Up Next or
     * playlist: the next item; station: its next lineup episode). Undo with [undoSkip]. Null if nothing was playing.
     */
    suspend fun markPlayedAndNext(): app.hushpod.scanner.SkipResult? {
        val controller = mediaController ?: return null
        val result = runCatching {
            controller.sendCustomCommand(
                SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_MARK_PLAYED_AND_NEXT, Bundle.EMPTY),
                Bundle.EMPTY
            ).await()
        }.getOrNull() ?: return null
        if (result.resultCode != androidx.media3.session.SessionResult.RESULT_SUCCESS) return null
        return app.hushpod.scanner.SkipResult.fromBundle(result.extras)
    }

    /** Puts a skipped episode back on air at its position, with play/pause as it was before the skip. */
    fun undoSkip(tokenId: String) {
        mediaController?.sendCustomCommand(
            SessionCommand(
                app.hushpod.scanner.PlaybackOrchestrator.COMMAND_UNDO_SKIP,
                Bundle().apply { putString(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_TOKEN_ID, tokenId) }
            ),
            Bundle.EMPTY
        )
    }

    private var switchPlayJob: kotlinx.coroutines.Job? = null

    fun play(
        context: Context,
        bundle: PodcastEpisodeBundle,
        startPositionMs: Long? = null
    ) {
        appContext = context.applicationContext
        val parsedActive = app.hushpod.background.PlaybackStatePrefs.loadParsedActiveSource(context)
        if (parsedActive !is app.hushpod.background.ActivePlaybackSource.UpNext) {
            val controller = mediaController ?: return
            val outgoingId = controller.currentMediaItem?.getEpisodeId()
            val outgoingPos = controller.currentPosition
            val outgoingDur = controller.duration
            val outgoingState = controller.playbackState
            switchPlayJob?.cancel()
            switchPlayJob = viewModelScope.launch {
                app.hushpod.scanner.PlaybackOrchestrator.saveOutgoingPlayerState(
                    context = context,
                    db = db,
                    outgoingSource = parsedActive,
                    currentEpisodeId = outgoingId,
                    currentPositionMs = outgoingPos,
                    durationMs = outgoingDur,
                    playbackState = outgoingState
                )
                if (bundle.episode.new) {
                    withContext(Dispatchers.IO) {
                        db.podcastEpisodes().unnewAndUpdateNewEpisodesCount(
                            origin = bundle.episode.origin,
                            episodeId = bundle.episode.id
                        )
                    }
                }
                val upNextSrc = app.hushpod.background.PlaybackStatePrefs.SOURCE_UP_NEXT
                val upNextItems = withContext(Dispatchers.IO) {
                    // The Up Next episode that was playing when you left Up Next lives only in last_playing;
                    // keep it right after the new lead instead of dropping it from Up Next for good.
                    val inProgressId = app.hushpod.scanner.PlaybackOrchestrator.savedUpNextInProgressId(context, db)
                    val savedIds = (listOfNotNull(inProgressId) + db.playbackQueue().getQueueSync().map { it.episodeId })
                        .distinct()
                        .filter { it != bundle.episode.id }
                    if (savedIds.isEmpty()) emptyList() else {
                        val byId = db.podcastEpisodes().getByIds(savedIds).associateBy { it.episode.id }
                        savedIds.mapNotNull { id ->
                            byId[id]?.let { b -> b.episode.createMediaItem(context, b.playState, activeSource = upNextSrc) }
                        }
                    }
                }
                val ctrl = mediaController ?: return@launch
                app.hushpod.background.PlaybackStatePrefs.saveActiveSource(context, upNextSrc)
                saveLastPlayingEpisodeId(bundle.episode.id)
                val leadItem = bundle.episode.createMediaItem(context, bundle.playState, activeSource = upNextSrc)
                val startPos = (startPositionMs ?: ((bundle.playState?.state ?: 0) * 1000L)).coerceAtLeast(0L)
                ctrl.setMediaItems(listOf(leadItem) + upNextItems, 0, startPos)
                ctrl.prepare()
                ctrl.play()
                syncQueue(persist = true)
                autoDownloadIfEnabled(context, bundle)
            }
            return
        }
        saveLastPlayingEpisodeId(bundle.episode.id)

        if (bundle.episode.new) {
            viewModelScope.launch(Dispatchers.IO) {
                db.podcastEpisodes().unnewAndUpdateNewEpisodesCount(
                    origin = bundle.episode.origin,
                    episodeId = bundle.episode.id
                )
            }
        }

        val mediaItem = bundle.episode.createMediaItem(context, bundle.playState)
        val startPosMs = (startPositionMs ?: ((bundle.playState?.state ?: 0) * 1000L)).coerceAtLeast(0L)

        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            controller.setMediaItem(mediaItem, startPosMs)
            controller.prepare()
            controller.play()
            syncQueue(persist = true)
            autoDownloadIfEnabled(context, bundle)
            return
        }

        val currentIdx = controller.currentMediaItemIndex.takeIf { it in 0 until controller.mediaItemCount } ?: 0
        val currentId = controller.currentMediaItem?.getEpisodeId()

        // If tapping Play on the currently playing episode, just seek/play.  Seek whenever the caller
        // gave a position, including 0 (a chapter at 0:00); otherwise keep the current position.
        if (currentId == bundle.episode.id) {
            if (startPositionMs != null) controller.seekTo(currentIdx, startPositionMs.coerceAtLeast(0L))
            controller.prepare()
            controller.play()
            autoDownloadIfEnabled(context, bundle)
            return
        }

        // Remove if already present later in queue so we don't duplicate
        for (i in controller.mediaItemCount - 1 downTo 0) {
            if (i != currentIdx && controller.getMediaItemAt(i).getEpisodeId() == bundle.episode.id) {
                controller.removeMediaItem(i)
            }
        }

        // Save old episode position before switching; remove old episode if finished (P3)
        val oldDur = controller.duration
        val oldPos = controller.currentPosition
        val oldFinished = controller.playbackState == Player.STATE_ENDED ||
            (oldDur > 1000L && (oldDur - oldPos) < 90_000L)

        saveOutgoingEpisodePosition(currentId, oldPos, oldFinished)
        savedQueuePositionsMs.remove(bundle.episode.id)

        val insertIdx = controller.currentMediaItemIndex.coerceIn(0, controller.mediaItemCount)
        if (oldFinished) {
            controller.replaceMediaItem(insertIdx, mediaItem)
        } else {
            // Insert at currentMediaItemIndex so the previous episode shifts to Up Next #1 (P3)
            controller.addMediaItem(insertIdx, mediaItem)
        }
        controller.seekTo(insertIdx, startPosMs)
        controller.prepare()
        controller.play()
        syncQueue(persist = true)
        autoDownloadIfEnabled(context, bundle)
    }

    private val savedQueuePositionsMs = mutableMapOf<String, Long>()

    private fun saveOutgoingEpisodePosition(episodeId: String?, posMs: Long, finished: Boolean) {
        if (!oldIdNotBlank(episodeId)) return
        val id = episodeId!!
        if (finished) {
            savedQueuePositionsMs.remove(id)
            return
        }
        if (posMs > 0L) {
            savedQueuePositionsMs[id] = posMs
            val sec = (posMs / 1000L).toInt().coerceAtLeast(1)
            viewModelScope.launch(Dispatchers.IO) {
                db.podcastEpisodePlayStates().initStateIgnore(id)
                db.podcastEpisodePlayStates().saveState(id, sec)
            }
        }
    }

    private fun oldIdNotBlank(id: String?): Boolean = !id.isNullOrBlank()

    private fun loadAsFirstAndOpenPlayer(
        context: Context,
        bundle: PodcastEpisodeBundle
    ) {
        val controller = mediaController ?: return
        appContext = context.applicationContext
        saveLastPlayingEpisodeId(bundle.episode.id)

        if (bundle.episode.new) {
            viewModelScope.launch(Dispatchers.IO) {
                db.podcastEpisodes().unnewAndUpdateNewEpisodesCount(
                    origin = bundle.episode.origin,
                    episodeId = bundle.episode.id
                )
            }
        }

        val mediaItem = bundle.episode.createMediaItem(context, bundle.playState)
        val startPosMs = ((bundle.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
        controller.setMediaItem(mediaItem, startPosMs)
        controller.prepare()
        syncQueue(persist = true)
        openPlayerSheetNonce = System.currentTimeMillis().coerceAtLeast(openPlayerSheetNonce + 1L)
        autoDownloadIfEnabled(context, bundle)
    }

    fun enqueue(
        context: Context,
        bundle: PodcastEpisodeBundle
    ) {
        if (!app.hushpod.background.PlaybackStatePrefs.isUpNextActive(context)) {
            viewModelScope.launch(Dispatchers.IO) {
                val existing = db.playbackQueue().getQueueSync().map { it.episodeId }
                if (bundle.episode.id !in existing) {
                    db.playbackQueue().replaceQueue(existing + bundle.episode.id)
                    SettingsRepository(context.applicationContext).scanner.recordUpNextAdded()
                }
            }
            autoDownloadIfEnabled(context, bundle)
            return
        }
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            loadAsFirstAndOpenPlayer(context, bundle)
            return
        }
        if (bundle.episode.id == metadataEpisodeId || queue.contains(bundle.episode.id)) return
        val mediaItem = bundle.episode.createMediaItem(context, bundle.playState)

        controller.addMediaItem(mediaItem)
        syncQueue(persist = true)
        autoDownloadIfEnabled(context, bundle)
    }

    fun playNext(
        context: Context,
        bundle: PodcastEpisodeBundle
    ) {
        if (!app.hushpod.background.PlaybackStatePrefs.isUpNextActive(context)) {
            viewModelScope.launch(Dispatchers.IO) {
                val existing = db.playbackQueue().getQueueSync().map { it.episodeId }.filter { it != bundle.episode.id }
                db.playbackQueue().replaceQueue(listOf(bundle.episode.id) + existing)
                SettingsRepository(context.applicationContext).scanner.recordUpNextAdded()
            }
            autoDownloadIfEnabled(context, bundle)
            return
        }
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            loadAsFirstAndOpenPlayer(context, bundle)
            return
        }
        if (bundle.episode.id == metadataEpisodeId || queue.contains(bundle.episode.id)) return
        val mediaItem = bundle.episode.createMediaItem(context, bundle.playState)
        val insertIndex = (controller.currentMediaItemIndex + 1).coerceIn(0, controller.mediaItemCount)

        controller.addMediaItem(insertIndex, mediaItem)
        syncQueue(persist = true)
        autoDownloadIfEnabled(context, bundle)
    }

    fun playNextInStation(
        context: Context,
        stationId: String,
        bundle: PodcastEpisodeBundle
    ) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                db.stations().playNextDetour(stationId, bundle.episode.id)
            }
            val parsed = app.hushpod.background.PlaybackStatePrefs.loadParsedActiveSource(context)
            if (parsed is app.hushpod.background.ActivePlaybackSource.Station && parsed.stationId == stationId) {
                val ctrl = mediaController
                if (ctrl != null && ctrl.mediaItemCount > 0) {
                    val curIdx = ctrl.currentMediaItemIndex.coerceAtLeast(0)
                    for (i in ctrl.mediaItemCount - 1 downTo (curIdx + 1)) {
                        if (ctrl.getMediaItemAt(i).getEpisodeId() == bundle.episode.id) {
                            ctrl.removeMediaItem(i)
                        }
                    }
                    if (ctrl.currentMediaItem?.getEpisodeId() != bundle.episode.id) {
                        val item = bundle.episode.createMediaItem(context, bundle.playState, activeSource = parsed.raw)
                        ctrl.addMediaItem((curIdx + 1).coerceAtMost(ctrl.mediaItemCount), item)
                        syncQueue(persist = false)
                    }
                } else {
                    tuneSource(parsed.raw, autoPlay = false)
                }
            }
            autoDownloadIfEnabled(context, bundle)
        }
    }

    fun playNextMediaItem(mediaItem: MediaItem) {
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            controller.setMediaItem(mediaItem)
            controller.prepare()
            syncQueue(persist = true)
            openPlayerSheetNonce = System.currentTimeMillis().coerceAtLeast(openPlayerSheetNonce + 1L)
            return
        }
        val insertIndex = (controller.currentMediaItemIndex + 1).coerceIn(0, controller.mediaItemCount)
        controller.addMediaItem(insertIndex, mediaItem)
        syncQueue(persist = true)
    }

    private fun autoDownloadIfEnabled(
        context: Context,
        bundle: PodcastEpisodeBundle
    ) {
        val appCtx = context.applicationContext
        val isDownloaded = bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value

        viewModelScope.launch(Dispatchers.IO) {
            val repo = SettingsRepository(appCtx)
            val protectionActive = repo.hushCast.wordMutingEnabled.first() ||
                repo.hushCast.adPolicyMode.first() != app.hushpod.automute.dsp.AdPolicyMode.OFF
            val queueAutoDl = repo.behavior.autoDownloadQueue.first()
            val hushAutoDl = repo.hushCast.autoDownloadUpNext.first() && protectionActive

            if (!isDownloaded && (queueAutoDl || hushAutoDl)) {
                DownloadManager.downloadEpisode(
                    context = appCtx,
                    db = db,
                    episodeId = bundle.episode.id,
                    auto = true
                )
                return@launch
            }

            if (!protectionActive) return@launch
            val autoMethod = app.hushpod.automute.engine.HushCastPrefs.getAutoDownloadMethod(appCtx)
            if (autoMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.SKIP_ANALYSIS) return@launch

            val autoMuteDao = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(appCtx).dao()
            val existingStatus = autoMuteDao.getStatus(bundle.episode.id)
            val existingBadge = existingStatus?.badge
            if (existingBadge == app.hushpod.automute.dsp.ReadinessBadge.READY.name ||
                existingBadge == app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name ||
                // The user cancelled this one recently (F1): playing it doesn't restart analysis.
                app.hushpod.automute.worker.EpisodeAnalysisWorker.isHeldByUserCancel(existingStatus)
            ) {
                return@launch
            }

            val localPath = if (isDownloaded) {
                bundle.episode.craftDownloadFile(appCtx).takeIf { it.exists() }?.absolutePath
            } else {
                null
            }
            val desktopEnabled = app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(appCtx)
            if (localPath != null) {
                val feedTranscript = app.hushpod.api.download.FeedTranscriptFetcher
                    .fetchBestForAnalysis(bundle.episode)
                app.hushpod.automute.worker.EpisodeAnalysisWorker.enqueueAnalyzeNow(
                    context = appCtx,
                    episodeId = bundle.episode.id,
                    audioPath = localPath,
                    actionMode = repo.hushCast.muteActionMode.first(),
                    episodeTitle = bundle.episode.title,
                    feedTranscriptRaw = feedTranscript?.raw,
                    feedTranscriptMime = feedTranscript?.mime ?: bundle.episode.transcriptType
                )
            } else if (desktopEnabled) {
                DownloadManager.downloadEpisode(
                    context = appCtx,
                    db = db,
                    episodeId = bundle.episode.id,
                    auto = true
                )
            }
        }
    }

    fun playFromQueue(queuePos: Int) {
        val controller = mediaController ?: return
        if (queuePos !in queueIndex.indices) return

        val playerIndex = queueIndex[queuePos]
        if (playerIndex !in 0 until controller.mediaItemCount) return

        val currentIndex = controller.currentMediaItemIndex.takeIf { it in 0 until controller.mediaItemCount } ?: 0
        val currentId = controller.currentMediaItem?.getEpisodeId()
        val oldDur = controller.duration
        val oldPos = controller.currentPosition
        val oldFinished = controller.playbackState == Player.STATE_ENDED ||
            (oldDur > 1000L && (oldDur - oldPos) < 90_000L)

        val targetItem = controller.getMediaItemAt(playerIndex)
        val targetId = targetItem.getEpisodeId()

        if (playerIndex != currentIndex) {
            saveOutgoingEpisodePosition(currentId, oldPos, oldFinished)
        }

        val inMemoryResumeMs = targetId?.let { savedQueuePositionsMs.remove(it) }?.takeIf { it > 0L }
        val metadataResumeMs = targetItem.mediaMetadata.extras
            ?.getLong(app.hushpod.api.db.model.MediaMetadataExtra.RESUME_AT.name, 0L)
            ?.takeIf { it > 0L }
        val immediateResumeMs = inMemoryResumeMs ?: metadataResumeMs

        if (immediateResumeMs != null || targetId == null) {
            if (playerIndex != currentIndex) {
                controller.moveMediaItem(playerIndex, currentIndex)
            }
            if (immediateResumeMs != null) {
                controller.seekTo(currentIndex, immediateResumeMs)
            } else {
                controller.seekToDefaultPosition(currentIndex)
            }
            controller.prepare()
            controller.play()
            syncQueue(persist = true)
            return
        }

        // Fall back to DB play state when neither in-memory nor metadata has a resume position
        viewModelScope.launch {
            val dbResumeMs = kotlinx.coroutines.withContext(Dispatchers.IO) {
                val playState = db.podcastEpisodes().getSyncNullable(targetId)?.playState
                if (playState != null && !playState.played && playState.state > 0) {
                    playState.state * 1000L
                } else {
                    0L
                }
            }
            val ctrl = mediaController ?: return@launch
            val resolvedIdx = (0 until ctrl.mediaItemCount).firstOrNull {
                ctrl.getMediaItemAt(it).getEpisodeId() == targetId
            } ?: return@launch
            val curIdx = ctrl.currentMediaItemIndex.takeIf { it in 0 until ctrl.mediaItemCount } ?: 0
            if (resolvedIdx != curIdx) {
                ctrl.moveMediaItem(resolvedIdx, curIdx)
            }
            if (dbResumeMs > 0L) {
                ctrl.seekTo(curIdx, dbResumeMs)
            } else {
                ctrl.seekToDefaultPosition(curIdx)
            }
            ctrl.prepare()
            ctrl.play()
            syncQueue(persist = true)
        }
    }

    fun clearQueue() {
        val controller = mediaController ?: return
        val start = (controller.currentMediaItemIndex + 1).coerceAtLeast(0)
        if (start < controller.mediaItemCount) {
            controller.removeMediaItems(start, controller.mediaItemCount)
            syncQueue(persist = true)
        }
    }

    fun moveToTopOfQueue(queuePos: Int) {
        if (queuePos <= 0 || queuePos !in queueIndex.indices) return
        moveQueueItem(queuePos, 0)
    }

    fun dequeue(episodeId: String) {
        val ctx = appContext
        if (ctx != null && !app.hushpod.background.PlaybackStatePrefs.isUpNextActive(ctx)) {
            viewModelScope.launch(Dispatchers.IO) {
                db.playbackQueue().remove(episodeId)
            }
            return
        }
        mediaController?.let { mediaController ->
            for (index in 0 until mediaController.mediaItemCount) {
                if (index == mediaController.currentMediaItemIndex) continue

                val mediaItem = mediaController.getMediaItemAt(index)
                val mediaItemEpisodeId =
                    mediaItem.mediaMetadata.extras?.getString(MediaMetadataExtra.EPISODE_ID.name)

                if (episodeId != mediaItemEpisodeId) continue

                mediaController.removeMediaItem(index)
                break
            }
        }

        syncQueue(persist = true)
    }

    fun removeEpisodeFromPlaybackAndQueue(episodeId: String) {
        val controller = mediaController
        if (controller != null) {
            for (index in controller.mediaItemCount - 1 downTo 0) {
                val mediaItem = controller.getMediaItemAt(index)
                val mediaItemEpisodeId =
                    mediaItem.mediaMetadata.extras?.getString(MediaMetadataExtra.EPISODE_ID.name)
                if (episodeId != mediaItemEpisodeId) continue

                val currentIdx = controller.currentMediaItemIndex
                if (index == currentIdx) {
                    if (index + 1 >= controller.mediaItemCount) {
                        // Nothing after it: never seek back into an already-finished episode. A station or
                        // playlist rebuilds (the played episode is no longer in its lineup); Up Next just stops.
                        val wasPlaying = controller.playWhenReady
                        controller.stop()
                        controller.clearMediaItems()
                        val ctx = appContext
                        if (ctx != null) {
                            val active = app.hushpod.background.PlaybackStatePrefs.loadActiveSource(ctx)
                            if (active != app.hushpod.background.PlaybackStatePrefs.SOURCE_UP_NEXT) {
                                viewModelScope.launch {
                                    withContext(Dispatchers.IO) {
                                        app.hushpod.scanner.PlaybackOrchestrator.onEpisodeCompletedGlobally(db, episodeId)
                                    }
                                    tuneSource(active, autoPlay = wasPlaying)
                                }
                            }
                        }
                        break
                    } else {
                        // Removing the current item moves the player on to the next one by itself.
                        controller.removeMediaItem(index)
                    }
                } else {
                    controller.removeMediaItem(index)
                }
            }
            syncQueue(persist = true)
        }
        viewModelScope.launch(Dispatchers.IO) {
            app.hushpod.scanner.PlaybackOrchestrator.onEpisodeCompletedGlobally(db, episodeId)
        }
    }

    fun removeFromQueue(queuePos: Int) {
        val controller = mediaController ?: return
        if (queuePos !in queueIndex.indices) return
        val playerIndex = queueIndex[queuePos]
        if (playerIndex in 0 until controller.mediaItemCount && playerIndex != controller.currentMediaItemIndex) {
            controller.removeMediaItem(playerIndex)
            syncQueue(persist = true)
        }
    }

    fun insertInQueue(queuePos: Int, mediaItem: MediaItem) {
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            controller.setMediaItem(mediaItem)
            controller.prepare()
            syncQueue(persist = true)
            return
        }
        val insertIndex = when {
            queuePos <= 0 -> (controller.currentMediaItemIndex + 1).coerceIn(0, controller.mediaItemCount)
            queuePos < queueIndex.size -> queueIndex[queuePos].coerceIn(0, controller.mediaItemCount)
            else -> controller.mediaItemCount
        }
        controller.addMediaItem(insertIndex, mediaItem)
        syncQueue(persist = true)
    }

    fun moveQueueItem(fromQueuePos: Int, toQueuePos: Int) {
        val controller = mediaController ?: return
        if (fromQueuePos == toQueuePos) return
        if (fromQueuePos !in queueIndex.indices || toQueuePos !in queueIndex.indices) return

        val fromPlayerIndex = queueIndex[fromQueuePos]
        val toPlayerIndex = queueIndex[toQueuePos]
        controller.moveMediaItem(fromPlayerIndex, toPlayerIndex)
        syncQueue(persist = true, debouncePersist = true)
    }

    fun play() {
        playerError = null
        mediaController?.play()
    }

    fun retry() {
        playerError = null
        val controller = mediaController ?: return
        controller.prepare()
        controller.play()
    }

    fun pause() {
        mediaController?.pause()
    }

    fun seek(position: Long) {
        val controller = mediaController ?: return
        // currentDuration is 1 while the duration is unknown (just after an item change), so only
        // clamp to a real duration; clamping to 1 ms used to send chapter taps to 0:00.
        val clamped = if (currentDuration > 1L) {
            position.coerceIn(0L, currentDuration)
        } else {
            position.coerceAtLeast(0L)
        }
        currentPosition = clamped
        lastProgressUpdate = System.currentTimeMillis()
        controller.seekTo(clamped)
    }

    fun seekBack() {
        mediaController?.seekBack()
    }

    fun seekForward() {
        mediaController?.seekForward()
    }

    fun setPlaybackSpeed(speed: Float) {
        mediaController?.setPlaybackSpeed(speed)
    }

    fun cyclePlaybackSpeed() {
        mediaController?.sendCustomCommand(
            SessionCommand(COMMAND_CYCLE_SPEED, Bundle.EMPTY),
            Bundle.EMPTY
        )
    }

    fun setSleepTimer(sleepTimer: Long?, presetKey: String? = null) {
        val next = sleepTimer?.takeIf { it != 0L }
        sleepTimerTrigger = next
        sleepTimerPresetKey = if (next == null) null else presetKey
        sleepTimerMode = if (next == null) null else SleepTimerModes.TIME
        sleepTimerEndPositionMs = -1L
        mediaController?.sendCustomCommand(
            SessionCommand(COMMAND_SLEEP_TIMER_SET, Bundle().apply {
                putLong("trigger", sleepTimer ?: 0L)
            }),
            Bundle.EMPTY
        )
    }

    fun setSleepTimerEndOfEpisode(approxWallMs: Long) {
        val approxTrigger = System.currentTimeMillis() + approxWallMs
        sleepTimerTrigger = approxTrigger
        sleepTimerPresetKey = SleepTimerModes.END_OF_EPISODE
        sleepTimerMode = SleepTimerModes.END_OF_EPISODE
        sleepTimerEndPositionMs = -1L
        mediaController?.sendCustomCommand(
            SessionCommand(COMMAND_SLEEP_TIMER_SET, Bundle().apply {
                putString("mode", "END_OF_EPISODE")
                putLong("approxTrigger", approxTrigger)
            }),
            Bundle.EMPTY
        )
    }

    fun setSleepTimerEndOfChapter(chapterEndMs: Long, approxWallMs: Long) {
        val approxTrigger = System.currentTimeMillis() + approxWallMs
        sleepTimerTrigger = approxTrigger
        sleepTimerPresetKey = SleepTimerModes.END_OF_CHAPTER
        sleepTimerMode = SleepTimerModes.END_OF_CHAPTER
        sleepTimerEndPositionMs = chapterEndMs
        mediaController?.sendCustomCommand(
            SessionCommand(COMMAND_SLEEP_TIMER_SET, Bundle().apply {
                putString("mode", "END_OF_CHAPTER")
                putLong("positionMs", chapterEndMs)
                putLong("approxTrigger", approxTrigger)
            }),
            Bundle.EMPTY
        )
    }

    fun updateSeekBackIncrement(increment: Long) {
        mediaController?.sendCustomCommand(
            SessionCommand(COMMAND_SET_SEEK_BACK_INCREMENT, Bundle().apply {
                putLong("increment", increment)
            }),
            Bundle.EMPTY
        )
    }

    fun updateSeekForwardIncrement(increment: Long) {
        mediaController?.sendCustomCommand(
            SessionCommand(COMMAND_SET_SEEK_FORWARD_INCREMENT, Bundle().apply {
                putLong("increment", increment)
            }),
            Bundle.EMPTY
        )
    }

    @Composable
    fun getProgressState(): MutableState<Float> {
        val progressState = remember { mutableFloatStateOf(0f) }
        val lifecycleOwner = LocalLifecycleOwner.current

        // Keyed on what changes the ticker itself (play state, duration, speed). The last known position is
        // read inside the loop, so player events (a volume fade alone fires ~40) no longer restart every ticker.
        val playing = isPlaying
        val durNow = currentDuration
        val speedNow = speed
        // While paused a seek must still move the bar, so the position is a key only then.
        val pausedPos = if (!playing) currentPosition else -1L
        LaunchedEffect(lifecycleOwner, playing, durNow, speedNow, pausedPos) {
            val dur = durNow.coerceAtLeast(1L).toFloat()
            progressState.value = (currentPosition.toFloat() / dur).coerceIn(0f, 1f)
            if (!playing) return@LaunchedEffect

            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val difference = (System.currentTimeMillis() - lastProgressUpdate).coerceAtLeast(0L)
                    val realCurrentPosition = currentPosition + (difference * speedNow)
                    progressState.value = (realCurrentPosition.toFloat() / dur).coerceIn(0f, 1f)
                    delay(100)
                }
            }
        }

        return progressState
    }

    @Composable
    fun rememberLivePositionMsState(intervalMs: Long = 500L): androidx.compose.runtime.State<Long> {
        val posState = remember { mutableLongStateOf(currentPosition) }
        val lifecycleOwner = LocalLifecycleOwner.current

        // See getProgressState.
        val playing = isPlaying
        val durNow = currentDuration
        val speedNow = speed
        val pausedPos = if (!playing) currentPosition else -1L
        LaunchedEffect(lifecycleOwner, playing, durNow, speedNow, intervalMs, pausedPos) {
            val dur = durNow.coerceAtLeast(1L)
            posState.longValue = currentPosition.coerceIn(0L, dur)
            if (!playing) return@LaunchedEffect

            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val difference = (System.currentTimeMillis() - lastProgressUpdate).coerceAtLeast(0L)
                    val realCurrentPosition = (currentPosition + (difference * speedNow).toLong()).coerceIn(0L, dur)
                    posState.longValue = realCurrentPosition
                    delay(intervalMs)
                }
            }
        }

        return posState
    }

    @Composable
    fun rememberLivePositionMs(intervalMs: Long = 500L): Long {
        return rememberLivePositionMsState(intervalMs).value
    }

    fun livePositionNowMs(): Long {
        val dur = currentDuration.coerceAtLeast(1L)
        if (!isPlaying) return currentPosition.coerceIn(0L, dur)
        val difference = (System.currentTimeMillis() - lastProgressUpdate).coerceAtLeast(0L)
        return (currentPosition + (difference * speed).toLong()).coerceIn(0L, dur)
    }

    /**
     * Returns sleep timer state (in minutes).  A plain timer counts down in wall-clock time; "End of
     * chapter/episode" counts down from the playback position and holds while paused (item 6).
     */
    @Composable
    fun getSleepTimerState(): MutableState<Int?> {
        val sleepTimerState = remember { mutableStateOf<Int?>(null) }
        val lifecycleOwner = LocalLifecycleOwner.current

        LaunchedEffect(
            lifecycleOwner, sleepTimerTrigger, sleepTimerMode, sleepTimerEndPositionMs,
            isPlaying, lastProgressUpdate, currentPosition, currentDuration, speed
        ) {
            val trigger = sleepTimerTrigger
            if (trigger == null) {
                sleepTimerState.value = null
                return@LaunchedEffect
            }
            val mode = sleepTimerMode
            if (SleepTimerModes.isPositionBased(mode)) {
                fun minutesLeft(): Int? {
                    val end = SleepTimerCountdown.targetEndMs(mode, sleepTimerEndPositionMs, currentDuration)
                        ?: return sleepTimerState.value
                    val remaining = SleepTimerCountdown.remainingWallMs(
                        positionMs = livePositionNowMs(),
                        endMs = end,
                        speed = speed,
                        skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                    )
                    return SleepTimerCountdown.displayMinutes(remaining)
                }
                sleepTimerState.value = minutesLeft()
                if (!isPlaying) return@LaunchedEffect
                lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        sleepTimerState.value = minutesLeft()
                        delay(5_000L)
                    }
                }
                return@LaunchedEffect
            }
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    sleepTimerState.value = SleepTimerCountdown.wallClockMinutes(trigger, System.currentTimeMillis())
                    delay(15_000L)
                }
            }
        }

        return sleepTimerState
    }

    private fun applySleepTimerExtras(extras: Bundle) {
        val trigger = extras.getLong(EXTRA_SLEEP_TIMER_TRIGGER, 0L).takeIf { it != 0L }
        sleepTimerTrigger = trigger
        if (trigger == null) {
            sleepTimerMode = null
            sleepTimerEndPositionMs = -1L
            sleepTimerPresetKey = null
            return
        }
        val mode = extras.getString(EXTRA_SLEEP_TIMER_MODE)
        sleepTimerMode = mode
        sleepTimerEndPositionMs = extras.getLong(EXTRA_SLEEP_TIMER_END_MS, -1L)
        // Keeps the check mark on "End of chapter/episode" after the screen is recreated.
        if (SleepTimerModes.isPositionBased(mode)) sleepTimerPresetKey = mode
    }

    fun syncQueue(persist: Boolean = hasRestoredQueue, debouncePersist: Boolean = false) {
        val controller = mediaController ?: return
        // Build the new snapshot first and write each state list only when it changed. Clearing and refilling
        // on every player callback (2-3 per auto-advance) invalidated every reader even when nothing moved.
        val newIds = ArrayList<String>()
        val newIdx = ArrayList<Int>()
        val newItems = ArrayList<MediaItem>()
        repeat(controller.mediaItemCount) { index ->
            if (controller.currentMediaItemIndex >= index) return@repeat

            val mediaItem = controller.getMediaItemAt(index)
            mediaItem.mediaMetadata.extras?.getString(MediaMetadataExtra.EPISODE_ID.name)
                ?.let { episodeId ->
                    newIds.add(episodeId)
                    newIdx.add(index)
                    newItems.add(mediaItem)
                }
        }
        if (queue.toList() != newIds) { queue.clear(); queue.addAll(newIds) }
        if (queueIndex.toList() != newIdx) { queueIndex.clear(); queueIndex.addAll(newIdx) }
        if (queueItems.toList() != newItems) { queueItems.clear(); queueItems.addAll(newItems) }

        val ctx = appContext
        val allUpNextOrUntagged = (0 until controller.mediaItemCount).all { i ->
            val tag = controller.getMediaItemAt(i).mediaMetadata.extras?.getString(MediaMetadataExtra.ACTIVE_SOURCE.name)
            tag == null || tag == app.hushpod.background.PlaybackStatePrefs.SOURCE_UP_NEXT
        }
        if (persist && allUpNextOrUntagged && (ctx == null || app.hushpod.background.PlaybackStatePrefs.isUpNextActive(ctx))) {
            val snapshot = queue.toList()
            persistQueueJob?.cancel()
            persistQueueJob = viewModelScope.launch(Dispatchers.IO) {
                if (debouncePersist) delay(250L)
                db.playbackQueue().replaceQueue(snapshot)
            }
        }
    }

    fun restoreQueueIfNeeded(context: Context) {
        appContext = context.applicationContext
        if (isRestoringQueue) return
        val controller = mediaController ?: return
        if (hasRestoredQueue && controller.mediaItemCount > 0) return
        hasRestoredQueue = true

        val appCtx = context.applicationContext
        val activeSource = app.hushpod.background.PlaybackStatePrefs.loadParsedActiveSource(appCtx)
        if (activeSource !is app.hushpod.background.ActivePlaybackSource.UpNext) {
            if (controller.mediaItemCount > 0) {
                syncQueue(persist = false)
                isPlayerVisible = true
                return
            }
            isRestoringQueue = true
            viewModelScope.launch {
                try {
                    val resolved = app.hushpod.scanner.PlaybackOrchestrator.buildPlaylistForSource(
                        context = appCtx,
                        db = db,
                        settingsRepository = SettingsRepository(appCtx),
                        targetSource = activeSource
                    )
                    if (controller == mediaController && controller.mediaItemCount == 0 && resolved != null && resolved.mediaItems.isNotEmpty()) {
                        app.hushpod.background.PlaybackStatePrefs.saveActiveSource(appCtx, resolved.source.raw)
                        controller.setMediaItems(resolved.mediaItems, resolved.startIndex, resolved.startPositionMs)
                        if (controller.playbackState == Player.STATE_IDLE) {
                            controller.prepare()
                        }
                        isPlayerVisible = true
                        syncQueue(persist = false)
                    }
                } finally {
                    isRestoringQueue = false
                }
            }
            return
        }

        val currentEpisodeId = controller.currentMediaItem
            ?.mediaMetadata?.extras?.getString(MediaMetadataExtra.EPISODE_ID.name)
        if (currentEpisodeId != null) {
            saveLastPlayingEpisodeId(currentEpisodeId)
        }

        if (controller.mediaItemCount > 1) {
            syncQueue(persist = true)
            return
        }

        val lastEpisodeId = currentEpisodeId ?: loadLastPlayingEpisodeId(appCtx)

        isRestoringQueue = true
        viewModelScope.launch {
            try {
                val (lastMediaItemAndResume, queueMediaItems) = withContext(Dispatchers.IO) {
                    val saved = db.playbackQueue().getQueueSync()
                    val allIds = buildList {
                        if (lastEpisodeId != null) add(lastEpisodeId)
                        saved.forEach { if (it.episodeId != lastEpisodeId) add(it.episodeId) }
                    }
                    val bundlesById = if (allIds.isEmpty()) emptyMap() else {
                        db.podcastEpisodes().getByIds(allIds).associateBy { it.episode.id }
                    }
                    val lastPair = lastEpisodeId?.let { id ->
                        bundlesById[id]?.let { b ->
                            val resumeMs = ((b.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
                            b.episode.createMediaItem(appCtx, b.playState) to resumeMs
                        }
                    }
                    val queuedItems = saved.mapNotNull { item ->
                        if (item.episodeId == lastEpisodeId) null
                        else bundlesById[item.episodeId]?.let { b ->
                            b.episode.createMediaItem(appCtx, b.playState)
                        }
                    }
                    lastPair to queuedItems
                }
                if (controller != mediaController || controller.mediaItemCount > 1) return@launch

                if (controller.mediaItemCount == 0 && lastMediaItemAndResume != null) {
                    val (lastItem, resumeMs) = lastMediaItemAndResume
                    controller.setMediaItem(lastItem, resumeMs)
                }

                if (queueMediaItems.isNotEmpty()) {
                    controller.addMediaItems(queueMediaItems)
                }

                if (controller.mediaItemCount > 0) {
                    if (controller.playbackState == Player.STATE_IDLE) {
                        controller.prepare()
                    }
                    isPlayerVisible = true
                }

                syncQueue(persist = false)
            } finally {
                isRestoringQueue = false
            }
        }
    }

    @Composable
    fun rememberMediaItemAt(index: Int): MediaItem? {
        val controller = mediaController ?: return null
        if (index !in 0 until controller.mediaItemCount) return null
        return controller.getMediaItemAt(index)
    }

    val controllerListener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            applySleepTimerExtras(extras)
        }
    }

    val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@MediaPlayerViewModel.isPlaying = isPlaying
            super.onIsPlayingChanged(isPlaying)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            this@MediaPlayerViewModel.currentDuration = player.duration.coerceAtLeast(1L)
            this@MediaPlayerViewModel.currentPosition = player.currentPosition
            this@MediaPlayerViewModel.lastProgressUpdate = System.currentTimeMillis()
            super.onEvents(player, events)
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            this@MediaPlayerViewModel.speed = playbackParameters.speed
            super.onPlaybackParametersChanged(playbackParameters)
        }

        override fun onIsLoadingChanged(isLoading: Boolean) {
            this@MediaPlayerViewModel.isLoading = isLoading
            super.onIsLoadingChanged(isLoading)
        }

        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) {
            this@MediaPlayerViewModel.seekBackIncrement = seekBackIncrementMs
            super.onSeekBackIncrementChanged(seekBackIncrementMs)
        }

        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) {
            this@MediaPlayerViewModel.seekForwardIncrement = seekForwardIncrementMs
            super.onSeekForwardIncrementChanged(seekForwardIncrementMs)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController
            val meta = mediaItem?.mediaMetadata ?: controller?.mediaMetadata
            this@MediaPlayerViewModel.mediaMetadata = meta
            this@MediaPlayerViewModel.metadataOrigin = mediaItem?.getOrigin() ?: meta?.getOrigin()
            this@MediaPlayerViewModel.metadataEpisodeId = mediaItem?.getEpisodeId() ?: meta?.getEpisodeId()
            this@MediaPlayerViewModel.metadataImageSeedColor = mediaItem?.getImageSeedColor() ?: meta?.getImageSeedColor()
            saveLastPlayingEpisodeId(this@MediaPlayerViewModel.metadataEpisodeId)

            this@MediaPlayerViewModel.mediaSourceType = when {
                mediaItem == null && meta == null -> SourceTypeState.Unknown
                (mediaItem?.isDownload() ?: meta?.isDownload()) == true -> SourceTypeState.Downloaded
                else -> SourceTypeState.Streaming
            }
            this@MediaPlayerViewModel.isPlayerVisible = (controller?.mediaItemCount ?: 0) > 0 || playbackState != Player.STATE_IDLE

            syncQueue(persist = false)
            super.onMediaItemTransition(mediaItem, reason)
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            this@MediaPlayerViewModel.isPlayerVisible = (mediaController?.mediaItemCount ?: 0) > 0 || playbackState != Player.STATE_IDLE
            syncQueue(persist = false)
            super.onTimelineChanged(timeline, reason)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            this@MediaPlayerViewModel.mediaMetadata = mediaMetadata
            this@MediaPlayerViewModel.metadataOrigin = mediaMetadata.getOrigin()
            this@MediaPlayerViewModel.metadataEpisodeId = mediaMetadata.getEpisodeId()
            this@MediaPlayerViewModel.metadataImageSeedColor = mediaMetadata.getImageSeedColor()
            saveLastPlayingEpisodeId(this@MediaPlayerViewModel.metadataEpisodeId)

            this@MediaPlayerViewModel.mediaSourceType = if (mediaMetadata.isDownload()) {
                SourceTypeState.Downloaded
            } else {
                SourceTypeState.Streaming
            }

            syncQueue(persist = false)
            super.onMediaMetadataChanged(mediaMetadata)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            this@MediaPlayerViewModel.playbackState = playbackState
            if (playbackState == Player.STATE_READY) {
                this@MediaPlayerViewModel.playerError = null
            }
            this@MediaPlayerViewModel.isPlayerVisible = (mediaController?.mediaItemCount ?: 0) > 0 || playbackState != Player.STATE_IDLE
            super.onPlaybackStateChanged(playbackState)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            this@MediaPlayerViewModel.playWhenReady = playWhenReady
            super.onPlayWhenReadyChanged(playWhenReady, reason)
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            this@MediaPlayerViewModel.playerError = error.localizedMessage ?: error.errorCodeName
            super.onPlayerError(error)
        }
    }

    fun registerMediaController(mediaController: MediaController) {
        this@MediaPlayerViewModel.mediaController = mediaController

        this@MediaPlayerViewModel.isPlaying = mediaController.isPlaying
        this@MediaPlayerViewModel.playWhenReady = mediaController.playWhenReady
        this@MediaPlayerViewModel.playerError = mediaController.playerError?.let {
            it.localizedMessage ?: it.errorCodeName
        }
        this@MediaPlayerViewModel.currentDuration = mediaController.duration.coerceAtLeast(1L)
        this@MediaPlayerViewModel.currentPosition = mediaController.currentPosition
        this@MediaPlayerViewModel.lastProgressUpdate = System.currentTimeMillis()

        this@MediaPlayerViewModel.seekBackIncrement = mediaController.seekBackIncrement
        this@MediaPlayerViewModel.seekForwardIncrement = mediaController.seekForwardIncrement
        this@MediaPlayerViewModel.speed = mediaController.playbackParameters.speed
        this@MediaPlayerViewModel.isLoading = mediaController.isLoading

        this@MediaPlayerViewModel.mediaMetadata = mediaController.mediaMetadata
        val mediaItem = mediaController.currentMediaItem
        if (mediaItem != null) {
            this@MediaPlayerViewModel.metadataOrigin = mediaItem.getOrigin()
            this@MediaPlayerViewModel.metadataEpisodeId = mediaItem.getEpisodeId()
            this@MediaPlayerViewModel.metadataImageSeedColor = mediaItem.getImageSeedColor()
            this@MediaPlayerViewModel.mediaSourceType = if (mediaItem.isDownload()) {
                SourceTypeState.Downloaded
            } else {
                SourceTypeState.Streaming
            }
            saveLastPlayingEpisodeId(this@MediaPlayerViewModel.metadataEpisodeId)
        } else {
            this@MediaPlayerViewModel.metadataOrigin = null
            this@MediaPlayerViewModel.metadataEpisodeId = null
            this@MediaPlayerViewModel.metadataImageSeedColor = null
            this@MediaPlayerViewModel.mediaSourceType = SourceTypeState.Unknown
        }

        applySleepTimerExtras(mediaController.sessionExtras)

        this@MediaPlayerViewModel.playbackState = mediaController.playbackState
        this@MediaPlayerViewModel.isPlayerVisible = mediaController.mediaItemCount > 0 || mediaController.playbackState != Player.STATE_IDLE

        syncQueue(persist = false)

        mediaController.addListener(listener)

        if (mediaController.mediaItemCount == 0) {
            appContext?.let { restoreQueueIfNeeded(it) }
        }
    }

    fun unregisterMediaController() {
        mediaController?.removeListener(listener)
        mediaController = null
    }
}