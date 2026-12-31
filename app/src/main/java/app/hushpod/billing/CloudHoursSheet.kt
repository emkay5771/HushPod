package app.hushpod.billing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.ui.component.settings.SettingsGroupColumn
import app.hushpod.ui.component.settings.SettingsInfoRow
import app.hushpod.ui.component.settings.SettingsListItem
import kotlinx.coroutines.launch

/** Shows what used the cloud hours, whenever [CloudHours.open] asks for it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudHoursSheet(stationIds: Set<String>, onStation: (String) -> Unit, onShow: (String) -> Unit) {
    val context = LocalContext.current
    val open by CloudHours.open.collectAsState()
    var toppingUp by remember { mutableStateOf(false) }
    PaywallSheet(visible = toppingUp, topUp = true, onDismiss = { toppingUp = false })
    if (!open) return

    val plans = remember(context) { HushCastBillingGraph.entitlementRepository(context) }
    val plan by plans.entitlementState.collectAsState()
    val use by remember(context) { CloudHours.use(context) }.collectAsState()
    LaunchedEffect(plans) { runCatching { plans.refreshEntitlement() } }

    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun slideAway(then: () -> Unit = {}) {
        scope.launch { sheet.hide() }.invokeOnCompletion {
            CloudHours.open.value = false
            then()
        }
    }
    ModalBottomSheet(onDismissRequest = { CloudHours.open.value = false }, sheetState = sheet) {
        CloudHoursContent(
            plan = plan,
            use = use.inPeriod(CloudHours.period(plan)),
            stationIds = stationIds,
            onStation = { slideAway { onStation(it) } },
            onShow = { slideAway { onShow(it) } },
            onClose = { slideAway() },
            onTopUp = { slideAway { toppingUp = true } }
        )
    }
}

@Composable
internal fun CloudHoursContent(
    plan: CloudEntitlementState,
    use: CloudHoursUse,
    /** The stations that can still be opened. */
    stationIds: Set<String>,
    onStation: (String) -> Unit,
    onShow: (String) -> Unit,
    onClose: () -> Unit,
    onTopUp: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.hours_cloud_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                listOfNotNull(hoursLeftText(plan) + ".", hoursRenewText(plan)).joinToString(" "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HoursLeftBar(plan)
        }
        SettingsGroupColumn(header = stringResource(R.string.hours_use_title)) {
            val rows = use.rows(plan.usedSeconds)
            if (rows.isEmpty()) {
                row { pos ->
                    SettingsInfoRow(label = stringResource(R.string.hours_use_none), position = pos)
                }
            }
            rows.forEach { (key, seconds) ->
                row { pos ->
                    val stationId = DownloadStarter.stationId(key)
                    val origin = CloudHours.originOf(key)
                    val look = when {
                        stationId != null -> UseRow(Icons.Rounded.Radio, use.names[key], R.string.hours_use_station)
                        origin != null -> UseRow(Icons.Rounded.FileDownload, use.names[key], R.string.hours_use_show)
                        key == CloudHours.YOU -> UseRow(Icons.Rounded.Person, stringResource(R.string.hours_use_you), R.string.hours_use_you_desc)
                        key == CloudHours.AGAIN -> UseRow(Icons.Rounded.History, stringResource(R.string.hours_use_again), R.string.hours_use_again_desc)
                        else -> UseRow(Icons.Rounded.Devices, stringResource(R.string.hours_use_other), R.string.hours_use_other_desc)
                    }
                    val label = look.name ?: stringResource(look.about)
                    val about = stringResource(look.about).takeIf { look.name != null }
                    val time = formatCloudDuration(seconds)
                    val open: (() -> Unit)? = when {
                        stationId != null && stationId in stationIds -> ({ onStation(stationId) })
                        origin != null -> ({ onShow(origin) })
                        else -> null
                    }
                    if (open == null) {
                        SettingsInfoRow(label = label, description = about, icon = look.icon, trailing = time, position = pos)
                    } else {
                        SettingsListItem(
                            icon = { Icon(look.icon, contentDescription = null) },
                            label = label,
                            description = about,
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(time, style = MaterialTheme.typography.titleSmall)
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
                                }
                            },
                            index = pos.index,
                            count = pos.count,
                            onClick = open
                        )
                    }
                }
            }
        }
        if (plan.hasActiveCloudAccess) {
            val hours = plan.keptSeconds / 3600
            Text(
                pluralStringResource(if (plan.isOnLastHours) R.plurals.hours_kept_now else R.plurals.hours_kept_later, hours, hours),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onClose) { Text(stringResource(R.string.hours_close)) }
            Button(onClick = onTopUp) { Text(stringResource(R.string.hours_top_up)) }
        }
    }
}

private class UseRow(val icon: ImageVector, val name: String?, val about: Int)

@Composable
private fun hoursLeftText(plan: CloudEntitlementState): String = stringResource(
    R.string.hours_left_of,
    formatCloudDuration(plan.remainingSeconds),
    formatCloudDuration(plan.totalAvailableSeconds)
)

@Composable
private fun HoursLeftBar(plan: CloudEntitlementState) {
    val total = plan.totalAvailableSeconds.coerceAtLeast(1)
    LinearProgressIndicator(
        progress = { (plan.remainingSeconds.toFloat() / total).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth()
    )
}

/** "Cloud hours" on the Filtering page. */
@Composable
fun CloudHoursSetting(plan: CloudEntitlementState, index: Int, count: Int) {
    val context = LocalContext.current
    val suffix = when {
        plan.isGrace -> stringResource(R.string.billing_grace_suffix)
        plan.isStale -> stringResource(R.string.billing_stale_suffix)
        else -> null
    }
    SettingsListItem(
        icon = { Icon(Icons.Rounded.Bolt, contentDescription = null) },
        label = listOfNotNull(stringResource(R.string.hours_cloud_title), suffix?.trim()).joinToString(" "),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val date = renewalDate(context, plan)
                Text(
                    if (date == null) {
                        hoursLeftText(plan)
                    } else {
                        stringResource(
                            R.string.hours_left_until,
                            formatCloudDuration(plan.remainingSeconds),
                            formatCloudDuration(plan.totalAvailableSeconds),
                            date
                        )
                    }
                )
                HoursLeftBar(plan)
            }
        },
        trailingContent = {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        },
        index = index,
        count = count,
        onClick = { CloudHours.open.value = true }
    )
}

/** What each "Filter new downloads" choice does with the cloud hours. */
@Composable
fun newDownloadsText(method: DownloadAnalysisMethod, plan: CloudEntitlementState, phoneReady: Boolean): String {
    val date = renewalDate(LocalContext.current, plan)
    val hours = plan.keptSeconds / 3600
    return when (method) {
        DownloadAnalysisMethod.ON_DEVICE -> stringResource(R.string.filter_new_phone_desc)
        DownloadAnalysisMethod.SKIP_ANALYSIS -> stringResource(R.string.filter_new_skip_desc)
        else -> when {
            !plan.isOnLastHours -> pluralStringResource(
                if (phoneReady) R.plurals.filter_new_auto_phone else R.plurals.filter_new_auto_play, hours, hours
            )
            date != null && phoneReady -> stringResource(R.string.filter_new_kept_phone, date)
            date != null -> stringResource(R.string.filter_new_kept_play, date)
            phoneReady -> stringResource(R.string.filter_new_kept_phone_no_date)
            else -> stringResource(R.string.filter_new_kept_play_no_date)
        }
    }
}
