package app.hushpod.ui.hushcast

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.CustomSoundPreset
import app.hushpod.PackSound
import app.hushpod.R
import app.hushpod.SkipSound
import app.hushpod.SoundChoice
import app.hushpod.automute.dsp.BleepStyle
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.billing.HushCastBillingGraph
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.billing.HushPodPlusMark
import app.hushpod.billing.PaywallSheet
import app.hushpod.isPlusSound
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.plus.PlusDivider
import app.hushpod.ui.component.plus.plusActionRes
import app.hushpod.ui.component.plus.plusMessage
import app.hushpod.ui.component.settings.SettingsGroupPosition
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.theme.expressiveMenuShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a sound is for. */
enum class SoundUse { WORDS, ADS }

/**
 * One row with the sound in use, a play button and the way into the full list. The Muting and
 * Sponsor skipping pages and the player's More options all use it.
 */
@Composable
fun SoundRow(
    use: SoundUse,
    modifier: Modifier = Modifier,
    position: SettingsGroupPosition = SettingsGroupPosition.Single,
    enabled: Boolean = true
) {
    val context = LocalContext.current
    val settings = LocalSettingsRepository.current.hushCast
    val inUse = soundInUse(use)
    val ownSounds by settings.customSounds.collectAsStateWithLifecycle(initialValue = emptyList())
    val name = inUse.name(ownSounds)
    var open by rememberSaveable { mutableStateOf(false) }

    SettingsListItem(
        modifier = modifier,
        label = stringResource(use.titleRes),
        description = name,
        enabled = enabled,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayButton(name, enabled) { HushCastEngineBridge.previewSound(context, inUse) }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
            }
        },
        index = position.index,
        count = position.count,
        onClick = { open = true }
    )

    if (open) SoundPickerSheet(use, inUse, ownSounds, onDismiss = { open = false })
}

@Composable
private fun soundInUse(use: SoundUse): SoundChoice {
    val settings = LocalSettingsRepository.current.hushCast
    val sound by when (use) {
        SoundUse.WORDS -> settings.wordSound.collectAsStateWithLifecycle(HushCastEngineBridge.wordSound)
        SoundUse.ADS -> settings.adSound.collectAsStateWithLifecycle(HushCastEngineBridge.adSound)
    }
    return sound
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SoundPickerSheet(
    use: SoundUse,
    inUse: SoundChoice,
    ownSounds: List<CustomSoundPreset>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings = LocalSettingsRepository.current.hushCast
    val scope = rememberCoroutineScope()

    val plusOffered = HushCastCloudFeature.locksExtras
    val entitlements = remember(context) {
        if (HushCastCloudFeature.enabled) HushCastBillingGraph.entitlementRepository(context) else null
    }
    val hasPlus = entitlements?.entitlementState?.collectAsStateWithLifecycle()?.value?.hasPlan == true
    val addNeedsPlus = plusOffered && !hasPlus
    var showPlans by rememberSaveable { mutableStateOf(false) }

    var addingUri by rememberSaveable { mutableStateOf<String?>(null) }
    var addingName by rememberSaveable { mutableStateOf("") }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var renamingName by rememberSaveable { mutableStateOf("") }

    val snackbar = remember { SnackbarHostState() }
    var offer by remember { mutableStateOf<Job?>(null) }
    fun offerPlus(message: Int) {
        offer?.cancel()
        offer = scope.launch {
            val result = snackbar.showSnackbar(
                message = plusMessage(resources, resources.getString(message)),
                actionLabel = resources.getString(plusActionRes),
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) showPlans = true
        }
    }

    // Closing the sheet right after a tap must not lose the choice.
    suspend fun save(choice: SoundChoice) = withContext(NonCancellable) {
        when (use) {
            SoundUse.WORDS -> {
                HushCastEngineBridge.loadWordSound(context, choice)
                HushCastEngineBridge.defaultActionMode = choice.muteMode
                settings.setWordSound(choice)
            }
            SoundUse.ADS -> {
                HushCastEngineBridge.adSound = choice
                settings.setAdSound(choice)
            }
        }
    }

    fun pick(choice: SoundChoice) {
        HushCastEngineBridge.previewSound(context, choice)
        if (isPlusSound(choice, inUse, plusOffered, hasPlus)) {
            offerPlus(R.string.sound_locked)
        } else {
            offer?.cancel()
            scope.launch { save(choice) }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scope.launch {
            addingName = withContext(Dispatchers.IO) { fileName(context, uri) }
                ?: resources.getString(R.string.sound_own_about)
            addingUri = uri.toString()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        SheetOverscroll {
            Box {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                ) {
                    Text(
                        text = stringResource(use.titleRes),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier
                            .padding(start = 8.dp, end = 8.dp, bottom = 12.dp)
                            .semantics { heading() }
                    )

                    val rows = soundSections(use, ownSounds, plusOffered, hasPlus)
                    rows.forEachIndexed { sectionIndex, section ->
                        if (sectionIndex > 0) PlusDivider(unlocked = hasPlus, modifier = Modifier.padding(vertical = 10.dp))
                        val isLastSection = sectionIndex == rows.lastIndex
                        val count = section.size + if (isLastSection) 1 else 0
                        section.forEachIndexed { index, choice ->
                            val own = (choice as? SoundChoice.Own)?.let { o -> ownSounds.firstOrNull { it.uri == o.uri } }
                            SoundOption(
                                name = choice.name(ownSounds),
                                about = choice.about(),
                                selected = choice == inUse,
                                needsPlus = isPlusSound(choice, inUse, plusOffered, hasPlus),
                                position = SettingsGroupPosition(index, count),
                                onPick = { pick(choice) },
                                onPlay = { HushCastEngineBridge.previewSound(context, choice) },
                                onRename = own?.let { { renamingName = it.name; renamingId = it.id } },
                                onDelete = own?.let {
                                    {
                                        if (HushCastEngineBridge.wordSound == choice) {
                                            HushCastEngineBridge.loadWordSound(context, SoundChoice.Tone(BleepStyle.DEFAULT))
                                        }
                                        if (HushCastEngineBridge.adSound == choice) {
                                            HushCastEngineBridge.adSound = SoundChoice.Skip(SkipSound.WHOOSH)
                                        }
                                        scope.launch { settings.removeCustomSound(it.id) }
                                    }
                                }
                            )
                        }
                        if (isLastSection) {
                            AddSoundRow(
                                needsPlus = addNeedsPlus,
                                position = SettingsGroupPosition(count - 1, count),
                                onClick = {
                                    if (addNeedsPlus) offerPlus(R.string.sound_add_locked)
                                    else filePicker.launch(arrayOf("audio/*"))
                                }
                            )
                        }
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) {
                    Snackbar(it, shape = RoundedCornerShape(28.dp))
                }
            }
        }
    }

    addingUri?.let { uri ->
        SoundNameDialog(
            title = stringResource(R.string.sound_name_title),
            name = addingName,
            onNameChange = { addingName = it },
            confirm = stringResource(R.string.common_action_save),
            onConfirm = {
                addingUri = null
                scope.launch {
                    settings.addCustomSound(addingName.trim().ifEmpty { resources.getString(R.string.sound_own_about) }, uri)
                    save(SoundChoice.Own(uri))
                }
            },
            onDismiss = { addingUri = null }
        )
    }

    renamingId?.let { id ->
        SoundNameDialog(
            title = stringResource(R.string.sound_rename_title),
            name = renamingName,
            onNameChange = { renamingName = it },
            confirm = stringResource(R.string.sound_rename),
            onConfirm = {
                renamingId = null
                scope.launch { settings.renameCustomSound(id, renamingName) }
            },
            onDismiss = { renamingId = null }
        )
    }

    if (plusOffered) PaywallSheet(visible = showPlans, onDismiss = { showPlans = false })
}

/**
 * The list in order. Without Plus the sounds anyone can use come first, the person's own ones among
 * them, and the Plus ones follow the divider. With Plus the person's own sounds go last.
 */
internal fun soundSections(
    use: SoundUse,
    ownSounds: List<CustomSoundPreset>,
    plusOffered: Boolean,
    hasPlus: Boolean
): List<List<SoundChoice>> {
    val free = when (use) {
        SoundUse.WORDS -> BleepStyle.entries.map { SoundChoice.Tone(it) }
        SoundUse.ADS -> SkipSound.entries.map { SoundChoice.Skip(it) }
    }
    val pack = PackSound.entries.map { SoundChoice.Pack(it) }
    val own = ownSounds.map { SoundChoice.Own(it.uri) }.distinct()
    return when {
        !plusOffered -> listOf(free + pack + own)
        hasPlus -> listOf(free, pack + own)
        else -> listOf(free + own, pack)
    }
}

@Composable
private fun SoundOption(
    name: String,
    about: String,
    selected: Boolean,
    needsPlus: Boolean,
    position: SettingsGroupPosition,
    onPick: () -> Unit,
    onPlay: () -> Unit,
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val withPlus = stringResource(R.string.plus_divider_locked)
    SettingsListItem(
        modifier = Modifier.semantics {
            if (needsPlus) {
                stateDescription = withPlus
            } else {
                this.selected = selected
                role = Role.RadioButton
            }
        },
        leadingContent = {
            // The same width either way, so the names line up.
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (needsPlus) {
                    HushPodPlusMark(size = 22.dp, cutoutColor = MaterialTheme.colorScheme.surfaceContainer)
                } else {
                    RadioButton(selected = selected, onClick = null)
                }
            }
        },
        content = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = about,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayButton(name, onClick = onPlay)
                if (onRename != null && onDelete != null) OwnSoundMenu(name, onRename, onDelete)
            }
        },
        index = position.index,
        count = position.count,
        onClick = onPick
    )
}

@Composable
private fun PlayButton(name: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.sound_play, name))
    }
}

@Composable
private fun OwnSoundMenu(name: String, onRename: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.sound_more, name))
        }
        DropdownMenu(shape = expressiveMenuShape, expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sound_rename)) },
                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                onClick = {
                    open = false
                    onRename()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_action_delete)) },
                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                onClick = {
                    open = false
                    onDelete()
                }
            )
        }
    }
}

@Composable
private fun AddSoundRow(needsPlus: Boolean, position: SettingsGroupPosition, onClick: () -> Unit) {
    val withPlus = stringResource(R.string.plus_divider_locked)
    SettingsListItem(
        modifier = Modifier.semantics { if (needsPlus) stateDescription = withPlus },
        leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(24.dp)) },
        label = stringResource(R.string.sound_add),
        trailingContent = if (needsPlus) {
            { HushPodPlusMark(size = 22.dp, cutoutColor = MaterialTheme.colorScheme.surfaceContainer) }
        } else {
            null
        },
        index = position.index,
        count = position.count,
        onClick = onClick
    )
}

@Composable
private fun SoundNameDialog(
    title: String,
    name: String,
    onNameChange: (String) -> Unit,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.sound_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { Button(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_action_cancel)) } }
    )
}

private val SoundUse.titleRes: Int
    get() = when (this) {
        SoundUse.WORDS -> R.string.sound_mute_title
        SoundUse.ADS -> R.string.sound_skip_title
    }

@Composable
private fun SoundChoice.name(ownSounds: List<CustomSoundPreset>): String = when (this) {
    is SoundChoice.Tone -> stringResource(
        when (style) {
            BleepStyle.SOFT -> R.string.sound_soft_tone
            BleepStyle.WARM -> R.string.sound_warm_boop
            BleepStyle.CLASSIC -> R.string.sound_classic_bleep
        }
    )
    is SoundChoice.Skip -> stringResource(
        when (sound) {
            SkipSound.WHOOSH -> R.string.sound_whoosh
            SkipSound.TWO_NOTE -> R.string.sound_two_note
        }
    )
    is SoundChoice.Pack -> stringResource(sound.nameRes)
    is SoundChoice.Own -> ownSounds.firstOrNull { it.uri == uri }?.name ?: stringResource(R.string.sound_own_about)
}

@Composable
private fun SoundChoice.about(): String = when (this) {
    is SoundChoice.Tone -> when (style) {
        BleepStyle.SOFT -> stringResource(R.string.sound_default, stringResource(R.string.sound_soft_tone_about))
        BleepStyle.WARM -> stringResource(R.string.sound_warm_boop_about)
        BleepStyle.CLASSIC -> stringResource(R.string.sound_classic_bleep_about)
    }
    is SoundChoice.Skip -> when (sound) {
        SkipSound.WHOOSH -> stringResource(R.string.sound_default, stringResource(R.string.sound_whoosh_about))
        SkipSound.TWO_NOTE -> stringResource(R.string.sound_two_note_about)
    }
    is SoundChoice.Pack -> stringResource(sound.aboutRes)
    is SoundChoice.Own -> stringResource(R.string.sound_own_about)
}

private fun fileName(context: Context, uri: Uri): String? {
    val file = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
    return file?.substringBeforeLast('.')?.ifBlank { null }
}
