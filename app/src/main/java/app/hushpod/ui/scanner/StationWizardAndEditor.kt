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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.StationPortabilityManager
import app.hushpod.scanner.StationPrewarmScheduler
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.dialog.ShimmerAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private enum class AudioPresetChoice(val label: String) {
    DEFAULT("Use default"),
    FAMILY("Family-friendly"),
    BALANCED("Balanced"),
    ADS_ONLY("Ads only"),
    ORIGINAL("Original audio"),
    CUSTOM("Custom")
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
    onStationCreated: (StationModel) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var podcasts by remember { mutableStateOf<List<PodcastModel>>(emptyList()) }
    var episodesByOrigin by remember { mutableStateOf<Map<String, List<PodcastEpisodeBundle>>>(emptyMap()) }
    val gridState by PodcastGridOrganization.state.collectAsState()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            val pods = db.podcasts().allSync().filter { it.origin in subOrigins }
            val epMap = HashMap<String, List<PodcastEpisodeBundle>>(pods.size)
            for (p in pods) {
                epMap[p.origin] = db.podcastEpisodes().get(p.origin, limit = 30, offset = 0)
            }
            podcasts = pods
            episodesByOrigin = epMap
        }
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
    var filterLevel by remember { mutableStateOf<String?>(null) }
    var filterExplicit by remember { mutableStateOf<Boolean?>(null) }
    var filterReligious by remember { mutableStateOf<Boolean?>(null) }
    var adPolicy by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf<Float?>(null) }
    var holdUntilClean by remember { mutableStateOf(false) }
    var downloadedOnly by remember { mutableStateOf(false) }
    var keepOfflineCount by remember { mutableStateOf<Int?>(5) }
    var sourceFolderId by remember { mutableStateOf(initialFolder?.id) }

    val selectedOrigins = remember {
        mutableStateListOf<String>().apply {
            initialFolder?.origins?.let { addAll(it) }
        }
    }
    var showIconPicker by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val palette = remember(accentHex) { ScannerPalette.derive(accentHex) }

    val previewLineup = remember(
        name, iconId, accentHex, stationScope, mode, durationFilter, downloadedOnly,
        selectedOrigins.toList(), podcasts, episodesByOrigin
    ) {
        val draftStation = StationModel(
            id = "preview",
            name = name.ifBlank { "New Station" },
            iconId = iconId,
            accentColor = accentHex,
            scope = stationScope.dbValue,
            mode = mode.dbValue,
            durationFilter = durationFilter.dbValue,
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
            continuationLimit = 3
        )
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        SheetOverscroll {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (step) {
                            1 -> "New station · Pick a starting point"
                            2 -> "New station · Shows & play order"
                            else -> "New station · Name & look"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "$step / 3",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when (step) {
                    1 -> {
                        Text(
                            text = "Start with a smart preset or build from a folder.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StationSelectionEngine.STARTER_TEMPLATES.forEach { tpl ->
                            val tplPal = ScannerPalette.derive(tpl.accentColor)
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val (built, shows) = tpl.build(podcasts, episodesByOrigin, 0)
                                        name = built.name
                                        iconId = built.iconId
                                        accentHex = built.accentColor
                                        stationScope = built.scopeEnum
                                        mode = built.modeEnum
                                        durationFilter = built.durationFilterEnum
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
                                        step = 2
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(tplPal.container)
                                            .border(1.dp, tplPal.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = ScannerIcons.resolve(tpl.iconId),
                                            contentDescription = null,
                                            tint = tplPal.accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(tpl.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            tpl.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (gridState.folders.isNotEmpty()) {
                            Text(
                                text = "From a Home folder (stays synced one-way)",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                gridState.folders.forEach { folder ->
                                    FilterChip(
                                        selected = sourceFolderId == folder.id,
                                        onClick = {
                                            name = folder.name
                                            sourceFolderId = folder.id
                                            accentHex = ScannerPalette.PRESETS[folder.colorIndex.mod(ScannerPalette.PRESETS.size)].accentHex
                                            stationScope = StationScope.SELECTED_SHOWS
                                            selectedOrigins.clear()
                                            selectedOrigins.addAll(folder.origins)
                                            step = 2
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text("${folder.name} (${folder.origins.size})") }
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                name = ""
                                sourceFolderId = null
                                stationScope = StationScope.SELECTED_SHOWS
                                selectedOrigins.clear()
                                step = 2
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Start from scratch")
                        }
                    }

                    2 -> {
                        Text("Play order", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StationMode.entries.forEach { m ->
                                FilterChip(
                                    selected = mode == m,
                                    onClick = { mode = m },
                                    label = { Text(m.label) }
                                )
                            }
                        }
                        Text(
                            text = mode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = stationScope == StationScope.SELECTED_SHOWS,
                                onClick = { stationScope = StationScope.SELECTED_SHOWS },
                                label = { Text("Selected shows (${selectedOrigins.size})") }
                            )
                            FilterChip(
                                selected = stationScope == StationScope.ALL_SHOWS,
                                onClick = {
                                    stationScope = StationScope.ALL_SHOWS
                                    sourceFolderId = null
                                },
                                label = { Text("All subscribed shows (${podcasts.size})") }
                            )
                        }

                        if (stationScope == StationScope.SELECTED_SHOWS) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 140.dp, max = 260.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(podcasts, key = { it.origin }) { pod ->
                                    val checked = pod.origin in selectedOrigins
                                    val rank = selectedOrigins.indexOf(pod.origin)
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (checked) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                        else MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                sourceFolderId = null
                                                if (checked) selectedOrigins.remove(pod.origin)
                                                else selectedOrigins.add(pod.origin)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = {
                                                    sourceFolderId = null
                                                    if (it) {
                                                        if (!checked) selectedOrigins.add(pod.origin)
                                                    } else {
                                                        selectedOrigins.remove(pod.origin)
                                                    }
                                                }
                                            )
                                            Spacer(Modifier.width(8.dp))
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
                                            Text(
                                                text = pod.fetchTitle(),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (checked && mode == StationMode.MY_ORDER) {
                                                Text(
                                                    text = "#${rank + 1}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(onClick = { step = 1 }) { Text("Back") }
                            Button(
                                enabled = stationScope == StationScope.ALL_SHOWS || selectedOrigins.isNotEmpty(),
                                onClick = { step = 3 }
                            ) {
                                Text("Next")
                            }
                        }
                    }

                    3 -> {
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
                            title = "Live lineup preview",
                            countText = previewLineup.countBadgeText,
                            durationText = formatListeningSecondsShort(previewLineup.totalPrimaryAdjustedSec),
                            items = previewLineup.primaryItems.take(3),
                            accentColor = palette.accent,
                            containerColor = palette.container
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { step = 2 }) { Text("Back") }
                            Button(
                                enabled = !saving && (stationScope == StationScope.ALL_SHOWS || selectedOrigins.isNotEmpty()),
                                onClick = {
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
                                            runCatching {
                                                StationPrewarmScheduler.prewarmAllStationsIfEligible(
                                                    context = context,
                                                    db = db,
                                                    settingsRepository = settingsRepository,
                                                    onlyStationId = id
                                                )
                                            }
                                            st
                                        }
                                        saving = false
                                        onStationCreated(created)
                                    }
                                }
                            ) {
                                if (saving) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Create station")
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
        withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            val pods = db.podcasts().allSync().filter { it.origin in subOrigins }
            val epMap = HashMap<String, List<PodcastEpisodeBundle>>(pods.size)
            for (p in pods) {
                epMap[p.origin] = db.podcastEpisodes().get(p.origin, limit = 30, offset = 0)
            }
            podcasts = pods
            episodesByOrigin = epMap
        }
    }

    val podcastsByOrigin = remember(podcasts) { podcasts.associateBy { it.origin } }
    val palette = remember(accentHex) { ScannerPalette.derive(accentHex) }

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

    val previewLineup = remember(
        name, iconId, accentHex, stationScope, mode, durationFilter, recencyFilter, dayStartHour,
        downloadedOnly, fallback, speed, orderedShows.toList(), podcasts, episodesByOrigin
    ) {
        StationSelectionEngine.buildLineup(
            details = currentDraftDetails(),
            subscribedPodcasts = podcasts,
            episodesByOrigin = episodesByOrigin,
            continuationLimit = 3
        )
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Edit station",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onShare(currentDraftDetails()) }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share station")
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

                // Sticky-top Live Lineup Preview
                LiveLineupPreviewCard(
                    title = "Live lineup preview",
                    countText = previewLineup.countBadgeText,
                    durationText = formatListeningSecondsShort(previewLineup.totalPrimaryAdjustedSec),
                    items = previewLineup.primaryItems.take(3),
                    accentColor = palette.accent,
                    containerColor = palette.container
                )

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
                    Text(
                        text = "Synced one-way from \"$linkedName\" — editing shows here unlinks the folder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.accent
                    )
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

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        orderedShows.forEachIndexed { idx, showModel ->
                            val pod = podcastsByOrigin[showModel.origin] ?: return@forEachIndexed
                            val isSerial = pod.itunesType.equals("serial", ignoreCase = true) ||
                                pod.showTypeOverrideEnum() == app.hushpod.api.db.model.PodcastShowTypeOverride.SERIAL
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                                        Text(
                                            text = pod.fetchTitle(),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            enabled = idx > 0,
                                            onClick = {
                                                sourceFolderId = null
                                                val item = orderedShows.removeAt(idx)
                                                orderedShows.add(idx - 1, item)
                                            }
                                        ) {
                                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            enabled = idx < orderedShows.lastIndex,
                                            onClick = {
                                                sourceFolderId = null
                                                val item = orderedShows.removeAt(idx)
                                                orderedShows.add(idx + 1, item)
                                            }
                                        ) {
                                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp))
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

                HorizontalDivider()

                // Play Mode & Filters
                Text("Play order & filters", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StationMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { mode = m },
                            label = { Text(m.label) }
                        )
                    }
                }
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Radio day starts at", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (dayStartHour == 0) "Midnight (12:00 AM)" else "$dayStartHour:00 AM",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "12a", 4 to "4a", 6 to "6a").forEach { (hr, lbl) ->
                            FilterChip(
                                selected = dayStartHour == hr,
                                onClick = { dayStartHour = hr },
                                label = { Text(lbl) }
                            )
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

                // Station Speed override
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Station playback speed", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = speed?.let { String.format(Locale.US, "%.2f×", it).replace(".00×", ".0×").replace("0×", "×") } ?: "Use default",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.accent
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(null to "Use default", 1.0f to "1.0×", 1.2f to "1.2×", 1.5f to "1.5×", 1.8f to "1.8×", 2.0f to "2.0×").forEach { (sp, lbl) ->
                            FilterChip(
                                selected = speed == sp,
                                onClick = { speed = sp },
                                label = { Text(lbl) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val updatedDetails = currentDraftDetails()
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    db.stations().saveStationWithShows(
                                        station = updatedDetails.station,
                                        shows = if (stationScope == StationScope.SELECTED_SHOWS) updatedDetails.shows else emptyList()
                                    )
                                    runCatching {
                                        StationPrewarmScheduler.prewarmAllStationsIfEligible(
                                            context = context,
                                            db = db,
                                            settingsRepository = settingsRepository,
                                            onlyStationId = updatedDetails.station.id
                                        )
                                    }
                                }
                                onSaved(updatedDetails.station)
                            }
                        }
                    ) {
                        Text("Save changes")
                    }
                }
                Spacer(Modifier.height(14.dp))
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
internal fun LiveLineupPreviewCard(
    title: String,
    countText: String,
    durationText: String,
    items: List<app.hushpod.scanner.StationLineupItem>,
    accentColor: Color,
    containerColor: Color
) {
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = accentColor
                )
                Text(
                    text = "$countText ep · $durationText",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (items.isEmpty()) {
                Text(
                    text = "No matching unplayed episodes right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                items.forEachIndexed { idx, item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${idx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = accentColor
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.bundle.episode.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${item.podcast.fetchTitle()} · ${formatListeningSecondsShort(item.adjustedRemainingSec)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun StationShowPickerDialog(
    podcasts: List<PodcastModel>,
    folders: List<PodcastFolder>,
    currentlySelectedOrigins: List<String>,
    onApplyOrigins: (List<String>, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val selected = remember { mutableStateListOf<String>().apply { addAll(currentlySelectedOrigins) } }
    var filterFolderId by remember { mutableStateOf<String?>(null) }
    var linkedFolderId by remember { mutableStateOf<String?>(null) }

    val displayedPodcasts = remember(podcasts, filterFolderId, folders) {
        val folder = folders.firstOrNull { it.id == filterFolderId }
        if (folder == null) podcasts else {
            val set = folder.origins.toSet()
            podcasts.filter { it.origin in set }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose shows (${selected.size})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            TextButton(
                                onClick = {
                                    selected.clear()
                                    selected.addAll(folder.origins)
                                    linkedFolderId = folder.id
                                }
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Use & link all ${folder.origins.size} from \"${folder.name}\"")
                            }
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                ) {
                    items(displayedPodcasts, key = { it.origin }) { pod ->
                        val checked = pod.origin in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    linkedFolderId = null
                                    if (checked) selected.remove(pod.origin) else selected.add(pod.origin)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    linkedFolderId = null
                                    if (it) {
                                        if (!checked) selected.add(pod.origin)
                                    } else {
                                        selected.remove(pod.origin)
                                    }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = pod.fetchTitle(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApplyOrigins(selected.toList(), linkedFolderId) }) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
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

                    OutlinedButton(
                        onClick = {
                            val exportDir = ExportManager.getExportDirectory(context).apply { mkdirs() }
                            val safeSlug = details.station.name
                                .lowercase(Locale.ROOT)
                                .replace(Regex("[^a-z0-9]+"), "-")
                                .trim('-')
                                .ifBlank { "station" }
                            val file = File(exportDir, "$safeSlug.hushstation.json")
                            file.writeText(result.prettyJson)
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Export .hushstation.json"))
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

    LaunchedEffect(payload) {
        val matches = withContext(Dispatchers.IO) {
            val pods = db.podcasts().allSync()
            StationPortabilityManager.matchImportedShows(payload.shows, pods)
        }
        matchedShows = matches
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
                        scope.launch {
                            val created = withContext(Dispatchers.IO) {
                                val manager = PodcastManager(db)
                                val resolvedOrigins = ArrayList<String>()
                                for (m in matchedShows) {
                                    if (m.matchedPodcast != null) {
                                        resolvedOrigins += m.matchedPodcast.origin
                                    } else if (subscribeToggleByUrl[m.dto.feedUrl] == true && m.dto.feedUrl.isNotBlank()) {
                                        val ok = runCatching { manager.addPodcast(m.dto.feedUrl, null) }.isSuccess
                                        if (ok) {
                                            val added = db.podcasts().getSync(m.dto.feedUrl)
                                                ?: db.podcasts().allSync().firstOrNull {
                                                    it.origin.equals(m.dto.feedUrl, ignoreCase = true) ||
                                                        it.feedUrl.equals(m.dto.feedUrl, ignoreCase = true)
                                                }
                                            resolvedOrigins += (added?.origin ?: m.dto.feedUrl)
                                        }
                                    }
                                }
                                val sortOrder = db.stations().nextSortOrder()
                                val (st, shows) = StationPortabilityManager.toStationEntities(
                                    payload = payload,
                                    resolvedOriginsInOrder = resolvedOrigins,
                                    sortOrder = sortOrder
                                )
                                db.stations().saveStationWithShows(st, shows)
                                runCatching {
                                    StationPrewarmScheduler.prewarmAllStationsIfEligible(
                                        context = context,
                                        db = db,
                                        settingsRepository = settingsRepository,
                                        onlyStationId = st.id
                                    )
                                }
                                st
                            }
                            importing = false
                            onImported(created)
                        }
                    }
                ) {
                    if (importing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Add station")
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
