package app.hushpod.background

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.room.withTransaction
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.HushCastAudioProcessorChain
import app.hushpod.automute.dsp.MuteTimingAudioSink
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.loadResolvedMuteWindows
import app.hushpod.automute.storage.loadResolvedMuteWindowsByEpisode
import app.hushpod.automute.storage.toDomain
import app.hushpod.HeadsetNextAction
import app.hushpod.HeadsetPrevAction
import app.hushpod.R
import app.hushpod.SettingsRepository
import app.hushpod.api.db.model.MediaMetadataExtra
import app.hushpod.background.car.CarActions
import app.hushpod.background.car.CarCommands
import app.hushpod.background.car.CarConnectionWatcher
import app.hushpod.background.car.CarDebugReceiver
import app.hushpod.background.car.CarLibrary
import app.hushpod.background.car.CarMediaItems
import app.hushpod.background.car.CarSpeedIcon
import app.hushpod.background.car.HushCastSessionPlayer
import app.hushpod.background.notification.NewPodcastEpisodeNotification
import app.hushpod.background.worker.sync.PartialSynchronizationWorker
import app.hushpod.manager.DatabaseManager
import app.hushpod.ui.DeepLink
import app.hushpod.ui.asPendingIntent
import app.hushpod.utils.getAudioUrl
import app.hushpod.utils.getEpisodeId
import app.hushpod.utils.getOrigin
import app.hushpod.utils.getResumeAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val COMMAND_SLEEP_TIMER_SET = "app.hushpod.COMMAND_SLEEP_TIMER_SET"
const val COMMAND_SLEEP_TIMER_GET = "app.hushpod.COMMAND_SLEEP_TIMER_GET"
const val COMMAND_CYCLE_SPEED = "app.hushpod.COMMAND_CYCLE_SPEED"

const val COMMAND_SET_SEEK_BACK_INCREMENT =
    "app.hushpod.COMMAND_SET_SEEK_BACK_INCREMENT"
const val COMMAND_SET_SEEK_FORWARD_INCREMENT =
    "app.hushpod.COMMAND_SET_SEEK_FORWARD_INCREMENT"

const val EXTRA_SLEEP_TIMER_TRIGGER = "sleep_timer_trigger"
/** Which kind of sleep timer runs: [SleepTimerModes.TIME], [SleepTimerModes.END_OF_EPISODE] or [SleepTimerModes.END_OF_CHAPTER]. */
const val EXTRA_SLEEP_TIMER_MODE = "sleep_timer_mode"
/** For "End of chapter": the playback position (ms) the timer stops at; follows seeks. */
const val EXTRA_SLEEP_TIMER_END_MS = "sleep_timer_end_ms"

/** Sleep timer kinds shared by the service and the UI (also the strings the session command sends). */
object SleepTimerModes {
    const val TIME = "TIME"
    const val END_OF_EPISODE = "END_OF_EPISODE"
    const val END_OF_CHAPTER = "END_OF_CHAPTER"

    fun isPositionBased(mode: String?): Boolean = mode == END_OF_EPISODE || mode == END_OF_CHAPTER
}

/**
 * Which playback speed applies (I7): the podcast's own speed when it has one, else the global
 * speed.  A podcast speed of 0 (or less) means "no override", which is how the settings store it.
 */
object PlaybackSpeedResolver {
    enum class Scope { GLOBAL, PODCAST }

    fun hasOverride(podcastSpeed: Float?): Boolean =
        podcastSpeed != null && !podcastSpeed.isNaN() && podcastSpeed > 0f

    fun resolve(podcastSpeed: Float?, globalSpeed: Float?): Float = when {
        hasOverride(podcastSpeed) -> podcastSpeed!!
        globalSpeed != null && !globalSpeed.isNaN() && globalSpeed > 0f -> globalSpeed
        else -> 1f
    }

    /** Where a speed the user picks should be saved when they haven't chosen a scope explicitly. */
    fun scopeFor(origin: String?, podcastSpeed: Float?): Scope =
        if (!origin.isNullOrBlank() && hasOverride(podcastSpeed)) Scope.PODCAST else Scope.GLOBAL
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    val db by lazy {
        DatabaseManager.build(this)
    }

    private val autoMuteDb by lazy {
        AutoMuteDatabase.getInstance(this)
    }

    private val settingsRepository by lazy { SettingsRepository(this) }

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main)

    private lateinit var exoPlayer: ExoPlayer
    private var mediaSession: MediaLibrarySession? = null
    private var sessionCallback: MediaLibrarySessionCallback? = null

    // Android Auto
    @Volatile
    private var currentPlayerEpisodeId: String? = null
    val carItems by lazy { CarMediaItems(this) }
    val carLibrary by lazy {
        CarLibrary(db, carItems, this) { currentPlayerEpisodeId }
    }
    /** Car-mode buttons, subtitle and errors; set once the session exists. */
    var carCommands: CarCommands? = null
        private set
    private var carDebugReceiver: CarDebugReceiver? = null
    private var carConnectionWatcher: CarConnectionWatcher? = null

    private var currentSkipEndingValue: Int = 0
    @Volatile var currentSeekBackIncrementMs: Long = 10_000L
    @Volatile var currentSeekForwardIncrementMs: Long = 10_000L
    @Volatile var speedPresets: List<Float> = listOf(0.8f, 1.0f, 1.2f, 1.5f, 1.8f, 2.0f)
    @Volatile var headsetNextAction: HeadsetNextAction = HeadsetNextAction.SKIP_FORWARD
    @Volatile var headsetPrevAction: HeadsetPrevAction = HeadsetPrevAction.SKIP_BACK

    private val scheduledMessages = mutableListOf<PlayerMessage>()
    private var lastStartedEpisodeId: String? = null
    @Volatile private var hasLoadedPlaylist: Boolean = false
    private var persistQueueJob: Job? = null
    @Volatile private var intelligentPlaybackResumptionEnabled: Boolean = false
    private var lastPausedAtMs: Long = 0L
    private var lastPausedMediaId: String? = null

    private val updatePlayStateHandler: Handler = Handler(Looper.getMainLooper())
    private val updatePlayStateRunnable = Runnable {
        if (mediaSession?.player?.isPlaying != true) return@Runnable
        rememberPlayedNow()
        enqueueUpdatePlayState()
        updatePlayState()
    }

    private val sleepTimerHandler: Handler = Handler(Looper.getMainLooper())
    var sleepTimerTrigger: Long? = null
        private set
    private var sleepTimerChapterMessage: PlayerMessage? = null
    private var sleepTimerEndOfEpisode: Boolean = false
    /** Kept so stopping or replacing the timer can remove them (they used to leak and cancel later timers). */
    private var sleepTimerEndOfEpisodeListener: Player.Listener? = null
    private var sleepTimerChapterListener: Player.Listener? = null
    /** [SleepTimerModes] value of the running timer, published so the UI can count down from the position. */
    private var sleepTimerMode: String? = null
    /** "End of chapter" target position; -1 when not used. */
    private var sleepTimerEndPositionMs: Long = -1L
    private val sleepTimerFadeDurationMs = 10_000L
    private val sleepTimerRunnable = Runnable {
        sleepTimerTrigger = null
        publishSleepTimerExtra()
        mediaSession?.player?.let { p ->
            p.pause()
            p.volume = 1.0f
        }
    }
    private val sleepTimerFadeRunnable = object : Runnable {
        override fun run() {
            val trigger = sleepTimerTrigger ?: return
            val player = mediaSession?.player ?: return
            val remaining = trigger - System.currentTimeMillis()
            if (remaining <= 0L) return
            if (remaining <= sleepTimerFadeDurationMs) {
                player.volume = (remaining.toFloat() / sleepTimerFadeDurationMs.toFloat()).coerceIn(0.05f, 1.0f)
                sleepTimerHandler.postDelayed(this, 250L)
            } else {
                player.volume = 1.0f
                sleepTimerHandler.postDelayed(this, (remaining - sleepTimerFadeDurationMs).coerceAtLeast(250L))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        app.hushpod.api.sync.websync.WebSyncPlayer.current = webSyncPlayer

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build()
                .apply {
                    setSmallIcon(R.drawable.ic_notification_icon)
                }
        )

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val sink = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessorChain(
                        HushCastAudioProcessorChain(HushCastEngineBridge.autoMuteProcessor)
                    )
                    .build()
                return MuteTimingAudioSink(sink, HushCastEngineBridge.autoMuteProcessor)
            }
        }

        val extractorsFactory = DefaultExtractorsFactory()
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)

        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(60_000, 300_000, 1_500, 3_000)
            .build()

        exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractorsFactory))
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(currentSeekBackIncrementMs)
            .setSeekForwardIncrementMs(currentSeekForwardIncrementMs)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        // One wrapper: ad-aware ±seek, plus the car's live subtitle (F11).
        val player = HushCastSessionPlayer(
            exoPlayer,
            seekBackIncrementMs = { currentSeekBackIncrementMs },
            seekForwardIncrementMs = { currentSeekForwardIncrementMs }
        )

        val callback = MediaLibrarySessionCallback(this)
        sessionCallback = callback

        mediaSession = MediaLibrarySession.Builder(this, player, callback)
            .setMediaButtonPreferences(buildMediaButtons(exoPlayer))
            .setCommandButtonsForMediaItems(buildCarRowButtons())
            .setSessionActivity(
                DeepLink.OpenMediaPlayer()
                    .asPendingIntent(this, 42)!!
            )
            .build()

        var carSkipMode = app.hushpod.CarSkipButtonMode.EPISODE
        carCommands = CarCommands(
            context = this,
            strings = carItems.strings,
            sessionPlayer = player,
            session = { mediaSession },
            onButtonsChanged = { publishMediaButtons() },
            jumpToNextChapter = { jumpToNextChapter() },
            onListsChanged = { mediaSession?.let { sessionCallback?.notifyCarListsChanged(it) } },
            canSkipEpisode = {
                when (PlaybackStatePrefs.loadParsedActiveSource(this)) {
                    is ActivePlaybackSource.Station -> player.currentMediaItem != null
                    is ActivePlaybackSource.Playlist -> player.currentMediaItemIndex in 0 until player.mediaItemCount - 1
                    else -> false
                }
            },
            skipEpisode = { scope.launch { skipCurrentEpisode() } },
            undoEpisodeSkip = { tokenId -> scope.launch { undoSkip(tokenId) } },
            skipButtonMode = { carSkipMode }
        ).also { player.addListener(it.playerListener) }

        scope.launch {
            settingsRepository.car.skipButtonMode.collect { mode ->
                carSkipMode = mode
                carCommands?.refresh(forceButtons = true)
            }
        }
        scope.launch {
            HushCastEngineBridge.pendingUndoEvent.collect { carCommands?.refresh() }
        }
        carConnectionWatcher = CarConnectionWatcher(this, scope) { carCommands?.setCarConnected(it) }
            .also { it.start() }

        if (app.hushpod.BuildConfig.DEV_TOOLS) registerCarDebugHooks()

        // Load persisted settings asynchronously on startup (F2, P9, P22)
        scope.launch {
            HushCastEngineBridge.loadFromSettings(settingsRepository, this@PlaybackService)
            val backInc = settingsRepository.behavior.playerSeekBackIncrement.first()
            val fwdInc = settingsRepository.behavior.playerSeekForwardIncrement.first()
            val trimSilence = settingsRepository.behavior.trimSilence.first()
            currentSeekBackIncrementMs = backInc
            currentSeekForwardIncrementMs = fwdInc
            exoPlayer.setSeekBackIncrementMs(backInc)
            exoPlayer.setSeekForwardIncrementMs(fwdInc)
            // Speed is applied by the per-item speed observer below (I7).
            exoPlayer.skipSilenceEnabled = trimSilence
            publishMediaButtons()
        }

        // 4-Tier Audio Policy & Speed Observer: Episode One-Off > Active Station > Per-Podcast > Global
        scope.launch {
            combine(
                speedItemKey,
                PlaybackStatePrefs.activeSourceFlow,
                HushCastEngineBridge.episodeAudioOverrideFlow
            ) { key, sourceRaw, epOverride ->
                Triple(key, PlaybackStatePrefs.parseSource(sourceRaw), epOverride)
            }.flatMapLatest { (key, parsedSource, epOverride) ->
                val origin = key?.origin
                val epId = key?.episodeId
                val podcastSpeedFlow = if (origin.isNullOrBlank()) flowOf(0f) else settingsRepository.behavior.podcastPlaybackSpeed(origin)
                val podcastWordFlow = if (origin.isNullOrBlank()) flowOf<Boolean?>(null) else settingsRepository.hushCast.podcastWordMuting(origin)
                val podcastLevelFlow = if (origin.isNullOrBlank()) flowOf<app.hushpod.automute.matcher.ProfanityLevel?>(null) else app.hushpod.automute.engine.HushCastPrefs.podcastProfanityLevelFlow(this@PlaybackService, origin)
                val podcastAdFlow = if (origin.isNullOrBlank()) flowOf(null) else autoMuteDb.dao().observePodcastAdPolicy(origin)
                val stationFlow = if (parsedSource is ActivePlaybackSource.Station) {
                    db.stations().observeStation(parsedSource.stationId)
                } else {
                    flowOf(null)
                }
                val folderShowFlow = if (app.hushpod.local.LocalAudio.isLocal(origin)) db.localAudio().observeShow(origin!!) else flowOf(null)
                val ownWordsFlow = if (app.hushpod.local.LocalAudio.isLocal(origin)) {
                    autoMuteDb.dao().observeRules().map { rules -> rules.any { it.enabled } }.distinctUntilChanged()
                } else {
                    flowOf(false)
                }
                val prefsGroup = combine(
                    settingsRepository.behavior.playerPlaybackSpeed,
                    settingsRepository.hushCast.wordMutingEnabled,
                    settingsRepository.hushCast.adPolicyMode,
                    app.hushpod.automute.engine.HushCastPrefs.filterSettingsFlow(this@PlaybackService),
                    app.hushpod.automute.engine.HushCastPrefs.waitForFilteringBeforePlayFlow(this@PlaybackService)
                ) { gSpeed, gWord, gAd, gFilters, gWait ->
                    listOf<Any?>(gSpeed, gWord, gAd, gFilters, gWait)
                }
                val podGroup = combine(
                    podcastSpeedFlow,
                    podcastWordFlow,
                    podcastLevelFlow,
                    podcastAdFlow
                ) { pSpeed, pWord, pLevel, pAdEntity ->
                    listOf<Any?>(pSpeed, pWord, pLevel, pAdEntity)
                }
                combine(stationFlow, podGroup, prefsGroup, folderShowFlow, ownWordsFlow) { stationDetails, podVals, prefVals, folderShow, ownWords ->
                    val podSpeed = podVals[0] as Float
                    val podWord = podVals[1] as Boolean?
                    val podLevel = podVals[2] as app.hushpod.automute.matcher.ProfanityLevel?
                    val podAdEntity = podVals[3] as app.hushpod.automute.storage.PodcastAdPolicyEntity?
                    val podAd = podAdEntity?.policyMode?.let {
                        runCatching { AdPolicyMode.valueOf(it) }.getOrNull()
                    }
                    val globalSpeed = prefVals[0] as Float
                    val globalWord = prefVals[1] as Boolean
                    val globalAd = prefVals[2] as AdPolicyMode
                    val globalFilters = prefVals[3] as app.hushpod.automute.matcher.FilterSettings
                    val globalWait = prefVals[4] as Boolean
                    val stationProfile = stationDetails?.station?.let { app.hushpod.scanner.StationAudioProfile.fromStation(it) }
                    app.hushpod.scanner.AudioPolicyResolver.resolve(
                        episodeId = epId,
                        episodeOverride = epOverride,
                        activeStation = stationProfile,
                        podcastWordMuting = podWord,
                        podcastProfanityLevel = podLevel,
                        podcastAdPolicy = podAd,
                        podcastSpeed = podSpeed,
                        globalWordMuting = globalWord,
                        globalFilters = globalFilters,
                        globalAdPolicy = globalAd,
                        globalSpeed = globalSpeed,
                        globalWaitForFiltering = globalWait
                    ).let {
                        if (!app.hushpod.local.LocalAudio.isLocal(origin)) {
                            it
                        } else {
                            it.forFolderFile(
                                bleeps = folderShow?.bleep == true,
                                original = epOverride?.episodeId == epId && epOverride?.wordMutingEnabled == false,
                                stationIsOriginal = stationProfile?.isOriginalAudioPreset == true,
                                globalFilters = globalFilters,
                                hasOwnWords = ownWords
                            )
                        }
                    }
                }
            }.collect { policy ->
                HushCastEngineBridge.publishResolvedAudioPolicy(policy)
                if (kotlin.math.abs(exoPlayer.playbackParameters.speed - policy.speed) > 0.001f) {
                    exoPlayer.setPlaybackSpeed(policy.speed)
                }
                HushCastEngineBridge.autoMuteProcessor.isEnabled = policy.wordMutingEnabled
                if (HushCastEngineBridge.adSkipObserver.policyMode != policy.adPolicy) {
                    HushCastEngineBridge.adSkipObserver.policyMode = policy.adPolicy
                    checkActiveSkipsNow()
                    schedulePositionCallbacks()
                }
                val activeId = activeEpisodeIdFlow.value ?: exoPlayer.currentMediaItem?.getEpisodeId()
                if (!activeId.isNullOrBlank()) {
                    val windows = withContext(Dispatchers.IO) {
                        autoMuteDb.dao().loadResolvedMuteWindowsByEpisode(
                            episodeId = activeId,
                            defaultActionMode = HushCastEngineBridge.defaultActionMode,
                            activeFilterSettings = policy.filterSettings
                        )
                    }
                    HushCastEngineBridge.autoMuteProcessor.updateWindows(windows)
                }
                if (policy.holdUntilClean && exoPlayer.playWhenReady) {
                    maybeHoldPlaybackForFiltering(activeId, exoPlayer.currentPosition)
                } else if (!policy.holdUntilClean) {
                    val wasWaiting = HushCastEngineBridge.waitingForFilteringEpisodeId.value != null
                    cancelFilteringWait()
                    pausingForFiltering = false
                    if (wasWaiting && currentPlayerEpisodeId == activeId) {
                        exoPlayer.play()
                    }
                }
            }
        }
        scope.launch {
            combine(
                settingsRepository.scanner.scannerEnabled.distinctUntilChanged(),
                settingsRepository.scanner.showPlaylistsOnScanner.distinctUntilChanged(),
                db.stations().observeActiveStations(),
                settingsRepository.car.tabOrder.distinctUntilChanged()
            ) { _, _, _, _ -> Unit }.collect {
                carCommands?.listsChanged()
                (mediaSession as? MediaLibrarySession)?.notifyChildrenChanged(
                    app.hushpod.background.car.CarIds.ROOT, 1, null
                )
            }
        }
        // Turning the Scanner off (Main's confirm, the Scanner menu or Settings) while a station or playlist plays
        // switches to Up Next, keeping play/pause, so no station keeps playing with its filter, hold and speed after
        // every station control has disappeared. What was on is saved every time (nothing for Up Next) for Undo.
        scope.launch {
            settingsRepository.scanner.scannerEnabled.distinctUntilChanged().drop(1).collect { enabled ->
                if (enabled) return@collect
                val src = PlaybackStatePrefs.loadParsedActiveSource(this@PlaybackService)
                val wasPlaying = exoPlayer.playWhenReady
                if (src is ActivePlaybackSource.UpNext) {
                    PlaybackStatePrefs.saveScannerOffSource(this@PlaybackService, null)
                } else {
                    PlaybackStatePrefs.saveScannerOffSource(this@PlaybackService, src.raw, wasPlaying)
                    runCatching { tuneToSource(PlaybackStatePrefs.SOURCE_UP_NEXT, autoPlay = wasPlaying) }
                }
            }
        }
        scope.launch {
            settingsRepository.behavior.trimSilence.distinctUntilChanged().collect { exoPlayer.skipSilenceEnabled = it }
        }
        scope.launch {
            settingsRepository.behavior.volumeBoost.distinctUntilChanged().collect { HushCastEngineBridge.volumeBoostEnabled = it }
        }
        scope.launch {
            settingsRepository.hushCast.sponsorSkipSoundEnabled.distinctUntilChanged().collect {
                HushCastEngineBridge.sponsorSkipSoundEnabled = it
            }
        }
        scope.launch {
            settingsRepository.hushCast.adSound.collect { HushCastEngineBridge.adSound = it }
        }
        scope.launch {
            settingsRepository.hushCast.wordSound.collect { HushCastEngineBridge.loadWordSound(this@PlaybackService, it) }
        }
        scope.launch {
            combine(
                activeEpisodeIdFlow,
                settingsRepository.hushCast.muteActionMode.distinctUntilChanged()
            ) { epId, mode ->
                HushCastEngineBridge.defaultActionMode = mode
                epId to mode
            }
                .flatMapLatest { (epId, mode) ->
                    val activeId = epId ?: exoPlayer.currentMediaItem?.getEpisodeId() ?: HushCastEngineBridge.currentEpisodeId
                    if (activeId.isNullOrBlank()) {
                        flowOf(emptyList())
                    } else {
                        autoMuteDb.dao().observeMuteSegmentsByEpisode(activeId).distinctUntilChanged().let { segFlow ->
                            kotlinx.coroutines.flow.flow {
                                segFlow.collect {
                                    val activeFilters = HushCastEngineBridge.resolvedAudioPolicyFlow.value?.filterSettings
                                        ?: app.hushpod.automute.engine.HushCastPrefs.effectiveFilterSettings(this@PlaybackService, activeId)
                                    val updated = withContext(Dispatchers.IO) {
                                        autoMuteDb.dao().loadResolvedMuteWindowsByEpisode(activeId, mode, activeFilters)
                                    }
                                    emit(updated)
                                }
                            }
                        }
                    }
                }
                .collect { updated ->
                    if (!activeEpisodeIdFlow.value.isNullOrBlank()) {
                        HushCastEngineBridge.autoMuteProcessor.updateWindows(updated)
                    }
                }
        }
        scope.launch {
            settingsRepository.hushCast.wordMutingEnabled.distinctUntilChanged().collect { enabled ->
                HushCastEngineBridge.wordMutingEnabled = enabled
            }
        }
        scope.launch {
            settingsRepository.hushCast.adPolicyMode.distinctUntilChanged().collect { mode ->
                HushCastEngineBridge.defaultAdPolicy = mode
            }
        }

        scope.launch {
            settingsRepository.hushCast.adAutoSkipClasses.distinctUntilChanged().collect { classes ->
                val origin = getOrigin()
                val podcastOverride = if (origin != null) {
                    withContext(Dispatchers.IO) {
                        settingsRepository.hushCast.podcastAutoSkipClasses(origin).firstOrNull()
                    }
                } else null
                HushCastEngineBridge.autoSkipClasses = podcastOverride ?: classes
                checkActiveSkipsNow()
                schedulePositionCallbacks()
            }
        }

        scope.launch {
            settingsRepository.behavior.speedPresets.distinctUntilChanged().collect { speedPresets = it }
        }
        scope.launch {
            settingsRepository.behavior.headsetNextAction.distinctUntilChanged().collect { headsetNextAction = it }
        }
        scope.launch {
            settingsRepository.behavior.headsetPrevAction.distinctUntilChanged().collect { headsetPrevAction = it }
        }
        scope.launch {
            settingsRepository.behavior.intelligentPlaybackResumption.distinctUntilChanged().collect {
                intelligentPlaybackResumptionEnabled = it
            }
        }

        scope.launch {
            HushCastEngineBridge.adSkipEvents.collect { event ->
                val epId = mediaSession?.player?.currentMediaItem?.getEpisodeId()
                val savedMs = (event.jumpedToMs - event.jumpedFromMs).coerceAtLeast(0L)
                val savingsRowId = if (epId != null && savedMs > 0L) {
                    withContext(Dispatchers.IO) {
                        val epBundle = db.podcastEpisodes().getSyncNullable(epId)
                        val origin = epBundle?.episode?.origin ?: ""
                        val podcastTitle = if (origin.isNotBlank()) db.podcasts().getSync(origin)?.title ?: "" else ""
                        autoMuteDb.dao().insertReclaimedTime(
                            app.hushpod.automute.storage.ReclaimedTimeEntity(
                                podcastOrigin = origin,
                                podcastTitle = podcastTitle,
                                episodeId = epId,
                                category = event.adWindow.adClass,
                                savedMs = savedMs,
                                segmentCount = 1
                            )
                        )
                    }
                } else null
                HushCastEngineBridge.notifyAdSkipped(epId, event, savingsRowId)
                HushCastEngineBridge.playSponsorSkipIndicator(this@PlaybackService)
            }
        }

        scope.launch {
            downloadedEpisodeEvents.collect { downloadedId ->
                carCommands?.listsChanged()
                val activeSrc = PlaybackStatePrefs.loadActiveSource(this@PlaybackService)
                val (bundle, localItem) = withContext(Dispatchers.IO) {
                    val b = db.podcastEpisodes().getSyncNullable(downloadedId) ?: return@withContext null
                    b to b.createMediaItem(this@PlaybackService, activeSource = activeSrc)
                } ?: return@collect
                if (HushCastEngineBridge.waitingForFilteringEpisodeId.value == downloadedId) {
                    withContext(Dispatchers.IO) {
                        app.hushpod.scanner.PlaybackOrchestrator.kickOffUrgentCleanAudio(
                            this@PlaybackService, db, bundle, HushCastEngineBridge.defaultActionMode
                        )
                    }
                }

                val p = mediaSession?.player
                if (p != null) {
                    val currentIdx = p.currentMediaItemIndex
                    for (i in 0 until p.mediaItemCount) {
                        val item = p.getMediaItemAt(i)
                        val extras = item.mediaMetadata.extras
                        val epId = extras?.getString(MediaMetadataExtra.EPISODE_ID.name)
                        val isAlreadyDownload = extras?.getBoolean(MediaMetadataExtra.IS_DOWNLOAD.name) ?: false
                        if (epId == downloadedId && !isAlreadyDownload) {
                            if (i == currentIdx) {
                                // Switch from remote DAI stream to the exact SHA-256-verified local
                                // file that matches the Modal/local analysis bundle so ads and
                                // bleeps stay in sync with the audio timeline.
                                val posMs = p.currentPosition.coerceAtLeast(0L)
                                val wasPlaying = p.playWhenReady
                                val wasActive = p.playbackState == Player.STATE_READY ||
                                    p.playbackState == Player.STATE_BUFFERING ||
                                    wasPlaying
                                swappingToLocalEpisodeId = downloadedId
                                try {
                                    p.replaceMediaItem(i, localItem)
                                    p.seekTo(i, posMs)
                                    if (wasActive) {
                                        p.prepare()
                                    }
                                    p.playWhenReady = wasPlaying
                                    if (sleepTimerMode == SleepTimerModes.END_OF_CHAPTER && sleepTimerEndPositionMs > 0L) {
                                        sleepTimerChapterMessage?.let { runCatching { it.cancel() } }
                                        armChapterEndMessage(sleepTimerEndPositionMs)
                                    }
                                } finally {
                                    swappingToLocalEpisodeId = null
                                }
                            } else {
                                p.replaceMediaItem(i, localItem)
                            }
                        }
                    }
                }
                val activeEpId = p?.currentMediaItem?.getEpisodeId() ?: HushCastEngineBridge.currentEpisodeId
                val activeOrigin = p?.currentMediaItem?.getOrigin() ?: bundle.episode.origin
                if (activeEpId == downloadedId) {
                    loadHushCastForEpisode(downloadedId, activeOrigin)
                }
            }
        }

        scope.launch {
            app.hushpod.automute.worker.EpisodeAnalysisWorker.analysisCompletedEvents.collect { analyzedId ->
                val p = mediaSession?.player
                val activeEpId = p?.currentMediaItem?.getEpisodeId() ?: HushCastEngineBridge.currentEpisodeId
                if (activeEpId == analyzedId) {
                    val activeOrigin = p?.currentMediaItem?.getOrigin()
                        ?: withContext(Dispatchers.IO) {
                            db.podcastEpisodes().getSyncNullable(analyzedId)?.episode?.origin
                        }
                        ?: return@collect
                    loadHushCastForEpisode(analyzedId, activeOrigin)
                }
            }
        }

        registerPlayStateListener()
        startLineupRefreshObserver()
        startQueueTitleObserver()
    }

    fun updateSeekBackIncrement(incrementMs: Long) {
        currentSeekBackIncrementMs = incrementMs
        exoPlayer.setSeekBackIncrementMs(incrementMs)
        publishMediaButtons()
    }

    fun updateSeekForwardIncrement(incrementMs: Long) {
        currentSeekForwardIncrementMs = incrementMs
        exoPlayer.setSeekForwardIncrementMs(incrementMs)
        publishMediaButtons()
    }

    private var loadHushCastJob: Job? = null
    @Volatile
    private var swappingToLocalEpisodeId: String? = null
    /** Web Sync is changing the paused episode. Nobody listened to it just now, so it isn't saved as if they had. */
    private var swappingForWebSync = false
    private val activeEpisodeIdFlow = MutableStateFlow<String?>(null)

    /** The playing item, for the speed observer (I7).  A new episode re-applies its speed. */
    private data class SpeedItemKey(val origin: String?, val episodeId: String?)
    private val speedItemKey = MutableStateFlow<SpeedItemKey?>(null)

    /**
     * A speed the user chose outside the speed sheet (e.g. the notification's speed button): apply
     * it and save it to the scope in use, the podcast's own speed when it has one, else the global one.
     */
    fun applyUserSpeed(speed: Float) {
        if (speed <= 0f) return
        mediaSession?.player?.setPlaybackSpeed(speed)
        val epId = getEpisodeId()
        val origin = getOrigin()
        val resolvedTier = HushCastEngineBridge.resolvedAudioPolicyFlow.value?.speedTier
        scope.launch {
            when (resolvedTier) {
                app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF -> {
                    if (!epId.isNullOrBlank()) {
                        HushCastEngineBridge.updateEpisodeAudioOverride(epId) { it.copy(speed = speed) }
                    }
                }
                app.hushpod.scanner.PolicySourceTier.STATION -> {
                    val src = PlaybackStatePrefs.loadParsedActiveSource(this@PlaybackService)
                    if (src is ActivePlaybackSource.Station) {
                        withContext(Dispatchers.IO) {
                            val current = db.stations().getStationSync(src.stationId)?.station
                            if (current != null) {
                                db.stations().updateStation(current.copy(speed = speed, updatedAt = System.currentTimeMillis()))
                            }
                        }
                    }
                }
                else -> {
                    val podcastSpeed = origin?.let { settingsRepository.behavior.podcastPlaybackSpeed(it).first() }
                    when (PlaybackSpeedResolver.scopeFor(origin, podcastSpeed)) {
                        PlaybackSpeedResolver.Scope.PODCAST -> settingsRepository.behavior.setPodcastPlaybackSpeed(origin!!, speed)
                        PlaybackSpeedResolver.Scope.GLOBAL -> settingsRepository.behavior.setPlayerPlaybackSpeed(speed)
                    }
                }
            }
        }
    }

    private suspend fun resolveCurrentAudioPolicy(episodeId: String, origin: String): app.hushpod.scanner.ResolvedAudioPolicy {
        val parsedSource = PlaybackStatePrefs.loadParsedActiveSource(this)
        val stationProfile = if (parsedSource is ActivePlaybackSource.Station) {
            db.stations().getStationSync(parsedSource.stationId)?.station?.let {
                app.hushpod.scanner.StationAudioProfile.fromStation(it)
            }
        } else null
        val podWord = settingsRepository.hushCast.podcastWordMuting(origin).firstOrNull()
        val podLevel = app.hushpod.automute.engine.HushCastPrefs.getPodcastProfanityLevel(this, origin)
        val podAd = autoMuteDb.dao().getPodcastAdPolicy(origin)?.policyMode?.let {
            runCatching { AdPolicyMode.valueOf(it) }.getOrNull()
        }
        val podSpeed = settingsRepository.behavior.podcastPlaybackSpeed(origin).firstOrNull()
        val globalWord = settingsRepository.hushCast.wordMutingEnabled.firstOrNull() ?: true
        val globalFilters = app.hushpod.automute.engine.HushCastPrefs.getFilterSettings(this)
        val globalAd = settingsRepository.hushCast.adPolicyMode.firstOrNull() ?: HushCastEngineBridge.defaultAdPolicy
        val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.firstOrNull() ?: 1f
        val globalWait = app.hushpod.automute.engine.HushCastPrefs.isWaitForFilteringBeforePlay(this)

        val resolved = app.hushpod.scanner.AudioPolicyResolver.resolve(
            episodeId = episodeId,
            episodeOverride = HushCastEngineBridge.episodeAudioOverrideFlow.value,
            activeStation = stationProfile,
            podcastWordMuting = podWord,
            podcastProfanityLevel = podLevel,
            podcastAdPolicy = podAd,
            podcastSpeed = podSpeed,
            globalWordMuting = globalWord,
            globalFilters = globalFilters,
            globalAdPolicy = globalAd,
            globalSpeed = globalSpeed,
            globalWaitForFiltering = globalWait
        )
        if (!app.hushpod.local.LocalAudio.isLocal(origin)) return resolved
        val override = HushCastEngineBridge.episodeAudioOverrideFlow.value
        return resolved.forFolderFile(
            bleeps = db.localAudio().getShow(origin)?.bleep == true,
            original = override?.episodeId == episodeId && override.wordMutingEnabled == false,
            stationIsOriginal = stationProfile?.isOriginalAudioPreset == true,
            globalFilters = globalFilters,
            hasOwnWords = autoMuteDb.dao().getEnabledRules().isNotEmpty()
        )
    }

    /**
     * Up Next ran out while an audiobook (or other folder show) was being listened to: goes on with its next part.
     * @return false when there's no such book, or nothing left in it.
     */
    private suspend fun playNextPartOfBook(endedEpisodeId: String?, play: Boolean): Boolean {
        val next = withContext(Dispatchers.IO) {
            app.hushpod.local.BookPlace.next(
                db = db,
                placeEpisodeId = PlaybackStatePrefs.loadBookPlace(this@PlaybackService),
                playingId = endedEpisodeId,
                queuedIds = emptyList()
            )
        } ?: return false
        val p = mediaSession?.player ?: return false
        // Something was started or queued while that ran.
        if (p.mediaItemCount > 1 || p.currentMediaItem?.getEpisodeId() != endedEpisodeId) return false
        PlaybackStatePrefs.saveBookPlace(this, next.episode.id)
        val startMs = (next.playState?.takeIf { !it.played }?.state ?: 0) * 1000L
        p.setMediaItem(next.episode.createMediaItem(this, next.playState), startMs)
        p.prepare()
        p.playWhenReady = play
        return true
    }

    private var prepareChannelJob: Job? = null

    /**
     * A station or playlist gives the episode it starts, and the one after it, the same download and Clean Audio
     * treatment Up Next gives an episode you play or queue ([app.hushpod.manager.PlaybackAutoPrepare]), judged by
     * the station's own Clean Audio level: Up Next's episodes get it when you queue them, a station's never are.
     * The next one too, so it's ready when this one ends, unless the station has Download ahead off. A station set to
     * wait gets the one it plays from its hold, which downloads right away on your own network settings.
     */
    private fun prepareChannelEpisodes(episodeId: String, origin: String) {
        val source = PlaybackStatePrefs.loadParsedActiveSource(this)
        if (source !is ActivePlaybackSource.Station && source !is ActivePlaybackSource.Playlist) return
        val player = mediaSession?.player ?: return
        val next = player.nextMediaItemIndex.takeIf { it != androidx.media3.common.C.INDEX_UNSET }
            ?.let { player.getMediaItemAt(it) }
            ?.let { item -> item.getEpisodeId()?.let { id -> id to item.getOrigin() } }
        prepareChannelJob?.cancel()
        prepareChannelJob = scope.launch(Dispatchers.IO) {
            val station = (source as? ActivePlaybackSource.Station)?.let { db.stations().getStationSync(it.stationId)?.station }
            val playing = (episodeId to origin).takeIf { station?.holdUntilClean != true }
            playing?.let { app.hushpod.scanner.StationPrewarmScheduler.askedToPlay += it.first }
            for ((id, epOrigin) in listOfNotNull(playing, next.takeIf { station?.getsNextReady != false })) {
                runCatching {
                    val bundle = db.podcastEpisodes().getSyncNullable(id) ?: return@runCatching
                    val policy = resolveCurrentAudioPolicy(id, epOrigin ?: bundle.episode.origin)
                    val protectionActive = policy.wordMutingEnabled || policy.adPolicy != AdPolicyMode.OFF
                    app.hushpod.manager.PlaybackAutoPrepare.prepare(
                        this@PlaybackService, db, bundle, protectionActive,
                        stationId = station?.id,
                        comesNext = station != null && id != episodeId
                    )
                }.onFailure { android.util.Log.w("HushCastTune", "Couldn't prepare $id for the channel", it) }
            }
        }
    }

    /**
     * An episode Web Sync put in the player is downloaded and filtered like any other, but only once it's
     * played here or comes next while something plays: showing up after listening in a browser shouldn't use
     * cloud hours or mobile data.
     */
    private fun preparePickedUpEpisodes() {
        val player = mediaSession?.player ?: return
        val next = player.nextMediaItemIndex.takeIf { it != androidx.media3.common.C.INDEX_UNSET }?.let(player::getMediaItemAt)
        val ids = listOfNotNull(player.currentMediaItem, next).mapNotNull { it.getEpisodeId() }
            .filter { PlaybackStatePrefs.takePickedUpEpisodeId(this, it) }
        if (ids.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            for (id in ids) {
                runCatching {
                    val bundle = db.podcastEpisodes().getSyncNullable(id) ?: return@runCatching
                    val policy = resolveCurrentAudioPolicy(id, bundle.episode.origin)
                    app.hushpod.manager.PlaybackAutoPrepare.prepare(this@PlaybackService, db, bundle, policy.isAnyProtectionActive)
                }.onFailure { android.util.Log.w("WebSync", "Couldn't prepare $id", it) }
            }
        }
    }

    private fun loadHushCastForEpisode(episodeId: String, origin: String) {
        HushCastEngineBridge.clearEpisodeAudioOverrideIfDifferentEpisode(episodeId)
        HushCastEngineBridge.currentEpisodeId = episodeId
        activeEpisodeIdFlow.value = episodeId
        HushCastEngineBridge.clearSkippedChapterRanges()
        loadHushCastJob?.cancel()
        loadHushCastJob = scope.launch(Dispatchers.IO) {
            val resolvedPolicy = resolveCurrentAudioPolicy(episodeId, origin)
            HushCastEngineBridge.publishResolvedAudioPolicy(resolvedPolicy)
            HushCastEngineBridge.autoMuteProcessor.isEnabled = resolvedPolicy.wordMutingEnabled

            val globalSkipClasses = settingsRepository.hushCast.adAutoSkipClasses.firstOrNull() ?: setOf("sponsor_ad")
            val podcastSkipClasses = settingsRepository.hushCast.podcastAutoSkipClasses(origin).firstOrNull()
            HushCastEngineBridge.autoSkipClasses = podcastSkipClasses ?: globalSkipClasses

            val status = autoMuteDb.dao().getStatus(episodeId)
            val sha = status?.fileSha256?.takeIf { it.isNotBlank() }
            if (sha != null) {
                val mutes = autoMuteDb.dao().loadResolvedMuteWindows(
                    fileSha256 = sha,
                    defaultActionMode = HushCastEngineBridge.defaultActionMode,
                    activeFilterSettings = resolvedPolicy.filterSettings
                )
                val ads = autoMuteDb.dao().getAdSegments(sha).map { it.toDomain() }
                HushCastEngineBridge.autoMuteProcessor.updateWindows(mutes)
                HushCastEngineBridge.adSkipObserver.setEpisodeAds(ads, resolvedPolicy.adPolicy)
            } else {
                HushCastEngineBridge.autoMuteProcessor.updateWindows(emptyList())
                HushCastEngineBridge.adSkipObserver.clear()
            }

            val epBundle = db.podcastEpisodes().getSyncNullable(episodeId)
            val episodeDurationMs = (epBundle?.episode?.duration ?: 0) * 1000L

            // SRT/VTT transcripts only have cue-level times: fix the times around words that the
            // active 4-tier policy matches (a short Whisper pass, only when needed).
            epBundle?.episode?.craftDownloadFile(this@PlaybackService)?.takeIf { it.exists() }?.let { file ->
                app.hushpod.automute.worker.EpisodeAnalysisWorker.enqueueRealignIfNeeded(
                    this@PlaybackService,
                    episodeId,
                    file.absolutePath,
                    HushCastEngineBridge.defaultActionMode,
                    resolvedPolicy.filterSettings
                )
            }

            // C1: fetch feed chapters if not yet stored
            val chaptersUrl = epBundle?.episode?.chaptersUrl.orEmpty()
            val chaptersType = epBundle?.episode?.chaptersType.orEmpty()
            if (chaptersUrl.isNotBlank()) {
                val existing = db.episodeChapters().getByEpisodeSync(episodeId)
                if (existing.none { it.isPublisher }) {
                    app.hushpod.api.chapters.EpisodeChapterHelper.fetchAndStoreFeedChapters(
                        db = db,
                        episodeId = episodeId,
                        chaptersUrl = chaptersUrl,
                        chaptersType = chaptersType,
                        durationMs = episodeDurationMs
                    )
                }
            }

            // Backfill generated chapters from insights if no publisher chapters exist
            val insights = autoMuteDb.dao().getInsights(episodeId)
            val generatedDtos = insights?.chaptersJson?.let { raw ->
                runCatching {
                    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                        .decodeFromString<List<app.hushpod.automute.desktop.DesktopChapterDto>>(raw)
                        .sortedBy { it.startMs }
                }.getOrDefault(emptyList())
            } ?: emptyList()
            if (generatedDtos.isNotEmpty()) {
                val generatedEntities = generatedDtos.map { dto ->
                    app.hushpod.api.db.model.EpisodeChapterModel(
                        episodeId = episodeId,
                        source = app.hushpod.api.db.model.EpisodeChapterModel.SOURCE_GENERATED,
                        startMs = dto.startMs,
                        title = dto.title
                    )
                }
                db.episodeChapters().upsertGeneratedChaptersIfNoPublisher(episodeId, generatedEntities)
            }

            kotlinx.coroutines.flow.combine(
                app.hushpod.api.chapters.EpisodeChapterHelper.observeResolvedChapters(
                    db = db,
                    autoMuteDb = autoMuteDb,
                    episodeId = episodeId,
                    durationMs = episodeDurationMs
                ),
                db.chapterSkips().observe(episodeId)
            ) { resolvedChapters, skipModel ->
                resolvedChapters to (skipModel?.skippedStartsSet() ?: emptySet())
            }.collect { (resolvedChapters, skippedStarts) ->
                HushCastEngineBridge.updateSkippedChapterRangesResolved(
                    episodeId = episodeId,
                    chapters = resolvedChapters,
                    skippedStarts = skippedStarts
                )
                withContext(Dispatchers.Main) {
                    checkActiveSkipsNow()
                    schedulePositionCallbacks()
                }
            }
        }
    }

    fun jumpToNextChapter(): Boolean {
        val player = mediaSession?.player ?: return false
        val chapters = HushCastEngineBridge.currentResolvedChapters
        if (chapters.isEmpty()) return false
        val pos = player.currentPosition
        val skipped = HushCastEngineBridge.getSkippedChapterRanges().map { it.startMs }.toHashSet()
        val next = chapters.firstOrNull { it.startMs > pos + 500L && it.startMs !in skipped } ?: return false
        player.seekTo(next.startMs)
        return true
    }

    private fun checkActiveSkipsNow() {
        val player = mediaSession?.player ?: return
        if (!HushCastEngineBridge.adSkipObserver.checkPosition(player)) {
            HushCastEngineBridge.checkSkippedChapterPosition(player)
        }
    }

    fun schedulePositionCallbacks() {
        scheduledMessages.forEach { runCatching { it.cancel() } }
        scheduledMessages.clear()

        val player = mediaSession?.player ?: return

        // Schedule PlayerMessages for auto-skip ads (P5)
        for (range in HushCastEngineBridge.adSkipObserver.getActiveAutoSkipRanges()) {
            val msg = exoPlayer.createMessage { _, _ ->
                HushCastEngineBridge.adSkipObserver.checkPosition(player)
            }
                .setPosition(range.startMs)
                .setLooper(Looper.getMainLooper())
                .setDeleteAfterDelivery(false)
                .send()
            scheduledMessages.add(msg)
        }

        // Schedule PlayerMessages for skipped chapters (P4, P5)
        for (range in HushCastEngineBridge.getSkippedChapterRanges()) {
            val msg = exoPlayer.createMessage { _, _ ->
                HushCastEngineBridge.checkSkippedChapterPosition(player)
            }
                .setPosition(range.startMs)
                .setLooper(Looper.getMainLooper())
                .setDeleteAfterDelivery(false)
                .send()
            scheduledMessages.add(msg)
        }

        // Schedule PlayerMessage for podcast skipEnding (P5)
        val duration = exoPlayer.duration
        if (currentSkipEndingValue > 0 && duration > currentSkipEndingValue * 1000L) {
            val targetMs = duration - (currentSkipEndingValue * 1000L)
            val msg = exoPlayer.createMessage { _, _ ->
                if (exoPlayer.isPlaying && exoPlayer.currentPosition >= targetMs) {
                    exoPlayer.seekTo(exoPlayer.duration)
                }
            }
                .setPosition(targetMs)
                .setLooper(Looper.getMainLooper())
                .setDeleteAfterDelivery(false)
                .send()
            scheduledMessages.add(msg)
        }
    }

    companion object {
        private const val NOTIFICATION_MIN_INTERVAL_MS = 250L
        private const val CAR_TUNE_LOAD_TIMEOUT_MS = 10_000L
        private val downloadedEpisodeEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)

        fun notifyEpisodeDownloaded(episodeId: String) {
            downloadedEpisodeEvents.tryEmit(episodeId)
        }
    }

    private var lastMediaButtonsKey: String? = null

    /**
     * Sets the session's buttons only when they actually changed (F2). Every playback-parameter
     * change (each per-item speed tier during a tune) and every car refresh used to push an
     * identical list, and each push re-posts the media notification.
     */
    private fun publishMediaButtons() {
        val session = mediaSession ?: return
        val buttons = buildMediaButtons(exoPlayer)
        val key = buttons.joinToString("|") { b ->
            "${b.displayName}/${b.icon}/${b.iconResId}/${b.iconUri}/${b.playerCommand}/" +
                "${b.sessionCommand?.customAction}/${b.isEnabled}/${b.slots}/${b.extras}"
        }
        if (key == lastMediaButtonsKey) return
        lastMediaButtonsKey = key
        session.setMediaButtonPreferences(buttons)
    }

    fun buildMediaButtons(player: ExoPlayer): List<CommandButton> {
        val seekBack = CommandButton.Builder(
            when (currentSeekBackIncrementMs) {
                5000L -> CommandButton.ICON_SKIP_BACK_5
                10000L -> CommandButton.ICON_SKIP_BACK_10
                15000L -> CommandButton.ICON_SKIP_BACK_15
                30000L -> CommandButton.ICON_SKIP_BACK_30
                else -> CommandButton.ICON_SKIP_BACK
            }
        )
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setSlots(CommandButton.SLOT_BACK)
            .setCustomIconResId(
                when (currentSeekBackIncrementMs) {
                    5000L -> R.drawable.ic_replay_5
                    10000L -> R.drawable.ic_replay_10
                    30000L -> R.drawable.ic_replay_30
                    else -> R.drawable.ic_replay
                }
            )
            .setDisplayName(getString(R.string.common_action_seek_back))
            .build()

        val seekForward = CommandButton.Builder(
            when (currentSeekForwardIncrementMs) {
                5000L -> CommandButton.ICON_SKIP_FORWARD_5
                10000L -> CommandButton.ICON_SKIP_FORWARD_10
                15000L -> CommandButton.ICON_SKIP_FORWARD_15
                30000L -> CommandButton.ICON_SKIP_FORWARD_30
                else -> CommandButton.ICON_SKIP_FORWARD
            }
        )
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setSlots(CommandButton.SLOT_FORWARD)
            .setCustomIconResId(
                when (currentSeekForwardIncrementMs) {
                    5000L -> R.drawable.ic_forward_5
                    10000L -> R.drawable.ic_forward_10
                    30000L -> R.drawable.ic_forward_30
                    else -> R.drawable.ic_forward
                }
            )
            .setDisplayName(getString(R.string.common_action_seek_forward))
            .build()

        val currentSpeed = player.playbackParameters.speed
        val speedLabel = if (kotlin.math.abs(currentSpeed * 100f - kotlin.math.round(currentSpeed * 100f)) < 0.1f && kotlin.math.round(currentSpeed * 100f).toInt() % 10 != 0) {
            String.format(java.util.Locale.US, "%.2fx", currentSpeed)
        } else {
            String.format(java.util.Locale.US, "%.1fx", currentSpeed)
        }
        // The car draws Media3's speed icons itself; other speeds use ours (a generic icon would hide the speed).
        val speedIconRes = speedIconResId(currentSpeed)
        val speedIcon = CarSpeedIcon.media3Icon(currentSpeed)
            ?: if (speedIconRes == R.drawable.ic_playback_speed) CommandButton.ICON_PLAYBACK_SPEED else CommandButton.ICON_UNDEFINED
        // speedIcon is always a CommandButton icon constant (CarSpeedIcon returns only those).
        @SuppressLint("WrongConstant")
        val playbackSpeed = CommandButton.Builder(speedIcon)
            .setSessionCommand(SessionCommand(COMMAND_CYCLE_SPEED, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .setCustomIconResId(speedIconRes)
            .setDisplayName("${getString(R.string.common_action_toggle_playback_speed)} ($speedLabel)")
            .build()

        // In the car: Skip sponsor or Undo, then Next chapter, before Speed (F8–F10).
        return listOf(seekBack, seekForward) + (carCommands?.buttons() ?: emptyList()) + playbackSpeed
    }

    /** The car's episode-row actions (F7). Icons are URIs the car loads itself. */
    private fun buildCarRowButtons(): List<CommandButton> = listOf(
        CommandButton.Builder(CommandButton.ICON_QUEUE_ADD)
            .setSessionCommand(SessionCommand(CarActions.ADD_UP_NEXT, Bundle.EMPTY))
            .setDisplayName(getString(R.string.car_action_add_up_next))
            .setIconUri(carItems.resourceUri(R.drawable.ic_car_queue_add))
            .build(),
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.ic_car_download)
            .setSessionCommand(SessionCommand(CarActions.DOWNLOAD, Bundle.EMPTY))
            .setDisplayName(getString(R.string.car_action_download))
            .setIconUri(carItems.resourceUri(R.drawable.ic_car_download))
            .build(),
        CommandButton.Builder(CommandButton.ICON_CHECK_CIRCLE_UNFILLED)
            .setSessionCommand(SessionCommand(CarActions.MARK_PLAYED, Bundle.EMPTY))
            .setDisplayName(getString(R.string.car_action_mark_played))
            .setIconUri(carItems.resourceUri(R.drawable.ic_car_mark_played))
            .build()
    )

    /**
     * Car "Add to Up Next": after what's playing, as the phone's enqueue(). With nothing loaded it
     * only goes into the saved queue. Main thread.
     */
    suspend fun addToUpNextFromCar(bundle: app.hushpod.api.db.model.PodcastEpisodeBundle) {
        val p = mediaSession?.player ?: return
        val id = bundle.episode.id
        if (!PlaybackStatePrefs.isUpNextActive(this) || p.mediaItemCount == 0) {
            withContext(Dispatchers.IO) {
                val queued = db.playbackQueue().getQueueSync().map { it.episodeId }
                if (id !in queued) db.playbackQueue().replaceQueue(queued + id)
            }
            return
        }
        val from = p.currentMediaItemIndex.coerceAtLeast(0)
        val present = (from until p.mediaItemCount).any { p.getMediaItemAt(it).getEpisodeId() == id }
        if (!present) {
            val item = withContext(Dispatchers.IO) { bundle.createMediaItem(this@PlaybackService) }
            p.addMediaItem(item)
        }
        val upNext = (p.currentMediaItemIndex + 1 until p.mediaItemCount).mapNotNull { p.getMediaItemAt(it).getEpisodeId() }
        withContext(Dispatchers.IO) { db.playbackQueue().replaceQueue(upNext) }
    }

    /** Debug builds: adb hooks for the car tests (see CarDebugReceiver). */
    private fun registerCarDebugHooks() {
        val receiver = CarDebugReceiver(
            positionMs = { mediaSession?.player?.currentPosition ?: 0L },
            injectAd = { ad, policy ->
                val observer = HushCastEngineBridge.adSkipObserver
                val windows = (observer.getAdWindows() + ad).sortedBy { it.startMs }
                observer.setEpisodeAds(windows, policy ?: observer.policyMode)
                schedulePositionCallbacks()
                carCommands?.refresh()
            },
            voice = { query ->
                // Same path as "Hey Google, play <query> on HushCast".
                mediaSession?.let { session ->
                    scope.launch {
                        val r = sessionCallback?.voiceItems(session, query) ?: return@launch
                        session.player.setMediaItems(r.mediaItems, r.startIndex, r.startPositionMs)
                        session.player.prepare()
                        session.player.play()
                    }
                }
            }
        )
        receiver.register(this)
        carDebugReceiver = receiver
    }

    private fun speedIconResId(speed: Float): Int {
        val candidates = listOf(
            0.50f to R.drawable.ic_speed_0_5,
            0.60f to R.drawable.ic_speed_0_6,
            0.70f to R.drawable.ic_speed_0_7,
            0.75f to R.drawable.ic_speed_0_75,
            0.80f to R.drawable.ic_speed_0_8,
            0.90f to R.drawable.ic_speed_0_9,
            1.00f to R.drawable.ic_speed_1_0,
            1.10f to R.drawable.ic_speed_1_1,
            1.20f to R.drawable.ic_speed_1_2,
            1.25f to R.drawable.ic_speed_1_25,
            1.30f to R.drawable.ic_speed_1_3,
            1.40f to R.drawable.ic_speed_1_4,
            1.50f to R.drawable.ic_speed_1_5,
            1.60f to R.drawable.ic_speed_1_6,
            1.70f to R.drawable.ic_speed_1_7,
            1.75f to R.drawable.ic_speed_1_75,
            1.80f to R.drawable.ic_speed_1_8,
            1.90f to R.drawable.ic_speed_1_9,
            2.00f to R.drawable.ic_speed_2_0,
            2.25f to R.drawable.ic_speed_2_25,
            2.50f to R.drawable.ic_speed_2_5,
            2.75f to R.drawable.ic_speed_2_75,
            3.00f to R.drawable.ic_speed_3_0,
        )
        val best = candidates.minByOrNull { kotlin.math.abs(it.first - speed) }
        return if (best != null && kotlin.math.abs(best.first - speed) <= 0.04f) {
            best.second
        } else {
            R.drawable.ic_playback_speed
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaSession
    }

    private fun enqueueUpdatePlayState() {
        updatePlayStateHandler.removeCallbacks(updatePlayStateRunnable)
        updatePlayStateHandler.postDelayed(updatePlayStateRunnable, 60 * 1000L)
    }

    private fun rememberPlayedNow() {
        PlaybackStatePrefs.savePlayedAt(this, getEpisodeId() ?: return)
    }

    private fun updatePlayState() {
        val origin = getOrigin() ?: return
        val episodeId = getEpisodeId() ?: return
        val audioUrl = getAudioUrl() ?: return
        val currentPosition = mediaSession?.player?.currentPosition ?: return
        val duration = mediaSession?.player?.duration ?: return

        if (duration < 1000) return

        val state = (currentPosition / 1000).toInt()
        val remainingSeconds = (duration / 1000) - (currentPosition / 1000)
        val isPlayed = remainingSeconds * 1000L < app.hushpod.local.LocalAudio.nearEndMs(origin)

        scope.launch(Dispatchers.IO) {
            db.withTransaction {
                if (isPlayed) {
                    db.podcastEpisodePlayStates().savePlayed(
                        episodeId = episodeId,
                        played = true
                    )
                }
                db.podcastEpisodePlayStates().saveState(
                    episodeId = episodeId,
                    state = state.coerceAtLeast(1)
                )
                db.syncActions().addPlayState(
                    origin = origin,
                    episodeId = episodeId,
                    audioUrl = audioUrl,
                    duration = (duration / 1000L).toInt(),
                    state = state,
                    played = isPlayed
                )
            }
            if (isPlayed) {
                app.hushpod.scanner.PlaybackOrchestrator.onEpisodeCompletedGlobally(db, episodeId)
            }
        }
    }

    private fun getOrigin() = mediaSession?.player?.currentMediaItem?.getOrigin()
    private fun getEpisodeId() = mediaSession?.player?.currentMediaItem?.getEpisodeId()
    private fun getAudioUrl() = mediaSession?.player?.currentMediaItem?.getAudioUrl()

    private fun persistQueueFromPlayer() {
        val p = mediaSession?.player ?: return
        if (p.mediaItemCount > 0) {
            hasLoadedPlaylist = true
        }
        if (!hasLoadedPlaylist) return
        // Source separation: only write to playbackQueue (Up Next) when Up Next is active AND items belong to Up Next!
        if (!PlaybackStatePrefs.isUpNextActive(this)) return
        val allUpNextOrUntagged = (0 until p.mediaItemCount).all { i ->
            val tag = p.getMediaItemAt(i).mediaMetadata.extras?.getString(MediaMetadataExtra.ACTIVE_SOURCE.name)
            tag == null || tag == PlaybackStatePrefs.SOURCE_UP_NEXT
        }
        if (!allUpNextOrUntagged) return
        val currentIdx = p.currentMediaItemIndex
        val upNext = if (p.mediaItemCount > 0 && currentIdx >= 0) {
            (currentIdx + 1 until p.mediaItemCount).mapNotNull { p.getMediaItemAt(it).getEpisodeId() }
        } else {
            emptyList()
        }
        persistQueueJob?.cancel()
        persistQueueJob = scope.launch(Dispatchers.IO) {
            db.playbackQueue().replaceQueue(upNext)
        }
    }

    /** Lets Web Sync read and change Up Next while it's in the player. */
    private val webSyncPlayer = object : app.hushpod.api.sync.websync.WebSyncPlayer {
        /** The player and its Up Next episodes after the current one. Main thread. */
        private fun upNext(): Pair<Player, List<String>>? {
            val p = mediaSession?.player ?: return null
            if (p.mediaItemCount == 0 || !PlaybackStatePrefs.isUpNextActive(this@PlaybackService)) return null
            val items = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
            val allUpNextOrUntagged = items.all {
                val tag = it.mediaMetadata.extras?.getString(MediaMetadataExtra.ACTIVE_SOURCE.name)
                tag == null || tag == PlaybackStatePrefs.SOURCE_UP_NEXT
            }
            if (!allUpNextOrUntagged) return null
            return p to items.drop(p.currentMediaItemIndex + 1).mapNotNull { it.getEpisodeId() }
        }

        override suspend fun currentEpisodeId(): String? = withContext(Dispatchers.Main) {
            mediaSession?.player?.currentMediaItem?.getEpisodeId()
        }

        override suspend fun upNextIds(): List<String>? = withContext(Dispatchers.Main) { upNext()?.second }

        override suspend fun replaceUpNext(
            expected: List<String>,
            ids: List<String>,
            newItems: Map<String, MediaItem>
        ): Boolean = withContext(Dispatchers.Main) {
            val (p, current) = upNext() ?: return@withContext false
            if (current != expected) return@withContext false
            val first = p.currentMediaItemIndex + 1
            val loaded = (first until p.mediaItemCount).map { p.getMediaItemAt(it) }.associateBy { it.getEpisodeId() }
            val playing = p.currentMediaItem?.getEpisodeId()
            val items = ids.filter { it != playing }.mapNotNull { loaded[it] ?: newItems[it] }
            p.replaceMediaItems(first, p.mediaItemCount, items)
            true
        }

        override suspend fun moveIfPaused(episodeId: String, positionMs: Long): Boolean = withContext(Dispatchers.Main) {
            val p = mediaSession?.player ?: return@withContext true
            if (p.currentMediaItem?.getEpisodeId() != episodeId) return@withContext true
            if (p.playWhenReady) return@withContext false
            p.seekTo(positionMs)
            true
        }

        // An episode that has ended still has playWhenReady on.
        private fun Player.isInUse(): Boolean =
            (playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)) ||
                HushCastEngineBridge.waitingForFilteringEpisodeId.value != null || swappingToLocalEpisodeId != null

        override suspend fun isBusy(): Boolean = withContext(Dispatchers.Main) { mediaSession?.player?.isInUse() == true }

        override suspend fun swapPaused(
            expected: String,
            next: MediaItem?,
            positionMs: Long,
            keep: ((positionMs: Long) -> MediaItem)?
        ): Long? = withContext(Dispatchers.Main) {
            val (p, _) = upNext() ?: return@withContext null
            if (p.currentMediaItem?.getEpisodeId() != expected || p.isInUse()) return@withContext null
            val leftAtMs = p.currentPosition
            swappingForWebSync = true
            try {
                swap(p, next, positionMs, keep?.invoke(leftAtMs))
            } finally {
                swappingForWebSync = false
            }
            leftAtMs
        }

        private fun swap(p: Player, next: MediaItem?, positionMs: Long, keep: MediaItem?) {
            p.pause() // or an episode that has ended would make the next one start by itself
            val nextId = next?.getEpisodeId()
            for (i in p.mediaItemCount - 1 downTo 0) {
                if (nextId != null && i != p.currentMediaItemIndex && p.getMediaItemAt(i).getEpisodeId() == nextId) p.removeMediaItem(i)
            }
            val at = p.currentMediaItemIndex
            when {
                next == null && at + 1 < p.mediaItemCount -> {
                    p.seekToNextMediaItem()
                    p.removeMediaItem(at)
                }
                next == null -> {
                    p.stop()
                    p.clearMediaItems()
                }
                keep != null -> {
                    p.addMediaItem(at, next)
                    p.seekTo(at, positionMs)
                    p.replaceMediaItem(at + 1, keep) // this one knows where it was left
                }
                else -> {
                    p.replaceMediaItem(at, next)
                    p.seekTo(at, positionMs)
                }
            }
            if (p.mediaItemCount > 0 && p.playbackState == Player.STATE_IDLE) p.prepare()
        }

        override suspend fun loadIfEmpty(items: List<MediaItem>, positionMs: Long): Boolean = withContext(Dispatchers.Main) {
            val p = mediaSession?.player ?: return@withContext false
            if (p.mediaItemCount > 0 || !PlaybackStatePrefs.isUpNextActive(this@PlaybackService)) return@withContext false
            p.pause()
            p.setMediaItems(items, 0, positionMs)
            p.prepare()
            true
        }
    }

    private val tuneGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var activeTuneBuildJob: kotlinx.coroutines.Deferred<app.hushpod.scanner.ResolvedPlaybackPlaylist?>? = null

    /** A tune whose playlist is built but not loaded yet ([resolved] is null or empty when there's nothing to play). */
    private class PreparedTune(
        val generation: Long,
        val incoming: ActivePlaybackSource,
        val resolved: app.hushpod.scanner.ResolvedPlaybackPlaylist?
    )

    /**
     * The first half of every tune (phone and car): supersedes any tune still building, saves the outgoing
     * channel's playhead and resume episode, and builds the incoming playlist. Main thread.
     * Null when a newer tune started meanwhile (its result must be dropped).
     * @param saveIncomingFirst saves the incoming source before building, so rapid flips and
     *   [tuneAdjacentChannel] advance from the latest pick (the phone's dial).
     */
    private suspend fun prepareTune(
        targetRaw: String,
        specificEpisodeId: String?,
        skipSaveOutgoing: Boolean,
        saveIncomingFirst: Boolean
    ): PreparedTune? {
        val p = mediaSession?.player ?: return null
        val gen = tuneGeneration.incrementAndGet()
        // Cancel any superseded in-flight station build so rapid flips don't stack DB/GC work.
        activeTuneBuildJob?.cancel()
        // The outgoing channel is the one whose item is actually loaded, not the saved pref: the Scanner
        // (and an earlier, superseded tune) save the new source optimistically, so the pref may already
        // name the incoming channel or an intermediate one. Trusting it would skip the resume save, or
        // store this episode as another station's resume episode.
        val loadedTag = p.currentMediaItem?.mediaMetadata?.extras?.getString(MediaMetadataExtra.ACTIVE_SOURCE.name)
        val outgoing = if (!loadedTag.isNullOrBlank()) {
            PlaybackStatePrefs.parseSource(loadedTag)
        } else {
            PlaybackStatePrefs.loadParsedActiveSource(this)
        }
        val incoming = PlaybackStatePrefs.parseSource(targetRaw)

        if (saveIncomingFirst) {
            PlaybackStatePrefs.saveActiveSource(this, incoming.raw)
        }

        // Snapshot outgoing playhead on the player thread and persist off the critical path
        // so SQLite writes never delay switching audio to the incoming station.
        if (!skipSaveOutgoing && outgoing.raw != incoming.raw && p.currentMediaItem != null) {
            val outEpisodeId = p.currentMediaItem?.getEpisodeId()
            val outPositionMs = p.currentPosition
            val outDurationMs = p.duration
            val outPlaybackState = p.playbackState
            scope.launch(Dispatchers.IO) {
                runCatching {
                    app.hushpod.scanner.PlaybackOrchestrator.saveOutgoingPlayerState(
                        context = this@PlaybackService,
                        db = db,
                        outgoingSource = outgoing,
                        currentEpisodeId = outEpisodeId,
                        currentPositionMs = outPositionMs,
                        durationMs = outDurationMs,
                        playbackState = outPlaybackState
                    )
                }
            }
        }

        val buildJob = scope.async(Dispatchers.IO) {
            app.hushpod.scanner.PlaybackOrchestrator.buildPlaylistForSource(
                context = this@PlaybackService,
                db = db,
                settingsRepository = settingsRepository,
                targetSource = incoming,
                specificStartEpisodeId = specificEpisodeId
            )
        }
        activeTuneBuildJob = buildJob
        val resolved = try {
            buildJob.await()
        } catch (_: kotlinx.coroutines.CancellationException) {
            return null
        }

        // Drop superseded tune results so rapid channel flipping never overwrites the latest selection
        if (tuneGeneration.get() != gen) return null
        return PreparedTune(gen, incoming, resolved)
    }

    /** Makes [tune]'s channel the active one: the saved source, its seen time and the car's lists. Main thread. */
    private fun commitTune(tune: PreparedTune) {
        val source = tune.resolved?.source ?: tune.incoming
        PlaybackStatePrefs.saveActiveSource(this, source.raw)
        scope.launch(Dispatchers.IO) {
            settingsRepository.scanner.markChannelSeen(source.raw)
        }
        carCommands?.listsChanged()
    }

    private fun launchPostTuneWork(resolved: app.hushpod.scanner.ResolvedPlaybackPlaylist) {
        resolved.postTuneWork?.let { work ->
            scope.launch(Dispatchers.IO) {
                runCatching { work() }
            }
        }
    }

    /**
     * Tunes the active player session to `"upnext"`, `"station:<id>"`, or `"list:<id>"`, saving the
     * outgoing channel's playhead & resume episode first.
     */
    suspend fun tuneToSource(
        targetRaw: String,
        autoPlay: Boolean = true,
        specificEpisodeId: String? = null,
        skipSaveOutgoing: Boolean = false
    ): Boolean {
        val p = mediaSession?.player ?: return false
        val tune = prepareTune(targetRaw, specificEpisodeId, skipSaveOutgoing, saveIncomingFirst = true)
            ?: return false
        commitTune(tune)
        val resolved = tune.resolved

        if (resolved == null || resolved.mediaItems.isEmpty()) {
            // Nothing to play on the incoming channel. The outgoing episode's place was saved above, so
            // unload it: leaving it loaded showed the new channel's name over the old episode, and Play resumed it
            // under the new channel's filter, speed and hold rules (and saved it as that channel's resume point).
            // The Scanner shows the channel's empty state ("All caught up for today") with its fallback action.
            p.stop()
            p.clearMediaItems()
            return false
        }

        android.util.Log.i(
            "HushCastTune",
            "tuneToSource target=${resolved.source.raw} autoPlay=$autoPlay startIdx=${resolved.startIndex} startPosMs=${resolved.startPositionMs} items=${resolved.mediaItems.size}"
        )
        p.setMediaItems(resolved.mediaItems, resolved.startIndex, resolved.startPositionMs)
        p.playWhenReady = autoPlay
        p.prepare()
        if (autoPlay) {
            p.play()
        }
        launchPostTuneWork(resolved)
        return true
    }

    /**
     * A tune asked for by the car (a station or playlist tile, an episode inside one, a voice request, or
     * resuming): the same work as [tuneToSource] up to the playlist, which Media3 then loads from
     * onSetMediaItems / onPlaybackResumption. The channel's post-tune work (its resume episode, urgent
     * analysis) waits until the player has loaded the playlist. Main thread.
     *
     * Returns null when there's nothing to play: nothing changes then, and the car keeps what it had.
     * Throws [TuneSupersededException] when a newer tune started meanwhile.
     */
    suspend fun tuneForRequest(
        target: ActivePlaybackSource,
        specificEpisodeId: String? = null
    ): app.hushpod.scanner.ResolvedPlaybackPlaylist? {
        val tune = prepareTune(target.raw, specificEpisodeId, skipSaveOutgoing = false, saveIncomingFirst = false)
            ?: throw TuneSupersededException()
        val resolved = tune.resolved?.takeIf { it.mediaItems.isNotEmpty() } ?: return null
        commitTune(tune)
        launchPostTuneWorkOnceLoaded(tune.generation, resolved)
        android.util.Log.i(
            "HushCastTune",
            "tuneForCar target=${resolved.source.raw} startIdx=${resolved.startIndex} startPosMs=${resolved.startPositionMs} items=${resolved.mediaItems.size}"
        )
        return resolved
    }

    /** A car tune that a newer tune replaced before it was loaded. */
    class TuneSupersededException : IllegalStateException("Superseded by a newer tune")

    /**
     * Runs [resolved]'s post-tune work once the player has its first episode loaded (Media3 sets the car's
     * items after the session callback returns them). Skipped when another tune starts first, or when nothing
     * loads within [CAR_TUNE_LOAD_TIMEOUT_MS] (Media3 dropped the request).
     */
    private fun launchPostTuneWorkOnceLoaded(generation: Long, resolved: app.hushpod.scanner.ResolvedPlaybackPlaylist) {
        val work = resolved.postTuneWork ?: return
        val firstId = resolved.mediaItems.getOrNull(resolved.startIndex)?.getEpisodeId() ?: return
        val player = exoPlayer
        // Undispatched: the listener is in place before Media3 can load the items.
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val loaded = kotlinx.coroutines.withTimeoutOrNull(CAR_TUNE_LOAD_TIMEOUT_MS) {
                kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                    val listener = object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            if (!events.contains(Player.EVENT_TIMELINE_CHANGED) || !cont.isActive) return
                            val result = when {
                                tuneGeneration.get() != generation -> false
                                player.currentMediaItem?.getEpisodeId() == firstId -> true
                                else -> return
                            }
                            player.removeListener(this)
                            cont.resumeWith(Result.success(result))
                        }
                    }
                    player.addListener(listener)
                    cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { player.removeListener(listener) } }
                }
            } ?: false
            if (loaded && tuneGeneration.get() == generation) {
                withContext(Dispatchers.IO) { runCatching { work() } }
            }
        }
    }

    suspend fun tuneAdjacentChannel(direction: Int, autoPlay: Boolean = true): Boolean {
        val channels = app.hushpod.scanner.PlaybackOrchestrator.getOrderedDialSources(
            db, settingsRepository, PlaybackStatePrefs.loadActiveSource(this)
        )
        if (channels.size <= 1) return false
        val currentRaw = PlaybackStatePrefs.loadActiveSource(this)
        val currentIdx = channels.indexOfFirst { it.raw == currentRaw }.takeIf { it >= 0 } ?: 0
        val loop = settingsRepository.scanner.loopAroundEnabled.first()
        val rawNext = currentIdx + (if (direction >= 0) 1 else -1)
        val nextIdx = if (loop) {
            ((rawNext % channels.size) + channels.size) % channels.size
        } else {
            rawNext.coerceIn(0, channels.lastIndex)
        }
        if (nextIdx == currentIdx) return false
        return tuneToSource(channels[nextIdx].raw, autoPlay = autoPlay)
    }

    /** Car Next / headset Next while a station or playlist plays: same as Skip episode, no Undo UI. */
    suspend fun dismissCurrentStationEpisode(): Boolean = skipCurrentEpisode() != null

    private val skipTokens = object : LinkedHashMap<String, app.hushpod.scanner.SkipUndoToken>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, app.hushpod.scanner.SkipUndoToken>?): Boolean = size > 8
    }

    /**
     * Skip episode. Station: skipped until the station's next day start (doesn't mark it played), then the
     * next lineup episode is loaded, playing or paused as before. Playlist: moves to the next item (nothing to
     * skip to on the last one).
     * Returns what the UI needs for "Skipped until tomorrow · Undo", or null when nothing was skipped.
     */
    suspend fun skipCurrentEpisode(): app.hushpod.scanner.SkipResult? {
        val p = mediaSession?.player ?: return null
        val parsed = PlaybackStatePrefs.loadParsedActiveSource(this)
        val current = p.currentMediaItem ?: return null
        val epId = current.getEpisodeId() ?: return null
        val curIdx = p.currentMediaItemIndex
        val token = app.hushpod.scanner.SkipUndoToken(
            id = java.util.UUID.randomUUID().toString(),
            episodeId = epId,
            title = current.mediaMetadata.title?.toString().orEmpty(),
            sourceRaw = parsed.raw,
            stationId = (parsed as? ActivePlaybackSource.Station)?.stationId,
            isPlaylist = parsed is ActivePlaybackSource.Playlist,
            mediaItem = current,
            positionMs = p.currentPosition.coerceAtLeast(0L),
            wasPlaying = p.playWhenReady
        )
        when (parsed) {
            is ActivePlaybackSource.Playlist -> {
                if (curIdx !in 0 until (p.mediaItemCount - 1)) return null
                savePositionFor(epId, token.positionMs)
                // Play/pause stays as it was: a skip while paused doesn't start the next episode.
                p.seekToNextMediaItem()
            }
            is ActivePlaybackSource.Station -> {
                // Keep the place so Undo (even after a full re-tune) resumes where the listener was.
                savePositionFor(epId, token.positionMs)
                app.hushpod.scanner.PlaybackOrchestrator.dismissEpisodeFromStation(
                    db = db,
                    stationId = parsed.stationId,
                    episodeId = epId
                )
                carCommands?.listsChanged()
                // Play/pause stays as it was: a skip while paused doesn't start the next episode.
                if (curIdx in 0 until (p.mediaItemCount - 1)) {
                    p.seekToNextMediaItem()
                    p.removeMediaItem(curIdx)
                } else {
                    // Last loaded item: rebuild (next page, rollover or fallback). Nothing left = end of station.
                    tuneToSource(parsed.raw, autoPlay = token.wasPlaying, skipSaveOutgoing = true)
                }
            }
            else -> return null
        }
        skipTokens[token.id] = token
        carCommands?.onEpisodeSkipped(token.id)
        val dayStartHour = token.stationId?.let { id ->
            runCatching { db.stations().getStationSync(id)?.station?.dayStartHour }.getOrNull() ?: 0
        }
        return app.hushpod.scanner.SkipResult(
            tokenId = token.id,
            episodeId = token.episodeId,
            title = token.title,
            stationId = token.stationId,
            isPlaylist = token.isPlaylist,
            dayStartHour = dayStartHour
        )
    }

    /** The episode a "Mark played" is moving away from: its position save counts as finished. Main thread. */
    private var finishingEpisodeId: String? = null

    /**
     * Mark played & play next: the playing episode is marked played, then the next one starts, playing or
     * paused as before. Up Next and playlists go to their next item; a station to its next lineup episode
     * (a rebuild, rollover or fallback when it was the last one loaded). Up Next with nothing after stops.
     * Returns a [app.hushpod.scanner.SkipResult] whose token [undoSkip] takes, to put it back unplayed.
     */
    suspend fun markCurrentPlayedAndNext(): app.hushpod.scanner.SkipResult? {
        val p = mediaSession?.player ?: return null
        val parsed = PlaybackStatePrefs.loadParsedActiveSource(this)
        val current = p.currentMediaItem ?: return null
        val epId = current.getEpisodeId() ?: return null
        val origin = current.getOrigin()
        val audioUrl = current.getAudioUrl()
        val curIdx = p.currentMediaItemIndex
        val positionMs = p.currentPosition.coerceAtLeast(0L)
        val wasPlaying = p.playWhenReady
        val durationSec = p.duration.let { if (it > 0) (it / 1000L).toInt() else 1 }
        // Played first, so a station rebuild below already leaves it out. Same bookkeeping as finishing it,
        // with what the clean-up takes away noted first, so Undo can put it back.
        val token = withContext(Dispatchers.IO) {
            val upNextIndex = db.playbackQueue().getQueueSync().indexOfFirst { it.episodeId == epId }.takeIf { it >= 0 }
            val autoRemoveSpots = db.listItems()._getAutoRemoveListIdsContainingEpisode(epId).mapNotNull { listId ->
                db.listItems().getNullable(listId, epId)?.let { listId to it.position }
            }
            db.withTransaction {
                db.podcastEpisodePlayStates().upsertPlayed(epId, true)
                if (origin != null && audioUrl != null) {
                    db.syncActions().addPlayState(
                        origin = origin,
                        episodeId = epId,
                        audioUrl = audioUrl,
                        duration = durationSec,
                        state = 0,
                        played = true
                    )
                }
            }
            app.hushpod.scanner.PlaybackOrchestrator.onEpisodeCompletedGlobally(db, epId)
            app.hushpod.scanner.SkipUndoToken(
                id = java.util.UUID.randomUUID().toString(),
                episodeId = epId,
                title = current.mediaMetadata.title?.toString().orEmpty(),
                sourceRaw = parsed.raw,
                stationId = (parsed as? ActivePlaybackSource.Station)?.stationId,
                isPlaylist = parsed is ActivePlaybackSource.Playlist,
                mediaItem = current,
                positionMs = positionMs,
                wasPlaying = wasPlaying,
                markedPlayed = true,
                upNextIndex = upNextIndex,
                autoRemoveSpots = autoRemoveSpots
            )
        }
        // The player may have moved on by itself while that ran.
        if (p.currentMediaItem?.getEpisodeId() != epId) return null
        finishingEpisodeId = epId
        try {
            val hasNext = curIdx in 0 until (p.mediaItemCount - 1)
            when {
                hasNext -> {
                    p.seekToNextMediaItem()
                    // Up Next and stations drop the finished item; a playlist keeps its items, like a skip does.
                    if (parsed !is ActivePlaybackSource.Playlist) p.removeMediaItem(curIdx)
                }
                parsed is ActivePlaybackSource.Station || parsed is ActivePlaybackSource.Playlist ->
                    tuneToSource(parsed.raw, autoPlay = token.wasPlaying, skipSaveOutgoing = true)
                playNextPartOfBook(epId, play = token.wasPlaying) -> Unit
                else -> {
                    p.stop()
                    p.clearMediaItems()
                }
            }
        } finally {
            finishingEpisodeId = null
        }
        carCommands?.listsChanged()
        skipTokens[token.id] = token
        return app.hushpod.scanner.SkipResult(
            tokenId = token.id,
            episodeId = token.episodeId,
            title = token.title,
            stationId = token.stationId,
            isPlaylist = token.isPlaylist,
            dayStartHour = null
        )
    }

    /**
     * Undo a skip: the episode goes back on air at the same position, and play/pause returns to what it
     * was before the skip (a skip from pause doesn't leave the player playing after Undo). A "Mark played"
     * token also makes the episode unplayed again.
     */
    suspend fun undoSkip(tokenId: String): Boolean {
        val t = skipTokens.remove(tokenId) ?: return false
        carCommands?.onEpisodeSkipUndone(tokenId)
        val p = mediaSession?.player ?: return false
        if (t.markedPlayed) {
            withContext(Dispatchers.IO) {
                db.podcastEpisodePlayStates().upsertPlayed(t.episodeId, false)
                val origin = t.mediaItem.getOrigin()
                val audioUrl = t.mediaItem.getAudioUrl()
                val posSec = (t.positionMs / 1000L).toInt()
                if (posSec > 0) db.podcastEpisodePlayStates().saveState(t.episodeId, posSec)
                if (origin != null && audioUrl != null) {
                    db.syncActions().addPlayState(
                        origin = origin,
                        episodeId = t.episodeId,
                        audioUrl = audioUrl,
                        duration = posSec,
                        state = posSec,
                        played = false
                    )
                }
                t.stationId?.let { db.stations().setResumeEpisodeId(it, t.episodeId) }
                t.upNextIndex?.let { idx ->
                    val ids = db.playbackQueue().getQueueSync().map { it.episodeId }.toMutableList()
                    if (t.episodeId !in ids) {
                        ids.add(idx.coerceAtMost(ids.size), t.episodeId)
                        db.playbackQueue().replaceQueue(ids)
                    }
                }
                for ((listId, position) in t.autoRemoveSpots) {
                    if (db.listItems().getNullable(listId, t.episodeId) != null) continue
                    val end = db.listItems().getNextPosition(listId) ?: 0
                    val itemId = db.listItems().addListItemAndRefreshItemCount(listId, t.episodeId, false, end)
                    if (position < end) db.listItems().moveAndReindex(listId, itemId, end, position)
                }
            }
            app.hushpod.scanner.LineupRefreshBus.invalidate()
        } else {
            t.stationId?.let { stId ->
                withContext(Dispatchers.IO) {
                    app.hushpod.scanner.PlaybackOrchestrator.restoreDismissedEpisode(db, stId, t.episodeId)
                    db.stations().setResumeEpisodeId(stId, t.episodeId)
                }
            }
        }
        val activeRaw = PlaybackStatePrefs.loadActiveSource(this)
        val loadedRaw = p.currentMediaItem?.mediaMetadata?.extras?.getString(MediaMetadataExtra.ACTIVE_SOURCE.name)
        // Up Next items may carry no source tag, and an Up Next that ran out has no item at all.
        val isUpNext = PlaybackStatePrefs.parseSource(t.sourceRaw) is ActivePlaybackSource.UpNext
        val stillOnSource = activeRaw == t.sourceRaw &&
            (loadedRaw == t.sourceRaw || (isUpNext && (loadedRaw == null || p.mediaItemCount == 0)))
        if (stillOnSource) {
            val existingIdx = (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).getEpisodeId() == t.episodeId }
            val targetIdx = if (existingIdx != null && t.isPlaylist) {
                existingIdx
            } else {
                if (existingIdx != null) p.removeMediaItem(existingIdx)
                val insertAt = p.currentMediaItemIndex.coerceAtLeast(0)
                p.addMediaItem(insertAt, t.mediaItem)
                insertAt
            }
            p.seekTo(targetIdx, t.positionMs)
            p.prepare()
            p.playWhenReady = t.wasPlaying
        } else {
            // The skip rolled over, fell back or ended the station: tune back to it, starting at that episode.
            tuneToSource(t.sourceRaw, autoPlay = t.wasPlaying, specificEpisodeId = t.episodeId)
        }
        carCommands?.listsChanged()
        return true
    }

    private suspend fun savePositionFor(episodeId: String, positionMs: Long) {
        if (positionMs <= 0L) return
        withContext(Dispatchers.IO) {
            db.podcastEpisodePlayStates().initStateIgnore(episodeId)
            db.podcastEpisodePlayStates().saveState(episodeId, (positionMs / 1000L).toInt().coerceAtLeast(1))
        }
    }

    /**
     * Rebuilds the playing station's (or playlist's) lineup and replaces only the items AFTER the current
     * one, so dismissals, restores, detours, edits, new drops and episodes played elsewhere reach what plays next
     * without restarting, rebuffering or rewinding the current episode.
     */
    suspend fun refreshActiveLineup() {
        val p = mediaSession?.player ?: return
        val current = p.currentMediaItem ?: return
        val currentId = current.getEpisodeId() ?: return
        val loadedRaw = current.mediaMetadata.extras?.getString(MediaMetadataExtra.ACTIVE_SOURCE.name) ?: return
        val activeRaw = PlaybackStatePrefs.loadActiveSource(this)
        if (loadedRaw != activeRaw) return
        val src = PlaybackStatePrefs.parseSource(activeRaw)
        if (src !is ActivePlaybackSource.Station && src !is ActivePlaybackSource.Playlist) return
        val gen = tuneGeneration.get()
        val resolved = runCatching {
            app.hushpod.scanner.PlaybackOrchestrator.buildPlaylistForSource(
                context = this,
                db = db,
                settingsRepository = settingsRepository,
                targetSource = src,
                specificStartEpisodeId = currentId
            )
        }.getOrNull() ?: return
        // A tune or an advance happened while building: that path owns the player now.
        if (tuneGeneration.get() != gen || resolved.source.raw != src.raw) return
        if (p.currentMediaItem?.getEpisodeId() != currentId) return
        val upcoming = resolved.mediaItems.filter { it.getEpisodeId() != currentId }
        val curIdx = p.currentMediaItemIndex
        val oldIds = ((curIdx + 1) until p.mediaItemCount).map { p.getMediaItemAt(it).getEpisodeId() }
        val newIds = upcoming.map { it.getEpisodeId() }
        if (oldIds == newIds) return
        p.replaceMediaItems(curIdx + 1, p.mediaItemCount, upcoming)
    }

    /** Lineup-relevant station state, without the resume pointer and timestamps every episode start rewrites. */
    private fun stationLineupKey(d: app.hushpod.api.db.model.StationWithDetails): Any =
        d.copy(station = d.station.copy(resumeEpisodeId = null, updatedAt = 0L))

    /** Names the queue after what's playing (the station, the playlist or Up Next): the car's queue screen shows it. */
    @kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun startQueueTitleObserver() {
        scope.launch {
            PlaybackStatePrefs.activeSourceFlow
                .map { PlaybackStatePrefs.parseSource(it) }
                .distinctUntilChanged()
                .flatMapLatest { src ->
                    when (src) {
                        is ActivePlaybackSource.Station -> db.stations().observeStation(src.stationId).map { it?.station?.name }
                        is ActivePlaybackSource.Playlist -> db.lists().get(src.listId).map { list ->
                            list?.systemList()?.label?.let { getString(it) } ?: list?.name
                        }
                        is ActivePlaybackSource.UpNext -> flowOf(getString(R.string.scanner_channel_up_next))
                    }
                }
                .distinctUntilChanged()
                .collect { title ->
                    exoPlayer.playlistMetadata = androidx.media3.common.MediaMetadata.Builder().setTitle(title).build()
                }
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun startLineupRefreshObserver() {
        scope.launch {
            PlaybackStatePrefs.activeSourceFlow
                .map { PlaybackStatePrefs.parseSource(it) }
                .distinctUntilChanged()
                .flatMapLatest { src ->
                    val dataChanges: kotlinx.coroutines.flow.Flow<Unit> = when (src) {
                        is ActivePlaybackSource.Station -> db.stations().observeStation(src.stationId)
                            .map { d -> d?.let(::stationLineupKey) }
                            .distinctUntilChanged()
                            .drop(1)
                            .map { }
                        is ActivePlaybackSource.Playlist -> db.listItems().observeAll(src.listId)
                            .map { items -> items.size to items.hashCode() }
                            .distinctUntilChanged()
                            .drop(1)
                            .map { }
                        else -> emptyFlow()
                    }
                    if (src is ActivePlaybackSource.UpNext) emptyFlow() else merge(dataChanges, app.hushpod.scanner.LineupRefreshBus.events)
                }
                .debounce(400L)
                .collect { runCatching { refreshActiveLineup() } }
        }
    }

    private fun onEpisodeStarted(mediaItem: MediaItem?) {
        val origin = mediaItem?.getOrigin() ?: return
        val episodeId = mediaItem.getEpisodeId() ?: return

        PlaybackStatePrefs.saveLastPlayingEpisodeId(this, episodeId)
        val parsedSource = PlaybackStatePrefs.loadParsedActiveSource(this)
        // A part that came up in Up Next starts the book's place when there is none, and never moves it.
        if (parsedSource is ActivePlaybackSource.UpNext && app.hushpod.local.LocalAudio.isLocal(episodeId) &&
            PlaybackStatePrefs.loadBookPlace(this) == null
        ) {
            PlaybackStatePrefs.saveBookPlace(this, episodeId)
        }
        if (parsedSource is ActivePlaybackSource.Station) {
            scope.launch(Dispatchers.IO) {
                db.stations().setResumeEpisodeId(parsedSource.stationId, episodeId)
            }
        } else if (parsedSource is ActivePlaybackSource.Playlist) {
            scope.launch(Dispatchers.IO) {
                db.lists().setResumeEpisodeId(parsedSource.listId, episodeId)
            }
        }

        mediaItem.getResumeAt()?.let { resumeAt ->
            val player = mediaSession?.player
            if (player != null && player.currentPosition <= 3000L) {
                player.seekTo(resumeAt)
            }
        }

        NewPodcastEpisodeNotification.cancel(applicationContext, episodeId)
        loadHushCastForEpisode(episodeId, origin)

        if (lastStartedEpisodeId == episodeId) return
        lastStartedEpisodeId = episodeId
        prepareChannelEpisodes(episodeId, origin)

        val player = mediaSession?.player
        scope.launch(Dispatchers.IO) {
            val episode = db.podcastEpisodes().getSyncNullable(episodeId)?.episode
            if (episode != null && episode.new) {
                db.podcastEpisodes().unnewAndUpdateNewEpisodesCount(origin, episodeId)
            }

            val podcast = db.podcasts().getSync(origin)
            currentSkipEndingValue = podcast?.skipEnding ?: 0

            if (podcast != null && podcast.skipBeginning > 0) {
                withContext(Dispatchers.Main) {
                    if (player != null && player.currentPosition <= 3000L) {
                        player.seekTo(podcast.skipBeginning * 1000L)
                    }
                    schedulePositionCallbacks()
                }
            }

            val isPlaying = withContext(Dispatchers.Main) { player?.isPlaying == true }
            if (isPlaying) {
                recordEpisodeHistory(origin, episodeId)
            }
        }
    }

    private fun recordEpisodeHistory(origin: String, episodeId: String) {
        scope.launch(Dispatchers.IO) {
            db.podcastHistory().recordPlay(origin = origin, episodeId = episodeId)
        }
    }

    private var filteringWaitJob: Job? = null
    private var checkedBoundaryMonitorJob: Job? = null
    private var pausingForFiltering: Boolean = false

    private fun cancelFilteringWait() {
        filteringWaitJob?.cancel()
        filteringWaitJob = null
        checkedBoundaryMonitorJob?.cancel()
        checkedBoundaryMonitorJob = null
        HushCastEngineBridge.waitingForFilteringEpisodeId.value = null
        HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
        HushCastEngineBridge.waitingForWifiFlow.value = false
        HushCastEngineBridge.checkedAudioCeilingMs = -1L
        app.hushpod.local.LocalFilter.dismissHeld()
    }

    /**
     * 4-Part `hold_until_clean` playback gate:
     * 1. Words: play only within checked audio (`processedUpToMs`), pause within 2s of boundary, clamp forward seeks.
     * 2. Sponsors: if effective `adPolicy != OFF` under strict station `hold_until_clean`, hold until `ReadinessBadge.READY`.
     * 3. Station skip: when on a station with `hold_until_clean`, if current item isn't ready or has an error and a later
     *    item in the lineup IS ready, jump to that ready item immediately; only hold with `"On air · Checking audio…"`
     *    when 0 candidates are ready.
     * 4. Errors: under strict station `hold_until_clean`, errors NEVER play unchecked audio.
     */
    private fun maybeHoldPlaybackForFiltering(
        episodeId: String?,
        positionMs: Long,
        /** Stopped a moment ago to get here, so it goes on by itself as soon as it can. */
        alreadyPaused: Boolean = false,
        skippedAhead: Boolean = false
    ) {
        if (episodeId.isNullOrBlank()) return
        val player = mediaSession?.player ?: return
        if (!player.playWhenReady && !alreadyPaused) return
        fun goOn() {
            if (alreadyPaused && currentPlayerEpisodeId == episodeId) player.play()
        }

        filteringWaitJob?.cancel()
        filteringWaitJob = scope.launch {
            val origin = player.currentMediaItem?.getOrigin().orEmpty()
            val policy = withContext(Dispatchers.IO) { resolveCurrentAudioPolicy(episodeId, origin) }
            val parsedSource = PlaybackStatePrefs.loadParsedActiveSource(this@PlaybackService)
            val isFolderFile = app.hushpod.local.LocalAudio.isLocal(episodeId)
            // A book that's bleeped always waits for its words, but only a station set to wait moves on to another show.
            val isStrictStationHold = parsedSource is ActivePlaybackSource.Station && policy.holdUntilClean &&
                (!isFolderFile || withContext(Dispatchers.IO) {
                    db.stations().getStationSync(parsedSource.stationId)?.station?.holdUntilClean == true
                })

            if (!policy.holdUntilClean || !policy.isAnyProtectionActive) {
                HushCastEngineBridge.checkedAudioCeilingMs = -1L
                HushCastEngineBridge.waitingForFilteringEpisodeId.value = null
                HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                goOn()
                return@launch
            }
            if (isFolderFile) withContext(Dispatchers.IO) {
                app.hushpod.local.LocalFilter.restoreProgress(this@PlaybackService, episodeId)
            }

            val wordProt = policy.wordMutingEnabled
            val sponsorProt = policy.adPolicy == AdPolicyMode.AUTO_SKIP

            val autoMuteDao = autoMuteDb.dao()
            val status = withContext(Dispatchers.IO) { autoMuteDao.getStatus(episodeId) }
            val hasError = !status?.errorMessage.isNullOrBlank()
            val isFullyReady = status?.badge == app.hushpod.automute.dsp.ReadinessBadge.READY.name
            val isWordReady = isFullyReady || status?.badge == app.hushpod.automute.dsp.ReadinessBadge.WORD_MUTE_READY.name

            if (isFullyReady) {
                HushCastEngineBridge.checkedAudioCeilingMs = -1L
                HushCastEngineBridge.waitingForFilteringEpisodeId.value = null
                HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                goOn()
                return@launch
            }

            // Can we play immediately within progressive word-checked audio (when sponsor hold isn't blocking)?
            val sponsorRequiresFullReady = sponsorProt
            val processedNow = app.hushpod.automute.pipeline.AutoMuteAnalyzer.processedUpToMsByEpisode.value[episodeId] ?: 0L
            val neededMs = positionMs + 5_000L

            if (!hasError && !sponsorRequiresFullReady && (isWordReady || (wordProt && processedNow >= neededMs))) {
                HushCastEngineBridge.waitingForFilteringEpisodeId.value = null
                HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                if (!isWordReady) {
                    HushCastEngineBridge.checkedAudioCeilingMs = processedNow
                    startCheckedBoundaryMonitor(episodeId)
                } else {
                    HushCastEngineBridge.checkedAudioCeilingMs = -1L
                }
                goOn()
                return@launch
            }

            // Current candidate cannot play unchecked audio yet.
            // Part 3: If on a station with hold_until_clean, check if a later candidate in the player timeline is already ready!
            if (isStrictStationHold && player.mediaItemCount > 1) {
                val curIdx = player.currentMediaItemIndex.coerceAtLeast(0)
                // Snapshot MediaItems on Main thread before entering Dispatchers.IO!
                val upcomingItems = ((curIdx + 1) until player.mediaItemCount).mapNotNull { idx ->
                    val item = player.getMediaItemAt(idx)
                    item.getEpisodeId()?.let { id -> Triple(idx, id, item.getResumeAt() ?: 0L) }
                }
                val readyNextIdx = withContext(Dispatchers.IO) {
                    // F4: only the upcoming items' rows, not the whole status table.
                    val statuses = HashMap<String, app.hushpod.automute.storage.EpisodeAnalysisStatusEntity>()
                    for (chunk in upcomingItems.map { it.second }.distinct().chunked(500)) {
                        autoMuteDao.getStatusesForEpisodes(chunk).associateByTo(statuses) { it.episodeId }
                    }
                    val procMap = app.hushpod.automute.pipeline.AutoMuteAnalyzer.processedUpToMsByEpisode.value
                    upcomingItems.firstOrNull { (_, nextId, resumeMs) ->
                        val st = statuses[nextId]
                        if (!st?.errorMessage.isNullOrBlank()) return@firstOrNull false
                        val badge = st?.badge?.let { runCatching { app.hushpod.automute.dsp.ReadinessBadge.valueOf(it) }.getOrNull() }
                            ?: app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED
                        if (sponsorProt && !app.hushpod.local.LocalAudio.isLocal(nextId)) {
                            badge == app.hushpod.automute.dsp.ReadinessBadge.READY
                        } else {
                            badge == app.hushpod.automute.dsp.ReadinessBadge.READY ||
                                badge == app.hushpod.automute.dsp.ReadinessBadge.WORD_MUTE_READY ||
                                (procMap[nextId] ?: 0L) >= (resumeMs + 5_000L)
                        }
                    }?.first
                }
                if (readyNextIdx != null) {
                    // Kick off analysis for the skipped unready item so we can return to it later
                    withContext(Dispatchers.IO) {
                        db.podcastEpisodes().getSyncNullable(episodeId)?.let { b ->
                            app.hushpod.scanner.PlaybackOrchestrator.kickOffUrgentCleanAudio(
                                this@PlaybackService, db, b, HushCastEngineBridge.defaultActionMode,
                                stationId = (parsedSource as? ActivePlaybackSource.Station)?.stationId
                            )
                        }
                    }
                    player.moveMediaItem(readyNextIdx, curIdx)
                    player.seekToDefaultPosition(curIdx)
                    player.prepare()
                    player.play()
                    return@launch
                }
            }

            // 0 ready candidates (or non-station hold): pause and wait until checked!
            withContext(Dispatchers.IO) {
                db.podcastEpisodes().getSyncNullable(episodeId)?.let { b ->
                    app.hushpod.scanner.PlaybackOrchestrator.kickOffUrgentCleanAudio(
                        this@PlaybackService, db, b, HushCastEngineBridge.defaultActionMode,
                        stationId = (parsedSource as? ActivePlaybackSource.Station)?.stationId
                    )
                }
            }
            val heldSinceMs = android.os.SystemClock.elapsedRealtime()
            HushCastEngineBridge.checkedAudioCeilingMs = processedNow.coerceAtLeast(0L)
            if (player.playWhenReady) {
                pausingForFiltering = true
                player.pause()
            }
            HushCastEngineBridge.waitingForFilteringEpisodeId.value = episodeId
            if (isFolderFile) {
                // A book says what's wrong in a question of its own, and has nothing to download.
                app.hushpod.local.LocalFilter.onHeld(this@PlaybackService, episodeId, positionMs, skippedAhead)
                    ?.let { carCommands?.showHeld(app.hushpod.local.HeldNotice.title(this@PlaybackService, it)) }
            } else {
                HushCastEngineBridge.waitingForFilteringErrorFlow.value = app.hushpod.ui.hushcast.filterErrorText(this@PlaybackService, status)
                // Say so when the check can't start because the download waits for Wi-Fi.
                HushCastEngineBridge.waitingForWifiFlow.value = withContext(Dispatchers.IO) { isDownloadWaitingForWifi(episodeId) }
            }

            // Part 4: Under hold_until_clean, an error NEVER unlocks unchecked playback (stays paused).
            // On a station, a LATER episode that becomes ready while we wait plays instead ("plays the next
            // ready episode"); the waiting one keeps being checked and comes back in the lineup.
            var jumpToIdx: Int? = null
            kotlinx.coroutines.flow.combine(
                autoMuteDao.observeStatus(episodeId),
                app.hushpod.automute.pipeline.AutoMuteAnalyzer.processedUpToMsByEpisode,
                if (isStrictStationHold) autoMuteDb.statusMapFlow else flowOf(emptyMap())
            ) { st, processedMap, allStatuses ->
                val badge = st?.badge
                val errMsg = app.hushpod.ui.hushcast.filterErrorText(this@PlaybackService, st)
                if (!isFolderFile) HushCastEngineBridge.waitingForFilteringErrorFlow.value = errMsg
                val err = errMsg != null
                val procMs = processedMap[episodeId] ?: 0L
                val fullyCleared = badge == app.hushpod.automute.dsp.ReadinessBadge.READY.name ||
                    (!sponsorRequiresFullReady && badge == app.hushpod.automute.dsp.ReadinessBadge.WORD_MUTE_READY.name)
                HushCastEngineBridge.checkedAudioCeilingMs = if (fullyCleared) -1L else procMs
                val selfReady = when {
                    err -> false
                    sponsorRequiresFullReady -> badge == app.hushpod.automute.dsp.ReadinessBadge.READY.name
                    else -> fullyCleared || procMs >= neededMs
                }
                if (!selfReady && isStrictStationHold && currentPlayerEpisodeId == episodeId) {
                    val curIdx = player.currentMediaItemIndex.coerceAtLeast(0)
                    jumpToIdx = ((curIdx + 1) until player.mediaItemCount).firstOrNull { idx ->
                        val item = player.getMediaItemAt(idx)
                        val nextId = item.getEpisodeId() ?: return@firstOrNull false
                        val ns = allStatuses[nextId]
                        if (!ns?.errorMessage.isNullOrBlank()) return@firstOrNull false
                        val nb = ns?.badge
                        if (sponsorProt && !app.hushpod.local.LocalAudio.isLocal(nextId)) {
                            nb == app.hushpod.automute.dsp.ReadinessBadge.READY.name
                        } else {
                            nb == app.hushpod.automute.dsp.ReadinessBadge.READY.name ||
                                nb == app.hushpod.automute.dsp.ReadinessBadge.WORD_MUTE_READY.name ||
                                (processedMap[nextId] ?: 0L) >= ((item.getResumeAt() ?: 0L) + 5_000L)
                        }
                    }
                }
                selfReady || jumpToIdx != null
            }.first { it }

            HushCastEngineBridge.waitingForFilteringEpisodeId.value = null
            HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
            HushCastEngineBridge.waitingForWifiFlow.value = false
            app.hushpod.local.LocalFilter.dismissHeld()
            if (currentPlayerEpisodeId == episodeId) {
                val jump = jumpToIdx
                val waitedMs = android.os.SystemClock.elapsedRealtime() - heldSinceMs
                if (!playsOnAfterWaiting(waitedMs, isFolderFile = isFolderFile, wasPlaying = alreadyPaused)) {
                    // Ready now, for whenever the listener presses play.
                } else if (jump != null && jump < player.mediaItemCount) {
                    val curIdx = player.currentMediaItemIndex.coerceAtLeast(0)
                    player.moveMediaItem(jump, curIdx)
                    player.seekToDefaultPosition(curIdx)
                    player.prepare()
                    player.play()
                } else {
                    startCheckedBoundaryMonitor(episodeId)
                    player.play()
                }
            }
        }
    }

    /** Bleeping turned on while a part plays: it goes on as recorded, and bleeps start once they're a minute ahead. */
    private fun watchPartUntilFiltered() {
        scope.launch {
            combine(
                app.hushpod.local.LocalFilter.originalUntilReady.flatMapLatest { id ->
                    if (id == null) flowOf(null) else autoMuteDb.dao().observeStatus(id).map { id to it?.badge }
                },
                app.hushpod.automute.pipeline.AutoMuteAnalyzer.processedUpToMsByEpisode
            ) { part, filtered -> part to filtered }.collect { (part, filtered) ->
                val (id, badge) = part ?: return@collect
                val position = mediaSession?.player?.takeIf { currentPlayerEpisodeId == id }?.currentPosition ?: return@collect
                if (badge == app.hushpod.automute.dsp.ReadinessBadge.WORD_MUTE_READY.name || (filtered[id] ?: 0L) > position + 60_000L) {
                    app.hushpod.local.LocalFilter.wordsCaughtUp(id)
                }
            }
        }
    }

    /** True when [episodeId] isn't downloaded and the user's download setting holds downloads for Wi-Fi now. */
    private suspend fun isDownloadWaitingForWifi(episodeId: String): Boolean {
        val dl = db.podcastEpisodeDownloads().getSync(episodeId)
        if (dl?.state == app.hushpod.api.db.model.PodcastEpisodeDownloadState.DOWNLOADED.value) return false
        if (settingsRepository.behavior.downloadMetered.first()) return false
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }

    /**
     * Part 1 of `hold_until_clean`: while an episode is playing progressively ahead of full completion,
     * monitors playback every 500ms so if the playhead catches within 2s of `processedUpToMs`, it pauses
     * immediately on Main and resumes automatically once the next chunk finishes.
     */
    private fun startCheckedBoundaryMonitor(episodeId: String) {
        checkedBoundaryMonitorJob?.cancel()
        checkedBoundaryMonitorJob = scope.launch {
            val dao = autoMuteDb.dao()
            while (currentPlayerEpisodeId == episodeId) {
                val st = withContext(Dispatchers.IO) { dao.getStatus(episodeId) }
                if (st?.badge == app.hushpod.automute.dsp.ReadinessBadge.READY.name ||
                    st?.badge == app.hushpod.automute.dsp.ReadinessBadge.WORD_MUTE_READY.name
                ) {
                    HushCastEngineBridge.checkedAudioCeilingMs = -1L
                    break
                }
                val ceiling = app.hushpod.automute.pipeline.AutoMuteAnalyzer.processedUpToMsByEpisode.value[episodeId] ?: 0L
                HushCastEngineBridge.checkedAudioCeilingMs = ceiling
                val p = mediaSession?.player
                val speed = p?.playbackParameters?.speed?.coerceAtLeast(1f) ?: 1f
                val guardMarginMs = (2_000L * speed).toLong()
                if (p != null && p.isPlaying && ceiling < Long.MAX_VALUE && p.currentPosition >= (ceiling - guardMarginMs).coerceAtLeast(0L)) {
                    pausingForFiltering = true
                    p.pause()
                    HushCastEngineBridge.waitingForFilteringEpisodeId.value = episodeId
                    maybeHoldPlaybackForFiltering(episodeId, p.currentPosition, alreadyPaused = true)
                    break
                }
                kotlinx.coroutines.delay(500L)
            }
        }
    }

    /** A book can be skipped to anywhere, also past what's filtered, where it stops and asks. */
    private fun onSeekInBook(position: Player.PositionInfo) {
        val player = mediaSession?.player ?: return
        val episodeId = position.mediaItem?.getEpisodeId() ?: return
        if (!app.hushpod.local.LocalAudio.isLocal(episodeId) || episodeId != currentPlayerEpisodeId) return
        val ceiling = HushCastEngineBridge.checkedAudioCeilingMs
        val waiting = HushCastEngineBridge.waitingForFilteringEpisodeId.value == episodeId
        val past = ceiling >= 0L && position.positionMs + 5_000L > ceiling
        if (!waiting && !(past && player.playWhenReady)) return
        if (player.playWhenReady) {
            pausingForFiltering = true
            player.pause()
        }
        maybeHoldPlaybackForFiltering(episodeId, position.positionMs, alreadyPaused = true, skippedAhead = past)
    }

    private fun registerPlayStateListener() {
        watchPartUntilFiltered()
        mediaSession?.player?.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) {
                    pausingForFiltering = false
                    val p = mediaSession?.player
                    preparePickedUpEpisodes()
                    maybeHoldPlaybackForFiltering(p?.currentMediaItem?.getEpisodeId(), p?.currentPosition ?: 0L)
                } else if (pausingForFiltering) {
                    pausingForFiltering = false
                } else {
                    cancelFilteringWait()
                }
                super.onPlayWhenReadyChanged(playWhenReady, reason)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val epId = mediaItem?.getEpisodeId()
                val isLocalSwap = swappingToLocalEpisodeId != null && epId == swappingToLocalEpisodeId
                if (!isLocalSwap) {
                    cancelFilteringWait()
                }
                currentPlayerEpisodeId = epId
                PlaybackStatePrefs.saveLastPlayingEpisodeId(this@PlaybackService, currentPlayerEpisodeId)
                persistQueueFromPlayer()
                if (!isLocalSwap) {
                    HushCastEngineBridge.clearPendingUndo()
                    speedItemKey.value = SpeedItemKey(mediaItem?.getOrigin(), epId)
                    app.hushpod.local.LocalFilter.onPlaying(this@PlaybackService, epId, mediaSession?.player?.isPlaying == true)
                    onEpisodeStarted(mediaItem)
                    if (mediaSession?.player?.isPlaying == true) rememberPlayedNow()
                }
                mediaSession?.let { session ->
                    onUpdateNotification(session, session.player.playWhenReady)
                    if (session.player.playWhenReady) {
                        preparePickedUpEpisodes()
                        maybeHoldPlaybackForFiltering(epId, session.player.currentPosition)
                    }
                }
                super.onMediaItemTransition(mediaItem, reason)
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                currentPlayerEpisodeId = mediaSession?.player?.currentMediaItem?.getEpisodeId()
                persistQueueFromPlayer()
                super.onTimelineChanged(timeline, reason)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                val prevItem = oldPosition.mediaItem
                val isLocalSwap = swappingToLocalEpisodeId != null &&
                    prevItem?.getEpisodeId() == swappingToLocalEpisodeId &&
                    newPosition.mediaItem?.getEpisodeId() == swappingToLocalEpisodeId
                if (!isLocalSwap && !swappingForWebSync && prevItem != null && prevItem != newPosition.mediaItem) {
                    val prevOrigin = prevItem.getOrigin()
                    val prevEpisodeId = prevItem.getEpisodeId()
                    val prevAudioUrl = prevItem.getAudioUrl()
                    // A "Mark played" advance finishes the episode too, so this save doesn't undo it.
                    val isAutoFinish = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
                        (prevEpisodeId != null && prevEpisodeId == finishingEpisodeId)
                    val prevPosSec = (oldPosition.positionMs / 1000L).toInt().coerceAtLeast(1)
                    if (prevOrigin != null && prevEpisodeId != null && prevAudioUrl != null && oldPosition.positionMs >= 1000L) {
                        scope.launch(Dispatchers.IO) {
                            db.withTransaction {
                                if (isAutoFinish) {
                                    db.podcastEpisodePlayStates().savePlayed(prevEpisodeId, true)
                                }
                                db.podcastEpisodePlayStates().saveState(prevEpisodeId, prevPosSec)
                                db.syncActions().addPlayState(
                                    origin = prevOrigin,
                                    episodeId = prevEpisodeId,
                                    audioUrl = prevAudioUrl,
                                    duration = prevPosSec,
                                    state = prevPosSec,
                                    played = isAutoFinish
                                )
                            }
                            if (isAutoFinish) {
                                app.hushpod.scanner.PlaybackOrchestrator.onEpisodeCompletedGlobally(db, prevEpisodeId)
                            }
                        }
                    }
                }
                if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT ||
                    reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                ) {
                    checkActiveSkipsNow()
                }
                if (reason == Player.DISCONTINUITY_REASON_SEEK) onSeekInBook(newPosition)
                super.onPositionDiscontinuity(oldPosition, newPosition, reason)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val dur = exoPlayer.duration
                    val epId = getEpisodeId()
                    if (dur > 1000L && epId != null) {
                        scope.launch(Dispatchers.IO) {
                            db.podcastEpisodes().updateDuration(epId, (dur / 1000L).toInt())
                        }
                        if (exoPlayer.playWhenReady) {
                            updatePlayState()
                        }
                    }
                    checkActiveSkipsNow()
                    schedulePositionCallbacks()
                } else if (playbackState == Player.STATE_ENDED) {
                    val endedEpisodeId = getEpisodeId()
                    val durationSec = exoPlayer.duration.let { if (it > 0) (it / 1000L).toInt() else 1 }
                    val origin = getOrigin()
                    val audioUrl = getAudioUrl()
                    scope.launch {
                        if (endedEpisodeId != null) {
                            withContext(Dispatchers.IO) {
                                db.withTransaction {
                                    db.podcastEpisodePlayStates().savePlayed(episodeId = endedEpisodeId, played = true)
                                    if (origin != null && audioUrl != null) {
                                        db.syncActions().addPlayState(
                                            origin = origin,
                                            episodeId = endedEpisodeId,
                                            audioUrl = audioUrl,
                                            duration = durationSec,
                                            state = 0,
                                            played = true
                                        )
                                    }
                                }
                                app.hushpod.scanner.PlaybackOrchestrator.onEpisodeCompletedGlobally(db, endedEpisodeId)
                            }
                        }
                        // If a station or playlist reached the end of its 50-item page or needs rollover/fallback:
                        val activeParsed = PlaybackStatePrefs.loadParsedActiveSource(this@PlaybackService)
                        if (!sleepTimerEndOfEpisode &&
                            (activeParsed is ActivePlaybackSource.Station || activeParsed is ActivePlaybackSource.Playlist)
                        ) {
                            val nextPage = app.hushpod.scanner.PlaybackOrchestrator.buildPlaylistForSource(
                                context = this@PlaybackService,
                                db = db,
                                settingsRepository = settingsRepository,
                                targetSource = activeParsed
                            )
                            if (nextPage != null && nextPage.mediaItems.isNotEmpty()) {
                                PlaybackStatePrefs.saveActiveSource(this@PlaybackService, nextPage.source.raw)
                                mediaSession?.player?.let { p ->
                                    p.setMediaItems(nextPage.mediaItems, nextPage.startIndex, nextPage.startPositionMs)
                                    p.prepare()
                                    p.play()
                                }
                            } else {
                                // End of the station (fallback Stop, or Keep playing with nothing left): the
                                // Scanner shows "All caught up for today" instead of the finished episode.
                                mediaSession?.player?.let { p ->
                                    p.stop()
                                    p.clearMediaItems()
                                }
                            }
                        } else if (!sleepTimerEndOfEpisode && activeParsed is ActivePlaybackSource.UpNext) {
                            playNextPartOfBook(endedEpisodeId, play = true)
                        }
                    }
                    syncIfEnabled()
                }
                super.onPlaybackStateChanged(playbackState)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // S11: on-device analysis runs on half the threads while audio plays.
                app.hushpod.automute.engine.AnalysisThrottle.playbackActive = isPlaying
                app.hushpod.local.LocalFilter.onPlaying(this@PlaybackService, currentPlayerEpisodeId, isPlaying)
                rememberPlayedNow()
                if (isPlaying) {
                    val mediaId = exoPlayer.currentMediaItem?.mediaId
                    if (intelligentPlaybackResumptionEnabled &&
                        lastPausedAtMs > 0L &&
                        mediaId != null &&
                        mediaId == lastPausedMediaId
                    ) {
                        val pausedDurationMs = System.currentTimeMillis() - lastPausedAtMs
                        val rewindMs = when {
                            pausedDurationMs >= 3_600_000L -> 15_000L
                            pausedDurationMs >= 300_000L -> 10_000L
                            pausedDurationMs >= 30_000L -> 3_000L
                            else -> 0L
                        }
                        if (rewindMs > 0L && exoPlayer.currentPosition > 1_000L) {
                            exoPlayer.seekTo((exoPlayer.currentPosition - rewindMs).coerceAtLeast(0L))
                        }
                    }
                    lastPausedAtMs = 0L
                    exoPlayer.currentMediaItem?.let { item ->
                        val origin = item.getOrigin()
                        val epId = item.getEpisodeId()
                        if (origin != null && epId != null) {
                            recordEpisodeHistory(origin, epId)
                        }
                    }
                    updatePlayState()
                    enqueueUpdatePlayState()
                    checkActiveSkipsNow()
                } else {
                    if (exoPlayer.playbackState == Player.STATE_READY && !exoPlayer.playWhenReady) {
                        lastPausedAtMs = System.currentTimeMillis()
                        lastPausedMediaId = exoPlayer.currentMediaItem?.mediaId
                    }
                    updatePlayState()
                    updatePlayStateHandler.removeCallbacks(updatePlayStateRunnable)
                    syncIfEnabled()
                }
                super.onIsPlayingChanged(isPlaying)
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                // I7: no settings write here.  This fires for per-podcast speeds and slider previews
                // too, and used to overwrite the global speed with them.  The speed sheet and
                // applyUserSpeed() save to the chosen scope themselves.
                publishMediaButtons()
                super.onPlaybackParametersChanged(playbackParameters)
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e("PlaybackService", "Player error: ${error.errorCodeName} (${error.message})", error)
                updatePlayStateHandler.removeCallbacks(updatePlayStateRunnable)
                val isLocalFile = mediaSession?.player?.currentMediaItem?.localConfiguration?.uri?.scheme in setOf("file", "content")
                carCommands?.onPlayerError(error, isLocalFile)
                // Its folder may be gone: looking marks the show, and its page then offers to choose the folder again.
                getEpisodeId()?.takeIf { app.hushpod.local.LocalAudio.isLocal(it) }?.let { id ->
                    scope.launch(Dispatchers.IO) {
                        app.hushpod.local.LocalAudioManager(this@PlaybackService, db).refresh(id.substringBeforeLast(':'))
                    }
                }
                super.onPlayerError(error)
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                val epId = getEpisodeId() ?: return
                val id3 = app.hushpod.api.chapters.EpisodeChapterHelper.extractId3ChaptersFromTracks(tracks)
                if (id3.isNotEmpty()) {
                    val dur = exoPlayer.duration.takeIf { it > 0L } ?: 0L
                    val entities = app.hushpod.api.chapters.ChapterParser.toEntities(
                        episodeId = epId,
                        source = app.hushpod.api.db.model.EpisodeChapterModel.SOURCE_ID3,
                        raw = id3,
                        durationMs = dur,
                        forceFirstAtZero = true
                    )
                    if (entities.isNotEmpty()) {
                        scope.launch(Dispatchers.IO) {
                            db.episodeChapters().upsertPublisherChapters(
                                epId,
                                app.hushpod.api.db.model.EpisodeChapterModel.SOURCE_ID3,
                                entities
                            )
                        }
                    }
                }
                super.onTracksChanged(tracks)
            }

            override fun onMetadata(metadata: androidx.media3.common.Metadata) {
                val epId = getEpisodeId() ?: return
                val id3 = app.hushpod.api.chapters.EpisodeChapterHelper.extractId3ChaptersFromMetadata(metadata)
                if (id3.isNotEmpty()) {
                    val dur = exoPlayer.duration.takeIf { it > 0L } ?: 0L
                    val entities = app.hushpod.api.chapters.ChapterParser.toEntities(
                        episodeId = epId,
                        source = app.hushpod.api.db.model.EpisodeChapterModel.SOURCE_ID3,
                        raw = id3,
                        durationMs = dur,
                        forceFirstAtZero = true
                    )
                    if (entities.isNotEmpty()) {
                        scope.launch(Dispatchers.IO) {
                            db.episodeChapters().upsertPublisherChapters(
                                epId,
                                app.hushpod.api.db.model.EpisodeChapterModel.SOURCE_ID3,
                                entities
                            )
                        }
                    }
                }
                super.onMetadata(metadata)
            }
        })
    }

    private fun publishSleepTimerExtra() {
        val extras = Bundle().apply {
            putLong(EXTRA_SLEEP_TIMER_TRIGGER, sleepTimerTrigger ?: 0L)
            if (sleepTimerTrigger != null) {
                putString(EXTRA_SLEEP_TIMER_MODE, sleepTimerMode ?: SleepTimerModes.TIME)
                putLong(EXTRA_SLEEP_TIMER_END_MS, sleepTimerEndPositionMs)
            }
        }
        mediaSession?.setSessionExtras(extras)
    }

    fun stopSleepTimer() {
        sleepTimerTrigger = null
        sleepTimerMode = null
        sleepTimerEndPositionMs = -1L
        sleepTimerHandler.removeCallbacks(sleepTimerRunnable)
        sleepTimerHandler.removeCallbacks(sleepTimerFadeRunnable)
        sleepTimerChapterMessage?.let { runCatching { it.cancel() } }
        sleepTimerChapterMessage = null
        sleepTimerEndOfEpisodeListener?.let { exoPlayer.removeListener(it) }
        sleepTimerEndOfEpisodeListener = null
        sleepTimerChapterListener?.let { exoPlayer.removeListener(it) }
        sleepTimerChapterListener = null
        if (sleepTimerEndOfEpisode) {
            sleepTimerEndOfEpisode = false
            exoPlayer.pauseAtEndOfMediaItems = false
        }
        mediaSession?.player?.volume = 1.0f
        publishSleepTimerExtra()
    }

    fun startSleepTimer(trigger: Long) {
        stopSleepTimer()
        sleepTimerTrigger = trigger
        sleepTimerMode = SleepTimerModes.TIME
        val delay = (trigger - System.currentTimeMillis()).coerceAtLeast(0L)

        sleepTimerHandler.postDelayed(sleepTimerRunnable, delay)
        sleepTimerHandler.post(sleepTimerFadeRunnable)
        publishSleepTimerExtra()
    }

    fun startSleepTimerEndOfEpisode(approxTrigger: Long = 0L) {
        stopSleepTimer()
        sleepTimerEndOfEpisode = true
        // The UI counts down from the position; the trigger only says a timer is on.
        sleepTimerTrigger = approxTrigger.takeIf { it > 0L } ?: System.currentTimeMillis()
        sleepTimerMode = SleepTimerModes.END_OF_EPISODE
        exoPlayer.pauseAtEndOfMediaItems = true
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    stopSleepTimer()
                }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (swappingToLocalEpisodeId != null && mediaItem?.getEpisodeId() == swappingToLocalEpisodeId) {
                    return
                }
                stopSleepTimer()
            }
        }
        sleepTimerEndOfEpisodeListener = listener
        exoPlayer.addListener(listener)
        publishSleepTimerExtra()
    }

    fun startSleepTimerAtPosition(positionMs: Long, approxTrigger: Long = 0L) {
        stopSleepTimer()
        sleepTimerTrigger = approxTrigger.takeIf { it > 0L } ?: System.currentTimeMillis()
        sleepTimerMode = SleepTimerModes.END_OF_CHAPTER
        armChapterEndMessage(positionMs)
        // "End of chapter" follows the listener: a seek re-arms it for the chapter now playing, and
        // another episode cancels it (the message is tied to the item it was created on).
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (swappingToLocalEpisodeId != null && mediaItem?.getEpisodeId() == swappingToLocalEpisodeId) {
                    return
                }
                stopSleepTimer()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK &&
                    reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT &&
                    reason != Player.DISCONTINUITY_REASON_SKIP
                ) return
                val pos = newPosition.positionMs
                val chapter = HushCastEngineBridge.currentResolvedChapters
                    .firstOrNull { pos >= it.startMs && pos < it.endMs }
                if (chapter == null) {
                    stopSleepTimer()
                    return
                }
                sleepTimerChapterMessage?.let { runCatching { it.cancel() } }
                armChapterEndMessage(chapter.endMs)
                publishSleepTimerExtra()
            }
        }
        sleepTimerChapterListener = listener
        exoPlayer.addListener(listener)
        publishSleepTimerExtra()
    }

    private fun armChapterEndMessage(positionMs: Long) {
        sleepTimerEndPositionMs = positionMs.coerceAtLeast(0L)
        sleepTimerChapterMessage = exoPlayer.createMessage { _, _ ->
            Handler(Looper.getMainLooper()).post {
                sleepTimerChapterMessage = null
                exoPlayer.pause()
                stopSleepTimer()
            }
        }
            .setLooper(Looper.getMainLooper())
            .setPosition(positionMs.coerceAtLeast(0L))
            .setDeleteAfterDelivery(true)
            .send()
    }

    fun syncIfEnabled() {
        app.hushpod.api.sync.websync.WebSyncTriggers.later()
        scope.launch {
            if (!settingsRepository.sync.enable.first()) return@launch
            PartialSynchronizationWorker.enqueue(
                context = this@PlaybackService,
                debounceSeconds = 30L
            )
        }
    }

    // ---- Media notification throttle (F2) ----------------------------------------------------
    // Media3 re-posts the media notification on every session change; one tune (items, metadata,
    // buffering, ready, artwork, buttons) posted it 5-9 times in under a second, and the system
    // drops posts past 5/s, so the shade could keep a stale title or play state. While the
    // foreground state is unchanged, post at most every 250 ms and always post the latest state at
    // the end of a burst. A change between foreground and background (play/pause) posts at once.
    private val notificationThrottleHandler = Handler(Looper.getMainLooper())
    private var lastNotificationPostMs = 0L
    private var lastNotificationForeground: Boolean? = null
    private var trailingNotificationPending = false
    private val trailingNotificationUpdate = Runnable {
        trailingNotificationPending = false
        lastNotificationPostMs = 0L
        triggerNotificationUpdate()
    }

    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean
    ): com.google.common.util.concurrent.ListenableFuture<Void?> {
        val now = android.os.SystemClock.uptimeMillis()
        val due = lastNotificationPostMs + NOTIFICATION_MIN_INTERVAL_MS
        if (lastNotificationForeground == startInForegroundRequired && now < due) {
            if (!trailingNotificationPending) {
                trailingNotificationPending = true
                notificationThrottleHandler.postAtTime(trailingNotificationUpdate, due)
            }
            return com.google.common.util.concurrent.Futures.immediateVoidFuture()
        }
        notificationThrottleHandler.removeCallbacks(trailingNotificationUpdate)
        trailingNotificationPending = false
        lastNotificationPostMs = now
        lastNotificationForeground = startInForegroundRequired
        return super.onUpdateNotificationAsync(session, startInForegroundRequired)
    }

    override fun onDestroy() {
        if (app.hushpod.api.sync.websync.WebSyncPlayer.current === webSyncPlayer) {
            app.hushpod.api.sync.websync.WebSyncPlayer.current = null
        }
        notificationThrottleHandler.removeCallbacks(trailingNotificationUpdate)
        cancelFilteringWait()
        HushCastEngineBridge.publishResolvedAudioPolicy(null)
        app.hushpod.automute.engine.AnalysisThrottle.playbackActive = false
        updatePlayStateHandler.removeCallbacks(updatePlayStateRunnable)
        sleepTimerHandler.removeCallbacksAndMessages(null)
        scheduledMessages.forEach { runCatching { it.cancel() } }
        scheduledMessages.clear()

        stopSleepTimer()
        sessionCallback?.destroy()
        carConnectionWatcher?.stop()
        carCommands?.destroy()
        currentPlayerEpisodeId = null
        carDebugReceiver?.let { runCatching { unregisterReceiver(it) } }
        carDebugReceiver = null
        job.cancel()

        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}