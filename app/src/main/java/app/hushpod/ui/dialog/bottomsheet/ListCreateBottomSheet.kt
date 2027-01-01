package app.hushpod.ui.dialog.bottomsheet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.scanner.ScannerPalette
import app.hushpod.ui.component.layout.ErrorLayout
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.scanner.CustomStationColorDialog
import app.hushpod.ui.scanner.ScannerIconPickerSheet
import app.hushpod.ui.scanner.ScannerIcons
import app.hushpod.ui.scanner.pickable
import app.hushpod.ui.scanner.stationColorName
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.list.ListCreateBottomSheetState
import app.hushpod.ui.vm.list.ListCreateBottomSheetViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun ListCreateBottomSheet(
    onDismiss: () -> Unit
) {
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    val vm = remember { ListCreateBottomSheetViewModel() }

    var showIconPicker by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(vm.done.value) {
        if(!vm.done.value) return@LaunchedEffect
        sheetState.hide()
        onDismiss()
    }

    val palette = remember(vm.accentColor.value) { ScannerPalette.derive(vm.accentColor.value) }

    ModalBottomSheet(
        onDismissRequest = {
            onDismiss()
        },
        sheetState = sheetState
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
        ) {
            AnimatedContent(
                transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                targetState = vm.state.value
            ) { state ->
                when(state) {
                    is ListCreateBottomSheetState.Idle -> Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            modifier = Modifier.fillMaxWidth(),
                            text = stringResource(R.string.dialog_create_new_list_title),
                            style = Typography.headlineMediumEmphasized,
                            textAlign = TextAlign.Center
                        )

                        TextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = vm.name.value,
                            onValueChange = {
                                vm.name.value = it
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Label,
                                    contentDescription = stringResource(R.string.form_name)
                                )
                            },
                            label = {
                                Text(stringResource(R.string.form_name))
                            },
                            singleLine = true,
                        )

                        TextField(
                            modifier = Modifier.fillMaxWidth(),
                            value = vm.description.value,
                            onValueChange = {
                                vm.description.value = it
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Description,
                                    contentDescription = stringResource(R.string.form_description)
                                )
                            },
                            label = {
                                Text(stringResource(R.string.form_description))
                            }
                        )

                        PlaylistAppearanceAndScannerControls(
                            scannerEnabled = scannerEnabled,
                            isSystemList = false,
                            iconId = vm.iconId.value,
                            accentColor = vm.accentColor.value,
                            showOnScanner = vm.showOnScanner.value,
                            removePlayed = vm.removePlayed.value,
                            onPickIcon = { showIconPicker = true },
                            onSelectColor = { vm.accentColor.value = it },
                            onPickCustomColor = { showCustomColorDialog = true },
                            onShowOnScannerChange = { vm.showOnScanner.value = it },
                            onRemovePlayedChange = { vm.removePlayed.value = it }
                        )

                        Button(
                            modifier = Modifier.align(Alignment.End),
                            enabled = vm.name.value.isNotBlank(),
                            onClick = {
                                vm.create(db)
                            }
                        ) {
                            Text(stringResource(R.string.common_action_create))
                        }
                    }

                    is ListCreateBottomSheetState.Error -> {
                        ErrorLayout {
                            Text(stringResource(R.string.error_playlist_save))
                        }
                    }
                }
            }
        }
    }

    if (showIconPicker) {
        ScannerIconPickerSheet(
            selectedIconId = vm.iconId.value,
            accentColor = palette.accent,
            containerColor = palette.container,
            onSelect = {
                vm.iconId.value = it
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false }
        )
    }

    if (showCustomColorDialog) {
        CustomStationColorDialog(
            initialHex = vm.accentColor.value,
            onApply = {
                vm.accentColor.value = it
                showCustomColorDialog = false
            },
            onDismiss = { showCustomColorDialog = false }
        )
    }
}

@Composable
internal fun PlaylistAppearanceAndScannerControls(
    scannerEnabled: Boolean,
    isSystemList: Boolean,
    iconId: String,
    accentColor: String,
    showOnScanner: Boolean,
    removePlayed: Boolean,
    onPickIcon: () -> Unit,
    onSelectColor: (String) -> Unit,
    onPickCustomColor: () -> Unit,
    onShowOnScannerChange: (Boolean) -> Unit,
    onRemovePlayedChange: (Boolean) -> Unit
) {
    val palette = remember(accentColor) { ScannerPalette.derive(accentColor) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (scannerEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!isSystemList) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.container,
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                        onClick = onPickIcon
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = ScannerIcons.resolve(iconId),
                                contentDescription = stringResource(R.string.player_text_playlist_pick_icon),
                                tint = palette.accent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    ScannerPalette.PRESETS.forEach { preset ->
                        val selected = preset.accentHex.equals(accentColor, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .pickable(selected, stringResource(stationColorName(preset.accentHex))) { onSelectColor(preset.accentHex) },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(preset.accent)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onPickCustomColor() },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.station_editor_custom_color),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onShowOnScannerChange(!showOnScanner) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.player_text_playlist_on_scanner), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = stringResource(R.string.player_text_playlist_on_scanner_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = showOnScanner,
                    onCheckedChange = onShowOnScannerChange
                )
            }
        }

        if (!isSystemList) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onRemovePlayedChange(!removePlayed) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.player_text_playlist_remove_played), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = stringResource(R.string.player_text_playlist_remove_played_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = removePlayed,
                    onCheckedChange = onRemovePlayedChange
                )
            }
        }
    }
}