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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.ScannerLayout
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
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

    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val waitingEpisodeId by HushCastEngineBridge.waitingForFilteringEpisodeId.collectAsState()
    val stations by remember(db) { db.stations().observeActiveStations() }.collectAsState(initial = emptyList())
    val scannerLists by remember(db) { db.lists().observeScannerLists() }.collectAsState(initial = emptyList())
    val seenTimestamps by settingsRepository.scanner.channelSeenTimestamps.collectAsState(initial = emptyMap())

    var channels by remember { mutableStateOf<List<DialChannelDescriptor>>(emptyList()) }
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
        channels = newChannels as List<DialChannelDescriptor>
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

                    // 3. Coming Up Next 3-Row Preview Card
                    item(key = "coming_up_next") {
                        ComingUpNextPreviewCard(
                            activeChannel = activeChannel,
                            palette = palette,
                            focusedLineup = focusedLineup,
                            upNextPreview = upNextPreview,
                            playlistPreview = playlistPreview,
                            currentEpisodeId = playerVm.metadataEpisodeId,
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
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    TactileTunerDeck(
                        channels = channels,
                        activeIndex = activeChannelIndex,
                        activeChannel = activeChannel,
                        palette = palette,
                        layout = scannerLayout,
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

            FloatingMediaPlayerSpacer(additionalHeight = 4.dp)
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
                    val pal = ScannerPalette.derive(tpl.accentColor)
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

@Composable
private fun TactileTunerDeck(
    channels: List<DialChannelDescriptor>,
    activeIndex: Int,
    activeChannel: DialChannelDescriptor,
    palette: app.hushpod.scanner.TonalStationPalette,
    layout: ScannerLayout,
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
    val stationCount = (channels.size - 1).coerceAtLeast(0)
    val chReadout = "CH $activeIndex/$stationCount"
    val latestActiveIndex by rememberUpdatedState(activeIndex)
    val latestSfxEnabled by rememberUpdatedState(sfxEnabled)
    val latestOnStep by rememberUpdatedState(onStep)
    val latestOnSelectIndex by rememberUpdatedState(onSelectIndex)
    var modernDockExpanded by remember { mutableStateOf(false) }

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

    val containerColor = if (layout == ScannerLayout.MODERN) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFF12151B)
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.accent.copy(alpha = 0.28f), RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Inline Toggleable Preset Bank (`AnimatedVisibility` from VFD pill tap)
            AnimatedVisibility(
                visible = showPresetBank,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                PresetBankRow(
                    channels = channels,
                    activeIndex = activeIndex,
                    onSelect = onSelectIndex,
                    onAddStation = onAddStation,
                    onReorderStations = onReorderStations
                )
            }

            // Recessed VFD Readout Bar (tappable to toggle Preset Bank) + Nudge Buttons (◂ / ▸)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalIconButton(
                    onClick = { onStep(-1) },
                    enabled = channels.size > 1,
                    shape = RoundedCornerShape(14.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (layout == ScannerLayout.MODERN) MaterialTheme.colorScheme.surfaceContainerHighest else Color(0xFF1E232B),
                        contentColor = if (layout == ScannerLayout.MODERN) MaterialTheme.colorScheme.onSurface else Color(0xFFE6E8EE)
                    ),
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous channel")
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (layout == ScannerLayout.MODERN) {
                                Brush.verticalGradient(listOf(palette.container.copy(alpha = 0.7f), palette.container))
                            } else {
                                Brush.verticalGradient(listOf(Color(0xFF090C11), Color(0xFF111620)))
                            }
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .clickable { onTogglePresetBank() }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val vfdContent: @Composable (Pair<String, String>) -> Unit = { (readout, title) ->
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = readout,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent
                                )
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (layout == ScannerLayout.MODERN) MaterialTheme.colorScheme.onSurface else Color(0xFFE6E8EE),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (motionEnabled) {
                            AnimatedContent(
                                targetState = chReadout to activeChannel.title,
                                transitionSpec = {
                                    (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(150)))
                                        .togetherWith(slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(120)))
                                },
                                modifier = Modifier.weight(1f),
                                label = "vfdSplitFlap"
                            ) { state ->
                                vfdContent(state)
                            }
                        } else {
                            Box(Modifier.weight(1f)) {
                                vfdContent(chReadout to activeChannel.title)
                            }
                        }

                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = palette.container
                            ) {
                                Text(
                                    text = "${activeChannel.badgeCountText} ep",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                            Icon(
                                imageVector = if (showPresetBank) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                                contentDescription = "Toggle preset bank",
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                FilledTonalIconButton(
                    onClick = { onStep(1) },
                    enabled = channels.size > 1,
                    shape = RoundedCornerShape(14.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (layout == ScannerLayout.MODERN) MaterialTheme.colorScheme.surfaceContainerHighest else Color(0xFF1E232B),
                        contentColor = if (layout == ScannerLayout.MODERN) MaterialTheme.colorScheme.onSurface else Color(0xFFE6E8EE)
                    ),
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next channel")
                }
            }

            // Layout-specific physical control with AnimatedContent transition
            AnimatedContent(
                targetState = layout,
                transitionSpec = {
                    if (motionEnabled) {
                        (fadeIn(tween(220)) + expandVertically(tween(220))).togetherWith(fadeOut(tween(160)) + shrinkVertically(tween(160)))
                    } else {
                        fadeIn(tween(1)).togetherWith(fadeOut(tween(1)))
                    }
                },
                label = "scannerLayoutSwitch"
            ) { currentLayout ->
                when (currentLayout) {
                    ScannerLayout.THUMB_ARC -> {
                        val bandOffset by animateFloatAsState(
                            targetValue = activeIndex.toFloat(),
                            animationSpec = if (motionEnabled) {
                                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
                            } else tween(1),
                            label = "thumbArcBand"
                        )
                        val rippleProgress = remember { Animatable(1f) }
                        LaunchedEffect(activeIndex) {
                            if (motionEnabled) {
                                rippleProgress.snapTo(0f)
                                rippleProgress.animateTo(1f, tween(340))
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .systemGestureExclusion()
                                .height(92.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF171B22))
                                .then(dialAccessibleModifier)
                                .pointerInput(channels.size) {
                                    val stepPx = 42.dp.toPx()
                                    var accumPx = 0f
                                    var lastDetent = 0
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            accumPx = 0f
                                            lastDetent = 0
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            accumPx += dragAmount
                                            val detent = kotlin.math.floor((accumPx / stepPx).toDouble()).toInt()
                                            if (detent != lastDetent) {
                                                val delta = detent - lastDetent
                                                lastDetent = detent
                                                ScannerFeedback.fireDetentTick(context, latestSfxEnabled)
                                                latestOnStep(delta.coerceIn(-1, 1))
                                            }
                                        }
                                    )
                                }
                                .drawWithCache {
                                    val trackStroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                                    val bandStops = arrayOf(
                                        0.0f to Color(0xFF222834),
                                        0.25f to Color(0xFF2C3444),
                                        0.50f to palette.accent.copy(alpha = 0.42f),
                                        0.75f to Color(0xFF2C3444),
                                        1.0f to Color(0xFF222834)
                                    )
                                    val bandBrush = Brush.horizontalGradient(colorStops = bandStops)
                                    onDrawBehind {
                                        val cx = size.width / 2f
                                        val cy = size.height * 1.44f
                                        val radius = size.height * 1.10f

                                        // Rotating 5-stop frequency band
                                        drawArc(
                                            brush = bandBrush,
                                            startAngle = 210f,
                                            sweepAngle = 120f,
                                            useCenter = false,
                                            topLeft = Offset(cx - radius, cy - radius),
                                            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                                            style = trackStroke
                                        )

                                        val count = channels.size.coerceAtLeast(1)
                                        val spacingDeg = 18f
                                        for (i in 0 until count) {
                                            val deg = -90f + (i - bandOffset) * spacingDeg
                                            if (deg !in -152f..-28f) continue
                                            val rad = deg * (PI / 180.0)
                                            val isCur = i == activeIndex
                                            val r0 = radius - 10.dp.toPx()
                                            val r1 = radius + if (isCur) 8.dp.toPx() else 3.dp.toPx()
                                            val p0 = Offset(cx + (r0 * cos(rad)).toFloat(), cy + (r0 * sin(rad)).toFloat())
                                            val p1 = Offset(cx + (r1 * cos(rad)).toFloat(), cy + (r1 * sin(rad)).toFloat())
                                            drawLine(
                                                color = if (isCur) palette.accent else Color(0xFF596273),
                                                start = p0,
                                                end = p1,
                                                strokeWidth = if (isCur) 3.5.dp.toPx() else 2.dp.toPx(),
                                                cap = StrokeCap.Round
                                            )
                                        }

                                        // Fixed 12 o'clock needle + station lock dot ripple
                                        val topY = cy - radius
                                        drawLine(
                                            color = palette.accent,
                                            start = Offset(cx, topY - 12.dp.toPx()),
                                            end = Offset(cx, topY + 12.dp.toPx()),
                                            strokeWidth = 3.dp.toPx(),
                                            cap = StrokeCap.Round
                                        )
                                        if (rippleProgress.value < 0.99f) {
                                            drawCircle(
                                                color = palette.accent.copy(alpha = (1f - rippleProgress.value) * 0.45f),
                                                radius = 6.dp.toPx() + rippleProgress.value * 16.dp.toPx(),
                                                center = Offset(cx, topY)
                                            )
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Swipe flywheel to tune",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF9CA3B2),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                            )
                        }
                    }

                    ScannerLayout.JOG -> {
                        var jogScrollPx by remember { mutableFloatStateOf(0f) }
                        var jogDir by remember { mutableIntStateOf(0) }
                        val animatedJogShift by animateFloatAsState(
                            targetValue = jogScrollPx,
                            animationSpec = if (motionEnabled) spring(stiffness = Spring.StiffnessMedium) else tween(1),
                            label = "jogCylinderShift"
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .systemGestureExclusion()
                                .height(58.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1B1F27))
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                                .then(dialAccessibleModifier)
                                .pointerInput(channels.size) {
                                    val stepPx = 38.dp.toPx()
                                    var accumPx = 0f
                                    var lastDetent = 0
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            accumPx = 0f
                                            lastDetent = 0
                                        },
                                        onDragEnd = { jogDir = 0 },
                                        onDragCancel = { jogDir = 0 },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            accumPx += dragAmount
                                            jogScrollPx += dragAmount
                                            jogDir = if (dragAmount >= 0f) 1 else -1
                                            val detent = kotlin.math.floor((accumPx / stepPx).toDouble()).toInt()
                                            if (detent != lastDetent) {
                                                val delta = detent - lastDetent
                                                lastDetent = detent
                                                ScannerFeedback.fireDetentTick(context, latestSfxEnabled)
                                                latestOnStep(delta.coerceIn(-1, 1))
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val step = 9.dp.toPx()
                                val phase = ((animatedJogShift % step) + step) % step
                                var x = 8.dp.toPx() + phase
                                while (x < size.width - 8.dp.toPx()) {
                                    val offsetFromCenter = (x - size.width / 2f) / (size.width / 2f)
                                    val distCenter = kotlin.math.abs(offsetFromCenter)
                                    val dirGlow = (jogDir != 0 && ((jogDir > 0 && offsetFromCenter > 0f) || (jogDir < 0 && offsetFromCenter < 0f)))
                                    val alpha = (1f - distCenter * 0.65f).coerceIn(0.18f, 0.95f)
                                    val tickColor = when {
                                        distCenter < 0.045f -> palette.accent
                                        dirGlow && distCenter < 0.35f -> palette.accent.copy(alpha = 0.55f)
                                        else -> Color(0xFF454E5E).copy(alpha = alpha)
                                    }
                                    drawLine(
                                        color = tickColor,
                                        start = Offset(x, 10.dp.toPx()),
                                        end = Offset(x, size.height - 10.dp.toPx()),
                                        strokeWidth = if (distCenter < 0.045f) 3.dp.toPx() else 1.5.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                    x += step
                                }
                            }
                        }
                    }

                    ScannerLayout.MODERN -> {
                        // Zero retro bezel: compact expandable M3E Persistent Dock (chip rail -> 2-column grid)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LazyRow(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    itemsIndexed(channels, key = { _, ch -> "mod_${ch.source.raw}" }) { idx, ch ->
                                        val isCur = idx == activeIndex
                                        val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isCur) chPal.container else MaterialTheme.colorScheme.surfaceContainer,
                                            modifier = Modifier
                                                .border(
                                                    width = if (isCur) 1.5.dp else 1.dp,
                                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                                    shape = RoundedCornerShape(12.dp)
                                                )
                                                .clickable { onSelectIndex(idx) }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = ScannerIcons.resolve(ch.iconId),
                                                    contentDescription = null,
                                                    tint = if (isCur) chPal.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = ch.title,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { modernDockExpanded = !modernDockExpanded },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (modernDockExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                                        contentDescription = "Expand channels"
                                    )
                                }
                            }

                            if (modernDockExpanded) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(148.dp)
                                ) {
                                    gridItemsIndexed(channels, key = { _, ch -> "grid_${ch.source.raw}" }) { idx, ch ->
                                        val isCur = idx == activeIndex
                                        val chPal = ScannerPalette.deriveForTheme(ch.accentColor)
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isCur) chPal.container else MaterialTheme.colorScheme.surfaceContainer,
                                            modifier = Modifier
                                                .border(
                                                    width = if (isCur) 1.5.dp else 1.dp,
                                                    color = if (isCur) chPal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                                    shape = RoundedCornerShape(14.dp)
                                                )
                                                .clickable {
                                                    onSelectIndex(idx)
                                                    modernDockExpanded = false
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

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.accent.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        if (isActivelyPlaying && motionEnabled) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.Bottom,
                                modifier = Modifier.height(12.dp)
                            ) {
                                listOf(eqBar1, eqBar2, eqBar3).forEach { frac ->
                                    Box(
                                        modifier = Modifier
                                            .width(2.5.dp)
                                            .height((11f * frac).dp)
                                            .clip(CircleShape)
                                            .background(palette.accent)
                                    )
                                }
                            }
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent
                        )
                    }
                }

                activeChannel.stationDetails?.let { st ->
                    Row {
                        IconButton(onClick = { onShareStation(st) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share station", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onEditStation(st) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit station", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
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
                        .size(72.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .then(artSharedMod),
                    model = displayArt,
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Crop,
                    targetSizePx = 200
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleSharedMod
                    )
                    val podOrigin = if (isThisChannelLoadedInPlayer) playerVm.metadataOrigin else leadBundle?.episode?.origin
                    Text(
                        text = displayShow,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = !podOrigin.isNullOrBlank()) {
                            podOrigin?.let(onClickPodcast)
                        }
                    )
                }
            }

            // Live playback progress bar
            if (isThisChannelLoadedInPlayer && playerVm.currentDuration > 0L) {
                val progressFrac = (playerVm.currentPosition.toFloat() / playerVm.currentDuration.toFloat()).coerceIn(0f, 1f)
                val scrubSharedMod = if (sharedScope != null) {
                    with(sharedScope) {
                        Modifier.sharedElementWithCallerManagedVisibility(
                            sharedContentState = rememberSharedContentState("player_scrub_bar"),
                            visible = !nowPlayingVisible,
                            boundsTransform = boundsTransform
                        )
                    }
                } else Modifier
                LinearProgressIndicator(
                    progress = { progressFrac },
                    color = palette.accent,
                    trackColor = palette.container,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .then(scrubSharedMod)
                )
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
                                color = palette.container
                            ) {
                                Text(
                                    text = pill,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Primary Controls: Play/Pause + Inline "Skip ep ⏭" on Stations AND Playlists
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
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isActivelyPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isActivelyPlaying) "Pause" else "Tune in")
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
                        }
                    ) {
                        Text("Skip ep")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Skip episode in this channel", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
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
    onDismissWaitHint: (String) -> Unit,
    onOpenFullLineup: () -> Unit,
    onClickEpisode: (PodcastEpisodeModel) -> Unit
) {
    val upcomingRows: List<Triple<PodcastEpisodeBundle, String?, Boolean>> = when (activeChannel.source) {
        is ActivePlaybackSource.Station -> focusedLineup?.primaryItems
            ?.filter { it.bundle.episode.id != currentEpisodeId }
            ?.take(3)
            ?.map { Triple(it.bundle, it.freshBadge ?: it.waitHint, it.waitHint != null) }
            .orEmpty()
        is ActivePlaybackSource.Playlist -> playlistPreview
            .filter { it.episode.id != currentEpisodeId }
            .take(3)
            .map { Triple(it, null, false) }
        is ActivePlaybackSource.UpNext -> upNextPreview
            .filter { it.episode.id != currentEpisodeId }
            .take(3)
            .map { Triple(it, null, false) }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenFullLineup),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Coming up next",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Full lineup ⌃",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent
                )
            }

            if (upcomingRows.isEmpty()) {
                Text(
                    text = "No more episodes queued behind the current one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                upcomingRows.forEach { (bundle, badge, hasWaitHint) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onClickEpisode(bundle.episode) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ShimmerAsyncImage(
                            modifier = Modifier
                                .size(40.dp)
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
