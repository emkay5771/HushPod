package app.hushpod.ui.route.settings.pane

import androidx.annotation.StringRes
import android.app.ActivityManager
import android.content.Context
import android.os.Process
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material.icons.rounded.Explicit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import app.hushpod.ui.component.settings.settingsGroupShape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.automute.dsp.AdAutoSkipScope
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.engine.CpuTopology
import app.hushpod.automute.engine.DeviceCapability
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.ModelDownloadProgress
import app.hushpod.automute.engine.ModelManager
import app.hushpod.automute.engine.MuteTimingPrecision
import app.hushpod.automute.engine.WhisperModelTier
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.ui.component.FilteringQualitySelector
import app.hushpod.ui.route.oobe.OobeDownloadGate
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.MuteRuleEntity
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.automute.worker.RuleReevaluationWorker
import app.hushpod.R
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.ui.component.PodiumSnackbarHost
import app.hushpod.ui.component.settings.SegmentedButtonLabel
import app.hushpod.ui.component.settings.SettingsGroupPosition
import app.hushpod.ui.component.settings.SettingsGroupSurface
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.hushcast.HushCastLabels
import app.hushpod.ui.hushcast.SoundRow
import app.hushpod.ui.hushcast.SoundUse
import app.hushpod.ui.qr.QrScanResult
import app.hushpod.ui.qr.rememberQrScanner
import app.hushpod.ui.route.settings.SettingsPaneKey
import app.hushpod.ui.share.ShareTimeSavedButton
import app.hushpod.ui.share.TimeSavedCover
import app.hushpod.ui.share.TimeSavedShareSheet
import app.hushpod.ui.share.rememberPodcastCovers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The files for finding ads, which only podcasts have. */
private const val AD_FILES_MB = 410

enum class HushCastSettingsSection(@param:StringRes val titleRes: Int) {
    HUB(R.string.app_name),
    MUTING(R.string.filter_section_muting),
    SPONSORS(R.string.filter_section_sponsors),
    WORD_LIST(R.string.filter_section_words),
    PROCESSING(R.string.filter_section_where),
    ADVANCED(R.string.filter_section_advanced),
    IMPACT(R.string.filter_section_saved)
}

@kotlinx.parcelize.Parcelize
@Serializable
data class SettingsHushCastKey(
    val section: HushCastSettingsSection = HushCastSettingsSection.HUB
) : SettingsPaneKey()

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)
@Composable
fun SettingsHushCastPane(
    section: HushCastSettingsSection = HushCastSettingsSection.HUB,
    navigationIcon: @Composable () -> Unit,
    onNavigate: (SettingsPaneKey) -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val settingsRepository = LocalSettingsRepository.current
    val autoMuteDb = remember(context) { AutoMuteDatabase.getInstance(context) }
    val modelManager = remember(context) { ModelManager(context) }
    val entitlementRepo = remember(context) { app.hushpod.billing.HushCastBillingGraph.entitlementRepository(context) }
    val billingProvider = remember(context) { app.hushpod.billing.HushCastBillingGraph.billingProvider(context) }
    val cloudEntitlement by entitlementRepo.entitlementState.collectAsStateWithLifecycle()
    var showPaywallSheet by remember { mutableStateOf(false) }

    val rules by autoMuteDb.dao().observeRules().collectAsStateWithLifecycle(initialValue = emptyList())
    val reclaimedByCategory by autoMuteDb.dao().observeReclaimedTimeByCategory().collectAsStateWithLifecycle(initialValue = emptyList())
    val topPodcastsReclaimed by autoMuteDb.dao().observeTopPodcastsReclaimed(8).collectAsStateWithLifecycle(initialValue = emptyList())
    var modelsReady by remember { mutableStateOf(modelManager.areAllModelsReady()) }
    var wordFilesReady by remember { mutableStateOf(modelManager.areWordMuteModelsReady()) }
    var adFilesReady by remember { mutableStateOf(modelManager.areAdModelsReady()) }
    var downloadedMb by remember { mutableStateOf((modelManager.totalDownloadedBytes() / (1024L * 1024L)).toInt()) }
    // A model download started elsewhere (the setup wizard runs ModelDownloadWorker in the
    // background) refreshes this page when it finishes.  Without this the page kept showing
    // "Not downloaded" until the app was restarted.
    val backgroundModelWork by remember(context) {
        androidx.work.WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(app.hushpod.automute.worker.ModelDownloadWorker.UNIQUE_NAME)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    LaunchedEffect(backgroundModelWork.map { it.state }) {
        if (backgroundModelWork.any { it.state == androidx.work.WorkInfo.State.SUCCEEDED }) {
            modelsReady = modelManager.areAllModelsReady()
            wordFilesReady = modelManager.areWordMuteModelsReady()
            adFilesReady = modelManager.areAdModelsReady()
            downloadedMb = (modelManager.totalDownloadedBytes() / (1024L * 1024L)).toInt()
        }
    }
    var downloadProgress by remember { mutableStateOf<ModelDownloadProgress?>(null) }
    val chargingOnly by remember(context) { HushCastPrefs.analyzeOnlyWhileChargingFlow(context) }
        .collectAsStateWithLifecycle(initialValue = remember(context) { HushCastPrefs.isAnalyzeOnlyWhileCharging(context) })
    var downloadError by remember { mutableStateOf<String?>(null) }

    val wordMutingEnabled by settingsRepository.hushCast.wordMutingEnabled.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.wordMutingEnabled
    )
    val previewMuting by settingsRepository.hushCast.previewMuting.collectAsStateWithLifecycle(
        initialValue = false
    )
    val selectedActionMode by settingsRepository.hushCast.muteActionMode.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.defaultActionMode
    )
    val selectedAdPolicy by settingsRepository.hushCast.adPolicyMode.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.defaultAdPolicy
    )
    val selectedAutoSkipScope by settingsRepository.hushCast.adAutoSkipScope.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.autoSkipScope
    )
    val selectedClasses by settingsRepository.hushCast.adAutoSkipClasses.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.autoSkipClasses
    )
    val sponsorSkipSoundEnabled by settingsRepository.hushCast.sponsorSkipSoundEnabled.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.sponsorSkipSoundEnabled
    )
    val wordSound by settingsRepository.hushCast.wordSound.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.wordSound
    )
    val devMode by settingsRepository.hushCast.devMode.collectAsStateWithLifecycle(initialValue = false)

    /** One of the four user-facing modes; "Sound" plays the sound they chose last. */
    fun chooseMode(mode: MuteActionMode) {
        val resolved = HushCastLabels.resolveUserChoice(mode, wordSound)
        HushCastEngineBridge.defaultActionMode = resolved
        scope.launch { settingsRepository.hushCast.setMuteActionMode(resolved) }
    }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(section) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        // Only when HushPod Cloud is offered: otherwise opening Settings never contacts it.
        if (app.hushpod.billing.HushCastCloudFeature.enabled &&
            (section == HushCastSettingsSection.HUB || section == HushCastSettingsSection.PROCESSING)
        ) {
            entitlementRepo.refreshEntitlement()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        snackbarHost = { PodiumSnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = navigationIcon,
                title = { Text(stringResource(section.titleRes)) }
            )
        }
    ) { padding ->
        when (section) {
            HushCastSettingsSection.HUB -> {
                val workerMode by remember(context) { HushCastPrefs.workerModeFlow(context) }
                    .collectAsStateWithLifecycle(initialValue = HushCastPrefs.getWorkerMode(context))
                val workerConfigured = HushCastPrefs.isWorkerActive(context)
                val whereLabel = when {
                    workerMode == WorkerMode.HUSHCAST_CLOUD -> "HushPod Cloud"
                    workerConfigured -> stringResource(R.string.filter_on_computer)
                    modelsReady -> stringResource(R.string.filter_on_phone)
                    else -> null
                }
                val statusText = if (whereLabel == null) {
                    stringResource(R.string.filter_setup_prompt)
                } else {
                    val mutingStr = if (wordMutingEnabled) stringResource(R.string.settings_text_status_muting_on) else stringResource(R.string.settings_text_status_muting_off)
                    val skipStr = when (selectedAdPolicy) {
                        AdPolicyMode.AUTO_SKIP -> stringResource(R.string.settings_text_status_skipping_on)
                        AdPolicyMode.MARK_ONLY -> stringResource(R.string.settings_text_status_marking_only)
                        AdPolicyMode.OFF -> stringResource(R.string.settings_text_status_skipping_off)
                    }
                    "$mutingStr · $skipStr · $whereLabel"
                }

                SettingsLazyColumn(padding) {
                    settingsGroup(key = "status", spaceAbove = 0.dp) {
                        row { pos ->
                            SettingsGroupSurface(
                                position = pos,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentPadding = PaddingValues(16.dp)
                            ) {
                                Column(Modifier.semantics(mergeDescendants = true) { }) {
                                    Text(
                                        text = stringResource(R.string.settings_text_status_title),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    if (app.hushpod.billing.HushCastCloudFeature.enabled &&
                        (workerMode == WorkerMode.HUSHCAST_CLOUD || cloudEntitlement.hasActiveCloudAccess || cloudEntitlement.totalAvailableSeconds > 0)
                    ) {
                        settingsGroup(key = "cloud_usage") {
                            row { _ ->
                                app.hushpod.billing.CloudUsageMeterCard(
                                    entitlement = cloudEntitlement,
                                    actionLabel = if (cloudEntitlement.hasActiveCloudAccess) stringResource(R.string.settings_text_cloud_manage) else stringResource(R.string.settings_text_cloud_upgrade),
                                    onActionClick = { showPaywallSheet = true }
                                )
                            }
                        }
                    }

                    settingsGroup(key = "reclaimed") {
                        row { pos ->
                            val totalReclaimedMs = reclaimedByCategory.sumOf { it.totalMs }
                            val totalSkips = reclaimedByCategory.sumOf { it.totalCount }
                            val breakdown = buildList {
                                val adsMs = reclaimedByCategory.firstOrNull { it.category == "sponsor_ad" }?.totalMs ?: 0L
                                val introOutroMs = reclaimedByCategory.firstOrNull { it.category == "boilerplate" }?.totalMs ?: 0L
                                val promoMs = reclaimedByCategory.filter {
                                    it.category == "house_promo" || it.category == "membership_pitch"
                                }.sumOf { it.totalMs }
                                if (adsMs > 0L) add(stringResource(R.string.settings_text_saved_ads, formatReclaimedDuration(adsMs)))
                                if (introOutroMs > 0L) add(stringResource(R.string.settings_text_saved_intros, formatReclaimedDuration(introOutroMs)))
                                if (promoMs > 0L) add(stringResource(R.string.settings_text_saved_promos, formatReclaimedDuration(promoMs)))
                            }.joinToString(" · ")
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Speed, null) },
                                label = if (totalReclaimedMs > 0L) {
                                    stringResource(R.string.filter_saved_amount, formatReclaimedDuration(totalReclaimedMs))
                                } else {
                                    stringResource(R.string.filter_section_saved)
                                },
                                description = if (totalReclaimedMs > 0L) {
                                    listOfNotNull(
                                        breakdown.takeIf { it.isNotBlank() },
                                        pluralStringResource(R.plurals.card_saved_skipped, totalSkips, totalSkips)
                                    ).joinToString(" · ")
                                } else {
                                    stringResource(R.string.filter_saved_empty)
                                },
                                index = pos.index,
                                count = pos.count,
                                onClick = { onNavigate(SettingsHushCastKey(HushCastSettingsSection.IMPACT)) }
                            )
                        }
                    }

                    settingsGroup(key = "sections") {
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.AutoMirrored.Rounded.VolumeOff, null) },
                                label = stringResource(R.string.filter_section_muting),
                                description = if (wordMutingEnabled) {
                                    stringResource(R.string.settings_text_muting_on, HushCastLabels.modeLabel(selectedActionMode))
                                } else {
                                    stringResource(R.string.oobe_level_off)
                                },
                                index = pos.index,
                                count = pos.count,
                                onClick = { onNavigate(SettingsHushCastKey(HushCastSettingsSection.MUTING)) }
                            )
                        }
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Shield, null) },
                                label = stringResource(R.string.filter_section_sponsors),
                                description = when (selectedAdPolicy) {
                                    AdPolicyMode.AUTO_SKIP -> stringResource(R.string.settings_text_ads_auto)
                                    AdPolicyMode.MARK_ONLY -> stringResource(R.string.settings_text_ads_mark)
                                    AdPolicyMode.OFF -> stringResource(R.string.oobe_level_off)
                                },
                                index = pos.index,
                                count = pos.count,
                                onClick = { onNavigate(SettingsHushCastKey(HushCastSettingsSection.SPONSORS)) }
                            )
                        }
                        row { pos ->
                            val hubFilters by remember(context) { HushCastPrefs.filterSettingsFlow(context) }
                                .collectAsStateWithLifecycle(initialValue = HushCastPrefs.getFilterSettings(context))
                            SettingsListItem(
                                icon = { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, null) },
                                label = stringResource(R.string.filter_section_words),
                                description = buildList {
                                    add(stringResource(R.string.settings_text_words_profanity, FilterLabels.level(hubFilters.profanity)))
                                    if (hubFilters.explicit) add(stringResource(R.string.settings_text_words_explicit))
                                    if (hubFilters.religious) add(stringResource(R.string.settings_text_words_religious))
                                    if (rules.isNotEmpty()) add(pluralStringResource(R.plurals.settings_text_words_own, rules.size, rules.size))
                                }.joinToString(" · "),
                                index = pos.index,
                                count = pos.count,
                                onClick = { onNavigate(SettingsHushCastKey(HushCastSettingsSection.WORD_LIST)) }
                            )
                        }
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Download, null) },
                                label = stringResource(R.string.filter_section_where),
                                description = whereLabel ?: stringResource(R.string.filter_setup_prompt),
                                index = pos.index,
                                count = pos.count,
                                onClick = { onNavigate(SettingsHushCastKey(HushCastSettingsSection.PROCESSING)) }
                            )
                        }
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Tune, null) },
                                label = stringResource(R.string.filter_section_advanced),
                                description = stringResource(R.string.filter_advanced_desc),
                                index = pos.index,
                                count = pos.count,
                                onClick = { onNavigate(SettingsHushCastKey(HushCastSettingsSection.ADVANCED)) }
                            )
                        }
                    }
                }
            }

            HushCastSettingsSection.MUTING -> {
                var selectedPrecision by remember {
                    mutableStateOf(HushCastPrefs.getMuteTimingPrecision(context))
                }

                SettingsLazyColumn(padding) {
                    settingsGroup(key = "muting", spaceAbove = 0.dp) {
                        row { pos ->
                            SettingsSwitchListItem(
                                checked = wordMutingEnabled,
                                onCheckedChange = {
                                    HushCastEngineBridge.wordMutingEnabled = it
                                    scope.launch { settingsRepository.hushCast.setWordMutingEnabled(it) }
                                },
                                icon = { Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null) },
                                label = stringResource(R.string.settings_text_muting_words),
                                description = stringResource(R.string.settings_text_muting_words_desc),
                                index = pos.index,
                                count = pos.count
                            )
                        }
                    }

                    settingsGroup(header = resources.getString(R.string.settings_text_muting_mode), key = "mode") {
                        row { pos ->
                            SettingsGroupSurface(position = pos) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                                        options = HushCastLabels.userModes,
                                        selected = HushCastLabels.userModes.firstOrNull { HushCastLabels.sameUserChoice(it, selectedActionMode) }
                                            ?: HushCastLabels.userModes.first(),
                                        onSelect = { chooseMode(it) },
                                        enabled = wordMutingEnabled
                                    ) { mode ->
                                        Text(
                                            HushCastLabels.modeLabel(mode),
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = HushCastLabels.modeDescription(selectedActionMode),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (HushCastLabels.isSound(selectedActionMode)) {
                        settingsGroup(key = "mute_sound") {
                            row { pos -> SoundRow(SoundUse.WORDS, position = pos, enabled = wordMutingEnabled) }
                        }
                    }

                    settingsGroup(
                        header = resources.getString(R.string.settings_text_timing_title),
                        description = resources.getString(R.string.settings_text_timing_desc),
                        key = "precision"
                    ) {
                        MuteTimingPrecision.entries.forEach { precision ->
                            row(key = precision.name) { pos ->
                                ChoiceRow(
                                    position = pos,
                                    title = stringResource(precision.labelRes),
                                    selected = selectedPrecision == precision,
                                    enabled = wordMutingEnabled,
                                    onSelect = {
                                        selectedPrecision = precision
                                        HushCastPrefs.setMuteTimingPrecision(context, precision)
                                        RuleReevaluationWorker.enqueue(
                                            context = context,
                                            prePadMs = precision.prePadMs,
                                            postPadMs = precision.postPadMs,
                                            defaultActionMode = selectedActionMode
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            HushCastSettingsSection.SPONSORS -> {
                val skippingOn = selectedAdPolicy != AdPolicyMode.OFF

                SettingsLazyColumn(padding) {
                    settingsGroup(header = resources.getString(R.string.settings_text_ads_header), key = "policy", spaceAbove = 0.dp) {
                        row { pos ->
                            SettingsGroupSurface(position = pos) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val policies = listOf(
                                        AdPolicyMode.AUTO_SKIP to stringResource(R.string.settings_text_ads_auto),
                                        AdPolicyMode.MARK_ONLY to stringResource(R.string.settings_text_ads_mark),
                                        AdPolicyMode.OFF to stringResource(R.string.oobe_level_off)
                                    )
                                    app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                                        options = policies,
                                        selected = policies.firstOrNull { it.first == selectedAdPolicy } ?: policies.first(),
                                        onSelect = { (policy, _) ->
                                            HushCastEngineBridge.defaultAdPolicy = policy
                                            HushCastEngineBridge.adSkipObserver.policyMode = policy
                                            scope.launch { settingsRepository.hushCast.setAdPolicyMode(policy) }
                                        }
                                    ) { (_, label) ->
                                        Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        text = when (selectedAdPolicy) {
                                            AdPolicyMode.AUTO_SKIP -> stringResource(R.string.settings_text_ads_auto_desc)
                                            AdPolicyMode.MARK_ONLY -> stringResource(R.string.settings_text_ads_mark_desc)
                                            AdPolicyMode.OFF -> stringResource(R.string.settings_text_ads_off_desc)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (selectedAdPolicy == AdPolicyMode.AUTO_SKIP) {
                        settingsGroup(header = resources.getString(R.string.settings_text_ads_when), key = "confidence") {
                            row { pos ->
                                SettingsGroupSurface(position = pos) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val scopes = listOf(
                                            AdAutoSkipScope.HIGH_CONFIDENCE_ONLY to stringResource(R.string.settings_text_ads_when_sure),
                                            AdAutoSkipScope.MODERATE_AND_HIGH to stringResource(R.string.settings_text_ads_when_balanced),
                                            AdAutoSkipScope.ALL_DETECTED to stringResource(R.string.settings_text_ads_when_all)
                                        )
                                        app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                                            options = scopes,
                                            selected = scopes.firstOrNull { it.first == selectedAutoSkipScope } ?: scopes.first(),
                                            onSelect = { (scopeVal, _) ->
                                                HushCastEngineBridge.autoSkipScope = scopeVal
                                                scope.launch { settingsRepository.hushCast.setAdAutoSkipScope(scopeVal) }
                                            },
                                            enabled = skippingOn
                                        ) { (_, label) ->
                                            Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        }
                                        Text(
                                            text = when (selectedAutoSkipScope) {
                                                AdAutoSkipScope.HIGH_CONFIDENCE_ONLY ->
                                                    stringResource(R.string.settings_text_ads_when_sure_desc)
                                                AdAutoSkipScope.MODERATE_AND_HIGH ->
                                                    stringResource(R.string.settings_text_ads_when_balanced_desc)
                                                AdAutoSkipScope.ALL_DETECTED ->
                                                    stringResource(R.string.settings_text_ads_when_all_desc)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        settingsGroup(header = resources.getString(R.string.settings_text_ads_what), key = "classes") {
                            listOf(
                                "sponsor_ad" to R.string.card_saved_ads,
                                "house_promo" to R.string.card_saved_promos,
                                "membership_pitch" to R.string.card_saved_memberships,
                                "boilerplate" to R.string.card_saved_intros
                            ).forEach { (cls, label) ->
                                row(key = cls) { pos ->
                                    val checked = cls in selectedClasses
                                    SettingsSwitchListItem(
                                        checked = checked,
                                        enabled = skippingOn,
                                        onCheckedChange = {
                                            val updated = if (checked) selectedClasses - cls else selectedClasses + cls
                                            HushCastEngineBridge.autoSkipClasses = updated
                                            scope.launch { settingsRepository.hushCast.setAdAutoSkipClasses(updated) }
                                        },
                                        label = stringResource(label),
                                        index = pos.index,
                                        count = pos.count
                                    )
                                }
                            }
                        }
                    }

                    settingsGroup(header = resources.getString(R.string.sound_skip_title), key = "skip_sound") {
                        row { pos ->
                            SettingsSwitchListItem(
                                checked = sponsorSkipSoundEnabled,
                                enabled = skippingOn,
                                onCheckedChange = { enabled ->
                                    HushCastEngineBridge.sponsorSkipSoundEnabled = enabled
                                    scope.launch { settingsRepository.hushCast.setSponsorSkipSoundEnabled(enabled) }
                                },
                                icon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
                                label = stringResource(R.string.settings_text_ads_sound),
                                description = stringResource(R.string.settings_text_ads_sound_desc),
                                index = pos.index,
                                count = pos.count
                            )
                        }

                        if (sponsorSkipSoundEnabled && skippingOn) {
                            row(key = "sound") { pos -> SoundRow(SoundUse.ADS, position = pos) }
                        }
                    }
                }
            }

            HushCastSettingsSection.WORD_LIST -> {
                var newPattern by remember { mutableStateOf("") }
                var isRegex by remember { mutableStateOf(false) }
                var searchQuery by remember { mutableStateOf("") }
                var shownSheet by remember { mutableStateOf<FilterWordsSheetKind?>(null) }

                // The built-in filters (1.0.45): a profanity level, Explicit content, religious
                // exclamations.  They live in the engine's preferences, which the matcher reads.
                val filters by remember(context) { HushCastPrefs.filterSettingsFlow(context) }
                    .collectAsStateWithLifecycle(initialValue = HushCastPrefs.getFilterSettings(context))
                // The level to come back to when profanity muting is switched on again.
                var lastLevel by androidx.compose.runtime.saveable.rememberSaveable {
                    mutableStateOf(
                        filters.profanity.takeIf { it != app.hushpod.automute.matcher.ProfanityLevel.OFF }
                            ?: app.hushpod.automute.matcher.ProfanityLevel.STANDARD
                    )
                }

                fun updateFilters(next: app.hushpod.automute.matcher.FilterSettings) {
                    HushCastPrefs.setFilterSettings(context, next)
                    if (next.profanity != app.hushpod.automute.matcher.ProfanityLevel.OFF) lastLevel = next.profanity
                    RuleReevaluationWorker.enqueue(context = context, defaultActionMode = selectedActionMode)
                }

                val filteredRules = remember(rules, searchQuery) {
                    val q = searchQuery.trim()
                    if (q.isEmpty()) rules
                    else rules.filter { it.pattern.contains(q, ignoreCase = true) }
                }

                val reevalInfos by androidx.work.WorkManager.getInstance(context)
                    .getWorkInfosForUniqueWorkFlow(RuleReevaluationWorker.UNIQUE_NAME)
                    .collectAsStateWithLifecycle(initialValue = emptyList())
                val updating = reevalInfos.any { !it.state.isFinished }

                fun addWord() {
                    val pat = newPattern.trim()
                    if (pat.isEmpty()) return
                    newPattern = ""
                    scope.launch {
                        autoMuteDb.dao().upsertRuleIfNew(
                            MuteRuleEntity(
                                pattern = pat,
                                isRegex = isRegex,
                                // Follow the global mute mode, so changing it applies.
                                actionMode = app.hushpod.automute.storage.DEFAULT_RULE_MODE
                            )
                        )
                        RuleReevaluationWorker.enqueue(
                            context = context,
                            defaultActionMode = selectedActionMode
                        )
                    }
                }

                fun deleteRuleWithUndo(rule: MuteRuleEntity) {
                    scope.launch {
                        autoMuteDb.dao().deleteRule(rule.id)
                        RuleReevaluationWorker.enqueue(
                            context = context,
                            defaultActionMode = selectedActionMode
                        )
                        val res = snackbarHostState.showSnackbar(
                            message = resources.getString(R.string.settings_text_words_removed, rule.pattern),
                            actionLabel = resources.getString(R.string.common_action_undo),
                            duration = SnackbarDuration.Short
                        )
                        if (res == SnackbarResult.ActionPerformed) {
                            autoMuteDb.dao().upsertRuleIfNew(rule.copy(id = 0))
                            RuleReevaluationWorker.enqueue(
                                context = context,
                                defaultActionMode = selectedActionMode
                            )
                        }
                    }
                }

                SettingsLazyColumn(padding, Modifier.focusTarget()) {
                    settingsGroup(
                        header = resources.getString(R.string.oobe_filter_profanity),
                        description = if (updating) resources.getString(R.string.settings_text_words_updating) else null,
                        key = "profanity",
                        spaceAbove = 0.dp
                    ) {
                        row { pos ->
                            SettingsSwitchListItem(
                                checked = filters.profanity != app.hushpod.automute.matcher.ProfanityLevel.OFF,
                                onCheckedChange = { on ->
                                    updateFilters(
                                        filters.copy(
                                            profanity = if (on) lastLevel else app.hushpod.automute.matcher.ProfanityLevel.OFF
                                        )
                                    )
                                },
                                icon = { Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null) },
                                label = stringResource(R.string.settings_text_words_mute_profanity),
                                description = FilterLabels.levelDescription(filters.profanity),
                                index = pos.index,
                                count = pos.count
                            )
                        }
                        if (filters.profanity != app.hushpod.automute.matcher.ProfanityLevel.OFF) {
                            row { pos ->
                                SettingsGroupSurface(position = pos) {
                                    app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                                        options = FilterLabels.levels,
                                        selected = filters.profanity,
                                        onSelect = { updateFilters(filters.copy(profanity = it)) }
                                    ) { level ->
                                        Text(
                                            FilterLabels.level(level),
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Visibility, contentDescription = null) },
                                label = stringResource(R.string.oobe_filter_see_muted),
                                description = stringResource(R.string.settings_text_words_see_muted_desc),
                                index = pos.index,
                                count = pos.count,
                                onClick = { shownSheet = FilterWordsSheetKind.PROFANITY }
                            )
                        }
                    }

                    settingsGroup(header = resources.getString(R.string.settings_text_words_other_filters), key = "filters") {
                        row { pos ->
                            SettingsSwitchListItem(
                                checked = filters.explicit,
                                onCheckedChange = { updateFilters(filters.copy(explicit = it)) },
                                icon = { Icon(Icons.Rounded.Explicit, contentDescription = null) },
                                label = stringResource(R.string.oobe_filter_explicit),
                                description = stringResource(R.string.settings_text_words_explicit_desc),
                                index = pos.index,
                                count = pos.count
                            )
                        }
                        row { pos ->
                            SettingsSwitchListItem(
                                checked = filters.religious,
                                onCheckedChange = { updateFilters(filters.copy(religious = it)) },
                                icon = { Icon(Icons.Rounded.VoiceOverOff, contentDescription = null) },
                                label = stringResource(R.string.oobe_filter_religious),
                                description = stringResource(R.string.settings_text_words_religious_desc),
                                index = pos.index,
                                count = pos.count
                            )
                        }
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Visibility, contentDescription = null) },
                                label = stringResource(R.string.settings_text_words_see_phrases),
                                index = pos.index,
                                count = pos.count,
                                onClick = { shownSheet = FilterWordsSheetKind.OTHER }
                            )
                        }
                    }

                    settingsGroup(
                        header = resources.getString(R.string.settings_text_words_yours),
                        description = resources.getString(R.string.settings_text_words_yours_desc),
                        key = "add"
                    ) {
                        row { pos ->
                            SettingsGroupSurface(position = pos) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = newPattern,
                                        onValueChange = { newPattern = it },
                                        label = { Text(if (isRegex) stringResource(R.string.settings_text_words_pattern) else stringResource(R.string.settings_text_words_word_or_phrase)) },
                                        supportingText = if (isRegex) {
                                            { Text(stringResource(R.string.settings_text_words_pattern_tip)) }
                                        } else null,
                                        trailingIcon = {
                                            // Regex is for the few who need it: a toggle in the field,
                                            // not a row of its own.
                                            androidx.compose.material3.IconToggleButton(
                                                checked = isRegex,
                                                onCheckedChange = { isRegex = it }
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Code,
                                                    contentDescription = stringResource(R.string.settings_text_words_match_pattern),
                                                    tint = if (isRegex) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        enabled = newPattern.isNotBlank(),
                                        onClick = { addWord() }
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.settings_text_words_add))
                                    }
                                }
                            }
                        }
                        if (rules.size > 8) {
                            row { _ ->
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                    label = { Text(stringResource(R.string.settings_text_words_search)) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                )
                            }
                        }
                    }

                    settingsGroup(key = "rules", spaceAbove = 8.dp) {
                        filteredRules.forEach { rule ->
                            row(key = rule.id) { pos ->
                                val dismissState = rememberSwipeToDismissBoxState(
                                    confirmValueChange = { value ->
                                        if (value == SwipeToDismissBoxValue.EndToStart || value == SwipeToDismissBoxValue.StartToEnd) {
                                            deleteRuleWithUndo(rule)
                                            true
                                        } else false
                                    }
                                )
                                val modeLabel = if (rule.actionMode.equals(app.hushpod.automute.storage.DEFAULT_RULE_MODE, ignoreCase = true)) {
                                    HushCastLabels.modeLabel(selectedActionMode)
                                } else {
                                    runCatching { MuteActionMode.valueOf(rule.actionMode) }.getOrNull()
                                        ?.let { HushCastLabels.modeLabel(it) }
                                        ?: rule.actionMode.lowercase().replace('_', ' ')
                                }
                                LaunchedEffect(dismissState.targetValue) {
                                    if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                                    }
                                }
                                SwipeToDismissBox(
                                    state = dismissState,
                                    // Clip to the row's group shape, so the delete background
                                    // keeps the row's corners while it's dragged.
                                    modifier = Modifier
                                        .animateItem(
                                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                            fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                        )
                                        .clip(settingsGroupShape(pos)),
                                    backgroundContent = {
                                        val direction = dismissState.dismissDirection
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    if (direction == SwipeToDismissBoxValue.Settled) Color.Transparent
                                                    else MaterialTheme.colorScheme.errorContainer
                                                )
                                                .padding(horizontal = 24.dp),
                                            contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
                                                Alignment.CenterStart
                                            } else {
                                                Alignment.CenterEnd
                                            }
                                        ) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                    }
                                ) {
                                    // The whole row toggles the word and is announced as a switch;
                                    // the Switch only shows the state.
                                    SettingsListItem(
                                        modifier = Modifier.semantics {
                                            role = Role.Switch
                                            toggleableState = ToggleableState(rule.enabled)
                                        },
                                        content = {
                                            Text(rule.pattern, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        },
                                        description = if (rule.isRegex) stringResource(R.string.settings_text_words_mode_pattern, modeLabel) else modeLabel,
                                        trailingContent = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Switch(
                                                    checked = rule.enabled,
                                                    onCheckedChange = null
                                                )
                                                IconButton(onClick = { deleteRuleWithUndo(rule) }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.settings_text_words_delete, rule.pattern))
                                                }
                                            }
                                        },
                                        index = pos.index,
                                        count = pos.count,
                                        onClick = {
                                            val next = !rule.enabled
                                            haptic.performHapticFeedback(
                                                if (next) androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn
                                                else androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff
                                            )
                                            scope.launch {
                                                autoMuteDb.dao().setRuleEnabled(rule.id, next)
                                                RuleReevaluationWorker.enqueue(context = context, defaultActionMode = selectedActionMode)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                shownSheet?.let { kind ->
                    FilterWordsSheet(kind = kind, filters = filters, onDismiss = { shownSheet = null })
                }
            }

            HushCastSettingsSection.PROCESSING -> {
                val workerMode by remember(context) { HushCastPrefs.workerModeFlow(context) }
                    .collectAsStateWithLifecycle(initialValue = HushCastPrefs.getWorkerMode(context))
                var desktopUrl by remember { mutableStateOf(HushCastPrefs.getSelfHostedWorkerUrl(context)) }
                var desktopToken by remember { mutableStateOf(HushCastPrefs.getSelfHostedWorkerToken(context)) }
                var desktopStatus by remember { mutableStateOf<String?>(null) }
                var desktopBusy by remember { mutableStateOf(false) }
                val scanWorkerQr = rememberQrScanner { result ->
                    when (result) {
                        QrScanResult.Cancelled -> {
                            desktopStatus = null
                            desktopBusy = false
                        }

                        is QrScanResult.Unavailable -> {
                            desktopStatus = resources.getString(R.string.filter_connect_scanner_failed)
                            desktopBusy = false
                        }

                        is QrScanResult.Found -> {
                            val parsed = parseWorkerPairingPayload(result.text)
                            if (parsed == null) {
                                desktopStatus = resources.getString(R.string.filter_connect_wrong_code)
                                desktopBusy = false
                                return@rememberQrScanner
                            }
                            val (scannedUrl, scannedToken) = parsed
                            desktopUrl = scannedUrl
                            HushCastPrefs.setDesktopWorkerUrl(context, scannedUrl)
                            if (scannedToken.isNotBlank()) {
                                desktopToken = scannedToken
                                HushCastPrefs.setDesktopWorkerToken(context, scannedToken)
                            }
                            desktopStatus = resources.getString(R.string.filter_connect_checking)
                            scope.launch {
                                try {
                                    val effectiveToken = scannedToken.ifBlank { desktopToken }
                                    desktopStatus = checkComputer(context, scannedUrl, effectiveToken)
                                } catch (t: Throwable) {
                                    desktopStatus = resources.getString(R.string.filter_connect_failed)
                                } finally {
                                    desktopBusy = false
                                }
                            }
                        }
                    }
                }
                var cloudStatus by remember { mutableStateOf<String?>(null) }
                var findingPlan by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                if (findingPlan) {
                    app.hushpod.billing.HushCastBillingGraph.findPlanDialog?.invoke(
                        { found ->
                            findingPlan = false
                            cloudStatus = app.hushpod.billing.restoredText(resources, found)
                        },
                        { findingPlan = false }
                    )
                }
                var cloudBusy by remember { mutableStateOf(false) }
                var autoDownloadMethod by remember { mutableStateOf(HushCastPrefs.getAutoDownloadMethod(context)) }
                val desktopActive = workerMode == WorkerMode.HUSHCAST_CLOUD ||
                    (workerMode == WorkerMode.SELF_HOSTED && desktopUrl.isNotBlank())
                var showLocalModels by remember { mutableStateOf(!desktopActive) }

                val whereHeader = stringResource(R.string.filter_where_title)
                val newDownloadsHeader = stringResource(R.string.filter_new_title)
                val newDownloadsDescription = stringResource(R.string.filter_new_desc)
                val filesHeader = stringResource(R.string.filter_files_header)
                val batteryHeader = stringResource(R.string.filter_battery_header)

                SettingsLazyColumn(padding, Modifier.focusTarget()) {
                    settingsGroup(
                        header = whereHeader,
                        key = "worker",
                        spaceAbove = 0.dp
                    ) {
                        row { pos ->
                            SettingsGroupSurface(position = pos) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val modes = listOfNotNull(
                                        WorkerMode.OFF to stringResource(R.string.filter_where_phone),
                                        (WorkerMode.HUSHCAST_CLOUD to stringResource(R.string.filter_where_cloud)).takeIf {
                                            app.hushpod.billing.HushCastCloudFeature.enabled ||
                                                workerMode == WorkerMode.HUSHCAST_CLOUD
                                        },
                                        WorkerMode.SELF_HOSTED to stringResource(R.string.filter_where_computer)
                                    )
                                    app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                                        options = modes,
                                        selected = modes.firstOrNull { it.first == workerMode } ?: modes.first(),
                                        onSelect = { (mode, _) ->
                                            HushCastPrefs.setWorkerMode(context, mode)
                                            if (mode == WorkerMode.HUSHCAST_CLOUD) {
                                                scope.launch { entitlementRepo.refreshEntitlement() }
                                            }
                                        }
                                    ) { (_, label) ->
                                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        text = when (workerMode) {
                                            WorkerMode.OFF -> stringResource(R.string.filter_where_phone_desc)
                                            WorkerMode.HUSHCAST_CLOUD -> stringResource(R.string.filter_where_cloud_desc)
                                            WorkerMode.SELF_HOSTED -> stringResource(R.string.settings_text_where_own_desc)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (workerMode == WorkerMode.HUSHCAST_CLOUD) {
                            val hasHours = cloudEntitlement.hasPlan || cloudEntitlement.totalAvailableSeconds > 0
                            if (hasHours) {
                                row { pos -> app.hushpod.billing.CloudHoursSetting(cloudEntitlement, pos.index, pos.count) }
                            }
                            row { pos ->
                                SettingsGroupSurface(position = pos) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        if (!hasHours) {
                                            androidx.compose.material3.Surface(
                                                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        app.hushpod.billing.HushPodPlusMark(
                                                            size = 20.dp,
                                                            cutoutColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                                        )
                                                        Text(
                                                            text = stringResource(R.string.filter_trial_title),
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                                                        )
                                                    }
                                                    Text(
                                                        text = stringResource(R.string.filter_trial_body),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                        cloudStatus?.let { msg ->
                                            Text(
                                                text = msg,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Button(
                                                enabled = !cloudBusy,
                                                onClick = { showPaywallSheet = true },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    if (cloudEntitlement.isQuotaExhausted) stringResource(R.string.hours_top_up)
                                                    else if (cloudEntitlement.hasPlan) stringResource(R.string.settings_text_where_upgrade_top_up)
                                                    else stringResource(R.string.settings_text_where_trial_subscribe)
                                                )
                                            }
                                            OutlinedButton(
                                                enabled = !cloudBusy,
                                                onClick = {
                                                    cloudBusy = true
                                                    cloudStatus = resources.getString(R.string.settings_text_where_restoring)
                                                    scope.launch {
                                                        billingProvider.restorePurchases().fold(
                                                            onSuccess = { restored ->
                                                                cloudStatus = if (restored.hasPlan) {
                                                                    app.hushpod.billing.restoredText(resources, restored)
                                                                } else if (app.hushpod.billing.HushCastBillingGraph.findPlanDialog != null) {
                                                                    findingPlan = true
                                                                    null
                                                                } else {
                                                                    resources.getString(R.string.billing_no_active_sub)
                                                                }
                                                            },
                                                            onFailure = {
                                                                cloudStatus = it.message ?: resources.getString(R.string.billing_restore_failed)
                                                            }
                                                        )
                                                        cloudBusy = false
                                                    }
                                                }
                                            ) {
                                                Text(stringResource(R.string.route_restore_action_restore))
                                            }
                                        }
                                        app.hushpod.billing.rememberManageSubscription(cloudEntitlement)?.let { manageSubscription ->
                                            TextButton(onClick = manageSubscription) {
                                                Text(stringResource(R.string.billing_manage_subscription))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (workerMode == WorkerMode.HUSHCAST_CLOUD && cloudEntitlement.hasPlan) {
                            row { pos ->
                                val usePhone by remember(context) { HushCastPrefs.phoneWhenOutOfHoursFlow(context) }
                                    .collectAsState(initial = HushCastPrefs.isPhoneWhenOutOfHours(context))
                                SettingsSwitchListItem(
                                    checked = usePhone,
                                    onCheckedChange = { app.hushpod.billing.OutOfHours.usePhone(context, it) },
                                    icon = { Icon(Icons.Rounded.Smartphone, contentDescription = null) },
                                    label = stringResource(R.string.hours_setting),
                                    description = stringResource(
                                        if (remember(modelsReady) { modelManager.areWordMuteModelsReady() }) R.string.hours_setting_desc
                                        else R.string.hours_setting_desc_files
                                    ),
                                    index = pos.index,
                                    count = pos.count
                                )
                            }
                        }

                        if (workerMode == WorkerMode.SELF_HOSTED) {
                            row { pos ->
                                SettingsGroupSurface(position = pos) {
                                    Column {
                                        OutlinedTextField(
                                            value = desktopUrl,
                                            onValueChange = { desktopUrl = it },
                                            label = { Text(stringResource(R.string.settings_text_where_worker_url)) },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusChanged { state ->
                                                    if (!state.isFocused) HushCastPrefs.setSelfHostedWorkerUrl(context, desktopUrl)
                                                }
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedTextField(
                                            value = desktopToken,
                                            onValueChange = { desktopToken = it },
                                            label = { Text(stringResource(R.string.settings_text_where_pairing_token)) },
                                            singleLine = true,
                                            visualTransformation = PasswordVisualTransformation(),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusChanged { state ->
                                                    if (!state.isFocused) HushCastPrefs.setSelfHostedWorkerToken(context, desktopToken)
                                                }
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                enabled = !desktopBusy,
                                                onClick = {
                                                    desktopBusy = true
                                                    desktopStatus = null
                                                    scanWorkerQr()
                                                }
                                            ) { Text(stringResource(R.string.settings_text_where_scan_qr)) }
                                            OutlinedButton(
                                                enabled = !desktopBusy,
                                                onClick = {
                                                    desktopBusy = true
                                                    desktopStatus = resources.getString(R.string.filter_connect_searching)
                                                    scope.launch {
                                                        val found = app.hushpod.automute.desktop.DesktopWorkerDiscovery.discoverFirst(context)
                                                        if (found != null) {
                                                            desktopUrl = found.url
                                                            HushCastPrefs.setDesktopWorkerUrl(context, found.url)
                                                            desktopStatus = resources.getString(R.string.filter_connect_found, found.serviceName)
                                                        } else {
                                                            desktopStatus = resources.getString(R.string.settings_text_where_no_worker)
                                                        }
                                                        desktopBusy = false
                                                    }
                                                }
                                            ) { Text(stringResource(R.string.settings_text_where_discover)) }
                                            Button(
                                                enabled = !desktopBusy && desktopUrl.isNotBlank(),
                                                onClick = {
                                                    desktopBusy = true
                                                    desktopStatus = resources.getString(R.string.filter_connect_checking)
                                                    scope.launch {
                                                        try {
                                                            desktopStatus = checkComputer(context, desktopUrl, desktopToken)
                                                        } catch (t: Throwable) {
                                                            desktopStatus = resources.getString(R.string.filter_connect_failed)
                                                        } finally {
                                                            desktopBusy = false
                                                        }
                                                    }
                                                }
                                            ) { Text(stringResource(R.string.settings_text_where_test)) }
                                        }
                                        desktopStatus?.let { status ->
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                status,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    settingsGroup(
                        header = newDownloadsHeader,
                        description = newDownloadsDescription,
                        key = "auto_download"
                    ) {
                        row { pos ->
                            SettingsGroupSurface(position = pos) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val autoOptions = listOf(
                                        DownloadAnalysisMethod.AUTO to stringResource(R.string.filter_new_auto),
                                        DownloadAnalysisMethod.ON_DEVICE to stringResource(R.string.filter_where_phone),
                                        DownloadAnalysisMethod.SKIP_ANALYSIS to stringResource(R.string.filter_new_skip)
                                    )
                                    app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                                        options = autoOptions,
                                        selected = autoOptions.firstOrNull { it.first == autoDownloadMethod } ?: autoOptions.first(),
                                        onSelect = { (method, _) ->
                                            autoDownloadMethod = method
                                            HushCastPrefs.setAutoDownloadMethod(context, method)
                                        }
                                    ) { (_, label) ->
                                        Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                    if (workerMode == WorkerMode.HUSHCAST_CLOUD && cloudEntitlement.hasPlan) {
                                        Text(
                                            text = app.hushpod.billing.newDownloadsText(
                                                method = autoDownloadMethod,
                                                plan = cloudEntitlement,
                                                phoneReady = remember(modelsReady) { modelManager.areWordMuteModelsReady() }
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val remoteProcessingActive = (workerMode == WorkerMode.SELF_HOSTED && desktopActive) ||
                        (workerMode == WorkerMode.HUSHCAST_CLOUD && cloudEntitlement.hasActiveCloudAccess)
                    val optionalFilesText = if (workerMode == WorkerMode.HUSHCAST_CLOUD) {
                        R.string.filter_files_optional_cloud
                    } else {
                        R.string.filter_files_optional_computer
                    }
                    val downloadingMb = (
                        downloadProgress?.bytesDownloaded
                            ?: backgroundModelWork.firstOrNull { it.state == androidx.work.WorkInfo.State.RUNNING }
                                ?.progress?.getLong(app.hushpod.automute.worker.ModelDownloadWorker.KEY_BYTES_DONE, 0L)
                        )?.let { (it / (1024 * 1024)).toInt() }
                    settingsGroup(header = filesHeader, key = "models") {
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Subtitles, contentDescription = null) },
                                label = stringResource(R.string.local_filter_files_words),
                                description = when {
                                    wordFilesReady -> stringResource(R.string.local_filter_files_ready)
                                    downloadingMb != null -> stringResource(R.string.filter_files_progress, downloadingMb)
                                    else -> stringResource(R.string.local_filter_files_words_missing, app.hushpod.local.LocalFilter.WORD_FILES_MB)
                                },
                                index = pos.index,
                                count = pos.count,
                                onClick = { showLocalModels = !showLocalModels }
                            )
                        }
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.SkipNext, contentDescription = null) },
                                label = stringResource(R.string.local_filter_files_ads),
                                description = when {
                                    adFilesReady -> stringResource(R.string.local_filter_files_ready)
                                    wordFilesReady && downloadingMb != null -> stringResource(R.string.filter_files_progress, downloadingMb)
                                    remoteProcessingActive -> stringResource(optionalFilesText)
                                    else -> stringResource(R.string.local_filter_files_ads_missing, AD_FILES_MB)
                                },
                                trailingContent = {
                                    Icon(
                                        imageVector = if (showLocalModels) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (showLocalModels) stringResource(R.string.settings_text_files_collapse) else stringResource(R.string.settings_text_files_expand)
                                    )
                                },
                                index = pos.index,
                                count = pos.count,
                                onClick = { showLocalModels = !showLocalModels }
                            )
                        }
                        if (showLocalModels) {
                            row { pos ->
                                SettingsGroupSurface(position = pos) {
                                    Column {
                                        val needsUpgrade = modelManager.needsParakeetUpgrade()
                                        Text(
                                            when {
                                                modelsReady && !needsUpgrade -> stringResource(R.string.filter_files_ready, downloadedMb)
                                                needsUpgrade -> stringResource(R.string.filter_files_faster)
                                                else -> stringResource(
                                                    R.string.filter_files_offer,
                                                    if (wordFilesReady) "$AD_FILES_MB MB"
                                                    else OobeDownloadGate.formatMb(ModelManager.PARAKEET_BUNDLE_ESTIMATED_BYTES)
                                                )
                                            },
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        downloadProgress?.let { p ->
                                            Spacer(Modifier.height(8.dp))
                                            Text(stringResource(R.string.filter_files_progress, (p.bytesDownloaded / (1024 * 1024)).toInt()), style = MaterialTheme.typography.labelSmall)
                                            val frac = if (p.totalBytes > 0) p.bytesDownloaded.toFloat() / p.totalBytes.toFloat() else 0f
                                            androidx.compose.material3.LinearWavyProgressIndicator(
                                                progress = { frac.coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        downloadError?.let { err ->
                                            Spacer(Modifier.height(6.dp))
                                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        }
                                        val hasOutdatedModels = needsUpgrade || (!modelsReady && modelManager.hasOutdatedOrIncompleteModels())
                                        if (hasOutdatedModels && downloadProgress == null) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                if (needsUpgrade) {
                                                    stringResource(R.string.filter_files_update_size)
                                                } else {
                                                    stringResource(R.string.filter_files_update_old)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                enabled = downloadProgress == null,
                                                onClick = {
                                                    downloadError = null
                                                    scope.launch {
                                                        try {
                                                            withContext(Dispatchers.IO) {
                                                                modelManager.ensureAllModels { prog -> downloadProgress = prog }
                                                            }
                                                            modelsReady = modelManager.areAllModelsReady()
                                                            wordFilesReady = modelManager.areWordMuteModelsReady()
                                                            adFilesReady = modelManager.areAdModelsReady()
                                                            // Audiobooks may have been waiting for them.
                                                            app.hushpod.local.LocalFilter.sync(context)
                                                            downloadedMb = (modelManager.totalDownloadedBytes() / (1024L * 1024L)).toInt()
                                                        } catch (t: Throwable) {
                                                            downloadError = resources.getString(R.string.filter_download_failed)
                                                        } finally {
                                                            downloadProgress = null
                                                        }
                                                    }
                                                }
                                            ) {
                                                Text(
                                                    when {
                                                        hasOutdatedModels -> stringResource(R.string.filter_files_update)
                                                        modelsReady -> stringResource(R.string.filter_files_check)
                                                        else -> stringResource(R.string.filter_download_wifi)
                                                    }
                                                )
                                            }
                                            if (downloadedMb > 0) {
                                                OutlinedButton(onClick = {
                                                    modelManager.deleteAllModels()
                                                    modelsReady = false
                                                    wordFilesReady = false
                                                    adFilesReady = false
                                                    downloadedMb = 0
                                                }) { Text(stringResource(R.string.filter_files_delete)) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    settingsGroup(
                        header = batteryHeader,
                        key = "battery"
                    ) {
                        row { pos ->
                            var waitForFiltering by remember { mutableStateOf(HushCastPrefs.isWaitForFilteringBeforePlay(context)) }
                            SettingsSwitchListItem(
                                checked = waitForFiltering,
                                onCheckedChange = { enabled ->
                                    waitForFiltering = enabled
                                    HushCastPrefs.setWaitForFilteringBeforePlay(context, enabled)
                                },
                                icon = { Icon(Icons.Rounded.Shield, contentDescription = null) },
                                label = stringResource(R.string.settings_text_battery_wait),
                                description = stringResource(R.string.filter_wait_desc),
                                index = pos.index,
                                count = pos.count
                            )
                        }
                        row { pos ->
                            SettingsSwitchListItem(
                                checked = chargingOnly,
                                onCheckedChange = { enabled ->
                                    HushCastPrefs.setAnalyzeOnlyWhileCharging(context, enabled)
                                },
                                icon = { Icon(Icons.Rounded.Power, contentDescription = null) },
                                label = stringResource(R.string.settings_text_battery_charging),
                                description = stringResource(R.string.local_filter_app_charging_hint),
                                index = pos.index,
                                count = pos.count
                            )
                        }
                    }
                    item(key = "battery_note") {
                        Text(
                            stringResource(
                                if (chargingOnly) R.string.local_filter_app_charging_all else R.string.local_filter_app_charging_one
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
                        )
                    }
                }
            }

            HushCastSettingsSection.ADVANCED -> {
                val deviceProfile = remember(context) { DeviceCapability.detect(context) }
                val currentPssMb = remember {
                    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                    val info = am?.getProcessMemoryInfo(intArrayOf(Process.myPid()))?.firstOrNull()
                    (info?.totalPss ?: 0) / 1024
                }
                var stopped by remember { mutableStateOf(false) }

                SettingsLazyColumn(padding) {
                    settingsGroup(header = "Developer", key = "developer", spaceAbove = 0.dp) {
                        row { pos ->
                            SettingsSwitchListItem(
                                checked = devMode,
                                onCheckedChange = { enabled ->
                                    scope.launch { settingsRepository.hushCast.setDevMode(enabled) }
                                },
                                icon = { Icon(Icons.Rounded.Code, contentDescription = null) },
                                label = "Developer mode",
                                description = "Show timeline export, diagnostic logs, and stage-specific cloud reprocessing",
                                index = pos.index,
                                count = pos.count
                            )
                        }
                    }

                    settingsGroup(key = "diagnostics") {
                        if (devMode) row { pos ->
                            SettingsGroupSurface(position = pos) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Memory, contentDescription = null)
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "Current App Memory (PSS): $currentPssMb MB • Target Ceiling: <= 1024 MB\n" +
                                            "Models Stored: $downloadedMb MB • Sequential Unload: Enabled",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                        row { pos ->
                            SettingsListItem(
                                icon = { Icon(Icons.Rounded.Cancel, contentDescription = null) },
                                label = stringResource(R.string.filter_stop),
                                description = stringResource(if (stopped) R.string.filter_stopped else R.string.filter_stop_desc),
                                index = pos.index,
                                count = pos.count,
                                onClick = {
                                    EpisodeAnalysisWorker.cancelAll(context)
                                    stopped = true
                                }
                            )
                        }
                        if (devMode) {
                            row { pos ->
                                SettingsListItem(
                                    icon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                    label = "Export logs",
                                    description = "Share diagnostic logs",
                                    index = pos.index,
                                    count = pos.count,
                                    onClick = {
                                        scope.launch {
                                            val logText = withContext(Dispatchers.IO) {
                                                val pkgInfo = runCatching {
                                                    context.packageManager.getPackageInfo(context.packageName, 0)
                                                }.getOrNull()
                                                val verName = pkgInfo?.versionName ?: "unknown"
                                                val verCode = if (pkgInfo != null) androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pkgInfo) else 0L
                                                val statuses = runCatching {
                                                    autoMuteDb.dao().observeAllStatuses().first()
                                                }.getOrElse { emptyList() }
                                                val header = buildString {
                                                    appendLine("HushPod Diagnostics")
                                                    appendLine("App: $verName ($verCode)")
                                                    appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE}, API ${android.os.Build.VERSION.SDK_INT})")
                                                    appendLine("Perf Cores: ${CpuTopology.performanceCoreCount()} • Thermal: ${CpuTopology.thermalStatusLabel(context)}")
                                                    appendLine("PSS: $currentPssMb MB • Models: $downloadedMb MB")
                                                    val engineLabel = if (modelManager.areParakeetModelsReady()) {
                                                        "Parakeet 110M TDT"
                                                    } else {
                                                        "Whisper (${HushCastPrefs.getWhisperModelTier(context).name})"
                                                    }
                                                    appendLine("ASR Engine: $engineLabel • Device: ${deviceProfile.deviceClass} (MPC=${deviceProfile.mediaPerformanceClass}, i8mm=${deviceProfile.hasI8mm}) • Charging Only: ${HushCastPrefs.isAnalyzeOnlyWhileCharging(context)}")
                                                    appendLine("--- Analysis Statuses (${statuses.size}) ---")
                                                    statuses.takeLast(10).forEach { st ->
                                                        appendLine("${st.episodeId.take(28)}: ${st.badge} ${st.progressPercent}% [${st.stageLabel}] rss=${st.peakRssMb}MB err=${st.errorMessage ?: "none"}")
                                                    }
                                                    appendLine("--- HushCastPerf & Crashes ---")
                                                }
                                                val perfLogs = runCatching {
                                                    val proc = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-s", "HushCastPerf:V", "HushCastDesktop:V", "AndroidRuntime:E"))
                                                    proc.inputStream.bufferedReader().use { it.readText() }
                                                }.getOrElse { "perf logcat failed: ${it.message}" }
                                                val tailLogs = runCatching {
                                                    val proc = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "250"))
                                                    proc.inputStream.bufferedReader().use { it.readText() }
                                                }.getOrElse { "tail logcat failed: ${it.message}" }
                                                (header + perfLogs + "\n--- Recent System Tail ---\n" + tailLogs).takeLast(90_000)
                                            }
                                            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(android.content.Intent.EXTRA_SUBJECT, "HushPod Diagnostic Logs")
                                                putExtra(android.content.Intent.EXTRA_TEXT, logText)
                                            }
                                            context.startActivity(android.content.Intent.createChooser(intent, "Export HushPod Logs"))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            HushCastSettingsSection.IMPACT -> {
                var confirmReset by remember { mutableStateOf(false) }
                val totalMs = reclaimedByCategory.sumOf { it.totalMs }
                val totalCount = reclaimedByCategory.sumOf { it.totalCount }

                var sharingCard by remember { mutableStateOf(false) }
                val categoriesHeader = stringResource(R.string.card_saved_by_category)
                val topHeader = stringResource(R.string.card_saved_top)
                val covers = rememberPodcastCovers(topPodcastsReclaimed.map { it.podcastOrigin })

                SettingsLazyColumn(padding) {
                    settingsGroup(key = "impact_hero", spaceAbove = 0.dp) {
                        row { pos ->
                            SettingsGroupSurface(
                                position = pos,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentPadding = PaddingValues(16.dp)
                            ) {
                                Column(Modifier.semantics(mergeDescendants = true) { }) {
                                    Text(
                                        text = stringResource(R.string.filter_section_saved),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (totalMs > 0L) formatReclaimedDuration(totalMs) else "0m",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = if (totalCount > 0) {
                                            pluralStringResource(R.plurals.filter_saved_parts, totalCount, totalCount)
                                        } else {
                                            stringResource(R.string.filter_saved_start)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    if (totalMs > 0L) {
                        item(key = "impact_share") {
                            ShareTimeSavedButton(
                                onClick = { sharingCard = true },
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }

                    settingsGroup(header = categoriesHeader, key = "impact_categories") {
                        listOf(
                            "sponsor_ad" to R.string.card_saved_ads,
                            "boilerplate" to R.string.card_saved_intros,
                            "house_promo" to R.string.card_saved_promos,
                            "membership_pitch" to R.string.card_saved_memberships
                        ).forEach { (cat, label) ->
                            val entry = reclaimedByCategory.firstOrNull { it.category == cat }
                            val catMs = entry?.totalMs ?: 0L
                            val catCount = entry?.totalCount ?: 0
                            row(key = cat) { pos ->
                                SettingsListItem(
                                    label = stringResource(label),
                                    description = if (catCount > 0) {
                                        pluralStringResource(R.plurals.card_saved_skipped, catCount, catCount)
                                    } else {
                                        stringResource(R.string.card_saved_none_yet)
                                    },
                                    trailingContent = {
                                        Text(
                                            text = if (catMs > 0L) formatReclaimedDuration(catMs) else "0m",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    index = pos.index,
                                    count = pos.count,
                                    onClick = {}
                                )
                            }
                        }
                    }

                    if (topPodcastsReclaimed.isNotEmpty()) {
                        settingsGroup(header = topHeader, key = "impact_shows") {
                            topPodcastsReclaimed.forEach { show ->
                                row(key = show.podcastOrigin) { pos ->
                                    SettingsListItem(
                                        label = show.podcastTitle.ifBlank { show.podcastOrigin },
                                        description = pluralStringResource(
                                            R.plurals.card_saved_skipped, show.totalCount, show.totalCount
                                        ),
                                        leadingContent = {
                                            TimeSavedCover(covers[show.podcastOrigin])
                                        },
                                        trailingContent = {
                                            Text(
                                                text = formatReclaimedDuration(show.totalMs),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        index = pos.index,
                                        count = pos.count,
                                        onClick = {}
                                    )
                                }
                            }
                        }
                    }

                    if (totalCount > 0) {
                        settingsGroup(key = "impact_actions") {
                            row { pos ->
                                SettingsListItem(
                                    icon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                    label = stringResource(R.string.filter_saved_reset),
                                    description = stringResource(R.string.filter_saved_reset_desc),
                                    index = pos.index,
                                    count = pos.count,
                                    onClick = { confirmReset = true }
                                )
                            }
                        }
                    }
                }

                if (sharingCard) {
                    TimeSavedShareSheet(dao = autoMuteDb.dao(), onDismiss = { sharingCard = false })
                }

                if (confirmReset) {
                    AlertDialog(
                        onDismissRequest = { confirmReset = false },
                        title = { Text(stringResource(R.string.filter_saved_reset_title)) },
                        text = { Text(stringResource(R.string.filter_saved_reset_body)) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    confirmReset = false
                                    scope.launch(Dispatchers.IO) {
                                        autoMuteDb.dao().clearReclaimedTime()
                                    }
                                }
                            ) {
                                Text(stringResource(R.string.filter_saved_reset_action))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmReset = false }) {
                                Text(stringResource(R.string.common_action_cancel))
                            }
                        }
                    )
                }
            }
        }
    }

    app.hushpod.billing.PaywallSheet(
        visible = showPaywallSheet,
        topUp = cloudEntitlement.isQuotaExhausted,
        onDismiss = { showPaywallSheet = false },
        onPlanActivated = {
            scope.launch { entitlementRepo.refreshEntitlement() }
        }
    )
}

private suspend fun checkComputer(context: Context, url: String, token: String): String {
    val health = app.hushpod.automute.desktop.DesktopWorkerClient.healthCheck(url, token)
    val authorized = runCatching {
        app.hushpod.automute.desktop.DesktopWorkerClient.listReadyEpisodes(url, token)
    }.isSuccess
    if (!authorized) return context.getString(R.string.filter_connect_wrong_access)
    val outdated = health.apiVersion < app.hushpod.automute.desktop.DesktopWorkerClient.MIN_WORKER_API_VERSION ||
        health.pipelineVersion < app.hushpod.automute.pipeline.AutoMuteAnalyzer.CURRENT_PIPELINE_VERSION
    return listOfNotNull(
        context.getString(R.string.filter_connect_ok, health.hostname),
        context.getString(R.string.filter_connect_no_files).takeIf { !health.modelsReady },
        context.getString(R.string.filter_connect_outdated).takeIf { outdated }
    ).joinToString(" ")
}

/** The list every HushPod section uses: grouped rows with M3E's small gap between them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsLazyColumn(
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .padding(padding)
            .fillMaxSize()
            .then(modifier),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        content = content
    )
}

private val MuteTimingPrecision.labelRes: Int
    get() = when (this) {
        MuteTimingPrecision.TIGHT -> R.string.settings_text_timing_tight
        MuteTimingPrecision.BALANCED -> R.string.settings_text_timing_balanced
        MuteTimingPrecision.WIDE -> R.string.settings_text_timing_wide
    }

/** A grouped radio row for a single choice. */
@Composable
private fun ChoiceRow(
    position: SettingsGroupPosition,
    title: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    description: String? = null
) {
    SettingsListItem(
        modifier = Modifier.semantics {
            this.selected = selected
            role = Role.RadioButton
        },
        leadingContent = {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
        },
        label = title,
        description = description,
        enabled = enabled,
        index = position.index,
        count = position.count,
        onClick = onSelect
    )
}

private fun parseWorkerPairingPayload(raw: String): Pair<String, String>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("hushcast://", ignoreCase = true)) {
        val uri = android.net.Uri.parse(trimmed)
        val url = uri.getQueryParameter("url")?.trim()?.trimEnd('/') ?: return null
        if (url.isBlank()) return null
        val token = uri.getQueryParameter("token")?.trim().orEmpty()
        return url to token
    }
    if (trimmed.startsWith("{")) {
        return runCatching {
            val obj = org.json.JSONObject(trimmed)
            val url = obj.optString("url").trim().trimEnd('/')
            if (url.isBlank()) null else url to obj.optString("token").trim()
        }.getOrNull()
    }
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return trimmed.trimEnd('/') to ""
    }
    return null
}

private fun formatReclaimedDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    if (totalSec < 60L) return "${totalSec}s"
    val totalMin = totalSec / 60L
    if (totalMin < 60L) return "${totalMin}m"
    val hours = totalMin / 60L
    val mins = totalMin % 60L
    return if (mins == 0L) "${hours}h" else "${hours}h ${mins}m"
}
