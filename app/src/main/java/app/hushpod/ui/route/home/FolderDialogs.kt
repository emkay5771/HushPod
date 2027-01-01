package app.hushpod.ui.route.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.hushpod.R
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.runtime.collectAsState
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.scanner.NewStationWizardSheet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hushpod.PodcastFolder
import app.hushpod.PodcastGridOrganization
import app.hushpod.SubscriptionsBadgeMode
import app.hushpod.api.db.model.PodcastSubscriptionBundle
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.model.SubscriptionCard
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.theme.Typography

@Composable
fun CreateFolderDialog(
    allSubscriptions: List<PodcastSubscriptionBundle>,
    onDismiss: () -> Unit,
    onCreated: (PodcastFolder) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    val selectedOrigins = remember { mutableStateListOf<String>() }
    val unnamedFolder = stringResource(R.string.local_info_folder)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_text_folder_new)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.library_text_folder_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.library_text_folder_select_podcasts), style = Typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    items(allSubscriptions, key = { it.podcast.origin }) { bundle ->
                        val checked = bundle.podcast.origin in selectedOrigins
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedOrigins.remove(bundle.podcast.origin)
                                    else selectedOrigins.add(bundle.podcast.origin)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selectedOrigins.add(bundle.podcast.origin)
                                    else selectedOrigins.remove(bundle.podcast.origin)
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            ShimmerAsyncImage(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                model = bundle.podcast.imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                targetSizePx = 96
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = bundle.podcast.fetchTitle(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val created = PodcastGridOrganization.createFolder(
                        context = context,
                        name = name.ifBlank { unnamedFolder },
                        colorIndex = (System.currentTimeMillis() % 6).toInt(),
                        initialOrigins = selectedOrigins.toList()
                    )
                    onCreated(created)
                }
            ) {
                Text(stringResource(R.string.common_action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FolderBottomSheet(
    folder: PodcastFolder,
    folderSubscriptions: List<PodcastSubscriptionBundle>,
    allSubscriptions: List<PodcastSubscriptionBundle>,
    badgeMode: SubscriptionsBadgeMode,
    onDismiss: () -> Unit,
    onClickPodcast: (String) -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptic = LocalHapticFeedback.current
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    var showRenameDialog by remember { mutableStateOf(false) }
    var showAddPodcastsDialog by remember { mutableStateOf(false) }
    var showMakeStationWizard by remember { mutableStateOf(false) }
    var isEditing by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        SheetOverscroll {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = folder.name,
                    style = Typography.titleLargeEmphasized,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (folderSubscriptions.isNotEmpty()) {
                    TextButton(onClick = { isEditing = !isEditing }) {
                        Text(if (isEditing) stringResource(R.string.common_done) else stringResource(R.string.common_action_edit))
                    }
                }
                if (scannerEnabled && folderSubscriptions.isNotEmpty()) {
                    IconButton(onClick = { showMakeStationWizard = true }) {
                        Icon(Icons.Rounded.Radio, contentDescription = stringResource(R.string.library_text_folder_make_station))
                    }
                }
                IconButton(onClick = { showAddPodcastsDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.library_text_folder_add_podcasts))
                }
                IconButton(onClick = { showRenameDialog = true }) {
                    Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.library_text_folder_rename))
                }
                IconButton(onClick = {
                    PodcastGridOrganization.deleteFolder(context, folder.id)
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.library_text_folder_delete))
                }
            }

            if (folderSubscriptions.isEmpty()) {
                Text(
                    text = stringResource(R.string.library_text_folder_empty),
                    style = Typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else if (isEditing) {
                // I15: drag to reorder (the reorderable library), instead of arrow buttons.
                // A local copy moves at once; each move is saved straight away as well.
                var ordered by remember(folderSubscriptions) { mutableStateOf(folderSubscriptions) }
                val editListState = rememberLazyListState()
                val reorderState = rememberReorderableLazyListState(editListState) { from, to ->
                    if (from.index !in ordered.indices || to.index !in ordered.indices) return@rememberReorderableLazyListState
                    val list = ordered.toMutableList()
                    val moved = list.removeAt(from.index)
                    list.add(to.index, moved)
                    ordered = list
                    PodcastGridOrganization.moveFolderPodcast(
                        context,
                        folder.id,
                        moved.podcast.origin,
                        to.index - from.index
                    )
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
                LazyColumn(
                    state = editListState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(ordered.size, key = { ordered[it].podcast.origin }) { idx ->
                        val bundle = ordered[idx]
                        val title = bundle.podcast.fetchTitle()
                        val moveUp = stringResource(R.string.station_editor_move_up, title)
                        val moveDown = stringResource(R.string.station_editor_move_down, title)
                        ReorderableItem(reorderState, key = bundle.podcast.origin) { isDragging ->
                            val elevation by animateDpAsState(
                        targetValue = if (isDragging) 6.dp else 0.dp,
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        label = "folderPodcastDrag"
                    )
                            androidx.compose.material3.Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shadowElevation = elevation,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        // Dragging needs a gesture; TalkBack gets move actions.
                                        customActions = buildList {
                                            if (idx > 0) add(CustomAccessibilityAction(moveUp) {
                                                PodcastGridOrganization.moveFolderPodcast(context, folder.id, bundle.podcast.origin, -1)
                                                true
                                            })
                                            if (idx < ordered.lastIndex) add(CustomAccessibilityAction(moveDown) {
                                                PodcastGridOrganization.moveFolderPodcast(context, folder.id, bundle.podcast.origin, 1)
                                                true
                                            })
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ShimmerAsyncImage(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                        model = bundle.podcast.imageUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        targetSizePx = 128
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = title,
                                        style = Typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            PodcastGridOrganization.removePodcastFromFolder(
                                                context,
                                                bundle.podcast.origin,
                                                folder.id
                                            )
                                        }
                                    ) {
                                        Icon(
                                            Icons.Rounded.RemoveCircleOutline,
                                            contentDescription = stringResource(R.string.library_text_folder_remove_podcast, title)
                                        )
                                    }
                                    Icon(
                                        Icons.Rounded.DragHandle,
                                        contentDescription = stringResource(R.string.library_text_folder_drag, title),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .padding(12.dp)
                                            .draggableHandle(
                                                onDragStarted = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                },
                                                onDragStopped = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                                }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(folderSubscriptions.size, key = { folderSubscriptions[it].podcast.origin }) { idx ->
                        val bundle = folderSubscriptions[idx]
                        SubscriptionCard(
                            bundle = bundle,
                            badgeMode = badgeMode,
                            fillCell = true,
                            showTitles = true,
                            onClick = {
                                onDismiss()
                                onClickPodcast(bundle.podcast.origin)
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        }
    }

    if (showRenameDialog) {
        var newName by remember { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.library_text_folder_rename)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    PodcastGridOrganization.renameFolder(context, folder.id, newName)
                    showRenameDialog = false
                }) { Text(stringResource(R.string.common_action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text(stringResource(R.string.common_action_cancel)) }
            }
        )
    }

    if (showAddPodcastsDialog) {
        val currentOrigins = folder.origins.toSet()
        val available = allSubscriptions.filterNot { it.podcast.origin in currentOrigins }
        AlertDialog(
            onDismissRequest = { showAddPodcastsDialog = false },
            title = { Text(stringResource(R.string.library_text_folder_add_to, folder.name)) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                ) {
                    items(available, key = { it.podcast.origin }) { bundle ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    PodcastGridOrganization.addPodcastToFolder(
                                        context,
                                        bundle.podcast.origin,
                                        folder.id
                                    )
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShimmerAsyncImage(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                model = bundle.podcast.imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                targetSizePx = 96
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = bundle.podcast.fetchTitle(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddPodcastsDialog = false }) { Text(stringResource(R.string.common_done)) }
            }
        )
    }

    if (showMakeStationWizard) {
        NewStationWizardSheet(
            db = db,
            settingsRepository = settingsRepository,
            initialFolder = folder,
            onStationCreated = { created, _ ->
                showMakeStationWizard = false
                android.widget.Toast.makeText(
                    context,
                    if (created.sourceFolderId == folder.id) {
                        resources.getString(R.string.library_text_folder_station_created_linked, created.name, folder.name)
                    } else {
                        resources.getString(R.string.library_text_folder_station_created, created.name)
                    },
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showMakeStationWizard = false }
        )
    }
}

@Composable
fun MoveToFolderDialog(
    podcastOrigin: String,
    podcastTitle: String,
    folders: List<PodcastFolder>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val currentFolder = folders.firstOrNull { podcastOrigin in it.origins }
    var newFolderName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.library_text_folder_move_title, podcastTitle),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (currentFolder != null) {
                    TextButton(
                        onClick = {
                            PodcastGridOrganization.removePodcastFromFolder(
                                context,
                                podcastOrigin,
                                currentFolder.id
                            )
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.library_text_folder_remove_from, currentFolder.name))
                    }
                }
                if (folders.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                    ) {
                        items(folders, key = { it.id }) { folder ->
                            val isHere = folder.id == currentFolder?.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isHere) {
                                        PodcastGridOrganization.addPodcastToFolder(
                                            context,
                                            podcastOrigin,
                                            folder.id
                                        )
                                        onDismiss()
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = folder.name,
                                    style = Typography.bodyLarge,
                                    color = if (isHere) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                if (isHere) {
                                    Text(
                                        text = stringResource(R.string.billing_current_badge),
                                        style = Typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it },
                        label = { Text(stringResource(R.string.library_text_folder_new)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        enabled = newFolderName.isNotBlank(),
                        onClick = {
                            PodcastGridOrganization.createFolder(
                                context = context,
                                name = newFolderName.trim(),
                                colorIndex = (System.currentTimeMillis() % 6).toInt(),
                                initialOrigins = listOf(podcastOrigin)
                            )
                            onDismiss()
                        }
                    ) {
                        Text(stringResource(R.string.common_action_create))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.hours_close)) }
        }
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OrganizeFoldersDialog(
    folders: List<PodcastFolder>,
    onDismiss: () -> Unit,
    onCreateNewFolder: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_text_folder_organize)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (folders.isEmpty()) {
                    Text(
                        text = stringResource(R.string.library_text_folder_none),
                        style = Typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = stringResource(R.string.library_text_folder_drag_hint),
                        style = Typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    // I15: drag to reorder (the reorderable library), instead of arrow buttons.
                    // A local copy moves at once; each move is saved straight away as well.
                    var ordered by remember(folders) { mutableStateOf(folders) }
                    val listState = rememberLazyListState()
                    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
                        if (from.index !in ordered.indices || to.index !in ordered.indices) return@rememberReorderableLazyListState
                        val list = ordered.toMutableList()
                        val moved = list.removeAt(from.index)
                        list.add(to.index, moved)
                        ordered = list
                        PodcastGridOrganization.moveFolder(context, moved.id, to.index - from.index)
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(ordered.size, key = { ordered[it].id }) { idx ->
                            val folder = ordered[idx]
                            val moveUp = stringResource(R.string.station_editor_move_up, folder.name)
                            val moveDown = stringResource(R.string.station_editor_move_down, folder.name)
                            ReorderableItem(reorderState, key = folder.id) { isDragging ->
                                val elevation by animateDpAsState(
                            targetValue = if (isDragging) 6.dp else 0.dp,
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "folderDrag"
                        )
                                androidx.compose.material3.Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                                    shadowElevation = elevation,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics {
                                            // Dragging needs a gesture; TalkBack gets move actions.
                                            customActions = buildList {
                                                if (idx > 0) add(CustomAccessibilityAction(moveUp) {
                                                    PodcastGridOrganization.moveFolder(context, folder.id, -1)
                                                    true
                                                })
                                                if (idx < ordered.lastIndex) add(CustomAccessibilityAction(moveDown) {
                                                    PodcastGridOrganization.moveFolder(context, folder.id, 1)
                                                    true
                                                })
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Rounded.DragHandle,
                                            contentDescription = stringResource(R.string.library_text_folder_drag, folder.name),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .padding(12.dp)
                                                .draggableHandle(
                                                    onDragStarted = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                    },
                                                    onDragStopped = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                                    }
                                                )
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = folder.name,
                                                style = Typography.bodyLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = pluralStringResource(
                                                    R.plurals.card_station_podcasts,
                                                    folder.origins.size,
                                                    folder.origins.size
                                                ),
                                                style = Typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { PodcastGridOrganization.deleteFolder(context, folder.id) }
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.library_text_folder_delete_named, folder.name))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_done)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onCreateNewFolder()
                }
            ) {
                Text(stringResource(R.string.library_text_folder_new))
            }
        }
    )
}
