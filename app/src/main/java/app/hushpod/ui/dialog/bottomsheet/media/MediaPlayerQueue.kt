package app.hushpod.ui.dialog.bottomsheet.media

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.common.SwitchableDynamicMaterialExpressiveTheme
import app.hushpod.ui.component.media.MediaItemListItem
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.local.rememberBookContinues
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.MediaPlayerViewModel
import app.hushpod.utils.getEpisodeId
import app.hushpod.utils.getOrigin
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaPlayerQueueBottomSheet(
    onOpenEpisode: (
        origin: String,
        id: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settingsRepository = LocalSettingsRepository.current
    val vm = viewModel<MediaPlayerViewModel>()
    val enableArtworkColors = settingsRepository.appearance.enableArtworkColors.collectAsState(true)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )

    PlayerArtworkTheme(
        enable = enableArtworkColors.value,
        seedColor = vm.metadataImageSeedColor
    ) {
        ModalBottomSheet(
            sheetState = sheetState,
            onDismissRequest = onDismiss
        ) {
            // Stretch overscroll without the sheet's "stretch, pause, bounce" (see SheetOverscroll).
            SheetOverscroll {
                PlayerSheetBlur()
                UpNextQueueList(
                    showHeader = true,
                    showNowPlayingCard = true,
                    onOpenEpisode = { origin, id ->
                        scope.launch {
                            sheetState.hide()
                            onDismiss()
                            onOpenEpisode(origin, id)
                        }
                    },
                    onAfterPlayFromQueue = {
                        scope.launch {
                            sheetState.hide()
                            onDismiss()
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun UpNextQueueList(
    showHeader: Boolean = true,
    showNowPlayingCard: Boolean = true,
    onOpenEpisode: (origin: String, id: String) -> Unit,
    onAfterPlayFromQueue: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val settingsRepository = LocalSettingsRepository.current
    val vm = viewModel<MediaPlayerViewModel>()
    val tapUpNextToPlay = settingsRepository.behavior.tapUpNextToPlay.collectAsState(true)

    var showClearDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }

    val hasNowPlayingCard = showNowPlayingCard && vm.mediaMetadata != null
    val headerCount = (if (showHeader) 1 else 0) + (if (hasNowPlayingCard) 1 else 0)

    val localQueue = remember { androidx.compose.runtime.mutableStateListOf<androidx.media3.common.MediaItem>() }
    var isDragging by remember { mutableStateOf(false) }
    var dragFromIdx by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    var dragToIdx by remember { androidx.compose.runtime.mutableIntStateOf(-1) }

    LaunchedEffect(vm.queueItems.toList(), isDragging) {
        if (!isDragging) {
            localQueue.clear()
            localQueue.addAll(vm.queueItems)
        }
    }

    val continues = rememberBookContinues(vm)
    val lazyListState = rememberLazyListState()
    val reorderableLazyListState = rememberReorderableLazyListState(
        lazyListState = lazyListState
    ) { from, to ->
        if (from.index >= headerCount && to.index >= headerCount) {
            val fromQ = from.index - headerCount
            val toQ = to.index - headerCount
            if (fromQ in localQueue.indices && toQ in localQueue.indices && fromQ != toQ) {
                if (dragFromIdx == -1) dragFromIdx = fromQ
                dragToIdx = toQ
                localQueue.add(toQ, localQueue.removeAt(fromQ))
                // M10: a tick each time the dragged episode passes another.
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick)
            }
        }
    }

    val removedMessage = stringResource(R.string.lineup_undo_removed_from_up_next)
    val undoLabel = stringResource(R.string.common_action_undo)

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.lineup_clear_dialog_title)) },
            text = { Text(pluralStringResource(R.plurals.lineup_clear_dialog_body, localQueue.size, localQueue.size)) },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        vm.clearQueue()
                        showClearDialog = false
                    }
                ) {
                    Text(stringResource(R.string.lineup_action_clear))
                }
            }
        )
    }

    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = lazyListState,
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            contentPadding = PaddingValues(16.dp)
        ) {
            if (showHeader) {
                item(key = "HEADER") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.scanner_channel_up_next),
                                style = Typography.headlineMediumEmphasized
                            )
                            Text(
                                text = if (vm.queueIndex.isEmpty()) stringResource(R.string.local_queue_empty)
                                else pluralStringResource(R.plurals.player_text_queue_count, vm.queueIndex.size, vm.queueIndex.size),
                                style = Typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (vm.queueIndex.isNotEmpty()) {
                            TextButton(
                                onClick = { showClearDialog = true },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ClearAll,
                                    contentDescription = stringResource(R.string.lineup_action_clear_up_next),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.lineup_action_clear))
                            }
                        }
                    }
                }
            }

            if (hasNowPlayingCard) {
                item(key = "NOW_PLAYING") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShimmerAsyncImage(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                                model = vm.mediaMetadata?.artworkUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.player_text_queue_now_playing),
                                    style = Typography.labelSmallEmphasized
                                )
                                Text(
                                    text = vm.mediaMetadata?.title?.toString() ?: "",
                                    style = Typography.titleMediumEmphasized,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    // The podcast's name. Not subtitle: in the car that line shows ads and chapters.
                                    text = (vm.mediaMetadata?.artist ?: vm.mediaMetadata?.subtitle)?.toString() ?: "",
                                    style = Typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FilledIconButton(
                                onClick = {
                                    if (vm.isPlaying) vm.pause() else vm.play()
                                }
                            ) {
                                Icon(
                                    imageVector = if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (vm.isPlaying) stringResource(R.string.common_action_pause) else stringResource(R.string.common_action_play)
                                )
                            }
                        }
                    }
                }
            }

            if (localQueue.isEmpty()) {
                item(key = "EMPTY") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (continues != null) stringResource(R.string.local_queue_empty) else stringResource(R.string.player_text_queue_nothing_next),
                                style = Typography.titleMediumEmphasized
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = continues?.let { stringResource(R.string.local_queue_next, it.book, it.part) }
                                    ?: stringResource(R.string.player_text_queue_add_hint),
                                style = Typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                items(
                    count = localQueue.size,
                    key = { idx ->
                        localQueue[idx].getEpisodeId().orEmpty().ifBlank { idx.toString() }
                    }
                ) { queueIndexIndex ->
                    val mediaItem = localQueue[queueIndexIndex]
                    val itemKey = mediaItem.getEpisodeId().orEmpty().ifBlank { queueIndexIndex.toString() }

                    ReorderableItem(
                        state = reorderableLazyListState,
                        key = itemKey
                    ) {
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value != SwipeToDismissBoxValue.Settled) {
                                    val removedEpisodeId = mediaItem.getEpisodeId().orEmpty()
                                    val removedQueuePos = localQueue.indexOfFirst {
                                        it.getEpisodeId() == removedEpisodeId
                                    }.takeIf { it >= 0 } ?: queueIndexIndex
                                    if (removedQueuePos in localQueue.indices) {
                                        localQueue.removeAt(removedQueuePos)
                                    }
                                    if (removedEpisodeId.isNotEmpty()) {
                                        vm.dequeue(removedEpisodeId)
                                    }
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val result = snackbarHostState.showSnackbar(
                                            message = removedMessage,
                                            actionLabel = undoLabel,
                                            duration = androidx.compose.material3.SnackbarDuration.Short
                                        )
                                        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                            vm.insertInQueue(removedQueuePos, mediaItem)
                                        }
                                    }
                                    true
                                } else {
                                    false
                                }
                            }
                        )

                        LaunchedEffect(itemKey) {
                            if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                            }
                        }

                        LaunchedEffect(dismissState.targetValue) {
                            if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                            }
                        }

                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {
                                val direction = dismissState.dismissDirection
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(horizontal = 20.dp),
                                    contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
                                        Alignment.CenterStart
                                    } else {
                                        Alignment.CenterEnd
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.common_action_remove_from_queue),
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        ) {
                            MediaItemListItem(
                                modifier = Modifier
                                    .animateItem(
                                        fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                        placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                        fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                    )
                                    .longPressDraggableHandle(
                                        onDragStarted = {
                                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                                            isDragging = true
                                            dragFromIdx = -1
                                            dragToIdx = -1
                                        },
                                        onDragStopped = {
                                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureEnd)
                                            if (dragFromIdx >= 0 && dragToIdx >= 0 && dragFromIdx != dragToIdx) {
                                                vm.moveQueueItem(dragFromIdx, dragToIdx)
                                            }
                                            isDragging = false
                                            dragFromIdx = -1
                                            dragToIdx = -1
                                        }
                                    ),
                                dragModifier = Modifier.draggableHandle(
                                    onDragStarted = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                                        isDragging = true
                                        dragFromIdx = -1
                                        dragToIdx = -1
                                    },
                                    onDragStopped = {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureEnd)
                                        if (dragFromIdx >= 0 && dragToIdx >= 0 && dragFromIdx != dragToIdx) {
                                            vm.moveQueueItem(dragFromIdx, dragToIdx)
                                        }
                                        isDragging = false
                                        dragFromIdx = -1
                                        dragToIdx = -1
                                    }
                                ),
                                mediaItem = mediaItem,
                                index = queueIndexIndex,
                                count = localQueue.size,
                                onOpenDetails = {
                                    onOpenEpisode(
                                        mediaItem.getOrigin().orEmpty(),
                                        mediaItem.getEpisodeId().orEmpty()
                                    )
                                },
                                onClick = {
                                    if (tapUpNextToPlay.value) {
                                        vm.playFromQueue(queueIndexIndex)
                                        onAfterPlayFromQueue()
                                    } else {
                                        onOpenEpisode(
                                            mediaItem.getOrigin().orEmpty(),
                                            mediaItem.getEpisodeId().orEmpty()
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
                if (continues != null) item(key = "BOOK_CONTINUES") {
                    Text(
                        text = stringResource(R.string.local_queue_then, continues.book, continues.part),
                        style = Typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        }
        androidx.compose.material3.SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}