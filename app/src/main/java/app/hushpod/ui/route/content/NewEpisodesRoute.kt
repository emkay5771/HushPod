package app.hushpod.ui.route.content

import app.hushpod.ui.theme.expressiveMenuShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeModel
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
import app.hushpod.ui.vm.home.NewEpisodesViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NewEpisodesRoute(
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()

    val db = LocalDatabase.current
    val activity = androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity
    val vm = viewModel(
        viewModelStoreOwner = activity,
        key = "NEW_EPISODES"
    ) { NewEpisodesViewModel(db) }
    val playerVm = viewModel<app.hushpod.ui.vm.MediaPlayerViewModel>()
    val settingsRepository = app.hushpod.ui.helper.LocalSettingsRepository.current
    val itemSwipeRightAction by settingsRepository.behavior.episodeSwipeRightAction.collectAsStateWithLifecycle(
        app.hushpod.EpisodeSwipeAction.PLAY_NEXT
    )
    val secondaryRightType by settingsRepository.behavior.episodeSwipeRightSecondaryAction.collectAsStateWithLifecycle(
        app.hushpod.EpisodeSwipeAction.PLAY_LAST
    )
    val queueEpisodeIds by androidx.compose.runtime.remember(playerVm) {
        derivedStateOf { playerVm.queue.toHashSet() }
    }

    val newEpisodes = vm.newEpisodes.collectAsLazyPagingItems()
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    var showOverflowMenu by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var showMarkAllConfirm by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val snackbarHostState = remember { SnackbarHostState() }
    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsStateWithLifecycle(initialValue = true)
    val filterListRow by remember(db) { db.lists().get(app.hushpod.api.db.model.SystemLists.NEW_EPISODES.id) }.collectAsStateWithLifecycle(initialValue = null)
    val shownOnScanner = filterListRow?.showOnScanner == true
    val filterTitle = stringResource(R.string.route_new_episodes)
    // Item 1: spins only while the update runs; offline and failed refreshes say so.
    val refreshState = app.hushpod.ui.component.common.rememberPodcastRefreshState(snackbarHostState)

    if (showMarkAllConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showMarkAllConfirm = false },
            title = { Text(stringResource(R.string.library_text_mark_all_title)) },
            text = { Text(stringResource(R.string.library_text_mark_all_new_text)) },
            confirmButton = {
                androidx.compose.material3.Button(onClick = {
                    showMarkAllConfirm = false
                    vm.markAllPlayed()
                    scope.launch {
                        snackbarHostState.showSnackbar(resources.getString(R.string.library_text_marked_all))
                    }
                }) { Text(stringResource(R.string.common_action_mark_as_played)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showMarkAllConfirm = false }) { Text(stringResource(R.string.common_action_cancel)) }
            }
        )
    }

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
                    if(newEpisodes.itemCount > 0) {
                        app.hushpod.ui.component.common.BubbleButton(
                            icon = androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.library_text_list_play_all)
                        ) {
                            if (scannerEnabled && shownOnScanner) {
                                playerVm.tuneSource("list:${app.hushpod.api.db.model.SystemLists.NEW_EPISODES.id}", autoPlay = true)
                            } else {
                                val episodes = newEpisodes.itemSnapshotList.items
                                if (episodes.isNotEmpty()) {
                                    playerVm.play(context, episodes.first())
                                    episodes.drop(1).forEach { playerVm.enqueue(context, it) }
                                }
                            }
                        }
                    }
                    if (newEpisodes.itemCount > 0 || scannerEnabled) {
                        androidx.compose.foundation.layout.Box {
                            androidx.compose.material3.IconButton(onClick = { showOverflowMenu = true }) {
                                androidx.compose.material3.Icon(
                                    androidx.compose.material.icons.Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.library_text_list_more_actions)
                                )
                            }
                            androidx.compose.material3.DropdownMenu(
                                shape = expressiveMenuShape,
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                if (newEpisodes.itemCount > 0) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(stringResource(R.string.library_text_list_add_all)) },
                                        leadingIcon = {
                                            androidx.compose.material3.Icon(
                                                androidx.compose.material.icons.Icons.AutoMirrored.Rounded.PlaylistAdd,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            newEpisodes.itemSnapshotList.items.forEach {
                                                playerVm.enqueue(context, it)
                                            }
                                        }
                                    )
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(stringResource(R.string.library_text_mark_all)) },
                                        leadingIcon = {
                                            androidx.compose.material3.Icon(
                                                androidx.compose.material.icons.Icons.Rounded.Done,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showMarkAllConfirm = true
                                        }
                                    )
                                }
                                if (scannerEnabled) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(if (shownOnScanner) stringResource(R.string.library_text_list_hide_from_scanner) else stringResource(R.string.library_text_list_show_on_scanner)) },
                                        leadingIcon = {
                                            androidx.compose.material3.Icon(
                                                androidx.compose.material.icons.Icons.Rounded.Radio,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            scope.launch {
                                                db.lists().setSmartFilterOnScanner(
                                                    id = app.hushpod.api.db.model.SystemLists.NEW_EPISODES.id,
                                                    name = filterTitle,
                                                    iconId = "NewEpisodes",
                                                    accentColor = "#93C5FD",
                                                    syncUuid = "system-list-new-episodes",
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
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = refreshState.isRefreshing,
            state = pullState,
            onRefresh = { refreshState.refresh() },
            indicator = {
                androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = refreshState.isRefreshing,
                    modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter)
                )
            },
            modifier = Modifier
                .padding(inset)
                .fillMaxSize()
        ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.fillMaxSize()
        ) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.FilterChip(
                    selected = vm.excludePlayed.value,
                    onClick = { vm.excludePlayed.value = !vm.excludePlayed.value },
                    label = { Text(stringResource(R.string.library_text_filter_exclude_played)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = vm.onlyInProgress.value,
                    onClick = { vm.onlyInProgress.value = !vm.onlyInProgress.value },
                    label = { Text(stringResource(R.string.library_text_in_progress)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = vm.onlyDownloaded.value,
                    onClick = { vm.onlyDownloaded.value = !vm.onlyDownloaded.value },
                    label = { Text(stringResource(R.string.common_downloaded)) }
                )
            }

            PagerScaffold(
                newEpisodes,
                isEmpty = {
                    InfoLayout(
                        modifier = Modifier.fillMaxSize(),
                        icon = Icons.Rounded.Verified,
                        title = { stringResource(R.string.route_new_episodes_empty_title) },
                    ) {
                        Text(
                            text = stringResource(R.string.route_new_episodes_empty_text),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            ) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = vm.lazyListState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    items(
                        newEpisodes.itemCount,
                        key = newEpisodes.itemKey { it.episode.id },
                        contentType = { "episode" }
                    ) {
                        val item = newEpisodes[it] ?: return@items
                        val inQueue = item.episode.id in queueEpisodeIds

                        SwipeableItem(
                            scope = scope,
                            modifier = Modifier.animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
),
                            snackbarHostState = snackbarHostState,
                            shape = app.hushpod.ui.component.model.episode.episodeRowShape(it, newEpisodes.itemCount),
                            startAction = app.hushpod.ui.component.common.swipeable.buildEpisodeSwipeAction(
                                actionType = itemSwipeRightAction,
                                bundle = item,
                                playerVm = playerVm,
                                inQueue = inQueue,
                                onMarkPlayed = { markPlayed ->
                                    vm.markPlayed(item, markPlayed)
                                    if (markPlayed) {
                                        playerVm.removeEpisodeFromPlaybackAndQueue(item.episode.id)
                                    }
                                }
                            ),
                            secondaryStartAction = app.hushpod.ui.component.common.swipeable.buildEpisodeSwipeAction(
                                actionType = app.hushpod.ui.component.common.swipeable.consolidateSecondarySwipeAction(
                                    primary = itemSwipeRightAction,
                                    secondary = secondaryRightType,
                                    inQueue = inQueue
                                ),
                                bundle = item,
                                playerVm = playerVm,
                                inQueue = inQueue,
                                onMarkPlayed = { markPlayed ->
                                    vm.markPlayed(item, markPlayed)
                                    if (markPlayed) {
                                        playerVm.removeEpisodeFromPlaybackAndQueue(item.episode.id)
                                    }
                                }
                            ),
                            endAction = SwipeableItemActions.CheckAction(
                                isChecked = item.playState?.played == true,
                                onAction = {
                                    val markPlayed = !(item.playState?.played ?: false)
                                    vm.markPlayed(item, markPlayed)
                                    if (markPlayed) {
                                        playerVm.removeEpisodeFromPlaybackAndQueue(item.episode.id)
                                    }

                                    SwipeableItemActionResult(
                                        isDismissed = vm.excludePlayed.value && markPlayed,
                                        message = resources.getString(
                                            if (markPlayed) R.string.snackbar_marked_as_played else R.string.snackbar_marked_as_unplayed
                                        ),
                                        onUndo = {
                                            vm.markPlayed(item, !markPlayed)
                                        }
                                    )
                                }
                            ),
                        content = {
                            PodcastEpisodeListItem(
                                bundle = item,

                                descriptionText = item.episode.podcastTitle,

                                index = it,
                                count = newEpisodes.itemCount,
                                inQueue = inQueue,
                                playerVm = playerVm,

                                colors = ListItemDefaults.segmentedColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                ),

                                onClick = {
                                    onClickEpisode(item.episode)
                                }
                            )
                        },
                    )
                }

                item {
                    FloatingMediaPlayerSpacer()
                }
            }
        }
        }
    }
}
}