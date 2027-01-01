package app.hushpod.ui.scanner

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.scanner.StationDownloads
import app.hushpod.scanner.StationPrewarmScheduler
import app.hushpod.scanner.StoppedBy
import app.hushpod.ui.component.settings.SettingsGroupColumn
import app.hushpod.ui.component.settings.SettingsInfoRow
import app.hushpod.ui.component.settings.SettingsListItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MB = 1_000_000L

/** "3 GB", "1.4 GB" or "290 MB", in the phone's language. */
internal fun formatStorage(context: Context, bytes: Long): String {
    val locale = ULocale.forLocale(context.resources.configuration.locales[0])
    val number = NumberFormat.getInstance(locale).apply { maximumFractionDigits = 1 }
    val measure = if (bytes >= 995 * MB) {
        Measure(bytes / StationDownloads.GB.toDouble(), MeasureUnit.GIGABYTE)
    } else {
        val mb = (bytes + MB / 2) / MB
        Measure(if (mb >= 100) (mb + 5) / 10 * 10 else mb.coerceAtLeast(1), MeasureUnit.MEGABYTE)
    }
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT, number).formatMeasures(measure)
}

@Composable
internal fun SmallText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/** What stations have on the phone, by station ID, and whether there's room for more. */
private class StationStorage(
    val bytesByStation: Map<String, Long>,
    val stations: List<StationWithDetails>,
    val stoppedBy: StoppedBy
) {
    val bytes: Long get() = bytesByStation.values.sum()
}

@Composable
private fun rememberStationStorage(
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    limitGb: Int
): StationStorage? {
    val context = LocalContext.current
    val stations by remember(db) { db.stations().observeActiveStations() }.collectAsState(null)
    val downloads by remember(db) { db.podcastEpisodeDownloads().savedByStations() }.collectAsState(null)
    val stationsOn by settingsRepository.scanner.scannerEnabled.collectAsState(true)
    val storage by produceState<StationStorage?>(null, stations, downloads, stationsOn, limitGb) {
        val all = stations ?: return@produceState
        val saved = downloads ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val shares = StationPrewarmScheduler.plan(
                context, db, settingsRepository,
                if (stationsOn) all else emptyList(),
                StationDownloads.limitBytes(limitGb)
            ).shares.values
            StationStorage(
                bytesByStation = saved.groupBy { DownloadStarter.stationId(it.startedBy).orEmpty() }
                    .mapValues { (_, list) -> list.sumOf { it.size } },
                stations = all,
                stoppedBy = when {
                    shares.any { it.stoppedBy == StoppedBy.PHONE_FULL } -> StoppedBy.PHONE_FULL
                    // Only once what fits is on the phone: until then there's still something to download.
                    shares.any { it.stoppedBy == StoppedBy.LIMIT } &&
                        shares.all { share -> share.episodes.all { it.saved } } -> StoppedBy.LIMIT
                    else -> StoppedBy.NOTHING
                }
            )
        }
    }
    return storage
}

/** "Storage for stations" in Downloads and storage, with the sheet it opens. */
@Composable
internal fun StationStorageSetting(
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    index: Int,
    count: Int
) {
    val context = LocalContext.current
    val limitGb by settingsRepository.behavior.stationStorageGb.collectAsState(StationDownloads.DEFAULT_LIMIT_GB)
    val storage = rememberStationStorage(db, settingsRepository, limitGb)
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StationWithDetails?>(null) }
    var sharing by remember { mutableStateOf<StationWithDetails?>(null) }
    val limitBytes = StationDownloads.limitBytes(limitGb)

    SettingsListItem(
        icon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
        label = stringResource(R.string.station_storage_title),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val used = storage?.bytes ?: 0L
                val usedText = if (used == 0L) stringResource(R.string.station_storage_nothing) else formatStorage(context, used)
                val limitText = limitBytes?.let { formatStorage(context, it) }
                Text(
                    when {
                        storage?.stoppedBy == StoppedBy.PHONE_FULL -> stringResource(R.string.station_storage_phone_full)
                        limitText == null && used == 0L -> stringResource(R.string.station_storage_no_limit)
                        limitText == null -> stringResource(R.string.station_storage_used_no_limit, usedText)
                        storage?.stoppedBy == StoppedBy.LIMIT -> stringResource(R.string.station_storage_full, limitText)
                        used == 0L -> stringResource(R.string.station_storage_up_to, limitText)
                        else -> stringResource(R.string.station_storage_used, usedText, limitText)
                    }
                )
                if (limitBytes != null && used > 0L && storage?.stoppedBy != StoppedBy.PHONE_FULL) {
                    LinearProgressIndicator(
                        progress = {
                            if (storage?.stoppedBy == StoppedBy.LIMIT) 1f else (used.toFloat() / limitBytes).coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
        index = index,
        count = count,
        onClick = { open = true }
    )

    if (open) {
        StationStorageSheet(
            db = db,
            settingsRepository = settingsRepository,
            onStation = {
                open = false
                editing = it
            },
            onDismiss = { open = false }
        )
    }
    editing?.let { details ->
        StationEditorSheet(
            details = details,
            allStations = storage?.stations.orEmpty(),
            db = db,
            settingsRepository = settingsRepository,
            onSaved = { editing = null },
            onDeleted = { editing = null },
            onShare = {
                editing = null
                sharing = it
            },
            onDismiss = { editing = null }
        )
    }
    sharing?.let { StationShareSheet(details = it, db = db, onDismiss = { sharing = null }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StationStorageSheet(
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    onStation: ((StationWithDetails) -> Unit)?,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        StationStorageContent(db, settingsRepository, onStation)
    }
}

@Composable
internal fun StationStorageContent(
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    onStation: ((StationWithDetails) -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val limitGb by settingsRepository.behavior.stationStorageGb.collectAsState(StationDownloads.DEFAULT_LIMIT_GB)
    val storage = rememberStationStorage(db, settingsRepository, limitGb)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.station_storage_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.station_storage_about),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SettingsGroupColumn {
            StationDownloads.LIMITS_GB.forEach { gb ->
                val bytes = StationDownloads.limitBytes(gb)
                row { pos ->
                    SettingsListItem(
                        modifier = Modifier.semantics { role = Role.RadioButton },
                        selected = gb == limitGb,
                        leadingContent = { RadioButton(selected = gb == limitGb, onClick = null, modifier = Modifier.padding(8.dp)) },
                        label = if (bytes == null) stringResource(R.string.station_storage_no_limit) else formatStorage(context, bytes),
                        trailingContent = bytes?.let {
                            { Text(stringResource(R.string.station_storage_hours, StationDownloads.hoursIn(it))) }
                        },
                        index = pos.index,
                        count = pos.count,
                        onClick = {
                            scope.launch {
                                settingsRepository.behavior.setStationStorageGb(gb)
                                StationPrewarmScheduler.enqueueAsync(context, now = true)
                            }
                        }
                    )
                }
            }
        }
        val rows = storage?.let { now ->
            now.stations
                .map { it to (now.bytesByStation[it.station.id] ?: 0L) }
                .filter { (details, bytes) -> bytes > 0L || (details.station.keepOfflineCount ?: 0) > 0 }
                .sortedByDescending { it.second }
        }.orEmpty()
        val known = storage?.stations.orEmpty().mapTo(HashSet()) { it.station.id }
        val deletedBytes = storage?.bytesByStation.orEmpty().filterKeys { it !in known }.values.sum()
        if (rows.isNotEmpty() || deletedBytes > 0L) {
            SettingsGroupColumn(header = stringResource(R.string.station_storage_now)) {
                rows.forEach { (details, bytes) ->
                    row { pos ->
                        val size = if (bytes > 0L) formatStorage(context, bytes) else stringResource(R.string.station_storage_nothing)
                        if (onStation == null) {
                            SettingsInfoRow(label = details.station.name, description = size, position = pos)
                        } else {
                            SettingsListItem(
                                label = details.station.name,
                                description = size,
                                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                                index = pos.index,
                                count = pos.count,
                                onClick = { onStation(details) }
                            )
                        }
                    }
                }
                if (deletedBytes > 0L) {
                    row { pos ->
                        SettingsInfoRow(
                            label = stringResource(R.string.station_storage_deleted),
                            description = formatStorage(context, deletedBytes),
                            position = pos
                        )
                    }
                }
            }
        }
        SmallText(stringResource(R.string.station_storage_removed), Modifier.padding(horizontal = 8.dp))
    }
}
