package app.hushpod.ui.dialog.bottomsheet.media

import androidx.compose.ui.res.pluralStringResource
import app.hushpod.R
import app.hushpod.ui.theme.expressiveMenuShape
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.automute.dsp.AdAutoSkipScope
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.storage.AdSegmentEntity
import app.hushpod.automute.storage.effectiveRules
import app.hushpod.automute.storage.loadResolvedMuteWindowsByEpisode
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.automute.storage.MuteSegmentEntity
import app.hushpod.automute.storage.WordIndexBlob
import app.hushpod.SettingsRepository
import app.hushpod.api.chapters.ResolvedChapter
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.media.EpisodeReadinessBadge
import app.hushpod.ui.hushcast.SoundRow
import app.hushpod.ui.hushcast.SoundUse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)
@Composable
fun PlayerHushCastSheet(
    episodeId: String,
    episodeTitle: String,
    origin: String,
    isDownloaded: Boolean,
    analysisStatus: EpisodeAnalysisStatusEntity?,
    muteSegments: List<MuteSegmentEntity>,
    adSegments: List<AdSegmentEntity>,
    chapters: List<ResolvedChapter>,
    transcriptBlob: WordIndexBlob?,
    settingsRepository: SettingsRepository,
    devMode: Boolean,
    onProcessNow: () -> Unit,
    onReprocessNow: () -> Unit = onProcessNow,
    onProcessStage: (String) -> Unit = {},
    onCancelProcessing: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val autoMuteDb = remember(context) { AutoMuteDatabase.getInstance(context) }

    val badge = remember(analysisStatus?.badge) {
        runCatching { analysisStatus?.badge?.let { ReadinessBadge.valueOf(it) } }.getOrNull()
            ?: ReadinessBadge.NOT_PROCESSED
    }

    val globalWordMuting by settingsRepository.hushCast.wordMutingEnabled.collectAsStateWithLifecycle(initialValue = true)
    val podcastWordMuting by remember(origin) {
        settingsRepository.hushCast.podcastWordMuting(origin)
    }.collectAsStateWithLifecycle(initialValue = null)
    val wordMutingActive = podcastWordMuting ?: globalWordMuting
    // 1.0.45: a podcast can have its own profanity level (engine preferences, read by the matcher).
    val globalFilters by remember(context) { app.hushpod.automute.engine.HushCastPrefs.filterSettingsFlow(context) }
        .collectAsStateWithLifecycle(initialValue = app.hushpod.automute.engine.HushCastPrefs.getFilterSettings(context))
    val podcastLevel by remember(context, origin) {
        app.hushpod.automute.engine.HushCastPrefs.podcastProfanityLevelFlow(context, origin)
    }.collectAsStateWithLifecycle(initialValue = app.hushpod.automute.engine.HushCastPrefs.getPodcastProfanityLevel(context, origin))

    val globalAdPolicy by settingsRepository.hushCast.adPolicyMode.collectAsStateWithLifecycle(initialValue = AdPolicyMode.AUTO_SKIP)
    val podcastAdPolicyEntity by remember(origin) {
        autoMuteDb.dao().observePodcastAdPolicy(origin)
    }.collectAsStateWithLifecycle(initialValue = null)
    val adPolicy = remember(podcastAdPolicyEntity?.policyMode, globalAdPolicy) {
        podcastAdPolicyEntity?.policyMode?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() }
            ?: globalAdPolicy
    }
    val sponsorSkippingActive = adPolicy == AdPolicyMode.AUTO_SKIP

    val autoSkipScope by settingsRepository.hushCast.adAutoSkipScope.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.autoSkipScope
    )
    val autoSkipClasses by settingsRepository.hushCast.adAutoSkipClasses.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.autoSkipClasses
    )
    val muteActionMode by settingsRepository.hushCast.muteActionMode.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.defaultActionMode
    )
    val wordSound by settingsRepository.hushCast.wordSound.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.wordSound
    )
    val skipSoundEnabled by settingsRepository.hushCast.sponsorSkipSoundEnabled.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.sponsorSkipSoundEnabled
    )

    var showMoreOptions by remember { mutableStateOf(false) }

    val hasWordMutingOverride = podcastWordMuting != null || podcastLevel != null
    val hasAdPolicyOverride = podcastAdPolicyEntity != null
    val hushLabels = app.hushpod.ui.hushcast.HushCastLabels

    // M3: close with the sheet's slide-down, then run the action.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun hideThen(after: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion { after() }
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        SheetOverscroll {
        PlayerSheetBlur()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HushPod",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                EpisodeReadinessBadge(
                    badge = badge,
                    progressPercent = analysisStatus?.progressPercent ?: 0
                )
            }

            Spacer(Modifier.height(12.dp))

            when (badge) {
                ReadinessBadge.ANALYZING -> {
                    val pct = (analysisStatus?.progressPercent ?: 0).coerceIn(0, 100)
                    Text(
                        text = analysisStatus?.stageLabel?.takeIf { it.isNotBlank() }
                            ?.let { app.hushpod.ui.hushcast.filterStepText(context, it) }
                            ?: stringResource(R.string.filter_working, pct),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.LinearWavyProgressIndicator(
                        progress = { pct / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onCancelProcessing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.filter_stop))
                    }
                }
                ReadinessBadge.NOT_PROCESSED -> {
                    val modelManager = remember(context) { app.hushpod.automute.engine.ModelManager(context) }
                    var needsPipelineUpdate by remember(context) {
                        mutableStateOf(
                            !app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context) &&
                                modelManager.hasOutdatedOrIncompleteModels()
                        )
                    }
                    var upgradeProgress by remember { mutableStateOf<app.hushpod.automute.engine.ModelDownloadProgress?>(null) }
                    var upgradeError by remember { mutableStateOf<String?>(null) }

                    if (needsPipelineUpdate) {
                        androidx.compose.material3.Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = stringResource(R.string.filter_update_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.filter_update_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                upgradeProgress?.let { p ->
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = stringResource(R.string.filter_updating),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    val frac = if (p.totalBytes > 0L) p.bytesDownloaded.toFloat() / p.totalBytes.toFloat() else 0f
                                    androidx.compose.material3.LinearWavyProgressIndicator(
                                        progress = { frac.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                    )
                                }
                                upgradeError?.let { err ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    enabled = upgradeProgress == null,
                                    onClick = {
                                        upgradeError = null
                                        scope.launch {
                                            try {
                                                withContext(Dispatchers.IO) {
                                                    modelManager.ensureAllModels { prog -> upgradeProgress = prog }
                                                }
                                                needsPipelineUpdate = !modelManager.areWordMuteModelsReady()
                                            } catch (t: Throwable) {
                                                upgradeError = resources.getString(R.string.filter_download_failed)
                                            } finally {
                                                upgradeProgress = null
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(if (upgradeProgress != null) R.string.filter_updating else R.string.filter_update_action))
                                }
                            }
                        }
                    } else {
                        Button(
                            onClick = { hideThen(onProcessNow) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(if (isDownloaded) R.string.filter_episode else R.string.filter_download_episode))
                        }
                    }
                }
                ReadinessBadge.READY, ReadinessBadge.WORD_MUTE_READY -> {
                    // R4: processed episodes can be re-processed from here again.
                    val outdated = (analysisStatus?.pipelineVersion ?: 0) <
                        app.hushpod.automute.pipeline.AutoMuteAnalyzer.CURRENT_PIPELINE_VERSION
                    if (outdated) {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { hideThen(onProcessNow) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.filter_again))
                        }
                        Text(
                            text = stringResource(R.string.filter_better_available),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    } else {
                        androidx.compose.material3.TextButton(onClick = { hideThen(onReprocessNow) }) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.filter_again))
                        }
                    }

                    val workerActive = app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context)
                    val workerMode = app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context)
                    if (app.hushpod.background.work.CloudForcePolicy.shouldShowStageReprocessOptions(
                            workerMode = workerMode,
                            isWorkerActive = workerActive
                        )
                    ) {
                        var showAdvancedReprocess by remember { mutableStateOf(false) }
                        TextButton(
                            onClick = { showAdvancedReprocess = !showAdvancedReprocess },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.filter_section_advanced))
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = if (showAdvancedReprocess) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null
                            )
                        }
                        AnimatedVisibility(
                            visible = showAdvancedReprocess,
                            enter = app.hushpod.ui.theme.AppMotion.expandVerticallyIn(),
                            exit = app.hushpod.ui.theme.AppMotion.shrinkVerticallyOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.filter_part_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                listOf(
                                    "SUMMARY_CHAPTERS" to R.string.filter_part_summary,
                                    "ADS_AND_SUMMARY" to R.string.filter_part_ads,
                                    "ALIGN_WORDS" to R.string.filter_part_words
                                ).forEach { (stage, label) ->
                                    OutlinedButton(
                                        onClick = { hideThen { onProcessStage(stage) } },
                                        enabled = workerActive,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(stringResource(label))
                                    }
                                }
                                if (!workerActive) {
                                    Text(
                                        text = stringResource(R.string.filter_part_needs_computer),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            val episodeOverrideState by HushCastEngineBridge.episodeAudioOverrideFlow.collectAsStateWithLifecycle()
            val resolvedPolicy by HushCastEngineBridge.resolvedAudioPolicyFlow.collectAsStateWithLifecycle()
            val episodeOverride = episodeOverrideState?.takeIf { it.episodeId == episodeId }
            val activeLevels = app.hushpod.ui.route.settings.pane.FilterLabels
            val activeStation = app.hushpod.ui.scanner.LocalActiveScannerStation.current
            var editingActiveStation by remember { mutableStateOf(false) }

            if (activeStation != null) {
                val stPal = app.hushpod.scanner.ScannerPalette.deriveForTheme(activeStation.station.accentColor)
                androidx.compose.material3.Surface(
                    color = stPal.container,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.player_text_sheet_for_station, activeStation.station.name),
                                style = MaterialTheme.typography.labelLarge,
                                color = stPal.accent
                            )
                            Text(
                                text = stringResource(R.string.filter_station_on),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { editingActiveStation = true }) {
                            Text(stringResource(R.string.lineup_action_edit_station))
                        }
                    }
                }
            }

            var sharingActiveStation by remember { mutableStateOf(false) }
            if (editingActiveStation && activeStation != null) {
                val db = app.hushpod.ui.helper.LocalDatabase.current
                val allStations by remember(db) { db.stations().observeActiveStations() }.collectAsStateWithLifecycle(initialValue = emptyList())
                app.hushpod.ui.scanner.StationEditorSheet(
                    details = activeStation,
                    allStations = allStations,
                    db = db,
                    settingsRepository = settingsRepository,
                    onSaved = { editingActiveStation = false },
                    onDeleted = { editingActiveStation = false },
                    onShare = {
                        editingActiveStation = false
                        sharingActiveStation = true
                    },
                    onDismiss = { editingActiveStation = false }
                )
            }
            if (sharingActiveStation && activeStation != null) {
                val db = app.hushpod.ui.helper.LocalDatabase.current
                app.hushpod.ui.scanner.StationShareSheet(
                    details = activeStation,
                    db = db,
                    onDismiss = { sharingActiveStation = false }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.player_text_sheet_this_episode),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (episodeOverride?.hasAnyOverride == true) {
                    TextButton(
                        onClick = {
                            HushCastEngineBridge.clearEpisodeAudioOverrideIfMatches(episodeId)
                        }
                    ) {
                        Text(stringResource(R.string.lineup_action_clear))
                    }
                }
            }
            Text(
                text = stringResource(R.string.filter_episode_only),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))

            run {
                var epMenuOpen by remember { mutableStateOf(false) }
                val epFilterLabel = when {
                    episodeOverride?.wordMutingEnabled == false -> stringResource(R.string.player_text_sheet_off_episode)
                    episodeOverride?.filterLevel != null -> activeLevels.level(episodeOverride.filterLevel)
                    else -> stringResource(R.string.filter_same_default)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.player_text_sheet_muting_episode),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { epMenuOpen = true }) {
                            Text(epFilterLabel, maxLines = 1)
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                        androidx.compose.material3.DropdownMenu(
                            shape = expressiveMenuShape,
                            expanded = epMenuOpen,
                            onDismissRequest = { epMenuOpen = false }
                        ) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(stringResource(R.string.filter_same_default)) },
                                onClick = {
                                    epMenuOpen = false
                                    HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                                        it.copy(
                                            wordMutingEnabled = null,
                                            filterLevel = null,
                                            filterExplicit = null,
                                            filterReligious = null
                                        )
                                    }
                                },
                                leadingIcon = {
                                    if (episodeOverride?.wordMutingEnabled == null && episodeOverride?.filterLevel == null) {
                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                    }
                                }
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(stringResource(R.string.player_text_sheet_off_for_episode)) },
                                onClick = {
                                    epMenuOpen = false
                                    HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                                        it.copy(
                                            wordMutingEnabled = false,
                                            filterLevel = app.hushpod.automute.matcher.ProfanityLevel.OFF,
                                            filterExplicit = false,
                                            filterReligious = false
                                        )
                                    }
                                },
                                leadingIcon = {
                                    if (episodeOverride?.wordMutingEnabled == false) {
                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                    }
                                }
                            )
                            HorizontalDivider()
                            activeLevels.levels.forEach { lvl ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(activeLevels.level(lvl)) },
                                    onClick = {
                                        epMenuOpen = false
                                        val isStrict = lvl == app.hushpod.automute.matcher.ProfanityLevel.STRICT
                                        HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                                            it.copy(
                                                wordMutingEnabled = true,
                                                filterLevel = lvl,
                                                filterExplicit = isStrict,
                                                filterReligious = isStrict
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        if (episodeOverride?.wordMutingEnabled != false && episodeOverride?.filterLevel == lvl) {
                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                var epAdMenuOpen by remember { mutableStateOf(false) }
                val epAdLabel = when (episodeOverride?.adPolicy) {
                    AdPolicyMode.AUTO_SKIP -> stringResource(R.string.player_text_sheet_auto_skip)
                    AdPolicyMode.MARK_ONLY -> stringResource(R.string.player_text_sheet_mark_only)
                    AdPolicyMode.OFF -> stringResource(R.string.station_editor_off)
                    null -> stringResource(R.string.filter_same_default)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.player_text_sheet_skipping_episode),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { epAdMenuOpen = true }) {
                            Text(epAdLabel, maxLines = 1)
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                        androidx.compose.material3.DropdownMenu(
                            shape = expressiveMenuShape,
                            expanded = epAdMenuOpen,
                            onDismissRequest = { epAdMenuOpen = false }
                        ) {
                            listOf(
                                null to stringResource(R.string.filter_same_default),
                                AdPolicyMode.AUTO_SKIP to stringResource(R.string.player_text_sheet_auto_skip),
                                AdPolicyMode.MARK_ONLY to stringResource(R.string.player_text_sheet_mark_only),
                                AdPolicyMode.OFF to stringResource(R.string.station_editor_off)
                            ).forEach { (mode, label) ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        epAdMenuOpen = false
                                        HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                                            it.copy(adPolicy = mode)
                                        }
                                    },
                                    leadingIcon = {
                                        if (episodeOverride?.adPolicy == mode) {
                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                var epSpeedMenuOpen by remember { mutableStateOf(false) }
                val epSpeedLabel = episodeOverride?.speed?.let { "${it}×" } ?: stringResource(R.string.filter_same_default)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.player_text_sheet_speed_episode),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { epSpeedMenuOpen = true }) {
                            Text(epSpeedLabel, maxLines = 1)
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                        androidx.compose.material3.DropdownMenu(
                            shape = expressiveMenuShape,
                            expanded = epSpeedMenuOpen,
                            onDismissRequest = { epSpeedMenuOpen = false }
                        ) {
                            listOf<Pair<Float?, String>>(
                                null to stringResource(R.string.filter_same_default),
                                1.0f to "1.0×",
                                1.25f to "1.25×",
                                1.5f to "1.5×",
                                1.75f to "1.75×",
                                2.0f to "2.0×"
                            ).forEach { (spd, label) ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        epSpeedMenuOpen = false
                                        HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
                                            it.copy(speed = spd)
                                        }
                                    },
                                    leadingIcon = {
                                        if (episodeOverride?.speed == spd) {
                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            // I10: these two switches save an override for this podcast only; say so, and offer a
            // way back to the global setting.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.player_text_sheet_for_podcast),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (hasWordMutingOverride || hasAdPolicyOverride) {
                    TextButton(
                        onClick = {
                            val hadLevelOverride = podcastLevel != null
                            scope.launch(Dispatchers.IO) {
                                settingsRepository.hushCast.setPodcastWordMuting(origin, null)
                                app.hushpod.automute.engine.HushCastPrefs.setPodcastProfanityLevel(context, origin, null)
                                autoMuteDb.dao().deletePodcastAdPolicy(origin)
                                if (hadLevelOverride) {
                                    app.hushpod.automute.worker.RuleReevaluationWorker.enqueue(context, defaultActionMode = muteActionMode)
                                }
                            }
                        }
                    ) {
                        Text(stringResource(R.string.player_text_reset_default))
                    }
                }
            }

            // Word muting for this podcast: default, off, or its own profanity level (1.0.45).
            run {
                val levels = app.hushpod.ui.route.settings.pane.FilterLabels
                val offHere = podcastWordMuting == false
                val currentLabel = when {
                    offHere -> stringResource(R.string.station_editor_off)
                    podcastLevel != null -> levels.level(podcastLevel!!)
                    else -> stringResource(R.string.player_text_sheet_default_value, levels.level(globalFilters.profanity).lowercase())
                }
                var menuOpen by remember { mutableStateOf(false) }

                fun choose(wordMuting: Boolean?, level: app.hushpod.automute.matcher.ProfanityLevel?) {
                    menuOpen = false
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
                    scope.launch(Dispatchers.IO) {
                        settingsRepository.hushCast.setPodcastWordMuting(origin, wordMuting)
                        app.hushpod.automute.engine.HushCastPrefs.setPodcastProfanityLevel(context, origin, level)
                        app.hushpod.automute.worker.RuleReevaluationWorker.enqueue(context, defaultActionMode = muteActionMode)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.player_text_sheet_muting), style = MaterialTheme.typography.titleMedium)
                        val activeMuteCount by androidx.compose.runtime.produceState(
                            initialValue = muteSegments.count { it.enabled },
                            key1 = episodeId,
                            key2 = resolvedPolicy,
                            key3 = muteSegments
                        ) {
                            value = if (resolvedPolicy?.wordMutingEnabled == false) {
                                0
                            } else {
                                kotlinx.coroutines.withContext(Dispatchers.IO) {
                                    autoMuteDb.dao().loadResolvedMuteWindowsByEpisode(
                                        episodeId = episodeId,
                                        defaultActionMode = muteActionMode,
                                        activeFilterSettings = resolvedPolicy?.filterSettings ?: globalFilters
                                    ).size
                                }
                            }
                        }
                        Text(
                            text = pluralStringResource(R.plurals.player_text_sheet_words_muted, activeMuteCount, activeMuteCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val mutingButtonLabel = stringResource(R.string.player_text_sheet_muting_podcast_desc, currentLabel)
                    androidx.compose.foundation.layout.Box {
                        androidx.compose.material3.OutlinedButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.semantics {
                                contentDescription = mutingButtonLabel
                            }
                        ) {
                            Text(currentLabel, maxLines = 1)
                            Icon(
                                androidx.compose.material.icons.Icons.Rounded.ArrowDropDown,
                                contentDescription = null
                            )
                        }
                        androidx.compose.material3.DropdownMenu(
                            shape = expressiveMenuShape,
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false }
                        ) {
                            @Composable
                            fun item(label: String, selected: Boolean, onClick: () -> Unit) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = onClick,
                                    leadingIcon = {
                                        if (selected) Icon(androidx.compose.material.icons.Icons.Rounded.Check, contentDescription = stringResource(R.string.station_editor_selected))
                                    }
                                )
                            }
                            item(
                                stringResource(R.string.player_text_sheet_default_value, levels.level(globalFilters.profanity).lowercase()),
                                selected = !offHere && podcastLevel == null
                            ) { choose(null, null) }
                            item(stringResource(R.string.player_text_sheet_off_for_podcast), selected = offHere) { choose(false, null) }
                            androidx.compose.material3.HorizontalDivider()
                            levels.levels.forEach { level ->
                                item(levels.level(level), selected = !offHere && podcastLevel == level) { choose(true, level) }
                            }
                        }
                    }
                }
            }

            // Sponsor skipping switch naming sponsor count
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = sponsorSkippingActive,
                        role = Role.Switch,
                        onValueChange = { enabled ->
                            haptic.performHapticFeedback(
                                if (enabled) androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn
                                else androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff
                            )
                            val nextPolicy = if (enabled) AdPolicyMode.AUTO_SKIP else AdPolicyMode.MARK_ONLY
                            scope.launch(Dispatchers.IO) {
                                autoMuteDb.dao().upsertPodcastAdPolicy(
                                    app.hushpod.automute.storage.PodcastAdPolicyEntity(
                                        podcastOrigin = origin,
                                        policyMode = nextPolicy.name
                                    )
                                )
                                if (HushCastEngineBridge.currentEpisodeId == episodeId) {
                                    HushCastEngineBridge.adSkipObserver.policyMode = nextPolicy
                                }
                            }
                        }
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.filter_section_sponsors), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = stringResource(
                            R.string.lineup_meta_join,
                            when {
                                hasAdPolicyOverride -> stringResource(R.string.player_text_sheet_set_for_podcast)
                                globalAdPolicy == AdPolicyMode.AUTO_SKIP -> stringResource(R.string.player_text_sheet_default_on)
                                else -> stringResource(R.string.player_text_sheet_default_off)
                            },
                            pluralStringResource(R.plurals.player_text_sheet_ads_found, adSegments.size, adSegments.size)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = sponsorSkippingActive, onCheckedChange = null)
            }

            Spacer(Modifier.height(12.dp))

            // I10: this choice is the auto-skip confidence (all podcasts), not a scope.  Say so.
            Text(
                text = stringResource(R.string.player_text_sheet_auto_skip),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = when (autoSkipScope) {
                    AdAutoSkipScope.HIGH_CONFIDENCE_ONLY -> stringResource(R.string.player_text_sheet_skip_sure_desc)
                    AdAutoSkipScope.ALL_DETECTED -> stringResource(R.string.player_text_sheet_skip_all_desc)
                    AdAutoSkipScope.MODERATE_AND_HIGH -> stringResource(R.string.player_text_sheet_skip_balanced_desc)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            val scopeChoices = listOf(
                AdAutoSkipScope.HIGH_CONFIDENCE_ONLY to stringResource(R.string.player_text_sheet_skip_sure),
                AdAutoSkipScope.ALL_DETECTED to stringResource(R.string.player_text_sheet_skip_all)
            )
            app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                options = scopeChoices,
                selected = scopeChoices.firstOrNull { it.first == autoSkipScope } ?: scopeChoices.first(),
                onSelect = { (choice, _) ->
                    scope.launch {
                        settingsRepository.hushCast.setAdAutoSkipScope(choice)
                        HushCastEngineBridge.autoSkipScope = choice
                    }
                }
            ) { (_, label) ->
                Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }

            Spacer(Modifier.height(8.dp))

            TextButton(
                onClick = { showMoreOptions = !showMoreOptions },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (showMoreOptions) stringResource(R.string.player_text_sheet_fewer_options) else stringResource(R.string.lineup_action_more_options))
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (showMoreOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null
                )
            }

            AnimatedVisibility(
                visible = showMoreOptions,
                enter = app.hushpod.ui.theme.AppMotion.expandVerticallyIn(),
                exit = app.hushpod.ui.theme.AppMotion.shrinkVerticallyOut()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.player_text_sheet_mute_style),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                        options = hushLabels.userModes,
                        selected = hushLabels.userModes.firstOrNull { hushLabels.sameUserChoice(it, muteActionMode) }
                            ?: hushLabels.userModes.first(),
                        onSelect = { mode ->
                            val target = hushLabels.resolveUserChoice(mode, wordSound)
                            HushCastEngineBridge.defaultActionMode = target
                            scope.launch(Dispatchers.IO) {
                                settingsRepository.hushCast.setMuteActionMode(target)
                            }
                        }
                    ) { mode ->
                        Text(
                            hushLabels.modeLabel(mode),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }

                    if (hushLabels.isSound(muteActionMode)) {
                        Spacer(Modifier.height(12.dp))
                        SoundRow(SoundUse.WORDS)
                    }

                    if (skipSoundEnabled) {
                        Spacer(Modifier.height(8.dp))
                        SoundRow(SoundUse.ADS)
                    }

                    val podcastAutoSkipClasses by remember(origin) {
                        settingsRepository.hushCast.podcastAutoSkipClasses(origin)
                    }.collectAsStateWithLifecycle(initialValue = null)
                    val effectiveSkipClasses = podcastAutoSkipClasses ?: autoSkipClasses
                    val hasSkipClassesOverride = podcastAutoSkipClasses != null

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hasSkipClassesOverride) stringResource(R.string.player_text_sheet_skip_categories_podcast) else stringResource(R.string.player_text_sheet_skip_categories),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (hasSkipClassesOverride) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        settingsRepository.hushCast.setPodcastAutoSkipClasses(origin, null)
                                        HushCastEngineBridge.autoSkipClasses = autoSkipClasses
                                    }
                                }
                            ) {
                                Text(stringResource(R.string.player_text_sheet_use_default))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "sponsor_ad" to stringResource(R.string.card_saved_ads),
                            "house_promo" to stringResource(R.string.card_saved_promos),
                            "membership_pitch" to stringResource(R.string.card_saved_memberships),
                            "boilerplate" to stringResource(R.string.card_saved_intros)
                        ).forEach { (cls, label) ->
                            val selected = cls in effectiveSkipClasses
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val updated = if (selected) effectiveSkipClasses - cls else effectiveSkipClasses + cls
                                    HushCastEngineBridge.autoSkipClasses = updated
                                    scope.launch {
                                        settingsRepository.hushCast.setPodcastAutoSkipClasses(origin, updated)
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (devMode) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val uri = withContext(Dispatchers.IO) {
                                        val root = JSONObject().apply {
                                            put("episodeId", episodeId)
                                            put("title", episodeTitle)
                                            put("mutes", JSONArray().apply {
                                                muteSegments.forEach { m ->
                                                    put(JSONObject().apply {
                                                        put("startMs", m.startMs)
                                                        put("endMs", m.endMs)
                                                        put("word", m.word)
                                                        put("enabled", m.enabled)
                                                    })
                                                }
                                            })
                                            put("ads", JSONArray().apply {
                                                adSegments.forEach { a ->
                                                    put(JSONObject().apply {
                                                        put("startMs", a.startMs)
                                                        put("endMs", a.endMs)
                                                        put("confidence", a.confidence)
                                                        put("adClass", a.adClass)
                                                    })
                                                }
                                            })
                                            put("chapters", JSONArray().apply {
                                                chapters.forEach { ch ->
                                                    put(JSONObject().apply {
                                                        put("startMs", ch.startMs)
                                                        put("publishedStartMs", ch.publishedStartMs)
                                                        put("title", ch.title)
                                                        put("source", ch.source)
                                                    })
                                                }
                                            })
                                        }
                                        val exportDir = File(context.cacheDir, "export").apply { mkdirs() }
                                        val outFile = File(exportDir, "hushcast_timeline_${episodeId.hashCode()}.json")
                                        outFile.writeText(root.toString())
                                        FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            outFile
                                        )
                                    }
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Export timeline data"))
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Export timeline data (developer)")
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
        }
    }
}
