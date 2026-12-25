package app.hushpod.ui.dialog.bottomsheet.media

import app.hushpod.ui.theme.expressiveMenuShape
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.AutoAwesome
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.automute.dsp.AdAutoSkipScope
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.MuteActionMode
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
    val bleepStyle by settingsRepository.hushCast.bleepStyle.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.bleepStyle
    )
    val muteCustomUri by settingsRepository.hushCast.muteCustomSoundUri.collectAsStateWithLifecycle(initialValue = null)
    val customSounds by settingsRepository.hushCast.customSounds.collectAsStateWithLifecycle(initialValue = emptyList())
    val skipSoundEnabled by settingsRepository.hushCast.sponsorSkipSoundEnabled.collectAsStateWithLifecycle(
        initialValue = HushCastEngineBridge.sponsorSkipSoundEnabled
    )
    val skipSound by settingsRepository.hushCast.skipSound.collectAsStateWithLifecycle(initialValue = HushCastEngineBridge.skipSound)
    val skipCustomUri by settingsRepository.hushCast.sponsorSkipSoundUri.collectAsStateWithLifecycle(initialValue = null)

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
                        text = analysisStatus?.stageLabel?.ifBlank { "Processing… $pct%" } ?: "Processing… $pct%",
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
                        Text("Cancel processing")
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
                                    text = "AI pipeline update required",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Your saved on-device AI models are outdated. Updating will download the new models and automatically remove the old files.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                upgradeProgress?.let { p ->
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Updating ${p.modelName}…",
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
                                                upgradeError = t.message ?: "Model update failed"
                                            } finally {
                                                upgradeProgress = null
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (upgradeProgress != null) "Updating models…" else "Update models now")
                                }
                            }
                        }
                    } else {
                        Button(
                            onClick = { hideThen(onProcessNow) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (isDownloaded) "Process episode" else "Download & process")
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
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Update processing")
                        }
                        Text(
                            text = "Improved timing and transcripts are available for this episode.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    } else {
                        androidx.compose.material3.TextButton(onClick = { hideThen(onReprocessNow) }) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Re-process episode")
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
                            Text("Advanced")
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
                                    text = "Re-run specific pipeline stages on the worker without re-transcribing.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                listOf(
                                    "SUMMARY_CHAPTERS" to "Re-run Summary & Chapters",
                                    "ADS_AND_SUMMARY" to "Re-run Ads & Summary",
                                    "ALIGN_WORDS" to "Re-align Words"
                                ).forEach { (stage, label) ->
                                    OutlinedButton(
                                        onClick = { hideThen { onProcessStage(stage) } },
                                        enabled = workerActive,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(label)
                                    }
                                }
                                if (!workerActive) {
                                    Text(
                                        text = "Requires your own computer to be set up as the worker in Settings.",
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
                                text = "For ${activeStation.station.name}",
                                style = MaterialTheme.typography.labelLarge,
                                color = stPal.accent
                            )
                            Text(
                                text = "Station audio profile active · Use “Just this episode” for a temporary override.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { editingActiveStation = true }) {
                            Text("Edit station")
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
                    text = "Just this episode",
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
                        Text("Clear")
                    }
                }
            }
            Text(
                text = "Temporary override for this episode only — resets automatically when the episode changes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))

            run {
                var epMenuOpen by remember { mutableStateOf(false) }
                val epFilterLabel = when {
                    episodeOverride?.wordMutingEnabled == false -> "Off (this episode)"
                    episodeOverride?.filterLevel != null -> activeLevels.level(episodeOverride.filterLevel)
                    else -> "Use station / podcast default"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Word muting (this episode)",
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
                                text = { Text("Use station / podcast default") },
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
                                text = { Text("Off for this episode") },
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
                    AdPolicyMode.AUTO_SKIP -> "Auto-skip"
                    AdPolicyMode.MARK_ONLY -> "Mark only"
                    AdPolicyMode.OFF -> "Off"
                    null -> "Use default"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Sponsor skipping (this episode)",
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
                                null to "Use station / podcast default",
                                AdPolicyMode.AUTO_SKIP to "Auto-skip",
                                AdPolicyMode.MARK_ONLY to "Mark only",
                                AdPolicyMode.OFF to "Off"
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
                val epSpeedLabel = episodeOverride?.speed?.let { "${it}×" } ?: "Use default"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Playback speed (this episode)",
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
                                null to "Use station / podcast default",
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
                    text = "For this podcast",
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
                        Text("Reset to default")
                    }
                }
            }

            // Word muting for this podcast: default, off, or its own profanity level (1.0.45).
            run {
                val levels = app.hushpod.ui.route.settings.pane.FilterLabels
                val offHere = podcastWordMuting == false
                val currentLabel = when {
                    offHere -> "Off"
                    podcastLevel != null -> levels.level(podcastLevel!!)
                    else -> "Default (${levels.level(globalFilters.profanity).lowercase()})"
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
                        Text("Word muting", style = MaterialTheme.typography.titleMedium)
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
                            text = "$activeMuteCount muted in this episode",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.foundation.layout.Box {
                        androidx.compose.material3.OutlinedButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.semantics {
                                contentDescription = "Word muting for this podcast: $currentLabel"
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
                                        if (selected) Icon(androidx.compose.material.icons.Icons.Rounded.Check, contentDescription = "Selected")
                                    }
                                )
                            }
                            item(
                                "Default (${levels.level(globalFilters.profanity).lowercase()})",
                                selected = !offHere && podcastLevel == null
                            ) { choose(null, null) }
                            item("Off for this podcast", selected = offHere) { choose(false, null) }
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
                    Text("Sponsor skipping", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = (if (hasAdPolicyOverride) "Set for this podcast" else "Default (${if (globalAdPolicy == AdPolicyMode.AUTO_SKIP) "on" else "off"})") +
                            " · ${adSegments.size} ${if (adSegments.size == 1) "ad" else "ads"} detected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = sponsorSkippingActive, onCheckedChange = null)
            }

            Spacer(Modifier.height(12.dp))

            // I10: this choice is the auto-skip confidence (all podcasts), not a scope.  Say so.
            Text(
                text = "Auto-skip",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = when (autoSkipScope) {
                    AdAutoSkipScope.HIGH_CONFIDENCE_ONLY -> "Skips ads HushPod is sure about. All podcasts."
                    AdAutoSkipScope.ALL_DETECTED -> "Skips every detected ad, including likely ones. All podcasts."
                    AdAutoSkipScope.MODERATE_AND_HIGH -> "Balanced, set in Settings. All podcasts."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            val scopeChoices = listOf(
                AdAutoSkipScope.HIGH_CONFIDENCE_ONLY to "Confirmed sponsors",
                AdAutoSkipScope.ALL_DETECTED to "All detected ads"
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
                Text(if (showMoreOptions) "Fewer options" else "More options")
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
                        text = "Mute style",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                        options = hushLabels.userModes,
                        selected = hushLabels.userModes.firstOrNull { hushLabels.sameUserChoice(it, muteActionMode) }
                            ?: hushLabels.userModes.first(),
                        onSelect = { mode ->
                            // "Sound" is the selected custom sound when there is one, else the tone (item 20).
                            val target = hushLabels.resolveUserChoice(mode, muteCustomUri)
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

                    if (app.hushpod.ui.hushcast.HushCastLabels.isSound(muteActionMode)) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Mute sound",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        app.hushpod.automute.dsp.BleepStyle.entries.forEach { style ->
                            SoundChoiceRow(
                                label = style.label + if (style == app.hushpod.automute.dsp.BleepStyle.DEFAULT) " (Default)" else "",
                                selected = muteActionMode == MuteActionMode.BEEP && bleepStyle == style,
                                onSelect = {
                                    HushCastEngineBridge.bleepStyle = style
                                    HushCastEngineBridge.defaultActionMode = MuteActionMode.BEEP
                                    HushCastEngineBridge.previewBleep(style)
                                    scope.launch(Dispatchers.IO) {
                                        settingsRepository.hushCast.setBleepStyle(style)
                                        settingsRepository.hushCast.setMuteActionMode(MuteActionMode.BEEP)
                                        // A built-in tone is now the selection, so no custom sound is
                                        // selected (item 20; legacy sounds were migrated to the list).
                                        settingsRepository.hushCast.setMuteCustomSoundUri(null)
                                    }
                                },
                                onTest = { HushCastEngineBridge.previewBleep(style) }
                            )
                        }
                        customSounds.forEach { preset ->
                            SoundChoiceRow(
                                label = preset.name,
                                selected = muteActionMode == MuteActionMode.CUSTOM_SOUND && muteCustomUri == preset.uri,
                                onSelect = {
                                    HushCastEngineBridge.loadCustomMuteSound(context, preset.uri)
                                    HushCastEngineBridge.defaultActionMode = MuteActionMode.CUSTOM_SOUND
                                    HushCastEngineBridge.previewCustomSound(context, preset.uri)
                                    scope.launch(Dispatchers.IO) {
                                        settingsRepository.hushCast.setMuteCustomSoundUri(preset.uri)
                                        settingsRepository.hushCast.setMuteActionMode(MuteActionMode.CUSTOM_SOUND)
                                    }
                                },
                                onTest = { HushCastEngineBridge.previewCustomSound(context, preset.uri) }
                            )
                        }
                    }

                    if (skipSoundEnabled) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Skip sound",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        app.hushpod.SkipSound.entries.forEach { sound ->
                            SoundChoiceRow(
                                label = sound.label + if (sound == app.hushpod.SkipSound.WHOOSH) " (Default)" else "",
                                selected = skipCustomUri == null && skipSound == sound,
                                onSelect = {
                                    HushCastEngineBridge.skipSound = sound
                                    HushCastEngineBridge.sponsorSkipSoundUri = null
                                    HushCastEngineBridge.previewSkipSound(context, sound)
                                    scope.launch(Dispatchers.IO) {
                                        settingsRepository.hushCast.setSkipSound(sound)
                                        settingsRepository.hushCast.setSponsorSkipSoundUri(null)
                                    }
                                },
                                onTest = { HushCastEngineBridge.previewSkipSound(context, sound) }
                            )
                        }
                        customSounds.forEach { preset ->
                            SoundChoiceRow(
                                label = preset.name,
                                selected = skipCustomUri == preset.uri,
                                onSelect = {
                                    HushCastEngineBridge.sponsorSkipSoundUri = preset.uri
                                    HushCastEngineBridge.previewCustomSound(context, preset.uri)
                                    scope.launch(Dispatchers.IO) {
                                        settingsRepository.hushCast.setSponsorSkipSoundUri(preset.uri)
                                    }
                                },
                                onTest = { HushCastEngineBridge.previewCustomSound(context, preset.uri) }
                            )
                        }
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
                            text = if (hasSkipClassesOverride) "Skip categories (this show)" else "Skip categories",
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
                                Text("Use global default")
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "sponsor_ad" to "Sponsors / ads",
                            "house_promo" to "Show promos",
                            "membership_pitch" to "Membership pitches",
                            "boilerplate" to "Intros / outros"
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

/** One choosable sound: radio, name, and a Test button that plays it (R13). */
@Composable
private fun SoundChoiceRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onTest: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableRow(selected, onSelect),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        androidx.compose.material3.IconButton(onClick = onTest) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play ${label.removeSuffix(" (Default)")} sample"
            )
        }
    }
}

private fun Modifier.selectableRow(selected: Boolean, onClick: () -> Unit): Modifier =
    this.then(
        Modifier.selectable(
            selected = selected,
            role = androidx.compose.ui.semantics.Role.RadioButton,
            onClick = onClick
        )
    )
