package app.hushpod.ui.route.settings

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.produceState
import app.hushpod.api.sync.websync.WebSyncManager
import app.hushpod.api.sync.websync.WebSyncKeyStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.BuildConfig
import app.hushpod.GITHUB_LINK
import app.hushpod.KOFI_LINK
import app.hushpod.R
import app.hushpod.billing.HushCastBillingGraph
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.billing.HushPodPlusMark
import app.hushpod.billing.HushPodPlusMembershipSheet
import app.hushpod.billing.HushPodPlusSettingsCard
import app.hushpod.billing.PaywallSheet
import app.hushpod.ui.scanner.labelRes
import app.hushpod.ui.component.common.BackButton
import app.hushpod.ui.component.common.ExperimentalBadge
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.route.settings.pane.SettingsAppearanceKey
import app.hushpod.ui.route.settings.pane.SettingsLayoutKey
import app.hushpod.ui.route.settings.pane.SettingsBackgroundActivityKey
import app.hushpod.ui.route.settings.pane.SettingsDatabaseKey
import app.hushpod.ui.route.settings.pane.SettingsDebugKey
import app.hushpod.ui.route.settings.pane.SettingsDownloadsAndStorageKey
import app.hushpod.ui.route.settings.pane.SettingsHushCastKey
import app.hushpod.ui.route.settings.pane.SettingsPlaybackKey
import app.hushpod.ui.route.settings.pane.SettingsPrivacyKey
import app.hushpod.ui.route.settings.pane.SettingsScannerKey
import app.hushpod.ui.route.settings.pane.SettingsListenKey
import app.hushpod.ui.route.settings.pane.SettingsSynchronizationKey
import app.hushpod.ui.vm.RoamingWarningDialogState
import app.hushpod.ui.vm.SettingsViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsRoute(
    onLicenses: () -> Unit,
    onPane: (key: SettingsPaneKey) -> Unit,
    onReplayOobe: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current

    val uriHandler = LocalUriHandler.current

    val vm = viewModel { SettingsViewModel(db, settingsRepository) }

    val updatePodcastsIntervalMinutesState =
        vm.repository.behavior.updatePodcastsIntervalMinutes.collectAsState(60)
    LaunchedEffect(updatePodcastsIntervalMinutesState.value) {
        vm.updateUpdatePodcastsIntervalMinutesSlider(
            updatePodcastsIntervalMinutesState.value
        )
    }

    val deleteDownloadsAfterSecondsState =
        vm.repository.behavior.deleteDownloadsAfterSeconds.collectAsState(-1)
    LaunchedEffect(deleteDownloadsAfterSecondsState.value) {
        vm.updateDeleteDownloadsAfterSlider(
            deleteDownloadsAfterSecondsState.value
        )
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scope = rememberCoroutineScope()
    val devMode by settingsRepository.hushCast.devMode.collectAsState(initial = false)
    val versionTapCount = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val cloudOffered = HushCastCloudFeature.enabled
    val entitlementRepo = remember(context, cloudOffered) {
        if (cloudOffered) HushCastBillingGraph.entitlementRepository(context) else null
    }
    val entitlementState = entitlementRepo?.entitlementState?.collectAsStateWithLifecycle()?.value
    var showMembershipSheet by remember { mutableStateOf(false) }
    var showPaywallSheet by remember { mutableStateOf(false) }
    var showTopUp by remember { mutableStateOf(false) }
    LaunchedEffect(entitlementRepo) {
        entitlementRepo?.refreshEntitlement()
    }

    Scaffold(
        Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            CenterAlignedTopAppBar(
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    BackButton {
                        onBack()
                    }
                },
                title = {
                    Text(stringResource(R.string.route_settings))
                }
            )
        }
    ) { inset ->
        val aboutHeader = stringResource(R.string.route_settings_about)

        LazyColumn(
            Modifier
                .padding(inset)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),

            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (cloudOffered && entitlementState != null) {
                item(key = "plus_membership_card") {
                    HushPodPlusSettingsCard(
                        entitlement = entitlementState,
                        onClick = {
                            if (entitlementState.hasPlan) {
                                showMembershipSheet = true
                            } else {
                                showPaywallSheet = true
                            }
                        },
                        modifier = Modifier.padding(bottom = 14.dp),
                        onTopUp = { showTopUp = true }
                    )
                }
            }

            settingsGroup(header = "HushPod", key = "hushcast", spaceAbove = 0.dp) {
                row { pos ->
                    val wordMuting by settingsRepository.hushCast.wordMutingEnabled.collectAsState(initial = true)
                    val adPolicy by settingsRepository.hushCast.adPolicyMode.collectAsState(initial = app.hushpod.automute.dsp.AdPolicyMode.AUTO_SKIP)
                    val workerConfigured = remember {
                        app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context)
                    }
                    val modelsReady = remember { app.hushpod.automute.engine.ModelManager(context).areAllModelsReady() }
                    // Same wording as the HushPod page's status: name the worker that's in use.
                    val whereLabel = when {
                        workerConfigured && app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context) ==
                            app.hushpod.automute.engine.WorkerMode.HUSHCAST_CLOUD -> "HushPod Cloud"
                        workerConfigured -> stringResource(R.string.filter_on_computer)
                        modelsReady -> stringResource(R.string.filter_on_phone)
                        else -> null
                    }
                    val statusDesc = if (whereLabel == null) {
                        stringResource(R.string.filter_setup_prompt)
                    } else {
                        val mStr = if (wordMuting) stringResource(R.string.settings_text_status_muting_on) else stringResource(R.string.settings_text_status_muting_off)
                        val sStr = when (adPolicy) {
                            app.hushpod.automute.dsp.AdPolicyMode.AUTO_SKIP -> stringResource(R.string.settings_text_status_skipping_on)
                            app.hushpod.automute.dsp.AdPolicyMode.MARK_ONLY -> stringResource(R.string.settings_text_status_marking_only)
                            app.hushpod.automute.dsp.AdPolicyMode.OFF -> stringResource(R.string.settings_text_status_skipping_off)
                        }
                        "$mStr · $sStr · $whereLabel"
                    }
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = ""
                            )
                        },
                        label = "HushPod",
                        description = statusDesc,
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsHushCastKey())
                        }
                    )
                }
                row { pos ->
                    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
                    val scannerLayout by settingsRepository.scanner.scannerLayout.collectAsState(initial = app.hushpod.ScannerLayout.THUMB_ARC)
                    val stations by remember(db) { db.stations().observeActiveStations() }.collectAsState(initial = emptyList())
                    val scannerDesc = if (scannerEnabled) {
                        val stationPart = if (stations.isEmpty()) {
                            stringResource(R.string.scanner_settings_summary_no_stations)
                        } else {
                            androidx.compose.ui.res.pluralStringResource(
                                R.plurals.scanner_settings_summary_stations,
                                stations.size,
                                stations.size
                            )
                        }
                        stringResource(
                            R.string.scanner_settings_summary_on,
                            stationPart,
                            stringResource(scannerLayout.labelRes())
                        )
                    } else {
                        stringResource(R.string.scanner_settings_summary_off)
                    }
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Radio,
                                contentDescription = ""
                            )
                        },
                        label = stringResource(R.string.route_scanner),
                        description = scannerDesc,
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsScannerKey())
                        }
                    )
                }
                if (cloudOffered) {
                    row { pos ->
                        SettingsListItem(
                            icon = { Icon(Icons.Rounded.Devices, contentDescription = null) },
                            label = stringResource(R.string.web_sync_title),
                            description = linkedDevicesSummary(),
                            trailingContent = {
                                val plus = stringResource(R.string.billing_plus_badge)
                                HushPodPlusMark(
                                    modifier = Modifier.semantics { contentDescription = plus },
                                    size = 20.dp,
                                    cutoutColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            },
                            index = pos.index,
                            count = pos.count,
                            onClick = { onPane(SettingsListenKey()) }
                        )
                    }
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Checklist,
                                contentDescription = ""
                            )
                        },
                        label = stringResource(R.string.settings_setup_wizard),
                        description = stringResource(R.string.settings_setup_wizard_description),
                        index = pos.index,
                        count = pos.count,
                        onClick = onReplayOobe
                    )
                }
            }


            settingsGroup(key = "main") {
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.ColorLens,
                                stringResource(R.string.route_settings_appearance)
                            )
                        },
                        label = stringResource(R.string.route_settings_appearance),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsAppearanceKey())
                        }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = { Icon(Icons.Rounded.SpaceDashboard, contentDescription = null) },
                        label = stringResource(R.string.settings_layout),
                        description = stringResource(R.string.settings_layout_desc),
                        index = pos.index,
                        count = pos.count,
                        onClick = { onPane(SettingsLayoutKey()) }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                stringResource(R.string.route_settings_playback)
                            )
                        },
                        label = stringResource(R.string.route_settings_playback),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsPlaybackKey())
                        }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.DirectionsCar,
                                stringResource(R.string.settings_car_title)
                            )
                        },
                        label = stringResource(R.string.settings_car_title),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(app.hushpod.ui.route.settings.pane.SettingsAndroidAutoKey())
                        }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Storage,
                                stringResource(R.string.route_settings_database_and_backup)
                            )
                        },
                        label = stringResource(R.string.route_settings_database_and_backup),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsDatabaseKey())
                        }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Construction,
                                stringResource(R.string.settings_text_main_updates)
                            )
                        },
                        label = stringResource(R.string.settings_text_main_updates),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsBackgroundActivityKey())
                        }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Download,
                                stringResource(R.string.route_settings_downloads_and_storage)
                            )
                        },
                        label = stringResource(R.string.route_settings_downloads_and_storage),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsDownloadsAndStorageKey())
                        }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Sync,
                                stringResource(R.string.route_settings_synchronization)
                            )
                        },
                        label = stringResource(R.string.route_settings_synchronization),
                        trailingContent = if (!BuildConfig.HUSHCAST_CLOUD_ENABLED) {
                            { ExperimentalBadge() }
                        } else {
                            null
                        },
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsSynchronizationKey())
                        }
                    )
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Visibility,
                                stringResource(R.string.route_settings_privacy)
                            )
                        },
                        label = stringResource(R.string.route_settings_privacy),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onPane(SettingsPrivacyKey())
                        }
                    )
                }
            }



            settingsGroup(header = aboutHeader, key = "about") {
                row { pos ->
                    val version = remember {
                        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                        Pair(packageInfo.versionName, packageInfo.longVersionCode)
                    }

                    SettingsListItem(
                        icon = {
                            Icon(
                                painterResource(R.drawable.ic_notification_icon),
                                contentDescription = "",
                                modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        label = stringResource(R.string.app_name),
                        description = "v${version.first} (${version.second})",
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            versionTapCount.intValue++
                            if (versionTapCount.intValue >= 7 && !devMode) {
                                scope.launch { settingsRepository.hushCast.setDevMode(true) }
                                android.widget.Toast.makeText(context, "Developer mode enabled", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
                // The page offers the version that isn't from Google Play, so that one leaves it out. The
                // address is on the licenses page, as plain text.
                if (!HushCastBillingGraph.managesSubscriptionsInPlay) {
                    row { pos ->
                        SettingsListItem(
                            icon = {
                                Icon(
                                    Icons.Rounded.Code,
                                    contentDescription = ""
                                )
                            },
                            label = stringResource(R.string.settings_text_about_source),
                            description = stringResource(R.string.settings_text_about_source_desc),
                            index = pos.index,
                            count = pos.count,
                            onClick = {
                                uriHandler.openUri(GITHUB_LINK)
                            }
                        )
                    }
                }
                row { pos ->
                    SettingsListItem(
                        icon = {
                            Icon(
                                Icons.Rounded.Balance,
                                contentDescription = ""
                            )
                        },
                        label = stringResource(R.string.settings_text_about_licenses),
                        description = stringResource(R.string.settings_text_about_licenses_desc),
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            onLicenses()
                        }
                    )
                }
                if (BuildConfig.ALLOW_DONATIONS) {
                    row { pos ->
                        SettingsListItem(
                            icon = {
                                Icon(
                                    Icons.Rounded.VolunteerActivism,
                                    contentDescription = ""
                                )
                            },
                            label = stringResource(R.string.settings_text_about_kofi),
                            description = stringResource(R.string.settings_text_about_kofi_desc),
                            index = pos.index,
                            count = pos.count,
                            onClick = {
                                uriHandler.openUri(KOFI_LINK)
                            }
                        )
                    }
                }
            }

            if (devMode) {
                settingsGroup(key = "debug") {
                    row { pos ->
                        SettingsListItem(
                            icon = {
                                Icon(Icons.Rounded.Work, "Debug")
                            },
                            label = "Debug",
                            index = pos.index,
                            count = pos.count,
                            onClick = {
                                onPane(SettingsDebugKey())
                            }
                        )
                    }
                }
            }
        }
    }

    if (cloudOffered && entitlementState != null) {
        HushPodPlusMembershipSheet(
            visible = showMembershipSheet,
            entitlement = entitlementState,
            onDismiss = { showMembershipSheet = false },
            onOpenPaywall = { showPaywallSheet = true },
            onTopUp = { showTopUp = true },
            onOpenWebSync = { onPane(SettingsListenKey()) },
            onOpenAppearance = { onPane(SettingsAppearanceKey()) },
            onOpenSounds = { onPane(SettingsHushCastKey()) },
        )
        PaywallSheet(
            visible = showPaywallSheet,
            onDismiss = { showPaywallSheet = false }
        )
        PaywallSheet(
            visible = showTopUp,
            topUp = true,
            onDismiss = { showTopUp = false }
        )
    }
}

/** What's linked, or nothing before the first device is linked. */
@Composable
private fun linkedDevicesSummary(): String? {
    val context = LocalContext.current
    val keyStore = remember(context) { WebSyncKeyStore(context) }
    val names by produceState(keyStore.linkedBrowserNames) {
        if (keyStore.isOn) WebSyncManager(context, keyStore).linkedBrowsers()?.let { list -> value = list.map { it.name } }
    }
    return when (names.size) {
        0 -> null
        1 -> stringResource(R.string.web_sync_row_linked, names[0].ifBlank { stringResource(R.string.web_sync_browser) })
        else -> pluralStringResource(R.plurals.web_sync_row_linked_many, names.size, names.size)
    }
}

@Composable
fun RoamingWarningDialog(vm: SettingsViewModel) {
    val scope = rememberCoroutineScope()

    val context = LocalContext.current
    val db = LocalDatabase.current

    if(vm.roamingWarningDialogState.value != RoamingWarningDialogState.Hide) AlertDialog(
        onDismissRequest = {
            vm.roamingWarningDialogState.value = RoamingWarningDialogState.Hide
        },

        icon = {
            Icon(Icons.Rounded.Warning, contentDescription = null)
        },
        title = {
            Text(
                when (vm.roamingWarningDialogState.value) {
                    is RoamingWarningDialogState.ShowDownload -> stringResource(R.string.settings_text_roaming_download)
                    else -> stringResource(R.string.settings_text_roaming_refresh)
                }
            )
        },
        text = {
            Text(stringResource(R.string.route_settings_roaming_warning_description))
        },

        containerColor = MaterialTheme.colorScheme.errorContainer,
        iconContentColor = MaterialTheme.colorScheme.error,
        titleContentColor = MaterialTheme.colorScheme.onErrorContainer,
        textContentColor = MaterialTheme.colorScheme.onErrorContainer,

        dismissButton = {
            TextButton(
                onClick = {
                    vm.roamingWarningDialogState.value = RoamingWarningDialogState.Hide
                },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Text(stringResource(R.string.common_action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        when(vm.roamingWarningDialogState.value) {
                            is RoamingWarningDialogState.ShowUpdate -> {
                                vm.repository.behavior.setUpdatePodcastsInRoaming(true)
                                vm.requeueUpdates(context)
                            }

                            is RoamingWarningDialogState.ShowDownload -> {
                                vm.repository.behavior.setDownloadInRoaming(true)
                                vm.requeueDownloads(context, db)
                            }
                        }

                        vm.roamingWarningDialogState.value = RoamingWarningDialogState.Hide
                    }
                },

                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(stringResource(R.string.settings_text_roaming_allow))
            }
        }
    )
}