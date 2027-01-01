package app.hushpod.ui.route.downloads

import androidx.compose.ui.res.pluralStringResource
import app.hushpod.ui.theme.expressiveMenuShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.SystemLists
import app.hushpod.ui.component.common.BackButton
import app.hushpod.ui.component.layout.InfoLayout
import app.hushpod.ui.component.media.FloatingMediaPlayerSpacer
import app.hushpod.ui.component.model.episode.PodcastEpisodeListItem
import app.hushpod.ui.formatFileSize
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.PagerScaffold
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.DownloadsViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DownloadsRoute(
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit,
    onBack: () -> Unit
) {
    val db = LocalDatabase.current
    val vm = viewModel { DownloadsViewModel(db) }

    val totalSize = vm.totalSize.collectAsState(0L)
    val pager = remember { vm.downloads }.collectAsLazyPagingItems()

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showRemovePlayedConfirm by remember { androidx.compose.runtime.mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    // S7: one lookup and one Set for the whole list, not one per row.
    val playerVm = androidx.lifecycle.viewmodel.compose.viewModel<app.hushpod.ui.vm.MediaPlayerViewModel>()
    val queueEpisodeIds by remember(playerVm) {
        androidx.compose.runtime.derivedStateOf { playerVm.queue.toHashSet() }
    }

    val playedDownloads = pager.itemSnapshotList.items.mapNotNull { item ->
        val ep = item.episode ?: return@mapNotNull null
        if (item.download.state == PodcastEpisodeDownloadState.DOWNLOADED.value &&
            item.playState?.played == true
        ) ep else null
    }

    if (showRemovePlayedConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showRemovePlayedConfirm = false },
            title = {
                Text(
                    pluralStringResource(
                        R.plurals.library_text_downloads_remove_played_title,
                        playedDownloads.size,
                        playedDownloads.size
                    )
                )
            },
            text = { Text(stringResource(R.string.library_text_downloads_remove_played_text)) },
            confirmButton = {
                androidx.compose.material3.Button(onClick = {
                    showRemovePlayedConfirm = false
                    // Item 2: never delete the file the player is using.
                    val toRemove = playedDownloads.filter { it.id != playerVm.metadataEpisodeId }
                    val removedCount = toRemove.size
                    scope.launch {
                        toRemove.forEach { ep ->
                            app.hushpod.manager.DownloadManager.deleteEpisodeDownload(
                                context = context,
                                db = db,
                                episode = ep
                            )
                        }
                        snackbarHostState.showSnackbar(
                            resources.getQuantityString(
                                R.plurals.library_text_downloads_removed_played,
                                removedCount,
                                removedCount
                            )
                        )
                    }
                }) { Text(stringResource(R.string.lineup_swipe_remove)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showRemovePlayedConfirm = false }) { Text(stringResource(R.string.common_action_cancel)) }
            }
        )
    }

    Scaffold(
        Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { app.hushpod.ui.component.PodiumSnackbarHost(snackbarHostState) },
        topBar = {
            // I14: M3 Expressive flexible top bar like Home's: centred title, count and size as
            // a subtitle, one primary action and the rest in an overflow menu.
            val settingsRepo = app.hushpod.ui.helper.LocalSettingsRepository.current
            val scannerEnabled by settingsRepo.scanner.scannerEnabled.collectAsState(initial = true)
            val showPlaylistsOnScanner by settingsRepo.scanner.showPlaylistsOnScanner.collectAsState(initial = true)
            val filterListRow by remember(db) { db.lists().get(SystemLists.DOWNLOADS.id) }.collectAsState(initial = null)
            val shownOnScanner = filterListRow?.showOnScanner == true
            val onScannerActive = scannerEnabled && showPlaylistsOnScanner && shownOnScanner
            val filterTitle = stringResource(R.string.route_downloads)
            var showOverflowMenu by remember { androidx.compose.runtime.mutableStateOf(false) }
            TopAppBar(
                scrollBehavior = scrollBehavior,
                titleHorizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                navigationIcon = {
                    BackButton { onBack() }
                },
                title = {
                    Text(
                        text = filterTitle,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                subtitle = {
                    val count = pager.itemCount
                    if (count > 0 || onScannerActive) {
                        val countText = pluralStringResource(R.plurals.car_station_episodes, count, count)
                        val base = if (count > 0 && totalSize.value > 0L) "$countText · ${formatFileSize(totalSize.value)}" else if (count > 0) countText else ""
                        Text(
                            text = when {
                                base.isNotEmpty() && onScannerActive -> "$base · ${stringResource(R.string.library_text_list_on_scanner)}"
                                onScannerActive -> stringResource(R.string.library_text_list_on_scanner)
                                else -> base
                            },
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    if (pager.itemCount > 0) {
                        app.hushpod.ui.component.common.BubbleButton(
                            icon = androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.library_text_list_play_all)
                        ) {
                            if (scannerEnabled && shownOnScanner) {
                                playerVm.tuneSource("list:${SystemLists.DOWNLOADS.id}", autoPlay = true)
                            } else {
                                val episodes = pager.itemSnapshotList.items
                                    .mapNotNull { item ->
                                        val ep = item.episode ?: return@mapNotNull null
                                        if (item.download.state != PodcastEpisodeDownloadState.DOWNLOADED.value) return@mapNotNull null
                                        PodcastEpisodeBundle(ep, item.playState, item.download)
                                    }
                                if (episodes.isNotEmpty()) {
                                    playerVm.play(context, episodes.first())
                                    episodes.drop(1).forEach { playerVm.enqueue(context, it) }
                                }
                            }
                        }
                    }
                    if (pager.itemCount > 0 || scannerEnabled) {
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
                                if (pager.itemCount > 0) {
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
                                            pager.itemSnapshotList.items
                                                .mapNotNull { item ->
                                                    val ep = item.episode ?: return@mapNotNull null
                                                    if (item.download.state != PodcastEpisodeDownloadState.DOWNLOADED.value) return@mapNotNull null
                                                    PodcastEpisodeBundle(ep, item.playState, item.download)
                                                }
                                                .forEach {
                                                    playerVm.enqueue(context, it)
                                                }
                                        }
                                    )
                                }
                                if (scannerEnabled) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(if (shownOnScanner) stringResource(R.string.library_text_list_hide_from_scanner) else stringResource(R.string.library_text_list_show_on_scanner)) },
                                        leadingIcon = {
                                            androidx.compose.material3.Icon(
                                                Icons.Rounded.Radio,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            scope.launch {
                                                db.lists().setSmartFilterOnScanner(
                                                    id = SystemLists.DOWNLOADS.id,
                                                    name = filterTitle,
                                                    iconId = "Downloads",
                                                    accentColor = "#86EFAC",
                                                    syncUuid = "system-list-downloads",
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
                                if (playedDownloads.isNotEmpty()) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(stringResource(R.string.library_text_downloads_remove_played)) },
                                        leadingIcon = {
                                            androidx.compose.material3.Icon(
                                                androidx.compose.material.icons.Icons.Rounded.Delete,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showRemovePlayedConfirm = true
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
            pager,
            isEmpty = {
                InfoLayout(
                    modifier = Modifier.padding(inset),
                    icon = Icons.Rounded.Cloud,
                    title = { stringResource(R.string.route_downloads_empty_title) },
                ) {
                    Text(
                        text = stringResource(R.string.route_downloads_empty_text),
                        textAlign = TextAlign.Center
                    )
                }
            }
        ) {
            LazyColumn(
                Modifier
                    .padding(inset)
                    .fillMaxSize(),
                state = when(pager.itemCount) {
                    0 -> LazyListState()
                    else -> vm.lazyListState
                },
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                items(
                    count = pager.itemCount,
                    key = pager.itemKey { it.download.episodeId }
                ) {
                    val bundle = pager[it] ?: return@items
                    val episode = bundle.episode ?: return@items

                    PodcastEpisodeListItem(
                        modifier = Modifier.animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
),
                        inQueue = episode.id in queueEpisodeIds,
                        playerVm = playerVm,

                        bundle = PodcastEpisodeBundle(
                            episode = episode,
                            playState = bundle.playState,
                            download = bundle.download
                        ),

                        descriptionText = episode.podcastTitle,

                        trailingContent = {
                            if(bundle.download.state != PodcastEpisodeDownloadState.NOT_DOWNLOADED.value) {
                                val liveProgress = remember(episode.id) {
                                    app.hushpod.api.download.DownloadTracker.observe(episode.id)
                                }.collectAsState(initial = null).value
                                val badgeColors = when (bundle.download.state) {
                                    PodcastEpisodeDownloadState.DOWNLOADING.value ->
                                        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                                    PodcastEpisodeDownloadState.FAILED.value ->
                                        MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                                    else ->
                                        MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Surface(
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                                    color = badgeColors.first,
                                    contentColor = badgeColors.second
                                ) {
                                    Text(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        text = when(bundle.download.state) {
                                            PodcastEpisodeDownloadState.DOWNLOADING.value ->
                                                formatFileSize(liveProgress?.progressBytes ?: bundle.download.progress)
                                            PodcastEpisodeDownloadState.FAILED.value ->
                                                stringResource(R.string.library_text_downloads_failed)
                                            else ->
                                                formatFileSize(bundle.download.size)
                                        },
                                        style = Typography.labelSmall.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                        },

                        index = it,
                        count = pager.itemCount,

                        colors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ),

                        onClick = {
                            onClickEpisode(episode)
                        }
                    )
                }

                item {
                    FloatingMediaPlayerSpacer()
                }
            }
        }
    }
}