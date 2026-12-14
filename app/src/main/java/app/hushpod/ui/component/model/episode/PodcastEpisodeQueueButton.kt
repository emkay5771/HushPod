package app.hushpod.ui.component.model.episode

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.vm.MediaPlayerViewModel

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastEpisodeQueueButton(
    bundle: PodcastEpisodeBundle
) {
    val context = LocalContext.current
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val vm = viewModel<MediaPlayerViewModel>()

    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val activeSource = remember(activeSourceRaw) { PlaybackStatePrefs.parseSource(activeSourceRaw) }
    val activeStationId = (activeSource as? ActivePlaybackSource.Station)?.stationId
    val stations by remember(db, scannerEnabled, activeStationId != null) {
        if (scannerEnabled && activeStationId != null) {
            db.stations().observeActiveStations()
        } else {
            kotlinx.coroutines.flow.flowOf(emptyList())
        }
    }.collectAsState(initial = emptyList())
    val activeStation = remember(stations, activeStationId) {
        activeStationId?.let { id -> stations.firstOrNull { it.station.id == id } }
    }

    val isCurrentlyPlaying = vm.metadataEpisodeId == bundle.episode.id
    val inUpNext = activeSource is ActivePlaybackSource.UpNext && vm.queue.contains(bundle.episode.id)
    var showMenu by remember { mutableStateOf(false) }

    AnimatedVisibility(
        visible = !isCurrentlyPlaying,
        enter = app.hushpod.ui.theme.AppMotion.expandFrom(Alignment.Center),
        exit = app.hushpod.ui.theme.AppMotion.shrinkTowards(Alignment.Center)
    ) {
        Box {
            FilledTonalIconToggleButton(
                checked = inUpNext,
                onCheckedChange = {
                    if (inUpNext) {
                        vm.dequeue(bundle.episode.id)
                    } else {
                        showMenu = true
                    }
                }
            ) {
                AnimatedContent(
                    transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                    targetState = inUpNext
                ) { isQueued ->
                    when (isQueued) {
                        true -> Icon(
                            imageVector = Icons.Rounded.PlaylistRemove,
                            contentDescription = stringResource(R.string.common_action_remove_from_queue)
                        )
                        else -> Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = stringResource(R.string.common_action_add_to_queue)
                        )
                    }
                }
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                if (scannerEnabled && activeStation != null) {
                    DropdownMenuItem(
                        text = { Text("Play next in ${activeStation.station.name}") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Radio, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            vm.playNextInStation(context, activeStation.station.id, bundle)
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Play next in Up Next") },
                        leadingIcon = {
                            Icon(Icons.Rounded.QueuePlayNext, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            vm.playNext(context, bundle)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Play last in Up Next") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            vm.enqueue(context, bundle)
                        }
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text("Play next") },
                        leadingIcon = {
                            Icon(Icons.Rounded.QueuePlayNext, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            vm.playNext(context, bundle)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Play last") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            vm.enqueue(context, bundle)
                        }
                    )
                }
            }
        }
    }
}