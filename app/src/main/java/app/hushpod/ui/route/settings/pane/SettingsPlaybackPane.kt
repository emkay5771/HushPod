package app.hushpod.ui.route.settings.pane

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.settings.SettingsGroupColumn
import app.hushpod.ui.component.settings.SettingsGroupPosition
import app.hushpod.ui.component.settings.SettingsGroupSurface
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.SettingsSecondsSliderListItem
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.custom.icons.Forward
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.route.settings.SettingsPaneKey
import app.hushpod.ui.vm.MediaPlayerViewModel
import app.hushpod.ui.vm.SettingsViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@kotlinx.parcelize.Parcelize
@Serializable
class SettingsPlaybackKey : SettingsPaneKey()

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsPlaybackPane(
    navigationIcon: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()

    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current

    val vm = viewModel { SettingsViewModel(db, settingsRepository) }
    val mediaPlayerViewModel = viewModel<MediaPlayerViewModel>()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = navigationIcon,

                title = {
                    Text(stringResource(R.string.route_settings_playback))
                }
            )
        }
    ) {
        val seekingHeader = stringResource(R.string.settings_text_playback_seeking)
        val playbackHeader = stringResource(R.string.route_settings_playback)
        val listsHeader = stringResource(R.string.settings_text_lists_header)
        val headsetHeader = stringResource(R.string.settings_text_headset_header)

        LazyColumn(
            Modifier
                .padding(it)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),

            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            settingsGroup(header = seekingHeader, key = "seek", spaceAbove = 0.dp) {
                row { pos ->
                    val increment = vm.repository.behavior.playerSeekBackIncrement.collectAsState(10000)

                    val seconds = remember { mutableStateOf(10) }
                    LaunchedEffect(increment.value) { seconds.value = (increment.value / 1000).toInt() }

                    SettingsSecondsSliderListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Replay,
                                stringResource(R.string.route_settings_player_seek_back_increment)
                            )
                        },
                        label = stringResource(R.string.route_settings_player_seek_back_increment),

                        value = seconds.value,
                        onValueChange = { seconds.value = it },

                        min = 1,
                        max = 120,

                        onValueChangeFinished = {
                            scope.launch {
                                vm.repository.behavior.setPlayerSeekBackIncrement(seconds.value * 1000L)
                                mediaPlayerViewModel.updateSeekBackIncrement(seconds.value * 1000L)
                            }
                        },

                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    val increment =
                        vm.repository.behavior.playerSeekForwardIncrement.collectAsState(10000)

                    val seconds = remember { mutableStateOf(10) }
                    LaunchedEffect(increment.value) { seconds.value = (increment.value / 1000).toInt() }

                    SettingsSecondsSliderListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Forward,
                                stringResource(R.string.route_settings_player_seek_forward_increment)
                            )
                        },
                        label = stringResource(R.string.route_settings_player_seek_forward_increment),

                        value = seconds.value,
                        onValueChange = { seconds.value = it },

                        min = 1,
                        max = 120,

                        onValueChangeFinished = {
                            scope.launch {
                                vm.repository.behavior.setPlayerSeekForwardIncrement(seconds.value * 1000L)
                                mediaPlayerViewModel.updateSeekForwardIncrement(seconds.value * 1000L)
                            }
                        },

                        index = pos.index,
                        count = pos.count
                    )
                }
            }

            settingsGroup(header = playbackHeader, key = "playback") {
                row { pos ->
                    val savedSpeed = vm.repository.behavior.playerPlaybackSpeed.collectAsState(1f)
                    val speed = remember { mutableStateOf(1f) }
                    LaunchedEffect(savedSpeed.value) { speed.value = savedSpeed.value }

                    app.hushpod.ui.component.settings.SettingsSliderListItem(
                        icon = {
                            Icon(
                                androidx.compose.material.icons.Icons.Rounded.Speed,
                                stringResource(R.string.settings_text_playback_speed)
                            )
                        },
                        label = stringResource(R.string.settings_text_playback_speed),
                        value = speed.value,
                        onValueChange = { speed.value = (kotlin.math.round(it * 10f) / 10f).coerceIn(0.5f, 3.0f) },
                        valueRange = 0.5f..3.0f,
                        steps = 24,
                        onValueChangeFinished = {
                            scope.launch {
                                // PlaybackService applies it unless the playing podcast has its own speed.
                                vm.repository.behavior.setPlayerPlaybackSpeed(speed.value)
                            }
                        },
                        supportingContent = {
                            Text(app.hushpod.ui.component.settings.formatSettingsPlaybackSpeed(speed.value))
                        },
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    val intelligentResumption = vm.repository.behavior.intelligentPlaybackResumption
                        .collectAsState(false)

                    SettingsSwitchListItem(
                        checked = intelligentResumption.value,
                        onCheckedChange = {
                            scope.launch {
                                vm.repository.behavior.setIntelligentPlaybackResumption(it)
                            }
                        },
                        icon = {
                            Icon(
                                Icons.Rounded.Replay,
                                stringResource(R.string.settings_text_playback_resume)
                            )
                        },
                        label = stringResource(R.string.settings_text_playback_resume),
                        description = stringResource(R.string.settings_text_playback_resume_desc),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    val remainingMode = vm.repository.behavior.remainingTimeDisplay.collectAsState(
                        app.hushpod.RemainingTimeDisplayMode.BOTH
                    )
                    val showPicker = remember { mutableStateOf(false) }

                    app.hushpod.ui.component.settings.SettingsListItem(
                        icon = {
                            Icon(
                                androidx.compose.material.icons.Icons.Rounded.Speed,
                                stringResource(R.string.settings_text_playback_remaining)
                            )
                        },
                        label = stringResource(R.string.settings_text_playback_remaining),
                        description = stringResource(remainingMode.value.labelRes),
                        onClick = { showPicker.value = true },
                        index = pos.index,
                        count = pos.count
                    )

                    if (showPicker.value) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showPicker.value = false },
                            title = { Text(stringResource(R.string.settings_text_playback_remaining)) },
                            text = {
                                androidx.compose.foundation.layout.Column {
                                    app.hushpod.RemainingTimeDisplayMode.entries.forEach { mode ->
                                        androidx.compose.foundation.layout.Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .selectable(
                                                    selected = mode == remainingMode.value,
                                                    role = androidx.compose.ui.semantics.Role.RadioButton
                                                ) {
                                                    showPicker.value = false
                                                    scope.launch { vm.repository.behavior.setRemainingTimeDisplay(mode) }
                                                }
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                        ) {
                                            androidx.compose.material3.RadioButton(
                                                selected = mode == remainingMode.value,
                                                onClick = null,
                                                // Same 48 dp footprint as an interactive radio button.
                                                modifier = Modifier.padding(14.dp)
                                            )
                                            Text(stringResource(mode.labelRes), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = { showPicker.value = false }) { Text(stringResource(R.string.common_action_cancel)) }
                            }
                        )
                    }
                }
            }

            settingsGroup(header = listsHeader, key = "lists") {
                row { pos ->
                    val tapUpNextToPlay = vm.repository.behavior.tapUpNextToPlay.collectAsState(true)

                    SettingsSwitchListItem(
                        checked = tapUpNextToPlay.value,
                        onCheckedChange = {
                            scope.launch {
                                vm.repository.behavior.setTapUpNextToPlay(it)
                            }
                        },
                        icon = {
                            Icon(
                                Icons.AutoMirrored.Rounded.PlaylistAdd,
                                stringResource(R.string.settings_text_lists_tap)
                            )
                        },
                        label = stringResource(R.string.settings_text_lists_tap),
                        description = stringResource(R.string.settings_text_lists_tap_desc),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    val swipeRightPrimary by vm.repository.behavior.episodeSwipeRightAction.collectAsState(
                        app.hushpod.EpisodeSwipeAction.PLAY_NEXT
                    )
                    val swipeRightSecondary by vm.repository.behavior.episodeSwipeRightSecondaryAction.collectAsState(
                        app.hushpod.EpisodeSwipeAction.PLAY_LAST
                    )
                    val swipeLeftPrimary by vm.repository.behavior.episodeSwipeLeftAction.collectAsState(
                        app.hushpod.EpisodeSwipeAction.MARK_PLAYED
                    )
                    val swipeLeftSecondary by vm.repository.behavior.episodeSwipeLeftSecondaryAction.collectAsState(
                        app.hushpod.EpisodeSwipeAction.DOWNLOAD
                    )
                    val showSwipeSheet = remember { mutableStateOf(false) }

                    app.hushpod.ui.component.settings.SettingsListItem(
                        icon = {
                            Icon(
                                Icons.AutoMirrored.Rounded.PlaylistAdd,
                                stringResource(R.string.settings_text_swipe_title)
                            )
                        },
                        label = stringResource(R.string.settings_text_swipe_title),
                        description = stringResource(
                            R.string.settings_text_swipe_summary,
                            stringResource(swipeRightPrimary.labelRes),
                            stringResource(swipeLeftPrimary.labelRes)
                        ),
                        onClick = { showSwipeSheet.value = true },
                        index = pos.index,
                        count = pos.count
                    )

                    if (showSwipeSheet.value) {
                        PocketCastsSwipeActionsSheet(
                            rightPrimary = swipeRightPrimary,
                            rightSecondary = swipeRightSecondary,
                            leftPrimary = swipeLeftPrimary,
                            leftSecondary = swipeLeftSecondary,
                            onRightPrimaryChange = { action ->
                                scope.launch { vm.repository.behavior.setEpisodeSwipeRightAction(action) }
                            },
                            onRightSecondaryChange = { action ->
                                scope.launch { vm.repository.behavior.setEpisodeSwipeRightSecondaryAction(action) }
                            },
                            onLeftPrimaryChange = { action ->
                                scope.launch { vm.repository.behavior.setEpisodeSwipeLeftAction(action) }
                            },
                            onLeftSecondaryChange = { action ->
                                scope.launch { vm.repository.behavior.setEpisodeSwipeLeftSecondaryAction(action) }
                            },
                            onDismiss = { showSwipeSheet.value = false }
                        )
                    }
                }
            }

            settingsGroup(header = headsetHeader, key = "headset") {
                row { pos ->
                    val headsetNext = vm.repository.behavior.headsetNextAction.collectAsState(
                        app.hushpod.HeadsetNextAction.SKIP_FORWARD
                    )
                    val showPicker = remember { mutableStateOf(false) }

                    app.hushpod.ui.component.settings.SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Forward,
                                stringResource(R.string.settings_text_headset_next)
                            )
                        },
                        label = stringResource(R.string.settings_text_headset_next),
                        description = stringResource(headsetNext.value.labelRes),
                        onClick = { showPicker.value = true },
                        index = pos.index,
                        count = pos.count
                    )

                    if (showPicker.value) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showPicker.value = false },
                            title = { Text(stringResource(R.string.settings_text_headset_next)) },
                            text = {
                                androidx.compose.foundation.layout.Column {
                                    app.hushpod.HeadsetNextAction.entries.forEach { action ->
                                        androidx.compose.foundation.layout.Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .selectable(
                                                    selected = action == headsetNext.value,
                                                    role = androidx.compose.ui.semantics.Role.RadioButton
                                                ) {
                                                    showPicker.value = false
                                                    scope.launch { vm.repository.behavior.setHeadsetNextAction(action) }
                                                }
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                        ) {
                                            androidx.compose.material3.RadioButton(
                                                selected = action == headsetNext.value,
                                                onClick = null,
                                                // Same 48 dp footprint as an interactive radio button.
                                                modifier = Modifier.padding(14.dp)
                                            )
                                            Text(stringResource(action.labelRes), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = { showPicker.value = false }) { Text(stringResource(R.string.common_action_cancel)) }
                            }
                        )
                    }
                }
                row { pos ->
                    val headsetPrev = vm.repository.behavior.headsetPrevAction.collectAsState(
                        app.hushpod.HeadsetPrevAction.SKIP_BACK
                    )
                    val showPicker = remember { mutableStateOf(false) }

                    app.hushpod.ui.component.settings.SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Replay,
                                stringResource(R.string.settings_text_headset_previous)
                            )
                        },
                        label = stringResource(R.string.settings_text_headset_previous),
                        description = stringResource(headsetPrev.value.labelRes),
                        onClick = { showPicker.value = true },
                        index = pos.index,
                        count = pos.count
                    )

                    if (showPicker.value) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showPicker.value = false },
                            title = { Text(stringResource(R.string.settings_text_headset_previous)) },
                            text = {
                                androidx.compose.foundation.layout.Column {
                                    app.hushpod.HeadsetPrevAction.entries.forEach { action ->
                                        androidx.compose.foundation.layout.Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .selectable(
                                                    selected = action == headsetPrev.value,
                                                    role = androidx.compose.ui.semantics.Role.RadioButton
                                                ) {
                                                    showPicker.value = false
                                                    scope.launch { vm.repository.behavior.setHeadsetPrevAction(action) }
                                                }
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                        ) {
                                            androidx.compose.material3.RadioButton(
                                                selected = action == headsetPrev.value,
                                                onClick = null,
                                                // Same 48 dp footprint as an interactive radio button.
                                                modifier = Modifier.padding(14.dp)
                                            )
                                            Text(stringResource(action.labelRes), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = { showPicker.value = false }) { Text(stringResource(R.string.common_action_cancel)) }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PocketCastsSwipeActionsSheet(
    rightPrimary: app.hushpod.EpisodeSwipeAction,
    rightSecondary: app.hushpod.EpisodeSwipeAction,
    leftPrimary: app.hushpod.EpisodeSwipeAction,
    leftSecondary: app.hushpod.EpisodeSwipeAction,
    onRightPrimaryChange: (app.hushpod.EpisodeSwipeAction) -> Unit,
    onRightSecondaryChange: (app.hushpod.EpisodeSwipeAction) -> Unit,
    onLeftPrimaryChange: (app.hushpod.EpisodeSwipeAction) -> Unit,
    onLeftSecondaryChange: (app.hushpod.EpisodeSwipeAction) -> Unit,
    onDismiss: () -> Unit
) {
    var editingSlot by remember { mutableStateOf<String?>(null) }

    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        SheetOverscroll {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_text_swipe_title),
                style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.settings_text_swipe_help),
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Live Pocket Casts-style two-row preview (swipe right & swipe left)
            SettingsGroupColumn(header = stringResource(R.string.scanner_import_link_preview)) {
                row { pos ->
                    SwipeDirectionPreviewRow(
                        position = pos,
                        directionLabel = stringResource(R.string.settings_text_swipe_preview_right),
                        isSwipeRight = true,
                        primary = rightPrimary,
                        secondary = rightSecondary
                    )
                }
                row { pos ->
                    SwipeDirectionPreviewRow(
                        position = pos,
                        directionLabel = stringResource(R.string.settings_text_swipe_preview_left),
                        isSwipeRight = false,
                        primary = leftPrimary,
                        secondary = leftSecondary
                    )
                }
            }

            SettingsGroupColumn(header = stringResource(R.string.settings_text_swipe_right)) {
                row { pos ->
                    SwipeConfigSlotRow(
                        position = pos,
                        title = stringResource(R.string.settings_text_swipe_primary),
                        subtitle = stringResource(R.string.settings_text_swipe_primary_desc),
                        action = rightPrimary,
                        onClick = { editingSlot = "RIGHT_PRIMARY" }
                    )
                }
                row { pos ->
                    SwipeConfigSlotRow(
                        position = pos,
                        title = stringResource(R.string.settings_text_swipe_secondary),
                        subtitle = stringResource(R.string.settings_text_swipe_secondary_desc),
                        action = rightSecondary,
                        onClick = { editingSlot = "RIGHT_SECONDARY" }
                    )
                }
            }

            SettingsGroupColumn(header = stringResource(R.string.settings_text_swipe_left)) {
                row { pos ->
                    SwipeConfigSlotRow(
                        position = pos,
                        title = stringResource(R.string.settings_text_swipe_primary),
                        subtitle = stringResource(R.string.settings_text_swipe_primary_desc),
                        action = leftPrimary,
                        onClick = { editingSlot = "LEFT_PRIMARY" }
                    )
                }
                row { pos ->
                    SwipeConfigSlotRow(
                        position = pos,
                        title = stringResource(R.string.settings_text_swipe_secondary),
                        subtitle = stringResource(R.string.settings_text_swipe_secondary_desc),
                        action = leftSecondary,
                        onClick = { editingSlot = "LEFT_SECONDARY" }
                    )
                }
            }

            androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 16.dp))
        }
        }
    }

    editingSlot?.let { slot ->
        val (title, current, onSelect) = when (slot) {
            "RIGHT_PRIMARY" -> Triple(stringResource(R.string.settings_text_swipe_right_primary), rightPrimary, onRightPrimaryChange)
            "RIGHT_SECONDARY" -> Triple(stringResource(R.string.settings_text_swipe_right_secondary), rightSecondary, onRightSecondaryChange)
            "LEFT_PRIMARY" -> Triple(stringResource(R.string.settings_text_swipe_left_primary), leftPrimary, onLeftPrimaryChange)
            else -> Triple(stringResource(R.string.settings_text_swipe_left_secondary), leftSecondary, onLeftSecondaryChange)
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editingSlot = null },
            title = { Text(title) },
            text = {
                androidx.compose.foundation.layout.Column {
                    app.hushpod.EpisodeSwipeAction.entries.forEach { action ->
                        androidx.compose.foundation.layout.Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = action == current,
                                    role = androidx.compose.ui.semantics.Role.RadioButton
                                ) {
                                    onSelect(action)
                                    editingSlot = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = action == current,
                                onClick = null,
                                // Same 48 dp footprint as an interactive radio button.
                                modifier = Modifier.padding(14.dp)
                            )
                            androidx.compose.foundation.layout.Spacer(Modifier.padding(horizontal = 4.dp))
                            Icon(
                                imageVector = swipeActionIcon(action),
                                contentDescription = null,
                                tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            androidx.compose.foundation.layout.Spacer(Modifier.padding(horizontal = 6.dp))
                            Text(
                                text = stringResource(action.labelRes),
                                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { editingSlot = null }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SwipeDirectionPreviewRow(
    position: SettingsGroupPosition,
    directionLabel: String,
    isSwipeRight: Boolean,
    primary: app.hushpod.EpisodeSwipeAction,
    secondary: app.hushpod.EpisodeSwipeAction
) {
    SettingsGroupSurface(
        position = position,
        modifier = Modifier.height(56.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isSwipeRight) {
                androidx.compose.foundation.layout.Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    SwipeActionPreviewChip(primary, primary = true)
                    if (secondary != app.hushpod.EpisodeSwipeAction.NONE) {
                        SwipeActionPreviewChip(secondary, primary = false)
                    }
                }
                SwipeMockEpisodeTile(
                    label = directionLabel,
                    modifier = Modifier.weight(1f)
                )
            } else {
                SwipeMockEpisodeTile(
                    label = directionLabel,
                    modifier = Modifier.weight(1f)
                )
                androidx.compose.foundation.layout.Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    if (secondary != app.hushpod.EpisodeSwipeAction.NONE) {
                        SwipeActionPreviewChip(secondary, primary = false)
                    }
                    SwipeActionPreviewChip(primary, primary = true)
                }
            }
        }
    }
}

@Composable
private fun SwipeMockEpisodeTile(
    label: String,
    modifier: Modifier = Modifier
) {
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxSize(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
        color = androidx.compose.material3.MaterialTheme.colorScheme.surface
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            contentAlignment = androidx.compose.ui.Alignment.CenterStart
        ) {
            Text(
                text = label,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SwipeActionPreviewChip(
    action: app.hushpod.EpisodeSwipeAction,
    primary: Boolean
) {
    val (bg, fg) = swipeActionColors(action)
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
        color = if (primary) bg else bg.copy(alpha = 0.78f),
        contentColor = fg
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Icon(
                imageVector = swipeActionIcon(action),
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = swipeActionShortLabel(action),
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun swipeActionColors(
    action: app.hushpod.EpisodeSwipeAction
): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> = when (action) {
    app.hushpod.EpisodeSwipeAction.PLAY_NEXT ->
        androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer to androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer
    app.hushpod.EpisodeSwipeAction.PLAY_LAST ->
        androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer to androidx.compose.material3.MaterialTheme.colorScheme.onSecondaryContainer
    app.hushpod.EpisodeSwipeAction.DOWNLOAD ->
        androidx.compose.material3.MaterialTheme.colorScheme.tertiaryContainer to androidx.compose.material3.MaterialTheme.colorScheme.onTertiaryContainer
    app.hushpod.EpisodeSwipeAction.MARK_PLAYED ->
        androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant to androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    app.hushpod.EpisodeSwipeAction.NONE ->
        androidx.compose.material3.MaterialTheme.colorScheme.surface to androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
}

private fun swipeActionIcon(
    action: app.hushpod.EpisodeSwipeAction
): androidx.compose.ui.graphics.vector.ImageVector = when (action) {
    app.hushpod.EpisodeSwipeAction.PLAY_NEXT -> androidx.compose.material.icons.Icons.Rounded.QueuePlayNext
    app.hushpod.EpisodeSwipeAction.PLAY_LAST -> androidx.compose.material.icons.Icons.AutoMirrored.Rounded.PlaylistAdd
    app.hushpod.EpisodeSwipeAction.DOWNLOAD -> androidx.compose.material.icons.Icons.Rounded.Download
    app.hushpod.EpisodeSwipeAction.MARK_PLAYED -> androidx.compose.material.icons.Icons.Rounded.DoneAll
    app.hushpod.EpisodeSwipeAction.NONE -> androidx.compose.material.icons.Icons.Rounded.Block
}

@Composable
private fun swipeActionShortLabel(
    action: app.hushpod.EpisodeSwipeAction
): String = when (action) {
    app.hushpod.EpisodeSwipeAction.PLAY_NEXT -> stringResource(R.string.settings_text_swipe_short_next)
    app.hushpod.EpisodeSwipeAction.PLAY_LAST -> stringResource(R.string.settings_text_swipe_short_last)
    app.hushpod.EpisodeSwipeAction.DOWNLOAD -> stringResource(R.string.car_action_download)
    app.hushpod.EpisodeSwipeAction.MARK_PLAYED -> stringResource(R.string.settings_text_swipe_short_played)
    app.hushpod.EpisodeSwipeAction.NONE -> stringResource(R.string.settings_text_swipe_none)
}

@Composable
private fun SwipeConfigSlotRow(
    position: SettingsGroupPosition,
    title: String,
    subtitle: String,
    action: app.hushpod.EpisodeSwipeAction,
    onClick: () -> Unit
) {
    SettingsListItem(
        label = title,
        description = subtitle,
        trailingContent = { SwipeActionPreviewChip(action, primary = true) },
        index = position.index,
        count = position.count,
        onClick = onClick
    )
}
