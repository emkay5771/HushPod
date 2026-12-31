@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package app.hushpod.ui.scanner

import app.hushpod.ui.theme.expressiveMenuShape
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.FilledTonalButton
import app.hushpod.api.db.model.StationFallback
import androidx.compose.ui.semantics.heading
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate as drawRotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import app.hushpod.ScannerLayout
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.loadResolvedMuteWindowsByEpisode
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.scanner.AudioPolicyResolver
import app.hushpod.scanner.DialChannelDescriptor
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.scanner.PlaybackOrchestrator
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.SkipReturn
import app.hushpod.scanner.StationLineupResult
import app.hushpod.scanner.StationPortabilityManager
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.scanner.pubDateMs
import app.hushpod.scanner.releasedAtMs
import app.hushpod.R
import androidx.compose.ui.res.stringResource
import app.hushpod.ui.component.PodiumSnackbarHost
import app.hushpod.ui.component.media.FloatingMediaPlayerSpacer
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.dialog.bottomsheet.ListEditBottomSheet
import app.hushpod.ui.dialog.bottomsheet.ListEditBottomSheetState
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Primary Scanner Route:
 * - Supports all 3 tactile dial styles (`THUMB_ARC` Flywheel + VFD `CH 0/N` + rounded `◂`/`▸`,
 *   `JOG` machined horizontal cylinder, `MODERN` clean M3E dock)
 * - Tappable Preset Bank (`Up Next` slot 0 + stations `01..NN` + enabled playlists with unseen accent dots + `+ New`)
 * - Editorial On Air card + active policy pills + inline "Skip episode" station dismiss + "Coming up next" preview
 * - Shared `⋮` menu (`Show playlists on Scanner`, `Edit playlist settings…`, `Scanner settings…`, `Turn off Scanner` w/ Undo)
 */
internal object ScannerTabCache {
    @Volatile
    var lastChannels: List<DialChannelDescriptor> = emptyList()

    // Instant tab switch: the first frame of every visit uses what the last visit (or the launch prewarm) saw,
    // instead of defaults that flash the starter card, the wrong dial layout and an empty dial for a few frames.
    @Volatile
    var lastStations: List<StationWithDetails>? = null
    @Volatile
    var lastScannerLists: List<app.hushpod.api.db.model.ListModel>? = null
    @Volatile
    var lastLayout: ScannerLayout? = null
    @Volatile
    var lastShowPlaylists: Boolean? = null

    /** What [lastChannels] was built from, and when, so a quick return to the tab can reuse it as is. */
    @Volatile
    var lastBuildKey: Any? = null
    @Volatile
    var lastBuiltAtMs: Long = 0L

    /**
     * Builds the channels in the background once per process, shortly after launch, so the first visit to the
     * Scanner after starting the app shows the dial and On Air card on its first frame too.
     */
    suspend fun prewarm(
        context: android.content.Context,
        db: app.hushpod.api.db.AppDatabase,
        settingsRepository: app.hushpod.SettingsRepository
    ) {
        if (lastChannels.isNotEmpty()) return
        withContext(Dispatchers.IO) {
            runCatching {
                lastLayout = settingsRepository.scanner.scannerLayout.first()
                lastShowPlaylists = settingsRepository.scanner.showPlaylistsOnScanner.first()
                lastStations = db.stations().observeActiveStations().first()
                lastScannerLists = db.lists().observeScannerLists().first()
                val active = app.hushpod.background.PlaybackStatePrefs.loadActiveSource(context)
                val built = PlaybackOrchestrator.getOrderedDialChannels(
                    db = db,
                    settingsRepository = settingsRepository,
                    context = context.applicationContext,
                    activeSourceRaw = active
                )
                if (lastChannels.isEmpty()) lastChannels = built
            }
            ScannerFeedback.prewarm(context)
        }
    }
}

/** "Skipped until tomorrow · {title} · Undo" strip state. [retune] is set when the playing episode was skipped. */
private data class SkippedUndo(
    val episodeId: String,
    val stationId: String?,
    val title: String,
    val retune: Boolean,
    /** Set when the playing episode was skipped: the service puts it back exactly (item, position, play state). */
    val tokenId: String? = null,
    /** A playlist skip only moves on to the next item: "Skipped", not "until tomorrow". */
    val isPlaylist: Boolean = false,
    /** A station skip: when the episode comes back (the station's next day start). */
    val returnsAt: SkipReturn? = null,
    /** The skipped row had "New around 8 AM": the strip says the new episode is coming instead. */
    val newEpisodeAt: LocalTime? = null,
    /** An Up Next removal from Coming up next: puts the episode back where it was. */
    val restoreToUpNext: (suspend () -> Unit)? = null
)

private const val CHANNEL_RELOAD_DEBOUNCE_MS = 120L

/** Thumb-Arc stop dots around the needle, nearest first. */
private val DOT_SLOT_OFFSETS = intArrayOf(0, 1, -1, 2, -2, 3, -3, 4, -4)

/** The tab's entry animation runs first; the refresh after it lands on a settled screen. */
private const val TAB_ENTRY_RELOAD_DELAY_MS = 450L

/** Channels built this recently, from the same data, are reused as they are when the tab is opened again. */
private const val CHANNEL_CACHE_REUSE_MS = 15_000L

/** How long the dial must rest before the service is asked to tune (one tune per flick, not per detent). */
private const val TUNE_SETTLE_MS = 180L
/** Physical dial glide easing (non-composable Animatable). */
private val DIAL_GLIDE_EASING = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun ScannerRoute(
    onOpenScannerSettings: () -> Unit,
    onTurnedOffNavigateHome: () -> Unit,
    onClickPodcast: (origin: String) -> Unit,
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit
) {
    val context = LocalContext.current
    // Configuration-aware resources for text set from callbacks (lint: LocalContextGetResourceValueCall).
    val resources = LocalResources.current
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val tapUpNextToPlay by settingsRepository.behavior.tapUpNextToPlay.collectAsState(initial = true)
    val playerVm = viewModel<MediaPlayerViewModel>()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val scannerLayout by settingsRepository.scanner.scannerLayout
        .collectAsState(initial = ScannerTabCache.lastLayout ?: ScannerLayout.THUMB_ARC)
    val showPlaylists by settingsRepository.scanner.showPlaylistsOnScanner
        .collectAsState(initial = ScannerTabCache.lastShowPlaylists ?: true)
    SideEffect {
        ScannerTabCache.lastLayout = scannerLayout
        ScannerTabCache.lastShowPlaylists = showPlaylists
    }
    val sfxEnabled by settingsRepository.scanner.sfxEnabled.collectAsState(initial = true)
    val hapticsEnabled by settingsRepository.scanner.hapticsEnabled.collectAsState(initial = true)
    val userMotionEnabled by settingsRepository.scanner.tuneMotionEnabled.collectAsState(initial = true)
    val loopAround by settingsRepository.scanner.loopAroundEnabled.collectAsState(initial = true)
    val globalSpeed by settingsRepository.behavior.playerPlaybackSpeed.collectAsState(initial = 1f)
    val motionEnabled = rememberScannerMotionEnabled(userMotionEnabled)

    LaunchedEffect(Unit) {
        PlaybackStatePrefs.loadActiveSource(context)
    }

    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val waitingEpisodeId by HushCastEngineBridge.waitingForFilteringEpisodeId.collectAsState()
    val waitingFilteringError by HushCastEngineBridge.waitingForFilteringErrorFlow.collectAsState()
    // Null until the database answers, so the starter card never flashes for people who have stations.
    val stationsOrNull by remember(db) { db.stations().observeActiveStations() }
        .collectAsState(initial = ScannerTabCache.lastStations)
    val stations = stationsOrNull.orEmpty()
    SideEffect { stationsOrNull?.let { ScannerTabCache.lastStations = it } }
    val scannerListsOrNull by remember(db) { db.lists().observeScannerLists() }
        .collectAsState(initial = ScannerTabCache.lastScannerLists)
    val scannerLists = scannerListsOrNull.orEmpty()
    SideEffect { scannerListsOrNull?.let { ScannerTabCache.lastScannerLists = it } }
    val seenTimestamps by settingsRepository.scanner.channelSeenTimestamps.collectAsState(initial = emptyMap())

    var rawChannels by remember { mutableStateOf(ScannerTabCache.lastChannels) }
    // The unseen dot compares each channel's newest content with when it was last tuned, here, so tuning
    // (which marks the channel seen) never rebuilds every lineup.
    val channels = remember(rawChannels, seenTimestamps) {
        rawChannels.map { ch ->
            val seenAt = seenTimestamps[ch.source.raw] ?: 0L
            val unseen = ch.newestContentAt > seenAt
            if (unseen == ch.hasUnseen) ch else ch.copy(hasUnseen = unseen)
        }
    }
    var tuneDirection by remember { mutableIntStateOf(1) }
    // Channel the finger is over while the dial is being dragged (UI only; nothing is tuned until release).
    var dragPreviewIndex by remember { mutableStateOf<Int?>(null) }
    // The settle job runs on viewModelScope on purpose and is NOT cancelled when the Scanner leaves
    // composition: the active source is saved before the delay, so cancelling would leave the saved
    // source (whose filter/hold/speed the service applies) pointing at a station that never tuned.
    val pendingTune = remember { arrayOfNulls<Job>(1) }

    var showNewStationWizard by remember { mutableStateOf(false) }
    var wizardTemplateId by remember { mutableStateOf<String?>(null) }
    var editingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var sharingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var importingPayload by remember { mutableStateOf<HushStationSharePayload?>(null) }
    var showPasteLinkDialog by remember { mutableStateOf(false) }
    var showReorderDialog by remember { mutableStateOf(false) }
    var showDialLayoutDialog by remember { mutableStateOf(false) }
    var showLineupSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showPresetBank by remember { mutableStateOf(false) }
    var skippedUndo by remember { mutableStateOf<SkippedUndo?>(null) }
    // Rows skipped or removed in Coming up next hide at once, per channel (source raw to episode id), until the
    // rebuilt lineup no longer lists them; a later "Restore" in Skipped today then shows them again. The in-list
    // undo strip folds away on its own (ScannerUndoStrip's timer).
    val locallyDismissed = remember { mutableStateListOf<Pair<String, String>>() }
    val density = LocalDensity.current
    val listEditState = remember { ListEditBottomSheetState() }
    val requestTurnOffScanner = LocalRequestTurnOffScanner.current
    val openNowPlaying = LocalOpenNowPlaying.current

    val openStationFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val maxBytes = 512 * 1024
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val buf = ByteArray(maxBytes + 1)
                        var total = 0
                        while (total < buf.size) {
                            val n = stream.read(buf, total, buf.size - total)
                            if (n <= 0) break
                            total += n
                        }
                        if (total > maxBytes) null
                        else StationPortabilityManager.decodePayload(String(buf, 0, total, Charsets.UTF_8))
                    }
                }.getOrNull()
            }
            if (decoded != null) {
                importingPayload = decoded
            } else {
                snackbarHostState.showSnackbar(resources.getString(R.string.scanner_import_file_error))
            }
        }
    }

    // Every channel's lineup is built in one pass (getOrderedDialChannels already had to build them for the
    // badges), so switching channels never waits on the database. This reloads only when the data behind the
    // dial changes, never because the user tuned: tuning used to restart this effect 3-5 times per flip and the
    // card showed the previous channel's episodes until the last run finished.
    //
    // Keyed only on what changes a lineup. Not on the seen timestamps (the unseen dot is computed above), not on
    // the station or playlist rows' resume pointer / updated_at (rewritten at every episode start and tune), and
    // not on Up Next: the Up Next slot is rebuilt on its own below. New drops and episodes played anywhere arrive
    // through LineupRefreshBus.
    val stationsKey = remember(stationsOrNull) {
        stationsOrNull?.map { it.copy(station = it.station.copy(resumeEpisodeId = null, updatedAt = 0L)) }
    }
    // A playlist channel doesn't use its resume pointer (its rows come from the list's items). A list's
    // updated_at stays in the key: real edits bump it.
    val listsKey = remember(scannerLists) { scannerLists.map { it.copy(resumeEpisodeId = null) } }
    // The resume pointers on their own. One that only names its station's current lead (an episode started, a
    // station was tuned) changes nothing; one that moves elsewhere (a row tapped to play) moves the lineup.
    val resumeKey = remember(stationsOrNull) {
        stationsOrNull?.associate { it.station.id to it.station.resumeEpisodeId }.orEmpty()
    }
    val builtResume = remember { arrayOfNulls<Map<String, String?>>(1) }
    val savedQueue by remember(db) { db.playbackQueue().observeQueue() }.collectAsState(initial = null)
    val upNextActive = activeSourceRaw == PlaybackStatePrefs.SOURCE_UP_NEXT
    var lineupNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        app.hushpod.scanner.LineupRefreshBus.events.collect { lineupNonce++ }
    }
    val activeMissing = channels.isNotEmpty() && channels.none { it.source.raw == activeSourceRaw }
    // Counts Up Next-only rebuilds, so a full build that started before one doesn't put back an older Up Next.
    val upNextGen = remember { IntArray(1) }
    val firstBuildOfVisit = remember { BooleanArray(1) { true } }
    LaunchedEffect(stationsKey, listsKey, showPlaylists, lineupNonce, activeMissing, resumeKey) {
        if (stationsKey == null) return@LaunchedEffect
        val buildKey = listOf(stationsKey, listsKey, showPlaylists, app.hushpod.scanner.LineupRefreshBus.version)
        if (channels.isNotEmpty() && !activeMissing) {
            val firstRun = firstBuildOfVisit[0]
            firstBuildOfVisit[0] = false
            // Back on the tab within a few seconds with nothing changed: the cached channels are current.
            if (firstRun && buildKey == ScannerTabCache.lastBuildKey &&
                android.os.SystemClock.elapsedRealtime() - ScannerTabCache.lastBuiltAtMs < CHANNEL_CACHE_REUSE_MS
            ) {
                builtResume[0] = resumeKey
                return@LaunchedEffect
            }
            if (!firstRun && buildKey == ScannerTabCache.lastBuildKey) {
                val before = builtResume[0]
                val moved = resumeKey.any { (stationId, resumeId) ->
                    resumeId != null && resumeId != before?.get(stationId) &&
                        resumeId != rawChannels.firstOrNull {
                            (it.source as? ActivePlaybackSource.Station)?.stationId == stationId
                        }?.lineup?.primaryItems?.firstOrNull()?.bundle?.episode?.id
                }
                if (!moved) {
                    builtResume[0] = resumeKey
                    return@LaunchedEffect
                }
            }
            // First run of a visit: wait out the tab's entry animation. Later: coalesce bursts (a skip writes a
            // dismissal, the queue and a resume pointer within a few ms).
            delay(if (firstRun) TAB_ENTRY_RELOAD_DELAY_MS else CHANNEL_RELOAD_DEBOUNCE_MS)
        }
        val genAtStart = upNextGen[0]
        val built = PlaybackOrchestrator.getOrderedDialChannels(
            db = db,
            settingsRepository = settingsRepository,
            context = context.applicationContext,
            activeSourceRaw = activeSourceRaw
        )
        val resolved = if (upNextGen[0] == genAtStart) {
            built
        } else {
            val newerUpNext = rawChannels.firstOrNull { it.source is ActivePlaybackSource.UpNext }
            built.map { if (it.source is ActivePlaybackSource.UpNext && newerUpNext != null) newerUpNext else it }
        }
        ScannerTabCache.lastChannels = resolved
        ScannerTabCache.lastBuildKey = buildKey
        ScannerTabCache.lastBuiltAtMs = android.os.SystemClock.elapsedRealtime()
        builtResume[0] = resumeKey
        rawChannels = resolved
        if (locallyDismissed.isNotEmpty()) {
            val listed = resolved.associate { ch ->
                ch.source.raw to HashSet<String>().apply {
                    ch.lineup?.allPlayableItems?.forEach { add(it.bundle.episode.id) }
                    ch.previewBundles.forEach { add(it.episode.id) }
                }
            }
            locallyDismissed.retainAll { (raw, id) -> listed[raw]?.contains(id) == true }
        }
    }
    // Up Next changes (add, remove, reorder, every advance) rebuild only the Up Next slot.
    LaunchedEffect(savedQueue, upNextActive) {
        if (savedQueue == null || rawChannels.none { it.source is ActivePlaybackSource.UpNext }) return@LaunchedEffect
        upNextGen[0]++
        delay(CHANNEL_RELOAD_DEBOUNCE_MS)
        val upNext = PlaybackOrchestrator.buildUpNextChannel(db, settingsRepository, context.applicationContext)
        val current = rawChannels
        val idx = current.indexOfFirst { it.source is ActivePlaybackSource.UpNext }
        if (idx >= 0 && current[idx] != upNext) {
            val updated = current.toMutableList().also { it[idx] = upNext }
            ScannerTabCache.lastChannels = updated
            rawChannels = updated
            if (locallyDismissed.isNotEmpty()) {
                val listed = upNext.previewBundles.mapTo(HashSet()) { it.episode.id }
                locallyDismissed.retainAll { (raw, id) -> raw != upNext.source.raw || id in listed }
            }
        }
    }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ScannerFeedback.prewarm(context) } }

    // Keep showing the last resolved channel while a just-created/imported channel is still loading,
    // instead of falling back to Up Next for a second.
    val lastCommittedIndex = remember { IntArray(1) }
    val committedIndex = remember(channels, activeSourceRaw) {
        channels.indexOfFirst { it.source.raw == activeSourceRaw }.takeIf { it >= 0 }
            ?: lastCommittedIndex[0].coerceIn(0, (channels.size - 1).coerceAtLeast(0))
    }
    SideEffect { lastCommittedIndex[0] = committedIndex }
    val activeChannelIndex = dragPreviewIndex?.takeIf { it in channels.indices } ?: committedIndex
    val activeChannel = channels.getOrNull(activeChannelIndex)
    val palette = ScannerPalette.deriveForTheme(activeChannel?.accentColor ?: "#D0BCFF")

    fun selectChannelAtIndex(targetIdx: Int, dirHint: Int = 1) {
        dragPreviewIndex = null
        if (channels.isEmpty() || targetIdx !in channels.indices) return
        if (targetIdx == committedIndex) return
        tuneDirection = dirHint
        val target = channels[targetIdx]
        // Switching channels keeps play/pause as it was: paused stays paused until the listener presses play.
        // playWhenReady (not isPlaying) so a second turn while the new station is still buffering keeps playing.
        val autoPlay = playerVm.playWhenReady
        // The UI moves at once (the pref feeds activeSourceFlow); the service tune waits until the user stops
        // turning, so flipping through five stations sends one tune instead of five overlapping ones.
        PlaybackStatePrefs.saveActiveSource(context, target.source.raw)
        ScannerFeedback.fireTuneEngage(context, sfxEnabled, targetIdx, hapticsEnabled)
        pendingTune[0]?.cancel()
        pendingTune[0] = playerVm.viewModelScope.launch {
            delay(TUNE_SETTLE_MS)
            playerVm.tuneSource(target.source.raw, autoPlay = autoPlay)
        }
    }

    fun stepChannel(delta: Int) {
        if (channels.size <= 1) return
        val raw = activeChannelIndex + delta
        val next = if (loopAround) {
            ((raw % channels.size) + channels.size) % channels.size
        } else {
            raw.coerceIn(0, channels.lastIndex)
        }
        if (next != activeChannelIndex) {
            selectChannelAtIndex(next, dirHint = if (delta >= 0) 1 else -1)
        }
    }

    Scaffold(
        snackbarHost = { PodiumSnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Radio,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.route_scanner),
                            style = MaterialTheme.typography.titleLargeEmphasized
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            wizardTemplateId = null
                            showNewStationWizard = true
                        },
                        modifier = Modifier.testTag("scanner_add_station_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.station_editor_wizard_title))
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("scanner_overflow_button")
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.scanner_a11y_menu))
                        }
                        DropdownMenu(
                            shape = expressiveMenuShape,
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            // Group 1: Stations & Import
                            if (stations.size > 1) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.scanner_menu_reorder_stations)) },
                                    leadingIcon = { Icon(Icons.Rounded.SwapVert, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showReorderDialog = true
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scanner_menu_import_link)) },
                                leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showPasteLinkDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scanner_menu_import_file)) },
                                leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    openStationFileLauncher.launch(arrayOf("application/json", "*/*"))
                                }
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            // Group 2: Display & Preferences
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scanner_show_playlists)) },
                                leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                                trailingIcon = {
                                    if (showPlaylists) {
                                        Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.scanner_a11y_enabled))
                                    }
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    scope.launch {
                                        settingsRepository.scanner.setShowPlaylistsOnScanner(!showPlaylists)
                                    }
                                }
                            )
                            val activePlaylist = (activeChannel?.source as? ActivePlaybackSource.Playlist)?.listId
                            if (activePlaylist != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.scanner_menu_edit_playlist)) },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        listEditState.show(activePlaylist)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scanner_menu_dial_layout)) },
                                leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showDialLayoutDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scanner_menu_settings)) },
                                leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenScannerSettings()
                                }
                            )

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            // Group 3: Disable
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scanner_menu_turn_off), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.PowerSettingsNew,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    if (requestTurnOffScanner != null) {
                                        requestTurnOffScanner()
                                    } else {
                                        scope.launch {
                                            settingsRepository.scanner.setScannerEnabled(false)
                                            onTurnedOffNavigateHome()
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { inset ->
        val compactHeight = scannerCompactHeight()
        // Landscape phones: the deck sits beside the card instead of under it (at 640x360 the Modern dock
        // covered part of the On Air card).
        val landscape = scannerLandscape()
        val scannerListState = rememberLazyListState()
        // The Undo strip opens at the top of Coming up next. On short screens that can be below the fold after a
        // skip from the On Air card: scroll just far enough to show it, or there would be no way to undo.
        val stripRevealPx = with(LocalDensity.current) { 132.dp.roundToPx() }
        LaunchedEffect(skippedUndo?.episodeId) {
            if (skippedUndo == null) return@LaunchedEffect
            val info = scannerListState.layoutInfo
            val sectionTop = info.visibleItemsInfo.firstOrNull { it.key == "coming_up_next" }?.offset
                // Not laid out yet: it starts right under the On Air card.
                ?: info.visibleItemsInfo.lastOrNull()?.takeIf { it.key == "on_air_card" }
                    ?.let { it.offset + it.size + info.mainAxisItemSpacing }
                ?: return@LaunchedEffect
            val overflow = sectionTop + stripRevealPx - info.viewportEndOffset
            if (overflow > 0) scannerListState.animateScrollBy(overflow.toFloat())
        }
        val listPane: @Composable (Modifier) -> Unit = { paneModifier ->
            LazyColumn(
                modifier = paneModifier,
                state = scannerListState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (compactHeight) 6.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 12.dp)
            ) {
                // 1. Starter onboarding card when user has 0 stations yet (only once the database has answered)
                if (stationsOrNull?.isEmpty() == true) {
                    item(key = "starter_banner") {
                        StarterStationsBanner(
                            // A starter opens the wizard filled in, for review (Family Carpool's picked
                            // shows included), instead of building and playing a station in one tap.
                            onPickStarter = { templateId ->
                                wizardTemplateId = templateId
                                showNewStationWizard = true
                            },
                            onCustomStation = {
                                wizardTemplateId = null
                                showNewStationWizard = true
                            }
                        )
                    }
                }

                // 2. Editorial On Air card. Every channel carries its own lineup, so the incoming card renders
                //    complete on its first frame and slides in with the mockup's tune motion (320ms, ±32dp,
                //    scale .96, opacity .25 -> 1, cubic-bezier(.22,1.18,.36,1)).
                // While the dial is being dragged the card stays on the tuned channel (dimmed; the deck shows
                // the channel under the finger) and slides once on release, instead of swapping at every detent.
                val cardChannel = channels.getOrNull(committedIndex) ?: activeChannel
                if (cardChannel != null) {
                    item(key = "on_air_card") {
                        val motionScheme = MaterialTheme.motionScheme
                        val previewing = dragPreviewIndex != null && dragPreviewIndex != committedIndex
                        val cardAlpha by animateFloatAsState(
                            targetValue = if (previewing) 0.55f else 1f,
                            animationSpec = motionScheme.fastEffectsSpec(),
                            label = "onAirPreviewDim"
                        )
                        AnimatedContent(
                            targetState = cardChannel,
                            modifier = Modifier.graphicsLayer { alpha = cardAlpha },
                            contentKey = { it.source.raw },
                            transitionSpec = {
                                if (motionEnabled) {
                                    val dir = if (tuneDirection >= 0) 1 else -1
                                    val shift = with(density) { 32.dp.roundToPx() }
                                    val spatial = motionScheme.defaultSpatialSpec<IntOffset>()
                                    val effects = motionScheme.defaultEffectsSpec<Float>()
                                    val fastEffects = motionScheme.fastEffectsSpec<Float>()
                                    (slideInHorizontally(spatial) { shift * dir } +
                                        scaleIn(motionScheme.defaultSpatialSpec(), initialScale = 0.96f) +
                                        fadeIn(effects, initialAlpha = 0.25f))
                                        .togetherWith(fadeOut(fastEffects))
                                        .using(SizeTransform(clip = false))
                                } else {
                                    EnterTransition.None.togetherWith(ExitTransition.None)
                                }
                            },
                            label = "scannerOnAirCard"
                        ) { animChannel ->
                            val animPalette = ScannerPalette.deriveForTheme(animChannel.accentColor)
                            val isLoadedWaiting = !waitingEpisodeId.isNullOrBlank() &&
                                waitingEpisodeId == playerVm.metadataEpisodeId &&
                                animChannel.source.raw == activeSourceRaw
                            val channelFilteringError = waitingFilteringError?.takeIf { isLoadedWaiting }
                            OnAirEditorialCard(
                                activeChannel = animChannel,
                                activeSourceRaw = activeSourceRaw,
                                palette = animPalette,
                                playerVm = playerVm,
                                globalSpeed = globalSpeed,
                                isCheckingAudio = isLoadedWaiting && channelFilteringError.isNullOrBlank(),
                                filteringError = channelFilteringError,
                                onRetryFiltering = {
                                    val epId = playerVm.metadataEpisodeId
                                    HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                                    if (!epId.isNullOrBlank()) {
                                        scope.launch {
                                            val outcome = app.hushpod.ui.hushcast.HushCastAnalyze.retryHeldCheck(
                                                context = context,
                                                db = db,
                                                episodeId = epId,
                                                actionMode = HushCastEngineBridge.defaultActionMode
                                            )
                                            // The hold is still waiting and resumes by itself once the check
                                            // passes; only re-arm it if it was let go (e.g. the user paused).
                                            if (HushCastEngineBridge.waitingForFilteringEpisodeId.value != epId) {
                                                playerVm.play()
                                            }
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            snackbarHostState.showSnackbar(
                                                resources.getString(audioCheckRetryMessageRes(outcome))
                                            )
                                        }
                                    }
                                },
                                motionEnabled = motionEnabled,
                                onEditStation = { details -> editingStation = details },
                                onShareStation = { details -> sharingStation = details },
                                onOpenNowPlaying = { lead ->
                                    if (openNowPlaying != null) openNowPlaying()
                                    else lead?.let(onClickEpisode)
                                },
                                onSkipEpisode = { epId, stId, title ->
                                    HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                                    val loadedHere = animChannel.source.raw == activeSourceRaw &&
                                        playerVm.metadataEpisodeId == epId
                                    if (!loadedHere) {
                                        // Not in the player yet (e.g. right after launch): skip the lead in the
                                        // station's lineup; Undo restores it there.
                                        if (!stId.isNullOrBlank() && epId.isNotBlank()) {
                                            val dayStartHour = animChannel.stationDetails?.station?.dayStartHour ?: 0
                                            val newAt = animChannel.lineup?.primaryItems
                                                ?.firstOrNull { it.bundle.episode.id == epId }?.expectedNewAt
                                            scope.launch {
                                                PlaybackOrchestrator.dismissEpisodeFromStation(
                                                    db = db,
                                                    stationId = stId,
                                                    episodeId = epId,
                                                    expiresDaily = newAt != null
                                                )
                                                app.hushpod.scanner.LineupRefreshBus.invalidate()
                                                skippedUndo = SkippedUndo(
                                                    epId, stId, title, retune = false,
                                                    returnsAt = skipReturnNow(dayStartHour),
                                                    newEpisodeAt = newAt
                                                )
                                            }
                                        }
                                        return@OnAirEditorialCard
                                    }
                                    val lineupNow = animChannel.lineup
                                    scope.launch {
                                        val result = playerVm.skipEpisode() ?: return@launch
                                        skippedUndo = SkippedUndo(
                                            episodeId = result.episodeId,
                                            stationId = result.stationId,
                                            title = result.title,
                                            retune = true,
                                            tokenId = result.tokenId,
                                            isPlaylist = result.isPlaylist,
                                            returnsAt = result.dayStartHour?.let(::skipReturnNow),
                                            newEpisodeAt = lineupNow?.primaryItems
                                                ?.firstOrNull { it.bundle.episode.id == result.episodeId }?.expectedNewAt
                                        )
                                    }
                                },
                                onClickPodcast = onClickPodcast
                            )
                        }
                    }

                    // 3. Coming up next (2 rows on the dials, the full lookahead on Modern), with the
                    //    "Skipped … until tomorrow · Undo" banner on top like the mockup.
                    item(key = "coming_up_next") {
                        ComingUpNextPreviewCard(
                            activeChannel = cardChannel,
                            // Whatever the On Air card is showing, so the lead never repeats below it.
                            currentEpisodeId = onAirEpisodeIdFor(cardChannel, activeSourceRaw, playerVm),
                            maxRows = if (scannerLayout == ScannerLayout.MODERN) 5 else 2,
                            hiddenEpisodeIds = remember(cardChannel.source.raw) {
                                derivedStateOf {
                                    locallyDismissed.mapNotNullTo(HashSet()) { (raw, id) -> id.takeIf { raw == cardChannel.source.raw } }
                                }
                            }.value,
                            undo = skippedUndo,
                            tapToPlay = tapUpNextToPlay,
                            rollover = remember(cardChannel, stationsOrNull) {
                                val st = cardChannel.stationDetails?.station
                                val rid = st?.rolloverStationId
                                if (cardChannel.lineup?.effectiveFallback == StationFallback.ROLLOVER_STATION &&
                                    rid != null && rid != st.id
                                ) {
                                    stationsOrNull?.firstOrNull { it.station.id == rid }?.let { rid to it.station.name }
                                } else {
                                    null
                                }
                            },
                            onUndo = { undo ->
                                skippedUndo = null
                                locallyDismissed.removeAll { it.second == undo.episodeId }
                                val token = undo.tokenId
                                val stId = undo.stationId
                                val restoreToUpNext = undo.restoreToUpNext
                                if (restoreToUpNext != null) {
                                    scope.launch { restoreToUpNext() }
                                } else if (token != null) {
                                    // The playing episode: back on air at the same position, play/pause as before.
                                    playerVm.undoSkip(token)
                                } else if (!stId.isNullOrBlank()) {
                                    // An upcoming row: the service puts it back into what plays next by itself.
                                    scope.launch {
                                        PlaybackOrchestrator.restoreDismissedEpisode(db, stId, undo.episodeId)
                                    }
                                }
                            },
                            onCloseUndo = { skippedUndo = null },
                            onDismiss = { bundle, newAt ->
                                val stId = (cardChannel.source as? ActivePlaybackSource.Station)?.stationId
                                if (!stId.isNullOrBlank()) {
                                    locallyDismissed.add(cardChannel.source.raw to bundle.episode.id)
                                    skippedUndo = SkippedUndo(
                                        bundle.episode.id, stId, bundle.episode.title, retune = false,
                                        returnsAt = skipReturnNow(cardChannel.stationDetails?.station?.dayStartHour ?: 0),
                                        newEpisodeAt = newAt
                                    )
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            PlaybackOrchestrator.dismissEpisodeFromStation(
                                                db = db,
                                                stationId = stId,
                                                episodeId = bundle.episode.id,
                                                expiresDaily = newAt != null
                                            )
                                        }
                                    }
                                }
                            },
                            onRemoveFromUpNext = { bundle ->
                                val epId = bundle.episode.id
                                val hidden = cardChannel.source.raw to epId
                                locallyDismissed.add(hidden)
                                scope.launch {
                                    val restore = removeFromUpNextWithUndo(context, db, playerVm, bundle)
                                    if (restore == null) {
                                        locallyDismissed.remove(hidden)
                                    } else {
                                        skippedUndo = SkippedUndo(
                                            epId, null, bundle.episode.title, retune = false,
                                            restoreToUpNext = restore
                                        )
                                    }
                                }
                            },
                            onPlayEpisode = { bundle ->
                                when (val src = cardChannel.source) {
                                    is ActivePlaybackSource.Station -> scope.launch {
                                        withContext(Dispatchers.IO) { db.stations().setResumeEpisodeId(src.stationId, bundle.episode.id) }
                                        playerVm.tuneSource(src.raw, autoPlay = true)
                                    }
                                    is ActivePlaybackSource.Playlist -> scope.launch {
                                        withContext(Dispatchers.IO) { db.lists().setResumeEpisodeId(src.listId, bundle.episode.id) }
                                        playerVm.tuneSource(src.raw, autoPlay = true)
                                    }
                                    ActivePlaybackSource.UpNext -> {
                                        val idx = playerVm.queue.indexOf(bundle.episode.id)
                                        if (PlaybackStatePrefs.isUpNextActive(context) && idx in playerVm.queueIndex.indices) {
                                            playerVm.playFromQueue(idx)
                                        } else {
                                            playerVm.play(context, bundle)
                                        }
                                    }
                                }
                            },
                            onTuneRollover = { id -> playerVm.tuneSource(PlaybackStatePrefs.stationSource(id), autoPlay = true) },
                            onOpenFullLineup = { showLineupSheet = true },
                            onClickEpisode = onClickEpisode
                        )
                    }
                }
            }

        }
        val deckPane: @Composable (Modifier) -> Unit = { paneModifier ->
            // 4. Bottom-anchored Thumb-Reach Tactile Tuner Deck + Toggleable Preset Bank
            if (channels.isNotEmpty() && activeChannel != null) {
                Box(
                    modifier = paneModifier
                        .padding(
                            horizontal = if (scannerLayout == ScannerLayout.MODERN) 0.dp else 16.dp,
                            vertical = if (scannerLayout == ScannerLayout.MODERN) 0.dp else 8.dp
                        )
                ) {
                    TactileTunerDeck(
                        channels = channels,
                        activeIndex = activeChannelIndex,
                        activeChannel = activeChannel,
                        palette = palette,
                        layout = scannerLayout,
                        isPlaying = playerVm.isPlaying && activeSourceRaw == activeChannel.source.raw,
                        motionEnabled = motionEnabled,
                        sfxEnabled = sfxEnabled,
                        hapticsEnabled = hapticsEnabled,
                        showPresetBank = showPresetBank,
                        committedIndex = committedIndex,
                        loopAround = loopAround,
                        onTogglePresetBank = { showPresetBank = !showPresetBank },
                        onAddStation = { showNewStationWizard = true },
                        onReorderStations = { orderedStationIds ->
                            scope.launch(Dispatchers.IO) {
                                orderedStationIds.forEachIndexed { idx, stId ->
                                    db.stations().updateSortOrder(stId, idx)
                                }
                            }
                        },
                        onStep = { delta -> stepChannel(delta) },
                        onPreviewIndex = { idx ->
                            val from = dragPreviewIndex ?: committedIndex
                            if (idx != null && idx != from && channels.size > 1) {
                                var d = idx - from
                                if (loopAround) {
                                    if (d > channels.size / 2) d -= channels.size
                                    if (d < -channels.size / 2) d += channels.size
                                }
                                tuneDirection = if (d >= 0) 1 else -1
                            }
                            dragPreviewIndex = idx
                        },
                        onSelectIndex = { idx, dir -> selectChannelAtIndex(idx, dirHint = dir) }
                    )
                }
            }
        }
        if (landscape) {
            Row(
                modifier = Modifier
                    .padding(inset)
                    .fillMaxSize()
            ) {
                listPane(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    deckPane(Modifier.fillMaxWidth())
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .padding(inset)
                    .fillMaxSize()
            ) {
                listPane(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
                deckPane(Modifier.fillMaxWidth())
            }
        }
    }

    if (showNewStationWizard) {
        NewStationWizardSheet(
            db = db,
            settingsRepository = settingsRepository,
            initialTemplateId = wizardTemplateId,
            onStationCreated = { created, autoPlay ->
                showNewStationWizard = false
                wizardTemplateId = null
                ScannerFeedback.fireStationLock(context, sfxEnabled, channels.size, hapticsEnabled)
                if (autoPlay) {
                    playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = true)
                } else {
                    scope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = resources.getString(R.string.scanner_station_created, created.name),
                            actionLabel = resources.getString(R.string.scanner_action_tune_in),
                            duration = SnackbarDuration.Short
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = true)
                        }
                    }
                }
            },
            onDismiss = {
                showNewStationWizard = false
                wizardTemplateId = null
            }
        )
    }

    editingStation?.let { details ->
        StationEditorSheet(
            details = details,
            allStations = stations,
            db = db,
            settingsRepository = settingsRepository,
            onSaved = { _ ->
                // No re-tune. The service sees the edit and refreshes only what plays after the current
                // episode; filter, speed and hold changes already apply live through the station observer.
                editingStation = null
            },
            onDeleted = { deletedId ->
                editingStation = null
                if (activeSourceRaw == PlaybackStatePrefs.stationSource(deletedId)) {
                    playerVm.tuneSource(PlaybackStatePrefs.SOURCE_UP_NEXT, autoPlay = false)
                }
            },
            onShare = { toShare ->
                editingStation = null
                sharingStation = toShare
            },
            onDismiss = { editingStation = null }
        )
    }

    sharingStation?.let { details ->
        StationShareSheet(
            details = details,
            db = db,
            onDismiss = { sharingStation = null }
        )
    }

    importingPayload?.let { payload ->
        StationImportSheet(
            payload = payload,
            db = db,
            settingsRepository = settingsRepository,
            onImported = { created ->
                importingPayload = null
                ScannerFeedback.fireStationLock(context, sfxEnabled, 1, hapticsEnabled)
                scope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = resources.getString(R.string.scanner_station_imported, created.name),
                        actionLabel = resources.getString(R.string.scanner_action_tune_in),
                        duration = SnackbarDuration.Long
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = true)
                    }
                }
            },
            onDismiss = { importingPayload = null }
        )
    }

    if (showPasteLinkDialog) {
        var rawLink by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPasteLinkDialog = false },
            title = { Text(stringResource(R.string.scanner_import_link_title), style = MaterialTheme.typography.titleLargeEmphasized) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rawLink,
                        onValueChange = {
                            rawLink = it
                            errorText = null
                        },
                        label = { Text(stringResource(R.string.scanner_import_link_label)) },
                        placeholder = { Text(stringResource(R.string.scanner_import_link_placeholder)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    errorText?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        val decoded = StationPortabilityManager.decodePayload(rawLink)
                        if (decoded != null) {
                            showPasteLinkDialog = false
                            importingPayload = decoded
                        } else {
                            errorText = resources.getString(R.string.scanner_import_link_error)
                        }
                    }
                ) {
                    Text(stringResource(R.string.scanner_import_link_preview))
                }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { showPasteLinkDialog = false }
                ) { Text(stringResource(R.string.common_action_cancel)) }
            }
        )
    }

    if (showDialLayoutDialog) {
        AlertDialog(
            onDismissRequest = { showDialLayoutDialog = false },
            title = { Text(stringResource(R.string.scanner_dial_layout_title), style = MaterialTheme.typography.titleLargeEmphasized) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ScannerLayout.entries.forEach { option ->
                        val selected = option == scannerLayout
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    showDialLayoutDialog = false
                                    scope.launch { settingsRepository.scanner.setScannerLayout(option) }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(option.labelRes()), style = MaterialTheme.typography.titleSmallEmphasized)
                                    Text(
                                        stringResource(option.descriptionRes()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            // Picking a layout applies it and closes the dialog; outside tap or Back cancels.
            confirmButton = {}
        )
    }

    if (showReorderDialog) {
        // Keyed on the station ids only: every auto-advance rewrites a station row (updated_at), and
        // re-seeding on that would throw away a drag in progress.
        val stationIdsKey = stations.map { it.station.id }
        val ordered = remember(stationIdsKey) {
            mutableStateListOf<StationWithDetails>().apply { addAll(stations) }
        }
        val haptic = LocalHapticFeedback.current
        val reorderSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val reorderListState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(reorderListState) { from, to ->
            if (from.index in ordered.indices && to.index in ordered.indices && from.index != to.index) {
                val moved = ordered.removeAt(from.index)
                ordered.add(to.index, moved)
                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showReorderDialog = false },
            sheetState = reorderSheetState,
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            BackHandler { showReorderDialog = false }
            SheetOverscroll {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.scanner_reorder_title), style = Typography.headlineMediumEmphasized)
                    Text(
                        stringResource(R.string.scanner_reorder_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LazyColumn(
                    state = reorderListState,
                    // weight(fill = false): the list takes only what is left after the header and the
                    // Save/Cancel row, so the buttons stay on screen in landscape and at large font sizes.
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(ordered, key = { _, it -> it.station.id }) { idx, item ->
                        ReorderableItem(reorderState, key = item.station.id) { isDragging ->
                            val stPal = ScannerPalette.deriveForTheme(item.station.accentColor)
                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(idx, ordered.size),
                                colors = ListItemDefaults.segmentedColors(
                                    containerColor = if (isDragging) {
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    }
                                ),
                                onClick = {},
                                leadingContent = {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .draggableHandle(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DragHandle,
                                            contentDescription = stringResource(R.string.scanner_reorder_drag, item.station.name),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                trailingContent = {
                                    Icon(
                                        imageVector = ScannerIcons.resolve(item.station.iconId),
                                        contentDescription = null,
                                        tint = stPal.accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                overlineContent = {
                                    Text(
                                        text = stringResource(R.string.scanner_reorder_channel, idx + 1),
                                        style = TabularNums.merge(MaterialTheme.typography.labelSmall)
                                    )
                                }
                            ) {
                                Text(
                                    text = item.station.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showReorderDialog = false },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.common_action_cancel)) }
                    Button(
                        onClick = {
                            showReorderDialog = false
                            scope.launch(Dispatchers.IO) {
                                db.stations().reorderStations(ordered.map { it.station.id })
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("reorder_stations_save_button")
                    ) { Text(stringResource(R.string.scanner_reorder_save)) }
                }
            }
            }
        }
    }

    if (showLineupSheet) {
        UnifiedLineupSheet(
            focusedStationId = (activeChannel?.source as? ActivePlaybackSource.Station)?.stationId,
            // F8: open with what the dial already built, so the sheet has rows on its first frame; it
            // still refines them with its own load (more continuation rows, sponsor-skip savings).
            seedStation = activeChannel?.stationDetails,
            seedLineup = activeChannel?.lineup,
            seedPlaylist = activeChannel?.playlist,
            seedPlaylistBundles = activeChannel?.takeIf { it.source is ActivePlaybackSource.Playlist }?.previewBundles,
            seedUpNext = channels.firstOrNull()?.takeIf { it.source is ActivePlaybackSource.UpNext }?.previewBundles,
            onOpenEpisode = { origin, id ->
                showLineupSheet = false
                scope.launch {
                    val ep = withContext(Dispatchers.IO) { db.podcastEpisodes().getSyncNullable(id)?.episode }
                    if (ep != null) onClickEpisode(ep) else onClickPodcast(origin)
                }
            },
            onEditStation = { details ->
                showLineupSheet = false
                editingStation = details
            },
            onDismiss = { showLineupSheet = false }
        )
    }

    ListEditBottomSheet(state = listEditState)
}

@Composable
private fun StarterStationsBanner(
    onPickStarter: (String) -> Unit,
    onCustomStation: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.scanner_starter_title),
                style = MaterialTheme.typography.titleMediumEmphasized
            )
            Text(
                text = stringResource(R.string.scanner_starter_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StationSelectionEngine.STARTER_TEMPLATES.forEach { tpl ->
                    val pal = ScannerPalette.deriveForTheme(tpl.accentColor)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = pal.container,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .border(1.dp, pal.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .clickable { onPickStarter(tpl.id) }
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = ScannerIcons.resolve(tpl.iconId),
                                contentDescription = null,
                                tint = pal.accentText,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = starterTemplateTileRes(tpl.id)?.let { stringResource(it) } ?: tpl.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = pal.accentText
                            )
                        }
                    }
                }
            }
            TextButton(
                onClick = onCustomStation,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("starter_build_custom_station_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.scanner_starter_custom))
            }
        }
    }
}

private data class ScannerHardwarePalette(
    val wellTop: Color,
    val wellBottom: Color,
    val wellBorder: Color,
    val vfdTop: Color,
    val vfdBottom: Color,
    val vfdBorder: Color,
    val vfdText: Color,
    val vfdPillBg: Color,
    val vfdPillBorder: Color,
    val bezelLight: Color,
    val bezelDark: Color,
    val capColors: List<Color>,
    val gripMark: Color,
    val dimpleBg: Color,
    val dimpleText: Color,
    val dotInactive: Color,
    val dotStopInactive: Color,
    val iconInactive: Color,
    val iconActiveBg: Color,
    val presetBg: Color,
    val presetCardBg: Color,
    val presetCardBorder: Color,
    val jogRidgeDark: Color,
    val jogRidgeLight: Color
)

@Composable
private fun rememberScannerHardwarePalette(): ScannerHardwarePalette {
    val isDark = ScannerPalette.isAppDarkTheme()
    return remember(isDark) {
        if (isDark) {
            ScannerHardwarePalette(
                wellTop = Color(0xFF12151B),
                wellBottom = Color(0xFF0E1117),
                wellBorder = Color(0xFF3A4150),
                vfdTop = Color(0xFF090C11),
                vfdBottom = Color(0xFF111620),
                vfdBorder = Color.White.copy(alpha = 0.08f),
                vfdText = Color(0xFFE6E8EE),
                vfdPillBg = Color.White.copy(alpha = 0.06f),
                vfdPillBorder = Color.White.copy(alpha = 0.14f),
                bezelLight = Color(0xFF2D3442),
                bezelDark = Color(0xFF12151B),
                capColors = listOf(Color(0xFF2B313C), Color(0xFF3C4454), Color(0xFF252A34), Color(0xFF38404E), Color(0xFF2B313C)),
                gripMark = Color.White.copy(alpha = 0.20f), // mockup: rgba(255,255,255,.45) in a .45-opacity layer
                dimpleBg = Color(0xFF151922),
                dimpleText = Color(0xFFE6E8EE).copy(alpha = 0.55f),
                dotInactive = Color.White.copy(alpha = 0.22f),
                dotStopInactive = Color.White.copy(alpha = 0.65f),
                iconInactive = Color(0xFF9CA3B2),
                iconActiveBg = Color.White.copy(alpha = 0.12f),
                presetBg = Color(0xFF0B0E14),
                presetCardBg = Color.White.copy(alpha = 0.04f),
                presetCardBorder = Color.White.copy(alpha = 0.10f),
                jogRidgeDark = Color(0xFF14181F),
                jogRidgeLight = Color(0xFF2D3442)
            )
        } else {
            // Fully Light Brushed Anodized Aluminum deck for Light Mode (Braun / Dieter Rams LCD aesthetic)
            ScannerHardwarePalette(
                wellTop = Color(0xFFECEFF4),
                wellBottom = Color(0xFFE0E5EE),
                wellBorder = Color(0xFFC4CCD9),
                vfdTop = Color(0xFFE4E8F0),
                vfdBottom = Color(0xFFEDF0F6),
                vfdBorder = Color(0xFFC4CCD9),
                vfdText = Color(0xFF1B202A),
                vfdPillBg = Color.White.copy(alpha = 0.72f),
                vfdPillBorder = Color(0xFFBDC6D4),
                bezelLight = Color(0xFFFAFBFD),
                bezelDark = Color(0xFFC3CBD8),
                capColors = listOf(Color(0xFFEDF0F5), Color(0xFFFAFBFD), Color(0xFFD5DCE7), Color(0xFFF3F5F9), Color(0xFFEDF0F5)),
                gripMark = Color(0xFF475060).copy(alpha = 0.50f),
                dimpleBg = Color(0xFFE1E6EF),
                dimpleText = Color(0xFF475060).copy(alpha = 0.72f),
                dotInactive = Color(0xFF525B6B).copy(alpha = 0.28f),
                dotStopInactive = Color(0xFF3E4654).copy(alpha = 0.68f),
                iconInactive = Color(0xFF525B6B),
                iconActiveBg = Color.White.copy(alpha = 0.80f),
                presetBg = Color(0xFFE8ECF3),
                presetCardBg = Color.White.copy(alpha = 0.72f),
                presetCardBorder = Color(0xFFC4CCD9),
                jogRidgeDark = Color(0xFFC6CEDB),
                jogRidgeLight = Color(0xFFF7F9FC)
            )
        }
    }
}

@Composable
private fun TactileTunerDeck(
    channels: List<DialChannelDescriptor>,
    activeIndex: Int,
    activeChannel: DialChannelDescriptor,
    palette: app.hushpod.scanner.TonalStationPalette,
    layout: ScannerLayout,
    isPlaying: Boolean,
    motionEnabled: Boolean,
    sfxEnabled: Boolean,
    hapticsEnabled: Boolean,
    showPresetBank: Boolean,
    committedIndex: Int,
    loopAround: Boolean,
    onTogglePresetBank: () -> Unit,
    onAddStation: () -> Unit,
    onReorderStations: (List<String>) -> Unit,
    onStep: (Int) -> Unit,
    onPreviewIndex: (Int?) -> Unit,
    onSelectIndex: (Int, Int) -> Unit
) {
    val context = LocalContext.current
    val isDark = ScannerPalette.isAppDarkTheme()
    val hw = rememberScannerHardwarePalette()
    // The VFD's name, icons and EQ are text on the dark glass: use the accent stepped to >= 4.5:1 there.
    val vfdAccent = remember(palette, hw.vfdBottom) { palette.accentTextOn(hw.vfdBottom) }
    // The CH readout counts stations only (playlists read "PLAYLIST"), matching the Editor's "CH 1/3".
    val stationCount = channels.count { it.source is ActivePlaybackSource.Station }
    val chReadout = channelReadout(activeChannel.source, activeIndex, stationCount)
    val nextChannelLabel = stringResource(R.string.scanner_next_channel)
    val previousChannelLabel = stringResource(R.string.scanner_previous_channel)
    val tunerLabel = stringResource(R.string.scanner_a11y_tuner, activeChannel.displayTitle())
    val channelListLabel = stringResource(R.string.scanner_a11y_channel_list)
    val expandedLabel = stringResource(R.string.scanner_a11y_expanded)
    val collapsedLabel = stringResource(R.string.scanner_a11y_collapsed)
    val spokenState = when (activeChannel.source) {
        is ActivePlaybackSource.UpNext -> stringResource(R.string.scanner_channel_up_next)
        is ActivePlaybackSource.Playlist -> stringResource(R.string.scanner_a11y_playlist_state, activeChannel.title)
        is ActivePlaybackSource.Station -> stringResource(R.string.scanner_a11y_channel_state, activeIndex, stationCount, activeChannel.title)
    }
    val latestActiveIndex by rememberUpdatedState(activeIndex)
    val latestSfxEnabled by rememberUpdatedState(sfxEnabled)
    val latestHapticsEnabled by rememberUpdatedState(hapticsEnabled)
    val latestOnStep by rememberUpdatedState(onStep)
    val latestOnSelectIndex by rememberUpdatedState(onSelectIndex)

    val dialAccessibleModifier = Modifier.semantics {
        contentDescription = tunerLabel
        stateDescription = spokenState
        // Next/previous channel as TalkBack actions (setProgress can't wrap around the dial).
        customActions = listOf(
            CustomAccessibilityAction(nextChannelLabel) { latestOnStep(1); true },
            CustomAccessibilityAction(previousChannelLabel) { latestOnStep(-1); true }
        )
        progressBarRangeInfo = ProgressBarRangeInfo(
            current = activeIndex.toFloat(),
            range = 0f..(channels.lastIndex.coerceAtLeast(0)).toFloat(),
            steps = (channels.size - 2).coerceAtLeast(0)
        )
        setProgress { target ->
            val idx = target.roundToInt().coerceIn(0, channels.lastIndex.coerceAtLeast(0))
            if (idx != latestActiveIndex) {
                latestOnSelectIndex(idx, if (idx >= latestActiveIndex) 1 else -1)
                true
            } else false
        }
    }

    // Modern layout: zero retro bezel / zero VFD — bottom-anchored M3E Persistent Sheet Dock
    if (layout == ScannerLayout.MODERN) {
        ModernChannelDock(
            channels = channels,
            activeIndex = activeIndex,
            onSelectIndex = { idx -> onSelectIndex(idx, if (idx >= activeIndex) 1 else -1) },
            onAddStation = onAddStation
        )
        return
    }

    // Mockup `tunerStaticFlash`: on each station lock the well flashes (inset shade + white rim + brightness
    // 1.22 -> 1) for 240ms ease-out. Drawn over the content in the draw phase.
    val wellFlash = remember { Animatable(0f) }
    val seenCommitted = remember { intArrayOf(committedIndex) }
    LaunchedEffect(committedIndex) {
        if (committedIndex != seenCommitted[0] && motionEnabled) {
            wellFlash.snapTo(1f)
            wellFlash.animateTo(0f, tween(240, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
        }
        seenCommitted[0] = committedIndex
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(hw.wellTop, hw.wellBottom)))
            .drawWithContent {
                drawContent()
                val f = wellFlash.value
                if (f > 0f) {
                    drawRect(Color.White.copy(alpha = 0.07f * f))
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.58f * f),
                            0.06f to Color.Transparent
                        )
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.34f * f),
                        cornerRadius = CornerRadius(24.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
            }
            .border(1.dp, hw.wellBorder, RoundedCornerShape(24.dp))
    ) {
        val motionScheme = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = layout,
            transitionSpec = {
                if (motionEnabled) {
                    (fadeIn(motionScheme.defaultEffectsSpec()) +
                        expandVertically(motionScheme.defaultSpatialSpec()))
                        .togetherWith(
                            fadeOut(motionScheme.fastEffectsSpec()) +
                                shrinkVertically(motionScheme.defaultSpatialSpec())
                        )
                } else {
                    EnterTransition.None.togetherWith(ExitTransition.None)
                }
            },
            label = "scannerHardwareLayout"
        ) { currentLayout ->
            when (currentLayout) {
                ScannerLayout.THUMB_ARC -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Top Single-Row VFD Glass Header
                        VfdGlassHeader(
                            chReadout = chReadout,
                            activeChannel = activeChannel,
                            vfdAccent = vfdAccent,
                            hw = hw,
                            isPlaying = isPlaying,
                            motionEnabled = motionEnabled,
                            showPresetBank = showPresetBank,
                            canStep = channels.size > 1,
                            onStep = onStep,
                            onTogglePresetBank = onTogglePresetBank
                        )

                        val thumbArcStageHeight = 192.dp * (if (scannerCompactHeight()) 0.84f else 1f)
                        // Swap between Flywheel Dial Stage and Inline Neo-Retro Backlit Preset Bank
                        AnimatedContent(
                            targetState = showPresetBank,
                            transitionSpec = {
                                if (motionEnabled) {
                                    fadeIn(motionScheme.defaultEffectsSpec())
                                        .togetherWith(fadeOut(motionScheme.fastEffectsSpec()))
                                } else {
                                    EnterTransition.None.togetherWith(ExitTransition.None)
                                }
                            },
                            label = "thumbArcPresetSwap"
                        ) { presetOpen ->
                            if (presetOpen) {
                                InlineBacklitPresetBank(
                                    channels = channels,
                                    activeIndex = activeIndex,
                                    stationCount = stationCount,
                                    hw = hw,
                                    isDark = isDark,
                                    fixedHeight = thumbArcStageHeight,
                                    toggleLabel = stringResource(R.string.scanner_toggle_dial),
                                    onSelect = { idx ->
                                        onSelectIndex(idx, if (idx >= activeIndex) 1 else -1)
                                        onTogglePresetBank()
                                    },
                                    onClose = onTogglePresetBank,
                                    onAddStation = onAddStation
                                )
                            } else {
                                ThumbArcFlywheelStage(
                                    channels = channels,
                                    activeIndex = activeIndex,
                                    committedIndex = committedIndex,
                                    loop = loopAround,
                                    palette = palette,
                                    hw = hw,
                                    isDark = isDark,
                                    motionEnabled = motionEnabled,
                                    accessibleModifier = dialAccessibleModifier,
                                    onDetentTick = {
                                        ScannerFeedback.fireDetentTick(context, latestSfxEnabled, latestHapticsEnabled)
                                    },
                                    onPreviewIndex = onPreviewIndex,
                                    onStep = { delta -> latestOnStep(delta) },
                                    onSelectIndex = { idx, dir -> latestOnSelectIndex(idx, dir) }
                                )
                            }
                        }
                    }
                }

                ScannerLayout.JOG -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedContent(
                            targetState = showPresetBank,
                            transitionSpec = {
                                if (motionEnabled) {
                                    fadeIn(motionScheme.defaultEffectsSpec())
                                        .togetherWith(fadeOut(motionScheme.fastEffectsSpec()))
                                } else {
                                    EnterTransition.None.togetherWith(ExitTransition.None)
                                }
                            },
                            label = "jogPresetSwap"
                        ) { presetOpen ->
                            if (presetOpen) {
                                InlineBacklitPresetBank(
                                    channels = channels,
                                    activeIndex = activeIndex,
                                    stationCount = stationCount,
                                    hw = hw,
                                    isDark = isDark,
                                    fixedHeight = 110.dp,
                                    toggleLabel = stringResource(R.string.scanner_toggle_jog),
                                    onSelect = { idx ->
                                        onSelectIndex(idx, if (idx >= activeIndex) 1 else -1)
                                        onTogglePresetBank()
                                    },
                                    onClose = onTogglePresetBank,
                                    onAddStation = onAddStation
                                )
                            } else {
                                JogWheelStage(
                                    channels = channels,
                                    committedIndex = committedIndex,
                                    loop = loopAround,
                                    palette = palette,
                                    hw = hw,
                                    isDark = isDark,
                                    motionEnabled = motionEnabled,
                                    accessibleModifier = dialAccessibleModifier,
                                    onDetentTick = {
                                        ScannerFeedback.fireDetentTick(context, latestSfxEnabled, latestHapticsEnabled)
                                    },
                                    onPreviewIndex = onPreviewIndex,
                                    onStep = { delta -> latestOnStep(delta) },
                                    onSelectIndex = { idx, dir -> latestOnSelectIndex(idx, dir) }
                                )
                            }
                        }

                        // Compact Bottom VFD Footer (CH 1/N | < [NAME ▾] > | JOG) with >= 48dp targets
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.verticalGradient(listOf(hw.vfdTop, hw.vfdBottom)))
                                .border(1.dp, hw.vfdBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = chReadout,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = vfdAccent,
                                maxLines = 1,
                                modifier = Modifier
                                    .widthIn(min = 48.dp)
                                    .padding(start = 2.dp)
                            )
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = channels.size > 1) { onStep(-1) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(hw.vfdPillBg)
                                            .border(1.dp, hw.vfdPillBorder, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronLeft,
                                            contentDescription = stringResource(R.string.scanner_previous_channel),
                                            tint = hw.vfdText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            onClickLabel = channelListLabel,
                                            role = Role.Button,
                                            onClick = { onTogglePresetBank() }
                                        )
                                        .semantics {
                                            stateDescription = if (showPresetBank) expandedLabel else collapsedLabel
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 32.dp)
                                            .clip(CircleShape)
                                            .background(hw.vfdPillBg)
                                            .border(1.dp, hw.vfdPillBorder, CircleShape)
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = ScannerIcons.resolve(activeChannel.iconId),
                                            contentDescription = null,
                                            tint = vfdAccent,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = activeChannel.displayTitleCaps(),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp,
                                            color = vfdAccent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (showPresetBank) "▴" else "▾",
                                            color = hw.vfdText.copy(alpha = 0.75f),
                                            fontSize = 10.sp,
                                            modifier = Modifier.clearAndSetSemantics { }
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = channels.size > 1) { onStep(1) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(hw.vfdPillBg)
                                            .border(1.dp, hw.vfdPillBorder, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = stringResource(R.string.scanner_next_channel),
                                            tint = hw.vfdText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (showPresetBank) vfdAccent.copy(alpha = 0.18f) else hw.vfdPillBg)
                                    .border(
                                        1.dp,
                                        if (showPresetBank) vfdAccent else hw.vfdPillBorder,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable(
                                        onClickLabel = channelListLabel,
                                        role = Role.Button,
                                        onClick = onTogglePresetBank
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (showPresetBank) Icons.Rounded.Radio else Icons.Rounded.GridView,
                                    contentDescription = null,
                                    tint = if (showPresetBank) vfdAccent else hw.vfdText,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (showPresetBank) R.string.scanner_toggle_jog else R.string.scanner_toggle_all
                                    ),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.8.sp,
                                    color = if (showPresetBank) vfdAccent else hw.vfdText,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                ScannerLayout.MODERN -> Unit
            }
        }
    }
}

@Composable
private fun VfdGlassHeader(
    chReadout: String,
    activeChannel: DialChannelDescriptor,
    vfdAccent: Color,
    hw: ScannerHardwarePalette,
    isPlaying: Boolean,
    motionEnabled: Boolean,
    showPresetBank: Boolean,
    canStep: Boolean,
    onStep: (Int) -> Unit,
    onTogglePresetBank: () -> Unit
) {
    val channelListLabel = stringResource(R.string.scanner_a11y_channel_list)
    val expandedLabel = stringResource(R.string.scanner_a11y_expanded)
    val collapsedLabel = stringResource(R.string.scanner_a11y_collapsed)
    // Compact windows: 40dp boxes, still 48dp to the touch via Compose's touch-target expansion.
    val target = if (scannerCompactHeight()) 40.dp else 48.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = target + 4.dp)
            .background(Brush.verticalGradient(listOf(hw.vfdTop, hw.vfdBottom)))
            .drawWithCache {
                val scanColor = Color.White.copy(alpha = 0.03f)
                onDrawWithContent {
                    drawContent()
                    var y = 0f
                    val step = 3.dp.toPx()
                    while (y < size.height) {
                        drawLine(scanColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += step
                    }
                    drawLine(hw.vfdBorder, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1.dp.toPx())
                }
            }
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = chReadout,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = vfdAccent,
            maxLines = 1,
            modifier = Modifier
                .widthIn(min = 48.dp)
                .padding(start = 2.dp)
        )

        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(target)
                    .clip(CircleShape)
                    .clickable(enabled = canStep) { onStep(-1) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(hw.vfdPillBg)
                        .border(1.dp, hw.vfdPillBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.scanner_previous_channel),
                        tint = hw.vfdText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = target)
                    .clip(CircleShape)
                    // A button with an Expanded/Collapsed state; TalkBack no longer reads the ▾ glyph.
                    .clickable(
                        onClickLabel = channelListLabel,
                        role = Role.Button,
                        onClick = { onTogglePresetBank() }
                    )
                    .semantics {
                        stateDescription = if (showPresetBank) expandedLabel else collapsedLabel
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 32.dp)
                        .clip(CircleShape)
                        .background(hw.vfdPillBg)
                        .border(1.dp, hw.vfdPillBorder, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = ScannerIcons.resolve(activeChannel.iconId),
                        contentDescription = null,
                        tint = vfdAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    if (motionEnabled) {
                        val vfdMotionScheme = MaterialTheme.motionScheme
                        AnimatedContent(
                            targetState = activeChannel.displayTitleCaps(),
                            transitionSpec = {
                                val spatial = vfdMotionScheme.fastSpatialSpec<IntOffset>()
                                val effects = vfdMotionScheme.fastEffectsSpec<Float>()
                                (slideInVertically(spatial) { it / 2 } + fadeIn(effects))
                                    .togetherWith(slideOutVertically(spatial) { -it / 2 } + fadeOut(effects))
                            },
                            modifier = Modifier.weight(1f, fill = false),
                            label = "vfdTitleFlip"
                        ) { title ->
                            Text(
                                text = title,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = vfdAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = activeChannel.displayTitleCaps(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = vfdAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (showPresetBank) "▴" else "▾",
                        color = hw.vfdText.copy(alpha = 0.80f),
                        fontSize = 10.sp,
                        modifier = Modifier.clearAndSetSemantics { }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(target)
                    .clip(CircleShape)
                    .clickable(enabled = canStep) { onStep(1) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(hw.vfdPillBg)
                        .border(1.dp, hw.vfdPillBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = stringResource(R.string.scanner_next_channel),
                        tint = hw.vfdText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (showPresetBank) vfdAccent.copy(alpha = 0.18f) else hw.vfdPillBg)
                .border(
                    1.dp,
                    if (showPresetBank) vfdAccent else hw.vfdPillBorder,
                    RoundedCornerShape(8.dp)
                )
                .clickable(
                    onClickLabel = channelListLabel,
                    role = Role.Button,
                    onClick = onTogglePresetBank
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (showPresetBank) Icons.Rounded.Radio else Icons.Rounded.GridView,
                contentDescription = null,
                tint = if (showPresetBank) vfdAccent else hw.vfdText,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = stringResource(
                    if (showPresetBank) R.string.scanner_toggle_dial else R.string.scanner_toggle_all
                ),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                color = if (showPresetBank) vfdAccent else hw.vfdText,
                maxLines = 1
            )
        }
    }
}

/**
 * VFD equaliser (mockup `eqBounce`): four 2.5 x 14dp bars, scaleY .32 -> 1 -> .32 over 0.95s ease-in-out,
 * delays 0/140/280/90ms, accent with a soft glow; paused bars rest at scaleY .28. The animation only exists
 * while playing with motion on, and it is read in the draw phase, so it never recomposes the header.
 */
@Composable
private fun VfdEqBars(accent: Color, playing: Boolean, animate: Boolean) {
    // No frames while Now Playing covers the Scanner or the app is in the background.
    val phase: State<Float>? = if (animate && rememberScannerOnScreen()) {
        rememberInfiniteTransition(label = "vfdEq").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing)),
            label = "vfdEqPhase"
        )
    } else null
    Canvas(
        modifier = Modifier
            .width(42.dp)
            .height(14.dp)
    ) {
        val barW = 2.5.dp.toPx()
        val gap = 2.5.dp.toPx()
        val delays = floatArrayOf(0f, 140f, 280f, 90f)
        val startX = size.width - (barW * 4 + gap * 3)
        val t = phase?.value
        for (i in 0 until 4) {
            val scale = if (t == null) {
                if (playing) 1f else 0.28f
            } else {
                val local = (((t * 950f - delays[i]) % 950f) + 950f) % 950f / 950f
                val tri = if (local < 0.5f) local * 2f else (1f - local) * 2f
                val eased = androidx.compose.animation.core.FastOutSlowInEasing.transform(tri)
                0.32f + 0.68f * eased
            }
            val h = size.height * scale
            val x = startX + i * (barW + gap)
            val top = size.height - h
            if (playing) {
                drawRoundRect(accent.copy(alpha = 0.40f), Offset(x - 1.dp.toPx(), top - 1.dp.toPx()), Size(barW + 2.dp.toPx(), h + 1.dp.toPx()), CornerRadius(barW))
            }
            drawRoundRect(
                color = accent.copy(alpha = if (playing) 1f else 0.45f),
                topLeft = Offset(x, top),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

/**
 * Continuous dial position, in channel units (unbounded: it keeps counting past the last channel when looping).
 * While the finger is down the stage owns it; otherwise it glides to [committedIndex] by the shortest way round.
 */
@Composable
private fun rememberDialPosition(
    committedIndex: Int,
    count: Int,
    loop: Boolean,
    motionEnabled: Boolean,
    isDragging: () -> Boolean,
    glideMs: Int
): Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val pos = remember { Animatable(committedIndex.toFloat()) }
    LaunchedEffect(committedIndex, count) {
        if (count <= 0 || isDragging()) return@LaunchedEffect
        val nearest = pos.value.roundToInt()
        val curIdx = Math.floorMod(nearest, count)
        var delta = committedIndex - curIdx
        if (loop) {
            if (delta > count / 2) delta -= count
            if (delta < -count / 2) delta += count
        }
        val target = (nearest + delta).toFloat()
        if (motionEnabled) pos.animateTo(target, tween(glideMs, easing = DIAL_GLIDE_EASING)) else pos.snapTo(target)
    }
    return pos
}

/**
 * Shared drag handling for the flywheel and the jog roller: the dial follows the finger
 * ([detentPx] of travel = one channel, drag left = next), ticks every [tickPx], previews the channel under
 * the needle, and on release settles (with a short velocity projection) and commits exactly once.
 * A tap without movement steps to the next channel, like the mockup.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.dialDragGestures(
    pos: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    count: () -> Int,
    loop: () -> Boolean,
    committedIndex: () -> Int,
    detentPx: Float,
    tickPx: Float,
    glideMs: Int,
    motionEnabled: () -> Boolean,
    setDragging: (Boolean) -> Unit,
    onTick: () -> Unit,
    onPreview: (Int?) -> Unit,
    onCrossDetent: (slot: Int, dir: Int) -> Unit,
    onCommit: (Int, Int) -> Unit,
    onTapNext: () -> Unit
) = coroutineScope {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val n = count()
        if (n <= 1) return@awaitEachGesture
        var overSlop = 0f
        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
            change.consume()
            overSlop = over
        }
        if (drag == null) {
            // Tap (an icon underneath may already have handled it).
            val up = currentEvent.changes.firstOrNull { it.id == down.id }
            if (up != null && !up.isConsumed && !up.pressed) onTapNext()
            return@awaitEachGesture
        }
        setDragging(true)
        val dragPosChannel = Channel<Float>(Channel.CONFLATED)
        val dragSnapJob = launch {
            pos.stop()
            for (p in dragPosChannel) {
                pos.snapTo(p)
            }
        }
        val startPos = pos.value
        var lastSentPos = startPos
        val tracker = VelocityTracker()
        tracker.addPosition(drag.uptimeMillis, drag.position)
        var travelPx = overSlop
        var lastTick = 0
        var lastSlot = startPos.roundToInt()
        fun update(totalPx: Float) {
            var p = startPos - totalPx / detentPx
            if (!loop()) {
                val lo = -0.35f
                val hi = n - 1 + 0.35f
                p = p.coerceIn(lo, hi)
            }
            lastSentPos = p
            dragPosChannel.trySend(p)
            val tick = (totalPx / tickPx).toInt()
            if (tick != lastTick) {
                lastTick = tick
                onTick()
            }
            val slot = p.roundToInt()
            if (slot != lastSlot) {
                val dir = if (slot > lastSlot) 1 else -1
                lastSlot = slot
                onCrossDetent(slot, dir)
                onPreview(Math.floorMod(slot, n))
            }
        }
        update(travelPx)
        val completed = horizontalDrag(drag.id) { change ->
            travelPx += change.positionChange().x
            tracker.addPosition(change.uptimeMillis, change.position)
            change.consume()
            update(travelPx)
        }
        dragPosChannel.close()
        dragSnapJob.cancel()
        setDragging(false)
        val velocityPx = if (completed) tracker.calculateVelocity().x else 0f
        // ~110ms of projected travel, at most two extra channels: a flick carries on a little, a slow drag stops where it is.
        val projected = (lastSentPos - (velocityPx * 0.11f) / detentPx).coerceIn(lastSentPos - 2f, lastSentPos + 2f)
        var targetSlot = projected.roundToInt()
        if (!loop()) targetSlot = targetSlot.coerceIn(0, n - 1)
        val targetIdx = Math.floorMod(targetSlot, n)
        if (targetSlot != lastSlot) onCrossDetent(targetSlot, if (targetSlot > lastSlot) 1 else -1)
        if (targetIdx != committedIndex()) {
            onCommit(targetIdx, if (targetSlot >= startPos.roundToInt()) 1 else -1)
        } else {
            onPreview(null)
        }
        launch {
            if (motionEnabled()) pos.animateTo(targetSlot.toFloat(), tween(glideMs, easing = DIAL_GLIDE_EASING))
            else pos.snapTo(targetSlot.toFloat())
        }
    }
}

/**
 * True on short windows (360×640-class phones, landscape). There the 48dp touch-target pass pushed the
 * On Air card's Play row below the deck, so the card and the deck trim visual padding, show a one-line
 * title and a slightly smaller dial. Small controls then rely on Compose's touch-target expansion, which
 * still gives them an effective 48dp hit area (and reports it to accessibility), instead of 48dp of layout.
 */
@Composable
private fun scannerLandscape(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    return size.width > size.height && with(LocalDensity.current) { size.height.toDp() } < 600.dp
}

@Composable
private fun scannerCompactHeight(): Boolean {
    val containerPx = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) { containerPx.toDp() } < 700.dp
}

@Composable
private fun ThumbArcFlywheelStage(
    channels: List<DialChannelDescriptor>,
    activeIndex: Int,
    committedIndex: Int,
    loop: Boolean,
    palette: app.hushpod.scanner.TonalStationPalette,
    hw: ScannerHardwarePalette,
    isDark: Boolean,
    motionEnabled: Boolean,
    accessibleModifier: Modifier,
    onDetentTick: () -> Unit,
    onPreviewIndex: (Int?) -> Unit,
    onStep: (Int) -> Unit,
    onSelectIndex: (Int, Int) -> Unit
) {
    val total = channels.size
    val dragging = remember { mutableStateOf(false) }
    val pos = rememberDialPosition(committedIndex, total, loop, motionEnabled, { dragging.value }, glideMs = 300)
    val center by remember { derivedStateOf { pos.value.roundToInt() } }

    // Mockup progressive ripple: the three inter-dots behind the new stop light at 0/70/140ms for 140ms each.
    val ripple = remember { Animatable(1f) }
    val rippleSlot = remember { mutableIntStateOf(0) }
    val rippleDir = remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    fun fireRipple(slot: Int, dir: Int) {
        if (!motionEnabled) return
        rippleSlot.intValue = slot
        rippleDir.intValue = dir
        scope.launch {
            ripple.snapTo(0f)
            ripple.animateTo(1f, tween(280, easing = LinearEasing))
        }
    }
    // Steppers, icon taps and the Preset Bank move the dial without a drag: ripple those too
    // (a drag already rippled on each detent it crossed).
    val lastCommitted = remember { intArrayOf(committedIndex) }
    val committedByDrag = remember { booleanArrayOf(false) }
    LaunchedEffect(committedIndex) {
        val byDrag = committedByDrag[0]
        committedByDrag[0] = false
        if (committedIndex != lastCommitted[0] && !byDrag && !dragging.value && total > 0) {
            var d = committedIndex - lastCommitted[0]
            if (loop) {
                if (d > total / 2) d -= total
                if (d < -total / 2) d += total
            }
            fireRipple(center + d, if (d >= 0) 1 else -1)
        }
        lastCommitted[0] = committedIndex
    }

    val latestChannels by rememberUpdatedState(channels)
    val latestCommitted by rememberUpdatedState(committedIndex)
    val latestLoop by rememberUpdatedState(loop)
    val latestMotion by rememberUpdatedState(motionEnabled)
    val latestTick by rememberUpdatedState(onDetentTick)
    val latestPreview by rememberUpdatedState(onPreviewIndex)
    val latestSelect by rememberUpdatedState(onSelectIndex)
    val latestStep by rememberUpdatedState(onStep)

    // Compact windows draw the whole dial at 84% (stage 161dp instead of 192dp); proportions are kept.
    val k = if (scannerCompactHeight()) 0.84f else 1f
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .systemGestureExclusion()
            .height(192.dp * k)
            // Mockup `#arc2DialStage` is overflow:hidden; the lower half of the bezel sits below the well.
            .clipToBounds()
            .then(accessibleModifier)
            .pointerInput(total) {
                val dynStepDeg = when {
                    total <= 1 -> 24f
                    total == 2 -> 48f
                    total == 3 -> 36f
                    total == 4 -> 30f
                    else -> 24f
                }
                val scaledDetentPx = (26.dp.toPx() * 1.22f) * (dynStepDeg / 24f)
                val ticksPerDetent = (dynStepDeg / 6f).coerceAtLeast(1f)
                dialDragGestures(
                    pos = pos,
                    count = { latestChannels.size },
                    loop = { latestLoop },
                    committedIndex = { latestCommitted },
                    detentPx = scaledDetentPx,
                    tickPx = scaledDetentPx / ticksPerDetent,
                    glideMs = 300,
                    motionEnabled = { latestMotion },
                    setDragging = { dragging.value = it },
                    onTick = { latestTick() },
                    onPreview = { latestPreview(it) },
                    onCrossDetent = { slot, dir -> fireRipple(slot, dir) },
                    onCommit = { idx, dir ->
                        committedByDrag[0] = true
                        latestSelect(idx, dir)
                    },
                    onTapNext = { latestStep(1) }
                )
            }
    ) {
        val density = LocalDensity.current
        val stageW = with(density) { maxWidth.toPx() }
        val cx = stageW / 2f
        val cy = with(density) { (188.dp * k).toPx() }
        val dotRadius = with(density) { (132.dp * k).toPx() }
        val iconRadius = with(density) { (160.dp * k).toPx() }
        val stepDeg = when {
            total <= 1 -> 24f
            total == 2 -> 48f
            total == 3 -> 36f
            total == 4 -> 30f
            else -> 24f
        }
        val subStepDeg = 6f
        val ticksPerDetent = (stepDeg / subStepDeg).roundToInt().coerceAtLeast(1)

        // 1. Full -78°..+78° dot arc (a small tick every 6° around the whole bezel) + station stops at stepDeg.
        // Drawn every frame of a drag or glide, so the stop slots go in a reused buffer instead of new lists.
        val slotBuf = remember { IntArray(DOT_SLOT_OFFSETS.size) }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val p = pos.value
            fun pt(deg: Float, r: Float): Offset {
                val rad = (deg - 90.0) * (PI / 180.0)
                return Offset(cx + (r * cos(rad)).toFloat(), cy + (r * sin(rad)).toFloat())
            }
            fun edge(deg: Float) = ((78f - kotlin.math.abs(deg)) / 10f).coerceIn(0f, 1f)
            val anchor = p.roundToInt()
            // Nearest slots first (0, +1, -1, …) so a short looping dial keeps the stop closest to the needle.
            var slotCount = 0
            if (total > 0) {
                for (o in DOT_SLOT_OFFSETS) {
                    val slot = anchor + o
                    if (!loop && (slot < 0 || slot > total - 1)) continue
                    val idx = Math.floorMod(slot, total)
                    var dup = false
                    for (j in 0 until slotCount) if (Math.floorMod(slotBuf[j], total) == idx) { dup = true; break }
                    if (!dup) slotBuf[slotCount++] = slot
                }
                java.util.Arrays.sort(slotBuf, 0, slotCount)
            }

            // Draw full continuous 6° small-dot arc across -78°..+78°, skipping positions occupied by a station stop.
            val phaseDeg = ((-p * stepDeg) % subStepDeg + subStepDeg) % subStepDeg
            var d = -78f + phaseDeg
            while (d <= 78f) {
                val e = edge(d)
                var onStop = false
                for (j in 0 until slotCount) if (kotlin.math.abs((slotBuf[j] - p) * stepDeg - d) < 2.5f) { onStop = true; break }
                if (e > 0f && !onStop) {
                    drawCircle(hw.dotInactive.copy(alpha = hw.dotInactive.alpha * e), 1.4.dp.toPx(), pt(d, dotRadius))
                }
                d += subStepDeg
            }

            // Draw station stop dots.
            for (j in 0 until slotCount) {
                val slot = slotBuf[j]
                val stopDeg = (slot - p) * stepDeg
                val e = edge(stopDeg)
                if (e <= 0f) continue
                val dist = kotlin.math.abs(slot - p)
                val activeness = (1f - dist * 2f).coerceIn(0f, 1f)
                val fade = when {
                    dist <= 1f -> 1f - 0.15f * dist
                    dist <= 2f -> 0.85f - 0.33f * (dist - 1f)
                    else -> 0.52f
                }
                val c = pt(stopDeg, dotRadius)
                if (activeness > 0f) {
                    drawCircle(palette.accent.copy(alpha = 0.28f * activeness), 9.dp.toPx(), c)
                }
                drawCircle(
                    color = androidx.compose.ui.graphics.lerp(hw.dotStopInactive.copy(alpha = hw.dotStopInactive.alpha * fade), palette.accent, activeness)
                        .let { it.copy(alpha = it.alpha * e) },
                    radius = (3.8f + 1.4f * activeness).dp.toPx(),
                    center = c
                )
            }
            val rt = ripple.value
            if (rt < 1f) {
                val stopDeg = (rippleSlot.intValue - p) * stepDeg
                for (j in 0 until minOf(3, ticksPerDetent)) {
                    val ms = rt * 280f
                    if (ms >= j * 70f && ms <= j * 70f + 140f) {
                        val rd = stopDeg - rippleDir.intValue * (subStepDeg * (3 - j))
                        if (edge(rd) > 0f) drawCircle(palette.accent.copy(alpha = 0.95f), 2.8.dp.toPx(), pt(rd, dotRadius))
                    }
                }
            }

            // Needle: scaled proportionally at y = 60dp.
            val needleTop = 60.dp.toPx()
            val needleBottom = needleTop + 12.dp.toPx()
            drawLine(palette.accent.copy(alpha = 0.30f), Offset(cx, needleTop), Offset(cx, needleBottom), 7.dp.toPx(), StrokeCap.Round)
            drawLine(palette.accent, Offset(cx, needleTop), Offset(cx, needleBottom), 2.4.dp.toPx(), StrokeCap.Round)
        }

        // 2. Station icons on the outer band (radius 160dp, 48dp hit target wrapping 30dp visual circle).
        if (total > 0) {
            // Edge slots whose 30dp icon would cross the clipped stage edge are left out (on a ~360dp
            // phone that is ±3 at 72°, where the icon is mostly faded anyway) instead of being cut off.
            val iconHalfPx = with(density) { 17.dp.toPx() }
            val maxOffset = (1..3).lastOrNull { o ->
                val sideDeg = o * stepDeg
                sideDeg < 78f && cx - iconRadius * sin(sideDeg * PI / 180.0).toFloat() >= iconHalfPx
            } ?: 1
            val offsets = listOf(0, 1, -1, 2, -2, 3, -3).filter { kotlin.math.abs(it) <= maxOffset }
            val used = HashSet<Int>()
            val slots = offsets.mapNotNull { o ->
                val slot = center + o
                if (!loop && (slot < 0 || slot > total - 1)) return@mapNotNull null
                val idx = Math.floorMod(slot, total)
                if (used.add(idx)) slot else null
            }
            val btnHalfPx = with(density) { 24.dp.toPx() }
            slots.forEach { slot ->
                key(slot) {
                    val stIdx = Math.floorMod(slot, total)
                    val ch = channels[stIdx]
                    val isCur = slot == center
                    Box(
                        modifier = Modifier
                            .offset {
                                val deg = (slot - pos.value) * stepDeg
                                val rad = (deg - 90.0) * (PI / 180.0)
                                IntOffset(
                                    (cx + iconRadius * cos(rad).toFloat() - btnHalfPx).roundToInt(),
                                    (cy + iconRadius * sin(rad).toFloat() - btnHalfPx).roundToInt()
                                )
                            }
                            .graphicsLayer {
                                val dist = kotlin.math.abs(slot - pos.value)
                                val deg = dist * stepDeg
                                alpha = (when {
                                    dist <= 1f -> 1f - 0.15f * dist
                                    dist <= 2f -> 0.85f - 0.33f * (dist - 1f)
                                    else -> 0.52f
                                } * ((78f - deg) / 10f).coerceIn(0f, 1f))
                            }
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { latestSelect(stIdx, if (slot >= center) 1 else -1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(if (isCur) hw.iconActiveBg else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = ScannerIcons.resolve(ch.iconId),
                                contentDescription = ch.displayTitle(),
                                tint = if (isCur) palette.accent else hw.iconInactive,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. Half-recessed flywheel: 224dp bezel (top at y = 76dp), 180dp knurled cap.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 76.dp * k)
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .requiredSize(224.dp * k)
                .drawBehind {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(hw.bezelLight, hw.bezelDark),
                            center = Offset(size.width * 0.35f, size.height * 0.30f),
                            radius = size.width * 0.85f
                        )
                    )
                }
                .border(1.dp, Color.White.copy(alpha = if (isDark) 0.12f else 0.5f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .requiredSize(180.dp * k)
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(hw.capColors))
                    .border(1.dp, Color.White.copy(alpha = if (isDark) 0.18f else 0.6f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Follows the finger: drag left (next) turns the cap counter-clockwise.
                    drawRotate(degrees = -pos.value * 24f) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val inner = size.width / 2f - 15.dp.toPx()
                        val outer = size.width / 2f - 6.dp.toPx()
                        for (a in 0 until 360 step 30) {
                            val r = a * (PI / 180.0)
                            drawLine(
                                color = hw.gripMark,
                                start = Offset(c.x + (inner * cos(r)).toFloat(), c.y + (inner * sin(r)).toFloat()),
                                end = Offset(c.x + (outer * cos(r)).toFloat(), c.y + (outer * sin(r)).toFloat()),
                                strokeWidth = 1.5.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(64.dp * k)
                        .clip(CircleShape)
                        .drawBehind {
                            if (isDark) {
                                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.42f))))
                            } else {
                                drawCircle(hw.dimpleBg)
                            }
                        }
                        .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.scanner_dial_tune),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 0.9.sp,
                        color = hw.dimpleText
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineBacklitPresetBank(
    channels: List<DialChannelDescriptor>,
    activeIndex: Int,
    stationCount: Int,
    hw: ScannerHardwarePalette,
    isDark: Boolean,
    fixedHeight: androidx.compose.ui.unit.Dp,
    toggleLabel: String,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    onAddStation: () -> Unit
) {
    val presetNewEpisodesLabel = stringResource(R.string.scanner_a11y_new_episodes)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(fixedHeight)
            .background(hw.presetBg)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.scanner_preset_bank_title),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                letterSpacing = 1.sp,
                color = if (isDark) Color.White.copy(alpha = 0.65f) else Color(0xFF475060)
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            gridItemsIndexed(channels, key = { _, ch -> "pb_${ch.source.raw}" }) { idx, ch ->
                val isAct = idx == activeIndex
                val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                val chTag = channelReadout(ch.source, idx, stationCount)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isAct) chPal.accent.copy(alpha = 0.14f) else hw.presetCardBg)
                        .border(
                            width = if (isAct) 1.2.dp else 1.dp,
                            color = if (isAct) chPal.accent else hw.presetCardBorder,
                            shape = RoundedCornerShape(10.dp)
                        )
                        // Preset cards are tabs with a selected state; the unseen dot is spoken.
                        .selectable(selected = isAct, role = Role.Tab, onClick = { onSelect(idx) })
                        .semantics { if (ch.hasUnseen && !isAct) stateDescription = presetNewEpisodesLabel }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isAct) chPal.accent else hw.dotInactive)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = ch.displayTitleCaps(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isAct) chPal.accentTextOn(hw.presetCardBg) else if (isDark) Color(0xFFE6E8EE) else Color(0xFF1A1F29),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = chTag,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            color = if (isDark) Color.White.copy(alpha = 0.6f) else Color(0xFF5A6475),
                            maxLines = 1
                        )
                    }
                    if (ch.hasUnseen && !isAct) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(chPal.accent)
                        )
                    }
                }
            }
            item(key = "pb_add_new") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(hw.presetCardBg)
                        .border(1.dp, hw.presetCardBorder, RoundedCornerShape(10.dp))
                        .clickable(onClick = onAddStation)
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        tint = if (isDark) Color(0xFFE6E8EE) else Color(0xFF1A1F29),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.scanner_preset_new_station),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) Color(0xFFE6E8EE) else Color(0xFF1A1F29)
                    )
                }
            }
        }
    }
}

@Composable
private fun JogWheelStage(
    channels: List<DialChannelDescriptor>,
    committedIndex: Int,
    loop: Boolean,
    palette: app.hushpod.scanner.TonalStationPalette,
    hw: ScannerHardwarePalette,
    isDark: Boolean,
    motionEnabled: Boolean,
    accessibleModifier: Modifier,
    onDetentTick: () -> Unit,
    onPreviewIndex: (Int?) -> Unit,
    onStep: (Int) -> Unit,
    onSelectIndex: (Int, Int) -> Unit
) {
    val total = channels.size
    val dragging = remember { mutableStateOf(false) }
    val pos = rememberDialPosition(committedIndex, total, loop, motionEnabled, { dragging.value }, glideMs = 300)
    val center by remember { derivedStateOf { pos.value.roundToInt() } }
    val scope = rememberCoroutineScope()

    // Roller feedback (mockup): interTickPulse 95ms scale 1.015 on every tick, hapticLockPulse 200ms scale 1.045 on lock.
    val rollerScale = remember { Animatable(1f) }
    val runningPulsePeak = remember { FloatArray(1) }
    fun pulse(peak: Float, ms: Int) {
        if (!motionEnabled) return
        // Ticks arrive every few ms while turning: let a running pulse finish unless a stronger one (lock) comes.
        if (rollerScale.isRunning && peak <= runningPulsePeak[0]) return
        runningPulsePeak[0] = peak
        scope.launch {
            rollerScale.animateTo(peak, tween(ms * 45 / 100))
            rollerScale.animateTo(1f, tween(ms * 55 / 100))
        }
    }
    // Tick-highlight trail: ticks between the old and the new stop light one after another, 42ms apart,
    // each for 180ms (only the last six of a long path).
    val trail = remember { Animatable(1f) }
    val trailFrom = remember { mutableFloatStateOf(0f) }
    val trailTo = remember { mutableFloatStateOf(0f) }
    fun fireTrail(fromSlot: Float, toSlot: Float) {
        if (!motionEnabled || fromSlot == toSlot) return
        trailFrom.floatValue = fromSlot
        trailTo.floatValue = toSlot
        scope.launch {
            trail.snapTo(0f)
            trail.animateTo(1f, tween(6 * 42 + 180, easing = LinearEasing))
        }
    }
    val lastCommitted = remember { intArrayOf(committedIndex) }
    LaunchedEffect(committedIndex) {
        if (committedIndex != lastCommitted[0] && total > 0) {
            var d = committedIndex - lastCommitted[0]
            if (loop) {
                if (d > total / 2) d -= total
                if (d < -total / 2) d += total
            }
            if (!dragging.value) fireTrail(center.toFloat(), (center + d).toFloat())
            pulse(1.045f, 200)
        }
        lastCommitted[0] = committedIndex
    }

    val latestChannels by rememberUpdatedState(channels)
    val latestCommitted by rememberUpdatedState(committedIndex)
    val latestLoop by rememberUpdatedState(loop)
    val latestMotion by rememberUpdatedState(motionEnabled)
    val latestTick by rememberUpdatedState(onDetentTick)
    val latestPreview by rememberUpdatedState(onPreviewIndex)
    val latestSelect by rememberUpdatedState(onSelectIndex)
    val latestStep by rememberUpdatedState(onStep)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 1. Station ruler: 64dp per stop, 48dp icon touch box above major/minor ticks.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isDark) Color.White.copy(alpha = 0.03f) else Color.Black.copy(alpha = 0.05f))
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val centerX = widthPx / 2f
            val spacingPx = with(density) { 64.dp.toPx() }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = pos.value
                val tickBottom = size.height - 4.dp.toPx()
                val base = kotlin.math.floor(p).toInt()
                val span = (size.width / spacingPx).toInt() / 2 + 2
                for (slot in (base - span)..(base + span)) {
                    if (!loop && (slot < 0 || slot > total - 1)) continue
                    val x = centerX + (slot - p) * spacingPx
                    val activeness = (1f - kotlin.math.abs(slot - p) * 2f).coerceIn(0f, 1f)
                    drawLine(
                        color = androidx.compose.ui.graphics.lerp(hw.dotStopInactive, palette.accent, activeness),
                        start = Offset(x, tickBottom - (9f + 4f * activeness).dp.toPx()),
                        end = Offset(x, tickBottom),
                        strokeWidth = 2.dp.toPx()
                    )
                    if (!loop && slot == total - 1) continue
                    for (m in 1..4) {
                        val mx = x + spacingPx * m / 5f
                        drawLine(hw.dotInactive, Offset(mx, tickBottom - 6.dp.toPx()), Offset(mx, tickBottom), 1.5.dp.toPx())
                    }
                }
                // Trail
                val tt = trail.value
                if (tt < 1f) {
                    val from = trailFrom.floatValue
                    val to = trailTo.floatValue
                    val dir = if (to > from) 1 else -1
                    val steps = (kotlin.math.abs(to - from) * 5f).roundToInt()
                    val first = (steps - 6).coerceAtLeast(0)
                    val ms = tt * (6 * 42 + 180)
                    for (i in first until steps) {
                        val k = i - first
                        if (ms < k * 42f || ms > k * 42f + 180f) continue
                        val tickSlot = from + dir * (i + 1) / 5f
                        val x = centerX + (tickSlot - p) * spacingPx
                        val h = 6.dp.toPx() * 1.4f
                        drawLine(palette.accent.copy(alpha = 0.35f), Offset(x, tickBottom - h), Offset(x, tickBottom), 5.dp.toPx())
                        drawLine(palette.accent, Offset(x, tickBottom - h), Offset(x, tickBottom), 2.dp.toPx())
                    }
                }
                // Needle (4dp, accent glow), fixed at centre.
                drawLine(palette.accent.copy(alpha = 0.30f), Offset(centerX, 2.dp.toPx()), Offset(centerX, size.height - 2.dp.toPx()), 8.dp.toPx(), StrokeCap.Round)
                drawLine(palette.accent, Offset(centerX, 2.dp.toPx()), Offset(centerX, size.height - 2.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            }

            val iconBtnHalfPx = with(density) { 24.dp.toPx() }
            val visible = (widthPx / spacingPx).toInt() / 2 + 1
            val used = HashSet<Int>()
            val slots = (listOf(0) + (1..visible).flatMap { listOf(it, -it) }).mapNotNull { o ->
                val slot = center + o
                if (!loop && (slot < 0 || slot > total - 1)) return@mapNotNull null
                if (total == 0) return@mapNotNull null
                if (used.add(Math.floorMod(slot, total))) slot else null
            }
            slots.forEach { slot ->
                key(slot) {
                    val idx = Math.floorMod(slot, total)
                    val ch = channels[idx]
                    val isCur = slot == center
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (centerX + (slot - pos.value) * spacingPx - iconBtnHalfPx).roundToInt(),
                                    0
                                )
                            }
                            .graphicsLayer {
                                alpha = (1f - kotlin.math.abs(slot - pos.value) * 0.25f).coerceIn(0.35f, 1f)
                            }
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { latestSelect(idx, if (slot >= center) 1 else -1) }
                            .padding(bottom = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ScannerIcons.resolve(ch.iconId),
                            contentDescription = ch.displayTitle(),
                            tint = if (isCur) palette.accent else hw.iconInactive,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // 2. Knurled roller (48dp): the 8dp knurl pattern scrolls with the finger, 28dp per channel.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .systemGestureExclusion()
                .height(48.dp)
                .graphicsLayer {
                    scaleX = rollerScale.value
                    scaleY = rollerScale.value
                }
                .clip(RoundedCornerShape(12.dp))
                .background(hw.jogRidgeDark)
                .border(1.dp, Color.White.copy(alpha = if (isDark) 0.10f else 0.5f), RoundedCornerShape(12.dp))
                .then(accessibleModifier)
                .pointerInput(Unit) {
                    dialDragGestures(
                        pos = pos,
                        count = { latestChannels.size },
                        loop = { latestLoop },
                        committedIndex = { latestCommitted },
                        detentPx = 30.dp.toPx(),
                        tickPx = 11.dp.toPx(),
                        glideMs = 300,
                        motionEnabled = { latestMotion },
                        setDragging = { dragging.value = it },
                        onTick = {
                            latestTick()
                            pulse(1.015f, 95)
                        },
                        onPreview = { latestPreview(it) },
                        onCrossDetent = { slot, dir -> fireTrail((slot - dir).toFloat(), slot.toFloat()) },
                        onCommit = { idx, dir -> latestSelect(idx, dir) },
                        onTapNext = { latestStep(1) }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 8.dp.toPx()
                val shift = -pos.value * 28.dp.toPx()
                val phase = ((shift % step) + step) % step
                var x = phase
                while (x < size.width) {
                    drawLine(hw.jogRidgeLight, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                    x += step
                }
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = if (isDark) 0.65f else 0.22f),
                        0.28f to Color.White.copy(alpha = if (isDark) 0.06f else 0.35f),
                        0.50f to Color.White.copy(alpha = if (isDark) 0.12f else 0.45f),
                        0.78f to Color.Black.copy(alpha = if (isDark) 0.22f else 0.10f),
                        1.0f to Color.Black.copy(alpha = if (isDark) 0.72f else 0.28f)
                    )
                )
                val cx = size.width / 2f
                drawRoundRect(palette.accent.copy(alpha = 0.30f), Offset(cx - 4.dp.toPx(), 6.dp.toPx()), Size(8.dp.toPx(), size.height - 12.dp.toPx()), CornerRadius(4.dp.toPx()))
                drawRoundRect(palette.accent, Offset(cx - 2.dp.toPx(), 8.dp.toPx()), Size(4.dp.toPx(), size.height - 16.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
        }
    }
}

@Composable
private fun ModernChannelDock(
    channels: List<DialChannelDescriptor>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onAddStation: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val showChannelsLabel = stringResource(R.string.scanner_a11y_channel_list)
    val hideChannelsLabel = stringResource(R.string.scanner_a11y_hide_channel_list)

    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Handle: tap toggles; drag up opens the grid and drag down closes it.
            val dockDensity = LocalDensity.current
            val dockThresholdPx = with(dockDensity) { 24.dp.toPx() }
            val dockFlingPx = with(dockDensity) { 500.dp.toPx() }
            var dockDrag by remember { mutableFloatStateOf(0f) }
            val dockDragState = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
                dockDrag += delta
                if (!expanded && dockDrag < -dockThresholdPx) {
                    expanded = true
                    dockDrag = 0f
                } else if (expanded && dockDrag > dockThresholdPx) {
                    expanded = false
                    dockDrag = 0f
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .draggable(
                        state = dockDragState,
                        orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
                        onDragStarted = { dockDrag = 0f },
                        onDragStopped = { velocity ->
                            if (!expanded && velocity < -dockFlingPx) expanded = true
                            else if (expanded && velocity > dockFlingPx) expanded = false
                            dockDrag = 0f
                        }
                    )
                    .clickable { expanded = !expanded }
                    .semantics {
                        contentDescription = if (expanded) hideChannelsLabel else showChannelsLabel
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f))
                )
            }

            if (!expanded) {
                // Keep the active pill in view when the channel changes from elsewhere.
                val dockState = rememberLazyListState(
                    initialFirstVisibleItemIndex = (activeIndex - 1).coerceAtLeast(0)
                )
                // Centre the active chip (scrolling to activeIndex - 1 let a wide chip push it off screen).
                LaunchedEffect(activeIndex) {
                    val info = dockState.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.index == activeIndex }
                    val viewport = info.viewportEndOffset - info.viewportStartOffset
                    if (item != null) {
                        val delta = (item.offset + item.size / 2f) - viewport / 2f
                        if (kotlin.math.abs(delta) > 1f) dockState.animateScrollBy(delta)
                    } else {
                        dockState.scrollToItem(activeIndex.coerceAtLeast(0))
                        val placed = dockState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
                        if (placed != null) dockState.scrollBy((placed.offset + placed.size / 2f) - viewport / 2f)
                    }
                }
                val newEpisodesLabel = stringResource(R.string.scanner_a11y_new_episodes)
                LazyRow(state = dockState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(channels, key = { _, ch -> "mod_${ch.source.raw}" }) { idx, ch ->
                        val isCur = idx == activeIndex
                        val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCur) chPal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .widthIn(max = 180.dp)
                                .border(
                                    width = if (isCur) 1.5.dp else 1.dp,
                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                // A tab with a selected state; the unseen dot is spoken.
                                .selectable(selected = isCur, role = Role.Tab, onClick = { onSelectIndex(idx) })
                                .semantics {
                                    if (ch.hasUnseen && !isCur) stateDescription = newEpisodesLabel
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = ScannerIcons.resolve(ch.iconId),
                                    contentDescription = null,
                                    tint = if (isCur) chPal.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = ch.displayTitle(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isCur) chPal.accentText else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                // The mockup's chip rail: count badge, and the unseen dot on other channels.
                                if (ch.badgeCountText.isNotBlank() && ch.badgeCountText != "0") {
                                    Text(
                                        text = ch.badgeCountText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCur) chPal.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(
                                                if (isCur) chPal.accent.copy(alpha = 0.16f)
                                                else MaterialTheme.colorScheme.surfaceContainerHighest
                                            )
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                                if (ch.hasUnseen && !isCur) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(chPal.accent)
                                    )
                                }
                            }
                        }
                    }
                    item(key = "mod_add") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                                .clickable(onClick = onAddStation)
                        ) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(stringResource(R.string.scanner_dock_new), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 210.dp)
                ) {
                    gridItemsIndexed(channels, key = { _, ch -> "mod_grid_${ch.source.raw}" }) { idx, ch ->
                        val isCur = idx == activeIndex
                        val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCur) chPal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .border(
                                    width = if (isCur) 1.5.dp else 1.dp,
                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onSelectIndex(idx)
                                    expanded = false
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = ScannerIcons.resolve(ch.iconId),
                                    contentDescription = null,
                                    tint = if (isCur) chPal.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = ch.displayTitle(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isCur) chPal.accentText else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Text on the tinted station card using MaterialTheme surface tokens. */
@Composable
private fun onCardTextColor(): Color = MaterialTheme.colorScheme.onSurface

private val TabularNums = TextStyle(fontFeatureSettings = "tnum")

/**
 * Mockup `.preset-key`: radius morphs to 12dp and the key sinks to scale .97 while pressed
 * (transform 160ms / radius 180ms, cubic-bezier(.2,.9,.3,1)). Values are read in the layer block,
 * so pressing never recomposes the card.
 */
@Composable
private fun PresetKey(
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    restingRadius: androidx.compose.ui.unit.Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    contentDescription: String? = null,
    /** What a tap does, for TalkBack ("Pause" on a playing key that reads "Playing"). */
    onClickLabel: String? = null,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "presetKeyScale"
    )
    val radius = animateDpAsState(
        targetValue = if (pressed) 12.dp else restingRadius,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "presetKeyRadius"
    )
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                shape = RoundedCornerShape(radius.value)
                clip = true
                shadowElevation = if (pressed) 1.dp.toPx() else 3.dp.toPx()
            }
            .background(containerColor)
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(color = contentColor),
                onClickLabel = onClickLabel,
                role = Role.Button,
                onClick = onClick
            )
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * True while the Scanner is actually seen: Now Playing isn't open over it and the screen is RESUMED.
 * Looping decorations (EQ bars, the On Air LED) stop drawing frames otherwise.
 */
@Composable
internal fun rememberScannerOnScreen(): Boolean {
    val nowPlayingVisible = LocalNowPlayingVisible.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateFlow.collectAsState()
    return !nowPlayingVisible && state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
}

/** On-air LED. Mockup `animate-pulse`: opacity 1 -> .5 -> 1 over 2s, cubic-bezier(.4,0,.6,1), only while playing. */
@Composable
private fun OnAirLed(color: Color, pulsing: Boolean, dimmed: Boolean) {
    val alpha: State<Float> = if (pulsing && rememberScannerOnScreen()) {
        rememberInfiniteTransition(label = "onAirLed").animateFloat(
            initialValue = 1f,
            targetValue = 0.5f,
            animationSpec = infiniteRepeatable(tween(1000, easing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)), RepeatMode.Reverse),
            label = "onAirLedAlpha"
        )
    } else {
        remember(dimmed) { mutableFloatStateOf(if (dimmed) 0.45f else 1f) }
    }
    Box(
        modifier = Modifier
            .size(8.dp)
            .graphicsLayer { this.alpha = alpha.value }
            .clip(CircleShape)
            .background(color)
    )
}

/** "25 min left", "1 hr 5 min left", translated. */
@Composable
private fun formatMinutesLeft(sec: Int): String = stringResource(R.string.lineup_time_left, formatListeningTime(sec))

/**
 * The card's 6dp scrub bar and its tabular times. It is its own scope so the once-a-second position tick
 * recomposes only this, and the bar fill reads the position in the draw phase.
 */
@Composable
private fun CardScrubBar(
    livePos: State<Long>?,
    staticPosMs: Long,
    durMs: Long,
    adSegments: List<Pair<Long, Long>>,
    muteStarts: List<Long>,
    accent: Color,
    isDark: Boolean,
    textColor: Color,
    barModifier: Modifier
) {
    val adColor = MaterialTheme.colorScheme.error.copy(alpha = 0.78f)
    val muteColor = MaterialTheme.colorScheme.tertiary
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .then(barModifier)
    ) {
        val posMs = (livePos?.value ?: staticPosMs).coerceIn(0L, durMs)
        drawRect(color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f))
        drawRect(color = accent, size = Size(size.width * (posMs.toFloat() / durMs).coerceIn(0f, 1f), size.height))
        adSegments.forEach { (startMs, endMs) ->
            val x0 = (startMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
            val x1 = (endMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
            drawRect(color = adColor, topLeft = Offset(x0, 0f), size = Size((x1 - x0).coerceAtLeast(2.dp.toPx()), size.height))
        }
        muteStarts.forEach { startMs ->
            val x = (startMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
            drawRect(color = muteColor, topLeft = Offset(x, 0f), size = Size(2.dp.toPx(), size.height))
        }
    }
    Spacer(Modifier.height(4.dp))
    val posMs = (livePos?.value ?: staticPosMs).coerceIn(0L, durMs)
    val remainingAdMs = adSegments.sumOf { (s, e) -> (e - s.coerceAtLeast(posMs)).coerceAtLeast(0L) }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = formatClockMs(posMs),
            style = MaterialTheme.typography.labelSmall.merge(TabularNums),
            color = textColor
        )
        val remStr = buildString {
            append("-${formatClockMs((durMs - posMs).coerceAtLeast(0L))}")
            if (remainingAdMs >= 1000L) append(" (-${formatClockMs(remainingAdMs)})")
        }
        Text(
            text = remStr,
            style = MaterialTheme.typography.labelSmall.merge(TabularNums),
            color = textColor
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private fun leadBundleOf(channel: DialChannelDescriptor): PodcastEpisodeBundle? = when (channel.source) {
    is ActivePlaybackSource.Station -> channel.lineup?.primaryItems?.firstOrNull()?.bundle
    else -> channel.previewBundles.firstOrNull()
}

/**
 * Which channel the player has actually loaded comes from the item's own ACTIVE_SOURCE tag. The pref flips the
 * moment the dial moves while the old station's episode keeps playing until the tune lands; trusting the pref
 * showed the previous station's episode on the new card for a moment.
 */
private fun isChannelLoadedInPlayer(channel: DialChannelDescriptor, activeSourceRaw: String, playerVm: MediaPlayerViewModel): Boolean {
    if (playerVm.metadataEpisodeId.isNullOrBlank()) return false
    val loadedSourceRaw = playerVm.mediaMetadata?.extras
        ?.getString(app.hushpod.api.db.model.MediaMetadataExtra.ACTIVE_SOURCE.name)
        ?: PlaybackStatePrefs.SOURCE_UP_NEXT
    return loadedSourceRaw == channel.source.raw && activeSourceRaw == channel.source.raw
}

/** The episode the On Air card shows for [channel]: the loaded one, or the channel's lead before it loads. */
private fun onAirEpisodeIdFor(channel: DialChannelDescriptor, activeSourceRaw: String, playerVm: MediaPlayerViewModel): String? =
    if (isChannelLoadedInPlayer(channel, activeSourceRaw, playerVm)) playerVm.metadataEpisodeId
    else leadBundleOf(channel)?.episode?.id

@Composable
private fun OnAirEditorialCard(
    activeChannel: DialChannelDescriptor,
    activeSourceRaw: String,
    palette: app.hushpod.scanner.TonalStationPalette,
    playerVm: MediaPlayerViewModel,
    globalSpeed: Float,
    isCheckingAudio: Boolean,
    filteringError: String? = null,
    onRetryFiltering: () -> Unit = {},
    motionEnabled: Boolean,
    onEditStation: (StationWithDetails) -> Unit,
    onShareStation: (StationWithDetails) -> Unit,
    onOpenNowPlaying: (PodcastEpisodeModel?) -> Unit,
    onSkipEpisode: (episodeId: String, stationId: String?, title: String) -> Unit,
    onClickPodcast: (String) -> Unit = {}
) {
    val resolvedPolicy by HushCastEngineBridge.resolvedAudioPolicyFlow.collectAsState()
    // Short windows: tighter spacing, one-line title, 36dp header buttons (48dp effective touch target).
    val compact = scannerCompactHeight()
    val gap = if (compact) 6.dp else 10.dp
    val leadBundle = leadBundleOf(activeChannel)
    val loadedEpisodeId = playerVm.metadataEpisodeId
    val isThisChannelLoadedInPlayer = isChannelLoadedInPlayer(activeChannel, activeSourceRaw, playerVm)
    val cardShowOrigin = if (isThisChannelLoadedInPlayer) playerVm.metadataOrigin else leadBundle?.episode?.origin
    // playerVm.currentPosition only changes on player events, so the card's bar and times sat still while
    // playing (in 1.2.0 too). The live position ticks once a second and is read only by the scrub bar and a
    // minute-granular derived value, so the rest of the card does not recompose every tick.
    val livePos = playerVm.rememberLivePositionMsState(1000L)
    val loadedRemainingSec by remember(playerVm) {
        derivedStateOf {
            val remMs = (playerVm.currentDuration - livePos.value).coerceAtLeast(0L)
            (((remMs + 59_999L) / 60_000L) * 60L).toInt()
        }
    }
    val displayTitle = if (isThisChannelLoadedInPlayer) {
        playerVm.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: leadBundle?.episode?.title
            ?: stringResource(R.string.scanner_card_nothing_queued)
    } else {
        leadBundle?.episode?.title ?: stringResource(R.string.scanner_card_all_caught_up)
    }
    val displayShow = if (isThisChannelLoadedInPlayer) {
        playerVm.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: leadBundle?.episode?.podcastTitle
            ?: activeChannel.displaySubtitle()
    } else {
        leadBundle?.episode?.podcastTitle ?: activeChannel.displaySubtitle()
    }
    val displayArt: Any? = if (isThisChannelLoadedInPlayer) {
        playerVm.mediaMetadata?.artworkUri ?: leadBundle?.episode?.imageUrl
    } else {
        leadBundle?.episode?.imageUrl
    }
    val sharedEpId = (if (isThisChannelLoadedInPlayer) loadedEpisodeId else leadBundle?.episode?.id).orEmpty()
    val displayBundle = remember(activeChannel, sharedEpId) {
        if (sharedEpId.isBlank()) null else {
            activeChannel.lineup?.let { l -> (l.primaryItems + l.continuationItems).firstOrNull { it.bundle.episode.id == sharedEpId }?.bundle }
                ?: activeChannel.previewBundles.firstOrNull { it.episode.id == sharedEpId }
                ?: leadBundle?.takeIf { it.episode.id == sharedEpId }
        }
    }

    // Between the dial landing and the tune finishing (~200 ms plus player prep) the card already shows the
    // new channel. Show it as on air when the tune will auto-play (same rule as selectChannelAtIndex), so the
    // status, LED and preset key do not flash "Paused / Play" on every turn.
    val tuningIntoPlay = !isThisChannelLoadedInPlayer && leadBundle != null &&
        (playerVm.isPlaying || activeChannel.source !is ActivePlaybackSource.UpNext)
    val isActivelyPlaying = (isThisChannelLoadedInPlayer && playerVm.isPlaying) || tuningIntoPlay
    // The brief's status lines, the same words as Now Playing ("On air · Checking audio…" while the hold
    // waits, even though the player is technically paused).
    val waitingForWifi by HushCastEngineBridge.waitingForWifiFlow.collectAsState()
    val res = LocalResources.current
    val statusText = when {
        !filteringError.isNullOrBlank() -> stringResource(R.string.scanner_status_check_failed)
        isCheckingAudio && waitingForWifi -> stringResource(R.string.scanner_status_waiting_for_wifi)
        isCheckingAudio -> stringResource(R.string.scanner_status_checking_audio)
        activeChannel.source is ActivePlaybackSource.UpNext -> {
            val n = activeChannel.badgeCountText.toIntOrNull() ?: 0
            res.getQuantityString(R.plurals.scanner_status_up_next_episodes, n, n)
        }
        activeChannel.source is ActivePlaybackSource.Playlist -> {
            val n = activeChannel.badgeCountText.toIntOrNull() ?: 0
            res.getQuantityString(R.plurals.scanner_status_playlist_episodes, n, n)
        }
        resolvedPolicy?.isAnyProtectionActive == false ->
            stringResource(if (isActivelyPlaying) R.string.scanner_status_on_air_original else R.string.scanner_status_paused_original)
        resolvedPolicy?.wordMutingEnabled == true ->
            stringResource(if (isActivelyPlaying) R.string.scanner_status_on_air_clean else R.string.scanner_status_paused_clean)
        resolvedPolicy?.adPolicy == AdPolicyMode.AUTO_SKIP ->
            stringResource(if (isActivelyPlaying) R.string.scanner_status_on_air_ads else R.string.scanner_status_paused_ads)
        else -> stringResource(if (isActivelyPlaying) R.string.scanner_status_on_air_ready else R.string.scanner_status_paused_ready)
    }

    val sharedScope = LocalSharedTransitionScope.current
    val nowPlayingVisible = LocalNowPlayingVisible.current
    val boundsTransform = remember(motionEnabled) { scannerSharedBoundsTransform(motionEnabled) }
    var showCardMenu by remember { mutableStateOf(false) }
    val goToShowLabel = stringResource(R.string.scanner_action_go_to_show)
    val openNowPlayingLabel = stringResource(R.string.scanner_action_open_now_playing)

    val isDark = ScannerPalette.isAppDarkTheme()
    val onCard = onCardTextColor()
    val context = LocalContext.current
    var adSegments by remember { mutableStateOf<List<Pair<Long, Long>>>(emptyList()) }
    var muteStarts by remember { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(sharedEpId, isThisChannelLoadedInPlayer) {
        if (sharedEpId.isBlank() || !isThisChannelLoadedInPlayer) {
            adSegments = emptyList()
            muteStarts = emptyList()
        } else {
            val (ads, mutes) = withContext(Dispatchers.IO) {
                runCatching {
                    val dao = AutoMuteDatabase.getInstance(context).dao()
                    val adList = dao.observeAdSegmentsByEpisode(sharedEpId).first().map { it.startMs to it.endMs }
                    val muteList = dao.loadResolvedMuteWindowsByEpisode(
                        sharedEpId,
                        app.hushpod.automute.dsp.MuteActionMode.entries.first()
                    ).filter { it.enabled }.map { it.startMs }
                    adList to muteList
                }.getOrDefault(emptyList<Pair<Long, Long>>() to emptyList<Long>())
            }
            adSegments = ads
            muteStarts = mutes
        }
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = palette.container,
        contentColor = onCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.accent.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = if (compact) 10.dp else 14.dp)) {
            // Header: LED + status · share / edit (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pillMod = if (sharedScope != null) {
                    with(sharedScope) {
                        Modifier.sharedElementWithCallerManagedVisibility(
                            sharedContentState = rememberSharedContentState("player_station_pill"),
                            visible = !nowPlayingVisible,
                            boundsTransform = boundsTransform
                        )
                    }
                } else Modifier
                Row(
                    modifier = pillMod
                        .weight(1f, fill = false)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isCheckingAudio) {
                        LoadingIndicator(
                            modifier = Modifier.size(16.dp),
                            color = palette.accent
                        )
                    } else {
                        OnAirLed(
                            color = palette.accent,
                            pulsing = isActivelyPlaying && motionEnabled,
                            dimmed = !isActivelyPlaying
                        )
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                activeChannel.stationDetails?.let { st ->
                    Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                        val chipBg = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.10f else 0.06f)
                        IconButton(
                            onClick = { onShareStation(st) },
                            modifier = Modifier
                                .size(if (compact) 36.dp else 48.dp)
                                .testTag("scanner_share_station_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(chipBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.scanner_a11y_share_station), modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(
                            onClick = { onEditStation(st) },
                            modifier = Modifier
                                .size(if (compact) 36.dp else 48.dp)
                                .testTag("scanner_edit_station_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(chipBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.lineup_action_edit_station), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            if (!compact) Spacer(Modifier.height(4.dp))

            // Art row (opens Now Playing)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    // The row opens Now Playing; "Go to show" is a long-press (and a TalkBack action), so
                    // the subtitle no longer steals taps meant for the title.
                    .combinedClickable(
                        enabled = isThisChannelLoadedInPlayer || leadBundle != null || !cardShowOrigin.isNullOrBlank(),
                        onClickLabel = openNowPlayingLabel,
                        onLongClickLabel = goToShowLabel,
                        onClick = {
                            if (isThisChannelLoadedInPlayer || leadBundle != null) onOpenNowPlaying(leadBundle?.episode)
                        },
                        onLongClick = if (cardShowOrigin.isNullOrBlank()) null else ({ showCardMenu = true })
                    )
                    .semantics {
                        val origin = cardShowOrigin
                        if (!origin.isNullOrBlank()) {
                            customActions = listOf(
                                CustomAccessibilityAction(goToShowLabel) { onClickPodcast(origin); true }
                            )
                        }
                    }
            ) {
                val artSharedMod = if (sharedScope != null && sharedEpId.isNotBlank()) {
                    with(sharedScope) {
                        Modifier.sharedElementWithCallerManagedVisibility(
                            sharedContentState = rememberSharedContentState("player_artwork_$sharedEpId"),
                            visible = !nowPlayingVisible,
                            boundsTransform = boundsTransform
                        )
                    }
                } else Modifier
                val titleSharedMod = if (sharedScope != null && sharedEpId.isNotBlank()) {
                    with(sharedScope) {
                        Modifier.sharedElementWithCallerManagedVisibility(
                            sharedContentState = rememberSharedContentState("player_title_$sharedEpId"),
                            visible = !nowPlayingVisible,
                            boundsTransform = boundsTransform
                        )
                    }
                } else Modifier

                Box {
                    ShimmerAsyncImage(
                        modifier = Modifier
                            .size(if (compact) 48.dp else 56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .then(artSharedMod),
                        model = displayArt,
                        // The row reads the title already (merged semantics); naming the art too read it twice.
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        targetSizePx = 168
                    )
                    // Anchored to the art: a popup in the Row itself took a spacing slot and nudged the art.
                    DropdownMenu(shape = expressiveMenuShape,expanded = showCardMenu, onDismissRequest = { showCardMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(goToShowLabel) },
                            leadingIcon = { Icon(Icons.Rounded.Podcasts, contentDescription = null) },
                            onClick = {
                                showCardMenu = false
                                cardShowOrigin?.let(onClickPodcast)
                            }
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = onCard.copy(alpha = 0.95f),
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleSharedMod
                    )
                    val remainingSec = if (isThisChannelLoadedInPlayer && playerVm.currentDuration > 0L) {
                        loadedRemainingSec
                    } else {
                        ((leadBundle?.episode?.duration ?: 0) - (leadBundle?.playState?.state ?: 0)).coerceAtLeast(0)
                    }
                    val released = displayBundle?.episode?.releasedAtMs?.let { releaseAgeLabel(it) }.orEmpty()
                    val minutesLeft = if (remainingSec > 0) formatMinutesLeft(remainingSec) else ""
                    val enrichedSub = buildString {
                        append(displayShow)
                        if (released.isNotBlank()) append(" · $released")
                        if (minutesLeft.isNotBlank()) append(" · $minutesLeft")
                    }
                    // Plain text, as in the mockup (`arc2ShowSub`).
                    Text(
                        text = enrichedSub,
                        style = MaterialTheme.typography.bodySmall,
                        color = onCard.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }

            // Unified policy chips from AudioPolicyResolver
            activeChannel.stationDetails?.station?.let { st ->
                val pills = stationPolicyBadgeLabels(
                    station = st,
                    globalSpeed = globalSpeed
                )
                if (pills.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        pills.forEach { pill ->
                            Text(
                                text = pill,
                                style = MaterialTheme.typography.labelSmall,
                                color = onCard,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.12f else 0.08f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Scrub bar: 6dp track, accent fill, error/tertiary ad/mute blocks, tnum times.
            val leadDurMs = (displayBundle?.episode?.duration ?: leadBundle?.episode?.duration ?: 0) * 1000L
            val loadedBar = isThisChannelLoadedInPlayer && playerVm.currentDuration > 0L
            if (loadedBar || leadDurMs > 0L) {
                val durMs = (if (loadedBar) playerVm.currentDuration else leadDurMs).coerceAtLeast(1L)
                val staticPosMs = ((leadBundle?.playState?.state ?: 0) * 1000L).coerceIn(0L, durMs)
                val scrubSharedMod = if (sharedScope != null) {
                    with(sharedScope) {
                        Modifier.sharedElementWithCallerManagedVisibility(
                            sharedContentState = rememberSharedContentState("player_scrub_bar"),
                            visible = !nowPlayingVisible,
                            boundsTransform = boundsTransform
                        )
                    }
                } else Modifier
                Spacer(Modifier.height(gap))
                CardScrubBar(
                    livePos = if (loadedBar) livePos else null,
                    staticPosMs = staticPosMs,
                    durMs = durMs,
                    adSegments = adSegments,
                    muteStarts = muteStarts,
                    accent = palette.accent,
                    isDark = isDark,
                    textColor = onCard.copy(alpha = 0.75f),
                    barModifier = scrubSharedMod
                )
            }

            // Play / Playing M3E morphing preset key + "Skip ep"
            if (!filteringError.isNullOrBlank()) {
                Spacer(Modifier.height(gap))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.lineup_shield_failed),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = filteringError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onRetryFiltering,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("scanner_retry_filtering_button")
                        ) {
                            Text(stringResource(R.string.scanner_action_retry), color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
            Spacer(Modifier.height(gap))
            val keyLabelStyle = MaterialTheme.typography.labelLarge
            val playKeyLabel = stringResource(if (isActivelyPlaying) R.string.scanner_key_playing else R.string.scanner_action_play)
            val skipKeyLabel = stringResource(R.string.scanner_action_skip_episode)
            // Measured, not guessed: where "Skip episode" and Play don't both fit on one line (narrow phones,
            // longer languages, large text), the skip key shows only its icon so Play never breaks mid-word.
            val keyTextMeasurer = rememberTextMeasurer()
            val playKeyTextWidths = listOf(
                stringResource(R.string.scanner_key_playing),
                stringResource(R.string.scanner_action_play)
            ).let { labels ->
                remember(labels, keyLabelStyle) {
                    labels.maxOf {
                        keyTextMeasurer.measure(it, keyLabelStyle.copy(fontWeight = FontWeight.SemiBold), maxLines = 1).size.width
                    }
                }
            }
            val skipKeyTextWidth = remember(skipKeyLabel, keyLabelStyle) {
                keyTextMeasurer.measure(skipKeyLabel, keyLabelStyle, maxLines = 1).size.width
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val keyChromeWidth = with(LocalDensity.current) {
                    // Each key's padding (16 + 16) and the gap between them, plus the play icon and its spacer.
                    (32.dp + 32.dp + 8.dp + 24.dp).toPx()
                }
                val skipIconOnly = playKeyTextWidths + skipKeyTextWidth + keyChromeWidth >
                    constraints.maxWidth
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PresetKey(
                        onClick = {
                            if (isThisChannelLoadedInPlayer && playerVm.isPlaying) {
                                playerVm.pause()
                            } else if (isThisChannelLoadedInPlayer) {
                                playerVm.play()
                            } else {
                                playerVm.tuneSource(activeChannel.source.raw, autoPlay = true)
                            }
                        },
                        containerColor = palette.accent,
                        contentColor = palette.accentOn,
                        restingRadius = if (isActivelyPlaying) 14.dp else 24.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        // TalkBack says what a tap does, not the key's state.
                        onClickLabel = stringResource(if (isActivelyPlaying) R.string.scanner_action_pause else R.string.scanner_action_play),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("scanner_play_button")
                    ) {
                        Icon(
                            imageVector = if (isActivelyPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = playKeyLabel,
                            style = keyLabelStyle,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val canSkipChannel = activeChannel.source is ActivePlaybackSource.Station ||
                        activeChannel.source is ActivePlaybackSource.Playlist
                    val skipEpId = (if (isThisChannelLoadedInPlayer) loadedEpisodeId else leadBundle?.episode?.id).orEmpty()
                    val skipTexts = rememberSkipTexts()
                    val skipButtonDescription = stringResource(
                        if (activeChannel.source is ActivePlaybackSource.Playlist) {
                            R.string.scanner_a11y_skip_playlist_episode
                        } else {
                            R.string.lineup_action_skip_episode_named
                        },
                        displayTitle
                    )
                    if (canSkipChannel && (isThisChannelLoadedInPlayer || leadBundle != null)) {
                        PresetKey(
                            onClick = {
                                onSkipEpisode(
                                    skipEpId,
                                    (activeChannel.source as? ActivePlaybackSource.Station)?.stationId,
                                    displayTitle
                                )
                            },
                            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.08f),
                            contentColor = onCard,
                            restingRadius = 24.dp,
                            contentPadding = PaddingValues(horizontal = if (skipIconOnly) 12.dp else 16.dp, vertical = 10.dp),
                            contentDescription = skipButtonDescription,
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .testTag("scanner_skip_episode_button")
                        ) {
                            if (skipIconOnly) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(22.dp))
                            } else {
                                Text(
                                    skipKeyLabel,
                                    style = keyLabelStyle,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatClockMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}

private data class UpcomingRow(
    val bundle: PodcastEpisodeBundle,
    val freshBadge: String?,
    /** "New around 8 AM · Skip to wait for it": when today's episode of the show should arrive. */
    val expectedNewAt: LocalTime?,
    /** Time left at the station's speed, minus skipped ads, as the full lineup shows it. */
    val adjustedRemainingSec: Int?
)

@Composable
private fun ComingUpNextPreviewCard(
    activeChannel: DialChannelDescriptor,
    currentEpisodeId: String?,
    maxRows: Int,
    hiddenEpisodeIds: Set<String>,
    undo: SkippedUndo?,
    /** The "Tap an Up Next episode to play it" setting, honored here like in the full lineup. */
    tapToPlay: Boolean,
    /** (id, name) of the station this one rolls over to once it's empty, for the empty state's Tune in. */
    rollover: Pair<String, String>?,
    onUndo: (SkippedUndo) -> Unit,
    onCloseUndo: () -> Unit,
    /** Station rows: skip until the station's day starts again ([UpcomingRow.expectedNewAt] for the strip). */
    onDismiss: (PodcastEpisodeBundle, LocalTime?) -> Unit,
    /** Up Next rows: take the episode out of Up Next (Undo puts it back). */
    onRemoveFromUpNext: (PodcastEpisodeBundle) -> Unit,
    onPlayEpisode: (PodcastEpisodeBundle) -> Unit,
    onTuneRollover: (String) -> Unit,
    onOpenFullLineup: () -> Unit,
    onClickEpisode: (PodcastEpisodeModel) -> Unit
) {
    val isStation = activeChannel.source is ActivePlaybackSource.Station
    val isUpNext = activeChannel.source is ActivePlaybackSource.UpNext
    val skipTexts = rememberSkipTexts()
    val upcomingRows: List<UpcomingRow> = remember(activeChannel, currentEpisodeId, hiddenEpisodeIds, maxRows) {
        when (activeChannel.source) {
            is ActivePlaybackSource.Station -> activeChannel.lineup?.primaryItems.orEmpty()
                .asSequence()
                .filter { it.bundle.episode.id != currentEpisodeId && it.bundle.episode.id !in hiddenEpisodeIds }
                .take(maxRows)
                .map { UpcomingRow(it.bundle, it.freshBadge, it.expectedNewAt, it.adjustedRemainingSec.takeIf { sec -> sec > 0 }) }
                .toList()
            else -> activeChannel.previewBundles
                .asSequence()
                .filter { it.episode.id != currentEpisodeId && it.episode.id !in hiddenEpisodeIds }
                .take(maxRows)
                .map { UpcomingRow(it, null, null, null) }
                .toList()
        }
    }

    // Undo puts back exactly the rows that were showing before the Dismiss, and holds them until the
    // lineup reload includes the restored episode again. Otherwise the reload that followed the
    // Dismiss (with its backfill row in that slot) shows for a moment before the restore lands.
    val preDismiss = remember(activeChannel.source.raw) { arrayOfNulls<Pair<String, List<UpcomingRow>>>(1) }
    var heldAfterUndo by remember(activeChannel.source.raw) { mutableStateOf<Pair<String, List<UpcomingRow>>?>(null) }
    LaunchedEffect(heldAfterUndo) {
        if (heldAfterUndo != null) {
            delay(3_000)
            heldAfterUndo = null
        }
    }
    val shownRows = heldAfterUndo
        ?.takeIf { (id, _) -> upcomingRows.none { it.bundle.episode.id == id } }
        ?.second
        ?: upcomingRows

    val seenRowIds = remember(activeChannel.source.raw) { HashSet<String>() }
    // Measured row heights, so the undo strip can open at exactly the dismissed row's height
    // (nothing below it moves in the first frame) and then settle to its own height.
    val rowHeightsPx = remember(activeChannel.source.raw) { HashMap<String, Int>() }
    val firstPass = remember(activeChannel.source.raw) { booleanArrayOf(true) }
    // Used for the Undo label and tags, so the contrast-checked tone.
    val accent = ScannerPalette.deriveForTheme(activeChannel.accentColor).accentText

    // Where the undo strip sits: the slot the dismissed row had (the top when it was the On Air lead).
    // The last undo and slot are kept while the strip folds away.
    val lastUndo = remember { arrayOfNulls<SkippedUndo>(1) }
    val lastSlot = remember { intArrayOf(0) }
    val lastFromRowPx = remember { intArrayOf(0) }
    if (undo != null && undo.episodeId != lastUndo[0]?.episodeId) {
        val ordered = when (activeChannel.source) {
            is ActivePlaybackSource.Station -> activeChannel.lineup?.primaryItems.orEmpty().map { it.bundle.episode.id }
            else -> activeChannel.previewBundles.map { it.episode.id }
        }.filter { it != currentEpisodeId && (it !in hiddenEpisodeIds || it == undo.episodeId) }
        lastSlot[0] = ordered.indexOf(undo.episodeId).coerceAtLeast(0)
        lastFromRowPx[0] = rowHeightsPx[undo.episodeId] ?: 0
    }
    if (undo != null) lastUndo[0] = undo
    val undoSlot = lastSlot[0]
    val fromRowPx = lastFromRowPx[0]
    val undoStrip: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = undo != null,
            enter = if (fromRowPx > 0) {
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec())
            } else {
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), expandFrom = Alignment.Top)
            },
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec())
        ) {
            lastUndo[0]?.let { u ->
                ScannerUndoStrip(
                    key = u.tokenId ?: u.episodeId,
                    message = when {
                        u.restoreToUpNext != null -> stringResource(R.string.lineup_undo_removed_from_up_next)
                        u.isPlaylist -> stringResource(R.string.scanner_undo_skipped)
                        u.newEpisodeAt != null -> skipTexts.skippedForNewEpisode(u.newEpisodeAt)
                        else -> stringResource(R.string.scanner_undo_skipped)
                    },
                    icon = when {
                        u.restoreToUpNext != null -> Icons.Rounded.PlaylistRemove
                        u.newEpisodeAt != null -> Icons.Rounded.Schedule
                        else -> Icons.Rounded.SkipNext
                    },
                    detail = u.title,
                    accent = accent,
                    fromRowHeightPx = fromRowPx,
                    onUndo = {
                        preDismiss[0]?.takeIf { it.first == u.episodeId }?.let { heldAfterUndo = it }
                        onUndo(u)
                    },
                    onTimeout = onCloseUndo,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onOpenFullLineup)
                .testTag("scanner_full_lineup_button")
                .padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.scanner_coming_up_next),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.scanner_full_lineup),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (shownRows.isEmpty()) {
            if (undoSlot >= 0) undoStrip()
            // The same empty states and copy as the full lineup.
            val lineup = activeChannel.lineup
            val keepsPlaying = lineup != null && lineup.effectiveFallback == StationFallback.KEEP_PLAYING &&
                (lineup.continuationItems.isNotEmpty() || lineup.hasInfiniteContinuation)
            when {
                activeChannel.source is ActivePlaybackSource.UpNext -> EmptyLineup(
                    title = stringResource(R.string.lineup_empty_up_next_title),
                    body = stringResource(R.string.lineup_empty_up_next_body),
                    compact = true
                )
                activeChannel.source is ActivePlaybackSource.Playlist -> EmptyLineup(
                    title = stringResource(R.string.lineup_empty_playlist_title),
                    body = stringResource(R.string.lineup_empty_playlist_body, activeChannel.title),
                    compact = true
                )
                keepsPlaying -> EmptyLineup(
                    title = stringResource(R.string.lineup_empty_keep_playing_title),
                    body = stringResource(R.string.lineup_empty_keep_playing_body, activeChannel.title),
                    compact = true
                )
                rollover != null -> EmptyLineup(
                    title = stringResource(R.string.lineup_empty_station_title),
                    body = stringResource(R.string.lineup_empty_rollover_body, rollover.second),
                    compact = true
                ) {
                    FilledTonalButton(
                        onClick = { onTuneRollover(rollover.first) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.scanner_action_tune_in))
                    }
                }
                else -> EmptyLineup(
                    title = stringResource(R.string.lineup_empty_station_title),
                    body = stringResource(R.string.lineup_empty_station_body, activeChannel.title),
                    compact = true
                )
            }
        } else {
            val skipReturn = skipReturnNow(activeChannel.stationDetails?.station?.dayStartHour ?: 0)
            val skipLabel = skipTexts.skipAction(skipReturn)
            val removeLabel = stringResource(R.string.lineup_action_remove_from_up_next)
            val rowClickLabel = stringResource(
                if (tapToPlay) R.string.lineup_action_play_episode else R.string.lineup_action_open_episode
            )
            // The same rows as the full lineup (shield, chips, ✕ and menu), grouped like a segmented list.
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                shownRows.forEachIndexed { i, row ->
                    if (i == undoSlot) undoStrip()
                    key(row.bundle.episode.id) {
                        val rowVisible = remember {
                            MutableTransitionState(firstPass[0] || row.bundle.episode.id in seenRowIds)
                                .apply { targetState = true }
                        }
                        AnimatedVisibility(
                            visibleState = rowVisible,
                            modifier = Modifier.onSizeChanged { rowHeightsPx[row.bundle.episode.id] = it.height },
                            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                                expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), expandFrom = Alignment.Top)
                        ) {
                            val ep = row.bundle.episode
                            LineupRow(
                                bundle = row.bundle,
                                showName = ep.podcastTitle,
                                index = i,
                                count = shownRows.size,
                                // The Scanner's background is darker than the sheet's: keep the rows visible as a group.
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                freshLabel = if (!row.freshBadge.isNullOrBlank()) freshChipLabel(ep.pubDateMs) else null,
                                waitLabel = row.expectedNewAt?.let(skipTexts::waitChip),
                                meta = lineupRowMeta(row.bundle, row.adjustedRemainingSec, null, withReleaseAge = row.freshBadge.isNullOrBlank()),
                                action = if (isStation) {
                                    val isWaitingForNew = row.expectedNewAt != null
                                    LineupRowAction(
                                        label = stringResource(
                                            if (isWaitingForNew) R.string.lineup_action_wait_for_new else R.string.lineup_action_skip_episode
                                        ),
                                        contentDescription = if (isWaitingForNew) {
                                            skipTexts.skipAction(skipReturn, ep.title)
                                        } else {
                                            stringResource(R.string.lineup_action_skip_episode_named, ep.title)
                                        },
                                        icon = if (isWaitingForNew) Icons.Rounded.Schedule else Icons.Rounded.SkipNext,
                                        onClick = {
                                            seenRowIds.remove(ep.id)
                                            heldAfterUndo = null
                                            preDismiss[0] = ep.id to shownRows
                                            onDismiss(row.bundle, row.expectedNewAt)
                                        }
                                    )
                                } else if (isUpNext) {
                                    LineupRowAction(
                                        label = removeLabel,
                                        contentDescription = stringResource(R.string.lineup_action_remove_from_up_next_named, ep.title),
                                        icon = Icons.Rounded.PlaylistRemove,
                                        onClick = {
                                            seenRowIds.remove(ep.id)
                                            heldAfterUndo = null
                                            preDismiss[0] = ep.id to shownRows
                                            onRemoveFromUpNext(row.bundle)
                                        }
                                    )
                                } else {
                                    null
                                },
                                onClick = { if (tapToPlay) onPlayEpisode(row.bundle) else onClickEpisode(ep) },
                                onClickLabel = rowClickLabel,
                                onOpenInfo = { onClickEpisode(ep) }
                            )
                        }
                    }
                }
            }
        }
        if (shownRows.isNotEmpty() && undoSlot >= shownRows.size) undoStrip()
        SideEffect {
            firstPass[0] = false
            shownRows.forEach { seenRowIds.add(it.bundle.episode.id) }
        }
    }
}
