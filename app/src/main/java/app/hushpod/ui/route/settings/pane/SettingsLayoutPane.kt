package app.hushpod.ui.route.settings.pane

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Start
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import app.hushpod.R
import app.hushpod.ui.component.settings.SettingsGroupPosition
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.navigation.NavBarItems
import app.hushpod.ui.route.settings.SettingsPaneKey
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@kotlinx.parcelize.Parcelize
@Serializable
class SettingsLayoutKey : SettingsPaneKey()

/** Startup screen, bottom tabs and how episode lists open. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsLayoutPane(navigationIcon: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val settingsRepository = LocalSettingsRepository.current
    val appearance = settingsRepository.appearance
    val resources = LocalResources.current
    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(true)
    val defaultBottomBarRaw = if (scannerEnabled) "HOME,SCANNER,DISCOVER,LIBRARY" else "HOME,DISCOVER,LIBRARY"
    val bottomBarRaw by appearance.bottomBarItemsRaw.collectAsState(defaultBottomBarRaw)
    val enabledNavItems = NavBarItems.parseList(bottomBarRaw)
        .filter { scannerEnabled || it != NavBarItems.SCANNER }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = navigationIcon,
                title = { Text(stringResource(R.string.settings_layout)) }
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
            settingsGroup(header = resources.getString(R.string.layout_startup), key = "startup", spaceAbove = 0.dp) {
                row { pos ->
                    StartupScreenRow(position = pos)
                }
            }

            bottomNavigationGroup(
                enabledItems = enabledNavItems,
                scannerEnabled = scannerEnabled,
                resources = resources,
                onChange = { items ->
                    scope.launch { appearance.setBottomBarItemsRaw(NavBarItems.serializeList(items)) }
                }
            )

            episodesGroup(resources)
        }
    }
}

@Composable
private fun StartupScreenRow(position: SettingsGroupPosition) {
    val scope = rememberCoroutineScope()
    val db = LocalDatabase.current
    val settingsRepo = LocalSettingsRepository.current
    val appearance = settingsRepo.appearance
    val resources = LocalResources.current
    val scannerEnabled by settingsRepo.scanner.scannerEnabled.collectAsState(true)

    val startupDest by appearance.startupDestination.collectAsState("HOME")
    val libraryVm = viewModel { app.hushpod.ui.vm.library.LibraryViewModel(db) }
    val userLists = libraryVm.nonSystemLists.collectAsLazyPagingItems()
    val systemLists = libraryVm.systemLists.collectAsLazyPagingItems()
    var showPicker by remember { mutableStateOf(false) }

    val destinations = buildList {
        NavBarItems.entries
            .filter { scannerEnabled || it != NavBarItems.SCANNER }
            .forEach { add(it.name to resources.getString(it.label)) }
        for (i in 0 until systemLists.itemCount) {
            systemLists[i]?.let { l -> add("LIST:${l.id}" to resources.getString(R.string.layout_playlist, l.name)) }
        }
        for (i in 0 until userLists.itemCount) {
            userLists[i]?.let { l -> add("LIST:${l.id}" to resources.getString(R.string.layout_playlist, l.name)) }
        }
    }
    val currentLabel = destinations.firstOrNull { it.first == startupDest }?.second ?: stringResource(R.string.route_home)

    SettingsListItem(
        icon = { Icon(Icons.Rounded.Start, contentDescription = null) },
        label = stringResource(R.string.layout_startup_screen),
        description = currentLabel,
        index = position.index,
        count = position.count,
        onClick = { showPicker = true }
    )

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(stringResource(R.string.layout_startup_screen)) },
            text = {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .selectableGroup()
                ) {
                    destinations.forEach { (key, label) ->
                        val selected = startupDest == key
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = {
                                        showPicker = false
                                        scope.launch { appearance.setStartupDestination(key) }
                                    }
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
                            Text(text = label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.layout_close)) }
            }
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.episodesGroup(resources: Resources) {
    settingsGroup(header = resources.getString(R.string.layout_episodes), key = "episodes") {
        row { pos ->
            EpisodeDefaultOrderRow(position = pos)
        }
        row { pos ->
            val scope = rememberCoroutineScope()
            val appearance = LocalSettingsRepository.current.appearance
            val groupBySeason by appearance.episodesGroupBySeason.collectAsState(false)
            SettingsSwitchListItem(
                checked = groupBySeason,
                onCheckedChange = { checked -> scope.launch { appearance.setEpisodesGroupBySeason(checked) } },
                icon = { Icon(Icons.Rounded.ViewAgenda, contentDescription = null) },
                label = stringResource(R.string.layout_group_seasons),
                description = stringResource(R.string.layout_group_seasons_desc),
                index = pos.index,
                count = pos.count
            )
        }
        row { pos ->
            SeasonOrderRow(position = pos)
        }
        row { pos ->
            val scope = rememberCoroutineScope()
            val appearance = LocalSettingsRepository.current.appearance
            val serialDefaults by appearance.episodesSerialDefaults.collectAsState(true)
            SettingsSwitchListItem(
                checked = serialDefaults,
                onCheckedChange = { checked -> scope.launch { appearance.setEpisodesSerialDefaults(checked) } },
                icon = { Icon(Icons.Rounded.FormatListNumbered, contentDescription = null) },
                label = stringResource(R.string.layout_serial),
                description = stringResource(R.string.layout_serial_desc),
                index = pos.index,
                count = pos.count
            )
        }
    }
}

@Composable
private fun EpisodeDefaultOrderRow(position: SettingsGroupPosition) {
    val scope = rememberCoroutineScope()
    val appearance = LocalSettingsRepository.current.appearance
    val current by appearance.episodesDefaultOrder.collectAsState(
        app.hushpod.api.db.dao.PodcastEpisodesOrder.DESCENDING
    )
    var showPicker by remember { mutableStateOf(false) }

    @Composable
    fun labelFor(order: app.hushpod.api.db.dao.PodcastEpisodesOrder): String = when (order) {
        app.hushpod.api.db.dao.PodcastEpisodesOrder.DESCENDING -> stringResource(R.string.layout_newest_first)
        app.hushpod.api.db.dao.PodcastEpisodesOrder.ASCENDING -> stringResource(R.string.layout_oldest_first)
    }

    SettingsListItem(
        icon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
        label = stringResource(R.string.layout_episode_order),
        description = labelFor(current),
        index = position.index,
        count = position.count,
        onClick = { showPicker = true }
    )

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(stringResource(R.string.layout_episode_order)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(
                        app.hushpod.api.db.dao.PodcastEpisodesOrder.DESCENDING,
                        app.hushpod.api.db.dao.PodcastEpisodesOrder.ASCENDING
                    ).forEach { option ->
                        val selected = current == option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = {
                                        showPicker = false
                                        scope.launch { appearance.setEpisodesDefaultOrder(option) }
                                    }
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
                            Text(text = labelFor(option), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.layout_close)) }
            }
        )
    }
}

@Composable
private fun SeasonOrderRow(position: SettingsGroupPosition) {
    val scope = rememberCoroutineScope()
    val appearance = LocalSettingsRepository.current.appearance
    val current by appearance.episodesSeasonOrder.collectAsState(
        app.hushpod.api.db.dao.SeasonOrder.MATCH_EPISODE
    )
    var showPicker by remember { mutableStateOf(false) }

    @Composable
    fun labelFor(order: app.hushpod.api.db.dao.SeasonOrder): String = when (order) {
        app.hushpod.api.db.dao.SeasonOrder.MATCH_EPISODE -> stringResource(R.string.layout_match_episodes)
        app.hushpod.api.db.dao.SeasonOrder.DESCENDING -> stringResource(R.string.layout_newest_season)
        app.hushpod.api.db.dao.SeasonOrder.ASCENDING -> stringResource(R.string.layout_oldest_season)
    }

    SettingsListItem(
        icon = { Icon(Icons.Rounded.SwapVert, contentDescription = null) },
        label = stringResource(R.string.layout_season_order),
        description = labelFor(current),
        index = position.index,
        count = position.count,
        onClick = { showPicker = true }
    )

    if (showPicker) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(stringResource(R.string.layout_season_order)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(
                        app.hushpod.api.db.dao.SeasonOrder.MATCH_EPISODE,
                        app.hushpod.api.db.dao.SeasonOrder.DESCENDING,
                        app.hushpod.api.db.dao.SeasonOrder.ASCENDING
                    ).forEach { option ->
                        val selected = current == option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = {
                                        showPicker = false
                                        scope.launch { appearance.setEpisodesSeasonOrder(option) }
                                    }
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
                            Text(text = labelFor(option), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.layout_close)) }
            }
        )
    }
}

/** "Bottom navigation bar": every tab as a grouped row with a checkbox and move buttons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.bottomNavigationGroup(
    enabledItems: List<NavBarItems>,
    scannerEnabled: Boolean,
    resources: Resources,
    onChange: (List<NavBarItems>) -> Unit
) {
    // Shown tabs first (in bar order), then the hidden ones (hiding Scanner when Scanner is turned off).
    val ordered = enabledItems + NavBarItems.entries.filter {
        it !in enabledItems && (scannerEnabled || it != NavBarItems.SCANNER)
    }
    settingsGroup(
        header = resources.getString(R.string.layout_tabs),
        description = resources.getString(R.string.layout_tabs_desc),
        key = "bottom_bar"
    ) {
        ordered.forEach { item ->
            row(key = item.name) { pos ->
                val title = stringResource(item.label)
                val enabledIdx = enabledItems.indexOf(item)
                val isEnabled = enabledIdx >= 0
                val canToggle = if (isEnabled) enabledItems.size > 2 else enabledItems.size < 5

                SettingsListItem(
                    modifier = Modifier.animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
),
                    checked = isEnabled,
                    leadingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = isEnabled, onCheckedChange = null, enabled = canToggle)
                            Spacer(Modifier.width(12.dp))
                            Icon(item.icon, contentDescription = null)
                        }
                    },
                    label = title,
                    trailingContent = if (isEnabled) {
                        {
                            Row {
                                IconButton(
                                    enabled = enabledIdx > 0,
                                    onClick = {
                                        val mutable = enabledItems.toMutableList()
                                        mutable.add(enabledIdx - 1, mutable.removeAt(enabledIdx))
                                        onChange(mutable)
                                    }
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.layout_move_up, title))
                                }
                                IconButton(
                                    enabled = enabledIdx < enabledItems.lastIndex,
                                    onClick = {
                                        val mutable = enabledItems.toMutableList()
                                        mutable.add(enabledIdx + 1, mutable.removeAt(enabledIdx))
                                        onChange(mutable)
                                    }
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.layout_move_down, title))
                                }
                            }
                        }
                    } else null,
                    index = pos.index,
                    count = pos.count,
                    onClick = {
                        if (!canToggle) return@SettingsListItem
                        onChange(if (isEnabled) enabledItems - item else (enabledItems + item).take(5))
                    }
                )
            }
        }
    }
}
