package app.hushpod.ui.route.list

import androidx.compose.ui.res.pluralStringResource
import app.hushpod.ui.theme.expressiveMenuShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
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
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.ui.component.PodiumSnackbarHost
import app.hushpod.ui.component.common.BackButton
import app.hushpod.ui.component.common.BubbleButton
import app.hushpod.ui.component.common.swipeable.SwipeableItem
import app.hushpod.ui.component.common.swipeable.SwipeableItemActionResult
import app.hushpod.ui.component.common.swipeable.SwipeableItemActions
import app.hushpod.ui.component.layout.InfoLayout
import app.hushpod.ui.component.media.FloatingMediaPlayerSpacer
import app.hushpod.ui.component.model.episode.episodeRowShape
import app.hushpod.ui.component.model.list.ListItemListItem
import app.hushpod.ui.dialog.DeleteConfirmationDialog
import app.hushpod.ui.dialog.bottomsheet.ListEditBottomSheet
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.PagerScaffold
import app.hushpod.ui.vm.list.ListViewModel
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ListRoute(
    listId: Int,

    onClickPodcast: (origin: String) -> Unit,
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit,

    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()

    val db = LocalDatabase.current
    val vm = viewModel(key = listId.toString()) { ListViewModel(db, listId) }

    val list = db.lists().get(listId).collectAsState(null)
    val items = vm.items.collectAsLazyPagingItems()

    val systemList = list.value?.systemList()

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val reorderableLazyGridState = rememberReorderableLazyListState(
        vm.lazyListState
    ) { from, to ->
        vm.move(from.index - 1, to.index - 1)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    // S7: one lookup and one Set for the whole list, not one per row.
    val rowPlayerVm = viewModel<app.hushpod.ui.vm.MediaPlayerViewModel>()
    val queueEpisodeIds by remember(rowPlayerVm) {
        androidx.compose.runtime.derivedStateOf { rowPlayerVm.queue.toHashSet() }
    }

    Scaffold(
        Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = {
            PodiumSnackbarHost(snackbarHostState)
        },
        topBar = {
            val settingsRepo = app.hushpod.ui.helper.LocalSettingsRepository.current
            val scannerEnabled by settingsRepo.scanner.scannerEnabled.collectAsState(initial = true)
            val showPlaylistsOnScanner by settingsRepo.scanner.showPlaylistsOnScanner.collectAsState(initial = true)
            val startupDest = settingsRepo.appearance.startupDestination.collectAsState("HOME")
            val isStartup = startupDest.value == "LIST:$listId"
            val context = androidx.compose.ui.platform.LocalContext.current
            val resources = androidx.compose.ui.platform.LocalResources.current
            val playerVm = androidx.lifecycle.viewmodel.compose.viewModel<app.hushpod.ui.vm.MediaPlayerViewModel>()
            var showOverflowMenu by remember { mutableStateOf(false) }

            val onScannerActive = scannerEnabled && showPlaylistsOnScanner && list.value?.showOnScanner == true

            TopAppBar(
                scrollBehavior = scrollBehavior,
                titleHorizontalAlignment = Alignment.CenterHorizontally,
                navigationIcon = {
                    BackButton { onBack() }
                },
                title = {
                    Text(
                        text = systemList?.label?.let { stringResource(it) }
                            ?: list.value?.name ?: "",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                subtitle = {
                    if (items.itemCount > 0 || onScannerActive) {
                        val countLabel = pluralStringResource(
                            R.plurals.library_text_list_items,
                            items.itemCount,
                            items.itemCount
                        )
                        Text(
                            text = if (onScannerActive) "$countLabel · ${stringResource(R.string.library_text_list_on_scanner)}" else countLabel,
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    if(items.itemCount > 0) {
                        BubbleButton(
                            icon = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.library_text_list_play_all)
                        ) {
                            if (scannerEnabled) {
                                playerVm.tuneSource("list:$listId", autoPlay = true)
                            } else {
                                val episodes = items.itemSnapshotList.items
                                    .filter { it.episode != null }
                                    .map { it.toPodcastEpisodeBundle() }
                                if(episodes.isNotEmpty()) {
                                    playerVm.play(context, episodes.first())
                                    episodes.drop(1).forEach { playerVm.enqueue(context, it) }
                                }
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.library_text_list_more_actions))
                        }
                        DropdownMenu(
                            shape = expressiveMenuShape,
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            if (items.itemCount > 0) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_text_list_add_all)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        items.itemSnapshotList.items
                                            .filter { it.episode != null }
                                            .forEach {
                                                playerVm.enqueue(context, it.toPodcastEpisodeBundle())
                                            }
                                    }
                                )
                            }
                            if (scannerEnabled) {
                                val shownOnDial = list.value?.showOnScanner == true
                                DropdownMenuItem(
                                    text = { Text(if (shownOnDial) stringResource(R.string.library_text_list_hide_from_scanner) else stringResource(R.string.library_text_list_show_on_scanner)) },
                                    leadingIcon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        scope.launch {
                                            db.lists().setShowOnScanner(listId, !shownOnDial)
                                            snackbarHostState.showSnackbar(
                                                if (!shownOnDial) resources.getString(R.string.library_text_list_added_to_scanner)
                                                else resources.getString(R.string.library_text_list_removed_from_scanner)
                                            )
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (isStartup) stringResource(R.string.library_text_list_dont_open_at_startup) else stringResource(R.string.library_text_list_open_at_startup)) },
                                leadingIcon = {
                                    Icon(
                                        if (isStartup) Icons.Rounded.Home else Icons.Outlined.Home,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    scope.launch {
                                        val next = if (isStartup) "HOME" else "LIST:$listId"
                                        settingsRepo.appearance.setStartupDestination(next)
                                        snackbarHostState.showSnackbar(
                                            if (isStartup) resources.getString(R.string.library_text_list_opens_home)
                                            else resources.getString(R.string.library_text_list_opens_list)
                                        )
                                    }
                                }
                            )
                            if(list.value?.isSystemList == false) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.dialog_edit_list_title)) },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        vm.listEditBottomSheetState.show(listId)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_text_list_delete)) },
                                    leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        vm.showDeleteDialog.value = true
                                    }
                                )
                            } else if (scannerEnabled && list.value != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_text_list_scanner_appearance)) },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        vm.listEditBottomSheetState.show(listId)
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { inset ->
        PagerScaffold(
            items,
            isEmpty = {
                InfoLayout(
                    modifier = Modifier.padding(inset),
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    title = { stringResource(R.string.route_list_empty_title) },
                ) {
                    Text(
                        text = stringResource(R.string.route_list_empty_text),
                        textAlign = TextAlign.Center
                    )
                }
            }
        ) {
            LazyColumn(
                state = when(items.itemCount) {
                    0 -> LazyListState()
                    else -> vm.lazyListState
                },
                modifier = Modifier
                    .padding(inset)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                item {
                    if(systemList == null) {
                        if((list.value?.description ?: "").isNotBlank()) Column {
                            Text(
                                text = list.value?.description ?: ""
                            )

                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                items(
                    count = items.itemCount,
                    key = items.itemKey { it.listItem.id }
                ) { index ->
                    val item = items[index] ?: return@items

                    ReorderableItem(
                        state = reorderableLazyGridState,
                        key = item.listItem.id
                    ) {
                        val elementDeleted = stringResource(R.string.snackbar_element_deleted)

                        SwipeableItem(
                            scope = scope,
                            snackbarHostState = snackbarHostState,

                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                )
                                .longPressDraggableHandle(),
                            shape = episodeRowShape(index, items.itemCount),
                            endAction = SwipeableItemActions.DeleteAction(label = stringResource(R.string.library_text_list_remove)) {
                                vm.delete(item)

                                SwipeableItemActionResult(
                                    isDismissed = true,
                                    message = elementDeleted,
                                    onUndo = {
                                        vm.restore(item)
                                    }
                                )
                            },
                            content = {
                                ListItemListItem(
                                    listItem = item,

                                    index = index,
                                    count = items.itemCount,
                                    inQueue = item.episode?.id?.let { it in queueEpisodeIds },
                                    playerVm = rowPlayerVm,

                                    colors = ListItemDefaults.segmentedColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ),

                                    onClickPodcast = onClickPodcast,
                                    onClickEpisode = onClickEpisode
                                )
                            },
                        )
                    }
                }

                item {
                    FloatingMediaPlayerSpacer()
                }
            }
        }
    }

    ListEditBottomSheet(
        state = vm.listEditBottomSheetState
    )

    if(vm.showDeleteDialog.value) DeleteConfirmationDialog(
        onDismiss = {
            vm.showDeleteDialog.value = false
        },
        title = stringResource(R.string.library_text_list_delete_title),
        itemName = list.value?.name ?: "",
        additionalText = stringResource(R.string.dialog_delete_confirmation_all_data_will_be_lost),
        onConfirm = {
            vm.deleteList()
            onBack()
        }
    )
}