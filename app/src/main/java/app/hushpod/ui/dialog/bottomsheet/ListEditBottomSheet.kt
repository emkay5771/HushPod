package app.hushpod.ui.dialog.bottomsheet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.list.ListEditBottomSheetUIState
import app.hushpod.ui.vm.list.ListEditBottomSheetViewModel

class ListEditBottomSheetState {

    val listId = mutableIntStateOf(0)
    val shown = mutableStateOf(false)

    fun show(id: Int) {
        listId.intValue = id
        shown.value = true
    }

    fun hide() {
        shown.value = false
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ListEditBottomSheet(
    state: ListEditBottomSheetState
) {
    if(!state.shown.value) return

    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    val vm = remember(state.listId.intValue) { ListEditBottomSheetViewModel() }

    val list by remember(db, state.listId.intValue) {
        db.lists().get(state.listId.intValue)
    }.collectAsState(null)

    val isSystemList = list?.isSystemList == true
    val systemListLabel = list?.systemList()?.label?.let { stringResource(it) }

    var showIconPicker by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }
    var hydratedListId by remember(state.listId.intValue) { mutableStateOf<Int?>(null) }

    LaunchedEffect(list?.id) {
        val loaded = list ?: return@LaunchedEffect
        if (hydratedListId == loaded.id) return@LaunchedEffect
        hydratedListId = loaded.id
        vm.name.value = loaded.name
        vm.description.value = loaded.description
        vm.iconId.value = loaded.iconId ?: "Headphones"
        vm.accentColor.value = loaded.accentColor ?: "#D0BCFF"
        vm.showOnScanner.value = loaded.showOnScanner
        vm.removePlayed.value = if (loaded.isSystemList) false else loaded.removePlayed
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(vm.done.value) {
        if(!vm.done.value) return@LaunchedEffect
        sheetState.hide()
        state.hide()
    }

    val palette = remember(vm.accentColor.value) { ScannerPalette.derive(vm.accentColor.value) }

    ModalBottomSheet(
        onDismissRequest = { state.hide() },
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
            ) { _state ->
                when(_state) {
                    is ListEditBottomSheetUIState.Idle -> Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            modifier = Modifier.fillMaxWidth(),
                            text = if (isSystemList && systemListLabel != null) {
                                systemListLabel
                            } else {
                                stringResource(R.string.dialog_edit_list_title)
                            },
                            style = Typography.headlineMediumEmphasized,
                            textAlign = TextAlign.Center
                        )

                        if (!isSystemList) {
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
                        }

                        PlaylistAppearanceAndScannerControls(
                            scannerEnabled = scannerEnabled,
                            isSystemList = isSystemList,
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
                            enabled = isSystemList || vm.name.value.isNotBlank(),
                            onClick = {
                                vm.edit(db, state.listId.intValue, isSystemList = isSystemList)
                            }
                        ) {
                            Text(stringResource(R.string.common_action_save))
                        }
                    }

                    is ListEditBottomSheetUIState.Error -> {
                        ErrorLayout {
                            Text(stringResource(R.string.error_playlist_save))
                        }
                    }
                }
            }
        }
    }

    if (showIconPicker && !isSystemList) {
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