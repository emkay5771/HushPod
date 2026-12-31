@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class
)

package app.hushpod.ui.scanner

import androidx.compose.runtime.snapshotFlow
import app.hushpod.local.isLocal
import app.hushpod.ui.local.TurnOnBleepingButton
import app.hushpod.ui.local.localStationCueText
import app.hushpod.ui.local.rememberBleepedOrigins
import app.hushpod.ui.share.ShareCardFiles
import app.hushpod.ui.share.StationCardPreview
import app.hushpod.ui.share.StationCardState
import app.hushpod.ui.share.drawStationCard
import app.hushpod.ui.share.stationCardContent
import app.hushpod.ui.theme.expressiveMenuShape
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import app.hushpod.PodcastFolder
import app.hushpod.PodcastGridOrganization
import app.hushpod.R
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
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.manager.ExportManager
import app.hushpod.manager.PodcastManager
import app.hushpod.scanner.AudioPolicyResolver
import app.hushpod.scanner.ExportedStationResult
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.scanner.PlaybackOrchestrator
import app.hushpod.scanner.ResolvedShowType
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.TonalStationPalette
import app.hushpod.scanner.ShowCadence
import app.hushpod.scanner.StarterStationTemplate
import app.hushpod.scanner.ShowTypeClassifier
import app.hushpod.scanner.StationLineupItem
import app.hushpod.scanner.StationLineupResult
import app.hushpod.scanner.StationPortabilityManager
import app.hushpod.scanner.StationPrewarmScheduler
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.scanner.pubDateMs
import app.hushpod.scanner.releasedAtMs
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.theme.AppMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File
import java.util.Locale
import java.util.UUID

/** Speed menu row: the station's own speed, or "Use default (1.5×)" when it follows the global speed. */
@Composable
private fun stationSpeedLabel(speed: Float?, globalSpeed: Float? = null): String {
    if (speed == null || speed <= 0f) {
        return if (globalSpeed != null && globalSpeed > 0f) {
            stringResource(R.string.station_editor_speed_use_default_value, AudioPolicyResolver.formatSpeed(globalSpeed))
        } else {
            stringResource(R.string.station_editor_speed_use_default)
        }
    }
    return AudioPolicyResolver.formatSpeed(speed)
}

/** "Midnight", or the hour in the phone's own clock format ("4:00 AM" / "04:00"). */
@Composable
private fun dayStartHourLabel(hour: Int): String {
    if (hour == 0) return stringResource(R.string.station_editor_day_start_midnight)
    val context = LocalContext.current
    return remember(hour, context) {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, 0)
        }
        android.text.format.DateFormat.getTimeFormat(context).format(cal.time)
    }
}

private val DAY_START_HOURS = listOf(0, 4, 17, 21)

/** Debounce for the lineup preview: a drag swaps the order many times a second; build once it settles. */
private const val PREVIEW_DEBOUNCE_MS = 150L

private const val WIZARD_STEPS = 4

/** The Wizard's side margins. */
private val WIZARD_SIDE_PADDING = 20.dp

/** Lays this out [by] wider on each side, past its parent's side margins, so it runs to the screen edges. */
private fun Modifier.bleedHorizontally(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = (by * 2).roundToPx()
    val wide = if (constraints.hasBoundedWidth) {
        constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra)
    } else {
        constraints
    }
    val placeable = measurable.measure(wide)
    layout((placeable.width - extra).coerceAtLeast(0), placeable.height) { placeable.place(-extra / 2, 0) }
}

private enum class AudioPresetChoice(@StringRes val labelRes: Int, @StringRes val summaryRes: Int) {
    DEFAULT(R.string.station_editor_preset_default, R.string.station_editor_preset_default_summary),
    FAMILY(R.string.station_editor_preset_family, R.string.station_editor_preset_family_summary),
    BALANCED(R.string.station_editor_preset_balanced, R.string.station_editor_preset_balanced_summary),
    ADS_ONLY(R.string.station_editor_preset_ads_only, R.string.station_editor_preset_ads_only_summary),
    ORIGINAL(R.string.station_editor_preset_original, R.string.station_editor_preset_original_summary),
    CUSTOM(R.string.station_editor_preset_custom, R.string.station_editor_preset_custom_summary)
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

// The station enums' translated labels (labelRes / descriptionRes) live in ScannerLabels.kt.

/** The station name a starter template creates, localized; null for an unknown template. */
@StringRes
private fun starterTemplateNameRes(templateId: String): Int? = when (templateId) {
    "morning_commute" -> R.string.station_editor_template_morning_commute
    "afternoon_commute" -> R.string.station_editor_template_afternoon_commute
    "quick_listens" -> R.string.station_editor_template_quick_listens
    "family_carpool" -> R.string.station_editor_template_family_carpool
    "offline_ready" -> R.string.station_editor_template_offline_ready
    else -> null
}

/** The starter's tile label on step 1 (Quick Listens also names its length limit). */
@StringRes
internal fun starterTemplateTileRes(templateId: String): Int? =
    if (templateId == "quick_listens") R.string.station_editor_template_quick_listens_tile else starterTemplateNameRes(templateId)

@StringRes
private fun wizardStepNameRes(step: Int): Int = when (step) {
    1 -> R.string.station_editor_step_shows
    2 -> R.string.station_editor_step_play_order
    3 -> R.string.station_editor_step_episodes_and_sound
    else -> R.string.station_editor_step_name_and_look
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

/** Localized [formatListeningSecondsShort] for this file's UI. */
@Composable
private fun listeningTimeShort(totalSec: Int): String {
    if (totalSec <= 0) return stringResource(R.string.station_editor_duration_minutes, 0)
    val totalMin = ((totalSec + 59) / 60).coerceAtLeast(1)
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> stringResource(R.string.station_editor_duration_hours_minutes, h, m)
        h > 0 -> stringResource(R.string.station_editor_duration_hours, h)
        else -> stringResource(R.string.station_editor_duration_minutes, m)
    }
}

/** "12 episodes" (or "13+ episodes" when paged) for the lineup preview header. */
@Composable
private fun lineupCountLabel(lineup: StationLineupResult?): String {
    val badge = lineup?.countBadgeText ?: "0"
    val isPlus = badge.endsWith("+")
    val count = badge.removeSuffix("+").toIntOrNull() ?: 0
    val base = pluralStringResource(R.plurals.station_editor_preview_episode_count, count, count)
    return if (isPlus) base.replaceFirst(count.toString(), "${count}+") else base
}

private val SPEED_PRESETS = listOf(null, 1.0f, 1.2f, 1.25f, 1.5f, 1.75f, 2.0f)

private fun computeDisplayedOrigins(
    manualOrigins: List<String>,
    mode: StationMode,
    previewLineup: StationLineupResult?
): Pair<List<String>, Map<String, StationLineupItem>> {
    val nextItemByOrigin = LinkedHashMap<String, StationLineupItem>()
    if (previewLineup != null) {
        for (item in previewLineup.primaryItems) {
            nextItemByOrigin.putIfAbsent(item.podcast.origin, item)
        }
        for (item in previewLineup.continuationItems) {
            nextItemByOrigin.putIfAbsent(item.podcast.origin, item)
        }
    }
    if (mode == StationMode.MY_ORDER || previewLineup == null) {
        return manualOrigins to nextItemByOrigin
    }
    val rankInLineup = HashMap<String, Int>(nextItemByOrigin.size)
    previewLineup.primaryItems.forEach { item ->
        if (item.podcast.origin !in rankInLineup) {
            rankInLineup[item.podcast.origin] = rankInLineup.size
        }
    }
    previewLineup.continuationItems.forEach { item ->
        if (item.podcast.origin !in rankInLineup) {
            rankInLineup[item.podcast.origin] = rankInLineup.size + 10_000
        }
    }
    val manualIndex = manualOrigins.withIndex().associate { (i, o) -> o to i }
    val sorted = manualOrigins.sortedWith(
        compareBy<String> { rankInLineup[it] ?: Int.MAX_VALUE }
            .thenBy { manualIndex[it] ?: Int.MAX_VALUE }
    )
    return sorted to nextItemByOrigin
}

@Composable
private fun nextEpisodeCue(item: StationLineupItem?, moreTomorrow: Boolean): String {
    if (item == null) {
        return stringResource(if (moreTomorrow) R.string.lineup_empty_station_title else R.string.station_editor_cue_caught_up)
    }
    val age = releaseAgeLabel(item.bundle.episode.releasedAtMs)
    val dur = listeningTimeShort(item.adjustedRemainingSec)
    val parts = buildList {
        if (age.isNotEmpty()) add(age)
        if (item.adjustedRemainingSec > 0) add(dur)
    }
    return if (parts.isEmpty()) {
        stringResource(R.string.station_editor_cue_next_ready)
    } else {
        stringResource(R.string.station_editor_cue_next, parts.joinToString(" · "))
    }
}

/**
 * Per-show cadence label + resolved show type, computed once per show and reused until that show's
 * episodes (or the show itself) change. Reordering never recomputes: `classify` and
 * `showCadence` are too slow to re-run for every show on each drag swap.
 */
private class ShowCadenceCache {
    private class Entry(
        val podcast: PodcastModel,
        val episodes: List<PodcastEpisodeBundle>?,
        val value: Pair<ShowCadence, ResolvedShowType>
    )

    private val entries = HashMap<String, Entry>()

    fun get(podcast: PodcastModel, episodes: List<PodcastEpisodeBundle>?): Pair<ShowCadence, ResolvedShowType> {
        val cached = entries[podcast.origin]
        if (cached != null && cached.podcast === podcast && cached.episodes === episodes) return cached.value
        val eps = episodes.orEmpty().map { it.episode }
        val value = ShowTypeClassifier.showCadence(podcast, eps) to
            ShowTypeClassifier.classify(podcast, eps).type
        entries[podcast.origin] = Entry(podcast, episodes, value)
        return value
    }
}

/**
 * "Day starts at" with its dropdown. Shown while the recency is Today or the day start isn't midnight:
 * "Today" and "Skipped until tomorrow" both reset at this hour.
 */
@Composable
private fun DayStartControl(
    hour: Int,
    onSelect: (Int) -> Unit,
    labelStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(stringResource(R.string.station_editor_day_starts_at), style = labelStyle)
            Text(
                text = stringResource(R.string.station_editor_day_starts_at_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box {
            OutlinedButton(
                onClick = { menuOpen = true },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    dayStartHourLabel(hour),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                )
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(
                shape = expressiveMenuShape,
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false }
            ) {
                DAY_START_HOURS.forEach { hr ->
                    DropdownMenuItem(
                        text = { Text(dayStartHourLabel(hr)) },
                        onClick = {
                            onSelect(hr)
                            menuOpen = false
                        },
                        leadingIcon = {
                            if (hour == hr) Icon(Icons.Rounded.Check, contentDescription = null)
                        }
                    )
                }
            }
        }
    }
}

/**
 * The Wizard's create footer: Back (or Cancel) on the start side, Create and "Create & play" on the end
 * side, in one row while all three fit at their natural one-line width. When they don't (a narrow phone,
 * a long translation, a large font), "Create & play" takes a full-width row of its own on top, with Back
 * and Create beneath it. Decided by measuring the buttons, not by guessing from the screen width.
 */
@Composable
private fun WizardCreateFooter(
    back: @Composable () -> Unit,
    create: @Composable () -> Unit,
    createAndPlay: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Layout(
        contents = listOf(back, create, createAndPlay),
        modifier = modifier
    ) { (backSlot, createSlot, playSlot), constraints ->
        val gap = 8.dp.roundToPx()
        val backItem = backSlot.single()
        val createItem = createSlot.single()
        val playItem = playSlot.single()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val backWidth = backItem.maxIntrinsicWidth(Constraints.Infinity)
        val createWidth = createItem.maxIntrinsicWidth(Constraints.Infinity)
        val playWidth = playItem.maxIntrinsicWidth(Constraints.Infinity)
        val fitsOneRow = !constraints.hasBoundedWidth ||
            backWidth + gap + createWidth + gap + playWidth <= constraints.maxWidth

        if (fitsOneRow) {
            val backPlaceable = backItem.measure(loose)
            val createPlaceable = createItem.measure(loose)
            val playPlaceable = playItem.measure(loose)
            val width = if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                backPlaceable.width + gap + createPlaceable.width + gap + playPlaceable.width
            }
            val height = constraints.constrainHeight(
                maxOf(backPlaceable.height, createPlaceable.height, playPlaceable.height)
            )
            layout(width, height) {
                backPlaceable.placeRelative(0, (height - backPlaceable.height) / 2)
                playPlaceable.placeRelative(width - playPlaceable.width, (height - playPlaceable.height) / 2)
                createPlaceable.placeRelative(
                    width - playPlaceable.width - gap - createPlaceable.width,
                    (height - createPlaceable.height) / 2
                )
            }
        } else {
            val width = constraints.maxWidth
            val playPlaceable = playItem.measure(loose.copy(minWidth = width, maxWidth = width))
            // Back and Create share the row below; past half each they ellipsize instead of wrapping.
            val bottomRow = if (backWidth + gap + createWidth <= width) {
                loose
            } else {
                loose.copy(maxWidth = ((width - gap) / 2).coerceAtLeast(0))
            }
            val backPlaceable = backItem.measure(bottomRow)
            val createPlaceable = createItem.measure(bottomRow)
            val bottomHeight = maxOf(backPlaceable.height, createPlaceable.height)
            val height = constraints.constrainHeight(playPlaceable.height + gap + bottomHeight)
            layout(width, height) {
                playPlaceable.placeRelative(0, 0)
                val rowTop = playPlaceable.height + gap
                backPlaceable.placeRelative(0, rowTop + (bottomHeight - backPlaceable.height) / 2)
                createPlaceable.placeRelative(
                    width - createPlaceable.width,
                    rowTop + (bottomHeight - createPlaceable.height) / 2
                )
            }
        }
    }
}

/** The fields a station sheet saves, compared with how the sheet opened to tell whether anything changed. */
private data class StationDraftSnapshot(
    val name: String,
    val iconId: String,
    val accentHex: String,
    val scope: StationScope,
    val mode: StationMode,
    val durationFilter: StationDurationFilter,
    val recencyFilter: StationRecencyFilter,
    val dayStartHour: Int,
    val fallback: StationFallback,
    val rolloverStationId: String?,
    val downloadedOnly: Boolean,
    val keepOfflineCount: Int?,
    val filterLevel: String?,
    val filterExplicit: Boolean?,
    val filterReligious: Boolean?,
    val adPolicy: String?,
    val speed: Float?,
    val holdUntilClean: Boolean,
    val sourceFolderId: String?,
    // In order; priorityRank zeroed (the order is the list's).
    val shows: List<StationShowModel>
)

/** "Discard changes?" state for a station sheet that holds unsaved edits. */
@Stable
private class DiscardGuard {
    var prompting by mutableStateOf(false)

    // Set by Discard: from then on the sheet may close.
    var discarding by mutableStateOf(false)
        private set

    fun discard(scope: CoroutineScope, sheetState: SheetState, onDismiss: () -> Unit) {
        prompting = false
        discarding = true
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }
}

/**
 * Sheet state that refuses to hide (swipe down, scrim tap) while [dirty], and asks through [guard]
 * instead. Back skips this check, so each sheet also asks from its own BackHandler. Save and Create
 * close by leaving composition, so they never ask.
 */
@Composable
private fun rememberDiscardGuardedSheetState(dirty: Boolean, guard: DiscardGuard): SheetState {
    val dirtyNow by rememberUpdatedState(dirty)
    // Remembered once: the sheet state is re-created whenever this lambda changes.
    val confirmValueChange = remember(guard) {
        { target: SheetValue ->
            if (target == SheetValue.Hidden && dirtyNow && !guard.discarding) {
                guard.prompting = true
                false
            } else {
                true
            }
        }
    }
    return rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = confirmValueChange)
}

@Composable
private fun DiscardChangesDialog(onKeepEditing: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.station_editor_discard_changes_title)) },
        confirmButton = {
            TextButton(
                onClick = onDiscard,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("discard_changes_confirm")
            ) {
                Text(stringResource(R.string.station_editor_discard_changes_discard))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onKeepEditing,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("discard_changes_keep_editing")
            ) {
                Text(stringResource(R.string.station_editor_discard_changes_keep_editing))
            }
        }
    )
}

/**
 * A setting with a title, a muted description line and a trailing Switch. The whole row is the one
 * toggle target, so TalkBack stops once and reads title, description and state together (a clickable
 * row plus a Switch with its own handler made it stop twice, the first time with no state).
 */
@Composable
private fun StationSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    titleStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    descriptionStyle: TextStyle = MaterialTheme.typography.bodySmall
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = titleStyle)
            Text(description, style = descriptionStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // No handler of its own (the row toggles); keeps the 48dp footprint it had with one.
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.minimumInteractiveComponentSize()
        )
    }
}

/**
 * New Station Wizard, one question per step:
 * Step 1: Shows (a quick starter, a folder, or picked shows)
 * Step 2: Play order (play style, show order, what plays when the fresh episodes run out)
 * Step 3: Episodes & sound (length, age, offline; Clean Audio, "Wait until checked", speed)
 * Step 4: Name & look
 * The lineup preview is pinned above the buttons once shows are picked. "All settings" shows every
 * section on one scrolling page in the Editor's order (same content, same Create buttons).
 *
 * [initialTemplateId]: a [StationSelectionEngine.STARTER_TEMPLATES] id applied once the shows load, exactly
 * as if it were tapped on step 1; the user reviews the picked shows and creates it through the normal flow.
 */
@Composable
fun NewStationWizardSheet(
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    initialFolder: PodcastFolder? = null,
    initialTemplateId: String? = null,
    onStationCreated: (StationModel, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var podcasts by remember { mutableStateOf<List<PodcastModel>>(emptyList()) }
    var podcastsLoaded by remember { mutableStateOf(false) }
    var episodesByOrigin by remember { mutableStateOf<Map<String, List<PodcastEpisodeBundle>>>(emptyMap()) }
    var recentEpisodesByOrigin by remember { mutableStateOf<Map<String, List<PodcastEpisodeBundle>>>(emptyMap()) }
    var heardAtByOrigin by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val bleepedOrigins = rememberBleepedOrigins()
    val gridState by PodcastGridOrganization.state.collectAsState()

    val globalSpeed by settingsRepository.behavior.playerPlaybackSpeed.collectAsState(initial = 1.0f)
    // Reorder ticks follow the Scanner's own haptics switch, like the dial and the reorder-stations sheet.
    val hapticsEnabled by settingsRepository.scanner.hapticsEnabled.collectAsState(initial = true)
    val globalWordMuting by settingsRepository.hushCast.wordMutingEnabled.collectAsState(initial = true)
    val globalAdPolicy by settingsRepository.hushCast.adPolicyMode.collectAsState(initial = AdPolicyMode.AUTO_SKIP)
    val globalFilters by remember(context) { HushCastPrefs.filterSettingsFlow(context) }
        .collectAsState(initial = remember(context) { HushCastPrefs.getFilterSettings(context) })
    val allPrefs by settingsRepository.dataStore.data.collectAsState(initial = null)

    LaunchedEffect(Unit) {
        heardAtByOrigin = withContext(Dispatchers.IO) { PlaybackOrchestrator.loadHeardAtByOrigin(db) }
        val pods = withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            db.podcasts().allSync().filter { it.origin in subOrigins }
        }
        podcasts = pods
        podcastsLoaded = true
    }

    val firstStep = if (initialFolder != null) 2 else 1
    var step by remember { mutableIntStateOf(firstStep) }
    // "All settings": every section on one scrolling page instead of the 3 steps.
    var allSettings by remember { mutableStateOf(false) }
    var selectedTemplateId by remember { mutableStateOf<String?>(null) }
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
    // A new station's day starts at midnight ("Today" = since midnight); 4 AM etc. are opt-in.
    var dayStartHour by remember { mutableIntStateOf(0) }
    // Like the starters: once the fresh episodes run out, older unplayed ones follow.
    var fallback by remember { mutableStateOf(StationFallback.KEEP_PLAYING) }
    var rolloverStationId by remember { mutableStateOf<String?>(null) }
    var filterLevel by remember { mutableStateOf<String?>(null) }
    var filterExplicit by remember { mutableStateOf<Boolean?>(null) }
    var filterReligious by remember { mutableStateOf<Boolean?>(null) }
    var adPolicy by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf<Float?>(null) }
    var holdUntilClean by remember { mutableStateOf(false) }
    var downloadedOnly by remember { mutableStateOf(false) }
    var keepOfflineCount by remember { mutableStateOf<Int?>(5) }
    var sourceFolderId by remember { mutableStateOf(initialFolder?.id) }

    var showSearchQuery by remember { mutableStateOf("") }
    // What "Clear" removed, so the same button can offer Undo until the selection changes again.
    var clearedSelection by remember { mutableStateOf<ClearedShowSelection?>(null) }
    var showFolderFilterId by remember { mutableStateOf<String?>(null) }
    // "Another station" picks from these.
    val otherStations by remember(db) { db.stations().observeActiveStations() }
        .collectAsState(initial = emptyList())

    val selectedOrigins = remember {
        mutableStateListOf<String>().apply {
            initialFolder?.origins?.let { addAll(it) }
        }
    }
    // Set when a drag/move switched a sorted play style to My order: the order and style it replaced,
    // so the switch can be undone instead of silently overwriting the user's own order.
    var wizardOrderUndo by remember { mutableStateOf<Pair<StationMode, List<String>>?>(null) }
    // Any manual reorder: unlink the folder/template (the station now has its own order) and remember
    // what a sorted-mode drag replaced.
    val applyWizardOrder: (List<String>) -> Unit = { newOrder ->
        if (mode != StationMode.MY_ORDER) {
            wizardOrderUndo = mode to selectedOrigins.toList()
        }
        selectedOrigins.clear()
        selectedOrigins.addAll(newOrder)
        sourceFolderId = null
        selectedTemplateId = null
        mode = StationMode.MY_ORDER
    }
    var showIconPicker by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    // Localized station names for the starters (read during composition so they follow the locale).
    val templateNames = StationSelectionEngine.STARTER_TEMPLATES.associate { tpl ->
        tpl.id to starterTemplateNameRes(tpl.id)?.let { stringResource(it) }
    }
    // What the Wizard would create, compared against how it opened to tell whether anything was entered.
    fun currentWizardDraft() = StationDraftSnapshot(
        name = name,
        iconId = iconId,
        accentHex = accentHex,
        scope = stationScope,
        mode = mode,
        durationFilter = durationFilter,
        recencyFilter = recencyFilter,
        dayStartHour = dayStartHour,
        fallback = fallback,
        rolloverStationId = rolloverStationId,
        downloadedOnly = downloadedOnly,
        keepOfflineCount = keepOfflineCount,
        filterLevel = filterLevel,
        filterExplicit = filterExplicit,
        filterReligious = filterReligious,
        adPolicy = adPolicy,
        speed = speed,
        holdUntilClean = holdUntilClean,
        sourceFolderId = sourceFolderId,
        shows = selectedOrigins.map { StationShowModel(stationId = "", origin = it, priorityRank = 0) }
    )
    fun wizardStation(
        id: String,
        sortOrder: Int,
        defaultName: String,
        now: Long = System.currentTimeMillis()
    ) = StationWithDetails(
        station = StationModel(
            id = id,
            name = name.trim().ifBlank { defaultName },
            iconId = iconId,
            accentColor = accentHex,
            sortOrder = sortOrder,
            scope = stationScope.dbValue,
            mode = mode.dbValue,
            durationFilter = durationFilter.dbValue,
            recencyFilter = recencyFilter.dbValue,
            dayStartHour = dayStartHour,
            fallback = fallback.dbValue,
            rolloverStationId = if (fallback == StationFallback.ROLLOVER_STATION) rolloverStationId else null,
            downloadedOnly = downloadedOnly,
            keepOfflineCount = keepOfflineCount,
            filterLevel = filterLevel,
            filterExplicit = filterExplicit,
            filterReligious = filterReligious,
            adPolicy = adPolicy,
            speed = speed,
            holdUntilClean = holdUntilClean,
            sourceFolderId = sourceFolderId,
            createdAt = now,
            updatedAt = now
        ),
        shows = if (stationScope == StationScope.SELECTED_SHOWS) {
            selectedOrigins.distinct().mapIndexed { idx, origin ->
                StationShowModel(stationId = id, origin = origin, priorityRank = idx)
            }
        } else {
            emptyList()
        }
    )
    val openedDraft = remember { currentWizardDraft() }
    // Set once a starter passed in by the caller has filled the Wizard: that pre-filled state is the
    // baseline, so closing it untouched doesn't ask to discard anything.
    var templateBaseline by remember { mutableStateOf<StationDraftSnapshot?>(null) }

    // A starter tapped (or passed in) while the shows' episodes still load; its tile shows a spinner.
    var loadingTemplateId by remember { mutableStateOf<String?>(null) }
    var templateJob by remember { mutableStateOf<Job?>(null) }
    // What the Wizard held before a starter filled it: tapping the selected starter again puts it back.
    var beforeStarter by remember { mutableStateOf<StationDraftSnapshot?>(null) }
    fun restoreWizardDraft(d: StationDraftSnapshot) {
        clearedSelection = null
        name = d.name
        iconId = d.iconId
        accentHex = d.accentHex
        stationScope = d.scope
        mode = d.mode
        durationFilter = d.durationFilter
        recencyFilter = d.recencyFilter
        dayStartHour = d.dayStartHour
        fallback = d.fallback
        rolloverStationId = d.rolloverStationId
        downloadedOnly = d.downloadedOnly
        keepOfflineCount = d.keepOfflineCount
        filterLevel = d.filterLevel
        filterExplicit = d.filterExplicit
        filterReligious = d.filterReligious
        adPolicy = d.adPolicy
        speed = d.speed
        holdUntilClean = d.holdUntilClean
        sourceFolderId = d.sourceFolderId
        selectedOrigins.clear()
        selectedOrigins.addAll(d.shows.map { it.origin })
    }
    val clearTemplate: () -> Unit = {
        templateJob?.cancel()
        loadingTemplateId = null
        selectedTemplateId = null
        wizardOrderUndo = null
        beforeStarter?.let { restoreWizardDraft(it) }
        beforeStarter = null
    }
    // Same as tapping a quick starter on step 1. The starters pick shows by their recent episodes
    // (release days, lengths, morning drops), but the episode maps only hold the picked shows, so
    // every show's recent episodes are loaded first, off the main thread.
    val applyTemplate: (StarterStationTemplate, Boolean) -> Unit = { tpl, asBaseline ->
        templateJob?.cancel()
        loadingTemplateId = null
        // Switching starters keeps what was there before the first one.
        if (selectedTemplateId == null) beforeStarter = currentWizardDraft()
        selectedTemplateId = tpl.id
        clearedSelection = null
        templateJob = scope.launch {
            try {
                val pods = podcasts
                val missing = pods.map { it.origin }.filter { it !in recentEpisodesByOrigin }.distinct()
                if (missing.isNotEmpty()) {
                    loadingTemplateId = tpl.id
                    val fetched = withContext(Dispatchers.IO) {
                        val grouped = HashMap<String, List<PodcastEpisodeBundle>>(missing.size)
                        for (origin in missing) grouped[origin] = emptyList()
                        PlaybackOrchestrator.loadRecentEpisodesByOriginBatched(db, missing, perOriginLimit = 18)
                            .forEach { (k, v) -> grouped[k] = v }
                        grouped
                    }
                    recentEpisodesByOrigin = recentEpisodesByOrigin + fetched
                }
                val episodes = recentEpisodesByOrigin
                val (built, shows) = withContext(Dispatchers.Default) { tpl.build(pods, episodes, 0) }
                // Picking shows or a folder meanwhile clears the starter: the user's own pick wins.
                if (selectedTemplateId != tpl.id) return@launch
                name = templateNames[tpl.id] ?: built.name
                iconId = built.iconId
                accentHex = built.accentColor
                stationScope = built.scopeEnum
                mode = built.modeEnum
                durationFilter = built.durationFilterEnum
                recencyFilter = built.recencyFilterEnum
                dayStartHour = built.dayStartHour
                fallback = built.fallbackEnum
                rolloverStationId = null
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
                if (asBaseline) templateBaseline = currentWizardDraft()
            } finally {
                if (loadingTemplateId == tpl.id) loadingTemplateId = null
            }
        }
    }
    var initialTemplateHandled by remember { mutableStateOf(initialTemplateId == null) }
    LaunchedEffect(podcastsLoaded) {
        if (podcastsLoaded && !initialTemplateHandled) {
            initialTemplateHandled = true
            StationSelectionEngine.STARTER_TEMPLATES.firstOrNull { it.id == initialTemplateId }?.let { tpl ->
                applyTemplate(tpl, true)
            }
        }
    }

    val palette = ScannerPalette.deriveForTheme(accentHex)
    val wizardPreset = remember(filterLevel, filterExplicit, filterReligious, adPolicy) {
        detectAudioPreset(filterLevel, filterExplicit, filterReligious, adPolicy)
    }

    LaunchedEffect(stationScope) {
        if (stationScope == StationScope.ALL_SHOWS && mode == StationMode.MY_ORDER) {
            mode = StationMode.NEWEST_FIRST
        }
    }
    LaunchedEffect(recencyFilter) {
        if (recencyFilter != StationRecencyFilter.ANYTIME && fallback == StationFallback.KEEP_PLAYING) {
            fallback = StationFallback.STOP
        }
    }

    // Which shows are picked, ignoring their order: what only depends on the picked shows keys on this,
    // so reordering never reloads or recounts.
    val selectedOriginSet = selectedOrigins.toSet()

    LaunchedEffect(stationScope, selectedOriginSet, podcasts) {
        val needed = if (stationScope == StationScope.ALL_SHOWS) {
            podcasts.map { it.origin }
        } else {
            selectedOriginSet.toList()
        }
        val missingUnplayed = needed.filter { it !in episodesByOrigin }.distinct()
        val missingRecent = needed.filter { it !in recentEpisodesByOrigin }.distinct()
        if (missingUnplayed.isEmpty() && missingRecent.isEmpty()) return@LaunchedEffect

        val (fetchedUnplayed, fetchedRecent) = withContext(Dispatchers.IO) {
            val unplayed = if (missingUnplayed.isEmpty()) {
                emptyMap()
            } else {
                val grouped = HashMap<String, List<PodcastEpisodeBundle>>(missingUnplayed.size)
                for (origin in missingUnplayed) grouped[origin] = emptyList()
                PlaybackOrchestrator.loadEpisodesByOriginBatched(db, missingUnplayed).forEach { (k, v) ->
                    grouped[k] = v
                }
                grouped
            }
            val recent = if (missingRecent.isEmpty()) {
                emptyMap()
            } else {
                val grouped = HashMap<String, List<PodcastEpisodeBundle>>(missingRecent.size)
                for (origin in missingRecent) grouped[origin] = emptyList()
                PlaybackOrchestrator.loadRecentEpisodesByOriginBatched(db, missingRecent, perOriginLimit = 18)
                    .forEach { (k, v) -> grouped[k] = v }
                grouped
            }
            unplayed to recent
        }
        if (fetchedUnplayed.isNotEmpty()) episodesByOrigin = episodesByOrigin + fetchedUnplayed
        if (fetchedRecent.isNotEmpty()) recentEpisodesByOrigin = recentEpisodesByOrigin + fetchedRecent
    }

    val customizedShowsCount by produceState(
        initialValue = 0,
        stationScope,
        selectedOriginSet,
        podcasts,
        allPrefs
    ) {
        val targetOrigins = if (stationScope == StationScope.ALL_SHOWS) {
            podcasts.map { it.origin }
        } else {
            selectedOriginSet.toList()
        }
        if (targetOrigins.isEmpty()) {
            value = 0
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val adPolicyOrigins = AutoMuteDatabase.getInstance(context).dao()
                .getAllPodcastAdPolicies()
                .mapTo(HashSet()) { it.podcastOrigin }
            val prefsSnap = allPrefs
            targetOrigins.count { origin ->
                val wordOverride = prefsSnap?.get(booleanPreferencesKey("podcast_word_muting_${origin.hashCode()}"))
                val profOverride = HushCastPrefs.getPodcastProfanityLevel(context, origin)
                wordOverride != null || profOverride != null || origin in adPolicyOrigins
            }
        }
    }

    val customSpeedShowsCount = remember(stationScope, selectedOriginSet, podcasts, allPrefs) {
        val prefsSnap = allPrefs ?: return@remember 0
        val targetOrigins = if (stationScope == StationScope.ALL_SHOWS) podcasts.map { it.origin } else selectedOriginSet
        targetOrigins.count { origin ->
            val sp = prefsSnap[floatPreferencesKey("podcast_speed_${origin.hashCode()}")] ?: 0f
            sp > 0f
        }
    }

    val previewLineup by produceState<StationLineupResult?>(
        initialValue = null,
        stationScope,
        mode,
        durationFilter,
        recencyFilter,
        dayStartHour,
        fallback,
        downloadedOnly,
        filterLevel,
        filterExplicit,
        filterReligious,
        adPolicy,
        holdUntilClean,
        speed,
        globalSpeed,
        globalWordMuting,
        globalAdPolicy,
        globalFilters,
        allPrefs,
        selectedOrigins.toList(),
        podcasts,
        episodesByOrigin,
        recentEpisodesByOrigin,
        heardAtByOrigin,
        bleepedOrigins
    ) {
        // Restarts (and cancels this delay) on every key change, so a drag builds the preview once it settles.
        delay(PREVIEW_DEBOUNCE_MS)
        val originsSnapshot = selectedOrigins.toList()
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
            val draftShows = originsSnapshot.mapIndexed { idx, origin ->
                StationShowModel(stationId = "preview", origin = origin, priorityRank = idx)
            }
            val effectiveAd = adPolicy?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() } ?: globalAdPolicy
            val allCandidateBundles = if (stationScope == StationScope.ALL_SHOWS) {
                episodesByOrigin.values.flatten()
            } else {
                val originSet = originsSnapshot.toHashSet()
                episodesByOrigin.filterKeys { it in originSet }.values.flatten()
            }
            val readinessMap = if (
                downloadedOnly ||
                (effectiveAd == AdPolicyMode.AUTO_SKIP && durationFilter != StationDurationFilter.ANY)
            ) {
                PlaybackOrchestrator.computeReadinessMap(
                    context = context,
                    bundles = allCandidateBundles,
                    includeSponsorSavings = effectiveAd == AdPolicyMode.AUTO_SKIP && durationFilter != StationDurationFilter.ANY,
                    checkDiskFiles = downloadedOnly
                )
            } else {
                emptyMap()
            }
            val prefsSnap = allPrefs
            StationSelectionEngine.buildLineup(
                details = StationWithDetails(station = draftStation, shows = draftShows),
                subscribedPodcasts = podcasts,
                episodesByOrigin = episodesByOrigin,
                historyByOrigin = recentEpisodesByOrigin.mapValues { (_, list) -> list.map { it.episode } },
                heardAtSecByOrigin = heardAtByOrigin,
                bleepedOrigins = bleepedOrigins,
                readinessByEpisodeId = readinessMap,
                effectiveSpeedForPodcast = { pod ->
                    speed?.takeIf { it > 0f }
                        ?: prefsSnap?.get(floatPreferencesKey("podcast_speed_${pod.origin.hashCode()}"))?.takeIf { it > 0f }
                        ?: globalSpeed
                },
                continuationLimit = 5
            )
        }
    }

    // ---- Derived state shared by the steps and the "All settings" page ----

    val filteredPods = remember(podcasts, showSearchQuery, showFolderFilterId, gridState.folders) {
        val folderOrigins = showFolderFilterId?.let { id ->
            gridState.folders.firstOrNull { it.id == id }?.origins?.toSet()
        }
        podcasts.filter { pod ->
            (folderOrigins == null || pod.origin in folderOrigins) &&
                (showSearchQuery.isBlank() || pod.fetchTitle().contains(showSearchQuery, ignoreCase = true))
        }
    }
    val chunkedPods = remember(filteredPods) { filteredPods.chunked(3) }
    val podsByOrigin = remember(podcasts) { podcasts.associateBy { it.origin } }
    val (displayedOrigins, nextItemByOrigin) = remember(
        selectedOrigins.toList(),
        mode,
        previewLineup
    ) {
        computeDisplayedOrigins(selectedOrigins.toList(), mode, previewLineup)
    }
    val cadenceCache = remember { ShowCadenceCache() }

    val moveWizardShow: (Any, Any) -> Unit = { fromKey, toKey ->
        val fromOrigin = (fromKey as? String)?.removePrefix("wiz_show_")
        val toOrigin = (toKey as? String)?.removePrefix("wiz_show_")
        if (fromOrigin != null && toOrigin != null) {
            val currentOrder = displayedOrigins
            val fromIdx = currentOrder.indexOf(fromOrigin)
            val toIdx = currentOrder.indexOf(toOrigin)
            if (fromIdx != -1 && toIdx != -1) {
                val mutable = currentOrder.toMutableList()
                mutable.add(toIdx, mutable.removeAt(fromIdx))
                applyWizardOrder(mutable)
                if (hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
            }
        }
    }
    val step2ListState = rememberLazyListState()
    val step2ReorderState = rememberReorderableLazyListState(step2ListState) { from, to ->
        moveWizardShow(from.key, to.key)
    }
    val allSettingsListState = rememberLazyListState()
    val allSettingsReorderState = rememberReorderableLazyListState(allSettingsListState) { from, to ->
        moveWizardShow(from.key, to.key)
    }

    val previewTitle = stringResource(R.string.station_editor_preview_title)
    val previewCountLabel = lineupCountLabel(previewLineup)
    val previewDurationLabel = listeningTimeShort(previewLineup?.totalPrimaryAdjustedSec ?: 0)
    val previewFiltersActive = durationFilter != StationDurationFilter.ANY ||
        recencyFilter != StationRecencyFilter.ANYTIME ||
        downloadedOnly
    val resetPreviewFilters: () -> Unit = {
        durationFilter = StationDurationFilter.ANY
        recencyFilter = StationRecencyFilter.ANYTIME
        downloadedOnly = false
    }
    val canCreate = stationScope == StationScope.ALL_SHOWS || selectedOrigins.isNotEmpty()
    val rolloverOk = fallback != StationFallback.ROLLOVER_STATION ||
        otherStations.any { it.station.id == rolloverStationId }
    val wizardDefaultSummary = if (wizardPreset == AudioPresetChoice.DEFAULT) {
        remember(globalWordMuting, globalFilters, globalAdPolicy, customizedShowsCount) {
            AudioPolicyResolver.summarizeDefaultAudioPolicy(
                globalWordMuting = globalWordMuting,
                globalFilters = globalFilters,
                globalAdPolicy = globalAdPolicy,
                customizedShowsCount = customizedShowsCount
            )
        }.displayText()
    } else {
        ""
    }
    val applyWizardPreset: (AudioPresetChoice) -> Unit = { preset ->
        audioPresetValues(preset)?.let { v ->
            filterLevel = v.filterLevel
            filterExplicit = v.filterExplicit
            filterReligious = v.filterReligious
            adPolicy = v.adPolicy
            v.holdUntilClean?.let { holdUntilClean = it }
        }
    }

    // ---- Step content as list sections: the steps and the "All settings" page reuse the same items ----

    // asPage: a Wizard step (its question as the heading); otherwise a section of the "All settings" page.
    val showsSection: LazyListScope.(Boolean) -> Unit = { asPage ->
        item(key = "step1_head") {
            // Bottom/top padding keep the old 12dp gap around the 8dp-spaced grid.
            Column(
                modifier = Modifier.padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (asPage) {
                    WizardStepHeader(
                        step = 1,
                        accent = palette.accentText,
                        title = stringResource(R.string.station_editor_wizard_step1_title),
                        subtitle = stringResource(R.string.station_editor_wizard_step1_subtitle)
                    )
                } else {
                    StationSectionTitle(stringResource(R.string.station_editor_shows))
                }

                Text(
                    text = stringResource(R.string.station_editor_quick_starters),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Runs to the screen edges, so the next starter peeks in and shows that the row scrolls (within the
                // side margins, two starters could end exactly at the edge and hide the other three).
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = WIZARD_SIDE_PADDING),
                    modifier = Modifier.bleedHorizontally(WIZARD_SIDE_PADDING)
                ) {
                    items(StationSelectionEngine.STARTER_TEMPLATES, key = { it.id }) { tpl ->
                        val tplPal = ScannerPalette.deriveForTheme(tpl.accentColor)
                        val isSelected = selectedTemplateId == tpl.id
                        ToggleButton(
                            checked = isSelected,
                            // Tapping the selected starter again clears it.
                            onCheckedChange = { if (isSelected) clearTemplate() else applyTemplate(tpl, false) },
                            colors = ToggleButtonDefaults.colors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                checkedContainerColor = tplPal.container,
                                checkedContentColor = tplPal.accentText
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            if (loadingTemplateId == tpl.id) {
                                LoadingIndicator(modifier = Modifier.size(18.dp))
                            } else {
                                Icon(
                                    imageVector = ScannerIcons.resolve(tpl.iconId),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = starterTemplateTileRes(tpl.id)?.let { stringResource(it) } ?: tpl.name,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                HorizontalDivider()

                // Wraps instead of squeezing: in longer languages the two labels don't fit side by side at 360 dp.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = stationScope == StationScope.SELECTED_SHOWS && showFolderFilterId == null,
                        onClick = {
                            stationScope = StationScope.SELECTED_SHOWS
                            showFolderFilterId = null
                        },
                        label = { Text(stringResource(R.string.station_editor_scope_selected_shows, selectedOrigins.size), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                    FilterChip(
                        selected = stationScope == StationScope.ALL_SHOWS,
                        onClick = {
                            stationScope = StationScope.ALL_SHOWS
                            sourceFolderId = null
                            showFolderFilterId = null
                        },
                        label = { Text(stringResource(R.string.station_editor_scope_all_shows, podcasts.count { !it.isLocal }), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                    if (stationScope == StationScope.SELECTED_SHOWS) {
                        ClearSelectionButton(
                            selectedCount = selectedOrigins.size,
                            undoAvailable = clearedSelection != null && selectedOrigins.isEmpty(),
                            onClear = {
                                clearedSelection = ClearedShowSelection(selectedOrigins.toList(), selectedTemplateId, sourceFolderId)
                                selectedTemplateId = null
                                sourceFolderId = null
                                selectedOrigins.clear()
                            },
                            onUndo = {
                                clearedSelection?.let { c ->
                                    selectedOrigins.addAll(c.origins)
                                    selectedTemplateId = c.templateId
                                    sourceFolderId = c.folderId
                                }
                                clearedSelection = null
                            }
                        )
                    }
                }

                if (gridState.folders.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        gridState.folders.forEach { folder ->
                            val activeFolderFilter = showFolderFilterId == folder.id
                            FilterChip(
                                selected = activeFolderFilter,
                                onClick = {
                                    showFolderFilterId = if (activeFolderFilter) null else folder.id
                                    stationScope = StationScope.SELECTED_SHOWS
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                label = {
                                    Text(stringResource(R.string.station_editor_folder_chip, folder.name, folder.origins.size))
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                    val activeFolder = showFolderFilterId?.let { id ->
                        gridState.folders.firstOrNull { it.id == id }
                    }
                    if (activeFolder != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    selectedTemplateId = null
                                    sourceFolderId = null
                                    clearedSelection = null
                                    activeFolder.origins.forEach { orig ->
                                        if (orig !in selectedOrigins) selectedOrigins.add(orig)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    pluralStringResource(
                                        R.plurals.station_editor_add_folder_shows,
                                        activeFolder.origins.size,
                                        activeFolder.origins.size
                                    )
                                )
                            }
                            TextButton(
                                onClick = {
                                    selectedTemplateId = null
                                    if (name.isBlank()) name = activeFolder.name
                                    sourceFolderId = activeFolder.id
                                    accentHex = ScannerPalette.PRESETS[
                                        activeFolder.colorIndex.mod(ScannerPalette.PRESETS.size)
                                    ].accentHex
                                    clearedSelection = null
                                    selectedOrigins.clear()
                                    selectedOrigins.addAll(activeFolder.origins)
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    if (sourceFolderId == activeFolder.id) {
                                        stringResource(R.string.station_editor_folder_linked, activeFolder.name)
                                    } else {
                                        stringResource(R.string.station_editor_folder_use_and_link)
                                    }
                                )
                            }
                        }
                    }
                }

                if (stationScope == StationScope.SELECTED_SHOWS) {
                    OutlinedTextField(
                        value = showSearchQuery,
                        onValueChange = { showSearchQuery = it },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = clearSearchIcon(showSearchQuery) { showSearchQuery = "" },
                        placeholder = { Text(stringResource(R.string.station_editor_search_shows)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        if (stationScope == StationScope.SELECTED_SHOWS) {
            items(chunkedPods) { rowPods ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowPods.forEach { pod ->
                        val checked = pod.origin in selectedOrigins
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (checked) palette.container else MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    width = if (checked) 1.5.dp else 1.dp,
                                    color = if (checked) palette.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedTemplateId = null
                                    sourceFolderId = null
                                    clearedSelection = null
                                    if (checked) selectedOrigins.remove(pod.origin)
                                    else selectedOrigins.add(pod.origin)
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(Modifier.fillMaxWidth()) {
                                    ShimmerAsyncImage(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(10.dp)),
                                        model = pod.imageUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        targetSizePx = 320
                                    )
                                    if (checked) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = stringResource(R.string.station_editor_selected),
                                            tint = palette.accentTextOn(MaterialTheme.colorScheme.surface),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .size(24.dp)
                                                .background(MaterialTheme.colorScheme.surface, CircleShape)
                                        )
                                    }
                                }
                                Text(
                                    text = pod.fetchTitle(),
                                    style = MaterialTheme.typography.labelMedium,
                                    textAlign = TextAlign.Center,
                                    minLines = 2,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    repeat(3 - rowPods.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

    }

    val playOrderSection: LazyListScope.(ReorderableLazyListState, Boolean) -> Unit = { reorderState, asPage ->
        item(key = "step2_header") {
            if (asPage) {
                WizardStepHeader(
                    step = 2,
                    accent = palette.accentText,
                    title = stringResource(R.string.station_editor_wizard_play_order_title),
                    subtitle = stringResource(R.string.station_editor_wizard_play_order_subtitle)
                )
            } else {
                StationSectionTitle(stringResource(R.string.station_editor_step_play_order))
            }
        }

        item(key = "step2_play_style") {
            PlayStyleSection(
                mode = mode,
                allShowsScope = stationScope == StationScope.ALL_SHOWS,
                palette = palette,
                onSelect = { mode = it; wizardOrderUndo = null }
            )
        }

        if (stationScope == StationScope.SELECTED_SHOWS && displayedOrigins.isNotEmpty()) {
            item(key = "step2_show_order_header") {
                ShowOrderHeader(
                    mode = mode,
                    accentColor = palette.accentText,
                    undoFrom = wizardOrderUndo?.first?.takeIf { mode == StationMode.MY_ORDER },
                    onUndo = {
                        wizardOrderUndo?.let { (prevMode, prevOrder) ->
                            selectedOrigins.clear()
                            selectedOrigins.addAll(prevOrder.filter { it in displayedOrigins } +
                                displayedOrigins.filter { it !in prevOrder })
                            mode = prevMode
                        }
                        wizardOrderUndo = null
                    },
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            itemsIndexed(displayedOrigins, key = { _, origin -> "wiz_show_$origin" }) { idx, origin ->
                val pod = podsByOrigin[origin] ?: return@itemsIndexed
                val (cadence, showType) = cadenceCache.get(
                    pod,
                    recentEpisodesByOrigin[origin] ?: episodesByOrigin[origin]
                )
                val cadenceLabel = if (pod.isLocal) "" else cadence.displayLabel()
                val needsBleeping = pod.isLocal && holdUntilClean && origin !in bleepedOrigins
                val nextCue = if (pod.isLocal) {
                    localStationCueText(
                        item = nextItemByOrigin[origin],
                        waitsForFiltering = needsBleeping,
                        oneADay = true,
                        parts = episodesByOrigin[origin]
                    )
                } else {
                    nextEpisodeCue(nextItemByOrigin[origin], previewLineup?.moreTomorrowOrigins?.contains(origin) == true)
                }
                val title = pod.fetchTitle()
                val moveUpLabel = stringResource(R.string.station_editor_move_up, title)
                val moveDownLabel = stringResource(R.string.station_editor_move_down, title)
                ReorderableItem(reorderState, key = "wiz_show_$origin") { isDragging ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = if (isDragging) 6.dp else 0.dp,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                customActions = buildList {
                                    if (idx > 0) add(CustomAccessibilityAction(moveUpLabel) {
                                        val mutable = displayedOrigins.toMutableList()
                                        mutable.add(idx - 1, mutable.removeAt(idx))
                                        applyWizardOrder(mutable)
                                        true
                                    })
                                    if (idx < displayedOrigins.lastIndex) add(CustomAccessibilityAction(moveDownLabel) {
                                        val mutable = displayedOrigins.toMutableList()
                                        mutable.add(idx + 1, mutable.removeAt(idx))
                                        applyWizardOrder(mutable)
                                        true
                                    })
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .draggableHandle(
                                        onDragStarted = {
                                            haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                        },
                                        onDragStopped = {
                                            haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = stringResource(R.string.station_editor_reorder_show, title),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            ShimmerAsyncImage(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                model = pod.imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                targetSizePx = 160
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val line2 = if (mode == StationMode.MY_ORDER) {
                                    if (cadenceLabel.isNotBlank()) "$cadenceLabel · $nextCue" else nextCue
                                } else {
                                    if (cadenceLabel.isNotBlank()) "$nextCue · $cadenceLabel" else nextCue
                                }
                                Text(
                                    text = line2,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (mode != StationMode.MY_ORDER && nextItemByOrigin[origin] != null) {
                                        palette.accentText
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = if (needsBleeping) 3 else 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (needsBleeping) TurnOnBleepingButton(origin)
                            }
                            IconButton(
                                onClick = {
                                    selectedTemplateId = null
                                    sourceFolderId = null
                                    selectedOrigins.removeAll { it == origin }
                                }
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.station_editor_remove_show, title),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "step2_runs_out") {
            RunsOutSection(
                fallback = fallback,
                recencyFilter = recencyFilter,
                rolloverStationId = rolloverStationId,
                otherStations = otherStations,
                onFallback = { fallback = it },
                onRolloverStation = { rolloverStationId = it }
            )
        }
    }

    val episodesAndSoundSection: LazyListScope.(Boolean) -> Unit = { asPage ->
        item(key = "step3_header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (asPage) {
                    WizardStepHeader(
                        step = 3,
                        accent = palette.accentText,
                        title = stringResource(R.string.station_editor_wizard_episodes_title),
                        subtitle = stringResource(R.string.station_editor_wizard_episodes_subtitle)
                    )
                }
                StationSectionTitle(stringResource(R.string.station_editor_section_episodes), divider = !asPage)
            }
        }
        item(key = "step3_episodes") {
            EpisodesSection(
                durationFilter = durationFilter,
                recencyFilter = recencyFilter,
                dayStartHour = dayStartHour,
                downloadedOnly = downloadedOnly,
                onDurationFilter = { durationFilter = it },
                onRecencyFilter = { recencyFilter = it },
                onDayStartHour = { dayStartHour = it },
                onDownloadedOnly = { downloadedOnly = it },
                keepReady = {
                    KeepReadySection(
                        draft = { wizardStation("draft", sortOrder = Int.MAX_VALUE, defaultName = "", now = 0L) },
                        hours = keepOfflineCount,
                        db = db,
                        settingsRepository = settingsRepository,
                        onHours = { keepOfflineCount = it }
                    )
                }
            )
        }
        item(key = "step3_sound") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StationSectionTitle(stringResource(R.string.station_editor_clean_audio_and_speed))
                SoundSection(
                    preset = wizardPreset,
                    defaultSummary = wizardDefaultSummary,
                    holdUntilClean = holdUntilClean,
                    speed = speed,
                    globalSpeed = globalSpeed,
                    customSpeedShowsCount = customSpeedShowsCount,
                    palette = palette,
                    onPreset = applyWizardPreset,
                    onHoldUntilClean = { holdUntilClean = it },
                    onSpeed = { speed = it }
                )
            }
        }
    }

    val nameAndLookSection: LazyListScope.(Boolean) -> Unit = { asPage ->
        item(key = "step4_identity") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (asPage) {
                    WizardStepHeader(
                        step = 4,
                        accent = palette.accentText,
                        title = stringResource(R.string.station_editor_wizard_step3_title),
                        subtitle = stringResource(R.string.station_editor_wizard_step3_subtitle)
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
                            contentDescription = stringResource(R.string.station_editor_choose_icon),
                            tint = palette.accentText,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.station_editor_station_name)) },
                        placeholder = { Text(stringResource(R.string.station_editor_station_name_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(stringResource(R.string.station_editor_icon), style = MaterialTheme.typography.labelLarge)
                val quickIds = remember(iconId) {
                    val list = ScannerIcons.DEFAULT_QUICK_IDS.toMutableList()
                    if (iconId !in list) list[0] = iconId
                    list
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickIds.forEach { id ->
                        val selected = id.equals(iconId, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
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
                                tint = if (selected) palette.accentText else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .clickable { showIconPicker = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.station_editor_more_icons))
                    }
                }

                Text(stringResource(R.string.station_editor_color), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ScannerPalette.PRESETS.forEach { p ->
                        val selected = p.accentHex.equals(accentHex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { accentHex = p.accentHex },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(p.accent)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape
                                    ),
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
                    }
                    IconButton(
                        onClick = { showCustomColorDialog = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = stringResource(R.string.station_editor_custom_color))
                    }
                }
            }
        }

        // The last step ends with a summary of the earlier choices; each line goes back to its step.
        if (asPage) {
            item(key = "step4_summary") {
                val showsValue = if (stationScope == StationScope.ALL_SHOWS) {
                    stringResource(R.string.station_editor_scope_all_shows, podcasts.count { !it.isLocal })
                } else {
                    val count = pluralStringResource(R.plurals.scanner_settings_show_count, selectedOrigins.size, selectedOrigins.size)
                    val names = selectedOrigins.mapNotNull { podsByOrigin[it]?.fetchTitle() }
                    if (names.isEmpty()) count else count + " · " + names.joinToString(", ")
                }
                val rolloverName = if (fallback == StationFallback.ROLLOVER_STATION) {
                    otherStations.firstOrNull { it.station.id == rolloverStationId }?.station?.name
                } else {
                    null
                }
                val runsOutValue = listOfNotNull(stringResource(fallback.labelRes()), rolloverName).joinToString(" · ")
                val episodesValue = listOfNotNull(
                    stringResource(recencyFilter.labelRes()),
                    stringResource(durationFilter.labelRes()),
                    if (downloadedOnly) stringResource(R.string.station_editor_downloaded_episodes_only) else null
                ).joinToString(" · ")
                val showArtwork = if (stationScope == StationScope.ALL_SHOWS) {
                    podcasts.filterNot { it.isLocal }.map { it.imageUrl }
                } else {
                    selectedOrigins.mapNotNull { podsByOrigin[it]?.imageUrl }
                }
                // What plays first, then next: the preview's opening episodes, by their shows' artwork.
                val playsFirst = previewLineup
                    ?.let { it.primaryItems + it.continuationItems }
                    .orEmpty()
                    .take(SUMMARY_SEQUENCE_ITEMS)
                    .map { it.podcast.imageUrl }
                StationChoicesSummary(
                    name = name.ifBlank { stringResource(R.string.station_editor_wizard_title) },
                    iconId = iconId,
                    showArtwork = showArtwork,
                    showsValue = showsValue,
                    lines = listOf(
                        StationChoiceLine(
                            label = stringResource(R.string.station_editor_step_play_order),
                            value = stringResource(mode.labelRes()),
                            step = 2,
                            icon = mode.summaryIcon(),
                            sequence = playsFirst
                        ),
                        StationChoiceLine(
                            label = stringResource(R.string.station_editor_when_fresh_episodes_finish),
                            value = runsOutValue,
                            step = 2,
                            icon = fallback.summaryIcon()
                        ),
                        StationChoiceLine(
                            label = stringResource(R.string.station_editor_section_episodes),
                            value = episodesValue,
                            step = 3,
                            icon = if (downloadedOnly) Icons.Rounded.DownloadDone else Icons.Rounded.FilterList
                        ),
                        StationChoiceLine(
                            label = stringResource(R.string.station_editor_clean_audio_and_speed),
                            value = stringResource(wizardPreset.labelRes),
                            step = 3,
                            icon = wizardPreset.summaryIcon(),
                            tag = stationSpeedLabel(speed, globalSpeed)
                        )
                    ),
                    palette = palette,
                    onOpenStep = { step = it }
                )
            }
        }
    }

    // Anything picked or typed (or moved past the first step): closing then asks before dropping it.
    val wizardDirty = currentWizardDraft() != (templateBaseline ?: openedDraft) || step > firstStep
    val discardGuard = remember { DiscardGuard() }
    val sheetState = rememberDiscardGuardedSheetState(wizardDirty, discardGuard)

    // Full height (up to just under the status bar, keeping the sheet's rounded top), for room to see the shows'
    // artwork: closes with ✕, Cancel or back, not a swipe.
    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        sheetGesturesEnabled = false,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        // Inside the sheet: it is its own window with its own back dispatcher, so a handler placed
        // outside never sees the gesture and back closed the whole Wizard. Steps back instead (and leaves
        // "All settings" for the steps, keeping everything entered); on the first step, asks before
        // dropping what was entered.
        BackHandler(enabled = allSettings || step > 1 || wizardDirty) {
            when {
                allSettings -> allSettings = false
                step > 1 -> step -= 1
                else -> discardGuard.prompting = true
            }
        }
        SheetOverscroll {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // The space actually left (the keyboard shrinks it), less the status bar and a sliver of the
                // screen behind, so the sheet's rounded top shows.
                val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val maxSheetHeight = (maxHeight - statusBarTop - 12.dp).coerceAtLeast(minOf(320.dp, maxHeight))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(maxSheetHeight)
                        .padding(start = WIZARD_SIDE_PADDING, end = WIZARD_SIDE_PADDING, top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header: title, step counter and the "All settings" shortcut, then the clickable
                    // 3-step progress bar (single navigation in the bottom footer).
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Full screen has no scrim to tap: ✕ closes, asking first if anything was entered.
                            IconButton(
                                onClick = { if (wizardDirty) discardGuard.prompting = true else onDismiss() },
                                modifier = Modifier.offset(x = (-12).dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.station_editor_cancel))
                            }
                            Column(Modifier.weight(1f).offset(x = (-8).dp)) {
                                Text(
                                    text = stringResource(R.string.station_editor_wizard_title),
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                // Each step names itself above its question instead.
                                if (allSettings) {
                                    Text(
                                        text = stringResource(R.string.station_editor_all_settings_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(
                                onClick = { allSettings = !allSettings },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wizard_all_settings_button")
                            ) {
                                Text(
                                    stringResource(
                                        if (allSettings) R.string.station_editor_step_by_step
                                        else R.string.station_editor_all_settings
                                    )
                                )
                            }
                        }
                        if (!allSettings) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                (1..WIZARD_STEPS).forEach { idx ->
                                    val segColor by animateColorAsState(
                                        targetValue = when {
                                            idx < step -> palette.accent.copy(alpha = 0.6f)
                                            idx == step -> palette.accent
                                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                                        label = "wizardSegment"
                                    )
                                    val canOpen = idx <= step || canCreate
                                    val stepDescription = stringResource(
                                        R.string.station_editor_step_a11y,
                                        idx,
                                        WIZARD_STEPS,
                                        stringResource(wizardStepNameRes(idx))
                                    )
                                    // 48dp-tall touch target around the 6dp bar.
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .selectable(
                                                selected = idx == step,
                                                enabled = canOpen,
                                                role = Role.Tab,
                                                onClick = { step = idx }
                                            )
                                            .semantics { contentDescription = stepDescription },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(CircleShape)
                                                .background(segColor)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f, fill = true)
                            .fillMaxWidth()
                    ) {
                        if (allSettings) {
                            // Every section on one page, in the Editor's order: name & look, shows, play order,
                            // episodes, sound.
                            LazyColumn(
                                state = allSettingsListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("wizard_all_settings_page"),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 8.dp)
                            ) {
                                nameAndLookSection(false)
                                showsSection(false)
                                playOrderSection(allSettingsReorderState, false)
                                episodesAndSoundSection(false)
                            }
                        } else {
                            // M3E Shared-axis step transition backed by MaterialTheme.motionScheme
                            val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
                            val sizeSpec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
                            val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                            val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                            AnimatedContent(
                                targetState = step,
                                transitionSpec = {
                                    val dir = if (targetState > initialState) 1 else -1
                                    (slideInHorizontally(spatialSpec) { (it * 0.16f).toInt() * dir } +
                                        fadeIn(fadeInSpec))
                                        .togetherWith(
                                            slideOutHorizontally(spatialSpec) { -(it * 0.16f).toInt() * dir } +
                                                fadeOut(fadeOutSpec)
                                        )
                                        .using(SizeTransform(clip = false) { _, _ -> sizeSpec })
                                },
                                label = "wizardStep",
                                modifier = Modifier.fillMaxSize()
                            ) { currentStep ->
                                when (currentStep) {
                                    // Lazy pages: with a big library the show grid is built as it scrolls into view (an
                                    // eager Column built every tile on open, on each return to step 1 and per keystroke).
                                    1 -> LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        showsSection(true)
                                    }

                                    2 -> LazyColumn(
                                        state = step2ListState,
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        contentPadding = PaddingValues(bottom = 8.dp)
                                    ) {
                                        playOrderSection(step2ReorderState, true)
                                    }

                                    3 -> LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(bottom = 8.dp)
                                    ) {
                                        episodesAndSoundSection(true)
                                    }

                                    else -> LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(bottom = 4.dp)
                                    ) {
                                        nameAndLookSection(true)
                                    }
                                }
                            }
                        }
                    }

                    // The lineup preview, pinned above the buttons on every step once shows are picked and
                    // there is a lineup (or filters emptied it: the card then offers to reset them). Hidden
                    // while the keyboard is up, so the name field keeps its room.
                    val lineupNow = previewLineup
                    AnimatedVisibility(
                        visible = canCreate && lineupNow != null &&
                            (lineupNow.primaryItems.isNotEmpty() || previewFiltersActive) &&
                            !WindowInsets.isImeVisible,
                        enter = AppMotion.expandVerticallyIn(),
                        exit = AppMotion.shrinkVerticallyOut()
                    ) {
                        LiveLineupPreviewCard(
                            title = previewTitle,
                            countText = previewCountLabel,
                            durationText = previewDurationLabel,
                            items = lineupNow?.primaryItems.orEmpty().take(5),
                            moreTomorrow = !lineupNow?.moreTomorrowOrigins.isNullOrEmpty(),
                            accentColor = palette.accentText,
                            containerColor = palette.container,
                            collapsible = true,
                            initialExpanded = false,
                            onResetFilters = if (previewFiltersActive) resetPreviewFilters else null,
                            bodyMaxHeight = minOf(168.dp, maxSheetHeight * 0.28f)
                        )
                    }

                    // Sticky bottom navigation bar: anchored across all the steps
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    val defaultStationName = stringResource(R.string.station_editor_default_station_name)
                    val createStation: (Boolean) -> Unit = { autoPlay ->
                        saving = true
                        scope.launch {
                            val created = withContext(Dispatchers.IO) {
                                val nextOrder = db.stations().nextSortOrder()
                                val id = UUID.randomUUID().toString()
                                val (st, shows) = wizardStation(id, nextOrder, defaultStationName)
                                db.stations().saveStationWithShows(st, shows)
                                if ((keepOfflineCount ?: 0) > 0) {
                                    StationPrewarmScheduler.enqueueAsync(context, now = true)
                                }
                                st
                            }
                            saving = false
                            onStationCreated(created, autoPlay)
                        }
                    }
                    val showBack = !allSettings && step > 1
                    val backOrCancelButton: @Composable () -> Unit = {
                        TextButton(
                            onClick = { if (showBack) step -= 1 else onDismiss() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("wizard_back_cancel_button")
                        ) {
                            Text(
                                stringResource(if (showBack) R.string.station_editor_back else R.string.station_editor_cancel),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!allSettings && step < WIZARD_STEPS) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            backOrCancelButton()
                            Button(
                                enabled = canCreate,
                                onClick = { step += 1 },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wizard_next_button")
                            ) {
                                Text(stringResource(R.string.station_editor_next))
                            }
                        }
                    } else {
                        WizardCreateFooter(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            back = backOrCancelButton,
                            create = {
                                OutlinedButton(
                                    enabled = !saving && canCreate && rolloverOk,
                                    onClick = { createStation(false) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("wizard_create_button")
                                ) {
                                    Text(
                                        stringResource(R.string.station_editor_create),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            createAndPlay = {
                                Button(
                                    enabled = !saving && canCreate && rolloverOk,
                                    onClick = { createStation(true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.accent,
                                        contentColor = palette.accentOn
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("wizard_create_play_button")
                                ) {
                                    if (saving) {
                                        LoadingIndicator(modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        stringResource(R.string.station_editor_create_and_play),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showIconPicker) {
        ScannerIconPickerSheet(
            selectedIconId = iconId,
            accentColor = palette.accentText,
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

    if (discardGuard.prompting) {
        DiscardChangesDialog(
            onKeepEditing = { discardGuard.prompting = false },
            onDiscard = { discardGuard.discard(scope, sheetState, onDismiss) }
        )
    }
}

/**
 * Single-page full Station Editor with sticky Live Lineup Preview, Show Picker, Clean Audio profile,
 * interactive channel slot picker, Share modal trigger, and Delete confirmation.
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
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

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
    // A rollover target must be another live station. While the station list is still loading (empty)
    // nothing can be judged, so the saved value is kept until it arrives.
    fun isLiveRolloverTarget(id: String?): Boolean =
        !id.isNullOrBlank() && id != initial.id && allStations.any { it.station.id == id }
    // A saved "Another station" whose target was deleted (or never set) would silently stop and keep
    // Save disabled: it is treated as, and shown as, Stop.
    val savedRolloverMissing = initial.fallbackEnum == StationFallback.ROLLOVER_STATION &&
        allStations.isNotEmpty() && !isLiveRolloverTarget(initial.rolloverStationId)
    var fallback by remember(initial.id) {
        mutableStateOf(if (savedRolloverMissing) StationFallback.STOP else initial.fallbackEnum)
    }
    var rolloverStationId by remember(initial.id) {
        mutableStateOf(if (savedRolloverMissing) null else initial.rolloverStationId)
    }
    var rolloverChecked by remember(initial.id) { mutableStateOf(allStations.isNotEmpty()) }
    LaunchedEffect(initial.id, allStations.isNotEmpty()) {
        if (!rolloverChecked && allStations.isNotEmpty()) {
            rolloverChecked = true
            if (fallback == StationFallback.ROLLOVER_STATION &&
                rolloverStationId == initial.rolloverStationId &&
                !isLiveRolloverTarget(rolloverStationId)
            ) {
                fallback = StationFallback.STOP
                rolloverStationId = null
            }
        }
    }

    var filterLevel by remember(initial.id) { mutableStateOf(initial.filterLevel) }
    var filterExplicit by remember(initial.id) { mutableStateOf(initial.filterExplicit) }
    var filterReligious by remember(initial.id) { mutableStateOf(initial.filterReligious) }
    var adPolicy by remember(initial.id) { mutableStateOf(initial.adPolicy) }
    var speed by remember(initial.id) { mutableStateOf(initial.speed) }
    var holdUntilClean by remember(initial.id) { mutableStateOf(initial.holdUntilClean) }
    var sourceFolderId by remember(initial.id) { mutableStateOf(initial.sourceFolderId) }
    var advancedRulesExpanded by remember(initial.id) { mutableStateOf(false) }
    // See the Wizard's wizardOrderUndo: what a sorted-mode drag/move replaced.
    var editorOrderUndo by remember(initial.id) { mutableStateOf<Pair<StationMode, List<String>>?>(null) }

    val orderedShows = remember(initial.id) {
        mutableStateListOf<StationShowModel>().apply { addAll(details.orderedShows) }
    }

    var podcasts by remember { mutableStateOf<List<PodcastModel>>(emptyList()) }
    var episodesByOrigin by remember { mutableStateOf<Map<String, List<PodcastEpisodeBundle>>>(emptyMap()) }
    var recentEpisodesByOrigin by remember { mutableStateOf<Map<String, List<PodcastEpisodeBundle>>>(emptyMap()) }
    var heardAtByOrigin by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val bleepedOrigins = rememberBleepedOrigins()
    val gridState by PodcastGridOrganization.state.collectAsState()

    val globalSpeed by settingsRepository.behavior.playerPlaybackSpeed.collectAsState(initial = 1.0f)
    // Reorder ticks follow the Scanner's own haptics switch, like the dial and the reorder-stations sheet.
    val hapticsEnabled by settingsRepository.scanner.hapticsEnabled.collectAsState(initial = true)
    val globalWordMuting by settingsRepository.hushCast.wordMutingEnabled.collectAsState(initial = true)
    val globalAdPolicy by settingsRepository.hushCast.adPolicyMode.collectAsState(initial = AdPolicyMode.AUTO_SKIP)
    val globalFilters by remember(context) { HushCastPrefs.filterSettingsFlow(context) }
        .collectAsState(initial = remember(context) { HushCastPrefs.getFilterSettings(context) })
    val allPrefs by settingsRepository.dataStore.data.collectAsState(initial = null)

    LaunchedEffect(Unit) {
        heardAtByOrigin = withContext(Dispatchers.IO) { PlaybackOrchestrator.loadHeardAtByOrigin(db) }
        val pods = withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            db.podcasts().allSync().filter { it.origin in subOrigins }
        }
        podcasts = pods
    }

    // Which shows are picked, ignoring their order (see the Wizard's selectedOriginSet).
    val orderedOriginSet = orderedShows.mapTo(HashSet()) { it.origin }

    LaunchedEffect(stationScope, orderedOriginSet, podcasts) {
        val needed = if (stationScope == StationScope.ALL_SHOWS) {
            podcasts.map { it.origin }
        } else {
            orderedOriginSet.toList()
        }
        val missingUnplayed = needed.filter { it !in episodesByOrigin }.distinct()
        val missingRecent = needed.filter { it !in recentEpisodesByOrigin }.distinct()
        if (missingUnplayed.isEmpty() && missingRecent.isEmpty()) return@LaunchedEffect

        val (fetchedUnplayed, fetchedRecent) = withContext(Dispatchers.IO) {
            val unplayed = if (missingUnplayed.isEmpty()) {
                emptyMap()
            } else {
                val grouped = HashMap<String, List<PodcastEpisodeBundle>>(missingUnplayed.size)
                for (origin in missingUnplayed) grouped[origin] = emptyList()
                PlaybackOrchestrator.loadEpisodesByOriginBatched(db, missingUnplayed).forEach { (k, v) ->
                    grouped[k] = v
                }
                grouped
            }
            val recent = if (missingRecent.isEmpty()) {
                emptyMap()
            } else {
                val grouped = HashMap<String, List<PodcastEpisodeBundle>>(missingRecent.size)
                for (origin in missingRecent) grouped[origin] = emptyList()
                PlaybackOrchestrator.loadRecentEpisodesByOriginBatched(db, missingRecent, perOriginLimit = 18)
                    .forEach { (k, v) -> grouped[k] = v }
                grouped
            }
            unplayed to recent
        }
        if (fetchedUnplayed.isNotEmpty()) episodesByOrigin = episodesByOrigin + fetchedUnplayed
        if (fetchedRecent.isNotEmpty()) recentEpisodesByOrigin = recentEpisodesByOrigin + fetchedRecent
    }

    val podcastsByOrigin = remember(podcasts) { podcasts.associateBy { it.origin } }
    val palette = ScannerPalette.deriveForTheme(accentHex)

    var showIconPicker by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }
    var showShowPickerDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteDependants by remember { mutableStateOf<List<StationModel>>(emptyList()) }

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

    val customizedShowsCount by produceState(
        initialValue = 0,
        stationScope,
        orderedOriginSet,
        podcasts,
        allPrefs
    ) {
        val targetOrigins = if (stationScope == StationScope.ALL_SHOWS) {
            podcasts.map { it.origin }
        } else {
            orderedOriginSet.toList()
        }
        if (targetOrigins.isEmpty()) {
            value = 0
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val adPolicyOrigins = AutoMuteDatabase.getInstance(context).dao()
                .getAllPodcastAdPolicies()
                .mapTo(HashSet()) { it.podcastOrigin }
            val prefsSnap = allPrefs
            targetOrigins.count { origin ->
                val wordOverride = prefsSnap?.get(booleanPreferencesKey("podcast_word_muting_${origin.hashCode()}"))
                val profOverride = HushCastPrefs.getPodcastProfanityLevel(context, origin)
                wordOverride != null || profOverride != null || origin in adPolicyOrigins
            }
        }
    }

    val customSpeedShowsCount = remember(stationScope, orderedOriginSet, podcasts, allPrefs) {
        val prefsSnap = allPrefs ?: return@remember 0
        val targetOrigins = if (stationScope == StationScope.ALL_SHOWS) podcasts.map { it.origin } else orderedOriginSet
        targetOrigins.count { origin ->
            val sp = prefsSnap[floatPreferencesKey("podcast_speed_${origin.hashCode()}")] ?: 0f
            sp > 0f
        }
    }

    val previewLineup by produceState<StationLineupResult?>(
        initialValue = null,
        stationScope,
        mode,
        durationFilter,
        recencyFilter,
        dayStartHour,
        downloadedOnly,
        fallback,
        filterLevel,
        filterExplicit,
        filterReligious,
        adPolicy,
        holdUntilClean,
        speed,
        globalSpeed,
        globalWordMuting,
        globalAdPolicy,
        globalFilters,
        allPrefs,
        orderedShows.toList(),
        podcasts,
        episodesByOrigin,
        recentEpisodesByOrigin,
        heardAtByOrigin,
        bleepedOrigins
    ) {
        // Restarts (and cancels this delay) on every key change, so a drag builds the preview once it settles.
        delay(PREVIEW_DEBOUNCE_MS)
        val draft = currentDraftDetails()
        value = withContext(Dispatchers.Default) {
            val effectiveAd = adPolicy?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() } ?: globalAdPolicy
            val allCandidateBundles = if (stationScope == StationScope.ALL_SHOWS) {
                episodesByOrigin.values.flatten()
            } else {
                val originSet = orderedShows.mapTo(HashSet()) { it.origin }
                episodesByOrigin.filterKeys { it in originSet }.values.flatten()
            }
            val readinessMap = if (
                downloadedOnly ||
                (effectiveAd == AdPolicyMode.AUTO_SKIP && durationFilter != StationDurationFilter.ANY)
            ) {
                PlaybackOrchestrator.computeReadinessMap(
                    context = context,
                    bundles = allCandidateBundles,
                    includeSponsorSavings = effectiveAd == AdPolicyMode.AUTO_SKIP && durationFilter != StationDurationFilter.ANY,
                    checkDiskFiles = downloadedOnly
                )
            } else {
                emptyMap()
            }
            val prefsSnap = allPrefs
            StationSelectionEngine.buildLineup(
                details = draft,
                subscribedPodcasts = podcasts,
                episodesByOrigin = episodesByOrigin,
                historyByOrigin = recentEpisodesByOrigin.mapValues { (_, list) -> list.map { it.episode } },
                heardAtSecByOrigin = heardAtByOrigin,
                bleepedOrigins = bleepedOrigins,
                readinessByEpisodeId = readinessMap,
                effectiveSpeedForPodcast = { pod ->
                    speed?.takeIf { it > 0f }
                        ?: prefsSnap?.get(floatPreferencesKey("podcast_speed_${pod.origin.hashCode()}"))?.takeIf { it > 0f }
                        ?: globalSpeed
                },
                continuationLimit = 5
            )
        }
    }

    val cadenceInsight = remember(stationScope, orderedOriginSet, podcasts, recentEpisodesByOrigin, episodesByOrigin) {
        val targetPods = if (stationScope == StationScope.ALL_SHOWS) podcasts.filterNot { it.isLocal } else {
            podcasts.filter { it.origin in orderedOriginSet }
        }
        if (targetPods.isEmpty()) null
        else {
            val epsMap = targetPods.associate { pod ->
                val list = (recentEpisodesByOrigin[pod.origin] ?: episodesByOrigin[pod.origin]).orEmpty().map { it.episode }
                pod.origin to list
            }
            ShowTypeClassifier.cadenceInsight(targetPods, epsMap)
        }
    }

    LaunchedEffect(stationScope) {
        if (stationScope == StationScope.ALL_SHOWS && mode == StationMode.MY_ORDER) {
            mode = StationMode.NEWEST_FIRST
        }
    }

    var channelSlotMenuOpen by remember { mutableStateOf(false) }
    // The station's own slot is read from allStations on every pass: some callers hand in a list that
    // starts empty and fills a moment later, and a slot remembered from that empty list would be 0.
    // Save only reorders once a slot was actually picked from the menu.
    val savedSlotIndex = allStations.indexOfFirst { it.station.id == initial.id }.takeIf { it >= 0 } ?: 0
    var pickedSlotIndex by remember(initial.id) { mutableStateOf<Int?>(null) }
    val channelSlotIndex = pickedSlotIndex ?: savedSlotIndex

    val audioPreset = remember(filterLevel, filterExplicit, filterReligious, adPolicy) {
        detectAudioPreset(filterLevel, filterExplicit, filterReligious, adPolicy)
    }

    val (displayedOrigins, nextItemByOrigin) = remember(orderedShows.map { it.origin }, mode, previewLineup) {
        computeDisplayedOrigins(orderedShows.map { it.origin }, mode, previewLineup)
    }
    val orderedShowsByOrigin = remember(orderedShows.toList()) { orderedShows.associateBy { it.origin } }
    val displayedShows = remember(displayedOrigins, orderedShowsByOrigin) {
        displayedOrigins.mapNotNull { orderedShowsByOrigin[it] }
    }
    // Cadence label + show type per show, computed once per show (never per reorder).
    val cadenceCache = remember { ShowCadenceCache() }
    val otherStations = remember(allStations, initial.id) { allStations.filter { it.station.id != initial.id } }

    val editorListState = rememberLazyListState()
    // Any manual reorder: unlink the folder (the station now has its own order) and remember what a
    // sorted-mode drag replaced, so it can be undone.
    val applyEditorOrder: (List<StationShowModel>) -> Unit = { newOrder ->
        if (mode != StationMode.MY_ORDER) {
            editorOrderUndo = mode to orderedShows.map { it.origin }
        }
        orderedShows.clear()
        orderedShows.addAll(newOrder)
        sourceFolderId = null
        mode = StationMode.MY_ORDER
    }
    val editorReorderState = rememberReorderableLazyListState(editorListState) { from, to ->
        val fromOrigin = (from.key as? String)?.removePrefix("ed_show_") ?: return@rememberReorderableLazyListState
        val toOrigin = (to.key as? String)?.removePrefix("ed_show_") ?: return@rememberReorderableLazyListState
        val base = displayedShows
        val fromIdx = base.indexOfFirst { it.origin == fromOrigin }
        val toIdx = base.indexOfFirst { it.origin == toOrigin }
        if (fromIdx != -1 && toIdx != -1) {
            val mutable = base.toMutableList()
            mutable.add(toIdx, mutable.removeAt(fromIdx))
            applyEditorOrder(mutable)
            if (hapticsEnabled) {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
    }

    // The station as the editor opened it, after the clean-ups the fields make on their own (a deleted
    // rollover target shows as Stop, Keep playing can't follow Today or This week, All shows can't play
    // in My order), so opening and closing without touching anything is never a change.
    val openedEditorDraft = remember(initial.id, allStations.isNotEmpty()) {
        var openedFallback = initial.fallbackEnum
        var openedRollover = initial.rolloverStationId
        if (openedFallback == StationFallback.ROLLOVER_STATION &&
            allStations.isNotEmpty() && !isLiveRolloverTarget(openedRollover)
        ) {
            openedFallback = StationFallback.STOP
            openedRollover = null
        }
        if (initial.recencyFilterEnum != StationRecencyFilter.ANYTIME && openedFallback == StationFallback.KEEP_PLAYING) {
            openedFallback = StationFallback.STOP
        }
        val openedMode = if (initial.scopeEnum == StationScope.ALL_SHOWS && initial.modeEnum == StationMode.MY_ORDER) {
            StationMode.NEWEST_FIRST
        } else {
            initial.modeEnum
        }
        StationDraftSnapshot(
            name = initial.name,
            iconId = initial.iconId,
            accentHex = initial.accentColor,
            scope = initial.scopeEnum,
            mode = openedMode,
            durationFilter = initial.durationFilterEnum,
            recencyFilter = initial.recencyFilterEnum,
            dayStartHour = initial.dayStartHour,
            fallback = openedFallback,
            rolloverStationId = openedRollover.takeIf { openedFallback == StationFallback.ROLLOVER_STATION },
            downloadedOnly = initial.downloadedOnly,
            keepOfflineCount = initial.keepOfflineCount,
            filterLevel = initial.filterLevel,
            filterExplicit = initial.filterExplicit,
            filterReligious = initial.filterReligious,
            adPolicy = initial.adPolicy,
            speed = initial.speed,
            holdUntilClean = initial.holdUntilClean,
            sourceFolderId = initial.sourceFolderId,
            shows = details.orderedShows.map { it.copy(priorityRank = 0) }
        )
    }
    val editorDirty = StationDraftSnapshot(
        name = name,
        iconId = iconId,
        accentHex = accentHex,
        scope = stationScope,
        mode = mode,
        durationFilter = durationFilter,
        recencyFilter = recencyFilter,
        dayStartHour = dayStartHour,
        fallback = fallback,
        rolloverStationId = rolloverStationId.takeIf { fallback == StationFallback.ROLLOVER_STATION },
        downloadedOnly = downloadedOnly,
        keepOfflineCount = keepOfflineCount,
        filterLevel = filterLevel,
        filterExplicit = filterExplicit,
        filterReligious = filterReligious,
        adPolicy = adPolicy,
        speed = speed,
        holdUntilClean = holdUntilClean,
        sourceFolderId = sourceFolderId,
        shows = orderedShows.map { it.copy(priorityRank = 0) }
    ) != openedEditorDraft || pickedSlotIndex.let { it != null && it != savedSlotIndex }
    val discardGuard = remember { DiscardGuard() }
    val sheetState = rememberDiscardGuardedSheetState(editorDirty, discardGuard)

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        // Back would close the sheet: with unsaved edits it asks first (inside the sheet, which has its
        // own back dispatcher).
        BackHandler(enabled = editorDirty) { discardGuard.prompting = true }
        SheetOverscroll {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Never taller than the space actually left (the keyboard shrinks maxHeight).
                val maxSheetHeight = (maxHeight * 0.88f).coerceAtLeast(minOf(360.dp, maxHeight))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header + Interactive CH X/Y slot selector + Share + Delete
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.station_editor_editor_title),
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (allStations.size > 1) {
                                Box {
                                    Surface(
                                        shape = CircleShape,
                                        color = palette.container,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(CircleShape)
                                            .clickable { channelSlotMenuOpen = true }
                                    ) {
                                        val channelDescription = stringResource(
                                            R.string.station_editor_channel_position_a11y,
                                            channelSlotIndex + 1,
                                            allStations.size
                                        )
                                        Row(
                                            modifier = Modifier
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                                .semantics(mergeDescendants = true) { contentDescription = channelDescription },
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.station_editor_channel_position, channelSlotIndex + 1),
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                color = palette.accentText
                                            )
                                            Icon(
                                                Icons.Rounded.ArrowDropDown,
                                                contentDescription = null,
                                                tint = palette.accentText,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        shape = expressiveMenuShape,
                                        expanded = channelSlotMenuOpen,
                                        onDismissRequest = { channelSlotMenuOpen = false }
                                    ) {
                                        allStations.forEachIndexed { idx, slotStation ->
                                            DropdownMenuItem(
                                                text = {
                                                    val currentHere = if (slotStation.station.id == initial.id) {
                                                        stringResource(R.string.station_editor_channel_current_position)
                                                    } else {
                                                        slotStation.station.name
                                                    }
                                                    Text(
                                                        text = stringResource(R.string.station_editor_channel_slot_item, idx + 1, currentHere),
                                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
                                                    )
                                                },
                                                leadingIcon = {
                                                    if (channelSlotIndex == idx) Icon(Icons.Rounded.Check, contentDescription = null)
                                                },
                                                onClick = {
                                                    pickedSlotIndex = idx
                                                    channelSlotMenuOpen = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { onShare(currentDraftDetails()) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("editor_share_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.station_editor_share), style = MaterialTheme.typography.labelMedium)
                            }
                            IconButton(
                                onClick = {
                                    // Name the stations that roll over to this one in the confirmation.
                                    scope.launch {
                                        deleteDependants = withContext(Dispatchers.IO) {
                                            db.stations().getRolloverDependants(initial.id)
                                        }
                                        showDeleteConfirm = true
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("editor_delete_button")
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = stringResource(R.string.station_editor_delete_station),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    // Pinned Live Lineup Preview (non-nested Column inside). Hidden while the keyboard is
                    // up: on a small phone it otherwise squeezes out the name field being typed into.
                    if (!WindowInsets.isImeVisible) LiveLineupPreviewCard(
                        title = stringResource(R.string.station_editor_preview_title),
                        countText = lineupCountLabel(previewLineup),
                        durationText = listeningTimeShort(previewLineup?.totalPrimaryAdjustedSec ?: 0),
                        cadenceInsight = cadenceInsight?.displayLabel(),
                        items = previewLineup?.primaryItems.orEmpty().take(6),
                        moreTomorrow = !previewLineup?.moreTomorrowOrigins.isNullOrEmpty(),
                        accentColor = palette.accentText,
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
                        } else null,
                        bodyMaxHeight = minOf(168.dp, maxSheetHeight * 0.28f)
                    )

                    // Single unified LazyColumn eliminating nested scrolling in Editor
                    LazyColumn(
                        state = editorListState,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        item(key = "ed_identity") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                            contentDescription = stringResource(R.string.station_editor_choose_icon),
                                            tint = palette.accentText,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    OutlinedTextField(
                                        value = name,
                                        onValueChange = { name = it },
                                        label = { Text(stringResource(R.string.station_editor_station_name)) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ScannerPalette.PRESETS.forEach { p ->
                                        val selected = p.accentHex.equals(accentHex, ignoreCase = true)
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable { accentHex = p.accentHex },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(p.accent)
                                                    .border(
                                                        width = if (selected) 2.5.dp else 1.dp,
                                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                                        shape = CircleShape
                                                    ),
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
                                    }
                                    TextButton(
                                        onClick = { showCustomColorDialog = true },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.station_editor_custom_color_button))
                                    }
                                    TextButton(
                                        onClick = { showIconPicker = true },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(stringResource(R.string.station_editor_more_icons))
                                    }
                                }
                            }
                        }

                        item(key = "ed_shows_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                StationSectionTitle(stringResource(R.string.station_editor_shows))
                                if (sourceFolderId != null) {
                                    val linkedName = gridState.folders.firstOrNull { it.id == sourceFolderId }?.name
                                        ?: stringResource(R.string.station_editor_home_folder)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.station_editor_synced_from_folder, linkedName),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.accentText,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { sourceFolderId = null },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.station_editor_unlink))
                                        }
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    FilterChip(
                                        selected = stationScope == StationScope.SELECTED_SHOWS,
                                        onClick = { stationScope = StationScope.SELECTED_SHOWS },
                                        label = { Text(stringResource(R.string.station_editor_scope_selected_shows, orderedShows.size), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    )
                                    FilterChip(
                                        selected = stationScope == StationScope.ALL_SHOWS,
                                        onClick = {
                                            stationScope = StationScope.ALL_SHOWS
                                            sourceFolderId = null
                                        },
                                        label = { Text(stringResource(R.string.station_editor_scope_all_shows, podcasts.count { !it.isLocal }), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    )
                                }
                                if (stationScope == StationScope.SELECTED_SHOWS) {
                                    OutlinedButton(
                                        onClick = { showShowPickerDialog = true },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.station_editor_choose_shows))
                                    }
                                }
                            }
                        }

                        item(key = "ed_play_order") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                StationSectionTitle(stringResource(R.string.station_editor_step_play_order))
                                PlayStyleSection(
                                    mode = mode,
                                    allShowsScope = stationScope == StationScope.ALL_SHOWS,
                                    palette = palette,
                                    onSelect = { mode = it; editorOrderUndo = null }
                                )
                                if (stationScope == StationScope.SELECTED_SHOWS) {
                                    if (displayedShows.isNotEmpty()) {
                                        ShowOrderHeader(
                                            mode = mode,
                                            accentColor = palette.accentText,
                                            undoFrom = editorOrderUndo?.first?.takeIf { mode == StationMode.MY_ORDER },
                                            onUndo = {
                                                editorOrderUndo?.let { (prevMode, prevOrder) ->
                                                    val byOrigin = orderedShows.associateBy { it.origin }
                                                    val restored = prevOrder.mapNotNull { byOrigin[it] } +
                                                        orderedShows.filter { it.origin !in prevOrder }
                                                    orderedShows.clear()
                                                    orderedShows.addAll(restored)
                                                    mode = prevMode
                                                }
                                                editorOrderUndo = null
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (stationScope == StationScope.SELECTED_SHOWS) {
                            itemsIndexed(displayedShows, key = { _, s -> "ed_show_${s.origin}" }) { idx, showModel ->
                                val pod = podcastsByOrigin[showModel.origin] ?: return@itemsIndexed
                                val (cadence, resolvedType) = cadenceCache.get(
                                    pod,
                                    recentEpisodesByOrigin[pod.origin] ?: episodesByOrigin[pod.origin]
                                )
                                val cadenceLabel = if (pod.isLocal) "" else cadence.displayLabel()
                                val isSerial = resolvedType == ResolvedShowType.SERIAL
                                val needsBleeping = pod.isLocal && holdUntilClean && pod.origin !in bleepedOrigins
                                val nextCue = if (pod.isLocal) {
                                    localStationCueText(
                                        item = nextItemByOrigin[pod.origin],
                                        waitsForFiltering = needsBleeping,
                                        oneADay = showModel.serializedPacingEnum == SerializedPacing.ONE_PER_CYCLE,
                                        parts = episodesByOrigin[pod.origin]
                                    )
                                } else {
                                    nextEpisodeCue(
                                        nextItemByOrigin[pod.origin],
                                        previewLineup?.moreTomorrowOrigins?.contains(pod.origin) == true
                                    )
                                }
                                val showTitle = pod.fetchTitle()
                                val moveUpLabel = stringResource(R.string.station_editor_move_up, showTitle)
                                val moveDownLabel = stringResource(R.string.station_editor_move_down, showTitle)

                                ReorderableItem(editorReorderState, key = "ed_show_${showModel.origin}") { isDragging ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        shadowElevation = if (isDragging) 6.dp else 0.dp,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics {
                                                customActions = buildList {
                                                    if (idx > 0) add(CustomAccessibilityAction(moveUpLabel) {
                                                        val mutable = displayedShows.toMutableList()
                                                        mutable.add(idx - 1, mutable.removeAt(idx))
                                                        applyEditorOrder(mutable)
                                                        true
                                                    })
                                                    if (idx < displayedShows.lastIndex) add(CustomAccessibilityAction(moveDownLabel) {
                                                        val mutable = displayedShows.toMutableList()
                                                        mutable.add(idx + 1, mutable.removeAt(idx))
                                                        applyEditorOrder(mutable)
                                                        true
                                                    })
                                                }
                                            }
                                    ) {
                                        Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .draggableHandle(
                                                            onDragStarted = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                            },
                                                            onDragStopped = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                                            }
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DragHandle,
                                                        contentDescription = stringResource(R.string.station_editor_reorder_show, showTitle),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                ShimmerAsyncImage(
                                                    modifier = Modifier
                                                        .size(52.dp)
                                                        .clip(RoundedCornerShape(10.dp)),
                                                    model = pod.imageUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    targetSizePx = 160
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = pod.fetchTitle(),
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val line2 = if (mode == StationMode.MY_ORDER) {
                                                        if (cadenceLabel.isNotBlank()) "$cadenceLabel · $nextCue" else nextCue
                                                    } else {
                                                        if (cadenceLabel.isNotBlank()) "$nextCue · $cadenceLabel" else nextCue
                                                    }
                                                    Text(
                                                        text = line2,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                        color = if (mode != StationMode.MY_ORDER && nextItemByOrigin[pod.origin] != null) {
                                                            palette.accentText
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                        maxLines = if (needsBleeping) 3 else 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        sourceFolderId = null
                                                        orderedShows.removeAll { it.origin == showModel.origin }
                                                    }
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.Close,
                                                        contentDescription = stringResource(R.string.station_editor_remove_show, showTitle),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                            if (needsBleeping) {
                                                TurnOnBleepingButton(pod.origin, Modifier.padding(start = 12.dp, top = 4.dp))
                                            } else if (isSerial) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                    modifier = Modifier.padding(start = 12.dp, top = 4.dp)
                                                ) {
                                                    SerializedPacing.entries.forEach { p ->
                                                        FilterChip(
                                                            selected = showModel.serializedPacingEnum == p,
                                                            onClick = {
                                                                val orderedIdx = orderedShows.indexOfFirst { it.origin == showModel.origin }
                                                                if (orderedIdx >= 0) {
                                                                    orderedShows[orderedIdx] = showModel.copy(serializedPacing = p.dbValue)
                                                                }
                                                            },
                                                            label = { Text(stringResource(if (pod.isLocal && p == SerializedPacing.ONE_PER_CYCLE) R.string.local_station_one_a_day else p.labelRes()), style = MaterialTheme.typography.labelSmall) },
                                                            modifier = Modifier.minimumInteractiveComponentSize()
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "ed_advanced_rules") {
                            val activeAdvancedSummary = buildList {
                                if (durationFilter != StationDurationFilter.ANY) add(stringResource(durationFilter.labelRes()))
                                if (recencyFilter != StationRecencyFilter.ANYTIME) add(stringResource(recencyFilter.labelRes()))
                                if (dayStartHour != 0) add(dayStartHourLabel(dayStartHour))
                                if (downloadedOnly) add(stringResource(R.string.station_editor_downloaded_only_short))
                                when (fallback) {
                                    StationFallback.KEEP_PLAYING -> Unit
                                    StationFallback.RETURN_TO_UP_NEXT -> add(stringResource(R.string.station_editor_then_up_next))
                                    StationFallback.ROLLOVER_STATION -> {
                                        val rolloverName = otherStations
                                            .firstOrNull { it.station.id == rolloverStationId }
                                            ?.station
                                            ?.name
                                        add(
                                            if (rolloverName != null) {
                                                stringResource(R.string.station_editor_then_station, rolloverName)
                                            } else {
                                                stringResource(fallback.labelRes())
                                            }
                                        )
                                    }
                                    StationFallback.STOP -> add(stringResource(R.string.station_editor_then_stop))
                                }
                                val hours = keepOfflineCount ?: 0
                                add(
                                    if (hours <= 0) stringResource(R.string.station_keep_none_short)
                                    else pluralStringResource(R.plurals.station_keep_summary, hours, hours)
                                )
                            }.joinToString(" · ")
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { advancedRulesExpanded = !advancedRulesExpanded }
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.station_editor_advanced_rules),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (!advancedRulesExpanded && activeAdvancedSummary.isNotBlank()) {
                                                Text(
                                                    text = activeAdvancedSummary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.accentText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = if (advancedRulesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    AnimatedVisibility(visible = advancedRulesExpanded) {
                                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                            RunsOutSection(
                                                fallback = fallback,
                                                recencyFilter = recencyFilter,
                                                rolloverStationId = rolloverStationId,
                                                otherStations = otherStations,
                                                onFallback = { fallback = it },
                                                onRolloverStation = { rolloverStationId = it }
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                StationSectionTitle(stringResource(R.string.station_editor_section_episodes))
                                                EpisodesSection(
                                                    durationFilter = durationFilter,
                                                    recencyFilter = recencyFilter,
                                                    dayStartHour = dayStartHour,
                                                    downloadedOnly = downloadedOnly,
                                                    onDurationFilter = { durationFilter = it },
                                                    onRecencyFilter = { recencyFilter = it },
                                                    onDayStartHour = { dayStartHour = it },
                                                    onDownloadedOnly = { downloadedOnly = it },
                                                    keepReady = {
                                                        KeepReadySection(
                                                            draft = ::currentDraftDetails,
                                                            hours = keepOfflineCount,
                                                            db = db,
                                                            settingsRepository = settingsRepository,
                                                            onHours = { keepOfflineCount = it }
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "ed_sound") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                StationSectionTitle(stringResource(R.string.station_editor_clean_audio_and_speed))
                                val defaultSummary = if (audioPreset == AudioPresetChoice.DEFAULT) {
                                    remember(globalWordMuting, globalFilters, globalAdPolicy, customizedShowsCount) {
                                        AudioPolicyResolver.summarizeDefaultAudioPolicy(
                                            globalWordMuting = globalWordMuting,
                                            globalFilters = globalFilters,
                                            globalAdPolicy = globalAdPolicy,
                                            customizedShowsCount = customizedShowsCount
                                        )
                                    }.displayText()
                                } else {
                                    ""
                                }
                                SoundSection(
                                    preset = audioPreset,
                                    defaultSummary = defaultSummary,
                                    holdUntilClean = holdUntilClean,
                                    speed = speed,
                                    globalSpeed = globalSpeed,
                                    customSpeedShowsCount = customSpeedShowsCount,
                                    palette = palette,
                                    onPreset = { preset ->
                                        audioPresetValues(preset)?.let { v ->
                                            filterLevel = v.filterLevel
                                            filterExplicit = v.filterExplicit
                                            filterReligious = v.filterReligious
                                            adPolicy = v.adPolicy
                                            v.holdUntilClean?.let { holdUntilClean = it }
                                        }
                                    },
                                    onHoldUntilClean = { holdUntilClean = it },
                                    onSpeed = { speed = it }
                                )
                            }
                        }
                    }

                    // Sticky bottom Save / Cancel bar
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.station_editor_cancel))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            enabled = name.isNotBlank() &&
                                (stationScope == StationScope.ALL_SHOWS || orderedShows.isNotEmpty()) &&
                                (fallback != StationFallback.ROLLOVER_STATION || isLiveRolloverTarget(rolloverStationId)),
                            onClick = {
                                val updatedDetails = currentDraftDetails()
                                val stationsSnapshot = allStations
                                val moveToSlot = pickedSlotIndex?.takeIf { slot ->
                                    slot in stationsSnapshot.indices &&
                                        stationsSnapshot.getOrNull(slot)?.station?.id != initial.id
                                }
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        db.stations().saveStationWithShows(
                                            station = updatedDetails.station,
                                            shows = if (stationScope == StationScope.SELECTED_SHOWS) updatedDetails.shows else emptyList()
                                        )
                                        if (moveToSlot != null && stationsSnapshot.size > 1) {
                                            val reorderedIds = stationsSnapshot.map { it.station.id }.toMutableList()
                                            reorderedIds.remove(updatedDetails.station.id)
                                            reorderedIds.add(moveToSlot.coerceIn(0, reorderedIds.size), updatedDetails.station.id)
                                            db.stations().reorderStations(reorderedIds)
                                        }
                                        StationPrewarmScheduler.enqueueAsync(context, now = true)
                                    }
                                    onSaved(updatedDetails.station)
                                }
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("editor_save_button")
                        ) {
                            Text(stringResource(R.string.station_editor_save_changes))
                        }
                    }
                }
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
            title = { Text(stringResource(R.string.station_editor_delete_title, initial.name)) },
            text = {
                val dependants = deleteDependants
                Text(
                    buildString {
                        append(stringResource(R.string.station_editor_delete_message))
                        if (dependants.isNotEmpty()) {
                            append("\n\n")
                            append(
                                pluralStringResource(
                                    R.plurals.station_editor_delete_rollover_dependants,
                                    dependants.size,
                                    dependants.joinToString(", ") { it.name }
                                )
                            )
                        }
                    }
                )
            },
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
                            // Stops what it was still downloading.
                            StationPrewarmScheduler.enqueueAsync(context, now = true)
                            onDeleted(initial.id)
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.station_editor_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.station_editor_cancel))
                }
            }
        )
    }

    if (discardGuard.prompting) {
        DiscardChangesDialog(
            onKeepEditing = { discardGuard.prompting = false },
            onDiscard = { discardGuard.discard(scope, sheetState, onDismiss) }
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            StationMode.MY_ORDER to StationMode.NEWEST_FIRST,
            StationMode.SHORTEST_FIRST to StationMode.CATCH_UP
        ).forEach { (left, right) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(left, right).forEach { m ->
                    val enabled = !(allShowsScope && m == StationMode.MY_ORDER)
                    val isSelected = selected == m
                    ToggleButton(
                        checked = isSelected,
                        onCheckedChange = { if (enabled) onSelect(m) },
                        enabled = enabled,
                        colors = ToggleButtonDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            checkedContainerColor = accentColor,
                            checkedContentColor = accentOnColor
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .semantics { role = Role.RadioButton }
                    ) {
                        Text(
                            text = stringResource(m.labelRes()),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** What a Clean Audio preset sets; null for Custom (it keeps whatever was set by hand). */
private data class AudioPresetValues(
    val filterLevel: String?,
    val filterExplicit: Boolean?,
    val filterReligious: Boolean?,
    val adPolicy: String?,
    // Family also waits for the check; the others leave "Wait until checked" as it is.
    val holdUntilClean: Boolean?
)

private fun audioPresetValues(preset: AudioPresetChoice): AudioPresetValues? = when (preset) {
    AudioPresetChoice.DEFAULT -> AudioPresetValues(null, null, null, null, null)
    AudioPresetChoice.FAMILY -> AudioPresetValues(
        ProfanityLevel.STRICT.name, true, true, AdPolicyMode.AUTO_SKIP.name, holdUntilClean = true
    )
    AudioPresetChoice.BALANCED -> AudioPresetValues(
        ProfanityLevel.STANDARD.name, false, false, AdPolicyMode.AUTO_SKIP.name, null
    )
    AudioPresetChoice.ADS_ONLY -> AudioPresetValues(
        ProfanityLevel.OFF.name, false, false, AdPolicyMode.AUTO_SKIP.name, null
    )
    AudioPresetChoice.ORIGINAL -> AudioPresetValues(
        ProfanityLevel.OFF.name, false, false, AdPolicyMode.OFF.name, null
    )
    AudioPresetChoice.CUSTOM -> null
}

/** A section heading on the one-page layouts (the Editor and the Wizard's "All settings"). */
@Composable
private fun StationSectionTitle(text: String, divider: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (divider) HorizontalDivider()
        Text(text, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

/**
 * A step's heading in the Wizard: the page's name ("Step 1 of 4 · Shows"), what the step asks, and a line on how
 * to answer it.
 */
@Composable
private fun WizardStepHeader(step: Int, accent: Color, title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.station_editor_step_counter, step, WIZARD_STEPS) + " · " +
                stringResource(wizardStepNameRes(step)),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = accent,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Text(text = title, style = MaterialTheme.typography.titleLargeEmphasized)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Play style and its description. */
@Composable
private fun PlayStyleSection(
    mode: StationMode,
    allShowsScope: Boolean,
    palette: TonalStationPalette,
    onSelect: (StationMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.station_editor_play_style), style = MaterialTheme.typography.labelLarge)
        StationPlayStyleGrid(
            selected = mode,
            allShowsScope = allShowsScope,
            accentColor = palette.accent,
            accentOnColor = palette.accentOn,
            onSelect = onSelect
        )
        val modeDescription = stringResource(mode.descriptionRes())
        Text(
            text = if (allShowsScope) {
                stringResource(R.string.station_editor_mode_description_all_shows, modeDescription)
            } else {
                modeDescription
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** "When fresh episodes finish": what plays once the station's new episodes run out. */
@Composable
private fun RunsOutSection(
    fallback: StationFallback,
    recencyFilter: StationRecencyFilter,
    rolloverStationId: String?,
    otherStations: List<StationWithDetails>,
    onFallback: (StationFallback) -> Unit,
    onRolloverStation: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.station_editor_when_fresh_episodes_finish), style = MaterialTheme.typography.labelLarge)
        // "Keep playing" plays older episodes, which a recency limit rules out.
        val keepPlayingBlocked = recencyFilter != StationRecencyFilter.ANYTIME
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StationFallback.entries.forEach { fb ->
                val enabled = when (fb) {
                    StationFallback.KEEP_PLAYING -> !keepPlayingBlocked
                    StationFallback.ROLLOVER_STATION -> otherStations.isNotEmpty() || fallback == fb
                    else -> true
                }
                FilterChip(
                    selected = fallback == fb,
                    enabled = enabled,
                    onClick = { onFallback(fb) },
                    label = { Text(stringResource(fb.labelRes())) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
        }
        Text(
            text = stringResource(
                when (fallback) {
                    StationFallback.KEEP_PLAYING -> R.string.station_editor_fallback_keep_playing_description
                    StationFallback.ROLLOVER_STATION -> R.string.station_editor_fallback_another_station_description
                    StationFallback.RETURN_TO_UP_NEXT -> R.string.station_editor_fallback_up_next_description
                    StationFallback.STOP -> R.string.station_editor_fallback_stop_description
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (keepPlayingBlocked) {
            Text(
                text = stringResource(R.string.station_editor_fallback_keep_playing_needs_anytime),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (fallback == StationFallback.ROLLOVER_STATION) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                otherStations.forEach { st ->
                    FilterChip(
                        selected = rolloverStationId == st.station.id,
                        onClick = { onRolloverStation(st.station.id) },
                        label = { Text(st.station.name) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }
        }
    }
}

/** Which episodes play: length, age (and when the day starts), and the offline options. */
@Composable
private fun EpisodesSection(
    durationFilter: StationDurationFilter,
    recencyFilter: StationRecencyFilter,
    dayStartHour: Int,
    downloadedOnly: Boolean,
    onDurationFilter: (StationDurationFilter) -> Unit,
    onRecencyFilter: (StationRecencyFilter) -> Unit,
    onDayStartHour: (Int) -> Unit,
    onDownloadedOnly: (Boolean) -> Unit,
    keepReady: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.station_editor_episode_length), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StationDurationFilter.entries.forEach { df ->
                FilterChip(
                    selected = durationFilter == df,
                    onClick = { onDurationFilter(df) },
                    label = { Text(stringResource(df.labelRes())) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
        }

        Text(stringResource(R.string.station_editor_only_episodes_from), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StationRecencyFilter.entries.forEach { rf ->
                FilterChip(
                    selected = recencyFilter == rf,
                    onClick = { onRecencyFilter(rf) },
                    label = { Text(stringResource(rf.labelRes())) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
        }

        // Shown for Today, and whenever the day doesn't start at midnight: "Skipped until tomorrow" also
        // resets at this hour.
        if (recencyFilter == StationRecencyFilter.TODAY || dayStartHour != 0) {
            DayStartControl(hour = dayStartHour, onSelect = onDayStartHour)
        }

        StationSwitchRow(
            title = stringResource(R.string.station_editor_downloaded_episodes_only),
            description = stringResource(R.string.station_editor_downloaded_episodes_only_description),
            checked = downloadedOnly,
            onCheckedChange = onDownloadedOnly
        )

        keepReady()
    }
}

/** Clean Audio preset, "Wait until checked" and the station's speed. */
@Composable
private fun SoundSection(
    preset: AudioPresetChoice,
    defaultSummary: String,
    holdUntilClean: Boolean,
    speed: Float?,
    globalSpeed: Float,
    customSpeedShowsCount: Int,
    palette: TonalStationPalette,
    onPreset: (AudioPresetChoice) -> Unit,
    onHoldUntilClean: (Boolean) -> Unit,
    onSpeed: (Float?) -> Unit
) {
    var speedMenuOpen by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun PresetButton(choice: AudioPresetChoice, modifier: Modifier) {
                ToggleButton(
                    checked = preset == choice,
                    // A radio choice: tapping the selected preset keeps it.
                    onCheckedChange = { onPreset(choice) },
                    colors = ToggleButtonDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        checkedContainerColor = palette.accent,
                        checkedContentColor = palette.accentOn
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = modifier
                        .heightIn(min = 48.dp)
                        .semantics { role = Role.RadioButton }
                ) {
                    Text(
                        text = stringResource(choice.labelRes),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            listOf(
                AudioPresetChoice.DEFAULT to AudioPresetChoice.FAMILY,
                AudioPresetChoice.BALANCED to AudioPresetChoice.ADS_ONLY
            ).forEach { (left, right) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PresetButton(left, Modifier.weight(1f))
                    PresetButton(right, Modifier.weight(1f))
                }
            }
            PresetButton(AudioPresetChoice.ORIGINAL, Modifier.fillMaxWidth())
            Text(
                text = if (preset == AudioPresetChoice.DEFAULT) defaultSummary else stringResource(preset.summaryRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        StationSwitchRow(
            title = stringResource(R.string.station_editor_wait_until_checked),
            description = stringResource(R.string.station_editor_wait_until_checked_description),
            checked = holdUntilClean,
            onCheckedChange = onHoldUntilClean
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.station_editor_playback_speed), style = MaterialTheme.typography.labelLarge)
                Box {
                    OutlinedButton(
                        onClick = { speedMenuOpen = true },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            stationSpeedLabel(speed, globalSpeed),
                            color = palette.accentText,
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
                        )
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        shape = expressiveMenuShape,
                        expanded = speedMenuOpen,
                        onDismissRequest = { speedMenuOpen = false }
                    ) {
                        SPEED_PRESETS.forEach { sp ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stationSpeedLabel(sp, globalSpeed),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
                                    )
                                },
                                onClick = {
                                    onSpeed(sp)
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
            if (speed == null && customSpeedShowsCount > 0) {
                Text(
                    text = pluralStringResource(
                        R.plurals.station_editor_custom_speed_shows,
                        customSpeedShowsCount,
                        customSpeedShowsCount
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** "Show order" label; after a drag switched a sorted style to My order, offers to switch back. */
@Composable
private fun ShowOrderHeader(
    mode: StationMode,
    accentColor: Color,
    undoFrom: StationMode?,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = when {
                undoFrom != null -> stringResource(R.string.station_editor_order_switched_to_my_order)
                mode == StationMode.MY_ORDER -> stringResource(R.string.station_editor_order_my_order)
                else -> stringResource(R.string.station_editor_order_sorted, stringResource(mode.labelRes()))
            },
            style = MaterialTheme.typography.labelMedium,
            color = accentColor,
            modifier = Modifier.weight(1f)
        )
        if (undoFrom != null) {
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    stringResource(R.string.station_editor_order_back_to, stringResource(undoFrom.labelRes())),
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor
                )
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
    items: List<StationLineupItem>,
    // Nothing left because today's episode was heard, not because the filters leave everything out.
    moreTomorrow: Boolean = false,
    accentColor: Color,
    containerColor: Color,
    collapsible: Boolean = true,
    initialExpanded: Boolean = false,
    onResetFilters: (() -> Unit)? = null,
    // Set where the card is pinned outside a scrolling list (the Editor): the rows then scroll inside
    // this height instead of pushing the content below (the Save row) off the sheet.
    bodyMaxHeight: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified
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
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .then(if (collapsible) Modifier.clickable { expanded = !expanded } else Modifier)
                    .padding(vertical = 6.dp),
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
                        text = stringResource(R.string.station_editor_preview_count_and_duration, countText, durationText),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (collapsible) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = stringResource(
                                if (expanded) R.string.station_editor_hide_preview else R.string.station_editor_show_preview
                            ),
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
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
            AnimatedVisibility(
                visible = showBody,
                enter = AppMotion.expandVerticallyIn(),
                exit = AppMotion.shrinkVerticallyOut()
            ) {
                if (items.isEmpty() && moreTomorrow) {
                    Text(
                        text = stringResource(R.string.lineup_empty_station_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                } else if (items.isEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.station_editor_preview_empty_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.station_editor_preview_empty_text),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (onResetFilters != null) {
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = onResetFilters,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.station_editor_reset_filters),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accentColor
                                )
                            }
                        }
                    }
                } else {
                    // A plain Column inside the Wizard's page scroll; capped with its own scroll when pinned.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (bodyMaxHeight != androidx.compose.ui.unit.Dp.Unspecified) {
                                    Modifier
                                        .heightIn(max = bodyMaxHeight)
                                        .verticalScroll(rememberScrollState())
                                } else {
                                    Modifier
                                }
                            )
                            .padding(bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items.forEachIndexed { idx, item ->
                            val isDownloaded = item.bundle.download?.state == app.hushpod.api.db.model.PodcastEpisodeDownloadState.DOWNLOADED.value
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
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
                                    val serialLabel = stringResource(R.string.station_editor_serial)
                                    val remaining = listeningTimeShort(item.adjustedRemainingSec)
                                    val subLine = buildString {
                                        if (isSerial) append(serialLabel).append(" · ")
                                        append(item.podcast.fetchTitle())
                                        append(" · ")
                                        append(remaining)
                                    }
                                    Text(
                                        text = subLine,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isDownloaded) {
                                    // Not CheckCircle: that means "Selected" in the show grids.
                                    Icon(
                                        imageVector = Icons.Rounded.DownloadForOffline,
                                        contentDescription = stringResource(R.string.station_editor_downloaded),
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
    var clearedSelection by remember { mutableStateOf<ClearedShowSelection?>(null) }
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
    val chunkedPodcasts = remember(displayedPodcasts) { displayedPodcasts.chunked(3) }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        SheetOverscroll {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                val maxSheetHeight = (maxHeight * 0.86f).coerceAtLeast(360.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.station_editor_choose_shows_count, selected.size),
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            modifier = Modifier.weight(1f)
                        )
                        ClearSelectionButton(
                            selectedCount = selected.size,
                            undoAvailable = clearedSelection != null && selected.isEmpty(),
                            onClear = {
                                clearedSelection = ClearedShowSelection(selected.toList(), null, linkedFolderId)
                                linkedFolderId = null
                                selected.clear()
                            },
                            onUndo = {
                                clearedSelection?.let { c ->
                                    selected.addAll(c.origins)
                                    linkedFolderId = c.folderId
                                }
                                clearedSelection = null
                            }
                        )
                        Button(
                            onClick = { onApplyOrigins(selected.toList(), linkedFolderId) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.station_editor_apply))
                        }
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = clearSearchIcon(searchQuery) { searchQuery = "" },
                        placeholder = { Text(stringResource(R.string.station_editor_search_shows)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (folders.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = filterFolderId == null,
                                onClick = { filterFolderId = null },
                                label = { Text(stringResource(R.string.station_editor_folder_filter_all)) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                            folders.forEach { f ->
                                FilterChip(
                                    selected = filterFolderId == f.id,
                                    onClick = { filterFolderId = f.id },
                                    label = { Text(f.name) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }
                        filterFolderId?.let { fId ->
                            val folder = folders.firstOrNull { it.id == fId }
                            if (folder != null) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            folder.origins.forEach { orig -> if (orig !in selected) selected.add(orig) }
                                            linkedFolderId = null
                                            clearedSelection = null
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(
                                            pluralStringResource(
                                                R.plurals.station_editor_copy_folder_shows,
                                                folder.origins.size,
                                                folder.origins.size,
                                                folder.name
                                            )
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            selected.clear()
                                            selected.addAll(folder.origins)
                                            linkedFolderId = folder.id
                                            clearedSelection = null
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(stringResource(R.string.station_editor_link_folder))
                                    }
                                }
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 14.dp)
                    ) {
                        items(chunkedPodcasts, key = { row -> row.joinToString("|") { it.origin } }) { rowPods ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowPods.forEach { pod ->
                                    val checked = pod.origin in selected
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                linkedFolderId = null
                                                clearedSelection = null
                                                if (checked) selected.remove(pod.origin) else selected.add(pod.origin)
                                            }
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(6.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(Modifier.fillMaxWidth()) {
                                                ShimmerAsyncImage(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(1f)
                                                        .clip(RoundedCornerShape(10.dp)),
                                                    model = pod.imageUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    targetSizePx = 320
                                                )
                                                if (checked) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.CheckCircle,
                                                        contentDescription = stringResource(R.string.station_editor_selected),
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(4.dp)
                                                            .size(24.dp)
                                                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = pod.fetchTitle(),
                                                style = MaterialTheme.typography.labelMedium,
                                                textAlign = TextAlign.Center,
                                                minLines = 2,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                repeat(3 - rowPods.size) {
                                    Spacer(Modifier.weight(1f))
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
internal fun CustomStationColorDialog(
    initialHex: String,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var rawHex by remember { mutableStateOf(ScannerPalette.normalizeHex(initialHex)) }
    val derived = remember(rawHex) { ScannerPalette.derive(rawHex) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.station_editor_custom_color_title), style = MaterialTheme.typography.titleLargeEmphasized) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ScannerPalette.EXTENDED_HEX_SWATCHES.forEach { hex ->
                        val sw = ScannerPalette.derive(hex)
                        val selected = rawHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { rawHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(sw.accent)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = rawHex,
                    onValueChange = { rawHex = it },
                    label = { Text(stringResource(R.string.station_editor_hex_label)) },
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
                        Text(
                            stringResource(R.string.station_editor_color_preview),
                            color = derived.accentText,
                            fontWeight = FontWeight.SemiBold
                        )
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
            Button(
                onClick = { onApply(derived.accentHex) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.station_editor_apply))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.station_editor_cancel))
            }
        }
    )
}

/**
 * Station Share Modal: a picture of the station with its `https://hushpod.app/s#<payload>` link, the link alone,
 * or a `.hushstation.json` file,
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
    var card by remember { mutableStateOf<StationCardState>(StationCardState.Drawing) }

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
    LaunchedEffect(exported) {
        val payload = exported?.payload ?: return@LaunchedEffect
        card = StationCardState.Drawing
        card = drawStationCard(context, stationCardContent(payload, details.station.scopeEnum))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        val result = exported
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.station_editor_share_title, details.station.name),
                style = MaterialTheme.typography.titleLargeEmphasized
            )
            if (result == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingIndicator()
                }
            } else {
                if (result.strippedPrivateFeedCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = pluralStringResource(
                                R.plurals.station_editor_share_private_feeds_left_out,
                                result.strippedPrivateFeedCount,
                                result.strippedPrivateFeedCount
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                val shareSubject = stringResource(R.string.station_editor_share_subject, details.station.name)
                val shareText = stringResource(R.string.station_editor_share_text, details.station.name, result.shareUrl)
                val shareTitle = stringResource(R.string.scanner_a11y_share_station)
                val shareScope = rememberCoroutineScope()
                var sharing by remember { mutableStateOf(false) }

                StationCardPreview(card, Modifier.align(Alignment.CenterHorizontally))

                Button(
                    onClick = {
                        if (sharing) return@Button
                        sharing = true
                        shareScope.launch {
                            try {
                                // Covers still loading give up after a few seconds. Without a picture, the link goes alone.
                                val drawn = snapshotFlow { card }.first { it !is StationCardState.Drawing }
                                val picture = (drawn as? StationCardState.Ready)
                                    ?.let { ShareCardFiles.save(context, it.bitmap, details.station.name) }
                                ShareCardFiles.share(context, picture, shareText, shareSubject, shareTitle)
                            } finally {
                                sharing = false
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(shareTitle)
                }

                val clipLabel = stringResource(R.string.station_editor_clip_label)
                val copiedMessage = stringResource(R.string.station_editor_link_copied)
                val exportChooserTitle = stringResource(R.string.station_editor_export_chooser_title)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText(clipLabel, result.shareUrl))
                            Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.station_editor_copy_link))
                    }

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
                                context.startActivity(Intent.createChooser(intent, exportChooserTitle))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.station_editor_export_file))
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
 * subscribes selected missing shows, and keeps errors visible on partial failures.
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
    val palette = ScannerPalette.deriveForTheme(payload.accentColor)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var matchedShows by remember { mutableStateOf<List<app.hushpod.scanner.MatchedImportShow>>(emptyList()) }
    val subscribeToggleByUrl = remember { mutableStateMapOf<String, Boolean>() }
    var importing by remember { mutableStateOf(false) }
    // Set when a station already has this name: the import is added under this free "Name (2)" instead.
    var duplicateImportName by remember { mutableStateOf<String?>(null) }
    var failedFeeds by remember { mutableStateOf<List<String>>(emptyList()) }
    var importedStationPendingConfirm by remember { mutableStateOf<StationModel?>(null) }

    LaunchedEffect(payload) {
        val (matches, uniqueName) = withContext(Dispatchers.IO) {
            val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
            val subscribedPods = db.podcasts().allSync().filter { it.origin in subOrigins }
            val m = StationPortabilityManager.matchImportedShows(payload.shows, subscribedPods)
            val existingNames = db.stations().getActiveStationsSync().map { it.station.name }
            m to StationPortabilityManager.uniqueStationName(payload.name, existingNames)
        }
        matchedShows = matches
        duplicateImportName = uniqueName.takeIf { it != payload.name.trim() }
        subscribeToggleByUrl.clear()
        matches.forEach { m ->
            if (m.matchedPodcast == null && m.dto.feedUrl.isNotBlank()) {
                subscribeToggleByUrl[m.dto.feedUrl] = true
            }
        }
    }

    ModalBottomSheet(
        sheetState = sheetState,
        // After a partial failure the station already exists: closing the sheet any way finishes
        // the import (tunes it) just like Done, instead of leaving it created but never tuned.
        onDismissRequest = {
            val pending = importedStationPendingConfirm
            when {
                pending != null -> onImported(pending)
                !importing -> onDismiss()
            }
        }
    ) {
        SheetOverscroll {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                val maxSheetHeight = (maxHeight * 0.85f).coerceAtLeast(320.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetHeight)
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
                                tint = palette.accentText,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = payload.name,
                                style = MaterialTheme.typography.titleLargeEmphasized
                            )
                            val modeLabel = stringResource(StationMode.fromDb(payload.mode).labelRes())
                            val speedStr = payload.audioProfile?.speed?.let { " · ${AudioPolicyResolver.formatSpeed(it)}" }.orEmpty()
                            Text(
                                text = stringResource(R.string.station_editor_import_subtitle, modeLabel + speedStr),
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    duplicateImportName?.let { newName ->
                        Text(
                            text = stringResource(R.string.station_editor_import_duplicate_name, payload.name.trim(), newName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("import_duplicate_name_notice")
                        )
                    }

                    if (matchedShows.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(matchedShows) { _, item ->
                                val existing = item.matchedPodcast
                                val feedUrl = item.dto.feedUrl
                                val shouldSub = existing != null || (subscribeToggleByUrl[feedUrl] == true)
                                val canToggle = existing == null && !importing && importedStationPendingConfirm == null
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        // One focus stop per show: the row is the checkbox (shows already in the
                                        // library read as checked and disabled).
                                        .toggleable(
                                            value = shouldSub,
                                            enabled = canToggle && feedUrl.isNotBlank(),
                                            role = Role.Checkbox,
                                            onValueChange = { subscribeToggleByUrl[feedUrl] = it }
                                        )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = shouldSub,
                                            enabled = canToggle,
                                            onCheckedChange = null,
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = existing?.fetchTitle() ?: item.dto.title.ifBlank { feedUrl },
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = stringResource(
                                                    when {
                                                        existing != null -> R.string.station_editor_import_in_library
                                                        shouldSub -> R.string.station_editor_import_will_subscribe
                                                        else -> R.string.station_editor_import_wont_be_added
                                                    }
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (existing != null) {
                                                    palette.accentTextOn(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.station_editor_import_failed_feeds,
                                            failedFeeds.size,
                                            failedFeeds.size
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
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
                        val pending = importedStationPendingConfirm
                        if (pending != null) {
                            Button(
                                onClick = { onImported(pending) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.station_editor_done))
                            }
                        } else {
                            TextButton(
                                enabled = !importing,
                                onClick = onDismiss,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.station_editor_cancel))
                            }
                            Spacer(Modifier.width(8.dp))
                            val importedFallbackName = stringResource(R.string.station_editor_imported_station_name)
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
                                            // A name already in use gets "Name (2)", "Name (3)"…
                                            val existingNames = db.stations().getActiveStationsSync().map { it.station.name }
                                            val (st, shows) = StationPortabilityManager.toStationEntities(
                                                payload = payload,
                                                resolvedOriginsInOrder = resolvedOrigins,
                                                sortOrder = sortOrder,
                                                matchedDtosByOrigin = matchedDtosByOrigin,
                                                existingStationNames = existingNames,
                                                fallbackName = importedFallbackName
                                            )
                                            db.stations().saveStationWithShows(st, shows)
                                            StationPrewarmScheduler.enqueueAsync(context, now = true)
                                            st to failList
                                        }
                                        importing = false
                                        if (failures.isNotEmpty()) {
                                            failedFeeds = failures
                                            importedStationPendingConfirm = created
                                        } else {
                                            onImported(created)
                                        }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                if (importing) {
                                    LoadingIndicator(modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(stringResource(R.string.station_editor_add_station))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A show selection that "Clear" removed, kept so the button can offer Undo. */
private data class ClearedShowSelection(val origins: List<String>, val templateId: String?, val folderId: String?)

/**
 * "Clear" for the show grid's selection. Right after clearing it turns into "Undo" until another show is
 * picked; with nothing selected and nothing to undo it isn't shown.
 */
@Composable
private fun ClearSelectionButton(
    selectedCount: Int,
    undoAvailable: Boolean,
    onClear: () -> Unit,
    onUndo: () -> Unit
) {
    when {
        undoAvailable -> TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.common_action_undo))
        }
        selectedCount > 0 -> {
            val description = stringResource(R.string.station_editor_clear_selection_description)
            TextButton(
                onClick = onClear,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = description }
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.station_editor_clear_selection))
            }
        }
    }
}

/** A trailing ✕ for a search field, shown while it has text. */
private fun clearSearchIcon(query: String, onClear: () -> Unit): (@Composable () -> Unit)? =
    if (query.isEmpty()) null else {
        {
            IconButton(onClick = onClear) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.station_editor_clear_search))
            }
        }
    }

/** How many of the lineup's first episodes the summary's Play order line pictures. */
private const val SUMMARY_SEQUENCE_ITEMS = 4

/** One line of the Wizard's closing summary: a choice, its picture, and the step that sets it. */
private data class StationChoiceLine(
    val label: String,
    val value: String,
    val step: Int,
    val icon: ImageVector,
    /** Artwork in play order (the Play order line): what plays first, then next. */
    val sequence: List<String> = emptyList(),
    /** A short tag after the value (the station's speed). */
    val tag: String? = null
)

private fun StationMode.summaryIcon(): ImageVector = when (this) {
    StationMode.MY_ORDER -> Icons.Rounded.FormatListNumbered
    StationMode.NEWEST_FIRST -> Icons.Rounded.NewReleases
    StationMode.SHORTEST_FIRST -> Icons.Rounded.Timer
    StationMode.CATCH_UP -> Icons.Rounded.History
}

private fun StationFallback.summaryIcon(): ImageVector = when (this) {
    StationFallback.KEEP_PLAYING -> Icons.Rounded.AllInclusive
    StationFallback.ROLLOVER_STATION -> Icons.Rounded.Radio
    StationFallback.RETURN_TO_UP_NEXT -> Icons.AutoMirrored.Rounded.PlaylistPlay
    StationFallback.STOP -> Icons.Rounded.StopCircle
}

private fun AudioPresetChoice.summaryIcon(): ImageVector = when (this) {
    AudioPresetChoice.FAMILY -> Icons.Rounded.FamilyRestroom
    AudioPresetChoice.BALANCED -> Icons.Rounded.Shield
    AudioPresetChoice.ADS_ONLY -> Icons.Rounded.FastForward
    AudioPresetChoice.ORIGINAL -> Icons.Rounded.GraphicEq
    AudioPresetChoice.DEFAULT, AudioPresetChoice.CUSTOM -> Icons.Rounded.Tune
}

/**
 * "Your station": the earlier choices at a glance at the end of the Wizard. The station itself on top (its shows'
 * artwork, icon and name), then one line per choice with its picture. Tapping a part opens its step.
 */
@Composable
private fun StationChoicesSummary(
    name: String,
    iconId: String,
    showArtwork: List<String>,
    showsValue: String,
    lines: List<StationChoiceLine>,
    palette: TonalStationPalette,
    onOpenStep: (Int) -> Unit
) {
    val changeLabel = stringResource(R.string.station_editor_summary_change)
    Column(
        modifier = Modifier.padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(stringResource(R.string.station_editor_summary_title), style = MaterialTheme.typography.labelLarge)

        // The station, as its shows make it up.
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.container,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClickLabel = changeLabel, role = Role.Button) { onOpenStep(1) }
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                StationArtworkMosaic(showArtwork, iconId, palette, Modifier.size(88.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            imageVector = ScannerIcons.resolve(iconId),
                            contentDescription = null,
                            tint = palette.accentText,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = showsValue,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.Rounded.Edit, contentDescription = null, tint = palette.accentText, modifier = Modifier.size(18.dp))
            }
        }

        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column {
                lines.forEachIndexed { i, line ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = changeLabel, role = Role.Button) { onOpenStep(line.step) }
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.container),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(line.icon, contentDescription = null, tint = palette.accentText, modifier = Modifier.size(24.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                line.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    line.value,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                line.tag?.let { tag ->
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = palette.accentText,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.container)
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (line.sequence.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(top = 2.dp)
                                ) {
                                    line.sequence.forEachIndexed { idx, art ->
                                        if (idx > 0) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        ShimmerAsyncImage(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                            model = art,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            targetSizePx = 96
                                        )
                                    }
                                }
                            }
                        }
                        Icon(Icons.Rounded.Edit, contentDescription = null, tint = palette.accentText, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** A station's picture from its shows: one show's artwork, a 2×2 mosaic of four, or the station icon with none. */
@Composable
private fun StationArtworkMosaic(artwork: List<String>, iconId: String, palette: TonalStationPalette, modifier: Modifier) {
    val arts = artwork.filter { it.isNotBlank() }.distinct()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(palette.accent.copy(alpha = 0.25f)),
        contentAlignment = Alignment.Center
    ) {
        when {
            arts.isEmpty() -> Icon(
                ScannerIcons.resolve(iconId),
                contentDescription = null,
                tint = palette.accentText,
                modifier = Modifier.size(36.dp)
            )
            arts.size < 4 -> ShimmerAsyncImage(
                modifier = Modifier.fillMaxSize(),
                model = arts.first(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                targetSizePx = 256
            )
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                arts.take(4).chunked(2).forEach { pair ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        pair.forEach { art ->
                            ShimmerAsyncImage(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize(),
                                model = art,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                targetSizePx = 128
                            )
                        }
                    }
                }
            }
        }
    }
}
