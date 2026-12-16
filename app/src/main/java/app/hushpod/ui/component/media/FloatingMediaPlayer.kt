package app.hushpod.ui.component.media

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.ListModel
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.scanner.ScannerPalette
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.scanner.ScannerFeedback
import app.hushpod.ui.scanner.ScannerIcons
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

val LocalFloatingMediaPlayerShown = compositionLocalOf { false }
val LocalFloatingMediaPlayerHeight = compositionLocalOf { 0.dp }

val FloatingMediaPlayerHeight = 72.dp
val FloatingMediaPlayerStationRailHeight = 49.dp

/**
 * The space the mini player takes at the bottom of lists, snackbars and FABs, for its show/hide
 * animation [progress] (0 = hidden, 1 = shown).
 *
 * The animation uses the expressive spatial spring, which overshoots: below 0 when the player
 * hides (e.g. while the full player opens) and above 1 when it shows.  This value ends up in
 * `Modifier.padding`, which throws on a negative value, so it is clamped here.  1.0.35 crashed
 * every time the full player opened because it wasn't.
 */
fun floatingMediaPlayerInset(progress: Float, withStationRail: Boolean = false): Dp {
    val totalHeight = FloatingMediaPlayerHeight +
        (if (withStationRail) FloatingMediaPlayerStationRailHeight else 0.dp) +
        8.dp
    return totalHeight * progress.coerceIn(0f, 1f)
}

val FloatingMediaPlayerMaxWidth = 380.dp
val FloatingMediaPlayerBreakpoint = 600.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloatingMediaPlayer(
    hide: Boolean = false,
    showMediaPlayerBottomSheet: Boolean = false,
    onMediaPlayerShownChange: (shown: Boolean) -> Unit,
    onStationRailShownChange: (shown: Boolean) -> Unit = {},
    onOpenQueue: (() -> Unit)? = null,
    onOpenScanner: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val vm = viewModel<MediaPlayerViewModel>()
    val context = androidx.compose.ui.platform.LocalContext.current
    val autoMuteDb = remember(context) { app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context) }
    val episodeId = vm.metadataEpisodeId ?: ""
    val resolvedPolicy by HushCastEngineBridge.resolvedAudioPolicyFlow.collectAsState()
    val rawMuteEntities = remember(episodeId) {
        autoMuteDb.dao().observeMuteSegmentsByEpisode(episodeId)
    }.collectAsState(initial = emptyList())
    // F7: read off the main thread as a flow (this was a SharedPreferences read in composition on
    // every episode change).
    val prefsFilterSettings by remember(context, episodeId) {
        app.hushpod.automute.engine.HushCastPrefs.effectiveFilterSettingsFlow(context.applicationContext, episodeId)
    }.collectAsState(initial = null)
    val activeFilterSettings = resolvedPolicy?.filterSettings ?: prefsFilterSettings
    val muteEntities = remember(rawMuteEntities.value, activeFilterSettings) {
        mutableStateOf(
            activeFilterSettings?.let { settings ->
                rawMuteEntities.value.filter { seg ->
                    app.hushpod.automute.matcher.BuiltInFilters.isRuleActiveFor(seg.ruleId, settings)
                }
            } ?: emptyList()
        )
    }
    val adEntities = remember(episodeId) {
        autoMuteDb.dao().observeAdSegmentsByEpisode(episodeId)
    }.collectAsState(initial = emptyList())

    val enableArtworkColors = settingsRepository.appearance.enableArtworkColors.collectAsState(true)
    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    val showPlaylistsOnScanner by settingsRepository.scanner.showPlaylistsOnScanner.collectAsState(initial = true)
    val sfxEnabled by settingsRepository.scanner.sfxEnabled.collectAsState(initial = true)
    val hapticsEnabled by settingsRepository.scanner.hapticsEnabled.collectAsState(initial = true)
    val loopAround by settingsRepository.scanner.loopAroundEnabled.collectAsState(initial = true)
    val globalSpeed by settingsRepository.behavior.playerPlaybackSpeed.collectAsState(initial = 1.0f)
    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val activeSource = remember(activeSourceRaw) { PlaybackStatePrefs.parseSource(activeSourceRaw) }
    val waitingEpisodeId by HushCastEngineBridge.waitingForFilteringEpisodeId.collectAsState()
    val waitingFilteringError by HushCastEngineBridge.waitingForFilteringErrorFlow.collectAsState()
    val cleanAudioError = waitingFilteringError?.takeIf {
        !waitingEpisodeId.isNullOrBlank() && waitingEpisodeId == episodeId
    }

    val stations by remember(db, scannerEnabled) {
        if (scannerEnabled) db.stations().observeActiveStations()
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val scannerLists by remember(db, scannerEnabled, showPlaylistsOnScanner) {
        if (scannerEnabled && showPlaylistsOnScanner) db.lists().observeScannerLists()
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val activeStationDetails = remember(activeSource, stations) {
        (activeSource as? ActivePlaybackSource.Station)?.let { st ->
            stations.firstOrNull { it.station.id == st.stationId }
        }
    }
    // A playing playlist that isn't on the Scanner still shows its name (it read "Up Next").
    val activePlaylistId = (activeSource as? ActivePlaybackSource.Playlist)?.listId
    val playingPlaylist by remember(db, activePlaylistId) {
        observePlayingPlaylist(db, activePlaylistId)
    }.collectAsState(initial = null)
    val activePlaylistModel = remember(activePlaylistId, scannerLists, playingPlaylist) {
        activePlaylistId?.let { id ->
            scannerLists.firstOrNull { it.id == id } ?: playingPlaylist?.takeIf { it.id == id }
        }
    }
    val isGuestPlaylist = activePlaylistModel != null && scannerLists.none { it.id == activePlaylistModel.id }

    val totalDialChannels = 1 + stations.size + scannerLists.size + (if (isGuestPlaylist) 1 else 0)
    val activeChannelIndex = remember(activeSource, stations, scannerLists, isGuestPlaylist) {
        when (activeSource) {
            is ActivePlaybackSource.UpNext -> 0
            is ActivePlaybackSource.Station -> {
                val idx = stations.indexOfFirst { it.station.id == activeSource.stationId }
                if (idx >= 0) 1 + idx else 0
            }
            is ActivePlaybackSource.Playlist -> {
                val idx = scannerLists.indexOfFirst { it.id == activeSource.listId }
                when {
                    idx >= 0 -> 1 + stations.size + idx
                    isGuestPlaylist -> 1 + stations.size + scannerLists.size
                    else -> 0
                }
            }
        }
    }
    val canStepPrev = totalDialChannels > 1 && (loopAround || activeChannelIndex > 0)
    val canStepNext = totalDialChannels > 1 && (loopAround || activeChannelIndex < totalDialChannels - 1)
    val showStationRail = scannerEnabled && (
        activeSource !is ActivePlaybackSource.UpNext ||
            stations.isNotEmpty() ||
            scannerLists.isNotEmpty()
        )
    LaunchedEffect(showStationRail) {
        onStationRailShownChange(showStationRail)
    }

    val showMediaPlayer = remember { mutableStateOf(false) }
    LaunchedEffect(vm.isPlayerVisible, showMediaPlayerBottomSheet) {
        showMediaPlayer.value = vm.isPlayerVisible && !showMediaPlayerBottomSheet
        onMediaPlayerShownChange(showMediaPlayer.value)
    }

    val progressState = vm.getProgressState()

    BoxWithConstraints {
        val isWide = maxWidth > FloatingMediaPlayerBreakpoint
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = if (isWide) Alignment.BottomStart else Alignment.BottomEnd
        ) {
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            val motionScheme = MaterialTheme.motionScheme
            AnimatedVisibility(
                visible = showMediaPlayer.value && !hide,
                enter = fadeIn(animationSpec = motionScheme.defaultEffectsSpec()) +
                    scaleIn(initialScale = 0.94f, animationSpec = motionScheme.defaultSpatialSpec()) +
                    slideInVertically(animationSpec = motionScheme.defaultSpatialSpec()) { it },
                exit = fadeOut(animationSpec = motionScheme.fastEffectsSpec()) +
                    scaleOut(targetScale = 0.94f, animationSpec = motionScheme.defaultSpatialSpec()) +
                    slideOutVertically(animationSpec = motionScheme.defaultSpatialSpec()) { it }
            ) {
                app.hushpod.ui.dialog.bottomsheet.media.PlayerArtworkTheme(
                    enable = enableArtworkColors.value,
                    seedColor = vm.metadataImageSeedColor
                ) {
                    val cardShape = RoundedCornerShape(20.dp)
                    val cardHeight = FloatingMediaPlayerHeight +
                        (if (showStationRail) FloatingMediaPlayerStationRailHeight else 0.dp)
                    val widthModifier = if (isWide) {
                        Modifier
                            .padding(start = 16.dp)
                            .widthIn(min = 320.dp, max = FloatingMediaPlayerMaxWidth)
                    } else {
                        Modifier
                            .padding(start = 16.dp)
                            .fillMaxWidth()
                            .widthIn(max = 500.dp)
                    }
                    ElevatedCard(
                        modifier = widthModifier
                            .height(cardHeight)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, cardShape)
                            .pointerInput(Unit) {
                                val thresholdPx = 40.dp.toPx()
                                var totalDrag = 0f
                                var triggered = false
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        totalDrag = 0f
                                        triggered = false
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        if (triggered) return@detectVerticalDragGestures
                                        totalDrag += dragAmount
                                        if (totalDrag < -thresholdPx) {
                                            triggered = true
                                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                                            onClick()
                                        }
                                    }
                                )
                            },
                        shape = cardShape,
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        onClick = onClick
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            if (showStationRail) {
                                val isCheckingClean = !waitingEpisodeId.isNullOrBlank() &&
                                    waitingEpisodeId == episodeId &&
                                    cleanAudioError == null
                                // The channel's own colour, as on the dial.
                                val railPalette = ScannerPalette.deriveForTheme(
                                    app.hushpod.scanner.ChannelAccent.hexFor(activeStationDetails, activePlaylistModel)
                                )
                                // Contrast-checked accent for the icon on the tinted rail.
                                val railAccent = railPalette.accentText
                                val railIcon = when {
                                    activeStationDetails != null -> ScannerIcons.resolve(activeStationDetails.station.iconId)
                                    activePlaylistModel != null -> activePlaylistModel.systemList()?.icon
                                        ?: ScannerIcons.resolve(activePlaylistModel.iconId ?: "Headphones")
                                    else -> Icons.AutoMirrored.Rounded.PlaylistPlay
                                }
                                val favoritesLabel = stringResource(R.string.system_lists_favorites_label)
                                val railTitle = when {
                                    activeStationDetails != null -> activeStationDetails.station.name
                                    activePlaylistModel != null -> {
                                        if (activePlaylistModel.systemList() != null) favoritesLabel
                                        else activePlaylistModel.name
                                    }
                                    else -> stringResource(R.string.scanner_channel_up_next)
                                }
                                val railPolicySub = activeStationDetails?.station?.let { st ->
                                    app.hushpod.ui.scanner.stationPolicyBadgeLabels(
                                        station = st,
                                        globalSpeed = globalSpeed,
                                        includeHoldAndOffline = false
                                    ).joinToString(" · ")
                                }.orEmpty()
                                val railBg = railPalette.container.copy(alpha = 0.65f)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .background(railBg)
                                        .padding(start = 10.dp, end = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                if (onOpenScanner != null) onOpenScanner() else onClick()
                                            }
                                            .padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = railIcon,
                                            contentDescription = null,
                                            tint = railAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        val waitingForWifi by HushCastEngineBridge.waitingForWifiFlow.collectAsState()
                                        val displayRailLabel = when {
                                            cleanAudioError != null -> stringResource(R.string.scanner_rail_audio_check_failed, railTitle)
                                            isCheckingClean && waitingForWifi -> stringResource(R.string.scanner_rail_waiting_for_wifi, railTitle)
                                            isCheckingClean -> stringResource(R.string.scanner_rail_checking_audio, railTitle)
                                            railPolicySub.isNotEmpty() -> "$railTitle · $railPolicySub"
                                            else -> railTitle
                                        }
                                        Text(
                                            text = displayRailLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (cleanAudioError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable(enabled = canStepPrev) {
                                                    val prevIdx = if (activeChannelIndex > 0) activeChannelIndex - 1 else totalDialChannels - 1
                                                    ScannerFeedback.fireStationLock(context, sfxEnabled, prevIdx, hapticsEnabled)
                                                    vm.tuneAdjacentChannel(-1)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronLeft,
                                                contentDescription = stringResource(R.string.scanner_previous_channel),
                                                tint = if (canStepPrev) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable(enabled = canStepNext) {
                                                    val nextIdx = (activeChannelIndex + 1) % totalDialChannels.coerceAtLeast(1)
                                                    ScannerFeedback.fireStationLock(context, sfxEnabled, nextIdx, hapticsEnabled)
                                                    vm.tuneAdjacentChannel(+1)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = stringResource(R.string.scanner_next_channel),
                                                tint = if (canStepNext) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                )
                            }

                            Row(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val artworkScale by animateFloatAsState(
                                    targetValue = if (vm.isPlaying) 1f else 0.93f,
                                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                    label = "artworkScale"
                                )
                                val artworkCorner by animateDpAsState(
                                    targetValue = if (vm.isPlaying) 12.dp else 9.dp,
                                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                    label = "artworkCorner"
                                )
                                val isCheckingClean = !waitingEpisodeId.isNullOrBlank() &&
                                    waitingEpisodeId == episodeId &&
                                    cleanAudioError == null
                                val isActivelyBuffering =
                                    (vm.playbackState == androidx.media3.common.Player.STATE_BUFFERING && vm.playWhenReady) ||
                                        isCheckingClean
                                var showBufferingOverlay by remember { mutableStateOf(false) }
                                LaunchedEffect(isActivelyBuffering) {
                                    if (isActivelyBuffering) {
                                        kotlinx.coroutines.delay(300L)
                                        showBufferingOverlay = true
                                    } else {
                                        showBufferingOverlay = false
                                    }
                                }
                                Box(
                                    modifier = Modifier.size(48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AnimatedContent(
                                        targetState = vm.mediaMetadata,
                                        transitionSpec = {
                                            (fadeIn(animationSpec = motionScheme.fastEffectsSpec()) +
                                                scaleIn(initialScale = 0.9f, animationSpec = motionScheme.fastSpatialSpec()))
                                                .togetherWith(
                                                    fadeOut(animationSpec = motionScheme.fastEffectsSpec()) +
                                                        scaleOut(targetScale = 0.9f, animationSpec = motionScheme.fastSpatialSpec())
                                                )
                                        },
                                        label = "artworkMetadata"
                                    ) { mediaMetadata ->
                                        ShimmerAsyncImage(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .graphicsLayer {
                                                    scaleX = artworkScale
                                                    scaleY = artworkScale
                                                }
                                                .clip(RoundedCornerShape(artworkCorner)),
                                            model = mediaMetadata?.artworkUri,
                                            contentDescription = mediaMetadata?.title?.toString(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    if (showBufferingOverlay) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .clip(RoundedCornerShape(artworkCorner))
                                                .background(Color.Black.copy(alpha = 0.35f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ContainedLoadingIndicator(Modifier.size(28.dp))
                                        }
                                    }
                                }

                                val effectiveError = vm.playerError ?: cleanAudioError?.let { stringResource(R.string.scanner_audio_check_failed_detail, it) }
                                if (effectiveError != null) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = effectiveError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                if (vm.playerError != null) {
                                                    vm.retry()
                                                } else if (episodeId.isNotBlank()) {
                                                    HushCastEngineBridge.waitingForFilteringErrorFlow.value = null
                                                    scope.launch {
                                                        val outcome = app.hushpod.ui.hushcast.HushCastAnalyze.retryHeldCheck(
                                                            context = context,
                                                            db = db,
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
                                                }
                                            },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(stringResource(R.string.scanner_action_retry))
                                        }
                                    }
                                } else {

                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val spinSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                                    // Skip Back — M3E tonal icon button with built-in shape morph, scale kick & rotational kick
                                    val backSpin = remember { Animatable(0f) }
                                    val backScale = remember { Animatable(1f) }
                                    FilledTonalIconButton(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .graphicsLayer {
                                                rotationZ = backSpin.value
                                                scaleX = backScale.value
                                                scaleY = backScale.value
                                            },
                                        shapes = IconButtonDefaults.shapes(),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                        ),
                                        onClick = {
                                            vm.seekBack()
                                            scope.launch {
                                                backSpin.snapTo(-24f)
                                                backSpin.animateTo(0f, animationSpec = spinSpec)
                                            }
                                            scope.launch {
                                                backScale.snapTo(0.84f)
                                                backScale.animateTo(1f, animationSpec = spinSpec)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            modifier = Modifier.size(22.dp),
                                            imageVector = when(vm.seekBackIncrement) {
                                                5000L -> Icons.Rounded.Replay5
                                                10000L -> Icons.Rounded.Replay10
                                                30000L -> Icons.Rounded.Replay30
                                                else -> Icons.Rounded.Replay
                                            },
                                            contentDescription = "Skip back"
                                        )
                                    }

                                    // Play/Pause — M3E shape-morphing FilledIconToggleButton with bouncy spring kick
                                    val playScale = remember { Animatable(1f) }
                                    FilledIconToggleButton(
                                        modifier = Modifier
                                            .size(width = 52.dp, height = 48.dp)
                                            .graphicsLayer {
                                                scaleX = playScale.value
                                                scaleY = playScale.value
                                            },
                                        shapes = IconButtonDefaults.toggleableShapes(),
                                        colors = IconButtonDefaults.filledIconToggleButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedContainerColor = MaterialTheme.colorScheme.primary,
                                            checkedContentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        checked = vm.isPlaying,
                                        onCheckedChange = {
                                            if(vm.isPlaying) {
                                                vm.pause()
                                            } else {
                                                vm.play()
                                            }
                                            scope.launch {
                                                playScale.snapTo(0.86f)
                                                playScale.animateTo(1f, animationSpec = spinSpec)
                                            }
                                        }
                                    ) {
                                        AnimatedContent(
                                            targetState = vm.isPlaying,
                                            transitionSpec = {
                                                (scaleIn(initialScale = 0.65f, animationSpec = motionScheme.fastSpatialSpec()) +
                                                    fadeIn(animationSpec = motionScheme.fastEffectsSpec()))
                                                    .togetherWith(
                                                        scaleOut(targetScale = 0.65f, animationSpec = motionScheme.fastSpatialSpec()) +
                                                            fadeOut(animationSpec = motionScheme.fastEffectsSpec())
                                                    )
                                            },
                                            label = "playPauseIcon"
                                        ) { playing ->
                                            Icon(
                                                modifier = Modifier.size(26.dp),
                                                imageVector = when(playing) {
                                                    true -> Icons.Rounded.Pause
                                                    false -> Icons.Rounded.PlayArrow
                                                },
                                                contentDescription = if (playing) "Pause" else "Play"
                                            )
                                        }
                                    }

                                    // Skip Forward — M3E tonal icon button with built-in shape morph, scale kick & rotational kick
                                    val fwdSpin = remember { Animatable(0f) }
                                    val fwdScale = remember { Animatable(1f) }
                                    FilledTonalIconButton(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .graphicsLayer {
                                                rotationZ = fwdSpin.value
                                                scaleX = fwdScale.value
                                                scaleY = fwdScale.value
                                            },
                                        shapes = IconButtonDefaults.shapes(),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                        ),
                                        onClick = {
                                            vm.seekForward()
                                            scope.launch {
                                                fwdSpin.snapTo(24f)
                                                fwdSpin.animateTo(0f, animationSpec = spinSpec)
                                            }
                                            scope.launch {
                                                fwdScale.snapTo(0.84f)
                                                fwdScale.animateTo(1f, animationSpec = spinSpec)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            modifier = Modifier.size(22.dp),
                                            imageVector = when(vm.seekForwardIncrement) {
                                                5000L -> Icons.Rounded.Forward5
                                                10000L -> Icons.Rounded.Forward10
                                                30000L -> Icons.Rounded.Forward30
                                                else -> Icons.Rounded.Forward
                                            },
                                            contentDescription = "Skip forward"
                                        )
                                    }
                                }
                                }

                                onOpenQueue?.let { openQueue ->
                                    val queueInteraction = remember { MutableInteractionSource() }
                                    val queuePressed by queueInteraction.collectIsPressedAsState()
                                    val queueScale by animateFloatAsState(
                                        targetValue = if (queuePressed) 0.90f else 1f,
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                        label = "queueScale"
                                    )
                                    val queuePal = activeStationDetails?.station?.accentColor?.let {
                                        app.hushpod.scanner.ScannerPalette.deriveForTheme(it)
                                    }
                                    val isInfiniteQueue = activeStationDetails?.station?.let { st ->
                                        st.fallbackEnum == app.hushpod.api.db.model.StationFallback.KEEP_PLAYING &&
                                            st.recencyFilterEnum == app.hushpod.api.db.model.StationRecencyFilter.ANYTIME
                                    } == true
                                    androidx.compose.material3.Surface(
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .graphicsLayer {
                                                scaleX = queueScale
                                                scaleY = queueScale
                                            },
                                        shape = CircleShape,
                                        color = queuePal?.container ?: MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                                        // Count and icon sit on the station's container: its contrast-checked text tone.
                                        contentColor = queuePal?.accentText ?: MaterialTheme.colorScheme.onSecondaryContainer,
                                        interactionSource = queueInteraction,
                                        onClick = openQueue
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .padding(
                                                    horizontal = if (vm.queue.isNotEmpty() || isInfiniteQueue) 12.dp else 10.dp,
                                                    vertical = 6.dp
                                                ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (isInfiniteQueue) {
                                                Text(
                                                    text = "∞",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1
                                                )
                                            } else if (vm.queue.isNotEmpty()) {
                                                AnimatedContent(
                                                    transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                                                    targetState = vm.queue.size,
                                                    label = "queueCount"
                                                ) { count ->
                                                    val suffix = if (activeStationDetails != null && count >= 45) "+" else ""
                                                    Text(
                                                        text = if (count > 999) "999+" else "$count$suffix",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                            Icon(
                                                modifier = Modifier.size(18.dp),
                                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                contentDescription = stringResource(
                                                    if (activeStationDetails != null) R.string.player_lineup_and_up_next
                                                    else R.string.scanner_channel_up_next
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                            ) {
                                LinearWavyProgressIndicator(
                                    progress = { progressState.value },
                                    modifier = Modifier.fillMaxSize(),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    amplitude = { if (vm.isPlaying) 0.65f else 0f },
                                    wavelength = 16.dp
                                )

                                val durMs = vm.currentDuration
                                if (durMs > 0L && (adEntities.value.isNotEmpty() || muteEntities.value.isNotEmpty())) {
                                    val adColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f)
                                    val suggestedAdColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.85f)
                                    val muteTickColor = MaterialTheme.colorScheme.error.copy(alpha = 0.9f)
                                    androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
                                        val w = size.width
                                        val h = size.height
                                        val dur = durMs.toFloat().coerceAtLeast(1f)
                                        for (ad in adEntities.value) {
                                            val x0 = (ad.startMs / dur).coerceIn(0f, 1f) * w
                                            val x1 = (ad.endMs / dur).coerceIn(0f, 1f) * w
                                            drawRect(
                                                color = if (ad.confidence >= 0.7f) adColor else suggestedAdColor,
                                                topLeft = androidx.compose.ui.geometry.Offset(x0, 0f),
                                                size = androidx.compose.ui.geometry.Size((x1 - x0).coerceAtLeast(3f), h)
                                            )
                                        }
                                        for (mute in muteEntities.value) {
                                            if (!mute.enabled) continue
                                            val x = (mute.startMs / dur).coerceIn(0f, 1f) * w
                                            drawRect(
                                                color = muteTickColor,
                                                topLeft = androidx.compose.ui.geometry.Offset(x, 0f),
                                                size = androidx.compose.ui.geometry.Size(3f, h)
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

/**
 * The playing playlist, for naming one that isn't on the Scanner: watches that one row instead of
 * every list, and passes on only what the player shows, so writes to the list's item count or resume
 * point (one per episode played) don't recompose the player.  Null when [listId] is null or the list
 * is deleted.
 */
fun observePlayingPlaylist(db: AppDatabase, listId: Int?): Flow<ListModel?> =
    if (listId == null) {
        flowOf(null)
    } else {
        db.lists().get(listId)
            .map { list ->
                list?.takeIf { it.deletedAt == null }
                    ?.copy(itemCount = 0, imageUrls = null, resumeEpisodeId = null, updatedAt = 0L)
            }
            .distinctUntilChanged()
    }

@Composable
fun FloatingMediaPlayerSpacer(
    additionalHeight: Dp = 0.dp
) {
    Spacer(
        Modifier.height(LocalFloatingMediaPlayerHeight.current + additionalHeight)
    )
}