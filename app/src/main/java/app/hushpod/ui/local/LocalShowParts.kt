package app.hushpod.ui.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.R
import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.LocalOrder
import app.hushpod.api.db.model.LocalShowModel
import app.hushpod.api.db.model.LocalShowSize
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.local.BookFilter
import app.hushpod.local.BookPlace
import app.hushpod.local.LocalAudioManager
import app.hushpod.ui.component.DetailsList
import app.hushpod.ui.component.DetailsListItemModel
import app.hushpod.ui.component.settings.SettingsGroupPosition
import app.hushpod.ui.component.settings.SettingsGroupSurface
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.formatFileSize
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.route.settings.pane.PlusAccess
import app.hushpod.ui.route.settings.pane.rememberPlusAccess
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What the big button on a show's page does. */
internal enum class LocalPlayButton { START, CONTINUE, PAUSE, PLAY_AGAIN }

/** Start, Continue or Pause: where a podcast's page has Subscribe. */
@Composable
internal fun LocalPlayShowButton(show: LocalShowModel, playerVm: MediaPlayerViewModel) {
    val context = LocalContext.current
    val db = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val parts by remember(show.origin) { db.localAudio().observePartsInOrder(show.origin) }
        .collectAsStateWithLifecycle(initialValue = null)
    val all = parts ?: return
    val playing = all.firstOrNull { it.episode.id == playerVm.metadataEpisodeId }
    val next = BookPlace.resume(all)
    val button = when {
        playing != null && playerVm.isPlaying -> LocalPlayButton.PAUSE
        playing != null -> LocalPlayButton.CONTINUE
        next == null -> LocalPlayButton.PLAY_AGAIN
        all.any { it.playState?.played == true || (it.playState?.state ?: 0) > 0 } -> LocalPlayButton.CONTINUE
        else -> LocalPlayButton.START
    }

    LocalPlayShowButton(
        button = button,
        enabled = !show.missing && all.isNotEmpty(),
        onClick = {
            when {
                button == LocalPlayButton.PAUSE -> playerVm.pause()
                playing != null && playerVm.canResumeCurrentEpisode -> playerVm.play()
                else -> (playing ?: next)?.let { playerVm.play(context, it) } ?: scope.launch {
                    // From the top: with every part still marked as played, it would stop after the first.
                    db.localAudio().markAllUnplayed(show.origin)
                    db.localAudio().partsInOrder(show.origin).firstOrNull()?.let { playerVm.play(context, it) }
                }
            }
        }
    )
}

@Composable
internal fun LocalPlayShowButton(button: LocalPlayButton, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled) {
        Icon(
            when (button) {
                LocalPlayButton.PAUSE -> Icons.Rounded.Pause
                LocalPlayButton.PLAY_AGAIN -> Icons.Rounded.Replay
                else -> Icons.Rounded.PlayArrow
            },
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize)
        )
        Text(
            stringResource(
                when (button) {
                    LocalPlayButton.START -> R.string.local_start
                    LocalPlayButton.CONTINUE -> R.string.local_continue
                    LocalPlayButton.PAUSE -> R.string.local_pause
                    LocalPlayButton.PLAY_AGAIN -> R.string.local_play_again
                }
            ),
            modifier = Modifier.padding(start = ButtonDefaults.IconSpacing)
        )
    }
}

/** "PART 2 OF 11" on the show's own page. */
@Composable
internal fun localRowOverline(bundle: PodcastEpisodeBundle, kind: LocalKind?, count: Int): String =
    if (kind == null) "" else localPositionLabel(bundle.episode, kind, count)

/** "· 12 chapters" after a file's length. */
@Composable
internal fun LocalRowChapters(episodeId: String) {
    val count = rememberChapterCount(episodeId)
    if (count > 1) {
        Text(
            "· ${chapterCountLabel(count)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
internal fun rememberLocalSize(origin: String): LocalShowSize? {
    val db = LocalDatabase.current
    val size by remember(origin) { db.localAudio().observeSize(origin) }.collectAsStateWithLifecycle(initialValue = null)
    return size
}

/** The Info tab of a folder show. */
@Composable
internal fun LocalShowInfo(show: LocalShowModel, size: LocalShowSize?, plus: PlusAccess = rememberPlusAccess()) {
    Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            DetailsList(
                items = listOfNotNull(
                    DetailsListItemModel(Icons.Rounded.Folder, R.string.local_info_folder, show.folderPath),
                    size?.let {
                        DetailsListItemModel(
                            Icons.Rounded.Storage,
                            R.string.local_info_size,
                            "${pluralStringResource(R.plurals.local_files, it.files, it.files)}, ${formatFileSize(it.bytes)}"
                        )
                    },
                    DetailsListItemModel(
                        if (show.bleep) Icons.Rounded.Shield else Icons.Rounded.RemoveModerator,
                        R.string.local_filter_info_bleeping,
                        stringResource(if (show.bleep) R.string.local_filter_info_on else R.string.local_filter_info_off)
                    ),
                    DetailsListItemModel(
                        Icons.Rounded.Subtitles,
                        R.string.local_filter_reading,
                        stringResource(
                            when {
                                !plus.locked -> R.string.local_filter_info_reading_plus
                                HushCastCloudFeature.plusOnlyOnPlay -> R.string.plus_on_play_locked
                                else -> R.string.local_filter_info_reading_free
                            }
                        )
                    ),
                    DetailsListItemModel(
                        Icons.Rounded.Block,
                        R.string.local_info_not_working,
                        stringResource(R.string.local_filter_info_no_ads)
                    ),
                    if (plus.hasPlus) {
                        DetailsListItemModel(
                            Icons.Rounded.Computer,
                            R.string.local_info_web,
                            stringResource(R.string.local_info_web_text)
                        )
                    } else {
                        null
                    }
                )
            )
        }
    }
}

@Composable
internal fun LocalMarkAllDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mark all as played?") },
        text = { Text(stringResource(R.string.local_mark_all_text, name)) },
        confirmButton = { Button(onClick = onConfirm) { Text("Mark as played") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_action_cancel)) } }
    )
}

@Composable
internal fun LocalRemoveDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.local_remove_title, name)) },
        text = { Text(stringResource(R.string.local_remove_text)) },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.local_remove_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_action_cancel)) } }
    )
}

/** Changes made on the way out of a sheet have to outlive it. */
private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** A folder show's own settings, in place of the ones for a feed. */
internal fun LazyListScope.localShowSettings(
    podcast: PodcastModel,
    show: LocalShowModel,
    files: Int,
    header: String,
    filter: BookFilter?
) {
    settingsGroup(header = header, key = "details", spaceAbove = 0.dp) {
        row { pos ->
            val context = LocalContext.current
            val db = LocalDatabase.current
            NameRow(pos, podcast.title) { name ->
                settingsScope.launch { LocalAudioManager(context, db).rename(podcast.origin, name) }
            }
        }
        row { pos ->
            LocalControlRow(pos, Icons.Rounded.Folder, stringResource(R.string.local_info_folder)) {
                Text(
                    show.folderPath,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        row { pos ->
            val context = LocalContext.current
            val db = LocalDatabase.current
            LocalControlRow(pos, show.kindEnum.icon, stringResource(R.string.local_settings_kind)) {
                LocalKindChips(show.kindEnum) { kind ->
                    settingsScope.launch { LocalAudioManager(context, db).setKind(podcast.origin, kind) }
                }
            }
        }
        if (files > 1) row { pos ->
            val context = LocalContext.current
            val db = LocalDatabase.current
            LocalControlRow(pos, Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.local_settings_order)) {
                OrderChoices(show.orderEnum) { order ->
                    settingsScope.launch { LocalAudioManager(context, db).setOrder(podcast.origin, order) }
                }
            }
        }
    }
    if (filter != null) settingsGroup(header = "HushPod", key = "filtering") {
        row { pos -> ShowBleepRow(filter, pos) }
        if (filter.on) row { pos -> ChargingOnlyRow(filter, pos) }
    }
}

@Composable
internal fun LocalKindChips(selected: LocalKind, enabled: Boolean = true, onSelect: (LocalKind) -> Unit) {
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (kind in LocalKind.entries) {
            FilterChip(
                modifier = Modifier.semantics { role = Role.RadioButton },
                selected = selected == kind,
                enabled = enabled,
                onClick = { onSelect(kind) },
                leadingIcon = { Icon(kind.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = {
                    Text(
                        stringResource(
                            if (kind == LocalKind.AUDIOBOOK) R.string.local_kind_audiobook else R.string.local_kind_audio
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun OrderChoices(selected: LocalOrder, onSelect: (LocalOrder) -> Unit) {
    Column(Modifier.selectableGroup()) {
        for (order in LocalOrder.entries) {
            val byTrack = order == LocalOrder.TRACK
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .selectable(selected == order, role = Role.RadioButton) { onSelect(order) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = selected == order, onClick = null)
                Column {
                    Text(stringResource(if (byTrack) R.string.local_order_track else R.string.local_order_name))
                    Text(
                        stringResource(if (byTrack) R.string.local_order_track_hint else R.string.local_order_name_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Saved when the keyboard's Done is pressed or the sheet closes; an empty name keeps the old one. */
@Composable
private fun NameRow(position: SettingsGroupPosition, name: String, onSave: (String) -> Unit) {
    var text by rememberSaveable(name) { mutableStateOf(name) }
    val focus = LocalFocusManager.current
    val save by rememberUpdatedState { if (text.isNotBlank() && text.trim() != name) onSave(text.trim()) }
    DisposableEffect(Unit) { onDispose { save() } }
    LocalControlRow(position, Icons.AutoMirrored.Rounded.Label, stringResource(R.string.local_settings_name)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                save()
                focus.clearFocus()
            })
        )
    }
}

@Composable
private fun LocalControlRow(
    position: SettingsGroupPosition,
    icon: ImageVector,
    label: String,
    control: @Composable () -> Unit
) {
    SettingsGroupSurface(position = position) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                control()
            }
        }
    }
}
