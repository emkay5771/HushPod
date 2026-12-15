@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package app.hushpod.ui.scanner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.hushpod.PodcastFolder
import app.hushpod.PodcastGridOrganization
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.SerializedPacing
import app.hushpod.api.db.model.ShowOrderingOverride
import app.hushpod.api.db.model.StationDurationFilter
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationMode
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationRecencyFilter
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.manager.ExportManager
import app.hushpod.manager.PodcastManager
import app.hushpod.scanner.ExportedStationResult
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.scanner.ResolvedShowType
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.ShowTypeClassifier
import app.hushpod.scanner.StationPortabilityManager
import app.hushpod.scanner.StationPrewarmScheduler
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.dialog.ShimmerAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File
import java.util.Locale
import java.util.UUID

internal fun formatStationSpeed(speed: Float?): String {
    if (speed == null || speed <= 0f) return "Use default"
    val rounded = (speed * 100f).toInt() / 100f
    val s = if (rounded % 1f == 0f) {
        String.format(Locale.US, "%.1f", rounded)
    } else {
        String.format(Locale.US, "%.2f", rounded).trimEnd('0')
    }
    return "${s}×"
}

internal fun formatDayStartHour(hour: Int): String = when (hour) {
    0 -> "12:00 AM (Midnight)"
    4 -> "4:00 AM"
    17 -> "5:00 PM"
    21 -> "9:00 PM"
    else -> if (hour < 12) "$hour:00 AM" else if (hour == 12) "12:00 PM" else "${hour - 12}:00 PM"
}

private enum class AudioPresetChoice(val label: String, val summary: String) {
    DEFAULT("Use default", "Follows your global & podcast HushCast settings"),
    FAMILY("Family-friendly", "Strict muting, skip explicit & religious, auto-skip ads, wait until checked"),
    BALANCED("Balanced", "Standard muting, auto-skip ads"),
    ADS_ONLY("Ads only", "Keep words untouched, auto-skip sponsor reads"),
    ORIGINAL("Original audio", "No muting or sponsor skipping on this station"),
    CUSTOM("Custom", "Custom per-station settings")
}

private fun detectAudioPreset(
    filterLevel: String?,
    filterExplicit: Boolean?,
    filterReligious: Boolean?,
    adPolicy: String?
): AudioPresetChoice {
    if (filterLevel == null && filterExplicit == null && filterReligious == null && adPolicy == null) {
        return AudioPresetChoice.DEFAULT
    }
    if (filterLevel == ProfanityLevel.STRICT.name && filterExplicit == true && filterReligious == true && adPolicy == AdPolicyMode.AUTO_SKIP.name) {
        return AudioPresetChoice.FAMILY
    }
    if (filterLevel == ProfanityLevel.STANDARD.name && filterExplicit == false && filterReligious == false && adPolicy == AdPolicyMode.AUTO_SKIP.name) {
        return AudioPresetChoice.BALANCED
    }
    if (filterLevel == ProfanityLevel.OFF.name && filterExplicit == false && filterReligious == false && adPolicy == AdPolicyMode.AUTO_SKIP.name) {
        return AudioPresetChoice.ADS_ONLY
    }
    if (filterLevel == ProfanityLevel.OFF.name && filterExplicit == false && filterReligious == false && adPolicy == AdPolicyMode.OFF.name) {
        return AudioPresetChoice.ORIGINAL
    }
    return AudioPresetChoice.CUSTOM
}

internal fun formatListeningSecondsShort(totalSec: Int): String {
    if (totalSec <= 0) return "0m"
    val totalMin = ((totalSec + 59) / 60).coerceAtLeast(1)
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

/**
 * 3-Step Progressive Disclosure New Station Wizard:
 * Step 1: Starter Template, From Folder, or Scratch
 * Step 2: Select & Order Shows + Playback Mode
 * Step 3: Name, Icon, Color & Live Lineup Preview
 */
@Composable
fun NewStationWizardSheet(
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    initialFolder: PodcastFolder? = null,
    onStationCreated: (StationModel, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var podcasts by remember { mutableStateOf<List<PodcastModel>>(emptyList()) }
    var episodesByOrigin by remember { mutableStateOf<Map<String, List<PodcastEpisodeBundle>>>(emptyMap()) }
    val gridState by PodcastGridOrganization.state.collectAsState()

    LaunchedEffect(Unit) {
        val pods = withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            db.podcasts().allSync().filter { it.origin in subOrigins }
        }
        podcasts = pods
    }

    var step by remember { mutableIntStateOf(if (initialFolder != null) 2 else 1) }
    var name by remember { mutableStateOf(initialFolder?.name ?: "") }
    var iconId by remember { mutableStateOf("Coffee") }
    var accentHex by remember {
        mutableStateOf(
            initialFolder?.let {
                ScannerPalette.PRESETS[it.colorIndex.mod(ScannerPalette.PRESETS.size)].accentHex
            } ?: ScannerPalette.PRESETS.first().accentHex
        )
    }
    var stationScope by remember { mutableStateOf(StationScope.SELECTED_SHOWS) }
    var mode by remember { mutableStateOf(StationMode.MY_ORDER) }
    var durationFilter by remember { mutableStateOf(StationDurationFilter.ANY) }
    var recencyFilter by remember { mutableStateOf(StationRecencyFilter.ANYTIME) }
    var dayStartHour by remember { mutableIntStateOf(4) }
    var fallback by remember { mutableStateOf(StationFallback.STOP) }
    var filterLevel by remember { mutableStateOf<String?>(null) }
    var filterExplicit by remember { mutableStateOf<Boolean?>(null) }
    var filterReligious by remember { mutableStateOf<Boolean?>(null) }
    var adPolicy by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf<Float?>(null) }
    var holdUntilClean by remember { mutableStateOf(false) }
    var downloadedOnly by remember { mutableStateOf(false) }
    var keepOfflineCount by remember { mutableStateOf<Int?>(null) }
    var sourceFolderId by remember { mutableStateOf(initialFolder?.id) }

    var showSearchQuery by remember { mutableStateOf("") }
    var showFolderFilterId by remember { mutableStateOf<String?>(null) }
    var refineExpanded by remember { mutableStateOf(false) }
    var footerPreviewExpanded by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }

    val selectedOrigins = remember {
        mutableStateListOf<String>().apply {
            initialFolder?.origins?.let { addAll(it) }
        }
    }
    var showIconPicker by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val palette = ScannerPalette.deriveForTheme(accentHex)
    val wizardPreset = remember(filterLevel, filterExplicit, filterReligious, adPolicy) {
        detectAudioPreset(filterLevel, filterExplicit, filterReligious, adPolicy)
    }

    LaunchedEffect(stationScope) {
        if (stationScope == StationScope.ALL_SHOWS && mode == StationMode.MY_ORDER) {
            mode = StationMode.NEWEST_FIRST
        }
    }

    LaunchedEffect(stationScope, selectedOrigins.toList(), podcasts) {
        val needed = if (stationScope == StationScope.ALL_SHOWS) {
            podcasts.map { it.origin }
        } else {
            selectedOrigins.toList()
        }
        val missing = needed.filter { it !in episodesByOrigin }.distinct()
        if (missing.isEmpty()) return@LaunchedEffect
        val fetched = withContext(Dispatchers.IO) {
            val grouped = HashMap<String, List<PodcastEpisodeBundle>>(missing.size)
            for (origin in missing) grouped[origin] = emptyList()
            for (chunk in missing.chunked(50)) {
                db.podcastEpisodes().getUnplayedByOriginsLight(chunk)
                    .groupBy { it.episode.origin }
                    .forEach { (k, v) -> grouped[k] = v }
            }
            grouped
        }
        episodesByOrigin = episodesByOrigin + fetched
    }

    val previewLineup by produceState<app.hushpod.scanner.StationLineupResult?>(
        initialValue = null,
        stationScope, mode, durationFilter, recencyFilter, dayStartHour, fallback,
        downloadedOnly, speed, selectedOrigins.toList(), podcasts, episodesByOrigin
    ) {
        value = withContext(Dispatchers.Default) {
            val draftStation = StationModel(
                id = "preview",
                name = "Preview",
                scope = stationScope.dbValue,
                mode = mode.dbValue,
                durationFilter = durationFilter.dbValue,
                recencyFilter = recencyFilter.dbValue,
                dayStartHour = dayStartHour,
                fallback = fallback.dbValue,
                downloadedOnly = downloadedOnly,
                filterLevel = filterLevel,
                filterExplicit = filterExplicit,
                filterReligious = filterReligious,
                adPolicy = adPolicy,
                speed = speed,
                holdUntilClean = holdUntilClean
            )
            val draftShows = selectedOrigins.mapIndexed { idx, origin ->
                StationShowModel(stationId = "preview", origin = origin, priorityRank = idx)
            }
            StationSelectionEngine.buildLineup(
                details = StationWithDetails(station = draftStation, shows = draftShows),
                subscribedPodcasts = podcasts,
                episodesByOrigin = episodesByOrigin,
                continuationLimit = 5
            )
        }
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        SheetOverscroll {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Wizard Top Bar + Clickable 3-Step Progress Bar (matching scanner_mockups.html)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { if (step > 1) step -= 1 else onDismiss() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(if (step > 1) "Back" else "Cancel")
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "New Station",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Step $step of 3",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(56.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 2, 3).forEach { idx ->
                            // Mockup: done steps in the accent at .6, the current step solid, colour eased over 150ms.
                            val segColor by androidx.compose.animation.animateColorAsState(
                                targetValue = when {
                                    idx < step -> palette.accent.copy(alpha = 0.6f)
                                    idx == step -> palette.accent
                                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                animationSpec = tween(150),
                                label = "wizardSegment"
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(segColor)
                                    .clickable {
                                        if (idx <= step || stationScope == StationScope.ALL_SHOWS || selectedOrigins.isNotEmpty()) {
                                            step = idx
                                        }
                                    }
                            )
                        }
                    }
                }

                // Shared-axis step change: forward slides in from the right, Back from the left, and the
                // sheet height follows with the same emphasized curve instead of jumping.
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        val spec = tween<androidx.compose.ui.unit.IntOffset>(300, easing = M3E_EMPHASIZED_DECELERATE)
                        (androidx.compose.animation.slideInHorizontally(spec) { (it * 0.18f).toInt() * dir } +
                            fadeIn(tween(210, delayMillis = 60)))
                            .togetherWith(
                                androidx.compose.animation.slideOutHorizontally(spec) { -(it * 0.18f).toInt() * dir } +
                                    fadeOut(tween(90))
                            )
                            .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ ->
                                tween(300, easing = M3E_EMPHASIZED_DECELERATE)
                            })
                    },
                    label = "wizardStep"
                ) { currentStep ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (currentStep) {
                    1 -> {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "What should this station play?",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Start from a quick starter or tap any shows below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        var selectedTemplateId by remember { mutableStateOf<String?>(null) }
                        Text(
                            text = "Quick starters",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(StationSelectionEngine.STARTER_TEMPLATES, key = { it.id }) { tpl ->
                                val tplPal = ScannerPalette.deriveForTheme(tpl.accentColor)
                                val isSelected = selectedTemplateId == tpl.id
                                Surface(
                                    shape = CircleShape,
                                    color = if (isSelected) tplPal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) tplPal.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            selectedTemplateId = tpl.id
                                            val (built, shows) = tpl.build(podcasts, episodesByOrigin, 0)
                                            name = built.name
                                            iconId = built.iconId
                                            accentHex = built.accentColor
                                            stationScope = built.scopeEnum
                                            mode = built.modeEnum
                                            durationFilter = built.durationFilterEnum
                                            recencyFilter = built.recencyFilterEnum
                                            dayStartHour = built.dayStartHour
                                            fallback = built.fallbackEnum
                                            downloadedOnly = built.downloadedOnly
                                            keepOfflineCount = built.keepOfflineCount
                                            filterLevel = built.filterLevel
                                            filterExplicit = built.filterExplicit
                                            filterReligious = built.filterReligious
                                            adPolicy = built.adPolicy
                                            speed = built.speed
                                            holdUntilClean = built.holdUntilClean
                                            sourceFolderId = null
                                            selectedOrigins.clear()
                                            selectedOrigins.addAll(shows.map { it.origin })
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = ScannerIcons.resolve(tpl.iconId),
                                            contentDescription = null,
                                            tint = tplPal.accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = tpl.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSelected) tplPal.accent else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider()

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = stationScope == StationScope.SELECTED_SHOWS && showFolderFilterId == null,
                                onClick = {
                                    stationScope = StationScope.SELECTED_SHOWS
                                    showFolderFilterId = null
                                },
                                label = { Text("Pick shows (${selectedOrigins.size})") }
                            )
                            FilterChip(
                                selected = stationScope == StationScope.ALL_SHOWS,
                                onClick = {
                                    stationScope = StationScope.ALL_SHOWS
                                    sourceFolderId = null
                                    showFolderFilterId = null
                                },
                                label = { Text("All shows (${podcasts.size})") }
                            )
                        }

                        if (gridState.folders.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                gridState.folders.forEach { folder ->
                                    FilterChip(
                                        selected = showFolderFilterId == folder.id,
                                        onClick = {
                                            if (showFolderFilterId == folder.id) {
                                                showFolderFilterId = null
                                            } else {
                                                showFolderFilterId = folder.id
                                                stationScope = StationScope.SELECTED_SHOWS
                                                if (name.isBlank()) name = folder.name
                                                sourceFolderId = folder.id
                                                accentHex = ScannerPalette.PRESETS[folder.colorIndex.mod(ScannerPalette.PRESETS.size)].accentHex
                                                selectedOrigins.clear()
                                                selectedOrigins.addAll(folder.origins)
                                            }
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text("${folder.name} (${folder.origins.size})") }
                                    )
                                }
                            }
                        }

                        if (stationScope == StationScope.SELECTED_SHOWS) {
                            OutlinedTextField(
                                value = showSearchQuery,
                                onValueChange = { showSearchQuery = it },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                placeholder = { Text("Search your shows…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val filteredPods = remember(podcasts, showSearchQuery, showFolderFilterId, gridState.folders) {
                                val folderOrigins = showFolderFilterId?.let { id ->
                                    gridState.folders.firstOrNull { it.id == id }?.origins?.toSet()
                                }
                                podcasts.filter { pod ->
                                    (folderOrigins == null || pod.origin in folderOrigins) &&
                                        (showSearchQuery.isBlank() || pod.fetchTitle().contains(showSearchQuery, ignoreCase = true))
                                }
                            }
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp, max = 230.dp)
                            ) {
                                gridItems(filteredPods, key = { it.origin }) { pod ->
                                    val checked = pod.origin in selectedOrigins
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (checked) palette.container else MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .border(
                                                width = if (checked) 1.5.dp else 1.dp,
                                                color = if (checked) palette.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .clickable {
                                                sourceFolderId = null
                                                if (checked) selectedOrigins.remove(pod.origin)
                                                else selectedOrigins.add(pod.origin)
                                            }
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box {
                                                ShimmerAsyncImage(
                                                    modifier = Modifier
                                                        .size(56.dp)
                                                        .clip(RoundedCornerShape(10.dp)),
                                                    model = pod.imageUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    targetSizePx = 128
                                                )
                                                if (checked) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.CheckCircle,
                                                        contentDescription = "Selected",
                                                        tint = palette.accent,
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .size(18.dp)
                                                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = pod.fetchTitle(),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        LiveLineupPreviewCard(
                            title = "Lineup preview",
                            countText = previewLineup?.countBadgeText ?: "0",
                            durationText = formatListeningSecondsShort(previewLineup?.totalPrimaryAdjustedSec ?: 0),
                            items = previewLineup?.primaryItems.orEmpty().take(5),
                            accentColor = palette.accent,
                            containerColor = palette.container,
                            collapsible = true,
                            initialExpanded = false,
                            onResetFilters = if (
                                durationFilter != StationDurationFilter.ANY ||
                                recencyFilter != StationRecencyFilter.ANYTIME ||
                                downloadedOnly
                            ) {
                                {
                                    durationFilter = StationDurationFilter.ANY
                                    recencyFilter = StationRecencyFilter.ANYTIME
                                    downloadedOnly = false
                                }
                            } else null
                        )

                    }

                    2 -> {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "How should it play & sound?",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Pick a play style and audio filter—you can tweak these anytime.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Play style", style = MaterialTheme.typography.labelLarge)
                        StationPlayStyleGrid(
                            selected = mode,
                            allShowsScope = stationScope == StationScope.ALL_SHOWS,
                            accentColor = palette.accent,
                            accentOnColor = palette.accentOn,
                            onSelect = { mode = it }
                        )
                        Text(
                            text = if (stationScope == StationScope.ALL_SHOWS) {
                                "${mode.description} (My order is only available for Selected shows)"
                            } else mode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (stationScope == StationScope.SELECTED_SHOWS && selectedOrigins.isNotEmpty()) {
                            val wizOrderListState = rememberLazyListState()
                            val wizReorderState = rememberReorderableLazyListState(wizOrderListState) { from, to ->
                                if (from.index in selectedOrigins.indices && to.index in selectedOrigins.indices) {
                                    sourceFolderId = null
                                    mode = StationMode.MY_ORDER
                                    selectedOrigins.add(to.index, selectedOrigins.removeAt(from.index))
                                }
                            }
                            Text(
                                text = if (mode == StationMode.MY_ORDER) {
                                    "Show order (drag to reorder)"
                                } else {
                                    "Show order (drag to switch to My order)"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent
                            )
                            LazyColumn(
                                state = wizOrderListState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 64.dp, max = 180.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(selectedOrigins, key = { _, origin -> origin }) { idx, origin ->
                                    val pod = podcasts.firstOrNull { it.origin == origin } ?: return@itemsIndexed
                                    val cadenceLabel = remember(pod.origin, episodesByOrigin) {
                                        ShowTypeClassifier.computeShowCadenceLabel(
                                            pod,
                                            episodesByOrigin[pod.origin].orEmpty().map { it.episode }
                                        )
                                    }
                                    ReorderableItem(wizReorderState, key = origin) { isDragging ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            shadowElevation = if (isDragging) 6.dp else 0.dp,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DragHandle,
                                                    contentDescription = "Reorder show",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .padding(end = 6.dp)
                                                        .draggableHandle()
                                                )
                                                ShimmerAsyncImage(
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(RoundedCornerShape(8.dp)),
                                                    model = pod.imageUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    targetSizePx = 96
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = pod.fetchTitle(),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = cadenceLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        sourceFolderId = null
                                                        selectedOrigins.removeAt(idx)
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Remove show", modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Compact 2×2 Clean Audio preset grid + inline Speed chip (matches mockup)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("What to filter", style = MaterialTheme.typography.labelLarge)
                            Box {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { speedMenuOpen = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Speed: ${formatStationSpeed(speed)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Icon(
                                            Icons.Rounded.ArrowDropDown,
                                            contentDescription = "Station speed",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = speedMenuOpen,
                                    onDismissRequest = { speedMenuOpen = false }
                                ) {
                                    listOf(null, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { sp ->
                                        DropdownMenuItem(
                                            text = { Text(formatStationSpeed(sp)) },
                                            onClick = {
                                                speed = sp
                                                speedMenuOpen = false
                                            },
                                            leadingIcon = {
                                                if (speed == sp) Icon(Icons.Rounded.Check, contentDescription = null)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        val applyPreset: (AudioPresetChoice) -> Unit = { preset ->
                            when (preset) {
                                AudioPresetChoice.DEFAULT -> {
                                    filterLevel = null; filterExplicit = null; filterReligious = null; adPolicy = null
                                }
                                AudioPresetChoice.FAMILY -> {
                                    filterLevel = ProfanityLevel.STRICT.name
                                    filterExplicit = true
                                    filterReligious = true
                                    adPolicy = AdPolicyMode.AUTO_SKIP.name
                                    holdUntilClean = true
                                }
                                AudioPresetChoice.BALANCED -> {
                                    filterLevel = ProfanityLevel.STANDARD.name
                                    filterExplicit = false
                                    filterReligious = false
                                    adPolicy = AdPolicyMode.AUTO_SKIP.name
                                }
                                AudioPresetChoice.ADS_ONLY -> {
                                    filterLevel = ProfanityLevel.OFF.name
                                    filterExplicit = false
                                    filterReligious = false
                                    adPolicy = AdPolicyMode.AUTO_SKIP.name
                                }
                                AudioPresetChoice.ORIGINAL -> {
                                    filterLevel = ProfanityLevel.OFF.name
                                    filterExplicit = false
                                    filterReligious = false
                                    adPolicy = AdPolicyMode.OFF.name
                                }
                                AudioPresetChoice.CUSTOM -> Unit
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                AudioPresetChoice.DEFAULT to AudioPresetChoice.FAMILY,
                                AudioPresetChoice.BALANCED to AudioPresetChoice.ADS_ONLY
                            ).forEach { (left, right) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(left, right).forEach { preset ->
                                        val selected = wizardPreset == preset
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (selected) palette.accent else MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { applyPreset(preset) }
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = preset.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (selected) palette.accentOn else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            val origSelected = wizardPreset == AudioPresetChoice.ORIGINAL
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (origSelected) palette.accent else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { applyPreset(AudioPresetChoice.ORIGINAL) }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = AudioPresetChoice.ORIGINAL.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (origSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (origSelected) palette.accentOn else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                        Text(
                            text = wizardPreset.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Collapsed Refine episodes drawer
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { refineExpanded = !refineExpanded },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Refine episodes", style = MaterialTheme.typography.labelLarge, color = palette.accent)
                                        Text(
                                            "(optional)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    val activePills = buildList {
                                        if (durationFilter != StationDurationFilter.ANY) add(durationFilter.label)
                                        if (recencyFilter != StationRecencyFilter.ANYTIME) add(recencyFilter.label)
                                        if (downloadedOnly) add("Downloaded")
                                        if (holdUntilClean) add("Checked")
                                    }
                                    if (!refineExpanded && activePills.isNotEmpty()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            activePills.take(2).forEach { pill ->
                                                Surface(
                                                    shape = CircleShape,
                                                    color = palette.container
                                                ) {
                                                    Text(
                                                        text = pill,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.accent,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Icon(
                                        imageVector = if (refineExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = "Toggle episode filters"
                                    )
                                }
                                AnimatedVisibility(visible = refineExpanded) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Episode length", style = MaterialTheme.typography.labelMedium)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StationDurationFilter.entries.forEach { df ->
                                                FilterChip(
                                                    selected = durationFilter == df,
                                                    onClick = { durationFilter = df },
                                                    label = { Text(df.label) }
                                                )
                                            }
                                        }
                                        Text("Published window", style = MaterialTheme.typography.labelMedium)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StationRecencyFilter.entries.forEach { rf ->
                                                FilterChip(
                                                    selected = recencyFilter == rf,
                                                    onClick = { recencyFilter = rf },
                                                    label = { Text(rf.label) }
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Downloaded only", style = MaterialTheme.typography.bodySmall)
                                            Switch(checked = downloadedOnly, onCheckedChange = { downloadedOnly = it })
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text("Keep ready offline", style = MaterialTheme.typography.bodySmall)
                                                Text(
                                                    "Pre-downloads & filters upcoming episodes on Wi-Fi",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Switch(
                                                checked = (keepOfflineCount ?: 0) > 0,
                                                onCheckedChange = { enabled ->
                                                    keepOfflineCount = if (enabled) 5 else null
                                                }
                                            )
                                        }
                                        if ((keepOfflineCount ?: 0) > 0) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "Keep ahead:",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                listOf(3, 5, 10).forEach { cnt ->
                                                    FilterChip(
                                                        selected = keepOfflineCount == cnt,
                                                        onClick = { keepOfflineCount = cnt },
                                                        label = { Text("Next $cnt") }
                                                    )
                                                }
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Wait until checked", style = MaterialTheme.typography.bodySmall)
                                            Switch(checked = holdUntilClean, onCheckedChange = { holdUntilClean = it })
                                        }
                                    }
                                }
                            }
                        }

                        LiveLineupPreviewCard(
                            title = "Lineup preview",
                            countText = previewLineup?.countBadgeText ?: "0",
                            durationText = formatListeningSecondsShort(previewLineup?.totalPrimaryAdjustedSec ?: 0),
                            items = previewLineup?.primaryItems.orEmpty().take(5),
                            accentColor = palette.accent,
                            containerColor = palette.container,
                            collapsible = true,
                            initialExpanded = false,
                            onResetFilters = if (
                                durationFilter != StationDurationFilter.ANY ||
                                recencyFilter != StationRecencyFilter.ANYTIME ||
                                downloadedOnly
                            ) {
                                {
                                    durationFilter = StationDurationFilter.ANY
                                    recencyFilter = StationRecencyFilter.ANYTIME
                                    downloadedOnly = false
                                }
                            } else null
                        )

                    }

                    3 -> {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Make it yours",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Name your station, pick a look, and check what’s lined up.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.container)
                                    .border(1.5.dp, palette.accent, RoundedCornerShape(14.dp))
                                    .clickable { showIconPicker = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = ScannerIcons.resolve(iconId),
                                    contentDescription = "Station icon",
                                    tint = palette.accent,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text("Station name") },
                                placeholder = { Text("e.g. Morning Commute") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text("Icon", style = MaterialTheme.typography.labelLarge)
                        val quickIds = remember(iconId) {
                            val list = ScannerIcons.DEFAULT_QUICK_IDS.toMutableList()
                            if (iconId !in list) list[0] = iconId
                            list
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            quickIds.forEach { id ->
                                val selected = id.equals(iconId, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) palette.container else MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) palette.accent else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { iconId = id },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = ScannerIcons.resolve(id),
                                        contentDescription = id,
                                        tint = if (selected) palette.accent else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                    .clickable { showIconPicker = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "More icons")
                            }
                        }

                        Text("Accent color", style = MaterialTheme.typography.labelLarge)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ScannerPalette.PRESETS.forEach { p ->
                                val selected = p.accentHex.equals(accentHex, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(p.accent)
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                            shape = CircleShape
                                        )
                                        .clickable { accentHex = p.accentHex },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = p.name,
                                            tint = p.accentOn,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { showCustomColorDialog = true }) {
                                Icon(Icons.Rounded.Palette, contentDescription = "Custom hex color")
                            }
                        }

                        LiveLineupPreviewCard(
                            title = "Full episode preview",
                            countText = previewLineup?.countBadgeText ?: "0",
                            durationText = formatListeningSecondsShort(previewLineup?.totalPrimaryAdjustedSec ?: 0),
                            items = previewLineup?.primaryItems.orEmpty().take(5),
                            accentColor = palette.accent,
                            containerColor = palette.container,
                            collapsible = false,
                            initialExpanded = true
                        )

                    }
                }
                }
                } // end scrollable body

                // Pinned sticky footer: stays anchored even when Refine episodes or Lineup preview expands.
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val createStation: (Boolean) -> Unit = { autoPlay ->
                    saving = true
                    scope.launch {
                        val created = withContext(Dispatchers.IO) {
                            val nextOrder = db.stations().nextSortOrder()
                            val id = UUID.randomUUID().toString()
                            val st = StationModel(
                                id = id,
                                name = name.trim().ifBlank { "My Station" },
                                iconId = iconId,
                                accentColor = accentHex,
                                sortOrder = nextOrder,
                                scope = stationScope.dbValue,
                                mode = mode.dbValue,
                                durationFilter = durationFilter.dbValue,
                                recencyFilter = recencyFilter.dbValue,
                                dayStartHour = dayStartHour,
                                fallback = fallback.dbValue,
                                downloadedOnly = downloadedOnly,
                                keepOfflineCount = keepOfflineCount,
                                filterLevel = filterLevel,
                                filterExplicit = filterExplicit,
                                filterReligious = filterReligious,
                                adPolicy = adPolicy,
                                speed = speed,
                                holdUntilClean = holdUntilClean,
                                sourceFolderId = sourceFolderId
                            )
                            val shows = if (stationScope == StationScope.SELECTED_SHOWS) {
                                selectedOrigins.distinct().mapIndexed { idx, origin ->
                                    StationShowModel(stationId = id, origin = origin, priorityRank = idx)
                                }
                            } else emptyList()
                            db.stations().saveStationWithShows(st, shows)
                            if ((keepOfflineCount ?: 0) > 0) {
                                StationPrewarmScheduler.enqueueAsync(context, onlyStationId = id)
                            }
                            st
                        }
                        saving = false
                        onStationCreated(created, autoPlay)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step > 1) {
                        TextButton(onClick = { step -= 1 }) { Text("Back") }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    if (step < 3) {
                        Button(
                            enabled = stationScope == StationScope.ALL_SHOWS || selectedOrigins.isNotEmpty(),
                            onClick = { step += 1 }
                        ) {
                            Text("Next →")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                enabled = !saving && (stationScope == StationScope.ALL_SHOWS || selectedOrigins.isNotEmpty()),
                                onClick = { createStation(false) }
                            ) {
                                Text("Create")
                            }
                            Button(
                                enabled = !saving && (stationScope == StationScope.ALL_SHOWS || selectedOrigins.isNotEmpty()),
                                onClick = { createStation(true) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = palette.accentOn
                                )
                            ) {
                                if (saving) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Create & Play")
                            }
                        }
                    }
                }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showIconPicker) {
        ScannerIconPickerSheet(
            selectedIconId = iconId,
            accentColor = palette.accent,
            containerColor = palette.container,
            onSelect = { iconId = it },
            onDismiss = { showIconPicker = false }
        )
    }

    if (showCustomColorDialog) {
        CustomStationColorDialog(
            initialHex = accentHex,
            onApply = {
                accentHex = it
                showCustomColorDialog = false
            },
            onDismiss = { showCustomColorDialog = false }
        )
    }
}

/**
 * Single-page full Station Editor with sticky Live Lineup Preview, Show Picker, Clean Audio profile,
 * Share modal trigger, and Delete confirmation.
 */
@Composable
fun StationEditorSheet(
    details: StationWithDetails,
    allStations: List<StationWithDetails>,
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    onSaved: (StationModel) -> Unit,
    onDeleted: (String) -> Unit,
    onShare: (StationWithDetails) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val initial = details.station
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var iconId by remember(initial.id) { mutableStateOf(initial.iconId) }
    var accentHex by remember(initial.id) { mutableStateOf(initial.accentColor) }
    var stationScope by remember(initial.id) { mutableStateOf(initial.scopeEnum) }
    var mode by remember(initial.id) { mutableStateOf(initial.modeEnum) }
    var durationFilter by remember(initial.id) { mutableStateOf(initial.durationFilterEnum) }
    var recencyFilter by remember(initial.id) { mutableStateOf(initial.recencyFilterEnum) }
    var dayStartHour by remember(initial.id) { mutableIntStateOf(initial.dayStartHour) }
    var downloadedOnly by remember(initial.id) { mutableStateOf(initial.downloadedOnly) }
    var keepOfflineCount by remember(initial.id) { mutableStateOf(initial.keepOfflineCount) }
    var fallback by remember(initial.id) { mutableStateOf(initial.fallbackEnum) }
    var rolloverStationId by remember(initial.id) { mutableStateOf(initial.rolloverStationId) }

    var filterLevel by remember(initial.id) { mutableStateOf(initial.filterLevel) }
    var filterExplicit by remember(initial.id) { mutableStateOf(initial.filterExplicit) }
    var filterReligious by remember(initial.id) { mutableStateOf(initial.filterReligious) }
    var adPolicy by remember(initial.id) { mutableStateOf(initial.adPolicy) }
    var speed by remember(initial.id) { mutableStateOf(initial.speed) }
    var holdUntilClean by remember(initial.id) { mutableStateOf(initial.holdUntilClean) }
    var sourceFolderId by remember(initial.id) { mutableStateOf(initial.sourceFolderId) }

    val orderedShows = remember(initial.id) {
        mutableStateListOf<StationShowModel>().apply { addAll(details.orderedShows) }
    }

    var podcasts by remember { mutableStateOf<List<PodcastModel>>(emptyList()) }
    var episodesByOrigin by remember { mutableStateOf<Map<String, List<PodcastEpisodeBundle>>>(emptyMap()) }
    val gridState by PodcastGridOrganization.state.collectAsState()

    LaunchedEffect(Unit) {
        val pods = withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            db.podcasts().allSync().filter { it.origin in subOrigins }
        }
        podcasts = pods
    }

    LaunchedEffect(stationScope, orderedShows.map { it.origin }, podcasts) {
        val needed = if (stationScope == StationScope.ALL_SHOWS) {
            podcasts.map { it.origin }
        } else {
            orderedShows.map { it.origin }
        }
        val missing = needed.filter { it !in episodesByOrigin }.distinct()
        if (missing.isEmpty()) return@LaunchedEffect
        val fetched = withContext(Dispatchers.IO) {
            val grouped = HashMap<String, List<PodcastEpisodeBundle>>(missing.size)
            for (origin in missing) grouped[origin] = emptyList()
            for (chunk in missing.chunked(50)) {
                db.podcastEpisodes().getUnplayedByOriginsLight(chunk)
                    .groupBy { it.episode.origin }
                    .forEach { (k, v) -> grouped[k] = v }
            }
            grouped
        }
        episodesByOrigin = episodesByOrigin + fetched
    }

    val podcastsByOrigin = remember(podcasts) { podcasts.associateBy { it.origin } }
    val palette = ScannerPalette.deriveForTheme(accentHex)

    var showIconPicker by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }
    var showShowPickerDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // Enforce recency != ANYTIME disabling KEEP_PLAYING
    LaunchedEffect(recencyFilter) {
        if (recencyFilter != StationRecencyFilter.ANYTIME && fallback == StationFallback.KEEP_PLAYING) {
            fallback = StationFallback.STOP
        }
    }

    fun currentDraftDetails(): StationWithDetails {
        val draftStation = initial.copy(
            name = name.trim().ifBlank { initial.name },
            iconId = iconId,
            accentColor = accentHex,
            scope = stationScope.dbValue,
            mode = mode.dbValue,
            durationFilter = durationFilter.dbValue,
            recencyFilter = recencyFilter.dbValue,
            dayStartHour = dayStartHour,
            downloadedOnly = downloadedOnly,
            keepOfflineCount = keepOfflineCount,
            fallback = fallback.dbValue,
            rolloverStationId = if (fallback == StationFallback.ROLLOVER_STATION) rolloverStationId else null,
            filterLevel = filterLevel,
            filterExplicit = filterExplicit,
            filterReligious = filterReligious,
            adPolicy = adPolicy,
            speed = speed,
            holdUntilClean = holdUntilClean,
            sourceFolderId = sourceFolderId
        )
        return details.copy(
            station = draftStation,
            shows = orderedShows.mapIndexed { idx, s -> s.copy(priorityRank = idx) }
        )
    }

    val previewLineup by produceState<app.hushpod.scanner.StationLineupResult?>(
        initialValue = null,
        stationScope, mode, durationFilter, recencyFilter, dayStartHour,
        downloadedOnly, fallback, speed, orderedShows.toList(), podcasts, episodesByOrigin
    ) {
        value = withContext(Dispatchers.Default) {
            StationSelectionEngine.buildLineup(
                details = currentDraftDetails(),
                subscribedPodcasts = podcasts,
                episodesByOrigin = episodesByOrigin,
                continuationLimit = 5
            )
        }
    }
    val cadenceInsight = remember(stationScope, orderedShows.toList(), podcasts, episodesByOrigin) {
        val targetPods = if (stationScope == StationScope.ALL_SHOWS) podcasts else {
            val origins = orderedShows.mapTo(HashSet()) { it.origin }
            podcasts.filter { it.origin in origins }
        }
        if (targetPods.isEmpty()) null
        else ShowTypeClassifier.computeCadenceInsight(
            targetPods,
            episodesByOrigin.mapValues { (_, list) -> list.map { it.episode } }
        )
    }

    LaunchedEffect(stationScope) {
        if (stationScope == StationScope.ALL_SHOWS && mode == StationMode.MY_ORDER) {
            mode = StationMode.NEWEST_FIRST
        }
    }

    var dayStartMenuOpen by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var channelSlotIndex by remember(initial.id) {
        mutableIntStateOf(allStations.indexOfFirst { it.station.id == initial.id }.takeIf { it >= 0 } ?: 0)
    }

    val audioPreset = remember(filterLevel, filterExplicit, filterReligious, adPolicy) {
        detectAudioPreset(filterLevel, filterExplicit, filterReligious, adPolicy)
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        SheetOverscroll {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header + Prominent Share + CH N reorder
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Edit station",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (allStations.size > 1) {
                            Surface(
                                shape = CircleShape,
                                color = palette.container
                            ) {
                                Text(
                                    text = "CH ${channelSlotIndex + 1}/${allStations.size}",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { onShare(currentDraftDetails()) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", style = MaterialTheme.typography.labelMedium)
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Delete station",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // Pinned Scrollable Live Lineup Preview
                LiveLineupPreviewCard(
                    title = "Live lineup preview",
                    countText = previewLineup?.countBadgeText ?: "0",
                    durationText = formatListeningSecondsShort(previewLineup?.totalPrimaryAdjustedSec ?: 0),
                    cadenceInsight = cadenceInsight,
                    items = previewLineup?.primaryItems.orEmpty().take(6),
                    accentColor = palette.accent,
                    containerColor = palette.container,
                    collapsible = true,
                    initialExpanded = false,
                    onResetFilters = if (
                        durationFilter != StationDurationFilter.ANY ||
                        recencyFilter != StationRecencyFilter.ANYTIME ||
                        downloadedOnly
                    ) {
                        {
                            durationFilter = StationDurationFilter.ANY
                            recencyFilter = StationRecencyFilter.ANYTIME
                            downloadedOnly = false
                        }
                    } else null
                )

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {

                // Identity: Icon + Name + Color
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.container)
                            .border(1.5.dp, palette.accent, RoundedCornerShape(14.dp))
                            .clickable { showIconPicker = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ScannerIcons.resolve(iconId),
                            contentDescription = "Choose icon",
                            tint = palette.accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Station name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScannerPalette.PRESETS.forEach { p ->
                        val selected = p.accentHex.equals(accentHex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(p.accent)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { accentHex = p.accentHex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(Icons.Rounded.Check, contentDescription = p.name, tint = p.accentOn, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    TextButton(onClick = { showCustomColorDialog = true }) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Hex")
                    }
                    TextButton(onClick = { showIconPicker = true }) {
                        Text("25 icons")
                    }
                }

                HorizontalDivider()

                // Scope & Shows
                Text("Shows", style = MaterialTheme.typography.titleMedium)
                if (sourceFolderId != null) {
                    val linkedName = gridState.folders.firstOrNull { it.id == sourceFolderId }?.name ?: "Home folder"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Synced one-way from \"$linkedName\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.accent,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { sourceFolderId = null }) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Unlink")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = stationScope == StationScope.SELECTED_SHOWS,
                        onClick = { stationScope = StationScope.SELECTED_SHOWS },
                        label = { Text("Selected shows (${orderedShows.size})") }
                    )
                    FilterChip(
                        selected = stationScope == StationScope.ALL_SHOWS,
                        onClick = {
                            stationScope = StationScope.ALL_SHOWS
                            sourceFolderId = null
                        },
                        label = { Text("All shows (${podcasts.size})") }
                    )
                }

                if (stationScope == StationScope.SELECTED_SHOWS) {
                    OutlinedButton(
                        onClick = { showShowPickerDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Choose shows or copy from folder")
                    }

                    val showsListState = rememberLazyListState()
                    val showsReorderState = rememberReorderableLazyListState(showsListState) { from, to ->
                        if (from.index in orderedShows.indices && to.index in orderedShows.indices) {
                            sourceFolderId = null
                            orderedShows.add(to.index, orderedShows.removeAt(from.index))
                        }
                    }

                    LazyColumn(
                        state = showsListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 80.dp, max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(orderedShows, key = { _, s -> s.origin }) { idx, showModel ->
                            val pod = podcastsByOrigin[showModel.origin] ?: return@itemsIndexed
                            val isSerial = ShowTypeClassifier.classify(
                                pod,
                                episodesByOrigin[pod.origin].orEmpty().map { it.episode }
                            ).type == ResolvedShowType.SERIAL

                            ReorderableItem(showsReorderState, key = showModel.origin) { isDragging ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    shadowElevation = if (isDragging) 6.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.DragHandle,
                                                contentDescription = "Reorder show",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .padding(end = 6.dp)
                                                    .draggableHandle()
                                            )
                                            ShimmerAsyncImage(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(8.dp)),
                                                model = pod.imageUrl,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                targetSizePx = 96
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            val cadenceLabel = remember(pod.origin, episodesByOrigin) {
                                                ShowTypeClassifier.computeShowCadenceLabel(
                                                    pod,
                                                    episodesByOrigin[pod.origin].orEmpty().map { it.episode }
                                                )
                                            }
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = pod.fetchTitle(),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = cadenceLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    sourceFolderId = null
                                                    orderedShows.removeAt(idx)
                                                }
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Remove show", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        if (isSerial) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.padding(top = 4.dp)
                                            ) {
                                                SerializedPacing.entries.forEach { p ->
                                                    FilterChip(
                                                        selected = showModel.serializedPacingEnum == p,
                                                        onClick = {
                                                            orderedShows[idx] = showModel.copy(serializedPacing = p.dbValue)
                                                        },
                                                        label = { Text(p.label, style = MaterialTheme.typography.labelSmall) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Play Mode & Filters
                Text("Play order & filters", style = MaterialTheme.typography.titleMedium)
                StationPlayStyleGrid(
                    selected = mode,
                    allShowsScope = stationScope == StationScope.ALL_SHOWS,
                    accentColor = palette.accent,
                    accentOnColor = palette.accentOn,
                    onSelect = { mode = it }
                )
                Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Text("Episode length", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StationDurationFilter.entries.forEach { df ->
                        FilterChip(
                            selected = durationFilter == df,
                            onClick = { durationFilter = df },
                            label = { Text(df.label) }
                        )
                    }
                }

                Text("Published window", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StationRecencyFilter.entries.forEach { rf ->
                        FilterChip(
                            selected = recencyFilter == rf,
                            onClick = { recencyFilter = rf },
                            label = { Text(rf.label) }
                        )
                    }
                }

                if (recencyFilter != StationRecencyFilter.ANYTIME) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Day starts at", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = formatDayStartHour(dayStartHour),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        OutlinedButton(onClick = { dayStartMenuOpen = true }) {
                            Text(formatDayStartHour(dayStartHour))
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = dayStartMenuOpen,
                            onDismissRequest = { dayStartMenuOpen = false }
                        ) {
                            listOf(0, 4, 17, 21).forEach { hr ->
                                DropdownMenuItem(
                                    text = { Text(formatDayStartHour(hr)) },
                                    onClick = {
                                        dayStartHour = hr
                                        dayStartMenuOpen = false
                                    },
                                    leadingIcon = {
                                        if (dayStartHour == hr) Icon(Icons.Rounded.Check, contentDescription = null)
                                    }
                                )
                            }
                        }
                    }
                }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Downloaded episodes only", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Only play episodes already saved on this phone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = downloadedOnly, onCheckedChange = { downloadedOnly = it })
                }

                if (!downloadedOnly) {
                    Text("Keep ready offline (Wi-Fi pre-warm)", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(null to "Off", 3 to "Top 3", 5 to "Top 5", 10 to "Top 10").forEach { (cnt, lbl) ->
                            FilterChip(
                                selected = keepOfflineCount == cnt,
                                onClick = { keepOfflineCount = cnt },
                                label = { Text(lbl) }
                            )
                        }
                    }
                }

                Text("When fresh episodes finish", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StationFallback.entries.forEach { fb ->
                        val enabled = !(fb == StationFallback.KEEP_PLAYING && recencyFilter != StationRecencyFilter.ANYTIME)
                        FilterChip(
                            selected = fallback == fb,
                            enabled = enabled,
                            onClick = { fallback = fb },
                            label = { Text(fb.label) }
                        )
                    }
                }
                if (fallback == StationFallback.ROLLOVER_STATION) {
                    val otherStations = allStations.filter { it.station.id != initial.id }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        otherStations.forEach { st ->
                            FilterChip(
                                selected = rolloverStationId == st.station.id,
                                onClick = { rolloverStationId = st.station.id },
                                label = { Text(st.station.name) }
                            )
                        }
                    }
                }

                HorizontalDivider()

                // Station Clean Audio & Speed Profile
                Text("Station Clean Audio & speed", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AudioPresetChoice.DEFAULT,
                        AudioPresetChoice.FAMILY,
                        AudioPresetChoice.BALANCED,
                        AudioPresetChoice.ADS_ONLY,
                        AudioPresetChoice.ORIGINAL
                    ).forEach { preset ->
                        FilterChip(
                            selected = audioPreset == preset,
                            onClick = {
                                when (preset) {
                                    AudioPresetChoice.DEFAULT -> {
                                        filterLevel = null; filterExplicit = null; filterReligious = null; adPolicy = null
                                    }
                                    AudioPresetChoice.FAMILY -> {
                                        filterLevel = ProfanityLevel.STRICT.name
                                        filterExplicit = true
                                        filterReligious = true
                                        adPolicy = AdPolicyMode.AUTO_SKIP.name
                                        holdUntilClean = true
                                    }
                                    AudioPresetChoice.BALANCED -> {
                                        filterLevel = ProfanityLevel.STANDARD.name
                                        filterExplicit = false
                                        filterReligious = false
                                        adPolicy = AdPolicyMode.AUTO_SKIP.name
                                    }
                                    AudioPresetChoice.ADS_ONLY -> {
                                        filterLevel = ProfanityLevel.OFF.name
                                        filterExplicit = false
                                        filterReligious = false
                                        adPolicy = AdPolicyMode.AUTO_SKIP.name
                                    }
                                    AudioPresetChoice.ORIGINAL -> {
                                        filterLevel = ProfanityLevel.OFF.name
                                        filterExplicit = false
                                        filterReligious = false
                                        adPolicy = AdPolicyMode.OFF.name
                                    }
                                    AudioPresetChoice.CUSTOM -> Unit
                                }
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Wait until checked", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Never play unchecked audio on this station—skips ahead to ready episodes first",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = holdUntilClean, onCheckedChange = { holdUntilClean = it })
                }

                // Station Speed override (anchored DropdownMenu + clean decimal formatting)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Station playback speed", style = MaterialTheme.typography.labelLarge)
                    Box {
                        OutlinedButton(onClick = { speedMenuOpen = true }) {
                            Text(formatStationSpeed(speed), color = palette.accent)
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = speedMenuOpen,
                            onDismissRequest = { speedMenuOpen = false }
                        ) {
                            listOf(null, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { sp ->
                                DropdownMenuItem(
                                    text = { Text(formatStationSpeed(sp)) },
                                    onClick = {
                                        speed = sp
                                        speedMenuOpen = false
                                    },
                                    leadingIcon = {
                                        if (speed == sp) Icon(Icons.Rounded.Check, contentDescription = null)
                                    }
                                )
                            }
                        }
                    }
                }

                } // end scrollable column

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = name.isNotBlank() &&
                            (stationScope == StationScope.ALL_SHOWS || orderedShows.isNotEmpty()) &&
                            (fallback != StationFallback.ROLLOVER_STATION || !rolloverStationId.isNullOrBlank()),
                        onClick = {
                            val updatedDetails = currentDraftDetails()
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    db.stations().saveStationWithShows(
                                        station = updatedDetails.station,
                                        shows = if (stationScope == StationScope.SELECTED_SHOWS) updatedDetails.shows else emptyList()
                                    )
                                    if (allStations.size > 1 && channelSlotIndex in allStations.indices) {
                                        val reorderedIds = allStations.map { it.station.id }.toMutableList()
                                        reorderedIds.remove(updatedDetails.station.id)
                                        reorderedIds.add(channelSlotIndex.coerceIn(0, reorderedIds.size), updatedDetails.station.id)
                                        reorderedIds.forEachIndexed { idx, stId ->
                                            db.stations().updateSortOrder(stId, idx)
                                        }
                                    }
                                    StationPrewarmScheduler.enqueueAsync(context, onlyStationId = updatedDetails.station.id)
                                }
                                onSaved(updatedDetails.station)
                            }
                        }
                    ) {
                        Text("Save changes")
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showIconPicker) {
        ScannerIconPickerSheet(
            selectedIconId = iconId,
            accentColor = palette.accent,
            containerColor = palette.container,
            onSelect = { iconId = it },
            onDismiss = { showIconPicker = false }
        )
    }

    if (showCustomColorDialog) {
        CustomStationColorDialog(
            initialHex = accentHex,
            onApply = {
                accentHex = it
                showCustomColorDialog = false
            },
            onDismiss = { showCustomColorDialog = false }
        )
    }

    if (showShowPickerDialog) {
        StationShowPickerDialog(
            podcasts = podcasts,
            folders = gridState.folders,
            currentlySelectedOrigins = orderedShows.map { it.origin },
            onApplyOrigins = { nextOrigins, linkedFolderId ->
                sourceFolderId = linkedFolderId
                val prevByOrigin = orderedShows.associateBy { it.origin }
                orderedShows.clear()
                nextOrigins.distinct().forEachIndexed { idx, origin ->
                    val prev = prevByOrigin[origin]
                    orderedShows.add(
                        StationShowModel(
                            stationId = initial.id,
                            origin = origin,
                            priorityRank = idx,
                            orderingOverride = prev?.orderingOverride ?: ShowOrderingOverride.AUTO.dbValue,
                            serializedPacing = prev?.serializedPacing ?: SerializedPacing.ONE_PER_CYCLE.dbValue
                        )
                    )
                }
                showShowPickerDialog = false
            },
            onDismiss = { showShowPickerDialog = false }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete \"${initial.name}\"?") },
            text = { Text("Your podcasts and episode progress stay untouched—only this Scanner station is removed.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                db.stations().deleteStationAndCleanup(initial.id)
                            }
                            onDeleted(initial.id)
                        }
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StationPlayStyleGrid(
    selected: StationMode,
    allShowsScope: Boolean,
    accentColor: Color,
    accentOnColor: Color,
    onSelect: (StationMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            StationMode.MY_ORDER to StationMode.NEWEST_FIRST,
            StationMode.SHORTEST_FIRST to StationMode.CATCH_UP
        ).forEach { (left, right) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(left, right).forEach { m ->
                    val enabled = !(allShowsScope && m == StationMode.MY_ORDER)
                    val isSelected = selected == m
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isSelected -> accentColor
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled) { onSelect(m) }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = m.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = when {
                                    isSelected -> accentOnColor
                                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LiveLineupPreviewCard(
    title: String,
    countText: String,
    durationText: String,
    cadenceInsight: String? = null,
    items: List<app.hushpod.scanner.StationLineupItem>,
    accentColor: Color,
    containerColor: Color,
    collapsible: Boolean = true,
    initialExpanded: Boolean = false,
    onResetFilters: (() -> Unit)? = null
) {
    var expanded by remember(initialExpanded) { mutableStateOf(initialExpanded) }
    val showBody = !collapsible || expanded
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor.copy(alpha = 0.72f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (collapsible) Modifier.clickable { expanded = !expanded } else Modifier),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = accentColor
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "$countText ep · $durationText",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (collapsible) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (expanded) "Hide preview" else "Show preview",
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (!cadenceInsight.isNullOrBlank()) {
                Text(
                    text = cadenceInsight,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = showBody) {
                if (items.isEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "No matching unplayed episodes right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (onResetFilters != null) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = CircleShape,
                                color = accentColor.copy(alpha = 0.18f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onResetFilters)
                            ) {
                                Text(
                                    text = "Reset filters",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 168.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(items, key = { _, it -> it.bundle.episode.id }) { idx, item ->
                            val isDownloaded = item.bundle.download?.state == app.hushpod.api.db.model.PodcastEpisodeDownloadState.DOWNLOADED.value
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accentColor
                                )
                                ShimmerAsyncImage(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(6.dp)),
                                    model = item.bundle.episode.imageUrl ?: item.podcast.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    targetSizePx = 84
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = item.bundle.episode.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val isSerial = item.showType == ResolvedShowType.SERIAL
                                    val subLine = buildString {
                                        if (isSerial) append("Serial · ")
                                        append(item.podcast.fetchTitle())
                                        append(" · ")
                                        append(formatListeningSecondsShort(item.adjustedRemainingSec))
                                    }
                                    Text(
                                        text = subLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isDownloaded) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Downloaded",
                                        tint = accentColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StationShowPickerDialog(
    podcasts: List<PodcastModel>,
    folders: List<PodcastFolder>,
    currentlySelectedOrigins: List<String>,
    onApplyOrigins: (List<String>, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val selected = remember { mutableStateListOf<String>().apply { addAll(currentlySelectedOrigins) } }
    var searchQuery by remember { mutableStateOf("") }
    var filterFolderId by remember { mutableStateOf<String?>(null) }
    var linkedFolderId by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val displayedPodcasts = remember(podcasts, filterFolderId, folders, searchQuery) {
        val folder = folders.firstOrNull { it.id == filterFolderId }
        val pool = if (folder == null) podcasts else {
            val set = folder.origins.toSet()
            podcasts.filter { it.origin in set }
        }
        if (searchQuery.isBlank()) pool
        else pool.filter { it.fetchTitle().contains(searchQuery, ignoreCase = true) }
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Choose shows (${selected.size})", style = MaterialTheme.typography.titleLarge)
                Button(onClick = { onApplyOrigins(selected.toList(), linkedFolderId) }) {
                    Text("Apply")
                }
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text("Search podcasts…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (folders.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = filterFolderId == null,
                        onClick = { filterFolderId = null },
                        label = { Text("All") }
                    )
                    folders.forEach { f ->
                        FilterChip(
                            selected = filterFolderId == f.id,
                            onClick = { filterFolderId = f.id },
                            label = { Text(f.name) }
                        )
                    }
                }
                filterFolderId?.let { fId ->
                    val folder = folders.firstOrNull { it.id == fId }
                    if (folder != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    // Non-destructive folder copy: adds shows without auto-linking
                                    folder.origins.forEach { orig -> if (orig !in selected) selected.add(orig) }
                                    linkedFolderId = null
                                }
                            ) {
                                Text("Copy ${folder.origins.size} from \"${folder.name}\"")
                            }
                            TextButton(
                                onClick = {
                                    selected.clear()
                                    selected.addAll(folder.origins)
                                    linkedFolderId = folder.id
                                }
                            ) {
                                Text("Link folder")
                            }
                        }
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 380.dp)
            ) {
                gridItems(displayedPodcasts, key = { it.origin }) { pod ->
                    val checked = pod.origin in selected
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.clickable {
                            linkedFolderId = null
                            if (checked) selected.remove(pod.origin) else selected.add(pod.origin)
                        }
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box {
                                ShimmerAsyncImage(
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)),
                                    model = pod.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    targetSizePx = 128
                                )
                                if (checked) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(18.dp)
                                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                                    )
                                }
                            }
                            Text(
                                text = pod.fetchTitle(),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
internal fun CustomStationColorDialog(
    initialHex: String,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var rawHex by remember { mutableStateOf(ScannerPalette.normalizeHex(initialHex)) }
    val derived = remember(rawHex) { ScannerPalette.derive(rawHex) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom station color") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScannerPalette.EXTENDED_HEX_SWATCHES.forEach { hex ->
                        val sw = ScannerPalette.derive(hex)
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(sw.accent)
                                .border(
                                    width = if (rawHex.equals(hex, ignoreCase = true)) 2.5.dp else 1.dp,
                                    color = if (rawHex.equals(hex, ignoreCase = true)) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { rawHex = hex }
                        )
                    }
                }
                OutlinedTextField(
                    value = rawHex,
                    onValueChange = { rawHex = it },
                    label = { Text("Hex (#RRGGBB)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = derived.container,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, derived.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Tonal preview", color = derived.accent, fontWeight = FontWeight.SemiBold)
                        Surface(shape = CircleShape, color = derived.accent) {
                            Text(
                                text = derived.accentHex,
                                color = derived.accentOn,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(derived.accentHex) }) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Station Share Modal: shareable `https://hushpod.app/s#<payload>` link + `.hushstation.json` file export,
 * automatically stripping private/tokenized feeds.
 */
@Composable
fun StationShareSheet(
    details: StationWithDetails,
    db: AppDatabase,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var exported by remember { mutableStateOf<ExportedStationResult?>(null) }

    LaunchedEffect(details) {
        exported = withContext(Dispatchers.IO) {
            val allPods = db.podcasts().allSync()
            StationPortabilityManager.exportStation(
                details = details,
                podcastsByOrigin = allPods.associateBy { it.origin },
                allSubscribedPodcasts = allPods
            )
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        val result = exported
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Share \"${details.station.name}\"",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            if (result == null) {
                CircularProgressIndicator()
            } else {
                Text(
                    text = "${result.payload.shows.size} public show${if (result.payload.shows.size == 1) "" else "s"} · Open .hushstation.json & instant link",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (result.strippedPrivateFeedCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "${result.strippedPrivateFeedCount} private/member feed${if (result.strippedPrivateFeedCount == 1) " was" else "s were"} excluded to protect your personal feed tokens.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "${details.station.name} — Scanner by HushPod")
                            putExtra(Intent.EXTRA_TEXT, "Tune into my \"${details.station.name}\" station on HushPod:\n${result.shareUrl}")
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share station link"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share station link")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("HushPod Station Link", result.shareUrl))
                            Toast.makeText(context, "Copied station link", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy link")
                    }

                    val shareScope = rememberCoroutineScope()
                    OutlinedButton(
                        onClick = {
                            shareScope.launch {
                                val uri = withContext(Dispatchers.IO) {
                                    val exportDir = ExportManager.getExportDirectory(context).apply { mkdirs() }
                                    val safeSlug = details.station.name
                                        .lowercase(Locale.ROOT)
                                        .replace(Regex("[^a-z0-9]+"), "-")
                                        .trim('-')
                                        .ifBlank { "station" }
                                    val file = File(exportDir, "$safeSlug.hushstation.json")
                                    file.writeText(result.prettyJson)
                                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Export .hushstation.json"))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Export .json")
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Station Import Sheet for `https://hushpod.app/s#<payload>`, `hushpod://station#<payload>`,
 * and `.hushstation.json` files. Matches existing subscriptions by `<podcast:guid>` then normalized feed URL,
 * and subscribes selected missing shows in one tap!
 */
@Composable
fun StationImportSheet(
    payload: HushStationSharePayload,
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    onImported: (StationModel) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = remember(payload.accentColor) { ScannerPalette.derive(payload.accentColor) }

    var matchedShows by remember { mutableStateOf<List<app.hushpod.scanner.MatchedImportShow>>(emptyList()) }
    val subscribeToggleByUrl = remember { mutableStateMapOf<String, Boolean>() }
    var importing by remember { mutableStateOf(false) }
    var duplicateExists by remember { mutableStateOf(false) }
    var failedFeeds by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(payload) {
        val (matches, hasDup) = withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            val subscribedPods = db.podcasts().allSync().filter { it.origin in subOrigins }
            val m = StationPortabilityManager.matchImportedShows(payload.shows, subscribedPods)
            val normName = payload.name.trim().lowercase(Locale.ROOT)
            val dup = db.stations().getActiveStationsSync().any { it.station.name.trim().lowercase(Locale.ROOT) == normName }
            m to dup
        }
        matchedShows = matches
        duplicateExists = hasDup
        subscribeToggleByUrl.clear()
        matches.forEach { m ->
            if (m.matchedPodcast == null && m.dto.feedUrl.isNotBlank()) {
                subscribeToggleByUrl[m.dto.feedUrl] = true
            }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!importing) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.container)
                        .border(1.5.dp, palette.accent, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ScannerIcons.resolve(payload.iconId),
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = payload.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    val modeLabel = StationMode.fromDb(payload.mode).label
                    val speedStr = payload.audioProfile?.speed?.let { " · ${it}×" }.orEmpty()
                    Text(
                        text = "Shared Scanner station · $modeLabel$speedStr",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (matchedShows.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(matchedShows) { _, item ->
                        val existing = item.matchedPodcast
                        val feedUrl = item.dto.feedUrl
                        val shouldSub = existing != null || (subscribeToggleByUrl[feedUrl] == true)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = shouldSub,
                                    enabled = existing == null && !importing,
                                    onCheckedChange = { subscribeToggleByUrl[feedUrl] = it }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = existing?.fetchTitle() ?: item.dto.title.ifBlank { feedUrl },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (existing != null) "Already in your library" else "Will subscribe & add",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (existing != null) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (failedFeeds.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Some feeds failed to subscribe:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        failedFeeds.forEach { feed ->
                            Text(
                                text = "• $feed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(enabled = !importing, onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = !importing,
                    onClick = {
                        importing = true
                        failedFeeds = emptyList()
                        scope.launch {
                            val (created, failures) = withContext(Dispatchers.IO) {
                                val manager = PodcastManager(db)
                                val resolvedOrigins = ArrayList<String>()
                                val matchedDtosByOrigin = HashMap<String, app.hushpod.scanner.HushStationShowDto>()
                                val failList = ArrayList<String>()
                                for (m in matchedShows) {
                                    if (m.matchedPodcast != null) {
                                        resolvedOrigins += m.matchedPodcast.origin
                                        matchedDtosByOrigin[m.matchedPodcast.origin] = m.dto
                                    } else if (subscribeToggleByUrl[m.dto.feedUrl] == true && m.dto.feedUrl.isNotBlank()) {
                                        val ok = runCatching { manager.addPodcast(m.dto.feedUrl, null) }.isSuccess
                                        if (ok) {
                                            val added = db.podcasts().getSync(m.dto.feedUrl)
                                                ?: db.podcasts().allSync().firstOrNull {
                                                    it.origin.equals(m.dto.feedUrl, ignoreCase = true) ||
                                                        it.feedUrl.equals(m.dto.feedUrl, ignoreCase = true)
                                                }
                                            val resolvedOrigin = added?.origin ?: m.dto.feedUrl
                                            resolvedOrigins += resolvedOrigin
                                            matchedDtosByOrigin[resolvedOrigin] = m.dto
                                        } else {
                                            failList += m.dto.title.ifBlank { m.dto.feedUrl }
                                        }
                                    }
                                }
                                val sortOrder = db.stations().nextSortOrder()
                                val (st, shows) = StationPortabilityManager.toStationEntities(
                                    payload = payload,
                                    resolvedOriginsInOrder = resolvedOrigins,
                                    sortOrder = sortOrder,
                                    matchedDtosByOrigin = matchedDtosByOrigin
                                )
                                db.stations().saveStationWithShows(st, shows)
                                StationPrewarmScheduler.enqueueAsync(context, onlyStationId = st.id)
                                st to failList
                            }
                            importing = false
                            if (failures.isNotEmpty()) {
                                failedFeeds = failures
                            }
                            onImported(created)
                        }
                    }
                ) {
                    if (importing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (duplicateExists) "Duplicate" else "Add station")
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
