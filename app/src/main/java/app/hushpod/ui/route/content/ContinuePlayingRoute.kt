package app.hushpod.ui.route.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.SystemLists
import app.hushpod.ui.theme.expressiveMenuShape
import app.hushpod.ui.component.PodiumSnackbarHost
import app.hushpod.ui.component.common.BackButton
import app.hushpod.ui.component.common.swipeable.SwipeableItem
import app.hushpod.ui.component.common.swipeable.SwipeableItemActionResult
import app.hushpod.ui.component.common.swipeable.SwipeableItemActions
import app.hushpod.ui.component.layout.InfoLayout
import app.hushpod.ui.component.media.FloatingMediaPlayerSpacer
import app.hushpod.ui.component.model.episode.PodcastEpisodeListItem
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.PagerScaffold
import app.hushpod.ui.vm.home.ContinuePlayingViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContinuePlayingRoute(
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current

    val db = LocalDatabase.current
    val vm = viewModel { ContinuePlayingViewModel(db) }

    val continuePlaying = vm.continuePlaying.collectAsLazyPagingItems()
    // S7: one lookup and one Set for the whole list, not one per row.
    val rowPlayerVm = androidx.lifecycle.viewmodel.compose.viewModel<app.hushpod.ui.vm.MediaPlayerViewModel>()
    val queueEpisodeIds by remember(rowPlayerVm) {
        androidx.compose.runtime.derivedStateOf { rowPlayerVm.queue.toHashSet() }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val snackbarHostState = remember { SnackbarHostState() }
    val settingsRepo = app.hushpod.ui.helper.LocalSettingsRepository.current
    val scannerEnabled by settingsRepo.scanner.scannerEnabled.collectAsState(initial = true)
    val filterListRow by remember(db) { db.lists().get(SystemLists.CONTINUE_PLAYING.id) }.collectAsState(initial = null)
    val shownOnScanner = filterListRow?.showOnScanner == true
    val filterTitle = stringResource(R.string.route_continue_playing)
    var showOverflowMenu by remember { mutableStateOf(false) }

    Scaffold(
        Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = {
            PodiumSnackbarHost(snackbarHostState)
        },
        topBar = {
            CenterAlignedTopAppBar(
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    BackButton { onBack() }
                },
                title = {
                    Text(filterTitle)
                },
                actions = {
                    if(continuePlaying.itemCount > 0) {
                        app.hushpod.ui.component.common.BubbleButton(
                            icon = androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.library_text_list_play_all)
                        ) {
                            if (scannerEnabled && shownOnScanner) {
                                rowPlayerVm.tuneSource("list:${SystemLists.CONTINUE_PLAYING.id}", autoPlay = true)
                            } else {
                                val episodes = continuePlaying.itemSnapshotList.items.map { it.toPodcastEpisodeBundle() }
                                if (episodes.isNotEmpty()) {
                                    rowPlayerVm.play(context, episodes.first())
                                    episodes.drop(1).forEach { rowPlayerVm.enqueue(context, it) }
                                }
                            }
                        }
                    }
                    if (continuePlaying.itemCount > 0 || scannerEnabled) {
                        androidx.compose.foundation.layout.Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.library_text_list_more_actions))
                            }
                            DropdownMenu(
                                shape = expressiveMenuShape,
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                if (continuePlaying.itemCount > 0) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.library_text_list_add_all)) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            continuePlaying.itemSnapshotList.items.forEach {
                                                rowPlayerVm.enqueue(context, it.toPodcastEpisodeBundle())
                                            }
                                        }
                                    )
                                }
                                if (scannerEnabled) {
                                    DropdownMenuItem(
                                        text = { Text(if (shownOnScanner) stringResource(R.string.library_text_list_hide_from_scanner) else stringResource(R.string.library_text_list_show_on_scanner)) },
                                        leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            scope.launch {
                                                db.lists().setSmartFilterOnScanner(
                                                    id = SystemLists.CONTINUE_PLAYING.id,
                                                    name = filterTitle,
                                                    iconId = "ContinuePlaying",
                                                    accentColor = "#FCD34D",
                                                    syncUuid = "system-list-continue-playing",
                                                    showOnScanner = !shownOnScanner
                                                )
                                                snackbarHostState.showSnackbar(
                                                    if (!shownOnScanner) resources.getString(R.string.library_text_list_added_to_scanner)
                                                    else resources.getString(R.string.library_text_list_removed_from_scanner)
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { inset ->
        PagerScaffold(
            continuePlaying,
            isEmpty = {
                InfoLayout(
                    modifier = Modifier.padding(inset),
                    icon = Icons.Rounded.DoneAll,
                    title = { stringResource(R.string.route_continue_playing_empty_title) },
                ) {
                    Text(
                        text = stringResource(R.string.route_continue_playing_empty_text),
                        textAlign = TextAlign.Center
                    )
                }
            }
        ) {
            LazyColumn(
                Modifier
                    .padding(inset)
                    .fillMaxSize(),
                state = when(continuePlaying.itemCount) {
                    0 -> LazyListState()
                    else -> vm.lazyListState
                },
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                items(
                    continuePlaying.itemCount,
                    key = continuePlaying.itemKey { it.episode.id }
                ) {
                    val item = continuePlaying[it] ?: return@items

                    val markedAsPlayed = stringResource(R.string.snackbar_marked_as_played)
                    val resetProgress = stringResource(R.string.snackbar_reset_progress)

                    SwipeableItem(
                        scope = scope,
                        modifier = Modifier.animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
),
                        snackbarHostState = snackbarHostState,
                        shape = app.hushpod.ui.component.model.episode.episodeRowShape(it, continuePlaying.itemCount),
                        startAction = SwipeableItemActions.CheckAction(
                            onAction = {
                                val previousPlayed = item.playState.played
                                val previousState = item.playState.state

                                vm.markAsPlayed(item)

                                SwipeableItemActionResult(
                                    isDismissed = true,
                                    message = markedAsPlayed,
                                    onUndo = {
                                        vm.setPlayState(
                                            item = item,
                                            played = previousPlayed,
                                            state = previousState
                                        )
                                    }
                                )
                            }
                        ),
                        endAction = SwipeableItemActions.ResetAction(
                            onAction = {
                                val previousPlayed = item.playState.played
                                val previousState = item.playState.state

                                vm.resetPlayState(item)

                                SwipeableItemActionResult(
                                    isDismissed = true,
                                    message = resetProgress,
                                    onUndo = {
                                        vm.setPlayState(
                                            item = item,
                                            played = previousPlayed,
                                            state = previousState
                                        )
                                    }
                                )
                            }
                        )
                    ) {
                        PodcastEpisodeListItem(
                            bundle = item.toPodcastEpisodeBundle(),

                            descriptionText = item.episode.podcastTitle,

                            index = it,
                            count = continuePlaying.itemCount,
                            inQueue = item.episode.id in queueEpisodeIds,
                            playerVm = rowPlayerVm,

                            colors = ListItemDefaults.segmentedColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),

                            onClick = {
                                onClickEpisode(item.episode)
                            }
                        )
                    }
                }

                item {
                    FloatingMediaPlayerSpacer()
                }
            }
        }
    }
}