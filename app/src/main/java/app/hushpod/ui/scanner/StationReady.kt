package app.hushpod.ui.scanner

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationWait
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.ModelManager
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.billing.HushCastBillingGraph
import app.hushpod.billing.formatCloudDuration
import app.hushpod.billing.isOnLastHours
import app.hushpod.scanner.AudioPolicyResolver
import app.hushpod.scanner.StationAudioProfile
import app.hushpod.scanner.StationDownloads
import app.hushpod.scanner.StationPrewarmScheduler
import app.hushpod.scanner.StationShare
import app.hushpod.scanner.StoppedBy
import app.hushpod.ui.component.settings.SettingsGroupColumn
import app.hushpod.ui.component.settings.SettingsListItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ReadySheet { AHEAD, WAIT }

/**
 * "Ready to play": what downloads ahead, and what happens to an episode that isn't filtered yet.
 *
 * @param onWait null leaves the second question out, as the new station steps do.
 */
@Composable
internal fun ReadyToPlaySection(
    draft: () -> StationWithDetails,
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    onAhead: (Int?) -> Unit,
    onWait: ((StationWait) -> Unit)?
) {
    val context = LocalContext.current
    val station = draft().station
    val appWaits by remember(context) { HushCastPrefs.waitForFilteringBeforePlayFlow(context) }
        .collectAsState(HushCastPrefs.isWaitForFilteringBeforePlay(context))
    var open by remember { mutableStateOf<ReadySheet?>(null) }
    // Nothing is filtered on a station of originals.
    val asksAboutWaiting = onWait != null && !StationAudioProfile.fromStation(station).isOriginalAudioPreset

    SettingsGroupColumn {
        row { pos ->
            SettingsListItem(
                icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                label = stringResource(R.string.station_ready_ahead),
                description = aheadLabel(station.keepOfflineCount),
                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                index = pos.index,
                count = pos.count,
                onClick = { open = ReadySheet.AHEAD }
            )
        }
        if (asksAboutWaiting) {
            row { pos ->
                SettingsListItem(
                    icon = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
                    label = stringResource(R.string.station_ready_unfiltered),
                    description = stringResource(
                        when (station.wait) {
                            StationWait.SAME_AS_APP ->
                                if (appWaits) R.string.station_ready_same_wait else R.string.station_ready_same_play
                            StationWait.PLAY -> R.string.station_ready_play
                            StationWait.WAIT -> R.string.station_ready_wait
                        }
                    ),
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                    index = pos.index,
                    count = pos.count,
                    onClick = { open = ReadySheet.WAIT }
                )
            }
        }
    }
    when (open) {
        ReadySheet.AHEAD -> ChoiceSheet(onDismiss = { open = null }) { done ->
            DownloadAheadContent(draft(), appWaits, db, settingsRepository, onAhead, done)
        }
        ReadySheet.WAIT -> ChoiceSheet(onDismiss = { open = null }) { done ->
            WaitContent(station.wait, appWaits, onWait = { onWait?.invoke(it) }, onDone = done)
        }
        null -> Unit
    }
}

@Composable
private fun aheadLabel(ahead: Int?): String = when {
    ahead == null -> stringResource(R.string.station_editor_off)
    ahead <= StationModel.NEXT_EPISODE -> stringResource(R.string.station_ready_next)
    else -> pluralStringResource(R.plurals.station_keep_hours, ahead, ahead)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(onDismiss: () -> Unit, content: @Composable (done: () -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        content { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    }
}

@Composable
private fun ChoiceContent(title: String, onDone: () -> Unit, choices: @Composable () -> Unit, explanation: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 8.dp))
        choices()
        Column(
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) { explanation() }
        Button(onClick = onDone, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.common_done))
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, index: Int, count: Int, detail: String? = null, onClick: () -> Unit) {
    SettingsListItem(
        modifier = Modifier.semantics { role = Role.RadioButton },
        selected = selected,
        leadingContent = { RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp)) },
        label = label,
        trailingContent = detail?.let { { Text(it) } },
        index = index,
        count = count,
        onClick = onClick
    )
}

@Composable
internal fun DownloadAheadContent(
    draft: StationWithDetails,
    appWaits: Boolean,
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    onAhead: (Int?) -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val ahead = draft.station.keepOfflineCount?.coerceAtLeast(StationModel.NEXT_EPISODE)
    // A shared station can come with another number.
    val choices = listOf(null, StationModel.NEXT_EPISODE) +
        (listOf(3, 5, 10) + listOfNotNull(ahead?.takeIf { it > 0 })).distinct().sorted()
    ChoiceContent(
        title = stringResource(R.string.station_ready_ahead),
        onDone = onDone,
        choices = {
            SettingsGroupColumn(Modifier.selectableGroup()) {
                choices.forEach { choice ->
                    row { pos ->
                        Choice(
                            label = aheadLabel(choice),
                            selected = choice == ahead,
                            index = pos.index,
                            count = pos.count,
                            detail = choice?.takeIf { it > 0 }?.let {
                                stringResource(
                                    R.string.station_ready_about,
                                    formatStorage(context, StationDownloads.guessBytes(it * 3600))
                                )
                            },
                            onClick = { onAhead(choice) }
                        )
                    }
                }
            }
        },
        explanation = { AheadExplanation(draft, ahead, appWaits, db, settingsRepository) }
    )
}

@Composable
private fun AheadExplanation(
    draft: StationWithDetails,
    ahead: Int?,
    appWaits: Boolean,
    db: AppDatabase,
    settingsRepository: SettingsRepository
) {
    val filters = filtersHere(draft.station, settingsRepository)
    when {
        ahead == null -> {
            val waits = StationAudioProfile.fromStation(draft.station).waitsForFiltering(appWaits)
            SmallText(
                stringResource(
                    when {
                        // It only plays what's on the phone, so nothing starts, streams or waits.
                        draft.station.downloadedOnly -> R.string.station_keep_none
                        !filters -> R.string.station_keep_none_streams
                        waits -> R.string.station_ready_off_waits
                        filtersOncePlaying(settingsRepository) -> R.string.station_ready_off_plays
                        else -> R.string.station_keep_none_streams
                    }
                )
            )
        }
        ahead == StationModel.NEXT_EPISODE -> {
            SmallText(stringResource(R.string.station_ready_next_about))
            if (filters) CloudCost(stringResource(R.string.station_ready_cloud_next))
        }
        else -> HoursAhead(draft, filters, db, settingsRepository)
    }
}

/** Whether anything is filtered on this station, going by its own choices and then the app's. */
@Composable
private fun filtersHere(station: StationModel, settingsRepository: SettingsRepository): Boolean {
    val context = LocalContext.current
    val wordMuting by settingsRepository.hushCast.wordMutingEnabled.collectAsState(true)
    val adPolicy by settingsRepository.hushCast.adPolicyMode.collectAsState(AdPolicyMode.AUTO_SKIP)
    return remember(station, wordMuting, adPolicy) {
        AudioPolicyResolver.resolve(
            episodeId = null,
            episodeOverride = null,
            activeStation = StationAudioProfile.fromStation(station),
            podcastWordMuting = null,
            podcastProfanityLevel = null,
            podcastAdPolicy = null,
            podcastSpeed = null,
            globalWordMuting = wordMuting,
            globalFilters = HushCastPrefs.getFilterSettings(context),
            globalAdPolicy = adPolicy,
            globalSpeed = 1f,
            globalWaitForFiltering = false
        ).isAnyProtectionActive
    }
}

/** Whether an episode gets filtered once it plays: the settings [app.hushpod.manager.PlaybackAutoPrepare] goes by. */
@Composable
private fun filtersOncePlaying(settingsRepository: SettingsRepository): Boolean {
    val context = LocalContext.current
    val queued by settingsRepository.behavior.autoDownloadQueue.collectAsState(true)
    val played by settingsRepository.hushCast.autoDownloadUpNext.collectAsState(true)
    return HushCastPrefs.getAutoDownloadMethod(context) != DownloadAnalysisMethod.SKIP_ANALYSIS &&
        (queued || played || HushCastPrefs.isWorkerActive(context))
}

/** What the chosen hours come to right now, and what's in the way of more. */
@Composable
private fun HoursAhead(
    draft: StationWithDetails,
    filters: Boolean,
    db: AppDatabase,
    settingsRepository: SettingsRepository
) {
    val context = LocalContext.current
    val limitGb by settingsRepository.behavior.stationStorageGb.collectAsState(StationDownloads.DEFAULT_LIMIT_GB)
    val share by produceState<StationShare?>(null, draft, limitGb) {
        delay(250)
        value = withContext(Dispatchers.IO) { shareOf(context, draft, db, settingsRepository, limitGb) }
    }
    var choosingLimit by remember { mutableStateOf(false) }

    share?.let { ready ->
        val count = ready.episodes.size
        if (count > 0) {
            SmallText(
                pluralStringResource(
                    R.plurals.station_ready_hours_about, count, count,
                    formatCloudDuration(ready.seconds), formatStorage(context, ready.bytes)
                )
            )
        } else if (ready.stoppedBy == StoppedBy.NOTHING) {
            SmallText(stringResource(R.string.station_keep_nothing_coming))
        }
        when (ready.stoppedBy) {
            StoppedBy.LIMIT -> {
                SmallText(stringResource(R.string.station_keep_full, formatStorage(context, limitGb * StationDownloads.GB)))
                TextButton(onClick = { choosingLimit = true }) { Text(stringResource(R.string.station_keep_full_change)) }
            }
            StoppedBy.PHONE_FULL -> SmallText(stringResource(R.string.station_keep_phone_full))
            StoppedBy.NOTHING -> Unit
        }
        val newSeconds = ready.episodes.filterNot { it.saved }.sumOf { it.seconds }
        if (filters && newSeconds > 0) {
            CloudCost(stringResource(R.string.station_ready_cloud_hours, formatCloudDuration(newSeconds)))
        }
    }
    if (choosingLimit) {
        StationStorageSheet(db, settingsRepository, onStation = null, onDismiss = { choosingLimit = false })
    }
}

private suspend fun shareOf(
    context: Context,
    draft: StationWithDetails,
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    limitGb: Int
): StationShare? {
    val stations = db.stations().getActiveStationsSync()
        .map { if (it.station.id == draft.station.id) draft else it }
        .let { if (draft in it) it else it + draft }
    return StationPrewarmScheduler.plan(context, db, settingsRepository, stations, StationDownloads.limitBytes(limitGb))
        .shares[draft.station.id]
}

/** With the cloud on, what these episodes do to the hours. */
@Composable
private fun CloudCost(uses: String) {
    val context = LocalContext.current
    val mode by remember(context) { HushCastPrefs.workerModeFlow(context) }
        .collectAsState(HushCastPrefs.getWorkerMode(context))
    val plan by remember(context) { HushCastBillingGraph.entitlementRepository(context) }.entitlementState.collectAsState()
    if (mode != WorkerMode.HUSHCAST_CLOUD || !plan.hasActiveCloudAccess) return
    if (HushCastPrefs.getAutoDownloadMethod(context) != DownloadAnalysisMethod.AUTO) return
    val phoneReady = remember(context) { ModelManager(context).areWordMuteModelsReady() }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            Icons.Rounded.Bolt,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        SmallText(
            when {
                !plan.isOnLastHours -> uses
                phoneReady -> stringResource(R.string.station_keep_cloud_kept_phone)
                else -> stringResource(R.string.station_keep_cloud_kept_play)
            }
        )
    }
}

@Composable
internal fun WaitContent(wait: StationWait, appWaits: Boolean, onWait: (StationWait) -> Unit, onDone: () -> Unit) {
    ChoiceContent(
        title = stringResource(R.string.station_ready_unfiltered),
        onDone = onDone,
        choices = {
            SettingsGroupColumn(Modifier.selectableGroup()) {
                listOf(
                    StationWait.SAME_AS_APP to R.string.station_ready_same,
                    StationWait.PLAY to R.string.station_ready_play,
                    StationWait.WAIT to R.string.station_ready_wait
                ).forEach { (choice, label) ->
                    row { pos ->
                        Choice(stringResource(label), selected = choice == wait, pos.index, pos.count) { onWait(choice) }
                    }
                }
            }
        },
        explanation = {
            SmallText(
                stringResource(
                    when (wait) {
                        StationWait.SAME_AS_APP ->
                            if (appWaits) R.string.station_ready_same_wait_about else R.string.station_ready_same_play_about
                        StationWait.PLAY -> R.string.station_ready_play_about
                        StationWait.WAIT -> R.string.station_ready_wait_about
                    }
                )
            )
        }
    )
}
