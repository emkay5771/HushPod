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
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawWithCache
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
private object ScannerTabCache {
    @Volatile
    var lastChannels: List<DialChannelDescriptor> = emptyList()
}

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
    var focusedLineup by remember { mutableStateOf<StationLineupResult?>(null) }
    var upNextPreview by remember { mutableStateOf<List<PodcastEpisodeBundle>>(emptyList()) }
    var playlistPreview by remember { mutableStateOf<List<PodcastEpisodeBundle>>(emptyList()) }
    var tuneDirection by remember { mutableIntStateOf(1) }

    var showNewStationWizard by remember { mutableStateOf(false) }
    var editingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var sharingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var importingPayload by remember { mutableStateOf<HushStationSharePayload?>(null) }
    var showPasteLinkDialog by remember { mutableStateOf(false) }
    var showReorderDialog by remember { mutableStateOf(false) }
    var showLineupSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showPresetBank by remember { mutableStateOf(false) }
    var skippedUndoInfo by remember { mutableStateOf<Pair<String, String?>?>(null) } // episodeId to stationId?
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

    LaunchedEffect(stations, scannerLists, showPlaylists, seenTimestamps, activeSourceRaw, playerVm.metadataEpisodeId, playerVm.queue.toList()) {
        val (newChannels, newLineup, newPlaylist, newUpNext) = withContext(Dispatchers.IO) {
            val chList = PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepository)
            val currentChannel = chList.firstOrNull { it.source.raw == activeSourceRaw } ?: chList.firstOrNull()
            var lineupResult: StationLineupResult? = null
            var playlistResult: List<PodcastEpisodeBundle> = emptyList()
            var upNextResult: List<PodcastEpisodeBundle> = emptyList()

            when (val src = currentChannel?.source) {
                is ActivePlaybackSource.Station -> {
                    val details = currentChannel.stationDetails
                    if (details != null) {
                        val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
                        val pods = db.podcasts().allSync().filter { it.origin in subOrigins }
                        val needed = if (details.station.scopeEnum == StationScope.ALL_SHOWS) {
                            pods.mapTo(HashSet()) { it.origin }
                        } else {
                            (details.shows.map { it.origin } +
                                details.detours.mapNotNull { db.podcastEpisodes().getSyncNullable(it.episodeId)?.episode?.origin }).toHashSet()
                        }
                        val epMap = db.podcastEpisodes().getUnplayedByOrigins(needed.toList()).groupBy { it.episode.origin }
                        val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.first()
                        lineupResult = StationSelectionEngine.buildLineup(
                            details = details,
                            subscribedPodcasts = pods,
                            episodesByOrigin = epMap,
                            effectiveSpeedForPodcast = { details.station.speed ?: globalSpeed },
                            continuationLimit = 4
                        )
                    }
                }
                is ActivePlaybackSource.Playlist -> {
                    playlistResult = db.listItems().getAllSync(src.listId)
                        .mapNotNull { li -> li.episode?.let { db.podcastEpisodes().getSyncNullable(it.id) } }
                        .filter { it.playState?.played != true }
                        .take(5)
                }
                else -> {
                    val qIds = db.playbackQueue().getQueueSync().map { it.episodeId }
                    val byId = if (qIds.isEmpty()) emptyMap() else db.podcastEpisodes().getByIds(qIds).associateBy { it.episode.id }
                    upNextResult = qIds.mapNotNull { byId[it] }.take(5)
                }
            }
            listOf(chList, lineupResult, playlistResult, upNextResult)
        }
        @Suppress("UNCHECKED_CAST")
        val resolvedChannels = newChannels as List<DialChannelDescriptor>
        ScannerTabCache.lastChannels = resolvedChannels
        channels = resolvedChannels
        focusedLineup = newLineup as StationLineupResult?
        @Suppress("UNCHECKED_CAST")
        playlistPreview = newPlaylist as List<PodcastEpisodeBundle>
        @Suppress("UNCHECKED_CAST")
        upNextPreview = newUpNext as List<PodcastEpisodeBundle>
    }

    val activeChannelIndex = remember(channels, activeSourceRaw) {
        channels.indexOfFirst { it.source.raw == activeSourceRaw }.takeIf { it >= 0 } ?: 0
    }
    val activeChannel = channels.getOrNull(activeChannelIndex)
    val palette = ScannerPalette.deriveForTheme(activeChannel?.accentColor ?: "#D0BCFF")

    fun selectChannelAtIndex(targetIdx: Int, dirHint: Int = 1) {
        if (channels.isEmpty() || targetIdx !in channels.indices) return
        if (targetIdx == activeChannelIndex) return
        tuneDirection = dirHint
        val target = channels[targetIdx]
        // Optimistically update activeSourceFlow so rapid taps/drags always step from the latest channel
        PlaybackStatePrefs.saveActiveSource(context, target.source.raw)
        ScannerFeedback.fireStationLock(context, sfxEnabled, targetIdx)
        playerVm.tuneSource(target.source.raw, autoPlay = playerVm.isPlaying || target.source !is ActivePlaybackSource.UpNext)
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
                                        val epMap = db.podcastEpisodes().getUnplayedByOrigins(pods.map { it.origin }).groupBy { it.episode.origin }
                                        val tpl = StationSelectionEngine.STARTER_TEMPLATES.firstOrNull { it.id == templateId }
                                            ?: StationSelectionEngine.STARTER_TEMPLATES.first()
                                        val order = db.stations().nextSortOrder()
                                        val (st, shows) = tpl.build(pods, epMap, order)
                                        db.stations().saveStationWithShows(st, shows)
                                        st
                                    }
                                    ScannerFeedback.fireStationLock(context, sfxEnabled, 1)
                                    playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = true)
                                }
                            },
                            onCustomStation = { showNewStationWizard = true }
                        )
                    }
                }

                // 2. Editorial On Air Hero Card + Local Skipped-until-tomorrow Undo banner
                if (activeChannel != null) {
                    item(key = "on_air_card") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (motionEnabled) {
                                AnimatedContent(
                                    targetState = activeChannel to palette,
                                    contentKey = { (ch, _) -> ch.source.raw },
                                    transitionSpec = {
                                        val offsetSign = if (tuneDirection >= 0) 1 else -1
                                        (slideInHorizontally(tween(240)) { (it / 8) * offsetSign } + fadeIn(tween(200)))
                                            .togetherWith(slideOutHorizontally(tween(180)) { -(it / 10) * offsetSign } + fadeOut(tween(150)))
                                    },
                                    label = "scannerOnAirCard"
                                ) { (animChannel, animPalette) ->
                                    OnAirEditorialCard(
                                        activeChannel = animChannel,
                                        activeSourceRaw = activeSourceRaw,
                                        palette = animPalette,
                                        playerVm = playerVm,
                                        focusedLineup = focusedLineup,
                                        upNextPreview = upNextPreview,
                                        playlistPreview = playlistPreview,
                                        isCheckingAudio = !waitingEpisodeId.isNullOrBlank() && waitingEpisodeId == playerVm.metadataEpisodeId,
                                        motionEnabled = motionEnabled,
                                        onEditStation = { details -> editingStation = details },
                                        onShareStation = { details -> sharingStation = details },
                                        onOpenNowPlaying = {
                                            if (openNowPlaying != null) openNowPlaying()
                                            else focusedLineup?.primaryItems?.firstOrNull()?.bundle?.episode?.let(onClickEpisode)
                                        },
                                        onSkipEpisode = { epId, stId ->
                                            skippedUndoInfo = epId to stId
                                            playerVm.dismissCurrentStationEpisode()
                                        },
                                        onClickPodcast = onClickPodcast
                                    )
                                }
                            } else {
                                OnAirEditorialCard(
                                    activeChannel = activeChannel,
                                    activeSourceRaw = activeSourceRaw,
                                    palette = palette,
                                    playerVm = playerVm,
                                    focusedLineup = focusedLineup,
                                    upNextPreview = upNextPreview,
                                    playlistPreview = playlistPreview,
                                    isCheckingAudio = !waitingEpisodeId.isNullOrBlank() && waitingEpisodeId == playerVm.metadataEpisodeId,
                                    motionEnabled = motionEnabled,
                                    onEditStation = { details -> editingStation = details },
                                    onShareStation = { details -> sharingStation = details },
                                    onOpenNowPlaying = {
                                        if (openNowPlaying != null) openNowPlaying()
                                        else focusedLineup?.primaryItems?.firstOrNull()?.bundle?.episode?.let(onClickEpisode)
                                    },
                                    onSkipEpisode = { epId, stId ->
                                        skippedUndoInfo = epId to stId
                                        playerVm.dismissCurrentStationEpisode()
                                    },
                                    onClickPodcast = onClickPodcast
                                )
                            }

                            AnimatedVisibility(visible = skippedUndoInfo != null) {
                                val undoPair = skippedUndoInfo
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Skipped until tomorrow",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(
                                                onClick = {
                                                    skippedUndoInfo = null
                                                    val epId = undoPair?.first
                                                    val stId = undoPair?.second
                                                    if (!epId.isNullOrBlank() && !stId.isNullOrBlank()) {
                                                        scope.launch {
                                                            withContext(Dispatchers.IO) {
                                                                PlaybackOrchestrator.restoreDismissedEpisode(db, stId, epId)
                                                            }
                                                            playerVm.tuneSource(PlaybackStatePrefs.stationSource(stId), autoPlay = playerVm.isPlaying)
                                                        }
                                                    }
                                                }
                                            ) { Text("Undo") }
                                            IconButton(
                                                onClick = { skippedUndoInfo = null },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Coming Up Next Glanceable Preview (unboxed rows matching mockup; generous count in Modern)
                    item(key = "coming_up_next") {
                        ComingUpNextPreviewCard(
                            activeChannel = activeChannel,
                            palette = palette,
                            focusedLineup = focusedLineup,
                            upNextPreview = upNextPreview,
                            playlistPreview = playlistPreview,
                            currentEpisodeId = playerVm.metadataEpisodeId,
                            maxRows = if (scannerLayout == ScannerLayout.MODERN) 5 else 3,
                            onDismissWaitHint = { epId ->
                                val stId = (activeChannel.source as? ActivePlaybackSource.Station)?.stationId
                                if (!stId.isNullOrBlank()) {
                                    skippedUndoInfo = epId to stId
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            PlaybackOrchestrator.dismissEpisodeFromStation(db, stId, epId)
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
                        onSelectIndex = { idx ->
                            selectChannelAtIndex(idx, dirHint = if (idx >= activeChannelIndex) 1 else -1)
                        }
                    )
                }
            }
        }
    }

    if (showNewStationWizard) {
        NewStationWizardSheet(
            db = db,
            settingsRepository = settingsRepository,
            onStationCreated = { created ->
                showNewStationWizard = false
                ScannerFeedback.fireStationLock(context, sfxEnabled, channels.size)
                playerVm.tuneSource(PlaybackStatePrefs.stationSource(created.id), autoPlay = true)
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
    val isDark = isSystemInDarkTheme()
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
                gripMark = Color.White.copy(alpha = 0.45f),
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
    onTogglePresetBank: () -> Unit,
    onAddStation: () -> Unit,
    onReorderStations: (List<String>) -> Unit,
    onStep: (Int) -> Unit,
    onSelectIndex: (Int) -> Unit
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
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
                latestOnSelectIndex(idx)
                true
            } else false
        }
    }

    // Modern layout: zero retro bezel / zero VFD — bottom-anchored M3E Persistent Sheet Dock
    if (layout == ScannerLayout.MODERN) {
        ModernChannelDock(
            channels = channels,
            activeIndex = activeIndex,
            onSelectIndex = onSelectIndex,
            onAddStation = onAddStation
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(hw.wellTop, hw.wellBottom)))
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
                                        onSelectIndex(idx)
                                        onTogglePresetBank()
                                    },
                                    onClose = onTogglePresetBank,
                                    onAddStation = onAddStation
                                )
                            } else {
                                ThumbArcFlywheelStage(
                                    channels = channels,
                                    activeIndex = activeIndex,
                                    palette = palette,
                                    hw = hw,
                                    motionEnabled = motionEnabled,
                                    accessibleModifier = dialAccessibleModifier,
                                    onDetentTick = { ScannerFeedback.fireDetentTick(context, latestSfxEnabled) },
                                    onStep = { delta -> latestOnStep(delta) },
                                    onSelectIndex = { idx -> latestOnSelectIndex(idx) }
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
                                        onSelectIndex(idx)
                                        onTogglePresetBank()
                                    },
                                    onClose = onTogglePresetBank,
                                    onAddStation = onAddStation
                                )
                            } else {
                                JogWheelStage(
                                    channels = channels,
                                    activeIndex = activeIndex,
                                    palette = palette,
                                    hw = hw,
                                    isDark = isDark,
                                    motionEnabled = motionEnabled,
                                    accessibleModifier = dialAccessibleModifier,
                                    onDetentTick = { ScannerFeedback.fireDetentTick(context, latestSfxEnabled) },
                                    onStep = { delta -> latestOnStep(delta) },
                                    onSelectIndex = { idx -> latestOnSelectIndex(idx) }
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
    val eqTransition = rememberInfiniteTransition(label = "vfdEq")
    val eq1 by eqTransition.animateFloat(0.30f, 1f, infiniteRepeatable(tween(460), RepeatMode.Reverse), label = "vfdEq1")
    val eq2 by eqTransition.animateFloat(0.85f, 0.28f, infiniteRepeatable(tween(560), RepeatMode.Reverse), label = "vfdEq2")
    val eq3 by eqTransition.animateFloat(0.45f, 0.95f, infiniteRepeatable(tween(390), RepeatMode.Reverse), label = "vfdEq3")
    val eq4 by eqTransition.animateFloat(0.70f, 0.32f, infiniteRepeatable(tween(510), RepeatMode.Reverse), label = "vfdEq4")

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

        // 4-Bar Animated VFD EQ Wave
        Row(
            modifier = Modifier
                .width(42.dp)
                .height(14.dp),
            horizontalArrangement = Arrangement.spacedBy(2.5.dp, Alignment.End),
            verticalAlignment = Alignment.Bottom
        ) {
            val bars = if (isPlaying && motionEnabled) listOf(eq1, eq2, eq3, eq4) else listOf(0.28f, 0.28f, 0.28f, 0.28f)
            bars.forEach { frac ->
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height((14f * frac).dp)
                        .clip(CircleShape)
                        .background(vfdAccent.copy(alpha = if (isPlaying) 1f else 0.45f))
                )
            }
        }
    }
}

@Composable
private fun ThumbArcFlywheelStage(
    channels: List<DialChannelDescriptor>,
    activeIndex: Int,
    palette: app.hushpod.scanner.TonalStationPalette,
    hw: ScannerHardwarePalette,
    motionEnabled: Boolean,
    accessibleModifier: Modifier,
    onDetentTick: () -> Unit,
    onStep: (Int) -> Unit,
    onSelectIndex: (Int) -> Unit
) {
    var flywheelAngleTarget by remember { mutableFloatStateOf(0f) }
    var lastIdx by remember { mutableIntStateOf(activeIndex) }
    var lastStepDir by remember { mutableIntStateOf(0) }
    val bandGlideDeg = remember { Animatable(0f) }
    LaunchedEffect(activeIndex, channels.size) {
        if (activeIndex != lastIdx && channels.isNotEmpty()) {
            var delta = activeIndex - lastIdx
            if (delta > channels.size / 2) delta -= channels.size
            if (delta < -channels.size / 2) delta += channels.size
            flywheelAngleTarget += delta * 24f
            val dir = if (delta >= 0) 1 else -1
            lastStepDir = dir
            lastIdx = activeIndex
            if (motionEnabled) {
                bandGlideDeg.snapTo(dir * 24f)
                bandGlideDeg.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                )
            } else {
                bandGlideDeg.snapTo(0f)
            }
        }
    }

    val flywheelRotation by animateFloatAsState(
        targetValue = flywheelAngleTarget,
        animationSpec = if (motionEnabled) spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow) else tween(1),
        label = "flywheelSpin"
    )
    val rippleProgress = remember { Animatable(1f) }
    LaunchedEffect(activeIndex) {
        if (motionEnabled) {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, tween(340))
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .systemGestureExclusion()
            .height(148.dp)
            .then(accessibleModifier)
            .pointerInput(channels.size) {
                val stepPx = 42.dp.toPx()
                var accumPx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { accumPx = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        accumPx += dragAmount
                        // Natural scroll: dragging left pulls the next (+1) channel from the right into center
                        while (accumPx <= -stepPx) {
                            accumPx += stepPx
                            onDetentTick()
                            onStep(1)
                        }
                        while (accumPx >= stepPx) {
                            accumPx -= stepPx
                            onDetentTick()
                            onStep(-1)
                        }
                    }
                )
            }
    ) {
        val density = LocalDensity.current
        val stageW = with(density) { maxWidth.toPx() }
        val cx = stageW / 2f
        val cy = with(density) { 144.dp.toPx() }
        val dotRadius = with(density) { 104.dp.toPx() }
        val iconRadius = with(density) { 124.dp.toPx() }
        val stopAngles = remember { listOf(-48, -24, 0, 24, 48) }

        // 1. Machined Dot-Ring (-72°..+72° every 6°) + Fixed 12-o'clock Tuning Needle
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (stepDeg in -72..72 step 6) {
                val rad = (stepDeg - 90.0) * (PI / 180.0)
                val x = cx + (dotRadius * cos(rad)).toFloat()
                val y = cy + (dotRadius * sin(rad)).toFloat()
                val slot = stopAngles.indexOf(stepDeg)
                if (slot != -1) {
                    val off = slot - 2
                    val isCur = off == 0
                    val fade = when (kotlin.math.abs(off)) {
                        0 -> 1f
                        1 -> 0.85f
                        else -> 0.52f
                    }
                    if (isCur) {
                        drawCircle(
                            color = palette.accent.copy(alpha = 0.28f),
                            radius = 7.5.dp.toPx(),
                            center = Offset(x, y)
                        )
                    }
                    drawCircle(
                        color = if (isCur) palette.accent else hw.dotStopInactive.copy(alpha = fade),
                        radius = if (isCur) 4.4.dp.toPx() else 3.2.dp.toPx(),
                        center = Offset(x, y)
                    )
                } else {
                    // Progressive directional ripple on inter-station dots
                    val isRippleDot = motionEnabled && rippleProgress.value < 0.99f && (
                        (lastStepDir >= 0 && stepDeg in listOf(-18, -12, -6)) ||
                            (lastStepDir < 0 && stepDeg in listOf(18, 12, 6))
                        )
                    val rippleAlpha = if (isRippleDot) (1f - rippleProgress.value).coerceIn(0f, 1f) else 0f
                    drawCircle(
                        color = if (rippleAlpha > 0.1f) palette.accent.copy(alpha = rippleAlpha) else hw.dotInactive,
                        radius = if (rippleAlpha > 0.1f) 2.2.dp.toPx() else 1.2.dp.toPx(),
                        center = Offset(x, y)
                    )
                }
            }

            // Fixed 12-o'clock Glowing Tuning Needle (cleanly between dot ring at 40dp and flywheel bezel at 56dp)
            val needleTop = with(density) { 46.dp.toPx() }
            val needleBottom = needleTop + with(density) { 8.dp.toPx() }
            drawLine(
                color = palette.accent.copy(alpha = 0.35f),
                start = Offset(cx, needleTop),
                end = Offset(cx, needleBottom),
                strokeWidth = 5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = palette.accent,
                start = Offset(cx, needleTop),
                end = Offset(cx, needleBottom),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // 2. 5-Stop Sliding Outer Station Icon Ring
        val total = channels.size
        if (total > 0) {
            val offsets = if (total >= 5) listOf(-2, -1, 0, 1, 2)
            else if (total >= 3) listOf(-1, 0, 1)
            else if (total == 2) listOf(0, 1)
            else listOf(0)

            offsets.forEach { off ->
                val deg = off * 24f + bandGlideDeg.value
                val stIdx = ((activeIndex + off) % total + total) % total
                val ch = channels[stIdx]
                val isCur = off == 0
                val fade = (1f - (kotlin.math.abs(deg) / 60f) * 0.55f).coerceIn(0.40f, 1f)
                val rad = (deg - 90.0) * (PI / 180.0)
                val bx = cx + (iconRadius * cos(rad)).toFloat()
                val by = cy + (iconRadius * sin(rad)).toFloat()
                val btnHalfPx = with(density) { 14.dp.toPx() }
                Box(
                    modifier = Modifier
                        .offset { IntOffset((bx - btnHalfPx).roundToInt(), (by - btnHalfPx).roundToInt()) }
                        .size(28.dp)
                        .alpha(fade)
                        .clip(CircleShape)
                        .background(if (isCur) hw.iconActiveBg else Color.Transparent)
                        .clickable { onSelectIndex(stIdx) },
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

        // 3. Half-Recessed Physical Knurled Machined Flywheel (184dp bezel / 148dp brushed cap)
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 92.dp)
                .requiredSize(184.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(hw.bezelLight, hw.bezelDark)))
                .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .requiredSize(148.dp)
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(hw.capColors))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                // 12 Rotating Radial Grip Marks
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRotate(degrees = flywheelRotation) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val inner = size.width / 2f - 15.dp.toPx()
                        val outer = size.width / 2f - 6.dp.toPx()
                        for (a in 0 until 360 step 30) {
                            val r = a * (PI / 180.0)
                            drawLine(
                                color = hw.gripMark,
                                start = Offset(center.x + (inner * cos(r)).toFloat(), center.y + (inner * sin(r)).toFloat()),
                                end = Offset(center.x + (outer * cos(r)).toFloat(), center.y + (outer * sin(r)).toFloat()),
                                strokeWidth = 1.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
                // Center Dimple
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(hw.dimpleBg)
                        .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "TUNE",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.4.sp,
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
    activeIndex: Int,
    palette: app.hushpod.scanner.TonalStationPalette,
    hw: ScannerHardwarePalette,
    isDark: Boolean,
    motionEnabled: Boolean,
    accessibleModifier: Modifier,
    onDetentTick: () -> Unit,
    onStep: (Int) -> Unit,
    onSelectIndex: (Int) -> Unit
) {
    var jogScrollPx by remember { mutableFloatStateOf(0f) }
    val animatedJogShift by animateFloatAsState(
        targetValue = jogScrollPx,
        animationSpec = if (motionEnabled) spring(stiffness = Spring.StiffnessMedium) else tween(1),
        label = "jogCylinderShift"
    )
    val bandPos by animateFloatAsState(
        targetValue = activeIndex.toFloat(),
        animationSpec = if (motionEnabled) spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow) else tween(1),
        label = "jogBandPos"
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 1. Upper Frequency / Station Ruler Track with Scrolling Station Icons
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isDark) Color.White.copy(alpha = 0.03f) else Color.Black.copy(alpha = 0.05f))
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val centerX = widthPx / 2f
            val spacingPx = with(density) { 64.dp.toPx() }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val count = channels.size.coerceAtLeast(1)
                for (i in 0 until count) {
                    val x = centerX + (i - bandPos) * spacingPx
                    if (x < -20f || x > size.width + 20f) continue
                    val isCur = i == activeIndex
                    drawLine(
                        color = if (isCur) palette.accent else hw.dotStopInactive,
                        start = Offset(x, size.height - 10.dp.toPx()),
                        end = Offset(x, size.height - 3.dp.toPx()),
                        strokeWidth = if (isCur) 2.8.dp.toPx() else 1.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    // Minor ticks between stations
                    for (m in 1..3) {
                        val mx = x + (spacingPx / 4f) * m
                        if (mx in 8f..(size.width - 8f)) {
                            drawLine(
                                color = hw.dotInactive,
                                start = Offset(mx, size.height - 7.dp.toPx()),
                                end = Offset(mx, size.height - 3.dp.toPx()),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
                }
            }

            // Scrolling tappable station icons aligned above each major tick
            val iconBtnHalfPx = with(density) { 12.dp.toPx() }
            channels.forEachIndexed { idx, ch ->
                val x = centerX + (idx - bandPos) * spacingPx
                if (x in (-iconBtnHalfPx)..(widthPx + iconBtnHalfPx)) {
                    val isCur = idx == activeIndex
                    val dist = kotlin.math.abs(idx - bandPos)
                    val fade = (1f - dist * 0.25f).coerceIn(0.35f, 1f)
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((x - iconBtnHalfPx).roundToInt(), with(density) { 4.dp.toPx() }.roundToInt()) }
                            .size(24.dp)
                            .alpha(fade)
                            .clip(CircleShape)
                            .background(if (isCur) hw.iconActiveBg else Color.Transparent)
                            .clickable { onSelectIndex(idx) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ScannerIcons.resolve(ch.iconId),
                            contentDescription = ch.title,
                            tint = if (isCur) palette.accent else hw.iconInactive,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        // 2. Machined 3D-Shaded Horizontal Knurled Cylinder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .systemGestureExclusion()
                .height(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(hw.jogRidgeDark)
                .border(1.dp, hw.wellBorder, RoundedCornerShape(12.dp))
                .then(accessibleModifier)
                .pointerInput(channels.size) {
                    val stepPx = 42.dp.toPx()
                    var accumPx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { accumPx = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accumPx += dragAmount
                            jogScrollPx += dragAmount
                            // Natural scroll: dragging left pulls the next (+1) channel from the right into center
                            while (accumPx <= -stepPx) {
                                accumPx += stepPx
                                onDetentTick()
                                onStep(1)
                            }
                            while (accumPx >= stepPx) {
                                accumPx -= stepPx
                                onDetentTick()
                                onStep(-1)
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 8.dp.toPx()
                val phase = ((animatedJogShift % step) + step) % step
                var x = phase
                while (x < size.width) {
                    drawLine(
                        color = hw.jogRidgeLight,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                    x += step
                }
                // Cylindrical top/bottom specular highlight & shadow overlay
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = if (isDark) 0.65f else 0.22f),
                        0.28f to Color.White.copy(alpha = if (isDark) 0.08f else 0.35f),
                        0.50f to Color.White.copy(alpha = if (isDark) 0.14f else 0.45f),
                        0.78f to Color.Black.copy(alpha = if (isDark) 0.24f else 0.10f),
                        1.0f to Color.Black.copy(alpha = if (isDark) 0.72f else 0.28f)
                    )
                )
                // Glowing Center Accent Marker
                val cx = size.width / 2f
                drawRoundRect(
                    color = palette.accent,
                    topLeft = Offset(cx - 2.dp.toPx(), 6.dp.toPx()),
                    size = Size(4.dp.toPx(), size.height - 12.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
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
            // Drag Handle Pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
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
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun OnAirEditorialCard(
    activeChannel: DialChannelDescriptor,
    activeSourceRaw: String,
    palette: app.hushpod.scanner.TonalStationPalette,
    playerVm: MediaPlayerViewModel,
    focusedLineup: StationLineupResult?,
    upNextPreview: List<PodcastEpisodeBundle>,
    playlistPreview: List<PodcastEpisodeBundle>,
    isCheckingAudio: Boolean,
    motionEnabled: Boolean,
    onEditStation: (StationWithDetails) -> Unit,
    onShareStation: (StationWithDetails) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onSkipEpisode: (episodeId: String, stationId: String?) -> Unit,
    onClickPodcast: (String) -> Unit = {}
) {
    val resolvedPolicy by HushCastEngineBridge.resolvedAudioPolicyFlow.collectAsState()
    val leadStationItem = focusedLineup?.primaryItems?.firstOrNull()
    val leadBundle = when (activeChannel.source) {
        is ActivePlaybackSource.Station -> leadStationItem?.bundle
        is ActivePlaybackSource.Playlist -> playlistPreview.firstOrNull()
        is ActivePlaybackSource.UpNext -> upNextPreview.firstOrNull()
    }

    val isThisChannelLoadedInPlayer =
        activeSourceRaw == activeChannel.source.raw && !playerVm.metadataEpisodeId.isNullOrBlank()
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

    val isActivelyPlaying = isThisChannelLoadedInPlayer && playerVm.isPlaying
    val statusPrefix = if (isActivelyPlaying) "On air" else "Paused"
    val statusText = when {
        isCheckingAudio -> "$statusPrefix · Checking audio…"
        activeChannel.source is ActivePlaybackSource.UpNext -> "$statusPrefix · ${activeChannel.badgeCountText} queued"
        activeChannel.source is ActivePlaybackSource.Playlist -> "$statusPrefix · ${activeChannel.badgeCountText} items"
        resolvedPolicy?.isAnyProtectionActive == false -> "$statusPrefix · Original audio"
        resolvedPolicy?.wordMutingEnabled == true -> "$statusPrefix · Clean & ready"
        resolvedPolicy?.adPolicy == AdPolicyMode.AUTO_SKIP -> "$statusPrefix · Sponsors skipped"
        else -> "$statusPrefix · Ready"
    }

    val sharedScope = LocalSharedTransitionScope.current
    val nowPlayingVisible = LocalNowPlayingVisible.current
    val boundsTransform = remember(motionEnabled) { scannerSharedBoundsTransform(motionEnabled) }
    val sharedEpId = (if (isThisChannelLoadedInPlayer) playerVm.metadataEpisodeId else leadBundle?.episode?.id).orEmpty()

    val infiniteTransition = rememberInfiniteTransition(label = "onAirPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha"
    )
    val eqBar1 by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "eq1"
    )
    val eqBar2 by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
        label = "eq2"
    )
    val eqBar3 by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(380), RepeatMode.Reverse),
        label = "eq3"
    )

    val isDark = isSystemInDarkTheme()
    val context = LocalContext.current
    var adSegments by remember { mutableStateOf<List<Pair<Long, Long>>>(emptyList()) }
    var muteStarts by remember { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(sharedEpId) {
        if (sharedEpId.isBlank()) {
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

    val cardBg = if (isDark) {
        palette.container.copy(alpha = 0.92f)
    } else {
        palette.container
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cardBg,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.accent.copy(alpha = if (isDark) 0.28f else 0.22f), RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                        modifier = pillMod,
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = if (isActivelyPlaying && motionEnabled) pulseAlpha else if (isActivelyPlaying) 1f else 0.45f))
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) Color(0xFFE6E8EE) else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                activeChannel.stationDetails?.let { st ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f))
                                .clickable { onShareStation(st) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share station", modifier = Modifier.size(15.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f))
                                .clickable { onEditStation(st) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit station", modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = isThisChannelLoadedInPlayer || leadBundle != null) {
                        onOpenNowPlaying()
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
                        .clip(RoundedCornerShape(14.dp))
                        .then(artSharedMod),
                    model = displayArt,
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Crop,
                    targetSizePx = 168
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = displayTitle,
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleSharedMod
                    )
                    val podOrigin = if (isThisChannelLoadedInPlayer) playerVm.metadataOrigin else leadBundle?.episode?.origin
                    val remainingSec = if (isThisChannelLoadedInPlayer && playerVm.currentDuration > 0L) {
                        ((playerVm.currentDuration - playerVm.currentPosition).coerceAtLeast(0L) / 1000L).toInt()
                    } else {
                        leadBundle?.episode?.duration ?: 0
                    }
                    val enrichedSub = buildString {
                        append(displayShow)
                        if (remainingSec > 0) {
                            append(" · ${formatListeningSecondsShort(remainingSec)} left")
                        }
                    }
                    Text(
                        text = enrichedSub,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isDark) Color(0xFFE6E8EE).copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = !podOrigin.isNullOrBlank()) {
                            podOrigin?.let(onClickPodcast)
                        }
                    )
                }
            }

            // Active Policy Pills (omit 1.0x speed pill)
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
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        pills.forEach { pill ->
                            Surface(
                                shape = CircleShape,
                                color = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
                            ) {
                                Text(
                                    text = pill,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isDark) palette.accent else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Custom Clean Audio Scrub Bar (ad-skip pink blocks + word-mute orange ticks + tabular-nums timestamps)
            if (isThisChannelLoadedInPlayer && playerVm.currentDuration > 0L) {
                val durMs = playerVm.currentDuration.coerceAtLeast(1L)
                val posMs = playerVm.currentPosition.coerceIn(0L, durMs)
                val progressFrac = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
                val remainingAdMs = adSegments.sumOf { (s, e) ->
                    val start = s.coerceAtLeast(posMs)
                    (e - start).coerceAtLeast(0L)
                }
                val scrubSharedMod = if (sharedScope != null) {
                    with(sharedScope) {
                        Modifier.sharedElementWithCallerManagedVisibility(
                            sharedContentState = rememberSharedContentState("player_scrub_bar"),
                            visible = !nowPlayingVisible,
                            boundsTransform = boundsTransform
                        )
                    }
                } else Modifier

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .then(scrubSharedMod)
                    ) {
                        drawRect(color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f))
                        drawRect(
                            color = palette.accent,
                            size = Size(size.width * progressFrac, size.height)
                        )
                        // Pink ad-skip blocks (#D99BA8)
                        val adColor = Color(0xFFD99BA8)
                        adSegments.forEach { (startMs, endMs) ->
                            val x0 = (startMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
                            val x1 = (endMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
                            val w = (x1 - x0).coerceAtLeast(2.dp.toPx())
                            drawRect(color = adColor, topLeft = Offset(x0, 0f), size = Size(w, size.height))
                        }
                        // Orange word-mute ticks (#F09B6B)
                        val muteColor = Color(0xFFF09B6B)
                        muteStarts.forEach { startMs ->
                            val x = (startMs.toFloat() / durMs).coerceIn(0f, 1f) * size.width
                            drawRect(color = muteColor, topLeft = Offset(x, 0f), size = Size(2.dp.toPx(), size.height))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatClockMs(posMs),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = if (isDark) Color(0xFFE6E8EE).copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val remStr = buildString {
                            append("-${formatClockMs((durMs - posMs).coerceAtLeast(0L))}")
                            if (remainingAdMs >= 1000L) {
                                append(" (-${formatClockMs(remainingAdMs)})")
                            }
                        }
                        Text(
                            text = remStr,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = if (isDark) Color(0xFFE6E8EE).copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Primary Controls: Station-Accent Play/Pause Pill + Inline "Skip ep ⏭"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (isActivelyPlaying) {
                            playerVm.pause()
                        } else if (isThisChannelLoadedInPlayer) {
                            playerVm.play()
                        } else {
                            playerVm.tuneSource(activeChannel.source.raw, autoPlay = true)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.accentOn
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Icon(
                        imageVector = if (isActivelyPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isActivelyPlaying) "Playing" else "Play",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                val canSkipChannel = activeChannel.source is ActivePlaybackSource.Station ||
                    activeChannel.source is ActivePlaybackSource.Playlist
                val skipEpId = (if (isThisChannelLoadedInPlayer) playerVm.metadataEpisodeId else leadBundle?.episode?.id).orEmpty()
                if (canSkipChannel && (isThisChannelLoadedInPlayer || leadBundle != null)) {
                    FilledTonalButton(
                        onClick = {
                            onSkipEpisode(
                                skipEpId,
                                (activeChannel.source as? ActivePlaybackSource.Station)?.stationId
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isDark) Color.Black.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.08f),
                            contentColor = if (isDark) Color(0xFFE6E8EE) else MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Text("Skip ep", fontSize = 12.5.sp)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Skip episode in this channel", modifier = Modifier.size(16.dp))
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

@Composable
private fun ComingUpNextPreviewCard(
    activeChannel: DialChannelDescriptor,
    palette: app.hushpod.scanner.TonalStationPalette,
    focusedLineup: StationLineupResult?,
    upNextPreview: List<PodcastEpisodeBundle>,
    playlistPreview: List<PodcastEpisodeBundle>,
    currentEpisodeId: String?,
    maxRows: Int = 3,
    onDismissWaitHint: (String) -> Unit,
    onOpenFullLineup: () -> Unit,
    onClickEpisode: (PodcastEpisodeModel) -> Unit
) {
    val upcomingRows: List<Triple<PodcastEpisodeBundle, String?, Boolean>> = when (activeChannel.source) {
        is ActivePlaybackSource.Station -> focusedLineup?.primaryItems
            ?.filter { it.bundle.episode.id != currentEpisodeId }
            ?.take(maxRows)
            ?.map { Triple(it.bundle, it.freshBadge ?: it.waitHint, it.waitHint != null) }
            .orEmpty()
        is ActivePlaybackSource.Playlist -> playlistPreview
            .filter { it.episode.id != currentEpisodeId }
            .take(maxRows)
            .map { Triple(it, null, false) }
        is ActivePlaybackSource.UpNext -> upNextPreview
            .filter { it.episode.id != currentEpisodeId }
            .take(maxRows)
            .map { Triple(it, null, false) }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenFullLineup)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Coming up next",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Full lineup ⌃",
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent
            )
        }

        if (upcomingRows.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "All caught up for today",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            upcomingRows.forEach { (bundle, badge, hasWaitHint) ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onClickEpisode(bundle.episode) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ShimmerAsyncImage(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            model = bundle.episode.imageUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            targetSizePx = 112
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = bundle.episode.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = buildString {
                                append(bundle.episode.podcastTitle)
                                if (bundle.episode.duration > 0) {
                                    append(" · ${formatListeningSecondsShort(bundle.episode.duration)}")
                                }
                                if (!badge.isNullOrBlank()) append(" · $badge")
                            }
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (hasWaitHint) {
                            TextButton(
                                onClick = { onDismissWaitHint(bundle.episode.id) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
