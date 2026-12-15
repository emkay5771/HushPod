@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package app.hushpod.ui.scanner

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.stateDescription
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate as drawRotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.ScannerLayout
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
import app.hushpod.scanner.DialChannelDescriptor
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.scanner.PlaybackOrchestrator
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.pubDateMs
import app.hushpod.scanner.StationLineupResult
import app.hushpod.scanner.StationPortabilityManager
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.ui.component.PodiumSnackbarHost
import app.hushpod.ui.component.media.FloatingMediaPlayerSpacer
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.dialog.bottomsheet.ListEditBottomSheet
import app.hushpod.ui.dialog.bottomsheet.ListEditBottomSheetState
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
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
 * - Editorial On Air card + active policy pills + inline `Skip ep ⏭` station dismiss + "Coming up next" preview
 * - Shared `⋮` menu (`Show playlists on Scanner`, `Edit playlist settings…`, `Scanner settings…`, `Turn off Scanner` w/ Undo)
 */
internal object ScannerTabCache {
    @Volatile
    var lastChannels: List<DialChannelDescriptor> = emptyList()
}

/** "Skipped "{title}" until tomorrow · Undo" banner state. [retune] is set when the playing episode was skipped. */
private data class SkippedUndo(
    val episodeId: String,
    val stationId: String?,
    val title: String,
    val retune: Boolean
)

private const val CHANNEL_RELOAD_DEBOUNCE_MS = 120L

/** How long the "Skipped until tomorrow · Undo" strip stays in the list. */
private const val UNDO_VISIBLE_MS = 6_000L

/** The strip's resting height: a plain Coming-up row's (36dp art + 8dp padding top and bottom). */
private const val UNDO_STRIP_HEIGHT_DP = 52f
/** How long the dial must rest before the service is asked to tune (one tune per flick, not per detent). */
private const val TUNE_SETTLE_MS = 180L
/** Mockup `tuneSlideNext/Prev` (`.anim-tune-*`): 320ms cubic-bezier(.22,1.18,.36,1). */
private const val TUNE_SLIDE_MS = 320
private val TUNE_SLIDE_EASING = CubicBezierEasing(0.22f, 1.18f, 0.36f, 1f)
/** Mockup cap/band glide: 300–320ms cubic-bezier(0.22,1,0.36,1). */
private val DIAL_GLIDE_EASING = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun ScannerRoute(
    onOpenScannerSettings: () -> Unit,
    onTurnedOffNavigateHome: () -> Unit,
    onClickPodcast: (origin: String) -> Unit,
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit
) {
    val context = LocalContext.current
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val playerVm = viewModel<MediaPlayerViewModel>()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val scannerLayout by settingsRepository.scanner.scannerLayout.collectAsState(initial = ScannerLayout.THUMB_ARC)
    val showPlaylists by settingsRepository.scanner.showPlaylistsOnScanner.collectAsState(initial = true)
    val sfxEnabled by settingsRepository.scanner.sfxEnabled.collectAsState(initial = true)
    val hapticsEnabled by settingsRepository.scanner.hapticsEnabled.collectAsState(initial = true)
    val userMotionEnabled by settingsRepository.scanner.tuneMotionEnabled.collectAsState(initial = true)
    val loopAround by settingsRepository.scanner.loopAroundEnabled.collectAsState(initial = true)
    val motionEnabled = rememberScannerMotionEnabled(userMotionEnabled)

    LaunchedEffect(Unit) {
        PlaybackStatePrefs.loadActiveSource(context)
    }

    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val waitingEpisodeId by HushCastEngineBridge.waitingForFilteringEpisodeId.collectAsState()
    val stations by remember(db) { db.stations().observeActiveStations() }.collectAsState(initial = emptyList())
    val scannerLists by remember(db) { db.lists().observeScannerLists() }.collectAsState(initial = emptyList())
    val seenTimestamps by settingsRepository.scanner.channelSeenTimestamps.collectAsState(initial = emptyMap())

    var channels by remember { mutableStateOf(ScannerTabCache.lastChannels) }
    var tuneDirection by remember { mutableIntStateOf(1) }
    // Channel the finger is over while the dial is being dragged (UI only; nothing is tuned until release).
    var dragPreviewIndex by remember { mutableStateOf<Int?>(null) }
    val pendingTune = remember { arrayOfNulls<Job>(1) }

    var showNewStationWizard by remember { mutableStateOf(false) }
    var editingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var sharingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var importingPayload by remember { mutableStateOf<HushStationSharePayload?>(null) }
    var showPasteLinkDialog by remember { mutableStateOf(false) }
    var showReorderDialog by remember { mutableStateOf(false) }
    var showLineupSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showPresetBank by remember { mutableStateOf(false) }
    var skippedUndo by remember { mutableStateOf<SkippedUndo?>(null) }
    // The in-list undo strip folds away on its own; "Dismissed today" in Full lineup still restores.
    LaunchedEffect(skippedUndo) {
        if (skippedUndo != null) {
            delay(UNDO_VISIBLE_MS)
            skippedUndo = null
        }
    }
    val locallyDismissed = remember { mutableStateListOf<String>() }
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
                snackbarHostState.showSnackbar("Couldn't read that .hushstation.json file.")
            }
        }
    }

    // Every channel's lineup is built in one pass (getOrderedDialChannels already had to build them for the
    // badges), so switching channels never waits on the database. This reloads only when the data behind the
    // dial changes, never because the user tuned: tuning used to restart this effect 3-5 times per flip and the
    // card showed the previous channel's episodes until the last run finished.
    val queueKey = playerVm.queue.toList()
    val activeMissing = channels.isNotEmpty() && channels.none { it.source.raw == activeSourceRaw }
    LaunchedEffect(stations, scannerLists, showPlaylists, seenTimestamps, playerVm.metadataEpisodeId, queueKey, activeMissing) {
        // Coalesce the burst of emissions a tune causes (station row, seen timestamp, metadata, queue).
        if (channels.isNotEmpty() && !activeMissing) delay(CHANNEL_RELOAD_DEBOUNCE_MS)
        val resolved = PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepository)
        ScannerTabCache.lastChannels = resolved
        channels = resolved
    }

    LaunchedEffect(Unit) { ScannerFeedback.prewarm(context) }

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
        val autoPlay = playerVm.isPlaying || target.source !is ActivePlaybackSource.UpNext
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
                            text = "Scanner",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showNewStationWizard = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "New station")
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Scanner menu")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("New station…") },
                                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showNewStationWizard = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Import station link…") },
                                leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showPasteLinkDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Import .hushstation.json…") },
                                leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    openStationFileLauncher.launch(arrayOf("application/json", "*/*"))
                                }
                            )
                            if (stations.size > 1) {
                                DropdownMenuItem(
                                    text = { Text("Reorder stations…") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showReorderDialog = true
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Show playlists on Scanner") },
                                trailingIcon = {
                                    if (showPlaylists) {
                                        Icon(Icons.Rounded.Check, contentDescription = "Enabled")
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
                                    text = { Text("Edit playlist settings…") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        listEditState.show(activePlaylist)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Scanner settings…") },
                                leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenScannerSettings()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Turn off Scanner") },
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
        Column(
            modifier = Modifier
                .padding(inset)
                .fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Starter onboarding card when user has 0 stations yet
                if (stations.isEmpty()) {
                    item(key = "starter_banner") {
                        StarterStationsBanner(
                            onPickStarter = { templateId ->
                                scope.launch {
                                    val created = withContext(Dispatchers.IO) {
                                        val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
                                        val pods = db.podcasts().allSync().filter { it.origin in subOrigins }
                                        val epMap = db.podcastEpisodes().getUnplayedByOriginsLight(pods.map { it.origin }).groupBy { it.episode.origin }
                                        val tpl = StationSelectionEngine.STARTER_TEMPLATES.firstOrNull { it.id == templateId }
                                            ?: StationSelectionEngine.STARTER_TEMPLATES.first()
                                        val order = db.stations().nextSortOrder()
                                        val (st, shows) = tpl.build(pods, epMap, order)
                                        db.stations().saveStationWithShows(st, shows)
                                        st
                                    }
                                    ScannerFeedback.fireStationLock(context, sfxEnabled, 1, hapticsEnabled)
                                    playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = true)
                                }
                            },
                            onCustomStation = { showNewStationWizard = true }
                        )
                    }
                }

                // 2. Editorial On Air card. Every channel carries its own lineup, so the incoming card renders
                //    complete on its first frame and slides in with the mockup's tune motion (320ms, ±32dp,
                //    scale .96, opacity .25 -> 1, cubic-bezier(.22,1.18,.36,1)).
                if (activeChannel != null) {
                    item(key = "on_air_card") {
                        AnimatedContent(
                            targetState = activeChannel,
                            contentKey = { it.source.raw },
                            transitionSpec = {
                                if (motionEnabled) {
                                    val dir = if (tuneDirection >= 0) 1 else -1
                                    val shift = with(density) { 32.dp.roundToPx() }
                                    (slideInHorizontally(tween(TUNE_SLIDE_MS, easing = TUNE_SLIDE_EASING)) { shift * dir } +
                                        scaleIn(tween(TUNE_SLIDE_MS, easing = TUNE_SLIDE_EASING), initialScale = 0.96f) +
                                        fadeIn(tween(TUNE_SLIDE_MS, easing = TUNE_SLIDE_EASING), initialAlpha = 0.25f))
                                        .togetherWith(fadeOut(tween(90)))
                                        .using(SizeTransform(clip = false) { _, _ -> tween(300, easing = M3E_EMPHASIZED_DECELERATE) })
                                } else {
                                    EnterTransition.None.togetherWith(ExitTransition.None)
                                }
                            },
                            label = "scannerOnAirCard"
                        ) { animChannel ->
                            val animPalette = ScannerPalette.deriveForTheme(animChannel.accentColor)
                            OnAirEditorialCard(
                                activeChannel = animChannel,
                                activeSourceRaw = activeSourceRaw,
                                palette = animPalette,
                                playerVm = playerVm,
                                isCheckingAudio = !waitingEpisodeId.isNullOrBlank() && waitingEpisodeId == playerVm.metadataEpisodeId,
                                motionEnabled = motionEnabled,
                                onEditStation = { details -> editingStation = details },
                                onShareStation = { details -> sharingStation = details },
                                onOpenNowPlaying = { lead ->
                                    if (openNowPlaying != null) openNowPlaying()
                                    else lead?.let(onClickEpisode)
                                },
                                onSkipEpisode = { epId, stId, title ->
                                    skippedUndo = SkippedUndo(epId, stId, title, retune = true)
                                    playerVm.dismissCurrentStationEpisode()
                                },
                                onClickPodcast = onClickPodcast
                            )
                        }
                    }

                    // 3. Coming up next (2 rows on the dials, the full lookahead on Modern), with the
                    //    "Skipped … until tomorrow · Undo" banner on top like the mockup.
                    item(key = "coming_up_next") {
                        ComingUpNextPreviewCard(
                            activeChannel = activeChannel,
                            // Whatever the On Air card is showing, so the lead never repeats below it.
                            currentEpisodeId = onAirEpisodeIdFor(activeChannel, activeSourceRaw, playerVm),
                            maxRows = if (scannerLayout == ScannerLayout.MODERN) 5 else 2,
                            hiddenEpisodeIds = locallyDismissed,
                            undo = skippedUndo,
                            onUndo = { undo ->
                                skippedUndo = null
                                locallyDismissed.remove(undo.episodeId)
                                val stId = undo.stationId
                                if (!stId.isNullOrBlank()) {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            PlaybackOrchestrator.restoreDismissedEpisode(db, stId, undo.episodeId)
                                        }
                                        if (undo.retune) {
                                            playerVm.tuneSource(PlaybackStatePrefs.stationSource(stId), autoPlay = playerVm.isPlaying)
                                        }
                                    }
                                }
                            },
                            onCloseUndo = { skippedUndo = null },
                            onDismiss = { bundle ->
                                val stId = (activeChannel.source as? ActivePlaybackSource.Station)?.stationId
                                if (!stId.isNullOrBlank()) {
                                    locallyDismissed.add(bundle.episode.id)
                                    skippedUndo = SkippedUndo(bundle.episode.id, stId, bundle.episode.title, retune = false)
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            PlaybackOrchestrator.dismissEpisodeFromStation(db, stId, bundle.episode.id)
                                        }
                                    }
                                }
                            },
                            onOpenFullLineup = { showLineupSheet = true },
                            onClickEpisode = onClickEpisode
                        )
                    }
                }
            }

            // 4. Bottom-anchored Thumb-Reach Tactile Tuner Deck + Toggleable Preset Bank
            if (channels.isNotEmpty() && activeChannel != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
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
    }

    if (showNewStationWizard) {
        NewStationWizardSheet(
            db = db,
            settingsRepository = settingsRepository,
            onStationCreated = { created, autoPlay ->
                showNewStationWizard = false
                ScannerFeedback.fireStationLock(context, sfxEnabled, channels.size, hapticsEnabled)
                playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = autoPlay)
            },
            onDismiss = { showNewStationWizard = false }
        )
    }

    editingStation?.let { details ->
        StationEditorSheet(
            details = details,
            allStations = stations,
            db = db,
            settingsRepository = settingsRepository,
            onSaved = { updated ->
                editingStation = null
                if (activeSourceRaw == PlaybackStatePrefs.stationSource(updated.id)) {
                    playerVm.tuneSource(PlaybackStatePrefs.stationSource(updated.id), autoPlay = playerVm.isPlaying)
                }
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
                ScannerFeedback.fireStationLock(context, sfxEnabled, 1)
                playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = true)
            },
            onDismiss = { importingPayload = null }
        )
    }

    if (showPasteLinkDialog) {
        var rawLink by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPasteLinkDialog = false },
            title = { Text("Import station link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rawLink,
                        onValueChange = {
                            rawLink = it
                            errorText = null
                        },
                        label = { Text("https://hushpod.app/s#… or JSON") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    errorText?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val decoded = StationPortabilityManager.decodePayload(rawLink)
                        if (decoded != null) {
                            showPasteLinkDialog = false
                            importingPayload = decoded
                        } else {
                            errorText = "Couldn't read that station link or JSON."
                        }
                    }
                ) {
                    Text("Preview")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteLinkDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showReorderDialog) {
        val ordered = remember(stations) {
            mutableStateListOf<StationWithDetails>().apply { addAll(stations) }
        }
        AlertDialog(
            onDismissRequest = { showReorderDialog = false },
            title = { Text("Reorder stations") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(ordered, key = { _, it -> it.station.id }) { idx, item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}. ${item.station.name}",
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val moved = ordered.removeAt(idx)
                                        ordered.add(idx - 1, moved)
                                    }
                                ) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up") }
                                IconButton(
                                    enabled = idx < ordered.lastIndex,
                                    onClick = {
                                        val moved = ordered.removeAt(idx)
                                        ordered.add(idx + 1, moved)
                                    }
                                ) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReorderDialog = false
                        scope.launch(Dispatchers.IO) {
                            db.stations().reorderStations(ordered.map { it.station.id })
                        }
                    }
                ) { Text("Save order") }
            },
            dismissButton = {
                TextButton(onClick = { showReorderDialog = false }) { Text("Cancel") }
            }
        )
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
                text = "Turn your shows into personal radio stations",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Tap a starter preset to tune in immediately—each station remembers its own spot and Clean Audio rules.",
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
                            .border(1.dp, pal.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .clickable { onPickStarter(tpl.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = ScannerIcons.resolve(tpl.iconId),
                                contentDescription = null,
                                tint = pal.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = tpl.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = pal.accent
                            )
                        }
                    }
                }
            }
            TextButton(onClick = onCustomStation) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Build a custom station")
            }
        }
    }
}

@Composable
private fun PresetBankRow(
    channels: List<DialChannelDescriptor>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    onAddStation: () -> Unit,
    onReorderStations: (List<String>) -> Unit
) {
    val lazyRowState = rememberLazyListState()
    val localChannels = remember { mutableStateListOf<DialChannelDescriptor>() }
    LaunchedEffect(channels) {
        localChannels.clear()
        localChannels.addAll(channels)
    }

    val reorderState = rememberReorderableLazyListState(lazyRowState) { from, to ->
        val fromItem = localChannels.getOrNull(from.index) ?: return@rememberReorderableLazyListState
        val toItem = localChannels.getOrNull(to.index) ?: return@rememberReorderableLazyListState
        if (fromItem.source is ActivePlaybackSource.Station && toItem.source is ActivePlaybackSource.Station) {
            localChannels.add(to.index, localChannels.removeAt(from.index))
        }
    }

    LazyRow(
        state = lazyRowState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        itemsIndexed(localChannels, key = { _, ch -> ch.source.raw }) { idx, ch ->
            ReorderableItem(
                state = reorderState,
                key = ch.source.raw,
                enabled = ch.source is ActivePlaybackSource.Station
            ) { isDragging ->
                val selected = ch.source.raw == channels.getOrNull(activeIndex)?.source?.raw
                val pal = ScannerPalette.deriveForTheme(ch.accentColor)
                val corner = if (selected) 12.dp else 16.dp
                val slotTag = if (idx == 0) "Q" else String.format(java.util.Locale.US, "%02d", idx)
                val dragMod = if (ch.source is ActivePlaybackSource.Station) {
                    Modifier.longPressDraggableHandle(
                        onDragStopped = {
                            val stationIds = localChannels.mapNotNull {
                                (it.source as? ActivePlaybackSource.Station)?.stationId
                            }
                            if (stationIds.size > 1) onReorderStations(stationIds)
                        }
                    )
                } else Modifier

                Surface(
                    shape = RoundedCornerShape(corner),
                    color = if (selected) pal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = if (isDragging) 8.dp else if (selected) 1.dp else 3.dp,
                    modifier = dragMod
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) pal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(corner)
                        )
                        .clickable {
                            val actualIdx = channels.indexOfFirst { it.source.raw == ch.source.raw }
                            if (actualIdx >= 0) onSelect(actualIdx)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = slotTag,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) pal.accent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = ScannerIcons.resolve(ch.iconId),
                            contentDescription = null,
                            tint = if (selected) pal.accent else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = ch.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) pal.accent else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        if (ch.hasUnseen && !selected) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(pal.accent)
                            )
                        }
                    }
                }
            }
        }
        item(key = "preset_new_station") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onAddStation)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("New", style = MaterialTheme.typography.labelLarge)
                }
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
    val vfdAccent = palette.accent
    val stationCount = (channels.size - 1).coerceAtLeast(0)
    val chReadout = when (activeChannel.source) {
        is ActivePlaybackSource.UpNext -> "CH 0/$stationCount"
        is ActivePlaybackSource.Playlist -> "PLAYLIST"
        is ActivePlaybackSource.Station -> "CH $activeIndex/$stationCount"
    }
    val latestActiveIndex by rememberUpdatedState(activeIndex)
    val latestSfxEnabled by rememberUpdatedState(sfxEnabled)
    val latestOnStep by rememberUpdatedState(onStep)
    val latestOnSelectIndex by rememberUpdatedState(onSelectIndex)

    val dialAccessibleModifier = Modifier.semantics {
        contentDescription = "Station tuner, ${activeChannel.title}"
        stateDescription = "Channel $activeIndex of $stationCount, ${activeChannel.title}"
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
        AnimatedContent(
            targetState = layout,
            transitionSpec = {
                if (motionEnabled) {
                    (fadeIn(tween(220)) + expandVertically(tween(220))).togetherWith(fadeOut(tween(160)) + shrinkVertically(tween(160)))
                } else {
                    fadeIn(tween(1)).togetherWith(fadeOut(tween(1)))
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

                        // Swap between 142dp Flywheel Dial Stage and Inline Neo-Retro Backlit Preset Bank
                        AnimatedContent(
                            targetState = showPresetBank,
                            transitionSpec = {
                                if (motionEnabled) {
                                    fadeIn(tween(200)).togetherWith(fadeOut(tween(150)))
                                } else {
                                    fadeIn(tween(1)).togetherWith(fadeOut(tween(1)))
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
                                    toggleLabel = "DIAL",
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
                                    onDetentTick = { ScannerFeedback.fireDetentTick(context, latestSfxEnabled) },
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
                                if (motionEnabled) fadeIn(tween(180)).togetherWith(fadeOut(tween(140)))
                                else fadeIn(tween(1)).togetherWith(fadeOut(tween(1)))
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
                                    toggleLabel = "JOG",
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
                                    onDetentTick = { ScannerFeedback.fireDetentTick(context, latestSfxEnabled) },
                                    onPreviewIndex = onPreviewIndex,
                                    onStep = { delta -> latestOnStep(delta) },
                                    onSelectIndex = { idx, dir -> latestOnSelectIndex(idx, dir) }
                                )
                            }
                        }

                        // Compact Bottom VFD Footer (CH 1/N | ◂ [NAME ▾] ▸ | JOG)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.verticalGradient(listOf(hw.vfdTop, hw.vfdBottom)))
                                .border(1.dp, hw.vfdBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = chReadout,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = vfdAccent,
                                maxLines = 1,
                                modifier = Modifier.width(56.dp)
                            )
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(hw.vfdPillBg)
                                        .border(1.dp, hw.vfdPillBorder, CircleShape)
                                        .clickable(enabled = channels.size > 1) { onStep(-1) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("◂", color = hw.vfdText, fontSize = 11.sp)
                                }
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CircleShape)
                                        .background(hw.vfdPillBg)
                                        .border(1.dp, hw.vfdPillBorder, CircleShape)
                                        .clickable { onTogglePresetBank() }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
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
                                        text = activeChannel.title.uppercase(java.util.Locale.US),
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
                                        fontSize = 10.sp
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(hw.vfdPillBg)
                                        .border(1.dp, hw.vfdPillBorder, CircleShape)
                                        .clickable(enabled = channels.size > 1) { onStep(1) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("▸", color = hw.vfdText, fontSize = 11.sp)
                                }
                            }
                            Text(
                                text = "JOG",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                letterSpacing = 1.2.sp,
                                color = hw.vfdText.copy(alpha = 0.55f),
                                modifier = Modifier.width(34.dp)
                            )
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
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
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = chReadout,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = vfdAccent,
            maxLines = 1,
            modifier = Modifier.width(56.dp)
        )

        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(hw.vfdPillBg)
                    .border(1.dp, hw.vfdPillBorder, CircleShape)
                    .clickable(enabled = canStep) { onStep(-1) },
                contentAlignment = Alignment.Center
            ) {
                Text("◂", color = hw.vfdText, fontSize = 11.sp)
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(hw.vfdPillBg)
                    .border(1.dp, hw.vfdPillBorder, CircleShape)
                    .clickable { onTogglePresetBank() }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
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
                    AnimatedContent(
                        targetState = activeChannel.title.uppercase(java.util.Locale.US),
                        transitionSpec = {
                            (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(150)))
                                .togetherWith(slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(120)))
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
                        text = activeChannel.title.uppercase(java.util.Locale.US),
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
                    fontSize = 10.sp
                )
            }

            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(hw.vfdPillBg)
                    .border(1.dp, hw.vfdPillBorder, CircleShape)
                    .clickable(enabled = canStep) { onStep(1) },
                contentAlignment = Alignment.Center
            ) {
                Text("▸", color = hw.vfdText, fontSize = 11.sp)
            }
        }

        VfdEqBars(accent = vfdAccent, playing = isPlaying, animate = isPlaying && motionEnabled)
    }
}

/**
 * VFD equaliser (mockup `eqBounce`): four 2.5 x 14dp bars, scaleY .32 -> 1 -> .32 over 0.95s ease-in-out,
 * delays 0/140/280/90ms, accent with a soft glow; paused bars rest at scaleY .28. The animation only exists
 * while playing with motion on, and it is read in the draw phase, so it never recomposes the header.
 */
@Composable
private fun VfdEqBars(accent: Color, playing: Boolean, animate: Boolean) {
    val phase: State<Float>? = if (animate) {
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
        launch { pos.stop() }
        val startPos = pos.value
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
            launch { pos.snapTo(p) }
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
        setDragging(false)
        val velocityPx = if (completed) tracker.calculateVelocity().x else 0f
        // ~110ms of projected travel, at most two extra channels: a flick carries on a little, a slow drag stops where it is.
        val projected = (pos.value - (velocityPx * 0.11f) / detentPx).coerceIn(pos.value - 2f, pos.value + 2f)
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .systemGestureExclusion()
            .height(174.dp)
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
        val cy = with(density) { 171.dp.toPx() }
        val dotRadius = with(density) { 127.dp.toPx() }
        val iconRadius = with(density) { 151.dp.toPx() }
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
        Canvas(modifier = Modifier.fillMaxSize()) {
            val p = pos.value
            fun pt(deg: Float, r: Float): Offset {
                val rad = (deg - 90.0) * (PI / 180.0)
                return Offset(cx + (r * cos(rad)).toFloat(), cy + (r * sin(rad)).toFloat())
            }
            fun edge(deg: Float) = ((78f - kotlin.math.abs(deg)) / 10f).coerceIn(0f, 1f)
            val base = kotlin.math.floor(p).toInt()
            val dotSlots = if (total > 0) {
                val offsets = listOf(0, 1, -1, 2, -2, 3, -3, 4, -4)
                val seen = HashSet<Int>()
                offsets.mapNotNull { o ->
                    val slot = base + o
                    if (!loop && (slot < 0 || slot > total - 1)) return@mapNotNull null
                    val idx = Math.floorMod(slot, total)
                    if (seen.add(idx)) slot else null
                }.sorted()
            } else emptyList()
            val stopDegs = dotSlots.map { (it - p) * stepDeg }

            // Draw full continuous 6° small-dot arc across -78°..+78°, skipping positions occupied by a station stop.
            val phaseDeg = ((-p * stepDeg) % subStepDeg + subStepDeg) % subStepDeg
            var d = -78f + phaseDeg
            while (d <= 78f) {
                val e = edge(d)
                if (e > 0f && stopDegs.none { kotlin.math.abs(it - d) < 2.5f }) {
                    drawCircle(hw.dotInactive.copy(alpha = hw.dotInactive.alpha * e), 1.4.dp.toPx(), pt(d, dotRadius))
                }
                d += subStepDeg
            }

            // Draw station stop dots.
            for (slot in dotSlots) {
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

            // Needle: scaled proportionally at y = 51dp.
            val needleTop = 51.dp.toPx()
            val needleBottom = needleTop + 12.dp.toPx()
            drawLine(palette.accent.copy(alpha = 0.30f), Offset(cx, needleTop), Offset(cx, needleBottom), 7.dp.toPx(), StrokeCap.Round)
            drawLine(palette.accent, Offset(cx, needleTop), Offset(cx, needleBottom), 2.4.dp.toPx(), StrokeCap.Round)
        }

        // 2. Station icons on the outer band (radius 151dp, 28dp buttons). Positions are read in the
        //    layout phase, so turning the dial only re-runs placement, not composition.
        if (total > 0) {
            val offsets = listOf(0, 1, -1, 2, -2, 3, -3)
            val used = HashSet<Int>()
            val slots = offsets.mapNotNull { o ->
                val slot = center + o
                if (!loop && (slot < 0 || slot > total - 1)) return@mapNotNull null
                val idx = Math.floorMod(slot, total)
                if (used.add(idx)) slot else null
            }
            val btnHalfPx = with(density) { 14.dp.toPx() }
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
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (isCur) hw.iconActiveBg else Color.Transparent)
                            .clickable { latestSelect(stIdx, if (slot >= center) 1 else -1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ScannerIcons.resolve(ch.iconId),
                            contentDescription = ch.title,
                            tint = if (isCur) palette.accent else hw.iconInactive,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // 3. Half-recessed flywheel: 224dp bezel (top at y = 66dp), 180dp knurled cap, scaled proportionally (1.22x).
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 66.dp)
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .requiredSize(224.dp)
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
                    .requiredSize(180.dp)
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
                        .size(64.dp)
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
                        text = "TUNE",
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
    toggleLabel: String,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    onAddStation: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(hw.presetBg)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PRESET BANK · DIRECT TUNE",
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                letterSpacing = 1.sp,
                color = if (isDark) Color.White.copy(alpha = 0.65f) else Color(0xFF475060)
            )
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .border(1.dp, hw.presetCardBorder, RoundedCornerShape(6.dp))
                    .clickable(onClick = onClose)
            ) {
                Text(
                    text = toggleLabel,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
        ) {
            gridItemsIndexed(channels, key = { _, ch -> "pb_${ch.source.raw}" }) { idx, ch ->
                val isAct = idx == activeIndex
                val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                val chTag = when (ch.source) {
                    is ActivePlaybackSource.UpNext -> "CH 0/$stationCount"
                    is ActivePlaybackSource.Playlist -> "PLAYLIST"
                    is ActivePlaybackSource.Station -> "CH $idx/$stationCount"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isAct) chPal.accent.copy(alpha = 0.14f) else hw.presetCardBg)
                        .border(
                            width = if (isAct) 1.2.dp else 1.dp,
                            color = if (isAct) chPal.accent else hw.presetCardBorder,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelect(idx) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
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
                            text = ch.title.uppercase(java.util.Locale.US),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isAct) chPal.accent else if (isDark) Color(0xFFE6E8EE) else Color(0xFF1A1F29),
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
                        text = "NEW STATION",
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
    fun pulse(peak: Float, ms: Int) {
        if (!motionEnabled) return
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
        // 1. Station ruler: 58dp per stop, icon above a major tick, four minor ticks between stops.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isDark) Color.White.copy(alpha = 0.03f) else Color.Black.copy(alpha = 0.05f))
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val centerX = widthPx / 2f
            val spacingPx = with(density) { 58.dp.toPx() }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = pos.value
                val tickBottom = size.height - 3.dp.toPx()
                val base = kotlin.math.floor(p).toInt()
                val span = (size.width / spacingPx).toInt() / 2 + 2
                for (slot in (base - span)..(base + span)) {
                    if (!loop && (slot < 0 || slot > total - 1)) continue
                    val x = centerX + (slot - p) * spacingPx
                    val activeness = (1f - kotlin.math.abs(slot - p) * 2f).coerceIn(0f, 1f)
                    drawLine(
                        color = androidx.compose.ui.graphics.lerp(hw.dotStopInactive, palette.accent, activeness),
                        start = Offset(x, tickBottom - (8f + 4f * activeness).dp.toPx()),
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

            val iconBtnHalfPx = with(density) { 11.dp.toPx() }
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
                                    2.dp.roundToPx()
                                )
                            }
                            .graphicsLayer {
                                alpha = (1f - kotlin.math.abs(slot - pos.value) * 0.25f).coerceIn(0.35f, 1f)
                            }
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable { latestSelect(idx, if (slot >= center) 1 else -1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ScannerIcons.resolve(ch.iconId),
                            contentDescription = ch.title,
                            tint = if (isCur) palette.accent else hw.iconInactive,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        // 2. Knurled roller (36dp): the 8dp knurl pattern scrolls with the finger, 28dp per channel.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .systemGestureExclusion()
                .height(36.dp)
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
                drawRoundRect(palette.accent.copy(alpha = 0.30f), Offset(cx - 4.dp.toPx(), 4.dp.toPx()), Size(8.dp.toPx(), 28.dp.toPx()), CornerRadius(4.dp.toPx()))
                drawRoundRect(palette.accent, Offset(cx - 2.dp.toPx(), 6.dp.toPx()), Size(4.dp.toPx(), 24.dp.toPx()), CornerRadius(2.dp.toPx()))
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
                .animateContentSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Handle: tap toggles; drag up opens the grid and drag down closes it (F5, the brief's
            // "swipe up to see all channels"; the mockup only wires the tap). It flips once the
            // finger passes 24dp, or on release after a fling.
            val dockDensity = androidx.compose.ui.platform.LocalDensity.current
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
                    .padding(vertical = 4.dp),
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
                // Keep the active pill in view when the channel changes from elsewhere (pill swipe, car,
                // notification), the way the mockup's dock scrolls to the lit pill.
                val dockState = androidx.compose.foundation.lazy.rememberLazyListState(
                    initialFirstVisibleItemIndex = (activeIndex - 1).coerceAtLeast(0)
                )
                LaunchedEffect(activeIndex) {
                    val visible = dockState.layoutInfo.visibleItemsInfo
                    val item = visible.firstOrNull { it.index == activeIndex }
                    val fullyVisible = item != null && item.offset >= 0 &&
                        item.offset + item.size <= dockState.layoutInfo.viewportEndOffset
                    if (!fullyVisible) dockState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
                }
                LazyRow(state = dockState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(channels, key = { _, ch -> "mod_${ch.source.raw}" }) { idx, ch ->
                        val isCur = idx == activeIndex
                        val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCur) chPal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .border(
                                    width = if (isCur) 1.5.dp else 1.dp,
                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSelectIndex(idx) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = ScannerIcons.resolve(ch.iconId),
                                    contentDescription = null,
                                    tint = if (isCur) chPal.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = ch.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    item(key = "mod_add") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                                .clickable(onClick = onAddStation)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Text("New", style = MaterialTheme.typography.labelMedium)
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
                        .height(170.dp)
                ) {
                    gridItemsIndexed(channels, key = { _, ch -> "mod_grid_${ch.source.raw}" }) { idx, ch ->
                        val isCur = idx == activeIndex
                        val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCur) chPal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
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
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = ScannerIcons.resolve(ch.iconId),
                                    contentDescription = null,
                                    tint = if (isCur) chPal.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = ch.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.onSurface,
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

/** Text on the tinted station card (mockup: on-surface #E6E8EE in dark, on-surface in light). */
@Composable
private fun onCardTextColor(isDark: Boolean): Color =
    if (isDark) Color(0xFFE6E8EE) else MaterialTheme.colorScheme.onSurface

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
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    contentDescription: String? = null,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val keyEasing = remember { CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f) }
    val scale = animateFloatAsState(if (pressed) 0.97f else 1f, tween(160, easing = keyEasing), label = "presetKeyScale")
    val radius = androidx.compose.animation.core.animateDpAsState(
        if (pressed) 12.dp else restingRadius, tween(180, easing = keyEasing), label = "presetKeyRadius"
    )
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                shape = RoundedCornerShape(radius.value)
                clip = true
                shadowElevation = if (pressed) 1.dp.toPx() else 3.dp.toPx()
            }
            .background(containerColor)
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(color = contentColor), onClick = onClick)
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

/** On-air LED. Mockup `animate-pulse`: opacity 1 -> .5 -> 1 over 2s, cubic-bezier(.4,0,.6,1), only while playing. */
@Composable
private fun OnAirLed(color: Color, pulsing: Boolean, dimmed: Boolean) {
    val alpha: State<Float> = if (pulsing) {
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

private fun formatMinutesLeft(sec: Int): String {
    val min = ((sec + 59) / 60).coerceAtLeast(1)
    return if (min < 60) "$min min left" else "${min / 60}h ${min % 60}m left"
}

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
        val adColor = Color(0xFFD99BA8)
        adSegments.forEach { (startMs, endMs) ->
            val x0 = (startMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
            val x1 = (endMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
            drawRect(color = adColor, topLeft = Offset(x0, 0f), size = Size((x1 - x0).coerceAtLeast(2.dp.toPx()), size.height))
        }
        val muteColor = Color(0xFFF09B6B)
        muteStarts.forEach { startMs ->
            val x = (startMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
            drawRect(color = muteColor, topLeft = Offset(x, 0f), size = Size(2.dp.toPx(), size.height))
        }
    }
    Spacer(Modifier.height(4.dp))
    val posMs = (livePos?.value ?: staticPosMs).coerceIn(0L, durMs)
    val remainingAdMs = adSegments.sumOf { (s, e) -> (e - s.coerceAtLeast(posMs)).coerceAtLeast(0L) }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = formatClockMs(posMs), style = TabularNums, fontSize = 10.sp, color = textColor)
        val remStr = buildString {
            append("-${formatClockMs((durMs - posMs).coerceAtLeast(0L))}")
            if (remainingAdMs >= 1000L) append(" (-${formatClockMs(remainingAdMs)})")
        }
        Text(text = remStr, style = TabularNums, fontSize = 10.sp, color = textColor)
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
    isCheckingAudio: Boolean,
    motionEnabled: Boolean,
    onEditStation: (StationWithDetails) -> Unit,
    onShareStation: (StationWithDetails) -> Unit,
    onOpenNowPlaying: (PodcastEpisodeModel?) -> Unit,
    onSkipEpisode: (episodeId: String, stationId: String?, title: String) -> Unit,
    onClickPodcast: (String) -> Unit = {}
) {
    val resolvedPolicy by HushCastEngineBridge.resolvedAudioPolicyFlow.collectAsState()
    val leadBundle = leadBundleOf(activeChannel)
    val loadedEpisodeId = playerVm.metadataEpisodeId
    val isThisChannelLoadedInPlayer = isChannelLoadedInPlayer(activeChannel, activeSourceRaw, playerVm)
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
            ?: "Nothing queued right now"
    } else {
        leadBundle?.episode?.title ?: "All caught up on this channel"
    }
    val displayShow = if (isThisChannelLoadedInPlayer) {
        playerVm.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: leadBundle?.episode?.podcastTitle
            ?: activeChannel.subtitle
    } else {
        leadBundle?.episode?.podcastTitle ?: activeChannel.subtitle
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
    val statusPrefix = if (isActivelyPlaying) "On air" else "Paused"
    val statusText = when {
        isCheckingAudio -> "$statusPrefix · Checking audio…"
        activeChannel.source is ActivePlaybackSource.UpNext -> {
            val n = activeChannel.badgeCountText.toIntOrNull() ?: 0
            "Manual queue · $n ${if (n == 1) "episode" else "episodes"}"
        }
        activeChannel.source is ActivePlaybackSource.Playlist -> "$statusPrefix · ${activeChannel.badgeCountText} items"
        resolvedPolicy?.isAnyProtectionActive == false -> "$statusPrefix · Original audio"
        resolvedPolicy?.wordMutingEnabled == true -> "$statusPrefix · Clean & ready"
        resolvedPolicy?.adPolicy == AdPolicyMode.AUTO_SKIP -> "$statusPrefix · Ads skipped"
        else -> "$statusPrefix · Ready"
    }

    val sharedScope = LocalSharedTransitionScope.current
    val nowPlayingVisible = LocalNowPlayingVisible.current
    val boundsTransform = remember(motionEnabled) { scannerSharedBoundsTransform(motionEnabled) }

    val isDark = ScannerPalette.isAppDarkTheme()
    val onCard = onCardTextColor(isDark)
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
        Column(modifier = Modifier.padding(14.dp)) {
            // Header: LED + status · share / edit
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
                    modifier = pillMod.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OnAirLed(
                        color = palette.accent,
                        pulsing = isActivelyPlaying && motionEnabled,
                        dimmed = !isActivelyPlaying
                    )
                    Text(
                        text = statusText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                activeChannel.stationDetails?.let { st ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val chipBg = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(chipBg)
                                .clickable { onShareStation(st) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share station", modifier = Modifier.size(14.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(chipBg)
                                .clickable { onEditStation(st) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit station", modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Art row (opens Now Playing)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = isThisChannelLoadedInPlayer || leadBundle != null) {
                        onOpenNowPlaying(leadBundle?.episode)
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

                ShimmerAsyncImage(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .then(artSharedMod),
                    model = displayArt,
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Crop,
                    targetSizePx = 168
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayTitle,
                        fontSize = 15.5.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = onCard.copy(alpha = 0.95f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleSharedMod
                    )
                    val podOrigin = if (isThisChannelLoadedInPlayer) playerVm.metadataOrigin else leadBundle?.episode?.origin
                    val remainingSec = if (isThisChannelLoadedInPlayer && playerVm.currentDuration > 0L) {
                        loadedRemainingSec
                    } else {
                        // Same basis as the loaded case: what is left after the saved position.
                        ((leadBundle?.episode?.duration ?: 0) - (leadBundle?.playState?.state ?: 0)).coerceAtLeast(0)
                    }
                    val released = displayBundle?.episode?.pubDateMs?.let { app.hushpod.scanner.ShowTypeClassifier.formatRelativeReleaseAge(it) }.orEmpty()
                    val enrichedSub = buildString {
                        append(displayShow)
                        if (released.isNotBlank()) append(" · $released")
                        if (remainingSec > 0) append(" · ${formatMinutesLeft(remainingSec)}")
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = enrichedSub,
                        fontSize = 11.5.sp,
                        color = onCard.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = !podOrigin.isNullOrBlank()) {
                            podOrigin?.let(onClickPodcast)
                        }
                    )
                }
            }

            // Policy chips (mockup: 10.5sp, px 8 / py 2, rgba(0,0,0,.24), on-card text)
            activeChannel.stationDetails?.station?.let { st ->
                val pills = buildList {
                    val preset = when {
                        st.filterLevel == ProfanityLevel.STRICT.name && st.filterExplicit == true && st.filterReligious == true -> "Family-friendly"
                        st.filterLevel == ProfanityLevel.STANDARD.name -> "Balanced"
                        st.filterLevel == ProfanityLevel.OFF.name && st.adPolicy == AdPolicyMode.AUTO_SKIP.name -> "Ads only"
                        st.filterLevel == ProfanityLevel.OFF.name && st.adPolicy == AdPolicyMode.OFF.name -> "Original audio"
                        st.filterLevel != null -> st.filterLevel.lowercase().replaceFirstChar { it.uppercase() }
                        else -> null
                    }
                    if (preset != null) add(preset)
                    if (st.speed != null && st.speed > 0f && kotlin.math.abs(st.speed - 1.0f) > 0.01f) {
                        add("${st.speed}×")
                    }
                    if (st.holdUntilClean) add("Wait until checked")
                    if (st.downloadedOnly) add("Offline only")
                }
                if (pills.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        pills.forEach { pill ->
                            Text(
                                text = pill,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                                color = onCard,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = if (isDark) 0.24f else 0.08f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Scrub bar: 6dp track rgba(255,255,255,.12), accent fill, ad-pink blocks, mute-orange ticks, tnum times.
            // A channel that is not loaded yet shows the lead episode's saved progress, so the card keeps its
            // height while you turn the dial instead of growing a bar when the tune lands.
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
                Spacer(Modifier.height(10.dp))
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

            // Play / Playing preset key + "Skip ep"
            Spacer(Modifier.height(10.dp))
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
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isActivelyPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isActivelyPlaying) "Playing" else "Play",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                val canSkipChannel = activeChannel.source is ActivePlaybackSource.Station ||
                    activeChannel.source is ActivePlaybackSource.Playlist
                val skipEpId = (if (isThisChannelLoadedInPlayer) loadedEpisodeId else leadBundle?.episode?.id).orEmpty()
                if (canSkipChannel && (isThisChannelLoadedInPlayer || leadBundle != null)) {
                    PresetKey(
                        onClick = {
                            onSkipEpisode(
                                skipEpId,
                                (activeChannel.source as? ActivePlaybackSource.Station)?.stationId,
                                displayTitle
                            )
                        },
                        containerColor = Color.Black.copy(alpha = if (isDark) 0.28f else 0.08f),
                        contentColor = onCard,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        contentDescription = "Skip episode in this channel"
                    ) {
                        Text("Skip ep", fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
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
    val waitHint: String?
)

@Composable
private fun ComingUpNextPreviewCard(
    activeChannel: DialChannelDescriptor,
    currentEpisodeId: String?,
    maxRows: Int,
    hiddenEpisodeIds: List<String>,
    undo: SkippedUndo?,
    onUndo: (SkippedUndo) -> Unit,
    onCloseUndo: () -> Unit,
    onDismiss: (PodcastEpisodeBundle) -> Unit,
    onOpenFullLineup: () -> Unit,
    onClickEpisode: (PodcastEpisodeModel) -> Unit
) {
    val isStation = activeChannel.source is ActivePlaybackSource.Station
    val upcomingRows: List<UpcomingRow> = remember(activeChannel, currentEpisodeId, hiddenEpisodeIds.toList(), maxRows) {
        when (activeChannel.source) {
            is ActivePlaybackSource.Station -> activeChannel.lineup?.primaryItems.orEmpty()
                .asSequence()
                .filter { it.bundle.episode.id != currentEpisodeId && it.bundle.episode.id !in hiddenEpisodeIds }
                .take(maxRows)
                .map { UpcomingRow(it.bundle, it.freshBadge, it.waitHint) }
                .toList()
            else -> activeChannel.previewBundles
                .asSequence()
                .filter { it.episode.id != currentEpisodeId }
                .take(maxRows)
                .map { UpcomingRow(it, null, null) }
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
    val accent = ScannerPalette.deriveForTheme(activeChannel.accentColor).accent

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
            // Replacing a row: it takes over the row's slot at once and crossfades in. Inserted at the
            // top (skipped from the On Air card): it unfolds.
            enter = if (fromRowPx > 0) {
                fadeIn(tween(180))
            } else {
                fadeIn(tween(160, delayMillis = 40)) +
                    expandVertically(tween(240, easing = M3E_EMPHASIZED_DECELERATE), expandFrom = Alignment.Top)
            },
            exit = fadeOut(tween(120)) + shrinkVertically(tween(220, easing = M3E_EMPHASIZED_DECELERATE))
        ) {
            lastUndo[0]?.let { u ->
                SkippedUndoStrip(
                    undo = u,
                    accent = accent,
                    fromRowHeightPx = fromRowPx,
                    onUndo = {
                        preDismiss[0]?.takeIf { it.first == u.episodeId }?.let { heldAfterUndo = it }
                        onUndo(u)
                    }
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
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenFullLineup)
                .padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Coming up next",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Full lineup ⌃",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                // Mockup: the fixed HushPod peach (--hp-peach), not the dynamic theme primary.
                color = if (ScannerPalette.isAppDarkTheme()) Color(0xFFF7B98B) else Color(0xFF8F4C1C)
            )
        }

        if (shownRows.isEmpty()) {
            if (undoSlot >= 0) undoStrip()
            Text(
                text = "All caught up for today",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        } else {
            shownRows.forEachIndexed { i, row ->
                if (i == undoSlot) undoStrip()
                key(row.bundle.episode.id) {
                    // Rows that arrive after the first frame (the backfill after a Dismiss, or the
                    // row an Undo brings back) unfold into place instead of popping in.
                    val rowVisible = remember {
                        MutableTransitionState(firstPass[0] || row.bundle.episode.id in seenRowIds)
                            .apply { targetState = true }
                    }
                    AnimatedVisibility(
                        visibleState = rowVisible,
                        modifier = Modifier.onSizeChanged { rowHeightsPx[row.bundle.episode.id] = it.height },
                        enter = fadeIn(tween(180, delayMillis = 60)) +
                            expandVertically(tween(260, easing = M3E_EMPHASIZED_DECELERATE), expandFrom = Alignment.Top)
                    ) {
                        ComingUpRow(
                            row = row,
                            canDismiss = isStation,
                            onDismiss = {
                                seenRowIds.remove(row.bundle.episode.id)
                                heldAfterUndo = null
                                preDismiss[0] = row.bundle.episode.id to shownRows
                                onDismiss(row.bundle)
                            },
                            onClick = { onClickEpisode(row.bundle.episode) }
                        )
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

/**
 * "Skipped until tomorrow · Undo", folded into the slot the dismissed row left (it replaces the
 * mockup's light floating banner, which read as a system toast on top of the list). It is a dashed
 * outline of a row, tinted with the station's accent, and a hairline along the bottom counts down
 * to when it folds away.
 */
@Composable
private fun SkippedUndoStrip(
    undo: SkippedUndo,
    accent: Color,
    fromRowHeightPx: Int,
    onUndo: () -> Unit
) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    val stripHeight = remember(undo.episodeId) {
        Animatable(if (fromRowHeightPx > 0) with(density) { fromRowHeightPx.toDp().value } else UNDO_STRIP_HEIGHT_DP)
    }
    LaunchedEffect(undo.episodeId) {
        stripHeight.animateTo(UNDO_STRIP_HEIGHT_DP, tween(260, easing = M3E_EMPHASIZED_DECELERATE))
    }
    val countdown = remember(undo.episodeId) { Animatable(1f) }
    LaunchedEffect(undo.episodeId) {
        countdown.animateTo(0f, tween(UNDO_VISIBLE_MS.toInt(), easing = LinearEasing))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(stripHeight.value.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f))
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(12.dp.toPx() - stroke / 2f),
                    style = Stroke(
                        width = stroke,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                            floatArrayOf(5.dp.toPx(), 4.dp.toPx())
                        )
                    )
                )
                val barH = 2.dp.toPx()
                drawRect(
                    color = accent.copy(alpha = 0.55f),
                    topLeft = Offset(12.dp.toPx(), size.height - barH - 3.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size((size.width - 24.dp.toPx()) * countdown.value, barH)
                )
            }
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = null,
            tint = accent.copy(alpha = 0.85f),
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = androidx.compose.ui.text.buildAnnotatedString {
                append("Skipped until tomorrow · ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = MaterialTheme.colorScheme.onSurface))
                append(undo.title)
                pop()
            },
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .height(28.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f))
                .clickable(onClick = onUndo)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Undo", fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

/** Mockup lookahead row: px 12 / py 8, surface-high, 36dp art, 12sp title, 10.5sp "{show} · {tag}", badge chip, Dismiss. */
@Composable
private fun ComingUpRow(
    row: UpcomingRow,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    onClick: () -> Unit
) {
    val ep = row.bundle.episode
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ShimmerAsyncImage(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp)),
            model = ep.imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            targetSizePx = 108
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = ep.title,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = remember(ep.id, ep.pubDateMs, ep.duration) {
                buildString {
                    append(ep.podcastTitle)
                    val rel = app.hushpod.scanner.ShowTypeClassifier.formatRelativeReleaseAge(ep.pubDateMs)
                    if (rel.isNotBlank()) append(" · $rel")
                    if (ep.duration > 0) append(" · ${formatListeningSecondsShort(ep.duration)}")
                }
            }
            Text(
                text = sub,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            when {
                !row.freshBadge.isNullOrBlank() -> {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF1F3A2E))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF34D399)))
                        Text(row.freshBadge, fontSize = 9.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF6EE7B7))
                    }
                }
                !row.waitHint.isNullOrBlank() -> {
                    val peach = Color(0xFFF7B98B)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(peach.copy(alpha = 0.12f))
                            .border(1.dp, peach.copy(alpha = 0.38f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("\u23F1", fontSize = 9.5.sp, lineHeight = 13.sp, color = peach)
                        Text(row.waitHint, fontSize = 9.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, color = peach)
                    }
                }
            }
        }
        if (canDismiss) {
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("Dismiss", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
