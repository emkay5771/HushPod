package app.hushpod.ui.route.settings.pane

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hushpod.CarSkipButtonMode
import app.hushpod.CarTabKeys
import app.hushpod.R
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.route.settings.SettingsPaneKey
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@kotlinx.parcelize.Parcelize
@Serializable
class SettingsAndroidAutoKey : SettingsPaneKey()

/** Settings > Android Auto: the car's tab order, and whether a podcast's list hides played episodes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsAndroidAutoPane(
    navigationIcon: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings = LocalSettingsRepository.current
    val tabOrder by settings.car.tabOrder.collectAsState(CarTabKeys.DEFAULT)
    val hidePlayed by settings.car.hidePlayedInPodcasts.collectAsState(false)
    val skipButtonMode by settings.car.skipButtonMode.collectAsState(CarSkipButtonMode.EPISODE)
    val scannerEnabled by settings.scanner.scannerEnabled.collectAsState(true)
    val tabsHeader = stringResource(R.string.settings_car_tabs_header)
    val tabsDescription = stringResource(R.string.settings_car_tabs_description)
    val podcastsHeader = stringResource(R.string.car_tab_podcasts)
    val skipButtonHeader = stringResource(R.string.settings_car_skip_button_header)

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = navigationIcon,
                title = { Text(stringResource(R.string.settings_car_title)) }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            settingsGroup(
                header = tabsHeader,
                description = tabsDescription,
                key = "car_tabs",
                spaceAbove = 0.dp
            ) {
                tabOrder.forEachIndexed { index, key ->
                    row(key = key) { pos ->
                        val (label, icon) = carTabLabelAndIcon(key, scannerEnabled)
                        fun move(by: Int) {
                            val mutable = tabOrder.toMutableList()
                            mutable.add(index + by, mutable.removeAt(index))
                            scope.launch { settings.car.setTabOrder(mutable) }
                        }
                        SettingsListItem(
                            modifier = Modifier.animateItem(
                                fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                            ),
                            icon = { Icon(painterResource(icon), contentDescription = null) },
                            label = label,
                            trailingContent = {
                                Row {
                                    IconButton(enabled = index > 0, onClick = { move(-1) }) {
                                        Icon(
                                            Icons.Rounded.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.settings_car_move_up, label)
                                        )
                                    }
                                    IconButton(enabled = index < tabOrder.lastIndex, onClick = { move(1) }) {
                                        Icon(
                                            Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.settings_car_move_down, label)
                                        )
                                    }
                                }
                            },
                            index = pos.index,
                            count = pos.count,
                            onClick = {}
                        )
                    }
                }
            }

            settingsGroup(header = podcastsHeader, key = "car_podcasts") {
                row { pos ->
                    SettingsSwitchListItem(
                        checked = hidePlayed,
                        onCheckedChange = { scope.launch { settings.car.setHidePlayedInPodcasts(it) } },
                        icon = { Icon(Icons.Rounded.DoneAll, contentDescription = null) },
                        label = stringResource(R.string.settings_car_hide_played),
                        description = stringResource(R.string.settings_car_hide_played_description),
                        index = pos.index,
                        count = pos.count
                    )
                }
            }

            settingsGroup(header = skipButtonHeader, key = "car_skip_button") {
                row { pos ->
                    SettingsListItem(
                        icon = { Icon(Icons.Rounded.SkipNext, contentDescription = null) },
                        label = stringResource(R.string.settings_car_skip_button_label),
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.settings_car_skip_button_description))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = skipButtonMode == CarSkipButtonMode.EPISODE,
                                        onClick = { scope.launch { settings.car.setSkipButtonMode(CarSkipButtonMode.EPISODE) } },
                                        label = { Text(stringResource(R.string.settings_car_skip_mode_episode)) }
                                    )
                                    FilterChip(
                                        selected = skipButtonMode == CarSkipButtonMode.CHAPTER,
                                        onClick = { scope.launch { settings.car.setSkipButtonMode(CarSkipButtonMode.CHAPTER) } },
                                        label = { Text(stringResource(R.string.settings_car_skip_mode_chapter)) }
                                    )
                                }
                            }
                        },
                        index = pos.index,
                        count = pos.count,
                        onClick = {}
                    )
                }
            }
        }
    }
}

/** A car tab's name and icon, as the car shows it ([CarTabKeys.PRIMARY] is Up Next when stations are off). */
@Composable
private fun carTabLabelAndIcon(key: String, scannerEnabled: Boolean): Pair<String, Int> = when (key) {
    CarTabKeys.PRIMARY -> if (scannerEnabled) {
        stringResource(R.string.car_tab_stations) to R.drawable.ic_car_stations
    } else {
        stringResource(R.string.route_up_next) to R.drawable.ic_car_up_next
    }
    CarTabKeys.NEW -> stringResource(R.string.car_tab_new) to R.drawable.ic_car_new
    CarTabKeys.PODCASTS -> stringResource(R.string.car_tab_podcasts) to R.drawable.ic_car_podcasts
    else -> stringResource(R.string.car_tab_downloads) to R.drawable.ic_car_downloads
}
