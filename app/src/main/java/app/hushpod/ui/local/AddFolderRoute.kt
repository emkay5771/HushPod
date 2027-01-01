package app.hushpod.ui.local

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.api.db.model.LocalKind
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.billing.HushPodPlusMark
import app.hushpod.local.LocalDraft
import app.hushpod.ui.component.common.BackButton
import app.hushpod.ui.component.layout.InfoLayout
import app.hushpod.ui.component.settings.SettingsGroupColumn
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.helper.AppMessages
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.route.settings.pane.PlusAccess
import app.hushpod.ui.route.settings.pane.rememberPlusAccess
import app.hushpod.ui.scanner.LocalRootSnackbarHostState
import app.hushpod.ui.scanner.formatListeningTime

/** Opens Android's folder picker. Backing out of it changes nothing. */
@Composable
internal fun rememberFolderPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onPicked(uri)
    }
    return { launcher.launch(null) }
}

/** The last choice under Add podcast. */
@Composable
internal fun AddFolderButton(onPicked: (Uri) -> Unit) {
    val pick = rememberFolderPicker(onPicked)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(Modifier.weight(1f))
        Text(
            stringResource(R.string.local_or),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(Modifier.weight(1f))
    }
    FilledTonalButton(onClick = pick, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.local_add_folder_button))
    }
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.local_add_folder_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}

/** Checks a folder and adds the show, or shows, in it. */
@Composable
internal fun AddFolderRoute(
    treeUri: Uri,
    /** Tells one visit from the next, so opening the same folder again reads it again. */
    visit: Long,
    onChooseAgain: (Uri) -> Unit,
    onOpenShow: (origin: String) -> Unit,
    onAddedSeveral: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val db = LocalDatabase.current
    val messages = LocalRootSnackbarHostState.current
    val vm = viewModel(key = "add_folder:$visit") { AddFolderViewModel(context.applicationContext, db, treeUri) }
    val state = vm.state
    val plus = rememberPlusAccess()
    val pickAgain = rememberFolderPicker(onChooseAgain)

    LaunchedEffect(state) {
        if (state is AddFolderState.Already) {
            onOpenShow(state.origin)
            AppMessages.show(resources.getString(R.string.local_added_already))
        }
    }
    LaunchedEffect(vm.failed) {
        if (vm.failed) {
            messages?.showSnackbar(resources.getString(R.string.local_add_failed))
            vm.failed = false
        }
    }

    AddFolderScreen(
        state = state,
        isAdding = vm.isAdding,
        plus = plus,
        bleep = vm.bleep,
        onToggle = vm::toggle,
        onKind = vm::setKind,
        onBleep = { vm.bleep = it },
        onAdd = {
            vm.add { origins ->
                val one = origins.singleOrNull()
                if (one != null && (state as? AddFolderState.Ready)?.several != true) {
                    onOpenShow(one)
                } else {
                    onAddedSeveral()
                    AppMessages.show(
                        resources.getQuantityString(R.plurals.local_added_shows, origins.size, origins.size)
                    )
                }
            }
        },
        onChooseAgain = pickAgain,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AddFolderScreen(
    state: AddFolderState,
    isAdding: Boolean,
    plus: PlusAccess,
    bleep: Boolean,
    onToggle: (LocalDraft) -> Unit,
    onKind: (LocalDraft, LocalKind) -> Unit,
    onBleep: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onChooseAgain: () -> Unit,
    onBack: () -> Unit
) {
    val ready = state as? AddFolderState.Ready
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = { BackButton { onBack() } },
                title = {
                    Text(
                        stringResource(
                            if (ready?.several == true) R.string.local_add_title_many else R.string.local_add_title_one
                        )
                    )
                }
            )
        },
        bottomBar = {
            if (ready != null) {
                AddButton(ready, isAdding, onAdd)
            }
        }
    ) { inset ->
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
            modifier = Modifier.padding(inset),
            label = "addFolder"
        ) { shown ->
            when (shown) {
                AddFolderState.Reading, is AddFolderState.Already -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ContainedLoadingIndicator(Modifier.size(96.dp))
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.local_add_reading), style = MaterialTheme.typography.bodyLarge)
                }

                AddFolderState.Empty, AddFolderState.Unreadable -> InfoLayout(
                    icon = if (shown == AddFolderState.Empty) Icons.Rounded.MusicOff else Icons.Rounded.FolderOff,
                    title = {
                        stringResource(
                            if (shown == AddFolderState.Empty) R.string.local_add_empty_title
                            else R.string.local_add_unreadable_title
                        )
                    }
                ) {
                    Text(
                        stringResource(
                            if (shown == AddFolderState.Empty) R.string.local_add_empty_text
                            else R.string.local_add_unreadable_text
                        ),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = onChooseAgain) { Text(stringResource(R.string.local_add_choose_other)) }
                }

                is AddFolderState.Ready -> if (shown.several) {
                    SeveralFolders(shown, isAdding, plus, bleep, onToggle, onBleep)
                } else {
                    OneFolder(shown.drafts.first(), isAdding, plus, bleep, onKind, onBleep)
                }
            }
        }
    }
}

@Composable
private fun AddButton(ready: AddFolderState.Ready, isAdding: Boolean, onAdd: () -> Unit) {
    val count = ready.toAdd.size
    Surface(color = MaterialTheme.colorScheme.surface) {
        Box(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Button(
                onClick = onAdd,
                enabled = count > 0 && !isAdding,
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().height(52.dp)
            ) {
                if (isAdding) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = LocalContentColor.current, strokeWidth = 2.5.dp)
                } else {
                    Text(
                        if (ready.several && count > 0) pluralStringResource(R.plurals.local_add_shows, count, count)
                        else stringResource(R.string.local_add_show)
                    )
                }
            }
        }
    }
}

/** The cover, or an icon while the folder's files are still being read and for a show that's added already. */
@Composable
private fun DraftCover(draft: LocalDraft, modifier: Modifier, iconSize: Dp) {
    val cover = draft.cover
    if (cover != null) {
        ShimmerAsyncImage(
            modifier = modifier,
            model = cover.address,
            contentDescription = null,
            contentScale = ContentScale.Crop
        )
    } else {
        Surface(
            modifier = modifier,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(iconSize))
            }
        }
    }
}

@Composable
private fun OneFolder(
    draft: LocalDraft,
    isAdding: Boolean,
    plus: PlusAccess,
    bleep: Boolean,
    onKind: (LocalDraft, LocalKind) -> Unit,
    onBleep: (Boolean) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        DraftCover(draft, Modifier.size(200.dp).clip(RoundedCornerShape(20.dp)), iconSize = 64.dp)
        Spacer(Modifier.height(20.dp))
        Text(
            draft.title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        if (draft.author.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                draft.author,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            draft.sizeLine(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        LocalKindChips(draft.kind, enabled = !isAdding) { onKind(draft, it) }
        Spacer(Modifier.height(20.dp))
        SettingsGroupColumn(Modifier.widthIn(max = 600.dp)) {
            row { pos -> BleepWordsRow(bleep, onBleep, pos, enabled = !isAdding, hasPlus = plus.hasPlus) }
        }
        Spacer(Modifier.height(16.dp))
        LimitsNote(several = false, book = draft.kind == LocalKind.AUDIOBOOK, plus = plus)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeveralFolders(
    ready: AddFolderState.Ready,
    isAdding: Boolean,
    plus: PlusAccess,
    bleep: Boolean,
    onToggle: (LocalDraft) -> Unit,
    onBleep: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        item(key = "each") {
            Text(
                stringResource(R.string.local_add_each_folder),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp)
            )
        }
        itemsIndexed(ready.drafts, key = { _, d -> d.key }) { index, draft ->
            val already = draft.existingOrigin != null
            SegmentedListItem(
                checked = already || draft.key in ready.picked,
                onCheckedChange = { onToggle(draft) },
                enabled = !already && !isAdding,
                shapes = ListItemDefaults.segmentedShapes(index, ready.drafts.size),
                leadingContent = {
                    DraftCover(draft, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)), iconSize = 24.dp)
                },
                supportingContent = {
                    Text(
                        if (already) stringResource(R.string.local_add_already)
                        else listOf(draft.author, draft.sizeLine()).filter { it.isNotBlank() }.joinToString("\n"),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                trailingContent = {
                    Checkbox(
                        checked = already || draft.key in ready.picked,
                        onCheckedChange = null,
                        enabled = !already && !isAdding
                    )
                }
            ) {
                Text(draft.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        item(key = "bleep") {
            SettingsGroupColumn(Modifier.padding(top = 20.dp)) {
                row { pos -> BleepWordsRow(bleep, onBleep, pos, enabled = !isAdding, hasPlus = plus.hasPlus) }
            }
        }
        item(key = "note") {
            Box(Modifier.padding(top = 16.dp)) { LimitsNote(several = true, book = false, plus = plus) }
        }
    }
}

/** "11 files · 9 hr 55 min". The time is added once the files are read. */
@Composable
private fun LocalDraft.sizeLine(): String {
    val files = pluralStringResource(R.plurals.local_files, fileCount, fileCount)
    return if (totalSeconds <= 0L) files else "$files · ${formatListeningTime(totalSeconds.toInt())}"
}

/** What won't work, said before the show is added. Cloud and web only come up for people who have them. */
@Composable
internal fun LimitsNote(several: Boolean, book: Boolean, plus: PlusAccess, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.widthIn(max = 600.dp).fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(if (several) R.string.local_add_note_title_many else R.string.local_add_note_title_one),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(if (book) R.string.local_filter_note_ads_book else R.string.local_filter_note_ads_files),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (plus.locked) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HushPodPlusMark(modifier = Modifier.padding(top = 4.dp), size = 12.dp)
                        Text(
                            stringResource(
                                if (HushCastCloudFeature.plusOnlyOnPlay) R.string.plus_on_play_note_reading
                                else R.string.local_filter_note_reading
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (plus.hasPlus) {
                    Text(
                        stringResource(if (several) R.string.local_add_note_web_many else R.string.local_add_note_web_one),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
