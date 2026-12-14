@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package app.hushpod.ui.scanner

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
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
    val listEditState = remember { ListEditBottomSheetState() }

    LaunchedEffect(stations, scannerLists, showPlaylists, seenTimestamps, activeSourceRaw, playerVm.metadataEpisodeId, playerVm.queue.toList()) {
        withContext(Dispatchers.IO) {
            channels = PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepository)
            val currentChannel = channels.firstOrNull { it.source.raw == activeSourceRaw } ?: channels.firstOrNull()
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
                        val epMap = HashMap<String, List<PodcastEpisodeBundle>>(needed.size)
                        for (origin in needed) {
                            epMap[origin] = db.podcastEpisodes().get(origin, limit = 60, offset = 0)
                        }
                        val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.first()
                        focusedLineup = StationSelectionEngine.buildLineup(
                            details = details,
                            subscribedPodcasts = pods,
                            episodesByOrigin = epMap,
                            effectiveSpeedForPodcast = { details.station.speed ?: globalSpeed },
                            continuationLimit = 4
                        )
                    }
                }
                is ActivePlaybackSource.Playlist -> {
                    focusedLineup = null
                    playlistPreview = db.listItems().getAllSync(src.listId)
                        .mapNotNull { li -> li.episode?.let { db.podcastEpisodes().getSyncNullable(it.id) } }
                        .filter { it.playState?.played != true }
                        .take(5)
                }
                else -> {
                    focusedLineup = null
                    val qIds = db.playbackQueue().getQueueSync().map { it.episodeId }
                    val byId = if (qIds.isEmpty()) emptyMap() else db.podcastEpisodes().getByIds(qIds).associateBy { it.episode.id }
                    upNextPreview = qIds.mapNotNull { byId[it] }.take(5)
                }
            }
        }
    }

    val activeChannelIndex = remember(channels, activeSourceRaw) {
        channels.indexOfFirst { it.source.raw == activeSourceRaw }.takeIf { it >= 0 } ?: 0
    }
    val activeChannel = channels.getOrNull(activeChannelIndex)
    val palette = remember(activeChannel?.accentColor) {
        ScannerPalette.derive(activeChannel?.accentColor ?: "#D0BCFF")
    }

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
                                    scope.launch {
                                        settingsRepository.scanner.setScannerEnabled(false)
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Scanner turned off. Re-enable anytime in Settings.",
                                            actionLabel = "Undo"
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            settingsRepository.scanner.setScannerEnabled(true)
                                        } else {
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
        LazyColumn(
            modifier = Modifier
                .padding(inset)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Starter onboarding card when user has 0 stations yet
            if (stations.isEmpty()) {
                item {
                    StarterStationsBanner(
                        onPickStarter = { templateId ->
                            scope.launch {
                                val created = withContext(Dispatchers.IO) {
                                    val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
                                    val pods = db.podcasts().allSync().filter { it.origin in subOrigins }
                                    val epMap = pods.associate { p ->
                                        p.origin to db.podcastEpisodes().get(p.origin, limit = 25, offset = 0)
                                    }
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

            // 2. Preset Bank Row (`Up Next` slot 0 + `01..NN` stations + enabled playlists + `+ New`)
            if (channels.isNotEmpty()) {
                item {
                    PresetBankRow(
                        channels = channels,
                        activeIndex = activeChannelIndex,
                        onSelect = { idx ->
                            selectChannelAtIndex(idx, dirHint = if (idx >= activeChannelIndex) 1 else -1)
                        },
                        onAddStation = { showNewStationWizard = true }
                    )
                }
            }

            // 3. Recessed VFD Readout & Tactile Dial (`THUMB_ARC` | `JOG` | `MODERN`)
            if (channels.isNotEmpty() && activeChannel != null) {
                item {
                    TactileTunerDeck(
                        channels = channels,
                        activeIndex = activeChannelIndex,
                        activeChannel = activeChannel,
                        palette = palette,
                        layout = scannerLayout,
                        motionEnabled = motionEnabled,
                        sfxEnabled = sfxEnabled,
                        onStep = { delta -> stepChannel(delta) },
                        onSelectIndex = { idx ->
                            selectChannelAtIndex(idx, dirHint = if (idx >= activeChannelIndex) 1 else -1)
                        }
                    )
                }
            }

            // 4. Editorial On Air Hero Card
            if (activeChannel != null) {
                item {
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
                                palette = animPalette,
                                playerVm = playerVm,
                                focusedLineup = focusedLineup,
                                upNextPreview = upNextPreview,
                                playlistPreview = playlistPreview,
                                isCheckingAudio = !waitingEpisodeId.isNullOrBlank() && waitingEpisodeId == playerVm.metadataEpisodeId,
                                onEditStation = { details -> editingStation = details },
                                onShareStation = { details -> sharingStation = details },
                                onOpenEpisode = onClickEpisode,
                                onClickPodcast = onClickPodcast
                            )
                        }
                    } else {
                        OnAirEditorialCard(
                            activeChannel = activeChannel,
                            palette = palette,
                            playerVm = playerVm,
                            focusedLineup = focusedLineup,
                            upNextPreview = upNextPreview,
                            playlistPreview = playlistPreview,
                            isCheckingAudio = !waitingEpisodeId.isNullOrBlank() && waitingEpisodeId == playerVm.metadataEpisodeId,
                            onEditStation = { details -> editingStation = details },
                            onShareStation = { details -> sharingStation = details },
                            onOpenEpisode = onClickEpisode,
                            onClickPodcast = onClickPodcast
                        )
                    }
                }

                // 5. Coming Up Next 3-Row Preview Card
                item {
                    ComingUpNextPreviewCard(
                        activeChannel = activeChannel,
                        palette = palette,
                        focusedLineup = focusedLineup,
                        upNextPreview = upNextPreview,
                        playlistPreview = playlistPreview,
                        currentEpisodeId = playerVm.metadataEpisodeId,
                        onOpenFullLineup = { showLineupSheet = true },
                        onClickEpisode = onClickEpisode
                    )
                }
            }

            item {
                FloatingMediaPlayerSpacer(additionalHeight = 16.dp)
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
    onAddStation: () -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        itemsIndexed(channels, key = { _, ch -> ch.source.raw }) { idx, ch ->
            val selected = idx == activeIndex
            val pal = ScannerPalette.derive(ch.accentColor)
            val corner = if (selected) 12.dp else 16.dp
            val slotTag = if (idx == 0) "Q" else String.format(java.util.Locale.US, "%02d", idx)

            Surface(
                shape = RoundedCornerShape(corner),
                color = if (selected) pal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = if (selected) 1.dp else 3.dp,
                modifier = Modifier
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) pal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(corner)
                    )
                    .clickable { onSelect(idx) }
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
        item {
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
    onStep: (Int) -> Unit,
    onSelectIndex: (Int) -> Unit
) {
    val context = LocalContext.current
    val stationCount = (channels.size - 1).coerceAtLeast(0)
    val chReadout = "CH $activeIndex/$stationCount"
    var dragAccumPx by remember(activeIndex) { mutableFloatStateOf(0f) }

    // TalkBack adjustable slider semantics so swipe-up/down steps channels cleanly!
    val accessibleModifier = Modifier.semantics {
        contentDescription = "Station tuner, ${activeChannel.title}, channel $activeIndex of $stationCount"
        progressBarRangeInfo = ProgressBarRangeInfo(
            current = activeIndex.toFloat(),
            range = 0f..(channels.lastIndex.coerceAtLeast(0)).toFloat(),
            steps = (channels.size - 2).coerceAtLeast(0)
        )
        setProgress { target ->
            val idx = target.roundToInt().coerceIn(0, channels.lastIndex.coerceAtLeast(0))
            if (idx != activeIndex) {
                onSelectIndex(idx)
                true
            } else false
        }
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFF12151B),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.accent.copy(alpha = 0.26f), RoundedCornerShape(24.dp))
            .then(accessibleModifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Recessed Dark-Glass VFD Readout Bar + Rounded Nudge Buttons (◂ / ▸)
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
                        containerColor = Color(0xFF1E232B),
                        contentColor = Color(0xFFE6E8EE)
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
                            Brush.verticalGradient(
                                listOf(Color(0xFF090C11), Color(0xFF111620))
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = chReadout,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent
                            )
                            Text(
                                text = activeChannel.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFE6E8EE),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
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
                    }
                }

                FilledTonalIconButton(
                    onClick = { onStep(1) },
                    enabled = channels.size > 1,
                    shape = RoundedCornerShape(14.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color(0xFF1E232B),
                        contentColor = Color(0xFFE6E8EE)
                    ),
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next channel")
                }
            }

            // Layout-specific physical control (gesture-inset safe)
            when (layout) {
                ScannerLayout.THUMB_ARC -> {
                    val targetAngle by animateFloatAsState(
                        targetValue = if (channels.size <= 1) 0f
                        else -75f + (150f * activeIndex.toFloat() / channels.lastIndex.toFloat()),
                        animationSpec = if (motionEnabled) tween(260) else tween(1),
                        label = "thumbArcAngle"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.systemGestures)
                            .height(92.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF171B22))
                            .pointerInput(channels.size, activeIndex, sfxEnabled) {
                                val stepThresholdPx = 42.dp.toPx()
                                detectHorizontalDragGestures(
                                    onDragStart = { dragAccumPx = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        dragAccumPx += dragAmount
                                        if (kotlin.math.abs(dragAccumPx) >= stepThresholdPx * 0.5f) {
                                            ScannerFeedback.fireDetentTick(context, sfxEnabled)
                                        }
                                        if (dragAccumPx >= stepThresholdPx) {
                                            dragAccumPx = 0f
                                            onStep(1)
                                        } else if (dragAccumPx <= -stepThresholdPx) {
                                            dragAccumPx = 0f
                                            onStep(-1)
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val cy = size.height * 1.42f
                            val radius = size.height * 1.08f
                            drawArc(
                                color = Color(0xFF2B313C),
                                startAngle = 210f,
                                sweepAngle = 120f,
                                useCenter = false,
                                topLeft = Offset(cx - radius, cy - radius),
                                size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                                style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                            )
                            val count = channels.size.coerceAtLeast(1)
                            for (i in 0 until count) {
                                val deg = if (count == 1) -90f else -145f + (110f * i / (count - 1).toFloat())
                                val rad = deg * (PI / 180.0)
                                val r0 = radius - 10.dp.toPx()
                                val r1 = radius + if (i == activeIndex) 8.dp.toPx() else 3.dp.toPx()
                                val p0 = Offset(cx + (r0 * cos(rad)).toFloat(), cy + (r0 * sin(rad)).toFloat())
                                val p1 = Offset(cx + (r1 * cos(rad)).toFloat(), cy + (r1 * sin(rad)).toFloat())
                                drawLine(
                                    color = if (i == activeIndex) palette.accent else Color(0xFF596273),
                                    start = p0,
                                    end = p1,
                                    strokeWidth = if (i == activeIndex) 3.5.dp.toPx() else 2.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                            // Flywheel indicator needle
                            val needleDeg = -90f + targetAngle * 0.72f
                            val needleRad = needleDeg * (PI / 180.0)
                            val needleEnd = Offset(
                                cx + ((radius - 4.dp.toPx()) * cos(needleRad)).toFloat(),
                                cy + ((radius - 4.dp.toPx()) * sin(needleRad)).toFloat()
                            )
                            drawLine(
                                color = palette.accent,
                                start = Offset(cx, cy - radius * 0.45f),
                                end = needleEnd,
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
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
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.systemGestures)
                            .height(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF1B1F27))
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                            .pointerInput(channels.size, activeIndex, sfxEnabled) {
                                val stepThresholdPx = 38.dp.toPx()
                                detectHorizontalDragGestures(
                                    onDragStart = { dragAccumPx = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        dragAccumPx += dragAmount
                                        if (kotlin.math.abs(dragAccumPx) >= stepThresholdPx * 0.5f) {
                                            ScannerFeedback.fireDetentTick(context, sfxEnabled)
                                        }
                                        if (dragAccumPx >= stepThresholdPx) {
                                            dragAccumPx = 0f
                                            onStep(1)
                                        } else if (dragAccumPx <= -stepThresholdPx) {
                                            dragAccumPx = 0f
                                            onStep(-1)
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val step = 8.dp.toPx()
                            var x = 10.dp.toPx()
                            while (x < size.width - 10.dp.toPx()) {
                                val distCenter = kotlin.math.abs(x - size.width / 2f) / (size.width / 2f)
                                val alpha = (1f - distCenter * 0.7f).coerceIn(0.15f, 0.9f)
                                drawLine(
                                    color = if (distCenter < 0.04f) palette.accent else Color(0xFF454E5E).copy(alpha = alpha),
                                    start = Offset(x, 10.dp.toPx()),
                                    end = Offset(x, size.height - 10.dp.toPx()),
                                    strokeWidth = if (distCenter < 0.04f) 3.dp.toPx() else 1.5.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                                x += step
                            }
                        }
                    }
                }

                ScannerLayout.MODERN -> {
                    // Clean M3E indicator bar without skeuomorphic wheel
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        channels.forEachIndexed { idx, _ ->
                            val isCur = idx == activeIndex
                            Box(
                                modifier = Modifier
                                    .height(6.dp)
                                    .width(if (isCur) 24.dp else 8.dp)
                                    .clip(CircleShape)
                                    .background(if (isCur) palette.accent else Color(0xFF333A46))
                                    .clickable { onSelectIndex(idx) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnAirEditorialCard(
    activeChannel: DialChannelDescriptor,
    palette: app.hushpod.scanner.TonalStationPalette,
    playerVm: MediaPlayerViewModel,
    focusedLineup: StationLineupResult?,
    upNextPreview: List<PodcastEpisodeBundle>,
    playlistPreview: List<PodcastEpisodeBundle>,
    isCheckingAudio: Boolean,
    onEditStation: (StationWithDetails) -> Unit,
    onShareStation: (StationWithDetails) -> Unit,
    onOpenEpisode: (PodcastEpisodeModel) -> Unit,
    onClickPodcast: (String) -> Unit = {}
) {
    val resolvedPolicy by HushCastEngineBridge.resolvedAudioPolicyFlow.collectAsState()
    val leadStationItem = focusedLineup?.primaryItems?.firstOrNull()
    val leadBundle = when (activeChannel.source) {
        is ActivePlaybackSource.Station -> leadStationItem?.bundle
        is ActivePlaybackSource.Playlist -> playlistPreview.firstOrNull()
        is ActivePlaybackSource.UpNext -> upNextPreview.firstOrNull()
    }

    val isThisChannelLoadedInPlayer = !playerVm.metadataEpisodeId.isNullOrBlank()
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

    val statusText = when {
        isCheckingAudio -> "On air · Checking audio…"
        activeChannel.source is ActivePlaybackSource.UpNext -> "Manual queue · ${activeChannel.badgeCountText} queued"
        activeChannel.source is ActivePlaybackSource.Playlist -> "Playlist · ${activeChannel.badgeCountText} items"
        resolvedPolicy?.isAnyProtectionActive == false -> "On air · Original audio"
        resolvedPolicy?.wordMutingEnabled == true -> "On air · Clean & ready"
        resolvedPolicy?.adPolicy == AdPolicyMode.AUTO_SKIP -> "On air · Sponsors skipped"
        else -> "On air · Ready"
    }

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
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent
                    )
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
                    .clickable(enabled = leadBundle != null) {
                        leadBundle?.episode?.let(onOpenEpisode)
                    }
            ) {
                ShimmerAsyncImage(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(16.dp)),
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
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = displayShow,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = !playerVm.metadataOrigin.isNullOrBlank()) {
                            playerVm.metadataOrigin?.let(onClickPodcast)
                        }
                    )
                }
            }

            // Active Policy Pills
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
                    if (st.speed != null && st.speed > 0f) add("${st.speed}×")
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

            // Primary Controls: Play/Pause + Inline "Skip ep ⏭" when on a station
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (playerVm.isPlaying) {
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
                        imageVector = if (playerVm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (playerVm.isPlaying) "Pause" else "Tune in")
                }

                if (activeChannel.source is ActivePlaybackSource.Station && (isThisChannelLoadedInPlayer || leadBundle != null)) {
                    FilledTonalButton(
                        onClick = { playerVm.dismissCurrentStationEpisode() }
                    ) {
                        Text("Skip ep")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Skip episode in this station", modifier = Modifier.size(18.dp))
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
    onOpenFullLineup: () -> Unit,
    onClickEpisode: (PodcastEpisodeModel) -> Unit
) {
    val upcomingBundles: List<Pair<PodcastEpisodeBundle, String?>> = when (activeChannel.source) {
        is ActivePlaybackSource.Station -> focusedLineup?.primaryItems
            ?.filter { it.bundle.episode.id != currentEpisodeId }
            ?.take(3)
            ?.map { it.bundle to (it.freshBadge ?: it.waitHint) }
            .orEmpty()
        is ActivePlaybackSource.Playlist -> playlistPreview
            .filter { it.episode.id != currentEpisodeId }
            .take(3)
            .map { it to null }
        is ActivePlaybackSource.UpNext -> upNextPreview
            .filter { it.episode.id != currentEpisodeId }
            .take(3)
            .map { it to null }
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
                    text = "Full lineup ›",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent
                )
            }

            if (upcomingBundles.isEmpty()) {
                Text(
                    text = "No more episodes queued behind the current one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                upcomingBundles.forEach { (bundle, badge) ->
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
                    }
                }
            }
        }
    }
}
