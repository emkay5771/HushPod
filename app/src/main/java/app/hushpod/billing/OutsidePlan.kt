package app.hushpod.billing

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.desktop.StripePlan
import kotlinx.coroutines.launch

/**
 * A plan from the GitHub version, for the Google Play version: the account can be moved there with a
 * recovery key. Google's rules allow saying that it was bought outside Google Play and stopping it, but
 * not where to buy one.
 */
@Stable
class OutsidePlan internal constructor(
    val plan: StripePlan?,
    private val googlePlanRuns: Boolean,
    internal val busy: Boolean,
    internal val onStop: () -> Unit
) {
    /** Buying a plan here would add a second one. */
    val blocksPlans: Boolean get() = plan != null && !googlePlanRuns

    /** Both plans run, and the other one will charge again. */
    val paysTwice: Boolean get() = plan?.renews == true && googlePlanRuns
}

/** @param onEnded the plan ended right away, so there's room for a new one. */
@Composable
fun rememberOutsidePlan(entitlement: CloudEntitlementState, onEnded: () -> Unit = {}): OutsidePlan {
    if (!HushCastBillingGraph.managesSubscriptionsInPlay) return remember { OutsidePlan(null, false, false) {} }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { HushCastBillingGraph.entitlementRepository(context) }
    var plan by remember { mutableStateOf(outsidePlanOf(entitlement)) }
    var asking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val googlePlanRuns = entitlement.provider == "PLAY" && entitlement.hasSubscription

    LaunchedEffect(entitlement.provider, entitlement.planId, entitlement.status) {
        // Without an account there's nothing to look up, and asking would make one.
        if (repo.getUserId() != null) repo.fetchStripePlan().onSuccess { plan = it }
    }

    val current = plan
    if (asking && current != null) {
        StopDialog(
            plan = current,
            googlePlanId = entitlement.planId.takeIf { googlePlanRuns },
            busy = busy,
            onDismiss = { if (!busy) asking = false },
            onConfirm = {
                busy = true
                scope.launch {
                    repo.turnOffStripeRenewal()
                        .onSuccess {
                            plan = it
                            if (it == null && !googlePlanRuns) {
                                Toast.makeText(context, resources.getString(R.string.outside_ended), Toast.LENGTH_LONG).show()
                                onEnded()
                            }
                        }
                        .onFailure {
                            Toast.makeText(context, resources.getString(R.string.outside_error), Toast.LENGTH_LONG).show()
                        }
                    busy = false
                    asking = false
                }
            }
        )
    }
    return OutsidePlan(current, googlePlanRuns, busy) { asking = true }
}

/** What the saved plan already says, for until the server answers or when it can't be reached. */
internal fun outsidePlanOf(entitlement: CloudEntitlementState): StripePlan? {
    val unended = entitlement.hasSubscription || entitlement.status == "ON_HOLD" || entitlement.status == "PAUSED"
    if (entitlement.provider != "STRIPE" || !unended) return null
    return StripePlan(
        planId = entitlement.planId,
        status = entitlement.status,
        isTrial = entitlement.isTrial,
        renews = entitlement.autoRenewing,
        endsEpochSec = entitlement.periodEndEpochSec
    )
}

/** What the person can do with a plan from outside Google Play. [onTopUp] is null where top-ups are already shown. */
@Composable
internal fun OutsidePlanNotice(outside: OutsidePlan, onTopUp: (() -> Unit)?) {
    val plan = outside.plan ?: return
    val context = LocalContext.current
    val date = plan.endsEpochSec?.let { remember(it, context) { formatEpochDate(context, it) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            outside.paysTwice -> NoticeCard(
                title = stringResource(R.string.outside_two),
                text = listOfNotNull(
                    stringResource(R.string.outside_two_text, planName(plan.planId)),
                    if (plan.isUnpaid || date == null) null else stringResource(R.string.outside_two_renews, date)
                ).joinToString(" ")
            ) {
                Button(enabled = !outside.busy, onClick = outside.onStop, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.outside_two_off))
                }
            }
            plan.isUnpaid -> NoticeCard(
                title = stringResource(R.string.outside_late),
                text = listOfNotNull(
                    stringResource(R.string.outside_late_text),
                    if (plan.status == "GRACE") null else stringResource(R.string.outside_late_hold)
                ).joinToString(" ")
            ) {
                Button(enabled = !outside.busy, onClick = outside.onStop, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.outside_end))
                }
                Text(
                    stringResource(R.string.outside_end_after),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            plan.renews -> {
                NoticeCard(
                    title = if (date == null) stringResource(R.string.outside_bought) else stringResource(R.string.outside_renews, date),
                    text = if (date == null) null else stringResource(R.string.outside_bought)
                )
            }
            else -> NoticeCard(
                title = if (date == null) stringResource(R.string.outside_off_done) else stringResource(R.string.outside_ends, date),
                text = stringResource(R.string.outside_ends_text)
            )
        }
        if (outside.paysTwice) return@Column
        onTopUp?.let {
            HoursOption(
                icon = Icons.Rounded.Bolt,
                title = stringResource(R.string.hours_top_up),
                description = stringResource(R.string.hours_out_top_up_desc),
                onClick = it
            )
        }
        if (plan.renews && !plan.isUnpaid) {
            HoursOption(
                icon = Icons.Rounded.Block,
                title = stringResource(R.string.outside_off),
                description = if (date == null) stringResource(R.string.outside_off_desc_no_date) else stringResource(R.string.outside_off_desc, date),
                onClick = outside.onStop
            )
        }
    }
}

@Composable
private fun planName(planId: String): String {
    val resources = LocalResources.current
    return HushCastPlans.defaultPlans.firstOrNull { it.id == planId }?.titleText(resources) ?: planId
}

@Composable
private fun StopDialog(plan: StripePlan, googlePlanId: String?, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    val title: String
    val text: String
    val yes: String
    val no: String
    if (googlePlanId != null) {
        title = stringResource(R.string.outside_two_ask)
        text = stringResource(R.string.outside_two_ask_text, planName(plan.planId), planName(googlePlanId))
        yes = stringResource(R.string.outside_off_yes)
        no = stringResource(R.string.plus_launch_dismiss)
    } else if (plan.isUnpaid) {
        title = stringResource(R.string.outside_end_ask)
        text = stringResource(R.string.outside_end_ask_text)
        yes = stringResource(R.string.outside_end_yes)
        no = stringResource(R.string.plus_launch_dismiss)
    } else {
        title = stringResource(R.string.outside_off_ask)
        text = plan.endsEpochSec?.let {
            stringResource(R.string.outside_off_ask_text, planName(plan.planId), formatEpochDate(context, it))
        } ?: stringResource(R.string.outside_off_ask_text_no_date, planName(plan.planId))
        yes = stringResource(R.string.outside_off_yes)
        no = stringResource(R.string.outside_off_no)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { Button(enabled = !busy, onClick = onConfirm) { Text(yes) } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(no) } }
    )
}
