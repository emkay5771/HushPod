@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package app.hushpod.ui.route.settings.pane

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import app.hushpod.ScannerLayout
import app.hushpod.SwipeQueuePreference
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

    var showCreateWizard by remember { mutableStateOf(false) }
    var editingStation by remember { mutableStateOf<StationWithDetails?>(null) }
    var sharingStation by remember { mutableStateOf<StationWithDetails?>(null) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            CenterAlignedTopAppBar(
                scrollBehavior = scrollBehavior,
                navigationIcon = navigationIcon,
                title = { Text("Scanner") }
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
            settingsGroup(header = "Scanner tab & Android Auto", key = "scanner_master", spaceAbove = 0.dp) {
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
                        label = "Enable Scanner",
                        description = "Show the Scanner tab and station switcher",
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        checked = showPlaylists,
                        onCheckedChange = { show ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setShowPlaylistsOnScanner(show) }
                            }
                        },
                        icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                        label = "Show playlists on Scanner",
                        description = "Include enabled playlists as dial channels",
                        index = pos.index,
                        count = pos.count
                    )
                }
            }

            settingsGroup(header = "Tuner feel", key = "scanner_feel") {
                row { pos ->
                    SettingsListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        label = "Dial style",
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Choose how you tune between stations")
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ScannerLayout.entries.forEach { layout ->
                                        FilterChip(
                                            selected = scannerLayout == layout,
                                            enabled = scannerEnabled,
                                            onClick = {
                                                scope.launch { settingsRepository.scanner.setScannerLayout(layout) }
                                            },
                                            label = { Text(layout.label) }
                                        )
                                    }
                                }
                            }
                        },
                        index = pos.index,
                        count = pos.count,
                        onClick = {}
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        checked = sfxEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setSfxEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                        label = "Tuning sounds",
                        description = "Play subtle clicks and a lock chime when tuning",
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        checked = hapticsEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setHapticsEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        label = "Haptic feedback",
                        description = "Vibrate on dial ticks and station lock",
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        checked = motionEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setTuneMotionEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.MotionPhotosOn, contentDescription = null) },
                        label = "Tuning animations",
                        description = "Animate dial and card transitions",
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        checked = loopEnabled,
                        onCheckedChange = { on ->
                            if (scannerEnabled) {
                                scope.launch { settingsRepository.scanner.setLoopAroundEnabled(on) }
                            }
                        },
                        icon = { Icon(Icons.Rounded.Loop, contentDescription = null) },
                        label = "Loop around dial ends",
                        description = "Wrap from the last station back to the first",
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        icon = { Icon(Icons.Rounded.SwipeRight, contentDescription = null) },
                        label = "\"Play next\" swipe target",
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Where swiping an episode to Play next sends it while a station is active")
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(
                                        SwipeQueuePreference.ASK to "Ask each time",
                                        SwipeQueuePreference.STATION_NEXT to "Active station",
                                        SwipeQueuePreference.UP_NEXT_TOP to "Up Next (top)",
                                        SwipeQueuePreference.UP_NEXT_BOTTOM to "Up Next (end)"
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
                        count = pos.count,
                        onClick = {}
                    )
                }
            }

            settingsGroup(header = "Your stations (${stations.size})", key = "scanner_stations") {
                stations.forEach { st ->
                    row { pos ->
                        SettingsListItem(
                            modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                            icon = { Icon(ScannerIcons.resolve(st.station.iconId), contentDescription = null) },
                            label = st.station.name,
                            description = "${st.station.modeEnum.label} · ${if (st.station.scopeEnum.name == "ALL_SHOWS") "All shows" else "${st.shows.size} shows"}",
                            trailingContent = { Icon(Icons.Rounded.Edit, contentDescription = "Edit") },
                            index = pos.index,
                            count = pos.count,
                            onClick = { if (scannerEnabled) editingStation = st }
                        )
                    }
                }
                row { pos ->
                    SettingsListItem(
                        modifier = Modifier.alpha(if (scannerEnabled) 1f else 0.45f),
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        label = "Create new station",
                        description = "Pick a starter template, link a Home folder, or build from scratch",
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
