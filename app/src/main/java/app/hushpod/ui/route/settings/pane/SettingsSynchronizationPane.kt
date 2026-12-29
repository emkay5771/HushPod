package app.hushpod.ui.route.settings.pane

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import app.hushpod.BuildConfig
import app.hushpod.R
import app.hushpod.api.sync.websync.WebSyncKeyStore
import app.hushpod.background.worker.sync.FullSynchronizationWorker
import app.hushpod.background.worker.sync.PartialSynchronizationWorker
import app.hushpod.manager.SyncManager
import app.hushpod.ui.component.common.ExperimentalBadge
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.formatPubDate
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.route.settings.SettingsPaneKey
import app.hushpod.ui.vm.LoginState
import app.hushpod.ui.vm.SettingsSynchronizationViewModel
import app.hushpod.ui.vm.SettingsViewModel
import app.hushpod.ui.websync.WebSyncSettingsSection
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@kotlinx.parcelize.Parcelize
@Serializable
class SettingsSynchronizationKey : SettingsPaneKey()

@UnstableApi
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsSynchronizationPane(
    navigationIcon: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current

    val vm = viewModel { SettingsViewModel(db, settingsRepository) }
    val syncVm = viewModel { SettingsSynchronizationViewModel(db, settingsRepository) }

    val timestampSubscriptions = vm.repository.sync.timestampSubscriptions.collectAsState(0L)

    val enable = vm.repository.sync.enable.collectAsState(false)
    val type = vm.repository.sync.type.collectAsState("gpodder")

    val displayType = remember { mutableStateOf("gpodder") }
    LaunchedEffect(type.value) { displayType.value = type.value }

    val deviceId = vm.repository.sync.deviceId.collectAsState("-")

    val mBaseUrl = vm.repository.sync.baseUrl.collectAsState("https://gpodder.net")
    val baseUrl = remember { mutableStateOf("https://gpodder.net") }
    LaunchedEffect(mBaseUrl.value) { baseUrl.value = mBaseUrl.value }

    val auth = vm.repository.sync.auth.collectAsState("")

    val username = remember { mutableStateOf("") }
    val password = remember { mutableStateOf("") }
    val confirmingSwitchToOther = remember { mutableStateOf(false) }

    fun enableOtherSync() {
        scope.launch {
            vm.repository.sync.setEnable(true)
            if (deviceId.value.isEmpty()) {
                val deviceCaption = SyncManager.generateDeviceCaption(context)
                val newDeviceId = SyncManager.generateDeviceId(deviceCaption)
                vm.repository.sync.setDeviceCaption(deviceCaption)
                vm.repository.sync.setDeviceId(newDeviceId)
            }
        }
    }

    if (confirmingSwitchToOther.value) {
        AlertDialog(
            onDismissRequest = { confirmingSwitchToOther.value = false },
            title = { Text(stringResource(R.string.sync_switch_to_other_title)) },
            text = { Text(stringResource(R.string.sync_switch_to_other_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmingSwitchToOther.value = false
                        enableOtherSync()
                    }
                ) {
                    Text(stringResource(R.string.sync_switch_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmingSwitchToOther.value = false }
                ) {
                    Text(stringResource(R.string.web_sync_cancel))
                }
            }
        )
    }

    val otherSyncHeader = stringResource(R.string.sync_section_other)

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = navigationIcon,
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.route_settings_synchronization),
                            style = MaterialTheme.typography.titleLarge
                        )

                        AnimatedVisibility(
                            visible = enable.value && timestampSubscriptions.value != 0L,
                            enter = app.hushpod.ui.theme.AppMotion.expandVerticallyIn(),
                            exit = app.hushpod.ui.theme.AppMotion.shrinkVerticallyOut()
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.route_settings_synchronization_last_synced,
                                    remember(timestampSubscriptions.value) {
                                        formatPubDate(
                                            context,
                                            timestampSubscriptions.value
                                        )
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (BuildConfig.HUSHCAST_CLOUD_ENABLED) {
                item(key = "web_sync") {
                    WebSyncSettingsSection(
                        otherSyncEnabled = enable.value,
                        otherSyncSignedIn = auth.value.isNotEmpty(),
                        onTurnOffOtherSync = {
                            scope.launch { vm.repository.sync.setEnable(false) }
                        }
                    )
                }
            }

            settingsGroup(
                header = otherSyncHeader,
                key = "other_sync",
                spaceAbove = if (BuildConfig.HUSHCAST_CLOUD_ENABLED) 24.dp else 0.dp
            ) {
                row { pos ->
                    SettingsSwitchListItem(
                        checked = enable.value,
                        onCheckedChange = { shouldEnable ->
                            if (shouldEnable) {
                                if (BuildConfig.HUSHCAST_CLOUD_ENABLED && WebSyncKeyStore(context).isOn) {
                                    confirmingSwitchToOther.value = true
                                } else {
                                    enableOtherSync()
                                }
                            } else {
                                scope.launch { vm.repository.sync.setEnable(false) }
                            }
                        },
                        label = stringResource(R.string.sync_other_enable),
                        description = stringResource(R.string.web_sync_gpodder_note),
                        index = pos.index,
                        count = pos.count
                    )
                }
            }

            if (enable.value) {
                if (auth.value.isNotEmpty()) {
                    settingsGroup(key = "sync_actions", spaceAbove = 16.dp) {
                        row { pos ->
                            SettingsListItem(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                ),
                                label = stringResource(R.string.route_settings_synchronization_synchronize_now),
                                index = pos.index,
                                count = pos.count,
                                onClick = {
                                    scope.launch { PartialSynchronizationWorker.enqueue(context) }
                                }
                            )
                        }
                        row { pos ->
                            SettingsListItem(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                ),
                                label = stringResource(R.string.route_settings_synchronization_full_synchronize),
                                index = pos.index,
                                count = pos.count,
                                onClick = {
                                    scope.launch { FullSynchronizationWorker.enqueue(context) }
                                }
                            )
                        }
                        row { pos ->
                            val intervalMinutes = vm.repository.sync.intervalMinutes.collectAsState(60)
                            val showIntervalPicker = remember { mutableStateOf(false) }
                            val intervalLabel = when (intervalMinutes.value) {
                                0 -> "Manual only"
                                15 -> "Every 15 minutes"
                                60 -> "Every hour"
                                360 -> "Every 6 hours"
                                1440 -> "Every 24 hours"
                                else -> "Every ${intervalMinutes.value} minutes"
                            }

                            SettingsListItem(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                ),
                                label = "Sync interval",
                                description = intervalLabel,
                                index = pos.index,
                                count = pos.count,
                                onClick = { showIntervalPicker.value = true }
                            )

                            if (showIntervalPicker.value) {
                                val options = listOf(
                                    0 to "Manual only",
                                    15 to "Every 15 minutes",
                                    60 to "Every hour",
                                    360 to "Every 6 hours",
                                    1440 to "Every 24 hours"
                                )
                                AlertDialog(
                                    onDismissRequest = { showIntervalPicker.value = false },
                                    title = { Text("Sync interval") },
                                    text = {
                                        Column {
                                            options.forEach { (mins, label) ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .selectable(
                                                            selected = intervalMinutes.value == mins,
                                                            role = Role.RadioButton
                                                        ) {
                                                            showIntervalPicker.value = false
                                                            scope.launch {
                                                                vm.repository.sync.setIntervalMinutes(mins)
                                                                PartialSynchronizationWorker.schedule(
                                                                    context = context,
                                                                    repeatIntervalMinutes = mins.toLong(),
                                                                    replace = true
                                                                )
                                                            }
                                                        }
                                                        .padding(vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    RadioButton(
                                                        selected = intervalMinutes.value == mins,
                                                        onClick = null,
                                                        modifier = Modifier.padding(14.dp)
                                                    )
                                                    Text(label, style = MaterialTheme.typography.bodyMedium)
                                                }
                                            }
                                        }
                                    },
                                    confirmButton = {},
                                    dismissButton = {
                                        TextButton(onClick = { showIntervalPicker.value = false }) {
                                            Text("Cancel")
                                        }
                                    }
                                )
                            }
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }

                    item {
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            shapes = ButtonDefaults.shapes(),
                            onClick = {
                                scope.launch { syncVm.resetAuth() }
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = stringResource(R.string.common_action_logout),
                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight))
                            )
                            Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(ButtonDefaults.MinHeight)))
                            Text(stringResource(R.string.common_action_logout))
                        }
                    }
                } else {
                    item { Spacer(Modifier.height(16.dp)) }

                    item {
                        PrimaryTabRow(
                            modifier = Modifier.animateItem(
                                fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                            ),
                            selectedTabIndex = when (displayType.value) {
                                "gpodder" -> 0
                                "nextcloud" -> 1
                                else -> 0
                            }
                        ) {
                            Tab(
                                selected = displayType.value == "gpodder",
                                onClick = { displayType.value = "gpodder" },
                                text = {
                                    Text(
                                        text = "gpodder.net",
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                            Tab(
                                selected = displayType.value == "nextcloud",
                                onClick = { displayType.value = "nextcloud" },
                                text = {
                                    Text(
                                        text = "Nextcloud",
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }

                    item {
                        OutlinedTextField(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focusState ->
                                    val trimmed = baseUrl.value.trim()
                                    if (!focusState.isFocused && trimmed != mBaseUrl.value) {
                                        baseUrl.value = trimmed
                                        scope.launch {
                                            vm.repository.sync.setBaseUrl(trimmed)
                                            syncVm.resetAuth()
                                        }
                                    }
                                }
                                .animateItem(
                                    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                ),
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Language,
                                    stringResource(R.string.route_settings_synchronization_base_url)
                                )
                            },
                            label = {
                                Text(stringResource(R.string.route_settings_synchronization_base_url))
                            },
                            value = baseUrl.value,
                            onValueChange = { baseUrl.value = it },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Uri
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    val trimmed = baseUrl.value.trim()
                                    baseUrl.value = trimmed
                                    scope.launch {
                                        vm.repository.sync.setBaseUrl(trimmed)
                                        syncVm.resetAuth()
                                    }
                                }
                            )
                        )
                    }

                    item { Spacer(Modifier.height(16.dp)) }

                    if (displayType.value == "gpodder") {
                        item {
                            OutlinedTextField(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                        placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                        fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                    ),
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.AccountCircle,
                                        stringResource(R.string.common_username)
                                    )
                                },
                                label = {
                                    Text(stringResource(R.string.common_username))
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                value = username.value,
                                onValueChange = { username.value = it }
                            )
                        }

                        item {
                            OutlinedTextField(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                        placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                        fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                    ),
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Password,
                                        stringResource(R.string.common_password)
                                    )
                                },
                                label = {
                                    Text(stringResource(R.string.common_password))
                                },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                value = password.value,
                                onValueChange = { password.value = it }
                            )
                        }

                        item { Spacer(Modifier.height(16.dp)) }
                    }

                    item {
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            shapes = ButtonDefaults.shapes(),
                            onClick = {
                                scope.launch {
                                    val trimmed = baseUrl.value.trim()
                                    baseUrl.value = trimmed
                                    if (trimmed != mBaseUrl.value) {
                                        vm.repository.sync.setBaseUrl(trimmed)
                                    }
                                    if (displayType.value == "gpodder") {
                                        syncVm.gpodderLogin(context, username.value, password.value)
                                    } else if (displayType.value == "nextcloud") {
                                        syncVm.nextcloudLogin(context)
                                    }
                                }
                            }
                        ) {
                            AnimatedContent(
                                transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                                targetState = syncVm.loginState.value
                            ) { state ->
                                when (state) {
                                    LoginState.Loading -> ContainedLoadingIndicator()
                                    else -> {
                                        Row {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.Login,
                                                contentDescription = stringResource(R.string.common_action_login),
                                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight))
                                            )
                                            Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(ButtonDefaults.MinHeight)))
                                            Text(stringResource(R.string.common_action_login))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (syncVm.loginState.value is LoginState.Failure) {
                        item { Spacer(Modifier.height(8.dp)) }

                        item {
                            val message =
                                (syncVm.loginState.value as? LoginState.Failure)?.message
                                    ?: stringResource(R.string.common_invalid_credentials)

                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                item(key = "other_sync_experimental") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ExperimentalBadge()
                    }
                }
            }
        }
    }
}
