package app.hushpod.ui.component.model.episode

import app.hushpod.ui.theme.expressiveMenuShape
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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.api.db.model.ListModel
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastEpisodeQueueButton(
    bundle: PodcastEpisodeBundle,
    onBeforeEnqueue: (suspend () -> Unit)? = null
) {
    val context = LocalContext.current
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val vm = viewModel<MediaPlayerViewModel>()
    val scope = rememberCoroutineScope()
    // Snackbar texts are read when shown; LocalResources follows a language change.
    val resources = LocalResources.current
    val snackbarHostState = app.hushpod.ui.scanner.LocalRootSnackbarHostState.current

    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val activeSource = remember(activeSourceRaw) { PlaybackStatePrefs.parseSource(activeSourceRaw) }
    val activeStation = app.hushpod.ui.scanner.LocalActiveScannerStation.current
    val activePlaylistId = (activeSource as? ActivePlaybackSource.Playlist)?.listId
    var activePlaylist by remember(activePlaylistId) { mutableStateOf<ListModel?>(null) }
    LaunchedEffect(scannerEnabled, activePlaylistId) {
        activePlaylist = if (scannerEnabled && activePlaylistId != null) {
            withContext(Dispatchers.IO) { db.lists().getSync(activePlaylistId) }
        } else null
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
                shape = expressiveMenuShape,
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                val outsideUpNext = scannerEnabled && (activeStation != null || activePlaylist != null)
                if (scannerEnabled && activeStation != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.scanner_play_next_in_station, activeStation.station.name)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Radio, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            scope.launch {
                                onBeforeEnqueue?.invoke()
                                vm.playNextInStation(context, activeStation.station.id, bundle)
                            }
                        }
                    )
                    HorizontalDivider()
                } else if (scannerEnabled && activePlaylist != null && activePlaylist?.isSystemList == false) {
                    val pl = activePlaylist!!
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.scanner_add_to_playlist, pl.name)) },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            scope.launch {
                                onBeforeEnqueue?.invoke()
                                val inserted = withContext(Dispatchers.IO) {
                                    val existing = db.listItems().getNullable(pl.id, bundle.episode.id)
                                    if (existing == null) {
                                        val nextPos = db.listItems().getNextPosition(pl.id) ?: 0
                                        db.listItems().addListItemAndRefreshItemCount(
                                            listId = pl.id,
                                            contentId = bundle.episode.id,
                                            isPodcast = false,
                                            position = nextPos
                                        )
                                        db.listItems().getNullable(pl.id, bundle.episode.id)
                                    } else null
                                }
                                // Confirmed like the swipe to the playlist: a snackbar, with Undo when it was added.
                                val message = resources.getString(
                                    if (inserted != null) R.string.scanner_added_to_playlist else R.string.scanner_already_in_playlist,
                                    pl.name
                                )
                                val host = snackbarHostState
                                if (host == null) {
                                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                                    return@launch
                                }
                                host.currentSnackbarData?.dismiss()
                                val result = host.showSnackbar(
                                    message = message,
                                    actionLabel = if (inserted != null) resources.getString(R.string.common_action_undo) else null,
                                    duration = SnackbarDuration.Short
                                )
                                if (result == SnackbarResult.ActionPerformed && inserted != null) {
                                    withContext(Dispatchers.IO) {
                                        db.listItems().deleteAndReindex(
                                            listId = pl.id,
                                            itemId = inserted.id,
                                            deletedPosition = inserted.position
                                        )
                                    }
                                }
                            }
                        }
                    )
                    HorizontalDivider()
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (outsideUpNext) R.string.scanner_play_next_in_up_next else R.string.scanner_play_next
                            )
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Rounded.QueuePlayNext, contentDescription = null)
                    },
                    onClick = {
                        showMenu = false
                        scope.launch {
                            onBeforeEnqueue?.invoke()
                            vm.playNext(context, bundle)
                        }
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (outsideUpNext) R.string.scanner_play_last_in_up_next else R.string.scanner_play_last
                            )
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                    },
                    onClick = {
                        showMenu = false
                        scope.launch {
                            onBeforeEnqueue?.invoke()
                            vm.enqueue(context, bundle)
                        }
                    }
                )
            }
        }
    }
}