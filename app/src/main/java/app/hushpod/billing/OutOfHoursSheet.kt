package app.hushpod.billing

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.engine.ModelManager
import app.hushpod.manager.DatabaseManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Offers a top-up or this phone after the cloud turned an episode down. [quiet] is false while something
 * else has the screen, such as the setup wizard.
 */
@Composable
fun OutOfHoursChoice(quiet: Boolean) {
    if (!HushCastCloudFeature.enabled) return
    val context = LocalContext.current
    val state by remember(context) { OutOfHours.state(context) }.collectAsState()
    val plan by remember(context) { HushCastBillingGraph.entitlementRepository(context) }.entitlementState.collectAsState()
    val nothingOpen = quiet && LocalWindowInfo.current.isWindowFocused
    var showing by remember { mutableStateOf(false) }
    var toppingUp by remember { mutableStateOf(false) }
    val startNow = rememberStartPlanNow(plan, loadPrices = state.open)

    LaunchedEffect(state.open, nothingOpen) {
        if (!state.open) {
            showing = false
        } else if (nothingOpen) {
            // A second download can be turned down right after the first, so wait and mention both.
            delay(SETTLE_MS)
            showing = true
        }
    }

    if (showing && !startNow.choosing) {
        val title by produceState<String?>(null, state.waiting) {
            value = state.waiting.singleOrNull()?.let { id ->
                withContext(Dispatchers.IO) {
                    runCatching { DatabaseManager.build(context).podcastEpisodes().getSyncNullable(id)?.episode?.title }.getOrNull()
                }
            }
        }
        OutOfHoursSheet(
            plan = plan,
            waiting = state.waiting.size,
            episodeTitle = title,
            keepsFiltering = state.keepsFiltering,
            phoneReady = remember { ModelManager(context).areWordMuteModelsReady() },
            startNow = startNow,
            onTopUp = {
                OutOfHours.close(context)
                toppingUp = true
            },
            onUsePhone = { OutOfHours.usePhone(context) },
            onNotNow = { OutOfHours.notNow(context) },
        )
    }
    PaywallSheet(visible = toppingUp, topUp = true, onDismiss = { toppingUp = false })
}

private const val SETTLE_MS = 800L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutOfHoursSheet(
    plan: CloudEntitlementState,
    waiting: Int,
    episodeTitle: String?,
    keepsFiltering: Boolean,
    phoneReady: Boolean,
    startNow: StartPlanNow,
    onTopUp: () -> Unit,
    onUsePhone: () -> Unit,
    onNotNow: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun slideAway(then: () -> Unit) {
        scope.launch { sheet.hide() }.invokeOnCompletion { then() }
    }
    ModalBottomSheet(onDismissRequest = onNotNow, sheetState = sheet) {
        OutOfHoursContent(
            plan, waiting, episodeTitle, keepsFiltering, phoneReady,
            onTopUp = { slideAway(onTopUp) },
            onUsePhone = { slideAway(onUsePhone) },
            onNotNow = { slideAway(onNotNow) },
            startNow = startNow,
        )
    }
}

@Composable
internal fun OutOfHoursContent(
    plan: CloudEntitlementState,
    waiting: Int,
    episodeTitle: String?,
    keepsFiltering: Boolean,
    phoneReady: Boolean,
    onTopUp: () -> Unit,
    onUsePhone: () -> Unit,
    onNotNow: () -> Unit,
    startNow: StartPlanNow? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(
                when {
                    plan.remainingSeconds > 0 -> R.string.hours_out_title_short
                    plan.isTrial -> R.string.trial_out_title
                    else -> R.string.hours_out_title
                }
            ),
            style = MaterialTheme.typography.headlineSmall,
        )
        val happened = when {
            keepsFiltering -> stringResource(R.string.hours_out_kept)
            waiting == 1 && episodeTitle != null -> stringResource(R.string.hours_out_saved_title, episodeTitle)
            else -> pluralStringResource(R.plurals.hours_out_saved, waiting.coerceAtLeast(1), waiting.coerceAtLeast(1))
        }
        val left = if (plan.remainingSeconds > 0) {
            stringResource(R.string.hours_out_left, formatCloudDuration(plan.remainingSeconds))
        } else {
            null
        }
        Text(
            text = listOfNotNull(happened, left, hoursRenewText(plan) ?: trialEndsText(plan)).joinToString(" "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LatePaymentNotice(plan)
        startNow?.trialPlan?.let {
            StartNowCard(
                plan = it,
                canceled = !plan.autoRenewing,
                busy = startNow.busy,
                onStart = { startNow.start(it) },
                onOther = startNow::choosePlan,
            )
        }
        if (!keepsFiltering) {
            HoursOption(
                icon = Icons.Rounded.Smartphone,
                title = stringResource(R.string.hours_out_phone),
                description = stringResource(if (phoneReady) R.string.hours_out_phone_desc else R.string.hours_out_phone_desc_files),
                onClick = onUsePhone,
            )
        }
        HoursOption(
            icon = Icons.Rounded.Bolt,
            title = stringResource(R.string.hours_top_up),
            description = stringResource(R.string.hours_out_top_up_desc),
            onClick = onTopUp,
        )
        TextButton(onClick = onNotNow, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.plus_launch_dismiss))
        }
    }
}

@Composable
internal fun HoursOption(icon: ImageVector, title: String, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** When the monthly hours come back, or nothing if the plan doesn't renew. */
@Composable
internal fun hoursRenewText(plan: CloudEntitlementState): String? {
    val context = LocalContext.current
    val date = renewalDate(context, plan) ?: return null
    if (!plan.isTrial) return stringResource(R.string.hours_renew, date)
    val hours = HushCastPlans.defaultPlans.firstOrNull { it.id == plan.planId }?.monthlyHours ?: return null
    return pluralStringResource(R.plurals.trial_hours_start, hours, hours, date)
}

/** After canceling a trial, nothing starts when it ends. */
@Composable
private fun trialEndsText(plan: CloudEntitlementState): String? {
    val end = plan.periodEndEpochSec?.takeIf { plan.isTrial && !plan.autoRenewing } ?: return null
    return stringResource(R.string.trial_canceled, formatEpochDate(LocalContext.current, end))
}

internal fun renewalDate(context: Context, plan: CloudEntitlementState): String? =
    plan.periodEndEpochSec
        ?.takeIf { it > System.currentTimeMillis() / 1000L && plan.autoRenewing && !plan.isLate }
        ?.let { formatEpochDate(context, it) }
