package app.hushpod.ui.dialog.bottomsheet.media

import androidx.compose.ui.res.pluralStringResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.dsp.SkipAwareSeekCalculator
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.Word
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.automute.storage.toDomain
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.PlayerTabConfig
import app.hushpod.PlayerToolbarAction
import app.hushpod.R
import androidx.compose.ui.res.stringResource
import app.hushpod.api.chapters.ResolvedChapter
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.billing.HushPodPlusMark
import app.hushpod.local.LocalAudio
import app.hushpod.local.isLocal
import app.hushpod.manager.DownloadManager
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.common.SwitchableDynamicMaterialExpressiveTheme
import app.hushpod.ui.component.common.pagerFollowingIndicator
import app.hushpod.ui.component.media.CastingBypassNoticeBanner
import app.hushpod.ui.component.media.OneTapUndoAdSkipBanner
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.local.BleepingSheet
import app.hushpod.ui.local.BookWordsPanel
import app.hushpod.ui.local.PlayerFilterLine
import app.hushpod.ui.local.PlayerLocalDetails
import app.hushpod.ui.local.PlayerLocalPill
import app.hushpod.ui.local.rememberBookFilter
import app.hushpod.ui.local.rememberPlaysOriginal
import app.hushpod.ui.component.plus.PlusCornerBadge
import app.hushpod.ui.route.settings.pane.rememberPlusAccess
import app.hushpod.ui.websync.PlusOfferSheet
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.MediaPlayerViewModel
import app.hushpod.ui.vm.SourceTypeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MediaPlayerTab(@androidx.annotation.StringRes val labelRes: Int) {
    PLAYER(R.string.lineup_header_playing),
    NOTES(R.string.view_podcast_settings_details),
    CHAPTERS(R.string.player_text_chapters_title)
}

internal enum class PlayerLayoutMode {
    PORTRAIT,
    COMPACT_LANDSCAPE,
    TABLETOP,
    TWO_PANE
}

internal fun resolvePlayerLayoutMode(
    widthDp: Float,
    heightDp: Float,
    isTabletop: Boolean,
    hasVerticalHinge: Boolean
): PlayerLayoutMode = when {
    isTabletop && heightDp >= 480f -> PlayerLayoutMode.TABLETOP
    (widthDp >= 660f || (hasVerticalHinge && widthDp >= 600f)) && heightDp >= 480f -> PlayerLayoutMode.TWO_PANE
    heightDp < 500f && widthDp > heightDp -> PlayerLayoutMode.COMPACT_LANDSCAPE
    else -> PlayerLayoutMode.PORTRAIT
}

internal fun resolveTwoPaneLeftWeight(widthDp: Float, hasVerticalHinge: Boolean): Float = when {
    hasVerticalHinge -> 0.50f
    widthDp >= 900f -> 0.44f
    else -> 0.48f
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun MediaPlayerBottomSheet(
    asInWindowOverlay: Boolean = false,
    onOpenEpisode: (origin: String, id: String) -> Unit,
    onOpenPodcast: ((origin: String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val haptic = LocalHapticFeedback.current
    val adaptiveInfo = currentWindowAdaptiveInfo()
    val windowSizeClass = adaptiveInfo.windowSizeClass
    val posture = adaptiveInfo.windowPosture
    val verticalHinge = posture.hingeList.firstOrNull { it.isVertical }
    val horizontalHinge = posture.hingeList.firstOrNull { !it.isVertical }
    val isTabletop = posture.isTabletop
    val compactLayout = !windowSizeClass.isHeightAtLeastBreakpoint(500)

    val settingsRepository = LocalSettingsRepository.current
    val appDb = LocalDatabase.current
    val vm = viewModel<MediaPlayerViewModel>()
    val playerVm = viewModel<PlayerScreenViewModel>()

    val episodeId = vm.metadataEpisodeId ?: ""
    LaunchedEffect(episodeId, vm.currentDuration) {
        playerVm.bindEpisode(episodeId, vm.currentDuration)
    }

    LaunchedEffect(vm.isPlayerVisible) {
        if (!vm.isPlayerVisible) onDismiss()
    }

    val enableArtworkColors by settingsRepository.appearance.enableArtworkColors.collectAsStateWithLifecycle(initialValue = true)
    val remainingTimeDisplay by settingsRepository.behavior.remainingTimeDisplay.collectAsStateWithLifecycle(
        initialValue = app.hushpod.RemainingTimeDisplayMode.BOTH
    )
    val adjustRemainingForSpeed = remainingTimeDisplay != app.hushpod.RemainingTimeDisplayMode.RAW
    val setupCompleted by settingsRepository.hushCast.setupCompleted.collectAsStateWithLifecycle(initialValue = false)
    val devMode by settingsRepository.hushCast.devMode.collectAsStateWithLifecycle(initialValue = false)
    val wordMutingGlobal by settingsRepository.hushCast.wordMutingEnabled.collectAsStateWithLifecycle(initialValue = true)
    val adPolicyGlobal by settingsRepository.hushCast.adPolicyMode.collectAsStateWithLifecycle(initialValue = AdPolicyMode.AUTO_SKIP)
    val blurBackground by settingsRepository.appearance.playerBlurBackground.collectAsStateWithLifecycle(initialValue = false)
    val blurSheets by settingsRepository.appearance.playerBlurSheets.collectAsStateWithLifecycle(initialValue = true)
    val toolbarVisibleCount by settingsRepository.behavior.playerToolbarVisibleCount.collectAsStateWithLifecycle(initialValue = 4)

    val currentEpisodeBundle by playerVm.episodeBundle.collectAsStateWithLifecycle()
    val analysisStatus by playerVm.analysisStatus.collectAsStateWithLifecycle()
    val muteEntities by playerVm.muteSegments.collectAsStateWithLifecycle()
    val adEntities by playerVm.adSegments.collectAsStateWithLifecycle()
    val resolvedChapters by playerVm.resolvedChapters.collectAsStateWithLifecycle()
    val skippedChapterStarts by playerVm.skippedChapterStarts.collectAsStateWithLifecycle()
    val isFavorite by playerVm.isFavorite.collectAsStateWithLifecycle()
    val transcriptState by playerVm.transcriptState.collectAsStateWithLifecycle()
    val episodeSummary by playerVm.episodeSummary.collectAsStateWithLifecycle()
    val wordIndexBlob by playerVm.wordIndexBlob.collectAsStateWithLifecycle()

    val pendingUndo by HushCastEngineBridge.pendingUndoEvent.collectAsStateWithLifecycle()
    val isCastingExternal by HushCastEngineBridge.isCastingExternal.collectAsStateWithLifecycle()
    val sleepTimerMinutes = vm.getSleepTimerState().value

    // A file from the phone: its words are found, and bleeped or read along with, per show.
    val isLocal = LocalAudio.isLocal(episodeId)
    val plusAccess = rememberPlusAccess()
    val bookFilter = rememberBookFilter(vm.metadataOrigin)
    val playsOriginal = rememberPlaysOriginal(episodeId)
    val bleepsBook = isLocal && bookFilter?.show?.bleep == true && !playsOriginal
    var showPlusForReading by remember { mutableStateOf(false) }
    // Reading along finds the words on the list too, but nothing is bleeped then.
    val muteWindows = remember(muteEntities, isLocal, bleepsBook) {
        if (isLocal && !bleepsBook) emptyList() else muteEntities.map { it.toDomain() }
    }
    val adWindows = remember(adEntities) { adEntities.map { it.toDomain() } }
    val podcastAdPolicyEntity by remember(vm.metadataOrigin) {
        val origin = vm.metadataOrigin
        if (origin.isNullOrBlank()) kotlinx.coroutines.flow.flowOf(null)
        else AutoMuteDatabase.getInstance(context).dao().observePodcastAdPolicy(origin)
    }.collectAsStateWithLifecycle(initialValue = null)
    val effectiveAdPolicy = remember(podcastAdPolicyEntity?.policyMode, adPolicyGlobal) {
        podcastAdPolicyEntity?.policyMode?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() }
            ?: adPolicyGlobal
    }
    // The segment row offers Skip only when sponsor skipping isn't off for this podcast.
    val sponsorRowAdWindows = remember(adWindows, effectiveAdPolicy) {
        sponsorRowAds(adWindows, effectiveAdPolicy)
    }

    val shieldBadge = remember(analysisStatus?.badge) {
        runCatching { analysisStatus?.badge?.let { ReadinessBadge.valueOf(it) } }.getOrNull()
            ?: ReadinessBadge.NOT_PROCESSED
    }
    val isProcessed = if (isLocal) bleepsBook
        else shieldBadge == ReadinessBadge.READY || shieldBadge == ReadinessBadge.WORD_MUTE_READY
    val protectionActive = isLocal || wordMutingGlobal || adPolicyGlobal == AdPolicyMode.AUTO_SKIP
    val shieldPercent = when {
        isLocal -> bookFilter?.percent?.takeIf { bleepsBook && bookFilter.runningId == episodeId }
        shieldBadge == ReadinessBadge.ANALYZING -> (analysisStatus?.progressPercent ?: 0).coerceIn(0, 100)
        else -> null
    }

    // S5: File.exists() runs off the main thread.
    val isDownloaded by androidx.compose.runtime.produceState(
        initialValue = vm.mediaSourceType is SourceTypeState.Downloaded,
        episodeId,
        currentEpisodeBundle?.episode?.id,
        currentEpisodeBundle?.download?.state
    ) {
        val episode = currentEpisodeBundle?.episode?.takeIf { it.id == episodeId }
        value = if (episode == null) false else withContext(Dispatchers.IO) {
            episode.craftDownloadFile(context).exists()
        }
    }

    val playerTabsConfig by settingsRepository.behavior.playerTabsConfig.collectAsStateWithLifecycle(
        initialValue = listOf(
            PlayerTabConfig("PLAYER", true),
            PlayerTabConfig("NOTES", true),
            PlayerTabConfig("CHAPTERS", true)
        )
    )

    val visibleTabs = remember(playerTabsConfig, resolvedChapters.isNotEmpty()) {
        val mapped = playerTabsConfig
            .filter { it.visible }
            .mapNotNull { cfg ->
                when (cfg.id) {
                    "PLAYER" -> MediaPlayerTab.PLAYER
                    "NOTES" -> MediaPlayerTab.NOTES
                    "CHAPTERS" -> if (resolvedChapters.isNotEmpty()) MediaPlayerTab.CHAPTERS else null
                    else -> null
                }
            }
        val withPlayer = if (MediaPlayerTab.PLAYER in mapped) mapped else listOf(MediaPlayerTab.PLAYER) + mapped
        withPlayer
    }

    // S6: the tab survives configuration changes.
    var selectedTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MediaPlayerTab.PLAYER) }
    var companionTabKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("TRANSCRIPT") }
    var isTwoPaneActive by remember { mutableStateOf(false) }
    var chaptersScrollTargetIndex by remember { mutableStateOf<Int?>(null) }
    var showTranscriptOverlay by remember { mutableStateOf(false) }

    // M6: a new episode opens on the Playing tab.
    var lastEpisodeId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(episodeId) }
    LaunchedEffect(episodeId) {
        if (episodeId.isBlank()) return@LaunchedEffect
        if (lastEpisodeId.isNotBlank() && episodeId != lastEpisodeId) {
            selectedTab = MediaPlayerTab.PLAYER
            chaptersScrollTargetIndex = null
        }
        lastEpisodeId = episodeId
    }

    val pagerState = rememberPagerState(
        initialPage = visibleTabs.indexOf(selectedTab).coerceAtLeast(0)
    ) { visibleTabs.size }

    LaunchedEffect(pagerState.settledPage, visibleTabs) {
        val tab = visibleTabs.getOrNull(pagerState.settledPage)
        if (tab != null && tab != selectedTab) {
            selectedTab = tab
        }
    }
    LaunchedEffect(selectedTab, visibleTabs) {
        val targetIdx = visibleTabs.indexOf(selectedTab)
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(targetIdx)
        }
    }
    LaunchedEffect(selectedTab) {
        if (selectedTab != MediaPlayerTab.PLAYER && showTranscriptOverlay) {
            showTranscriptOverlay = false
        }
    }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showCustomizeSheet by remember { mutableStateOf(false) }
    var showHushCastSheet by remember { mutableStateOf(false) }
    var showSleepTimerBottomSheet by remember { mutableStateOf(false) }
    var showSpeedBottomSheet by remember { mutableStateOf(false) }
    var showQueueBottomSheet by remember { mutableStateOf(false) }
    var editingStationFromPlayer by remember { mutableStateOf<app.hushpod.api.db.model.StationWithDetails?>(null) }
    var sharingStationFromPlayer by remember { mutableStateOf<app.hushpod.api.db.model.StationWithDetails?>(null) }
    var dismissedStationUndo by remember { mutableStateOf<app.hushpod.scanner.SkipResult?>(null) }
    var showNotDownloadedDialog by remember { mutableStateOf(false) }

    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsStateWithLifecycle(initialValue = true)
    val showPlaylistsOnScanner by settingsRepository.scanner.showPlaylistsOnScanner.collectAsStateWithLifecycle(initialValue = true)
    val scannerSfxEnabled by settingsRepository.scanner.sfxEnabled.collectAsStateWithLifecycle(initialValue = true)
    val scannerHapticsEnabled by settingsRepository.scanner.hapticsEnabled.collectAsStateWithLifecycle(initialValue = true)
    val scannerLoopAround by settingsRepository.scanner.loopAroundEnabled.collectAsStateWithLifecycle(initialValue = true)
    val activeSourceRaw by app.hushpod.background.PlaybackStatePrefs.activeSourceFlow.collectAsStateWithLifecycle()
    val activeSource = remember(activeSourceRaw) { app.hushpod.background.PlaybackStatePrefs.parseSource(activeSourceRaw) }
    val waitingFilteringEpId by HushCastEngineBridge.waitingForFilteringEpisodeId.collectAsStateWithLifecycle()
    val waitingFilteringError by HushCastEngineBridge.waitingForFilteringErrorFlow.collectAsStateWithLifecycle()
    val isCheckingCleanAudio = !isLocal && !waitingFilteringEpId.isNullOrBlank() && waitingFilteringEpId == episodeId && waitingFilteringError.isNullOrBlank()
    val scannerStations by remember(appDb, scannerEnabled) {
        if (scannerEnabled) appDb.stations().observeActiveStations()
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val scannerPlaylists by remember(appDb, scannerEnabled, showPlaylistsOnScanner) {
        if (scannerEnabled && showPlaylistsOnScanner) appDb.lists().observeScannerLists()
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeStationDetails = remember(activeSource, scannerStations) {
        (activeSource as? app.hushpod.background.ActivePlaybackSource.Station)?.let { st ->
            scannerStations.firstOrNull { it.station.id == st.stationId }
        }
    }
    // A playing playlist that isn't shown on the Scanner is still named and skippable here (it was labelled
    // "Up Next" and lost Skip episode).
    val activePlaylistId = (activeSource as? app.hushpod.background.ActivePlaybackSource.Playlist)?.listId
    val playingPlaylist by remember(appDb, activePlaylistId) {
        app.hushpod.ui.component.media.observePlayingPlaylist(appDb, activePlaylistId)
    }.collectAsStateWithLifecycle(initialValue = null)
    val activePlaylistModel = remember(activePlaylistId, scannerPlaylists, playingPlaylist) {
        activePlaylistId?.let { id ->
            scannerPlaylists.firstOrNull { it.id == id } ?: playingPlaylist?.takeIf { it.id == id }
        }
    }
    val isGuestPlaylist = activePlaylistModel != null && scannerPlaylists.none { it.id == activePlaylistModel.id }
    val totalDialChannels = 1 + scannerStations.size + scannerPlaylists.size + (if (isGuestPlaylist) 1 else 0)
    val activeChannelIndex = remember(activeSource, scannerStations, scannerPlaylists, isGuestPlaylist) {
        when (activeSource) {
            is app.hushpod.background.ActivePlaybackSource.UpNext -> 0
            is app.hushpod.background.ActivePlaybackSource.Station -> {
                val idx = scannerStations.indexOfFirst { it.station.id == activeSource.stationId }
                if (idx >= 0) 1 + idx else 0
            }
            is app.hushpod.background.ActivePlaybackSource.Playlist -> {
                val idx = scannerPlaylists.indexOfFirst { it.id == activeSource.listId }
                when {
                    idx >= 0 -> 1 + scannerStations.size + idx
                    isGuestPlaylist -> 1 + scannerStations.size + scannerPlaylists.size
                    else -> 0
                }
            }
        }
    }
    val showScannerPill = scannerEnabled && (
        activeSource !is app.hushpod.background.ActivePlaybackSource.UpNext ||
            scannerStations.isNotEmpty() ||
            scannerPlaylists.isNotEmpty()
        )
    val onSkipStationEpisodeCallback: (() -> Unit)? = if (
        scannerEnabled &&
        (activeStationDetails != null || activePlaylistModel != null) &&
        episodeId.isNotBlank() &&
        // A playlist's last item has nothing to skip to.
        !(activePlaylistModel != null && vm.queue.isEmpty())
    ) {
        {
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            scope.launch {
                // The same skip as the Scanner; Undo puts the episode back at its position.
                vm.skipEpisode()?.let { dismissedStationUndo = it }
            }
        }
    } else null
    var showDeleteDownloadConfirm by remember { mutableStateOf(false) }
    var transcriptPromptState by remember { mutableStateOf<TranscriptLoadState?>(null) }
    var pendingWordMute by remember { mutableStateOf<Word?>(null) }
    var downloadBannerDismissedForEp by remember(episodeId) { mutableStateOf(false) }

    val availablePlayerActions = remember {
        listOf(
            PlayerToolbarAction.HUSHCAST,
            PlayerToolbarAction.SPEED,
            PlayerToolbarAction.SLEEP,
            PlayerToolbarAction.TRANSCRIPT,
            PlayerToolbarAction.FAVORITE,
            PlayerToolbarAction.DOWNLOAD,
            PlayerToolbarAction.GO_TO_PODCAST,
            PlayerToolbarAction.MARK_PLAYED
        )
    }

    val configuredToolbarActions by settingsRepository.behavior.playerToolbarActions.collectAsStateWithLifecycle(
        initialValue = listOf(
            PlayerToolbarAction.HUSHCAST,
            PlayerToolbarAction.SPEED,
            PlayerToolbarAction.SLEEP,
            PlayerToolbarAction.TRANSCRIPT
        )
    )

    val orderedAllActions = remember(configuredToolbarActions) {
        // Actions the user never placed come after theirs, Transcript first (T1).
        PlayerToolbarOrder.ordered(configuredToolbarActions, availablePlayerActions)
    }
    // A file from the phone has nothing to download. The list itself stays whole for Customize.
    val shownActions = remember(orderedAllActions, isLocal) {
        if (!isLocal) orderedAllActions
        else orderedAllActions - PlayerToolbarAction.DOWNLOAD
    }
    val shortcutActions = remember(shownActions, toolbarVisibleCount) { shownActions.take(toolbarVisibleCount) }
    val overflowActions = remember(shownActions, toolbarVisibleCount) { shownActions.drop(toolbarVisibleCount) }
    val transcriptLocked = isLocal && plusAccess.locked
    LaunchedEffect(transcriptLocked) { if (transcriptLocked) showTranscriptOverlay = false }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun dismissGracefully(after: () -> Unit = {}) {
        if (asInWindowOverlay) {
            after()
            onDismiss()
        } else {
            scope.launch {
                sheetState.hide()
                after()
                onDismiss()
            }
        }
    }
    val sharedScope = app.hushpod.ui.scanner.LocalSharedTransitionScope.current
    val playerVisScope = app.hushpod.ui.scanner.LocalPlayerAnimatedVisibilityScope.current
    val userMotion by settingsRepository.scanner.tuneMotionEnabled.collectAsStateWithLifecycle(initialValue = true)
    val motionEnabled = app.hushpod.ui.scanner.rememberScannerMotionEnabled(userMotion)
    val sharedBounds = remember(motionEnabled) { app.hushpod.ui.scanner.scannerSharedBoundsTransform(motionEnabled) }

    fun triggerAnalyzeNow(forceCloudReprocess: Boolean = false) {
        if (episodeId.isBlank()) return
        scope.launch {
            // Same routing everywhere: worker if set up, else on the phone (replacing any queued job).
            val outcome = app.hushpod.ui.hushcast.HushCastAnalyze.start(
                context = context,
                db = appDb,
                episodeId = episodeId,
                actionMode = HushCastEngineBridge.defaultActionMode,
                forceCloudReprocess = forceCloudReprocess
            )
            when (outcome) {
                app.hushpod.ui.hushcast.HushCastAnalyze.Outcome.NEEDS_DOWNLOAD -> showNotDownloadedDialog = true
                app.hushpod.ui.hushcast.HushCastAnalyze.Outcome.WAITING_FOR_CHARGER ->
                    android.widget.Toast.makeText(
                        context,
                        resources.getString(app.hushpod.ui.scanner.audioCheckMessageRes(outcome)),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                else -> Unit
            }
        }
    }

    fun triggerDownloadNow() {
        if (episodeId.isBlank()) return
        scope.launch(Dispatchers.IO) {
            DownloadManager.downloadEpisode(
                context = context,
                db = appDb,
                episodeId = episodeId
            )
        }
    }

    fun performToolbarAction(action: PlayerToolbarAction) {
        when (action) {
            PlayerToolbarAction.HUSHCAST, PlayerToolbarAction.ANALYZE -> showHushCastSheet = true
            PlayerToolbarAction.SPEED -> showSpeedBottomSheet = true
            PlayerToolbarAction.SLEEP -> showSleepTimerBottomSheet = true
            PlayerToolbarAction.TRANSCRIPT -> {
                if (transcriptLocked) {
                    showPlusForReading = true
                } else if (isTwoPaneActive) {
                    companionTabKey = "TRANSCRIPT"
                } else if (isLocal) {
                    showTranscriptOverlay = true
                } else {
                    when (val ts = transcriptState) {
                        is TranscriptLoadState.Ready -> showTranscriptOverlay = true
                        is TranscriptLoadState.NotProcessed,
                        is TranscriptLoadState.Transcribing -> {
                            transcriptPromptState = ts
                        }
                        else -> showTranscriptOverlay = true
                    }
                }
            }
            PlayerToolbarAction.FAVORITE -> {
                // M10
                haptic.performHapticFeedback(
                    if (isFavorite) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                )
                playerVm.toggleFavorite(isFavorite)
            }
            PlayerToolbarAction.DOWNLOAD -> {
                if (isDownloaded) showDeleteDownloadConfirm = true else triggerDownloadNow()
            }
            PlayerToolbarAction.GO_TO_PODCAST -> {
                val origin = vm.metadataOrigin
                if (onOpenPodcast != null && origin != null) {
                    dismissGracefully { onOpenPodcast(origin) }
                }
            }
            PlayerToolbarAction.EPISODE_DETAILS -> {
                val origin = vm.metadataOrigin
                val id = vm.metadataEpisodeId
                if (origin != null && id != null) {
                    dismissGracefully { onOpenEpisode(origin, id) }
                }
            }
            PlayerToolbarAction.MARK_PLAYED -> {
                if (episodeId.isNotBlank()) {
                    scope.launch {
                        // Same path as the lineup sheet: saved as played before the next episode is picked.
                        if (vm.markPlayedAndNext() == null) {
                            appDb.podcastEpisodePlayStates().upsertPlayed(episodeId, true)
                            vm.removeEpisodeFromPlaybackAndQueue(episodeId)
                        }
                    }
                }
            }
        }
    }

    val likelyTwoPane = windowSizeClass.isWidthAtLeastBreakpoint(600) &&
        windowSizeClass.isHeightAtLeastBreakpoint(480) &&
        !isTabletop
    val livePosState = vm.rememberLivePositionMsState(
        if (showTranscriptOverlay || (likelyTwoPane && companionTabKey == "TRANSCRIPT")) 100L else 500L
    )
    // The bottom slot's tallest height (toolbar or mini strip); the off-tab Undo sits above it.
    var slotMinHeightPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val activeUndoEvent by remember(pendingUndo, episodeId) {
        derivedStateOf {
            val p = pendingUndo
            if (HushCastEngineBridge.isUndoValid(p, episodeId, livePosState.value)) p?.event else null
        }
    }
    val durationMs = vm.currentDuration.coerceAtLeast(0L)

    val currentChapterIndex by remember(resolvedChapters) {
        derivedStateOf {
            val pos = livePosState.value
            if (resolvedChapters.isEmpty()) -1
            else resolvedChapters.indexOfFirst { pos in it.startMs until it.endMs }
        }
    }
    val currentChapter = resolvedChapters.getOrNull(currentChapterIndex)

    // M6: one shared, cached palette (also used by the mini player and Up Next), cross-faded on change.
    PlayerArtworkTheme(
        enable = enableArtworkColors,
        seedColor = vm.metadataImageSeedColor
    ) {
        val playerSheetHost: @Composable (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) -> Unit = { inner ->
            if (asInWindowOverlay) {
                BackHandler(enabled = !showTranscriptOverlay) { onDismiss() }
                // Drag-to-dismiss that follows the finger (the old handle jumped closed after 84dp with no
                // tracking, a step back from ModalBottomSheet). Released past 120dp or flung down: dismiss;
                // otherwise spring back.
                val dragOffset = remember { androidx.compose.animation.core.Animatable(0f) }
                val dragScope = rememberCoroutineScope()
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationY = dragOffset.value }
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(Unit) {
                                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                                    detectVerticalDragGestures(
                                        onDragStart = { tracker.resetTracking() },
                                        onVerticalDrag = { change, dy ->
                                            change.consume()
                                            tracker.addPosition(change.uptimeMillis, change.position)
                                            dragScope.launch { dragOffset.snapTo((dragOffset.value + dy).coerceAtLeast(0f)) }
                                        },
                                        onDragEnd = {
                                            val vy = tracker.calculateVelocity().y
                                            if (dragOffset.value > 120.dp.toPx() || vy > 1200.dp.toPx()) {
                                                onDismiss()
                                                dragScope.launch {
                                                    delay(360)
                                                    dragOffset.snapTo(0f)
                                                }
                                            } else {
                                                dragScope.launch {
                                                    dragOffset.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 500f))
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            dragScope.launch { dragOffset.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 500f)) }
                                        }
                                    )
                                }
                                .padding(top = 10.dp, bottom = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                            )
                        }
                        Column(Modifier.weight(1f).fillMaxWidth()) {
                            inner()
                        }
                    }
                }
            } else {
                ModalBottomSheet(
                    sheetState = sheetState,
                    sheetMaxWidth = androidx.compose.ui.unit.Dp.Infinity,
                    onDismissRequest = onDismiss
                ) {
                    inner()
                }
            }
        }
        playerSheetHost {
            // Stretch overscroll without the sheet's "stretch, pause, bounce" (see SheetOverscroll).
            SheetOverscroll {
            val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
            val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            val transcriptTransition = updateTransition(targetState = showTranscriptOverlay, label = "transcriptOverlay")

            val chromeAlpha by transcriptTransition.animateFloat(
                transitionSpec = { fastEffects },
                label = "chromeAlpha"
            ) { open -> if (open) 0f else 1f }

            val transportScale by transcriptTransition.animateFloat(
                transitionSpec = { spatialSpec },
                label = "transportScale"
            ) { open -> if (open) 0.80f else 1f }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
            ) {
                val sheetWidthDp = maxWidth.value
                val layoutMode = resolvePlayerLayoutMode(
                    widthDp = sheetWidthDp,
                    heightDp = maxHeight.value,
                    isTabletop = isTabletop,
                    hasVerticalHinge = verticalHinge != null
                )
                val isTwoPanePlayer = layoutMode == PlayerLayoutMode.TWO_PANE
                val isCompactHeightLandscape = layoutMode == PlayerLayoutMode.COMPACT_LANDSCAPE
                val isTabletopPlayer = layoutMode == PlayerLayoutMode.TABLETOP
                val isWideTabletPlayer = maxWidth >= 900.dp
                androidx.compose.runtime.SideEffect {
                    isTwoPaneActive = isTwoPanePlayer
                }
                val upNextLabel = if (vm.queue.isNotEmpty()) {
                    stringResource(R.string.player_up_next_count, vm.queue.size)
                } else {
                    stringResource(R.string.scanner_channel_up_next)
                }
                val transcriptLabel = stringResource(R.string.player_text_transcript_title)
            val chaptersLabel = stringResource(R.string.player_text_chapters_title)
            val detailsLabel = stringResource(R.string.view_podcast_settings_details)
            val companionTabs = remember(resolvedChapters.isNotEmpty(), upNextLabel, transcriptLocked) {
                    buildList {
                        if (!transcriptLocked) add("TRANSCRIPT" to transcriptLabel)
                        if (resolvedChapters.isNotEmpty()) add("CHAPTERS" to chaptersLabel)
                        add("NOTES" to detailsLabel)
                        add("UP_NEXT" to upNextLabel)
                    }
                }
                LaunchedEffect(companionTabs) {
                    if (companionTabs.none { it.first == companionTabKey }) {
                        companionTabKey = companionTabs.first().first
                    }
                }
                // When unfolding mid-session with the transcript overlay open, hand it off to the right pane.
                LaunchedEffect(isTwoPanePlayer) {
                    if (isTwoPanePlayer && showTranscriptOverlay) {
                        companionTabKey = "TRANSCRIPT"
                        showTranscriptOverlay = false
                    }
                }

                // R19: blurred artwork behind the player, blending into the sheet at the top.
                PlayerBackdropLayer(
                    artworkUri = vm.mediaMetadata?.artworkUri?.toString(),
                    enabled = blurBackground,
                    scrimColor = androidx.compose.material3.BottomSheetDefaults.ContainerColor,
                    modifier = Modifier.matchParentSize()
                )
                Column(
                    modifier = Modifier.fillMaxSize()
                ) {
                // Top row: Collapse, Tabs, Up Next.  T2: slides away (instead of popping) while the
                // transcript is open.
                AnimatedVisibility(
                    visible = !showTranscriptOverlay,
                    enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = chromeAlpha },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            modifier = Modifier
                                .padding(start = 4.dp)
                                .size(48.dp),
                            onClick = { dismissGracefully() }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.player_text_player_collapse)
                            )
                        }

                        if (!isTwoPanePlayer && visibleTabs.size > 1) {
                            // The indicator and the selected tab follow the pager while it moves.
                            // They used to follow selectedTab, which changes only once the pager has
                            // settled, so the indicator only started across after the page stopped.
                            val pagerIdx = pagerState.currentPage.coerceIn(0, visibleTabs.lastIndex)
                            SecondaryTabRow(
                                selectedTabIndex = pagerIdx,
                                modifier = Modifier.weight(1f),
                                containerColor = Color.Transparent,
                                divider = {},
                                indicator = {
                                    TabRowDefaults.SecondaryIndicator(
                                        modifier = pagerFollowingIndicator(pagerState, matchContentSize = false)
                                    )
                                }
                            ) {
                                visibleTabs.forEachIndexed { index, tab ->
                                    Tab(
                                        selected = pagerIdx == index,
                                        onClick = { selectedTab = tab },
                                        text = {
                                            Text(
                                                text = stringResource(tab.labelRes),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }

                        if (!isTwoPanePlayer) {
                            val queuePal = activeStationDetails?.station?.accentColor?.let {
                                app.hushpod.scanner.ScannerPalette.deriveForTheme(it)
                            }
                            val isInfiniteQueue = activeStationDetails?.station?.let { st ->
                                st.fallbackEnum == app.hushpod.api.db.model.StationFallback.KEEP_PLAYING &&
                                    st.recencyFilterEnum == app.hushpod.api.db.model.StationRecencyFilter.ANYTIME
                            } == true
                            IconButton(
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .size(48.dp),
                                onClick = { showQueueBottomSheet = true }
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (vm.queue.isNotEmpty()) {
                                            Badge(
                                                containerColor = queuePal?.container ?: MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = queuePal?.accentText ?: MaterialTheme.colorScheme.onPrimaryContainer
                                            ) {
                                                val suffix = if (isInfiniteQueue && vm.queue.size >= 45) "+" else ""
                                                Text("${vm.queue.size}$suffix")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        tint = queuePal?.accentText ?: androidx.compose.material3.LocalContentColor.current,
                                        contentDescription = stringResource(R.string.player_up_next_count, vm.queue.size)
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.width(12.dp))
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !showTranscriptOverlay && showScannerPill,
                    enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
                ) {
                    // The same channel colour as the dial (Up Next peach, playlists sky by default).
                    val pillPal = app.hushpod.scanner.ScannerPalette.deriveForTheme(
                        app.hushpod.scanner.ChannelAccent.hexFor(activeStationDetails, activePlaylistModel)
                    )
                    // Raw accent for the borders; text and icons on the container use its contrast-checked tone.
                    val pillAccent = pillPal.accent
                    val pillAccentText = pillPal.accentText
                    val pillContainer = pillPal.container
                    val pillIcon = when {
                        activeStationDetails != null -> app.hushpod.ui.scanner.ScannerIcons.resolve(activeStationDetails.station.iconId)
                        activePlaylistModel != null -> activePlaylistModel.systemList()?.icon
                            ?: app.hushpod.ui.scanner.ScannerIcons.resolve(activePlaylistModel.iconId ?: "Headphones")
                        else -> Icons.AutoMirrored.Rounded.PlaylistPlay
                    }
                    val favTitle = androidx.compose.ui.res.stringResource(R.string.system_lists_favorites_label)
                    val pillTitle = when {
                        activeStationDetails != null -> activeStationDetails.station.name
                        activePlaylistModel != null -> if (activePlaylistModel.systemList() != null) favTitle else activePlaylistModel.name
                        else -> androidx.compose.ui.res.stringResource(R.string.scanner_channel_up_next)
                    }
                    var showChannelSwitcher by remember { mutableStateOf(false) }
                    val pillSharedMod = if (sharedScope != null && playerVisScope != null) {
                        with(sharedScope) {
                            Modifier.sharedElement(
                                sharedContentState = rememberSharedContentState("player_station_pill"),
                                animatedVisibilityScope = playerVisScope,
                                boundsTransform = sharedBounds
                            )
                        }
                    } else Modifier

                    val canStepPrev = totalDialChannels > 1 && (scannerLoopAround || activeChannelIndex > 0)
                    val canStepNext = totalDialChannels > 1 && (scannerLoopAround || activeChannelIndex < totalDialChannels - 1)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // weight(fill = false): the pill shrinks (its title ellipsizes) instead of starving
                        // "Skip episode" of width when a long station name meets a compact phone.
                        Box(modifier = Modifier.weight(1f, fill = false)) {
                            Surface(
                                shape = CircleShape,
                                color = pillContainer,
                                border = androidx.compose.foundation.BorderStroke(1.dp, pillAccent.copy(alpha = 0.35f)),
                                modifier = pillSharedMod
                                    .heightIn(min = 48.dp)
                                    .pointerInput(totalDialChannels, scannerSfxEnabled, scannerHapticsEnabled, scannerLoopAround, activeChannelIndex) {
                                        if (totalDialChannels <= 1) return@pointerInput
                                        val thresholdPx = 44.dp.toPx()
                                        var accum = 0f
                                        var fired = false
                                        detectHorizontalDragGestures(
                                            onDragStart = {
                                                accum = 0f
                                                fired = false
                                            },
                                            onHorizontalDrag = { _, dragAmount ->
                                                if (fired) return@detectHorizontalDragGestures
                                                accum += dragAmount
                                                if (accum <= -thresholdPx && canStepNext) {
                                                    fired = true
                                                    val nextIdx = (activeChannelIndex + 1) % totalDialChannels.coerceAtLeast(1)
                                                    app.hushpod.ui.scanner.ScannerFeedback.fireStationLock(
                                                        context, scannerSfxEnabled, nextIdx, scannerHapticsEnabled
                                                    )
                                                    vm.tuneAdjacentChannel(+1)
                                                } else if (accum >= thresholdPx && canStepPrev) {
                                                    fired = true
                                                    val prevIdx = if (activeChannelIndex > 0) activeChannelIndex - 1 else totalDialChannels - 1
                                                    app.hushpod.ui.scanner.ScannerFeedback.fireStationLock(
                                                        context, scannerSfxEnabled, prevIdx, scannerHapticsEnabled
                                                    )
                                                    vm.tuneAdjacentChannel(-1)
                                                }
                                            }
                                        )
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        enabled = canStepPrev,
                                        onClick = {
                                            val prevIdx = if (activeChannelIndex > 0) activeChannelIndex - 1 else totalDialChannels - 1
                                            app.hushpod.ui.scanner.ScannerFeedback.fireStationLock(
                                                context, scannerSfxEnabled, prevIdx, scannerHapticsEnabled
                                            )
                                            vm.tuneAdjacentChannel(-1)
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronLeft,
                                            contentDescription = stringResource(R.string.scanner_previous_channel),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .heightIn(min = 48.dp)
                                            .clip(CircleShape)
                                            .clickable { showChannelSwitcher = !showChannelSwitcher }
                                            .padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = pillIcon,
                                            contentDescription = null,
                                            tint = pillAccentText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = pillTitle,
                                            modifier = Modifier.weight(1f, fill = false),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val chevronTurn by animateFloatAsState(
                                            targetValue = if (showChannelSwitcher) 180f else 0f,
                                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                                            label = "np_switch_chevron"
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDropDown,
                                            contentDescription = stringResource(R.string.player_switch_channel),
                                            modifier = Modifier
                                                .size(18.dp)
                                                .graphicsLayer { rotationZ = chevronTurn }
                                        )
                                    }
                                    IconButton(
                                        enabled = canStepNext,
                                        onClick = {
                                            val nextIdx = (activeChannelIndex + 1) % totalDialChannels.coerceAtLeast(1)
                                            app.hushpod.ui.scanner.ScannerFeedback.fireStationLock(
                                                context, scannerSfxEnabled, nextIdx, scannerHapticsEnabled
                                            )
                                            vm.tuneAdjacentChannel(+1)
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = stringResource(R.string.scanner_next_channel),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            // F6: the mockup's floating "Switch station" panel instead of a plain dropdown.
                            app.hushpod.ui.scanner.NowPlayingChannelPopover(
                                expanded = showChannelSwitcher,
                                onDismiss = { showChannelSwitcher = false },
                                activeSource = activeSource,
                                stations = scannerStations,
                                playlists = scannerPlaylists,
                                favoritesTitle = favTitle,
                                currentEpisodeId = episodeId.ifBlank { null },
                                db = appDb,
                                settingsRepository = settingsRepository,
                                onSelect = { idx, raw ->
                                    showChannelSwitcher = false
                                    if (idx != activeChannelIndex) {
                                        app.hushpod.ui.scanner.ScannerFeedback.fireStationLock(
                                            context, scannerSfxEnabled, idx, scannerHapticsEnabled
                                        )
                                        // Switching channels keeps play/pause: paused stays paused until Play.
                                        vm.tuneSource(raw, autoPlay = vm.playWhenReady)
                                    }
                                }
                            )
                        }

                        onSkipStationEpisodeCallback?.let { skipCb ->
                            val skipLabel = stringResource(R.string.scanner_action_skip_episode)
                            // The pill is named by its visible text (Voice Access users say what they see); TalkBack's
                            // action hint says when the episode comes back, as on the Scanner card ("Skip until 5:00 PM").
                            // A playlist has no return time.
                            val skipTexts = app.hushpod.ui.scanner.rememberSkipTexts()
                            val skipActionLabel = activeStationDetails?.let {
                                skipTexts.skipAction(app.hushpod.ui.scanner.skipReturnNow(it.station.dayStartHour))
                            }
                            Surface(
                                shape = CircleShape,
                                color = pillContainer,
                                border = androidx.compose.foundation.BorderStroke(1.dp, pillAccent.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClickLabel = skipActionLabel, onClick = skipCb)
                                    .semantics { contentDescription = skipLabel }
                            ) {
                                // Below 400 dp "Skip episode" left the station name a few letters ("Aft…"),
                                // so narrow phones get the icon alone (TalkBack reads the pill's description).
                                val skipIconOnly = with(androidx.compose.ui.platform.LocalDensity.current) {
                                    androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp()
                                } < 400.dp
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .widthIn(min = 48.dp)
                                        .padding(horizontal = if (skipIconOnly) 12.dp else 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                                ) {
                                    if (!skipIconOnly) {
                                        Text(
                                            text = skipLabel,
                                            // The pill's description already says it.
                                            modifier = Modifier.clearAndSetSemantics { },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = pillAccentText,
                                            maxLines = 1
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.SkipNext,
                                        contentDescription = null,
                                        tint = pillAccentText,
                                        modifier = Modifier.size(if (skipIconOnly) 22.dp else 16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Main content area: Two-Pane on unfolded foldables/tablets, or Pager on phones
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    // "Checking audio…", filtering error recovery, and "Skipped until tomorrow · Undo" float over
                    // the artwork instead of pushing artwork and transport down.
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .zIndex(2f)
                    ) {
                        AnimatedVisibility(
                            visible = !showTranscriptOverlay && !waitingFilteringError.isNullOrBlank() &&
                                waitingFilteringEpId == episodeId,
                            enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                                fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                            exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                                fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.lineup_shield_failed),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            waitingFilteringError?.takeIf { it.isNotBlank() }?.let { err ->
                                                Text(
                                                    text = err,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        TextButton(
                                            onClick = {
                                                HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                                                scope.launch {
                                                    val outcome = app.hushpod.ui.hushcast.HushCastAnalyze.retryHeldCheck(
                                                        context = context,
                                                        db = appDb,
                                                        episodeId = episodeId,
                                                        actionMode = HushCastEngineBridge.defaultActionMode
                                                    )
                                                    // The hold resumes by itself once the check passes.
                                                    if (HushCastEngineBridge.waitingForFilteringEpisodeId.value != episodeId) {
                                                        vm.play()
                                                    }
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        app.hushpod.ui.scanner.audioCheckRetryMessageRes(outcome),
                                                        android.widget.Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(stringResource(R.string.scanner_action_retry), color = MaterialTheme.colorScheme.onErrorContainer)
                                        }
                                        onSkipStationEpisodeCallback?.let { skipCb ->
                                            TextButton(
                                                onClick = {
                                                    HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                                                    skipCb()
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(
                                                    stringResource(R.string.scanner_action_skip_episode),
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = !showTranscriptOverlay && isCheckingCleanAudio,
                            enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                                fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                            exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                                fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                // In the channel's colour, like the pill above it.
                                val checkingPal = app.hushpod.scanner.ScannerPalette.deriveForTheme(
                                    app.hushpod.scanner.ChannelAccent.hexFor(activeStationDetails, activePlaylistModel)
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = checkingPal.container,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LoadingIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = checkingPal.accentText
                                        )
                                        val waitingForWifi by HushCastEngineBridge.waitingForWifiFlow.collectAsStateWithLifecycle()
                                        Text(
                                            text = stringResource(
                                                if (waitingForWifi) R.string.scanner_status_waiting_for_wifi
                                                else R.string.scanner_status_checking_audio
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        dismissedStationUndo?.let { skipped ->
                            val skipTexts = app.hushpod.ui.scanner.rememberSkipTexts()
                            app.hushpod.ui.scanner.ScannerUndoStrip(
                                key = skipped.tokenId,
                                message = if (skipped.isPlaylist) {
                                    stringResource(R.string.scanner_undo_skipped)
                                } else {
                                    // Ends when the station's day starts again ("Skipped until 5:00 PM").
                                    val ret = remember(skipped.tokenId) {
                                        app.hushpod.ui.scanner.skipReturnNow(skipped.dayStartHour ?: 0)
                                    }
                                    skipTexts.skipped(ret)
                                },
                                detail = skipped.title,
                                accent = MaterialTheme.colorScheme.primary,
                                onUndo = {
                                    dismissedStationUndo = null
                                    vm.undoSkip(skipped.tokenId)
                                },
                                onTimeout = {
                                    if (dismissedStationUndo?.tokenId == skipped.tokenId) dismissedStationUndo = null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (isTwoPanePlayer) {
                        val leftWeight = resolveTwoPaneLeftWeight(sheetWidthDp, verticalHinge != null)
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val isWaitingForFiltering = HushCastEngineBridge.waitingForFilteringEpisodeId
                            .collectAsStateWithLifecycle().value != null
                        val isActivelyBuffering =
                            (vm.playbackState == androidx.media3.common.Player.STATE_BUFFERING && vm.playWhenReady) ||
                                isWaitingForFiltering
                        val artUri = currentChapter?.imageUrl?.takeIf { it.isNotBlank() }
                            ?: vm.mediaMetadata?.artworkUri?.toString()
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = 8.dp)
                        ) {
                            // Left Pane: Full Expressive Player + Action Toolbar
                            Box(
                                modifier = Modifier
                                    .weight(leftWeight)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = 460.dp)
                                        .fillMaxHeight()
                                        .padding(horizontal = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    BoxWithConstraints(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val reservedForText = if (maxHeight < 420.dp) 128.dp else 160.dp
                                        val fittedArt = minOf(maxWidth - 24.dp, maxHeight - reservedForText)
                                            .coerceIn(88.dp, if (isWideTabletPlayer) 300.dp else 240.dp)
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            AnimatedVisibility(
                                                visible = isCastingExternal,
                                                enter = app.hushpod.ui.theme.AppMotion.expandVerticallyIn(),
                                                exit = app.hushpod.ui.theme.AppMotion.shrinkVerticallyOut()
                                            ) {
                                                CastingBypassNoticeBanner(modifier = Modifier.padding(bottom = 8.dp))
                                            }
                                            PlayerArtworkBlock(
                                                artUri = artUri,
                                                artSize = fittedArt,
                                                cornerRadius = 24.dp,
                                                isActivelyBuffering = isActivelyBuffering,
                                                chapterLinkUrl = currentChapter?.linkUrl,
                                                onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                                                label = "twoPaneArtwork"
                                            )
                                            PlayerErrorBanner(
                                                errorMessage = vm.playerError,
                                                onRetry = { vm.retry() }
                                            )
                                            Spacer(Modifier.height(14.dp))
                                            Text(
                                                text = vm.mediaMetadata?.title?.toString() ?: "",
                                                style = Typography.titleLargeEmphasized,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = vm.mediaMetadata?.artist?.toString() ?: "",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.clickable(enabled = onOpenPodcast != null && vm.metadataOrigin != null) {
                                                    val origin = vm.metadataOrigin
                                                    if (onOpenPodcast != null && origin != null) {
                                                        dismissGracefully { onOpenPodcast(origin) }
                                                    }
                                                }
                                            )
                                            PlayerLocalPill(vm.metadataOrigin)
                                            PlayerStreamingDownloadRow(
                                                visible = vm.mediaSourceType is SourceTypeState.Streaming && !downloadBannerDismissedForEp && !isDownloaded,
                                                onDownload = {
                                                    triggerDownloadNow()
                                                    downloadBannerDismissedForEp = true
                                                }
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            SegmentNavigationLine(
                                                chapters = resolvedChapters,
                                                currentChapter = currentChapter,
                                                currentIndex = currentChapterIndex,
                                                skippedStarts = skippedChapterStarts,
                                                adWindows = sponsorRowAdWindows,
                                                activeUndo = activeUndoEvent,
                                                positionMsState = livePosState,
                                                speed = vm.speed,
                                                adjustForSpeed = adjustRemainingForSpeed,
                                                onSeekToMs = { vm.seek(it) },
                                                onSkipAd = { ad ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                    vm.seek(ad.endMs)
                                                },
                                                onUndoSkip = { undo ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                    HushCastEngineBridge.adSkipObserver.bypassAd(undo.adWindow.startMs)
                                                    HushCastEngineBridge.revertSavingsForAdStart(context, undo.adWindow.startMs)
                                                    vm.seek(undo.adWindow.startMs)
                                                    HushCastEngineBridge.clearPendingUndo()
                                                },
                                                onOpenChaptersTab = {
                                                    if (resolvedChapters.isNotEmpty()) {
                                                        chaptersScrollTargetIndex = currentChapterIndex.takeIf { it >= 0 }
                                                        companionTabKey = "CHAPTERS"
                                                    }
                                                }
                                            )
                                        }
                                    }

                                    PlayerSeekBar(
                                        positionMsState = livePosState,
                                        durationMs = durationMs,
                                        playbackSpeed = vm.speed,
                                        remainingTimeDisplay = remainingTimeDisplay,
                                        muteWindows = muteWindows,
                                        adWindows = adWindows,
                                        onSeekToMs = { vm.seek(it) },
                                        onSkipAd = { ad -> vm.seek(ad.endMs) },
                                        compact = false,
                                        chapters = resolvedChapters
                                    )
                                    PlayerFilterLine(bookFilter, episodeId)
                                    Spacer(Modifier.height(8.dp))
                                    PlayerTransportControls(
                                        isPlaying = vm.isPlaying,
                                        seekBackMs = vm.seekBackIncrement,
                                        seekForwardMs = vm.seekForwardIncrement,
                                        onSeekBack = {
                                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                            val target = SkipAwareSeekCalculator.computeBackTargetMs(
                                                fromMs = vm.livePositionNowMs(),
                                                incrementMs = vm.seekBackIncrement,
                                                skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                            )
                                            vm.seek(target)
                                        },
                                        onTogglePlay = {
                                            haptic.performHapticFeedback(
                                                if (vm.isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                                            )
                                            if (vm.isPlaying) vm.pause() else vm.play()
                                        },
                                        onSeekForward = {
                                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                            val target = SkipAwareSeekCalculator.computeForwardTargetMs(
                                                fromMs = vm.livePositionNowMs(),
                                                incrementMs = vm.seekForwardIncrement,
                                                durationMs = vm.currentDuration,
                                                skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                            )
                                            vm.seek(target)
                                        }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    PlayerActionToolbar(
                                        isLocal = isLocal,
                                        transcriptLocked = transcriptLocked,
                                        analysisPercent = shieldPercent,
                                        shortcutActions = shortcutActions,
                                        isProcessed = isProcessed,
                                        protectionActive = protectionActive,
                                        speed = vm.speed,
                                        sleepTimerMinutes = sleepTimerMinutes,
                                        isFavorite = isFavorite,
                                        isDownloaded = isDownloaded,
                                        transcriptState = transcriptState,
                                        horizontalPadding = 0.dp,
                                        isTwoPane = true,
                                        isTranscriptTabSelected = companionTabKey == "TRANSCRIPT",
                                        onToggleMoreMenu = { showMoreMenu = it },
                                        onPerformAction = ::performToolbarAction
                                    )
                                }
                            }

                            if (verticalHinge != null) {
                                val hingeWidthDp = with(density) { verticalHinge.bounds.width.toDp() }.coerceAtLeast(16.dp)
                                Box(
                                    modifier = Modifier
                                        .width(hingeWidthDp)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!verticalHinge.isOccluding) {
                                        VerticalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                        )
                                    }
                                }
                            } else {
                                VerticalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                )
                            }

                            // Right Pane: Companion Pane (Transcript / Chapters / Details / Up Next)
                            Column(
                                modifier = Modifier
                                    .weight(1f - leftWeight)
                                    .fillMaxHeight()
                            ) {
                                val selectedCompanionIdx = companionTabs.indexOfFirst { it.first == companionTabKey }.coerceAtLeast(0)
                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val tabContent: @Composable () -> Unit = {
                                        companionTabs.forEachIndexed { idx, (key, label) ->
                                            Tab(
                                                selected = selectedCompanionIdx == idx,
                                                onClick = { companionTabKey = key },
                                                text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                            )
                                        }
                                    }
                                    if (maxWidth < 440.dp) {
                                        SecondaryScrollableTabRow(
                                            selectedTabIndex = selectedCompanionIdx,
                                            edgePadding = 12.dp,
                                            minTabWidth = 64.dp,
                                            containerColor = Color.Transparent,
                                            divider = {},
                                            tabs = tabContent
                                        )
                                    } else {
                                        SecondaryTabRow(
                                            selectedTabIndex = selectedCompanionIdx,
                                            containerColor = Color.Transparent,
                                            divider = {},
                                            tabs = tabContent
                                        )
                                    }
                                }

                                AnimatedContent(
                                    targetState = companionTabKey,
                                    transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    label = "twoPaneCompanionContent"
                                ) { activeTab ->
                                    when (activeTab) {
                                        "TRANSCRIPT" -> {
                                            val autoSkipAdStarts = remember(adWindows) {
                                                HushCastEngineBridge.adSkipObserver.getActiveAutoSkipRanges()
                                                    .map { it.startMs }
                                                    .toSet()
                                            }
                                            TranscriptOverlay(
                                                state = transcriptState,
                                                episodeTitle = vm.mediaMetadata?.title?.toString() ?: "",
                                                positionMsState = livePosState,
                                                adWindows = adWindows,
                                                autoSkipAdStarts = autoSkipAdStarts,
                                                onPlayAnyway = { ad ->
                                                    HushCastEngineBridge.adSkipObserver.bypassAd(ad.startMs)
                                                    vm.seek(ad.startMs)
                                                    if (!vm.isPlaying) vm.play()
                                                },
                                                isPlaying = vm.isPlaying,
                                                muteWindows = muteWindows,
                                                onClose = { companionTabKey = "NOTES" },
                                                onSeekToMs = { vm.seek(it) },
                                                onMuteWord = if (isLocal && !bleepsBook) null else { word -> pendingWordMute = word },
                                                onShareTxt = if (isLocal) null else { lines ->
                                                    playerVm.shareTranscriptTxt(
                                                        context = context,
                                                        episodeTitle = vm.mediaMetadata?.title?.toString() ?: resources.getString(R.string.player_text_player_episode_fallback),
                                                        lines = lines
                                                    )
                                                },
                                                noWords = bookFilter?.let { filter -> { BookWordsPanel(filter, episodeId) } },
                                                onRetry = { playerVm.retryPublisherTranscript() },
                                                onProcessNow = { triggerAnalyzeNow() },
                                                onDownloadNow = { triggerDownloadNow() },
                                                embeddedInPane = true,
                                                bottomControlsPadding = 12.dp
                                            )
                                        }
                                        "UP_NEXT" -> {
                                            UpNextQueueList(
                                                showHeader = true,
                                                showNowPlayingCard = false,
                                                onOpenEpisode = { origin, id ->
                                                    dismissGracefully { onOpenEpisode(origin, id) }
                                                },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        "CHAPTERS" -> {
                                            PlayerChaptersTab(
                                                chapters = resolvedChapters,
                                                skippedPublishedStarts = skippedChapterStarts,
                                                positionMsState = livePosState,
                                                active = true,
                                                onTargetConsumed = { chaptersScrollTargetIndex = null },
                                                onToggleSkip = { pubStart, skip ->
                                                    playerVm.toggleSkippedChapter(pubStart, skip)
                                                },
                                                onSelectChapter = { ch, _ ->
                                                    vm.seek(ch.startMs)
                                                    if (!vm.isPlaying) vm.play()
                                                },
                                                targetChapterIndex = chaptersScrollTargetIndex,
                                                contentBottomPadding = 16.dp
                                            )
                                        }
                                        else -> {
                                            val desc = currentEpisodeBundle?.episode?.description
                                                ?: vm.mediaMetadata?.description?.toString()
                                                ?: ""
                                            PlayerNotesContent(
                                                localFile = currentEpisodeBundle?.episode?.takeIf { it.isLocal },
                                                description = desc,
                                                episodeSummary = episodeSummary,
                                                constrainReadingWidth = true,
                                                onOpenEpisode = {
                                                    val origin = vm.metadataOrigin
                                                    val id = vm.metadataEpisodeId
                                                    if (origin != null && id != null) {
                                                        dismissGracefully { onOpenEpisode(origin, id) }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !showTranscriptOverlay,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize()
                    ) { pageIndex ->
                        when (visibleTabs.getOrNull(pageIndex) ?: MediaPlayerTab.PLAYER) {
                            MediaPlayerTab.PLAYER -> {
                                val isWaitingForFiltering = HushCastEngineBridge.waitingForFilteringEpisodeId
                                    .collectAsStateWithLifecycle().value != null
                                val isActivelyBuffering =
                                    (vm.playbackState == androidx.media3.common.Player.STATE_BUFFERING && vm.playWhenReady) ||
                                        isWaitingForFiltering
                                val artUri = currentChapter?.imageUrl?.takeIf { it.isNotBlank() }
                                    ?: vm.mediaMetadata?.artworkUri?.toString()
                                if (isTabletopPlayer && !showTranscriptOverlay) {
                                    val density = androidx.compose.ui.platform.LocalDensity.current
                                    val hingeHeightDp = with(density) { (horizontalHinge?.bounds?.height ?: 0f).toDp() }
                                        .coerceAtLeast(16.dp)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 24.dp)
                                            .swipeUpForUpNext(enabled = true) {
                                                showQueueBottomSheet = true
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        // Top half above fold: artwork, metadata, segment navigation
                                        BoxWithConstraints(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            val artSize = minOf(maxWidth - 32.dp, maxHeight - 130.dp)
                                                .coerceIn(96.dp, 240.dp)
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                                modifier = Modifier.fillMaxSize()
                                            ) {
                                                AnimatedVisibility(
                                                    visible = isCastingExternal,
                                                    enter = app.hushpod.ui.theme.AppMotion.expandVerticallyIn(),
                                                    exit = app.hushpod.ui.theme.AppMotion.shrinkVerticallyOut()
                                                ) {
                                                    CastingBypassNoticeBanner(modifier = Modifier.padding(bottom = 8.dp))
                                                }
                                                PlayerArtworkBlock(
                                                    artUri = artUri,
                                                    artSize = artSize,
                                                    cornerRadius = 22.dp,
                                                    isActivelyBuffering = isActivelyBuffering,
                                                    chapterLinkUrl = currentChapter?.linkUrl,
                                                    onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                                                    label = "tabletopArtwork"
                                                )
                                                PlayerErrorBanner(
                                                    errorMessage = vm.playerError,
                                                    onRetry = { vm.retry() }
                                                )
                                                Spacer(Modifier.height(10.dp))
                                                Text(
                                                    text = vm.mediaMetadata?.title?.toString() ?: "",
                                                    style = Typography.titleLargeEmphasized,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = vm.mediaMetadata?.artist?.toString() ?: "",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.clickable(enabled = onOpenPodcast != null && vm.metadataOrigin != null) {
                                                        val origin = vm.metadataOrigin
                                                        if (onOpenPodcast != null && origin != null) {
                                                            dismissGracefully { onOpenPodcast(origin) }
                                                        }
                                                    }
                                                )
                                                PlayerLocalPill(vm.metadataOrigin)
                                                PlayerStreamingDownloadRow(
                                                    visible = vm.mediaSourceType is SourceTypeState.Streaming && !downloadBannerDismissedForEp && !isDownloaded,
                                                    onDownload = {
                                                        triggerDownloadNow()
                                                        downloadBannerDismissedForEp = true
                                                    }
                                                )
                                                SegmentNavigationLine(
                                                    chapters = resolvedChapters,
                                                    currentChapter = currentChapter,
                                                    currentIndex = currentChapterIndex,
                                                    skippedStarts = skippedChapterStarts,
                                                    adWindows = sponsorRowAdWindows,
                                                    activeUndo = activeUndoEvent,
                                                    positionMsState = livePosState,
                                                    speed = vm.speed,
                                                    adjustForSpeed = adjustRemainingForSpeed,
                                                    onSeekToMs = { vm.seek(it) },
                                                    onSkipAd = { ad ->
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        vm.seek(ad.endMs)
                                                    },
                                                    onUndoSkip = { undo ->
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        HushCastEngineBridge.adSkipObserver.bypassAd(undo.adWindow.startMs)
                                                        HushCastEngineBridge.revertSavingsForAdStart(context, undo.adWindow.startMs)
                                                        vm.seek(undo.adWindow.startMs)
                                                        HushCastEngineBridge.clearPendingUndo()
                                                    },
                                                    onOpenChaptersTab = {
                                                        if (MediaPlayerTab.CHAPTERS in visibleTabs) {
                                                            chaptersScrollTargetIndex = currentChapterIndex.takeIf { it >= 0 }
                                                            selectedTab = MediaPlayerTab.CHAPTERS
                                                        }
                                                    }
                                                )
                                            }
                                        }

                                        Spacer(Modifier.height(hingeHeightDp))

                                        // Bottom half below fold: seek bar + transport controls
                                        BoxWithConstraints(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .widthIn(max = 520.dp)
                                            ) {
                                                PlayerSeekBar(
                                                    positionMsState = livePosState,
                                                    durationMs = durationMs,
                                                    playbackSpeed = vm.speed,
                                                    remainingTimeDisplay = remainingTimeDisplay,
                                                    muteWindows = muteWindows,
                                                    adWindows = adWindows,
                                                    onSeekToMs = { vm.seek(it) },
                                                    onSkipAd = { ad -> vm.seek(ad.endMs) },
                                                    compact = false,
                                                    chapters = resolvedChapters
                                                )
                                                PlayerFilterLine(bookFilter, episodeId)
                                                Spacer(Modifier.height(12.dp))
                                                PlayerTransportControls(
                                                    isPlaying = vm.isPlaying,
                                                    seekBackMs = vm.seekBackIncrement,
                                                    seekForwardMs = vm.seekForwardIncrement,
                                                    compact = this@BoxWithConstraints.maxHeight < 240.dp,
                                                    onSeekBack = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        val target = SkipAwareSeekCalculator.computeBackTargetMs(
                                                            fromMs = vm.livePositionNowMs(),
                                                            incrementMs = vm.seekBackIncrement,
                                                            skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                                        )
                                                        vm.seek(target)
                                                    },
                                                    onTogglePlay = {
                                                        haptic.performHapticFeedback(
                                                            if (vm.isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                                                        )
                                                        if (vm.isPlaying) vm.pause() else vm.play()
                                                    },
                                                    onSeekForward = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        val target = SkipAwareSeekCalculator.computeForwardTargetMs(
                                                            fromMs = vm.livePositionNowMs(),
                                                            incrementMs = vm.seekForwardIncrement,
                                                            durationMs = vm.currentDuration,
                                                            skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                                        )
                                                        vm.seek(target)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                } else if (isCompactHeightLandscape && !showTranscriptOverlay) {
                                    // Two-column landscape player layout to fix tight vertical spacing
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 20.dp, vertical = 4.dp)
                                            .swipeUpForUpNext(enabled = true) {
                                                showQueueBottomSheet = true
                                            },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(20.dp)
                                    ) {
                                        // Left column: Square artwork scaled to available height
                                        BoxWithConstraints(
                                            modifier = Modifier
                                                .weight(0.36f)
                                                .fillMaxHeight(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            val artSize = minOf(maxWidth, maxHeight - 8.dp)
                                                .coerceIn(80.dp, 200.dp)
                                            PlayerArtworkBlock(
                                                artUri = artUri,
                                                artSize = artSize,
                                                cornerRadius = 20.dp,
                                                isActivelyBuffering = isActivelyBuffering,
                                                chapterLinkUrl = currentChapter?.linkUrl,
                                                onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                                                label = "landscapeArtwork"
                                            )
                                        }

                                        // Right column: Title + Show + Segment + Seekbar + Transport
                                        Column(
                                            modifier = Modifier
                                                .weight(0.64f)
                                                .fillMaxHeight(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                AnimatedVisibility(
                                                    visible = isCastingExternal,
                                                    enter = app.hushpod.ui.theme.AppMotion.expandVerticallyIn(),
                                                    exit = app.hushpod.ui.theme.AppMotion.shrinkVerticallyOut()
                                                ) {
                                                    CastingBypassNoticeBanner(modifier = Modifier.padding(bottom = 4.dp))
                                                }
                                                PlayerErrorBanner(
                                                    errorMessage = vm.playerError,
                                                    onRetry = { vm.retry() }
                                                )
                                                Text(
                                                    text = vm.mediaMetadata?.title?.toString() ?: "",
                                                    style = Typography.titleMediumEmphasized,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = vm.mediaMetadata?.artist?.toString() ?: "",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.clickable(enabled = onOpenPodcast != null && vm.metadataOrigin != null) {
                                                        val origin = vm.metadataOrigin
                                                        if (onOpenPodcast != null && origin != null) {
                                                            dismissGracefully { onOpenPodcast(origin) }
                                                        }
                                                    }
                                                )
                                                PlayerLocalPill(vm.metadataOrigin, small = true)
                                                PlayerStreamingDownloadRow(
                                                    visible = vm.mediaSourceType is SourceTypeState.Streaming && !downloadBannerDismissedForEp && !isDownloaded,
                                                    onDownload = {
                                                        triggerDownloadNow()
                                                        downloadBannerDismissedForEp = true
                                                    }
                                                )
                                                SegmentNavigationLine(
                                                    chapters = resolvedChapters,
                                                    currentChapter = currentChapter,
                                                    currentIndex = currentChapterIndex,
                                                    skippedStarts = skippedChapterStarts,
                                                    adWindows = sponsorRowAdWindows,
                                                    activeUndo = activeUndoEvent,
                                                    positionMsState = livePosState,
                                                    speed = vm.speed,
                                                    adjustForSpeed = adjustRemainingForSpeed,
                                                    onSeekToMs = { vm.seek(it) },
                                                    onSkipAd = { ad ->
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        vm.seek(ad.endMs)
                                                    },
                                                    onUndoSkip = { undo ->
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        HushCastEngineBridge.adSkipObserver.bypassAd(undo.adWindow.startMs)
                                                        HushCastEngineBridge.revertSavingsForAdStart(context, undo.adWindow.startMs)
                                                        vm.seek(undo.adWindow.startMs)
                                                        HushCastEngineBridge.clearPendingUndo()
                                                    },
                                                    onOpenChaptersTab = {
                                                        if (MediaPlayerTab.CHAPTERS in visibleTabs) {
                                                            chaptersScrollTargetIndex = currentChapterIndex.takeIf { it >= 0 }
                                                            selectedTab = MediaPlayerTab.CHAPTERS
                                                        }
                                                    }
                                                )
                                            }

                                            PlayerSeekBar(
                                                positionMsState = livePosState,
                                                durationMs = durationMs,
                                                playbackSpeed = vm.speed,
                                                remainingTimeDisplay = remainingTimeDisplay,
                                                muteWindows = muteWindows,
                                                adWindows = adWindows,
                                                onSeekToMs = { vm.seek(it) },
                                                onSkipAd = { ad -> vm.seek(ad.endMs) },
                                                compact = true,
                                                chapters = resolvedChapters
                                            )
                                            PlayerFilterLine(bookFilter, episodeId)

                                            PlayerTransportControls(
                                                isPlaying = vm.isPlaying,
                                                seekBackMs = vm.seekBackIncrement,
                                                seekForwardMs = vm.seekForwardIncrement,
                                                compact = true,
                                                onSeekBack = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                    val target = SkipAwareSeekCalculator.computeBackTargetMs(
                                                        fromMs = vm.livePositionNowMs(),
                                                        incrementMs = vm.seekBackIncrement,
                                                        skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                                    )
                                                    vm.seek(target)
                                                },
                                                onTogglePlay = {
                                                    haptic.performHapticFeedback(
                                                        if (vm.isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                                                    )
                                                    if (vm.isPlaying) vm.pause() else vm.play()
                                                },
                                                onSeekForward = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                    val target = SkipAwareSeekCalculator.computeForwardTargetMs(
                                                        fromMs = vm.livePositionNowMs(),
                                                        incrementMs = vm.seekForwardIncrement,
                                                        durationMs = vm.currentDuration,
                                                        skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                                    )
                                                    vm.seek(target)
                                                }
                                            )
                                        }
                                    }
                                } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .swipeUpForUpNext(enabled = !showTranscriptOverlay) {
                                            showQueueBottomSheet = true
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    // Top area: Artwork + Titles + Skip pill (or TranscriptOverlay when open)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 20.dp)
                                                .graphicsLayer { alpha = chromeAlpha },
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            androidx.compose.foundation.layout.BoxWithConstraints(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxWidth()
                                            ) {
                                            // R7: the artwork takes the room the text below leaves, instead of a fixed 300 dp.
                                            val reservedForText = if (compactLayout) 110.dp else 200.dp
                                            val fittedArt = minOf(maxWidth, maxHeight - reservedForText)
                                                .coerceIn(if (compactLayout) 96.dp else 160.dp, 420.dp)
                                            Column(
                                                modifier = Modifier.fillMaxSize(),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                AnimatedVisibility(
                                                    visible = isCastingExternal,
                                                    enter = app.hushpod.ui.theme.AppMotion.expandVerticallyIn(),
                                                    exit = app.hushpod.ui.theme.AppMotion.shrinkVerticallyOut()
                                                ) {
                                                    CastingBypassNoticeBanner(modifier = Modifier.padding(bottom = 8.dp))
                                                }

                                                // Artwork with chapter image cross-fade & link button (C3) + swipe-up for Up Next (M4)
                                                Box(
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    val artSize = fittedArt
                                                    val artUri = currentChapter?.imageUrl?.takeIf { it.isNotBlank() }
                                                        ?: vm.mediaMetadata?.artworkUri?.toString()
                                                    val isWaitingForFiltering = HushCastEngineBridge.waitingForFilteringEpisodeId
                                                        .collectAsStateWithLifecycle().value != null
                                                    val isActivelyBuffering =
                                                        (vm.playbackState == androidx.media3.common.Player.STATE_BUFFERING && vm.playWhenReady) ||
                                                            isWaitingForFiltering
                                                    var showBufferingOverlay by remember { mutableStateOf(false) }
                                                    LaunchedEffect(isActivelyBuffering) {
                                                        if (isActivelyBuffering) {
                                                            kotlinx.coroutines.delay(300L)
                                                            showBufferingOverlay = true
                                                        } else {
                                                            showBufferingOverlay = false
                                                        }
                                                    }

                                                    val artSharedMod = if (sharedScope != null && playerVisScope != null && episodeId.isNotBlank()) {
                                                        with(sharedScope) {
                                                            Modifier.sharedElement(
                                                                sharedContentState = rememberSharedContentState("player_artwork_$episodeId"),
                                                                animatedVisibilityScope = playerVisScope,
                                                                boundsTransform = sharedBounds
                                                            )
                                                        }
                                                    } else Modifier
                                                    Box(
                                                        modifier = Modifier.size(artSize).then(artSharedMod),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        AnimatedContent(
                                                            transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                                                            targetState = artUri,
                                                            label = "playerArtwork"
                                                        ) { uri ->
                                                            ShimmerAsyncImage(
                                                                modifier = Modifier
                                                                    .size(artSize)
                                                                    .clip(RoundedCornerShape(if (compactLayout) 16.dp else 28.dp)),
                                                                model = uri,
                                                                contentDescription = null,
                                                                contentScale = ContentScale.Crop
                                                            )
                                                        }
                                                        if (showBufferingOverlay) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .matchParentSize()
                                                                    .clip(RoundedCornerShape(if (compactLayout) 16.dp else 28.dp))
                                                                    .background(Color.Black.copy(alpha = 0.35f)),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                ContainedLoadingIndicator(Modifier.size(artSize / 3))
                                                            }
                                                        }
                                                    }

                                                    val chapterUrl = currentChapter?.linkUrl
                                                    if (!chapterUrl.isNullOrBlank()) {
                                                        FilledTonalIconButton(
                                                            onClick = { runCatching { uriHandler.openUri(chapterUrl) } },
                                                            modifier = Modifier
                                                                .align(Alignment.BottomEnd)
                                                                .padding(8.dp)
                                                                .size(48.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                                contentDescription = stringResource(R.string.player_text_chapter_open_link)
                                                            )
                                                        }
                                                    }
                                                }

                                                vm.playerError?.let { errMsg ->
                                                    Spacer(Modifier.height(8.dp))
                                                    Surface(
                                                        shape = RoundedCornerShape(12.dp),
                                                        color = MaterialTheme.colorScheme.errorContainer,
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.SpaceBetween
                                                        ) {
                                                            Text(
                                                                text = errMsg,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            TextButton(onClick = { vm.retry() }) {
                                                                Text(stringResource(R.string.scanner_action_retry), color = MaterialTheme.colorScheme.onErrorContainer)
                                                            }
                                                        }
                                                    }
                                                }

                                                Spacer(Modifier.height(if (compactLayout) 10.dp else 20.dp))

                                                // Episode title
                                                val titleSharedMod = if (sharedScope != null && playerVisScope != null && episodeId.isNotBlank()) {
                                                    with(sharedScope) {
                                                        Modifier.sharedElement(
                                                            sharedContentState = rememberSharedContentState("player_title_$episodeId"),
                                                            animatedVisibilityScope = playerVisScope,
                                                            boundsTransform = sharedBounds
                                                        )
                                                    }
                                                } else Modifier
                                                Text(
                                                    text = vm.mediaMetadata?.title?.toString() ?: "",
                                                    style = if (compactLayout) Typography.titleMediumEmphasized else Typography.headlineSmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    // R7: centered like the podcast name and chapter row below it.
                                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                    modifier = Modifier.fillMaxWidth().then(titleSharedMod)
                                                )

                                                Spacer(Modifier.height(6.dp))

                                                // Podcast name + single-line streaming notice (I11)
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center,
                                                    modifier = Modifier
                                                        .clickable(enabled = onOpenPodcast != null && vm.metadataOrigin != null) {
                                                            val origin = vm.metadataOrigin
                                                            if (onOpenPodcast != null && origin != null) {
                                                                dismissGracefully { onOpenPodcast(origin) }
                                                            }
                                                        }
                                                ) {
                                                    Text(
                                                        text = vm.mediaMetadata?.artist?.toString() ?: "",
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                PlayerLocalPill(vm.metadataOrigin)
                                                // Item 14: hidden once the file is on the phone (the stream
                                                // item is swapped for the file a moment later).
                                                if (vm.mediaSourceType is SourceTypeState.Streaming && !downloadBannerDismissedForEp && !isDownloaded) {
                                                    Spacer(Modifier.height(4.dp))
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        Text(
                                                            text = stringResource(R.string.common_streaming),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                        // Item 14: a 32 dp pill inside a 48 dp touch target, announced as a button.
                                                        // The 48 dp box gives the pill's extended touch area room.
                                                        Box(
                                                            modifier = Modifier.heightIn(min = 48.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                        Surface(
                                                            shape = RoundedCornerShape(50),
                                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            modifier = Modifier
                                                                .heightIn(min = 32.dp)
                                                                .clip(RoundedCornerShape(50))
                                                                .clickable(
                                                                    role = androidx.compose.ui.semantics.Role.Button,
                                                                    onClickLabel = stringResource(R.string.player_text_player_download_episode)
                                                                ) {
                                                                    triggerDownloadNow()
                                                                    downloadBannerDismissedForEp = true
                                                                }
                                                        ) {
                                                            Row(
                                                                modifier = Modifier
                                                                    .heightIn(min = 32.dp)
                                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Rounded.Download,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.size(16.dp)
                                                                )
                                                                Text(
                                                                    text = stringResource(R.string.common_action_download),
                                                                    style = MaterialTheme.typography.labelLarge
                                                                )
                                                            }
                                                        }
                                                        }
                                                    }
                                                }

                                                // C2 / Segment row: chapters + inline sponsor skip / undo
                                                SegmentNavigationLine(
                                                    chapters = resolvedChapters,
                                                    currentChapter = currentChapter,
                                                    currentIndex = currentChapterIndex,
                                                    skippedStarts = skippedChapterStarts,
                                                    adWindows = sponsorRowAdWindows,
                                                    activeUndo = activeUndoEvent,
                                                    positionMsState = livePosState,
                                                    speed = vm.speed,
                                                    adjustForSpeed = adjustRemainingForSpeed,
                                                    onSeekToMs = { vm.seek(it) },
                                                    onSkipAd = { ad ->
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        vm.seek(ad.endMs)
                                                    },
                                                    onUndoSkip = { undo ->
                                                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                        HushCastEngineBridge.adSkipObserver.bypassAd(undo.adWindow.startMs)
                                                        HushCastEngineBridge.revertSavingsForAdStart(context, undo.adWindow.startMs)
                                                        vm.seek(undo.adWindow.startMs)
                                                        HushCastEngineBridge.clearPendingUndo()
                                                    },
                                                    onOpenChaptersTab = {
                                                        if (MediaPlayerTab.CHAPTERS in visibleTabs) {
                                                            chaptersScrollTargetIndex = currentChapterIndex.takeIf { it >= 0 }
                                                            selectedTab = MediaPlayerTab.CHAPTERS
                                                        }
                                                    }
                                                )
                                            }

                                            }
                                        }

                                        // T2: TranscriptOverlay fills only the top area above the pinned seek bar & transport
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = showTranscriptOverlay,
                                            enter = slideInVertically(
                                                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                                            ) { it / 6 } + fadeIn(
                                                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()
                                            ),
                                            exit = slideOutVertically(
                                                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                                            ) { it / 6 } + fadeOut(
                                                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()
                                            )
                                        ) {
                                            // T3: which sponsor blocks will auto-skip, so they get "Play anyway".
                                            val autoSkipAdStarts = remember(adWindows, showTranscriptOverlay) {
                                                HushCastEngineBridge.adSkipObserver.getActiveAutoSkipRanges()
                                                    .map { it.startMs }
                                                    .toSet()
                                            }
                                            TranscriptOverlay(
                                                state = transcriptState,
                                                episodeTitle = vm.mediaMetadata?.title?.toString() ?: "",
                                                positionMsState = livePosState,
                                                adWindows = adWindows,
                                                autoSkipAdStarts = autoSkipAdStarts,
                                                onPlayAnyway = { ad ->
                                                    // Same as Undo: let this block play once, from its start.
                                                    HushCastEngineBridge.adSkipObserver.bypassAd(ad.startMs)
                                                    vm.seek(ad.startMs)
                                                    if (!vm.isPlaying) vm.play()
                                                },
                                                isPlaying = vm.isPlaying,
                                                muteWindows = muteWindows,
                                                onClose = { showTranscriptOverlay = false },
                                                onSeekToMs = { vm.seek(it) },
                                                onMuteWord = if (isLocal && !bleepsBook) null else { word -> pendingWordMute = word },
                                                onShareTxt = if (isLocal) null else { lines ->
                                                    playerVm.shareTranscriptTxt(
                                                        context = context,
                                                        episodeTitle = vm.mediaMetadata?.title?.toString() ?: resources.getString(R.string.player_text_player_episode_fallback),
                                                        lines = lines
                                                    )
                                                },
                                                noWords = bookFilter?.let { filter -> { BookWordsPanel(filter, episodeId) } },
                                                onRetry = { playerVm.retryPublisherTranscript() },
                                                onProcessNow = {
                                                    showTranscriptOverlay = false
                                                    triggerAnalyzeNow()
                                                },
                                                onDownloadNow = {
                                                    showTranscriptOverlay = false
                                                    triggerDownloadNow()
                                                },
                                                bottomControlsPadding = 12.dp
                                            )
                                        }
                                    }

                                    // Seek bar & Transport (always pinned & clickable below TranscriptOverlay)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp)
                                            .graphicsLayer {
                                                scaleX = transportScale
                                                scaleY = transportScale
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        val scrubSharedMod = if (sharedScope != null && playerVisScope != null) {
                                            with(sharedScope) {
                                                Modifier.sharedElement(
                                                    sharedContentState = rememberSharedContentState("player_scrub_bar"),
                                                    animatedVisibilityScope = playerVisScope,
                                                    boundsTransform = sharedBounds
                                                )
                                            }
                                        } else Modifier
                                        Box(Modifier.fillMaxWidth().then(scrubSharedMod)) {
                                            PlayerSeekBar(
                                                positionMsState = livePosState,
                                                durationMs = durationMs,
                                                playbackSpeed = vm.speed,
                                                remainingTimeDisplay = remainingTimeDisplay,
                                                muteWindows = muteWindows,
                                                adWindows = adWindows,
                                                onSeekToMs = { vm.seek(it) },
                                                onSkipAd = { ad -> vm.seek(ad.endMs) },
                                                compact = showTranscriptOverlay,
                                                chapters = resolvedChapters
                                            )
                                        }
                                        if (!showTranscriptOverlay) PlayerFilterLine(bookFilter, episodeId, Modifier.padding(top = 4.dp))

                                        Spacer(Modifier.height(if (showTranscriptOverlay) 4.dp else 10.dp))

                                        PlayerTransportControls(
                                            isPlaying = vm.isPlaying,
                                            seekBackMs = vm.seekBackIncrement,
                                            seekForwardMs = vm.seekForwardIncrement,
                                            onSeekBack = {
                                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                val target = SkipAwareSeekCalculator.computeBackTargetMs(
                                                    fromMs = vm.livePositionNowMs(),
                                                    incrementMs = vm.seekBackIncrement,
                                                    skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                                )
                                                vm.seek(target)
                                            },
                                            onTogglePlay = {
                                                haptic.performHapticFeedback(
                                                    if (vm.isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                                                )
                                                if (vm.isPlaying) vm.pause() else vm.play()
                                            },
                                            onSeekForward = {
                                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                                val target = SkipAwareSeekCalculator.computeForwardTargetMs(
                                                    fromMs = vm.livePositionNowMs(),
                                                    incrementMs = vm.seekForwardIncrement,
                                                    durationMs = vm.currentDuration,
                                                    skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                                                )
                                                vm.seek(target)
                                            }
                                        )
                                    }

                                    Spacer(Modifier.height(14.dp))
                                }
                                }
                            }

                            MediaPlayerTab.NOTES -> {
                                val desc = currentEpisodeBundle?.episode?.description
                                    ?: vm.mediaMetadata?.description?.toString()
                                    ?: ""
                                PlayerNotesContent(
                                    localFile = currentEpisodeBundle?.episode?.takeIf { it.isLocal },
                                    description = desc,
                                    episodeSummary = episodeSummary,
                                    constrainReadingWidth = false,
                                    onOpenEpisode = {
                                        val origin = vm.metadataOrigin
                                        val id = vm.metadataEpisodeId
                                        if (origin != null && id != null) {
                                            dismissGracefully { onOpenEpisode(origin, id) }
                                        }
                                    }
                                )
                            }

                            MediaPlayerTab.CHAPTERS -> {
                                // S6: off-screen (the pager keeps one neighbor composed), the tab
                                // doesn't read the position at all.
                                val chaptersPageActive = pagerState.currentPage == pageIndex ||
                                    pagerState.targetPage == pageIndex
                                PlayerChaptersTab(
                                    chapters = resolvedChapters,
                                    skippedPublishedStarts = skippedChapterStarts,
                                    positionMsState = livePosState,
                                    active = chaptersPageActive,
                                    onTargetConsumed = { chaptersScrollTargetIndex = null },
                                    onToggleSkip = { pubStart, skip ->
                                        playerVm.toggleSkippedChapter(pubStart, skip)
                                    },
                                    onSelectChapter = { ch, isCurrent ->
                                        if (isCurrent) {
                                            selectedTab = MediaPlayerTab.PLAYER
                                        } else {
                                            vm.seek(ch.startMs)
                                            if (!vm.isPlaying) vm.play()
                                        }
                                    },
                                    targetChapterIndex = chaptersScrollTargetIndex,
                                    contentBottomPadding = 16.dp
                                )
                            }
                        }
                    }
                    }
                }

                // M5: one bottom slot switching toolbar (Playing) <-> mini playback strip (other tabs).
                // It follows the tab being swiped to (targetPage), and keeps the taller of the two
                // heights, so switching never resizes the pager above it.  T2: it slides away while
                // the transcript is open instead of popping out.
                AnimatedVisibility(
                    visible = !isTwoPanePlayer && !showTranscriptOverlay,
                    enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
                ) {
                    val bottomSlotFadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val targetIsPlaying = (visibleTabs.getOrNull(pagerState.targetPage) ?: MediaPlayerTab.PLAYER) ==
                        MediaPlayerTab.PLAYER
                    AnimatedContent(
                        targetState = targetIsPlaying,
                        transitionSpec = {
                            fadeIn(animationSpec = bottomSlotFadeSpec) togetherWith
                                fadeOut(animationSpec = bottomSlotFadeSpec)
                        },
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = with(density) { slotMinHeightPx.toDp() }),
                        label = "playerBottomSlot"
                    ) { isPlayingTab ->
                      Box(
                          modifier = Modifier.onSizeChanged { size ->
                              if (size.height > slotMinHeightPx) slotMinHeightPx = size.height
                          }
                      ) {
                        if (isPlayingTab) {
                          Column(
                              horizontalAlignment = Alignment.CenterHorizontally,
                              modifier = Modifier.swipeUpForUpNext(enabled = !showTranscriptOverlay) {
                                  showQueueBottomSheet = true
                              }
                          ) {
                            PlayerActionToolbar(
                                isLocal = isLocal,
                                transcriptLocked = transcriptLocked,
                                analysisPercent = shieldPercent,
                                shortcutActions = shortcutActions,
                                isProcessed = isProcessed,
                                protectionActive = protectionActive,
                                speed = vm.speed,
                                sleepTimerMinutes = sleepTimerMinutes,
                                isFavorite = isFavorite,
                                isDownloaded = isDownloaded,
                                transcriptState = transcriptState,
                                compact = isCompactHeightLandscape,
                                onToggleMoreMenu = { showMoreMenu = it },
                                onPerformAction = ::performToolbarAction
                            )
                          }
                        } else {
                            // Mini playback strip for Details / Chapters tabs
                            Surface(
                                tonalElevation = 2.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { selectedTab = MediaPlayerTab.PLAYER }
                                    ) {
                                        Text(
                                            text = vm.mediaMetadata?.title?.toString() ?: "",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = currentChapter?.title ?: (vm.mediaMetadata?.artist?.toString() ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { vm.seekBack() },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Replay10, contentDescription = stringResource(R.string.common_action_seek_back))
                                        }
                                        FilledIconToggleButton(
                                            checked = vm.isPlaying,
                                            onCheckedChange = {
                                                if (vm.isPlaying) vm.pause() else vm.play()
                                            },
                                            shapes = IconButtonDefaults.toggleableShapes(),
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = if (vm.isPlaying) stringResource(R.string.common_action_pause) else stringResource(R.string.common_action_play)
                                            )
                                        }
                                        IconButton(
                                            onClick = { vm.seekForward() },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Forward10, contentDescription = stringResource(R.string.common_action_seek_forward))
                                        }
                                    }
                                }
                            }
                        }
                      }
                    }
                }
            }

            val showOffTabUndo = !isTwoPaneActive && activeUndoEvent != null &&
                (selectedTab != MediaPlayerTab.PLAYER || showTranscriptOverlay)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        // Above the bottom slot (measured, so a taller toolbar or larger font
                        // doesn't overlap it); over the transcript, which hides that slot.
                        bottom = if (showTranscriptOverlay) {
                            12.dp
                        } else {
                            with(androidx.compose.ui.platform.LocalDensity.current) { slotMinHeightPx.toDp() } + 12.dp
                        }
                    )
            ) {
                var lastUndo by remember { mutableStateOf<app.hushpod.automute.dsp.AdSkipEvent?>(null) }
                if (activeUndoEvent != null) lastUndo = activeUndoEvent
                androidx.compose.animation.AnimatedVisibility(
                    visible = showOffTabUndo,
                    enter = slideInVertically(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                    ) { it } + fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = slideOutVertically(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                    ) { it } + fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    val undo = activeUndoEvent ?: lastUndo
                    if (undo != null) {
                        OneTapUndoAdSkipBanner(
                            event = undo,
                            onUndo = {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                HushCastEngineBridge.adSkipObserver.bypassAd(undo.adWindow.startMs)
                                HushCastEngineBridge.revertSavingsForAdStart(context, undo.adWindow.startMs)
                                vm.seek(undo.adWindow.startMs)
                                HushCastEngineBridge.clearPendingUndo()
                            },
                            onDismiss = { HushCastEngineBridge.clearPendingUndo() }
                        )
                    }
                }
            }
            }
            }
        }
    }

    // Bottom sheets & dialogs
    if (showMoreMenu) {
        PlayerMoreActionsSheet(
            isLocal = isLocal,
            transcriptLocked = transcriptLocked,
            overflowActions = overflowActions,
            isProcessed = isProcessed,
            protectionActive = protectionActive,
            isFavorite = isFavorite,
            isDownloaded = isDownloaded,
            onPerformAction = ::performToolbarAction,
            onOpenCustomize = { showCustomizeSheet = true },
            onDismiss = { showMoreMenu = false }
        )
    }
    if (showSleepTimerBottomSheet) {
        MediaPlayerSleepTimerBottomSheet { showSleepTimerBottomSheet = false }
    }
    if (showSpeedBottomSheet) {
        MediaPlayerSpeedBottomSheet { showSpeedBottomSheet = false }
    }
    if (showQueueBottomSheet) {
        if (scannerEnabled) {
            app.hushpod.ui.scanner.UnifiedLineupSheet(
                onOpenEpisode = { origin, id -> dismissGracefully { onOpenEpisode(origin, id) } },
                onEditStation = { details ->
                    showQueueBottomSheet = false
                    editingStationFromPlayer = details
                },
                onDismiss = { showQueueBottomSheet = false }
            )
        } else {
            MediaPlayerQueueBottomSheet(
                onOpenEpisode = { origin, id -> dismissGracefully { onOpenEpisode(origin, id) } },
                onDismiss = { showQueueBottomSheet = false }
            )
        }
    }
    editingStationFromPlayer?.let { details ->
        val editedId = details.station.id
        app.hushpod.ui.scanner.StationEditorSheet(
            details = details,
            allStations = scannerStations,
            db = appDb,
            settingsRepository = settingsRepository,
            onSaved = {
                // No re-tune; the service refreshes what plays after the current episode.
                editingStationFromPlayer = null
            },
            onDeleted = {
                editingStationFromPlayer = null
                if (activeSourceRaw == "station:$editedId") {
                    vm.tuneSource(app.hushpod.background.PlaybackStatePrefs.SOURCE_UP_NEXT, autoPlay = false)
                }
            },
            onShare = { toShare ->
                editingStationFromPlayer = null
                sharingStationFromPlayer = toShare
            },
            onDismiss = { editingStationFromPlayer = null }
        )
    }
    sharingStationFromPlayer?.let { details ->
        app.hushpod.ui.scanner.StationShareSheet(
            details = details,
            db = appDb,
            onDismiss = { sharingStationFromPlayer = null }
        )
    }
    if (showCustomizeSheet) {
        PlayerCustomizeSheet(
            tabsConfig = playerTabsConfig,
            onUpdateTabs = { updated ->
                scope.launch { settingsRepository.behavior.setPlayerTabsConfig(updated) }
            },
            actionsOrder = orderedAllActions,
            availableActions = availablePlayerActions,
            onUpdateActions = { updated ->
                scope.launch { settingsRepository.behavior.setPlayerToolbarActions(updated) }
            },
            onDismiss = { showCustomizeSheet = false }
        )
    }
    var pendingCloudReprocessStage by remember { mutableStateOf<String?>(null) }
    var showCloudReprocessWarning by remember { mutableStateOf(false) }

    if (showCloudReprocessWarning) {
        val stageToRun = pendingCloudReprocessStage
        AlertDialog(
            onDismissRequest = {
                showCloudReprocessWarning = false
                pendingCloudReprocessStage = null
            },
            title = { Text(androidx.compose.ui.res.stringResource(app.hushpod.R.string.hushcast_reprocess_cloud_title)) },
            text = { Text(androidx.compose.ui.res.stringResource(app.hushpod.R.string.hushcast_reprocess_cloud_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showCloudReprocessWarning = false
                        pendingCloudReprocessStage = null
                        if (stageToRun != null) {
                            scope.launch {
                                app.hushpod.ui.hushcast.HushCastAnalyze.start(
                                    context = context,
                                    db = appDb,
                                    episodeId = episodeId,
                                    actionMode = HushCastEngineBridge.defaultActionMode,
                                    reprocessStage = stageToRun,
                                    forceCloudReprocess = true
                                )
                            }
                        } else {
                            triggerAnalyzeNow(forceCloudReprocess = true)
                        }
                    }
                ) {
                    Text(androidx.compose.ui.res.stringResource(app.hushpod.R.string.hushcast_reprocess_cloud_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCloudReprocessWarning = false
                        pendingCloudReprocessStage = null
                    }
                ) {
                    Text(androidx.compose.ui.res.stringResource(android.R.string.cancel))
                }
            }
        )
    }

    if (showPlusForReading) PlusOfferSheet(onDismiss = { showPlusForReading = false })
    if (showHushCastSheet && isLocal) {
        bookFilter?.let { BleepingSheet(it, episodeId, onDismiss = { showHushCastSheet = false }) }
    } else if (showHushCastSheet) {
        PlayerHushCastSheet(
            episodeId = episodeId,
            episodeTitle = vm.mediaMetadata?.title?.toString() ?: "",
            origin = vm.metadataOrigin ?: "",
            isDownloaded = isDownloaded,
            analysisStatus = analysisStatus,
            muteSegments = muteEntities,
            adSegments = adEntities,
            chapters = resolvedChapters,
            transcriptBlob = wordIndexBlob,
            settingsRepository = settingsRepository,
            devMode = devMode,
            onProcessNow = {
                showHushCastSheet = false
                triggerAnalyzeNow(forceCloudReprocess = false)
            },
            onReprocessNow = {
                showHushCastSheet = false
                val shouldWarn = app.hushpod.background.work.CloudForcePolicy.shouldShowCloudHoursWarning(
                    workerMode = app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context),
                    isWorkerActive = app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context),
                    isExplicitReprocess = true,
                    reprocessStage = null
                )
                if (shouldWarn) {
                    pendingCloudReprocessStage = null
                    showCloudReprocessWarning = true
                } else {
                    triggerAnalyzeNow(forceCloudReprocess = true)
                }
            },
            onProcessStage = { stage ->
                showHushCastSheet = false
                val shouldWarn = app.hushpod.background.work.CloudForcePolicy.shouldShowCloudHoursWarning(
                    workerMode = app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context),
                    isWorkerActive = app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context),
                    isExplicitReprocess = false,
                    reprocessStage = stage
                )
                if (shouldWarn) {
                    pendingCloudReprocessStage = stage
                    showCloudReprocessWarning = true
                } else {
                    scope.launch {
                        app.hushpod.ui.hushcast.HushCastAnalyze.start(
                            context = context,
                            db = appDb,
                            episodeId = episodeId,
                            actionMode = HushCastEngineBridge.defaultActionMode,
                            reprocessStage = stage,
                            forceCloudReprocess = true
                        )
                    }
                }
            },
            onCancelProcessing = {
                scope.launch { app.hushpod.ui.hushcast.HushCastAnalyze.cancel(context, episodeId) }
            },
            onDismiss = { showHushCastSheet = false }
        )
    }

    transcriptPromptState?.let { ts ->
        AlertDialog(
            onDismissRequest = { transcriptPromptState = null },
            title = {
                Text(
                    when (ts) {
                        is TranscriptLoadState.Transcribing -> stringResource(R.string.filter_working, ts.progressPercent)
                        is TranscriptLoadState.NotProcessed -> if (ts.isDownloaded) stringResource(R.string.player_text_transcript_none) else stringResource(R.string.player_text_transcript_download)
                        else -> stringResource(R.string.player_text_transcript_title)
                    }
                )
            },
            text = {
                Text(
                    when (ts) {
                        is TranscriptLoadState.Transcribing -> stringResource(R.string.filter_transcript_working)
                        is TranscriptLoadState.NotProcessed -> if (ts.isDownloaded) {
                            stringResource(R.string.filter_transcript_offer)
                        } else {
                            stringResource(R.string.player_text_transcript_download_desc)
                        }
                        else -> ""
                    }
                )
            },
            confirmButton = {
                when (ts) {
                    is TranscriptLoadState.NotProcessed -> {
                        Button(
                            onClick = {
                                transcriptPromptState = null
                                if (ts.isDownloaded) triggerAnalyzeNow() else triggerDownloadNow()
                            }
                        ) {
                            Text(if (ts.isDownloaded) stringResource(R.string.filter_action) else stringResource(R.string.common_action_download))
                        }
                    }
                    else -> {
                        TextButton(onClick = { transcriptPromptState = null }) {
                            Text(stringResource(R.string.player_text_player_ok))
                        }
                    }
                }
            },
            dismissButton = {
                if (ts is TranscriptLoadState.NotProcessed) {
                    TextButton(onClick = { transcriptPromptState = null }) {
                        Text(stringResource(R.string.common_action_cancel))
                    }
                }
            }
        )
    }

    if (showNotDownloadedDialog) {
        AlertDialog(
            onDismissRequest = { showNotDownloadedDialog = false },
            title = { Text(stringResource(R.string.filter_needs_download_title)) },
            text = { Text(stringResource(R.string.filter_needs_download_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showNotDownloadedDialog = false
                        scope.launch {
                            val method = if (HushCastPrefs.isWorkerActive(context)) {
                                DownloadAnalysisMethod.AUTO
                            } else {
                                DownloadAnalysisMethod.ON_DEVICE
                            }
                            DownloadManager.downloadEpisode(
                                context = context,
                                db = appDb,
                                episodeId = episodeId,
                                downloadMethod = method
                            )
                        }
                    }
                ) {
                    Text(stringResource(R.string.filter_download_episode))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNotDownloadedDialog = false }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            }
        )
    }

    if (showDeleteDownloadConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteDownloadConfirm = false },
            title = { Text(stringResource(R.string.player_text_player_remove_download_title)) },
            text = { Text(stringResource(R.string.player_text_player_remove_download_desc)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDownloadConfirm = false
                        currentEpisodeBundle?.episode?.let { ep ->
                            scope.launch(Dispatchers.IO) {
                                ep.craftDownloadFile(context).delete()
                                appDb.podcastEpisodeDownloads().delete(ep.id)
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.lineup_item_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDownloadConfirm = false }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            }
        )
    }

    pendingWordMute?.let { word ->
        WordMuteDialog(
            word = word,
            muteSegments = muteEntities,
            onUnmuteSegments = { ids -> playerVm.setMuteSegmentsEnabled(ids, false) },
            onAddMuteWord = { clean -> playerVm.addMuteWordRule(clean, HushCastEngineBridge.defaultActionMode) },
            onDismiss = { pendingWordMute = null }
        )
    }
}

private fun formatSegmentMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "${totalSec / 60L}:${(totalSec % 60L).toString().padStart(2, '0')}"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentNavigationLine(
    chapters: List<ResolvedChapter>,
    currentChapter: ResolvedChapter?,
    currentIndex: Int,
    skippedStarts: Set<Long>,
    adWindows: List<app.hushpod.automute.dsp.AdWindow>,
    activeUndo: app.hushpod.automute.dsp.AdSkipEvent?,
    /** S4: read only in derived state and in the progress bar's draw lambda. */
    positionMsState: androidx.compose.runtime.State<Long>,
    speed: Float,
    adjustForSpeed: Boolean,
    onSeekToMs: (Long) -> Unit,
    onSkipAd: (app.hushpod.automute.dsp.AdWindow) -> Unit,
    onUndoSkip: (app.hushpod.automute.dsp.AdSkipEvent) -> Unit,
    onOpenChaptersTab: () -> Unit
) {
    val activeAd by remember(adWindows) {
        derivedStateOf { activeAdAt(adWindows, positionMsState.value) }
    }

    val hasChapters = chapters.isNotEmpty() && currentChapter != null
    val showSponsorOrUndo = activeUndo != null || activeAd != null

    if (hasChapters) {
        Spacer(Modifier.height(8.dp))
        SegmentNavigationRowContent(
            chapters = chapters,
            currentChapter = currentChapter,
            currentIndex = currentIndex,
            skippedStarts = skippedStarts,
            activeAd = activeAd,
            activeUndo = activeUndo,
            positionMsState = positionMsState,
            speed = speed,
            adjustForSpeed = adjustForSpeed,
            onSeekToMs = onSeekToMs,
            onSkipAd = onSkipAd,
            onUndoSkip = onUndoSkip,
            onOpenChaptersTab = onOpenChaptersTab
        )
    } else {
        androidx.compose.animation.AnimatedVisibility(
            visible = showSponsorOrUndo,
            enter = expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) +
                fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(8.dp))
                SegmentNavigationRowContent(
                    chapters = chapters,
                    currentChapter = currentChapter,
                    currentIndex = currentIndex,
                    skippedStarts = skippedStarts,
                    activeAd = activeAd,
                    activeUndo = activeUndo,
                    positionMsState = positionMsState,
                    speed = speed,
                    adjustForSpeed = adjustForSpeed,
                    onSeekToMs = onSeekToMs,
                    onSkipAd = onSkipAd,
                    onUndoSkip = onUndoSkip,
                    onOpenChaptersTab = onOpenChaptersTab
                )
            }
        }
    }
}

private sealed interface SegmentCenterState {
    data class Undo(val event: app.hushpod.automute.dsp.AdSkipEvent) : SegmentCenterState
    data class Sponsor(val ad: app.hushpod.automute.dsp.AdWindow) : SegmentCenterState
    data class Chapter(val chapter: ResolvedChapter) : SegmentCenterState
    data object None : SegmentCenterState
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentNavigationRowContent(
    chapters: List<ResolvedChapter>,
    currentChapter: ResolvedChapter?,
    currentIndex: Int,
    skippedStarts: Set<Long>,
    activeAd: app.hushpod.automute.dsp.AdWindow?,
    activeUndo: app.hushpod.automute.dsp.AdSkipEvent?,
    positionMsState: androidx.compose.runtime.State<Long>,
    speed: Float,
    adjustForSpeed: Boolean,
    onSeekToMs: (Long) -> Unit,
    onSkipAd: (app.hushpod.automute.dsp.AdWindow) -> Unit,
    onUndoSkip: (app.hushpod.automute.dsp.AdSkipEvent) -> Unit,
    onOpenChaptersTab: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val prevChapter = remember(chapters, currentIndex, skippedStarts) {
        if (currentIndex <= 0) null
        else chapters.take(currentIndex).lastOrNull { it.publishedStartMs !in skippedStarts }
    }
    val nextChapter = remember(chapters, currentIndex, skippedStarts) {
        if (currentIndex < 0) null
        else chapters.drop(currentIndex + 1).firstOrNull { it.publishedStartMs !in skippedStarts }
    }

    val remMins by remember(currentChapter, speed, adjustForSpeed, positionMsState) {
        derivedStateOf {
            if (currentChapter == null) return@derivedStateOf 0L
            val positionMs = positionMsState.value
            val remainingWallMs = if (adjustForSpeed) {
                SkipAwareSeekCalculator.computeWallRemainingMs(
                    fromMs = positionMs,
                    targetEndMs = currentChapter.endMs,
                    speed = speed,
                    skipRanges = HushCastEngineBridge.getActiveSkipRanges()
                )
            } else {
                (currentChapter.endMs - positionMs).coerceAtLeast(0L)
            }
            ((remainingWallMs + 30_000L) / 60_000L).coerceAtLeast(1L)
        }
    }

    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    val skipSponsorLabel = stringResource(R.string.car_action_skip_sponsor)
    val undoSkipLabel = stringResource(R.string.car_action_undo_skip)
    val rowActions = buildList {
        if (activeAd != null) {
            add(
                androidx.compose.ui.semantics.CustomAccessibilityAction(skipSponsorLabel) {
                    onSkipAd(activeAd)
                    true
                }
            )
        }
        if (activeUndo != null) {
            add(
                androidx.compose.ui.semantics.CustomAccessibilityAction(undoSkipLabel) {
                    onUndoSkip(activeUndo)
                    true
                }
            )
        }
    }

    // The live region is on the state titles below, not on this row: the row also holds the
    // ticking "0:42 left" / "Nm left" texts, which TalkBack must not re-read on every tick.
    SymmetricSlotsRow(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                if (rowActions.isNotEmpty()) {
                    this[androidx.compose.ui.semantics.SemanticsActions.CustomActions] = rowActions
                }
            },
        start = {
            // Left slot: Undo pill (when just auto-skipped) OR ‹ previous chapter
            Box(
                modifier = Modifier
                    .animateContentSize(animationSpec = spatialSpec)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                val undo = activeUndo
                if (undo != null) {
                    val undoFrac by remember(undo) {
                        derivedStateOf {
                            val elapsed = (positionMsState.value - undo.jumpedToMs).coerceIn(0L, 8_000L)
                            1f - (elapsed / 8_000f)
                        }
                    }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onUndoSkip(undo) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f + 0.65f * undoFrac)
                        ),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.common_action_undo), style = MaterialTheme.typography.labelLarge)
                    }
                } else if (chapters.isNotEmpty()) {
                    Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        FilledTonalIconButton(
                            enabled = prevChapter != null,
                            onClick = {
                                if (prevChapter != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onSeekToMs(prevChapter.startMs)
                                }
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = stringResource(R.string.player_text_chapter_previous))
                        }
                    }
                }
        }

        },
        center = {
            // Center slot: Just auto-skipped / In a sponsor / Chapter
            val centerState: SegmentCenterState = when {
                activeUndo != null -> SegmentCenterState.Undo(activeUndo)
                activeAd != null -> SegmentCenterState.Sponsor(activeAd)
                currentChapter != null -> SegmentCenterState.Chapter(currentChapter)
                else -> SegmentCenterState.None
        }
            AnimatedContent(
                targetState = centerState,
                transitionSpec = {
                    fadeIn(animationSpec = effectsSpec) togetherWith fadeOut(animationSpec = effectsSpec)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (activeUndo == null && activeAd == null && chapters.isNotEmpty()) {
                            Modifier.clickable(onClick = onOpenChaptersTab)
                        } else {
                            Modifier
                        }
                    ),
                label = "segmentLineSwitch"
            ) { state ->
                when (state) {
                    is SegmentCenterState.Undo -> {
                        val undo = state.event
                        val savedMs = (undo.jumpedToMs - undo.jumpedFromMs).coerceAtLeast(0L)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.player_text_label_skipped, adDisplayLabel(undo.adWindow)),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.filter_saved_amount, formatSegmentMmSs(savedMs)),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                    is SegmentCenterState.Sponsor -> {
                        val ad = state.ad
                        val adDurMs = (ad.endMs - ad.startMs).coerceAtLeast(1L)
                        val remAdMs by remember(ad) {
                            derivedStateOf { (ad.endMs - positionMsState.value).coerceAtLeast(0L) }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.lineup_meta_join, stringResource(R.string.player_text_label_sponsor), adDisplayLabel(ad)),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.lineup_time_left, formatSegmentMmSs(remAdMs)),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = {
                                    ((positionMsState.value - ad.startMs).toFloat() / adDurMs.toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                color = MaterialTheme.colorScheme.tertiary,
                                trackColor = MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(3.dp),
                                drawStopIndicator = {}
                            )
                        }
                    }
                    is SegmentCenterState.Chapter -> {
                        val ch = state.chapter
                        val chapterDurMs = (ch.endMs - ch.startMs).coerceAtLeast(1L)
                        val idx = chapters.indexOf(ch).coerceAtLeast(0)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = ch.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.lineup_meta_join,
                                    stringResource(R.string.local_file_of, idx + 1, chapters.size),
                                    stringResource(R.string.lineup_time_left, stringResource(R.string.car_duration_minutes, remMins))
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = {
                                    val remainingFraction = ((ch.endMs - positionMsState.value).toFloat() /
                                        chapterDurMs.toFloat()).coerceIn(0f, 1f)
                                    1f - remainingFraction
                                },
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(3.dp),
                                drawStopIndicator = {}
                            )
                        }
                    }
                    SegmentCenterState.None -> {}
                }
        }

        },
        end = {
            // Right slot: Skip pill (when in a sponsor) OR › next chapter
            Box(
                modifier = Modifier
                    .animateContentSize(animationSpec = spatialSpec)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                val ad = activeAd
                if (ad != null && activeUndo == null) {
                    FilledTonalButton(
                        onClick = { onSkipAd(ad) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.player_text_player_skip), style = MaterialTheme.typography.labelLarge)
                    }
                } else if (chapters.isNotEmpty()) {
                    Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        FilledTonalIconButton(
                            enabled = nextChapter != null,
                            onClick = {
                                if (nextChapter != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onSeekToMs(nextChapter.startMs)
                                }
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.car_action_next_chapter))
                        }
                    }
                }
        }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerArtworkBlock(
    artUri: String?,
    artSize: Dp,
    cornerRadius: Dp,
    isActivelyBuffering: Boolean,
    chapterLinkUrl: String?,
    onOpenLink: (String) -> Unit,
    label: String = "playerArtwork"
) {
    var showBufferingOverlay by remember { mutableStateOf(false) }
    LaunchedEffect(isActivelyBuffering) {
        if (isActivelyBuffering) {
            delay(300L)
            showBufferingOverlay = true
        } else {
            showBufferingOverlay = false
        }
    }
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.size(artSize),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                targetState = artUri,
                label = label
            ) { uri ->
                ShimmerAsyncImage(
                    modifier = Modifier
                        .size(artSize)
                        .clip(RoundedCornerShape(cornerRadius)),
                    model = uri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop
                )
            }
            if (showBufferingOverlay) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(cornerRadius))
                        .background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center
                ) {
                    ContainedLoadingIndicator(Modifier.size((artSize / 3).coerceIn(28.dp, 56.dp)))
                }
            }
        }
        if (!chapterLinkUrl.isNullOrBlank()) {
            FilledTonalIconButton(
                onClick = { onOpenLink(chapterLinkUrl) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = stringResource(R.string.player_text_chapter_open_link)
                )
            }
        }
    }
}

@Composable
private fun PlayerErrorBanner(
    errorMessage: String?,
    onRetry: () -> Unit
) {
    errorMessage?.let { errMsg ->
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = errMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.scanner_action_retry), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
}

@Composable
private fun PlayerStreamingDownloadRow(
    visible: Boolean,
    onDownload: () -> Unit
) {
    if (!visible) return
    Spacer(Modifier.height(4.dp))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.common_streaming),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier.heightIn(min = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClickLabel = stringResource(R.string.player_text_player_download_episode),
                        onClick = onDownload
                    )
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.common_action_download),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerNotesContent(
    /** Set for a file from the phone, which has no show notes. */
    localFile: PodcastEpisodeModel? = null,
    description: String,
    episodeSummary: String?,
    constrainReadingWidth: Boolean,
    onOpenEpisode: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter
    ) {
        if (localFile != null) {
            Box(if (constrainReadingWidth) Modifier.widthIn(max = 680.dp) else Modifier) { PlayerLocalDetails(localFile) }
            return@Box
        }
        Column(
            modifier = Modifier
                .then(if (constrainReadingWidth) Modifier.widthIn(max = 680.dp) else Modifier)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            if (!episodeSummary.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            text = stringResource(R.string.player_text_player_summary),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = episodeSummary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            SelectionContainer {
                Text(
                    text = AnnotatedString.fromHtml(description),
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(16.dp))
            FilledTonalButton(
                onClick = onOpenEpisode,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.player_text_player_open_episode))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerTransportControls(
    isPlaying: Boolean,
    seekBackMs: Long,
    seekForwardMs: Long,
    compact: Boolean = false,
    onSeekBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekForward: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val spinSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val backIcon = when (seekBackMs) {
        5000L -> Icons.Rounded.Replay5
        10000L -> Icons.Rounded.Replay10
        30000L -> Icons.Rounded.Replay30
        else -> Icons.Rounded.Replay
    }
    val forwardIcon = when (seekForwardMs) {
        5000L -> Icons.Rounded.Forward5
        10000L -> Icons.Rounded.Forward10
        30000L -> Icons.Rounded.Forward30
        else -> Icons.Rounded.FastForward
    }

    val backSpin = remember { androidx.compose.animation.core.Animatable(0f) }
    val backScale = remember { androidx.compose.animation.core.Animatable(1f) }
    val playScale = remember { androidx.compose.animation.core.Animatable(1f) }
    val fwdSpin = remember { androidx.compose.animation.core.Animatable(0f) }
    val fwdScale = remember { androidx.compose.animation.core.Animatable(1f) }

    val seekBtnSize = if (compact) 48.dp else 60.dp
    val seekIconSize = if (compact) 24.dp else 30.dp
    val playBtnWidth = if (compact) 76.dp else 96.dp
    val playBtnHeight = if (compact) 52.dp else 68.dp
    val playIconSize = if (compact) 30.dp else 38.dp
    val spacing = if (compact) 12.dp else 16.dp

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledTonalIconButton(
            onClick = {
                onSeekBack()
                scope.launch {
                    backSpin.snapTo(-24f)
                    backSpin.animateTo(0f, animationSpec = spinSpec)
                }
                scope.launch {
                    backScale.snapTo(0.84f)
                    backScale.animateTo(1f, animationSpec = spinSpec)
                }
            },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier
                .size(seekBtnSize)
                .graphicsLayer {
                    rotationZ = backSpin.value
                    scaleX = backScale.value
                    scaleY = backScale.value
                }
        ) {
            Icon(
                imageVector = backIcon,
                contentDescription = pluralStringResource(
                    R.plurals.player_text_player_seek_back,
                    (seekBackMs / 1000L).toInt(),
                    (seekBackMs / 1000L).toInt()
                ),
                modifier = Modifier.size(seekIconSize)
            )
        }

        // R7: play/pause is an action, not a toggle, so it keeps the primary color in both states
        // (as a toggle, "paused" used the dim unchecked colors and looked disabled).
        FilledIconButton(
            onClick = {
                onTogglePlay()
                scope.launch {
                    playScale.snapTo(0.86f)
                    playScale.animateTo(1f, animationSpec = spinSpec)
                }
            },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier
                .size(width = playBtnWidth, height = playBtnHeight)
                .graphicsLayer {
                    scaleX = playScale.value
                    scaleY = playScale.value
                }
        ) {
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    (androidx.compose.animation.scaleIn(initialScale = 0.65f, animationSpec = spinSpec) +
                        fadeIn(animationSpec = effectsSpec))
                        .togetherWith(
                            androidx.compose.animation.scaleOut(targetScale = 0.65f, animationSpec = spinSpec) +
                                fadeOut(animationSpec = effectsSpec)
                        )
                },
                label = "playerPlayPauseIcon"
            ) { playing ->
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) stringResource(R.string.common_action_pause) else stringResource(R.string.common_action_play),
                    modifier = Modifier.size(playIconSize)
                )
            }
        }

        FilledTonalIconButton(
            onClick = {
                onSeekForward()
                scope.launch {
                    fwdSpin.snapTo(24f)
                    fwdSpin.animateTo(0f, animationSpec = spinSpec)
                }
                scope.launch {
                    fwdScale.snapTo(0.84f)
                    fwdScale.animateTo(1f, animationSpec = spinSpec)
                }
            },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier
                .size(seekBtnSize)
                .graphicsLayer {
                    rotationZ = fwdSpin.value
                    scaleX = fwdScale.value
                    scaleY = fwdScale.value
                }
        ) {
            Icon(
                imageVector = forwardIcon,
                contentDescription = pluralStringResource(
                    R.plurals.player_text_player_seek_forward,
                    (seekForwardMs / 1000L).toInt(),
                    (seekForwardMs / 1000L).toInt()
                ),
                modifier = Modifier.size(seekIconSize)
            )
        }
    }
}

private fun Modifier.swipeUpForUpNext(
    enabled: Boolean,
    onSwipeUp: () -> Unit
): Modifier {
    if (!enabled) return this
    return this.pointerInput(Unit) {
        val thresholdPx = 64.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            var totalDy = 0f
            var totalDx = 0f
            var triggered = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || change.isConsumed) break
                totalDy += (change.position.y - change.previousPosition.y)
                totalDx += (change.position.x - change.previousPosition.x)
                if (!triggered && totalDy < -thresholdPx &&
                    kotlin.math.abs(totalDy) > kotlin.math.abs(totalDx) * 1.5f
                ) {
                    triggered = true
                    change.consume()
                    onSwipeUp()
                }
            }
        }
    }
}

private fun playerToolbarActionIcon(
    action: PlayerToolbarAction,
    isProcessed: Boolean,
    protectionActive: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    isLocal: Boolean
) = when (action) {
    PlayerToolbarAction.HUSHCAST, PlayerToolbarAction.ANALYZE ->
        if (isLocal && !isProcessed) Icons.Rounded.RemoveModerator
        else if (isProcessed && protectionActive) Icons.Rounded.Shield else Icons.Outlined.Shield
    PlayerToolbarAction.SPEED -> Icons.Filled.Speed
    PlayerToolbarAction.SLEEP -> Icons.Filled.Bedtime
    PlayerToolbarAction.TRANSCRIPT -> Icons.Rounded.Subtitles
    PlayerToolbarAction.FAVORITE -> if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder
    PlayerToolbarAction.DOWNLOAD -> if (isDownloaded) Icons.Rounded.DownloadForOffline else Icons.Rounded.Download
    PlayerToolbarAction.GO_TO_PODCAST -> Icons.Rounded.Podcasts
    PlayerToolbarAction.EPISODE_DETAILS -> Icons.Rounded.Info
    PlayerToolbarAction.MARK_PLAYED -> Icons.Rounded.Done
}

@Composable
private fun PlayerToolbarAction.uiLabel(isLocal: Boolean, bleeps: Boolean): String =
    if (isLocal && (this == PlayerToolbarAction.HUSHCAST || this == PlayerToolbarAction.ANALYZE)) {
        stringResource(if (bleeps) R.string.local_filter_on else R.string.local_filter_off)
    } else {
        uiLabel()
    }

@Composable
private fun PlayerActionToolbar(
    isLocal: Boolean,
    /** The transcript comes with Plus, which this listener doesn't have. */
    transcriptLocked: Boolean,
    /** Processing progress while the episode is being analyzed, drawn as a ring on the HushPod icon (R16). */
    analysisPercent: Int?,
    shortcutActions: List<PlayerToolbarAction>,
    isProcessed: Boolean,
    protectionActive: Boolean,
    speed: Float,
    sleepTimerMinutes: Int?,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    transcriptState: TranscriptLoadState,
    horizontalPadding: Dp = 16.dp,
    compact: Boolean = false,
    isTwoPane: Boolean = false,
    isTranscriptTabSelected: Boolean = false,
    onToggleMoreMenu: (Boolean) -> Unit,
    onPerformAction: (PlayerToolbarAction) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = horizontalPadding,
                end = horizontalPadding,
                top = if (compact) 2.dp else 8.dp,
                bottom = if (compact) 6.dp else 14.dp
            ),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        shortcutActions.forEach { action ->
            val icon = playerToolbarActionIcon(
                action = action,
                isProcessed = isProcessed,
                protectionActive = protectionActive,
                isFavorite = isFavorite,
                isDownloaded = isDownloaded,
                isLocal = isLocal
            )

            val needsPlus = transcriptLocked && action == PlayerToolbarAction.TRANSCRIPT
            val isTranscriptUnavailable = !isTwoPane && !needsPlus && action == PlayerToolbarAction.TRANSCRIPT &&
                transcriptState !is TranscriptLoadState.Ready
            val alpha = if (isTranscriptUnavailable) 0.40f else 1f

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.alpha(alpha)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    IconButton(
                        onClick = { onPerformAction(action) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = if (needsPlus) stringResource(R.string.local_filter_transcript_plus)
                                else action.uiLabel(isLocal, bleeps = isProcessed),
                            tint = when {
                                isTwoPane && action == PlayerToolbarAction.TRANSCRIPT && isTranscriptTabSelected ->
                                    MaterialTheme.colorScheme.primary
                                action == PlayerToolbarAction.HUSHCAST && isProcessed && protectionActive ->
                                    MaterialTheme.colorScheme.primary
                                action == PlayerToolbarAction.SLEEP && sleepTimerMinutes != null ->
                                    MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    if (needsPlus) {
                        PlusCornerBadge(Modifier.align(Alignment.TopEnd).padding(4.dp).clearAndSetSemantics { })
                    }

                    if ((action == PlayerToolbarAction.HUSHCAST || action == PlayerToolbarAction.ANALYZE) && analysisPercent != null) {
                        // R16: progress traced around the HushPod icon (1.0.27 behavior).
                        val analyzingLabel = stringResource(R.string.filter_working, analysisPercent)
                        CircularProgressIndicator(
                            progress = { (analysisPercent / 100f).coerceAtLeast(0.03f) },
                            modifier = Modifier
                                .size(36.dp)
                                .semantics { contentDescription = analyzingLabel },
                            strokeWidth = 2.5.dp
                        )
                    }
                }

                val badgeText = when (action) {
                    PlayerToolbarAction.SLEEP -> sleepTimerMinutes?.let { stringResource(R.string.car_duration_minutes, it) }
                    else -> null
                }
                if (badgeText != null) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        IconButton(
            onClick = { onToggleMoreMenu(true) },
            modifier = Modifier.size(48.dp)
        ) {
            Icon(Icons.Rounded.MoreHoriz, contentDescription = stringResource(R.string.player_text_more_actions))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerMoreActionsSheet(
    isLocal: Boolean,
    transcriptLocked: Boolean,
    overflowActions: List<PlayerToolbarAction>,
    isProcessed: Boolean,
    protectionActive: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    onPerformAction: (PlayerToolbarAction) -> Unit,
    onOpenCustomize: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun hideThen(after: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion { after() }
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        PlayerSheetBlur()
        val itemColors = androidx.compose.material3.ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(androidx.compose.material3.ListItemDefaults.SegmentedGap)
        ) {
            overflowActions.forEachIndexed { idx, action ->
                androidx.compose.material3.SegmentedListItem(
                    onClick = {
                        hideThen {
                            onDismiss()
                            onPerformAction(action)
                        }
                    },
                    shapes = androidx.compose.material3.ListItemDefaults.segmentedShapes(
                        index = idx,
                        count = overflowActions.size
                    ),
                    colors = itemColors,
                    leadingContent = {
                        Icon(
                            imageVector = playerToolbarActionIcon(
                                action = action,
                                isProcessed = isProcessed,
                                protectionActive = protectionActive,
                                isFavorite = isFavorite,
                                isDownloaded = isDownloaded,
                                isLocal = isLocal
                            ),
                            contentDescription = null
                        )
                    },
                    content = { Text(action.uiLabel(isLocal, bleeps = isProcessed)) },
                    trailingContent = if (transcriptLocked && action == PlayerToolbarAction.TRANSCRIPT) {
                        { HushPodPlusMark(size = 16.dp) }
                    } else {
                        null
                    },
                    modifier = if (overflowActions.size == 1) {
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    } else {
                        Modifier.fillMaxWidth()
                    }
                )
            }
            if (overflowActions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
            }
            androidx.compose.material3.SegmentedListItem(
                onClick = {
                    hideThen {
                        onDismiss()
                        onOpenCustomize()
                    }
                },
                shapes = androidx.compose.material3.ListItemDefaults.segmentedShapes(
                    index = 0,
                    count = 1
                ),
                colors = itemColors,
                leadingContent = {
                    Icon(Icons.Rounded.Tune, contentDescription = null)
                },
                content = { Text(stringResource(R.string.player_text_customize_title)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
            )
        }
    }
}
