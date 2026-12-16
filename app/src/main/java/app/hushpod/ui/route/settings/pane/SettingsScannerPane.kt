@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package app.hushpod.ui.route.settings.pane

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.ScannerLayout
import app.hushpod.SwipeQueuePreference
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.route.settings.SettingsPaneKey
import app.hushpod.ui.scanner.NewStationWizardSheet
import app.hushpod.ui.scanner.ScannerIcons
import app.hushpod.ui.scanner.StationEditorSheet
import app.hushpod.ui.scanner.StationShareSheet
import app.hushpod.ui.scanner.displayLabel
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Serializable
@Parcelize
class SettingsScannerKey : SettingsPaneKey()

@Composable
fun SettingsScannerPane(
    navigationIcon: @Composable () -> Unit
) {
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    val scannerLayout by settingsRepository.scanner.scannerLayout.collectAsState(initial = ScannerLayout.THUMB_ARC)
    val showPlaylists by settingsRepository.scanner.showPlaylistsOnScanner.collectAsState(initial = true)
    val sfxEnabled by settingsRepository.scanner.sfxEnabled.collectAsState(initial = true)
    val hapticsEnabled by settingsRepository.scanner.hapticsEnabled.collectAsState(initial = true)
    val motionEnabled by settingsRepository.scanner.tuneMotionEnabled.collectAsState(initial = true)
    val loopEnabled by settingsRepository.scanner.loopAroundEnabled.collectAsState(initial = true)
    val swipePref by settingsRepository.scanner.swipeQueuePreference.collectAsState(initial = SwipeQueuePreference.ASK)
    val stations by remember(db) { db.stations().observeActiveStations() }.collectAsState(initial = emptyList())
    val requestTurnOffScanner = app.hushpod.ui.scanner.LocalRequestTurnOffScanner.current

    // Group headers are plain strings built outside composition (lint: LocalContextGetResourceValueCall).
    val resources = LocalResources.current

    var showCreateWizard by remember { mutableStateOf(false) }
    var editingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var sharingStation by remember { mutableStateOf<StationWithDetails?>(null) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            CenterAlignedTopAppBar(
                scrollBehavior = scrollBehavior,
                navigationIcon = navigationIcon,
                title = { Text(stringResource(R.string.route_scanner)) }
            )
        }
    ) { inset ->
        LazyColumn(
            modifier = Modifier
                .padding(inset)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            settingsGroup(header = resources.getString(R.string.scanner_settings_section_tab), key = "scanner_master", spaceAbove = 0.dp) {
                row { pos ->
                    SettingsSwitchListItem(
                        checked = scannerEnabled,
                        onCheckedChange = { enabled ->
                            if (!enabled && requestTurnOffScanner != null) {
                                requestTurnOffScanner()
                            } else {
                                scope.launch { settingsRepository.scanner.setScannerEnabled(enabled) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                        label = stringResource(R.string.scanner_settings_enable),
                        description = stringResource(R.string.scanner_settings_enable_description),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        enabled = scannerEnabled,
                        checked = showPlaylists,
                        onCheckedChange = { show ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setShowPlaylistsOnScanner(show) }
                            }
                        },
                        icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                        label = stringResource(R.string.scanner_show_playlists),
                        description = stringResource(R.string.scanner_settings_show_playlists_description),
                        index = pos.index,
                        count = pos.count
                    )
                }
            }

            settingsGroup(header = resources.getString(R.string.scanner_settings_section_feel), key = "scanner_feel") {
                row { pos ->
                    ScannerChoiceRow(
                        icon = Icons.Rounded.Tune,
                        label = stringResource(R.string.scanner_dial_layout_title),
                        enabled = scannerEnabled,
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.scanner_settings_dial_layout_description))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ScannerLayout.entries.forEach { layout ->
                                        FilterChip(
                                            selected = scannerLayout == layout,
                                            enabled = scannerEnabled,
                                            onClick = {
                                                scope.launch { settingsRepository.scanner.setScannerLayout(layout) }
                                            },
                                            label = { Text(layout.displayLabel()) }
                                        )
                                    }
                                }
                            }
                        },
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        enabled = scannerEnabled,
                        checked = sfxEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setSfxEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                        label = stringResource(R.string.scanner_settings_sounds),
                        description = stringResource(R.string.scanner_settings_sounds_description),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        enabled = scannerEnabled,
                        checked = hapticsEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setHapticsEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        label = stringResource(R.string.scanner_settings_haptics),
                        description = stringResource(R.string.scanner_settings_haptics_description),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        enabled = scannerEnabled,
                        checked = motionEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setTuneMotionEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.MotionPhotosOn, contentDescription = null) },
                        label = stringResource(R.string.scanner_settings_animations),
                        description = stringResource(R.string.scanner_settings_animations_description),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        enabled = scannerEnabled,
                        checked = loopEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setLoopAroundEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.Loop, contentDescription = null) },
                        label = stringResource(R.string.scanner_settings_loop),
                        description = stringResource(R.string.scanner_settings_loop_description),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    ScannerChoiceRow(
                        icon = Icons.Rounded.SwipeRight,
                        label = stringResource(R.string.scanner_settings_swipe_target),
                        enabled = scannerEnabled,
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.scanner_settings_swipe_target_description))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(
                                        SwipeQueuePreference.ASK to stringResource(R.string.scanner_settings_swipe_ask),
                                        SwipeQueuePreference.STATION_NEXT to stringResource(R.string.scanner_settings_swipe_station),
                                        SwipeQueuePreference.UP_NEXT_TOP to stringResource(R.string.scanner_settings_swipe_up_next_top),
                                        SwipeQueuePreference.UP_NEXT_BOTTOM to stringResource(R.string.scanner_settings_swipe_up_next_end)
                                    ).forEach { (pref, lbl) ->
                                        FilterChip(
                                            selected = swipePref == pref,
                                            enabled = scannerEnabled,
                                            onClick = {
                                                scope.launch { settingsRepository.scanner.setSwipeQueuePreference(pref) }
                                            },
                                            label = { Text(lbl) }
                                        )
                                    }
                                }
                            }
                        },
                        index = pos.index,
                        count = pos.count
                    )
                }
            }

            settingsGroup(header = resources.getString(R.string.scanner_settings_section_stations, stations.size), key = "scanner_stations") {
                stations.forEach { st ->
                    row { pos ->
                        SettingsListItem(
                            icon = { Icon(ScannerIcons.resolve(st.station.iconId), contentDescription = null) },
                            label = st.station.name,
                            description = stringResource(
                                R.string.lineup_meta_join,
                                st.station.modeEnum.displayLabel(),
                                if (st.station.scopeEnum == StationScope.ALL_SHOWS) {
                                    stringResource(R.string.scanner_settings_all_shows)
                                } else {
                                    pluralStringResource(R.plurals.scanner_settings_show_count, st.shows.size, st.shows.size)
                                }
                            ),
                            trailingContent = { Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.common_action_edit)) },
                            enabled = scannerEnabled,
                            index = pos.index,
                            count = pos.count,
                            onClick = { if (scannerEnabled) editingStation = st }
                        )
                    }
                }
                row { pos ->
                    SettingsListItem(
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        label = stringResource(R.string.scanner_settings_create),
                        description = stringResource(R.string.scanner_settings_create_description),
                        enabled = scannerEnabled,
                        index = pos.index,
                        count = pos.count,
                        onClick = { if (scannerEnabled) showCreateWizard = true }
                    )
                }
            }
        }
    }

    if (showCreateWizard) {
        NewStationWizardSheet(
            db = db,
            settingsRepository = settingsRepository,
            onStationCreated = { _, _ -> showCreateWizard = false },
            onDismiss = { showCreateWizard = false }
        )
    }

    editingStation?.let { st ->
        StationEditorSheet(
            details = st,
            allStations = stations,
            db = db,
            settingsRepository = settingsRepository,
            onSaved = { editingStation = null },
            onDeleted = { editingStation = null },
            onShare = { toShare ->
                editingStation = null
                sharingStation = toShare
            },
            onDismiss = { editingStation = null }
        )
    }

    sharingStation?.let { st ->
        StationShareSheet(
            details = st,
            db = db,
            onDismiss = { sharingStation = null }
        )
    }
}

/**
 * A settings row whose choices are the chips inside it.  Drawn like [SettingsListItem], but the row
 * itself isn't a button: with an empty onClick TalkBack offered "double-tap to activate" and nothing
 * happened.
 */
@Composable
private fun ScannerChoiceRow(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    supportingContent: @Composable () -> Unit
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        modifier = if (count == 1) modifier.clip(RoundedCornerShape(16.dp)) else modifier,
        enabled = enabled,
        leadingContent = {
            // Decorative: the label names the row.
            Box(
                Modifier
                    .padding(8.dp)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null)
            }
        },
        supportingContent = supportingContent,
        verticalAlignment = Alignment.CenterVertically,
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        content = { Text(label) }
    )
}
