package app.hushpod.ui.dialog.bottomsheet.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.SettingsRepository
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** One formatter for the player and Settings ("1.0x", "1.25x"). */
fun formatPlaybackSpeed(speed: Float): String =
    app.hushpod.ui.component.settings.formatSettingsPlaybackSpeed(speed)

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)
@Composable
fun MediaPlayerSpeedBottomSheet(
    onDismiss: () -> Unit
) {
    val vm = viewModel<MediaPlayerViewModel>()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val settingsRepository = remember(context) { SettingsRepository(context) }
    val scope = rememberCoroutineScope()

    val trimSilence by settingsRepository.behavior.trimSilence.collectAsStateWithLifecycle(initialValue = false)
    val volumeBoost by settingsRepository.behavior.volumeBoost.collectAsStateWithLifecycle(initialValue = false)
    val speedPresets by settingsRepository.behavior.speedPresets.collectAsStateWithLifecycle(
        initialValue = listOf(0.8f, 1.0f, 1.2f, 1.5f, 1.8f, 2.0f)
    )

    val origin = vm.metadataOrigin
    val episodeId = vm.metadataEpisodeId.orEmpty()
    val db = app.hushpod.ui.helper.LocalDatabase.current
    val activeStation = app.hushpod.ui.scanner.LocalActiveScannerStation.current
    val resolvedPolicy by app.hushpod.background.HushCastEngineBridge.resolvedAudioPolicyFlow.collectAsStateWithLifecycle()
    val episodeOverrideState by app.hushpod.background.HushCastEngineBridge.episodeAudioOverrideFlow.collectAsStateWithLifecycle()
    val episodeOverride = episodeOverrideState?.takeIf { it.episodeId == episodeId && episodeId.isNotBlank() }

    // null until loaded, so the scope toggle doesn't flash "All podcasts" first (I7).
    val savedPodcastSpeed by remember(origin) {
        if (!origin.isNullOrBlank()) settingsRepository.behavior.podcastPlaybackSpeed(origin)
        else kotlinx.coroutines.flow.flowOf(0f)
    }.collectAsStateWithLifecycle(initialValue = null)
    val globalSpeed by settingsRepository.behavior.playerPlaybackSpeed.collectAsStateWithLifecycle(initialValue = null)

    val defaultTier = remember(episodeId, activeStation?.station?.id, savedPodcastSpeed, episodeOverride?.speed, resolvedPolicy?.speedTier) {
        when {
            episodeOverride?.speed != null -> app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF
            activeStation?.station?.speed != null -> app.hushpod.scanner.PolicySourceTier.STATION
            app.hushpod.background.PlaybackSpeedResolver.hasOverride(savedPodcastSpeed) -> app.hushpod.scanner.PolicySourceTier.PODCAST
            resolvedPolicy?.speedTier == app.hushpod.scanner.PolicySourceTier.STATION && activeStation != null -> app.hushpod.scanner.PolicySourceTier.STATION
            else -> app.hushpod.scanner.PolicySourceTier.GLOBAL
        }
    }
    var selectedTier by remember(origin, episodeId, activeStation?.station?.id) {
        mutableStateOf<app.hushpod.scanner.PolicySourceTier?>(null)
    }
    val activeTier = selectedTier ?: defaultTier

    var speed by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(vm.speed) { speed = vm.speed }

    fun clampSpeed(value: Float): Float =
        ((value.coerceIn(0.5f, 3.0f) * 20f).roundToInt() / 20f)

    /** Applies at once and saves to the chosen tier. */
    fun applyAndSaveSpeed(newSpeed: Float) {
        val clamped = clampSpeed(newSpeed)
        speed = clamped
        vm.setPlaybackSpeed(clamped)
        scope.launch {
            when (activeTier) {
                app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF -> {
                    if (episodeId.isNotBlank()) {
                        app.hushpod.background.HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                            it.copy(speed = clamped)
                        }
                    }
                }
                app.hushpod.scanner.PolicySourceTier.STATION -> {
                    activeStation?.station?.let { st ->
                        db.stations().upsertStation(st.copy(speed = clamped, updatedAt = System.currentTimeMillis()))
                    }
                }
                app.hushpod.scanner.PolicySourceTier.PODCAST -> {
                    if (!origin.isNullOrBlank()) {
                        settingsRepository.behavior.setPodcastPlaybackSpeed(origin, clamped)
                    }
                }
                app.hushpod.scanner.PolicySourceTier.GLOBAL -> {
                    settingsRepository.behavior.setPlayerPlaybackSpeed(clamped)
                }
            }
        }
    }

    fun chooseTier(tier: app.hushpod.scanner.PolicySourceTier) {
        if (tier == activeTier) return
        val prevTier = activeTier
        selectedTier = tier
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        scope.launch {
            if (prevTier == app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF && episodeId.isNotBlank()) {
                app.hushpod.background.HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                    it.copy(speed = null)
                }
            }
            when (tier) {
                app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF -> {
                    if (episodeId.isNotBlank()) {
                        app.hushpod.background.HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                            it.copy(speed = clampSpeed(speed))
                        }
                    }
                }
                app.hushpod.scanner.PolicySourceTier.STATION -> {
                    activeStation?.station?.let { st ->
                        val target = st.speed ?: clampSpeed(speed)
                        db.stations().upsertStation(st.copy(speed = target, updatedAt = System.currentTimeMillis()))
                        speed = target
                        vm.setPlaybackSpeed(target)
                    }
                }
                app.hushpod.scanner.PolicySourceTier.PODCAST -> {
                    if (!origin.isNullOrBlank()) {
                        settingsRepository.behavior.setPodcastPlaybackSpeed(origin, clampSpeed(speed))
                    }
                }
                app.hushpod.scanner.PolicySourceTier.GLOBAL -> {
                    if (!origin.isNullOrBlank() && prevTier == app.hushpod.scanner.PolicySourceTier.PODCAST) {
                        settingsRepository.behavior.setPodcastPlaybackSpeed(origin, 0f)
                    }
                    if (prevTier == app.hushpod.scanner.PolicySourceTier.STATION) {
                        activeStation?.station?.let { st ->
                            db.stations().upsertStation(st.copy(speed = null, updatedAt = System.currentTimeMillis()))
                        }
                    }
                    val global = app.hushpod.background.PlaybackSpeedResolver.resolve(null, globalSpeed)
                    speed = global
                    vm.setPlaybackSpeed(global)
                }
            }
        }
    }

    // M3: closes with the slide-down animation.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        PlayerSheetBlur()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.player_text_speed_title),
                style = Typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(Modifier.height(12.dp))

            if (!origin.isNullOrBlank() || activeStation != null || episodeId.isNotBlank()) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = activeTier == app.hushpod.scanner.PolicySourceTier.GLOBAL,
                        onClick = { chooseTier(app.hushpod.scanner.PolicySourceTier.GLOBAL) },
                        label = { Text(stringResource(R.string.player_text_speed_all_podcasts)) }
                    )
                    if (!origin.isNullOrBlank()) {
                        FilterChip(
                            selected = activeTier == app.hushpod.scanner.PolicySourceTier.PODCAST,
                            onClick = { chooseTier(app.hushpod.scanner.PolicySourceTier.PODCAST) },
                            label = { Text(stringResource(R.string.player_text_speed_this_podcast)) }
                        )
                    }
                    if (activeStation != null) {
                        FilterChip(
                            selected = activeTier == app.hushpod.scanner.PolicySourceTier.STATION,
                            onClick = { chooseTier(app.hushpod.scanner.PolicySourceTier.STATION) },
                            label = { Text(stringResource(R.string.player_text_speed_station_named, activeStation.station.name)) }
                        )
                    }
                    if (episodeId.isNotBlank()) {
                        FilterChip(
                            selected = activeTier == app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF,
                            onClick = { chooseTier(app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF) },
                            label = { Text(stringResource(R.string.player_text_speed_this_episode)) }
                        )
                    }
                }
                Text(
                    text = when (activeTier) {
                        app.hushpod.scanner.PolicySourceTier.EPISODE_ONE_OFF -> stringResource(R.string.filter_episode_only)
                        app.hushpod.scanner.PolicySourceTier.STATION -> stringResource(
                            R.string.player_text_speed_station_desc,
                            activeStation?.station?.name ?: stringResource(R.string.player_text_speed_station_fallback)
                        )
                        app.hushpod.scanner.PolicySourceTier.PODCAST -> stringResource(R.string.player_text_speed_podcast_desc)
                        app.hushpod.scanner.PolicySourceTier.GLOBAL -> stringResource(R.string.player_text_speed_all_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Spacer(Modifier.height(12.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = stringResource(R.string.common_playback_speed),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.common_playback_speed),
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            applyAndSaveSpeed(speed - 0.05f)
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.player_text_speed_slower), modifier = Modifier.size(20.dp))
                    }
                    Text(
                        text = formatPlaybackSpeed(speed),
                        color = MaterialTheme.colorScheme.primary,
                        style = Typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    FilledTonalIconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            applyAndSaveSpeed(speed + 0.05f)
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.player_text_speed_faster), modifier = Modifier.size(20.dp))
                    }
                }
            }

            Slider(
                value = speed.coerceIn(0.5f, 3.0f),
                onValueChange = {
                    val clamped = clampSpeed(it)
                    if (clamped != speed) {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        speed = clamped
                        vm.setPlaybackSpeed(clamped)
                    }
                },
                onValueChangeFinished = {
                    applyAndSaveSpeed(speed)
                },
                valueRange = 0.5f..3.0f
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                speedPresets.forEach { preset ->
                    val selected = abs(speed - preset) < 0.03f
                    FilterChip(
                        selected = selected,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            applyAndSaveSpeed(preset)
                        },
                        label = { Text(formatPlaybackSpeed(preset)) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = trimSilence,
                        role = Role.Switch,
                        onValueChange = { enabled ->
                            haptic.performHapticFeedback(if (enabled) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                            scope.launch { settingsRepository.behavior.setTrimSilence(enabled) }
                        }
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (trimSilence) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.player_text_speed_trim_silence),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.player_text_speed_trim_silence_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = trimSilence,
                    onCheckedChange = null
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = volumeBoost,
                        role = Role.Switch,
                        onValueChange = { enabled ->
                            haptic.performHapticFeedback(if (enabled) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                            scope.launch { settingsRepository.behavior.setVolumeBoost(enabled) }
                        }
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = if (volumeBoost) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.player_text_speed_volume_boost),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.player_text_speed_volume_boost_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = volumeBoost,
                    onCheckedChange = null
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}