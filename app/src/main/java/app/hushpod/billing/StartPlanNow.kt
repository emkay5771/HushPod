package app.hushpod.billing

import android.content.Context
import android.content.res.Resources
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.WorkerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Where the person is after choosing to start a plan before the free trial ends. */
internal sealed interface StartStep {
    data object Choosing : StartStep
    data class Asking(val plan: SubscriptionPlan) : StartStep
    data class Declined(val plan: SubscriptionPlan) : StartStep
    data class Started(val plan: SubscriptionPlan, val hours: Int, val waiting: Int) : StartStep
}

/** Starts a plan before the free trial ends. [plans] is empty when that isn't possible, and then nothing offers it. */
@Stable
class StartPlanNow internal constructor(
    val plans: List<SubscriptionPlan>,
    /** The plan the trial belongs to. */
    val trialPlan: SubscriptionPlan?,
    val busy: Boolean,
    internal val step: StartStep?,
    private val onChoose: () -> Unit,
    private val onStart: (SubscriptionPlan) -> Unit
) {
    val choosing: Boolean get() = step == StartStep.Choosing

    fun choosePlan() = onChoose()

    fun start(plan: SubscriptionPlan) {
        if (!busy) onStart(plan)
    }
}

/**
 * Also shows what follows after a tap: the plans to choose from, our own question when the store doesn't
 * ask, and how it went.
 *
 * @param loadPrices asks the store for today's prices. Off while nothing shows them yet.
 * @param onFinished the plan has started, and the person has closed the screen that says so.
 */
@Composable
fun rememberStartPlanNow(
    entitlement: CloudEntitlementState,
    loadPrices: Boolean = true,
    onFinished: (CloudEntitlementState) -> Unit = {}
): StartPlanNow {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val provider = remember(context) { HushCastBillingGraph.billingProvider(context) }
    val storePlans by provider.availablePlans.collectAsStateWithLifecycle()
    val plans = remember(storePlans, entitlement) { HushCastPlans.startableNow(storePlans, entitlement, provider.store) }
    var step by remember { mutableStateOf<StartStep?>(null) }
    var busy by remember { mutableStateOf(false) }
    var awaiting by remember { mutableStateOf<Awaited?>(null) }

    LaunchedEffect(entitlement.isTrial, loadPrices) {
        if (entitlement.isTrial && loadPrices) provider.refreshCatalog()
    }

    fun finish(plan: SubscriptionPlan, now: CloudEntitlementState, waiting: Int) {
        useCloudAfterPurchase(context)
        // It can be another plan than the tap was for, when the trial had just ended by itself.
        val started = storePlans.firstOrNull { it.id == now.planId } ?: plan
        step = StartStep.Started(started, now.remainingSeconds / 3600, waiting)
    }

    fun say(text: Int) = Toast.makeText(context, resources.getString(text), Toast.LENGTH_LONG).show()

    fun pay(plan: SubscriptionPlan) {
        val activity = context.findActivity() ?: return say(R.string.billing_no_activity)
        val waiting = waitingEpisodes(context)
        busy = true
        scope.launchPurchase(
            call = { provider.startNow(activity, plan.id, if (provider.asksBeforeStarting) StartQuestion.of(plan, resources).asOneText() else null) },
            onResult = { result ->
                busy = false
                when (result) {
                    is PurchaseResult.Success -> if (result.entitlement.isTrial) {
                        step = null
                        say(R.string.trial_not_started)
                    } else {
                        finish(plan, result.entitlement, waiting)
                    }
                    is PurchaseResult.PendingExternalCheckout -> {
                        step = null
                        awaiting = Awaited(plan, entitlement, waiting)
                    }
                    PurchaseResult.Declined -> step = StartStep.Declined(plan)
                    is PurchaseResult.Pending -> {
                        step = null
                        say(if (provider.asksBeforeStarting) R.string.billing_not_seen_yet else R.string.billing_purchase_pending)
                    }
                    is PurchaseResult.Failure -> {
                        Log.w("HushPodBilling", result.message, result.cause)
                        step = null
                        Toast.makeText(context, result.problem.text(resources), Toast.LENGTH_LONG).show()
                    }
                    PurchaseResult.Cancelled, is PurchaseResult.Booked -> Unit
                }
            }
        )
    }

    // Back from the bank's page.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val awaited = awaiting ?: return@LifecycleEventEffect
        awaiting = null
        busy = true
        say(R.string.billing_checking)
        scope.launch {
            val now = waitForPurchase(awaited.before, topUp = false) { provider.restorePurchases() }
            busy = false
            if (now != null) finish(awaited.plan, now, awaited.waiting) else say(R.string.billing_not_seen_yet)
        }
    }

    fun start(plan: SubscriptionPlan) {
        if (provider.asksBeforeStarting) step = StartStep.Asking(plan) else pay(plan)
    }

    val addCard = rememberManageSubscription(entitlement, toAddCard = true)
    when (val now = step) {
        null -> Unit
        StartStep.Choosing -> ChoosePlanSheet(
            plans = plans,
            trialPlanId = entitlement.planId,
            busy = busy,
            onStart = ::start,
            onDismiss = { step = null }
        )
        is StartStep.Asking -> AskToStart(now.plan, busy, onPay = { pay(now.plan) }, onDismiss = { if (!busy) step = null })
        is StartStep.Declined -> StartDeclined(
            busy = busy,
            onAgain = { pay(now.plan) },
            onOtherCard = addCard?.let { open -> { step = null; open() } },
            onDismiss = { if (!busy) step = null }
        )
        is StartStep.Started -> PlanStartedSheet(now, onDismiss = {
            step = null
            onFinished(entitlement)
        })
    }

    return StartPlanNow(
        plans = plans,
        trialPlan = plans.firstOrNull { it.id == entitlement.planId },
        busy = busy,
        step = step,
        onChoose = { step = StartStep.Choosing },
        onStart = ::start
    )
}

private data class Awaited(val plan: SubscriptionPlan, val before: CloudEntitlementState, val waiting: Int)

private fun CoroutineScope.launchPurchase(call: suspend () -> PurchaseResult, onResult: (PurchaseResult) -> Unit) {
    launch { onResult(call()) }
}

/** Episodes that start by themselves once there are hours. */
private fun waitingEpisodes(context: Context): Int =
    if (HushCastPrefs.getWorkerMode(context) == WorkerMode.HUSHCAST_CLOUD) OutOfHours.state(context).value.waiting.size else 0

private fun storeText(inPlay: Int, elsewhere: Int): Int =
    if (HushCastBillingGraph.managesSubscriptionsInPlay) inPlay else elsewhere

/** The offer on the out-of-hours screen. */
@Composable
internal fun StartNowCard(plan: SubscriptionPlan, canceled: Boolean, busy: Boolean, onStart: () -> Unit, onOther: () -> Unit) {
    val resources = LocalResources.current
    NoticeCard(
        title = stringResource(if (canceled) R.string.trial_keep_going else R.string.trial_no_wait),
        text = pluralStringResource(
            storeText(R.plurals.trial_offer_play, R.plurals.trial_offer),
            plan.monthlyHours, plan.monthlyHours, plan.titleText(resources), plan.priceToday
        ),
        bottom = 8.dp
    ) {
        Button(enabled = !busy, onClick = onStart, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.trial_start_now, plan.titleText(resources)))
        }
        TextButton(enabled = !busy, onClick = onOther, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.trial_other_plan))
        }
    }
}

/** The same two choices on the plan page. */
@Composable
internal fun StartNowRows(start: StartPlanNow) {
    val resources = LocalResources.current
    val plan = start.trialPlan ?: return
    HoursOption(
        icon = Icons.Rounded.Bolt,
        title = stringResource(R.string.trial_start_now, plan.titleText(resources)),
        description = pluralStringResource(R.plurals.trial_start_now_desc, plan.monthlyHours, plan.monthlyHours, plan.priceToday),
        onClick = { start.start(plan) }
    )
    HoursOption(
        icon = Icons.Rounded.SwapHoriz,
        title = stringResource(R.string.trial_other_plan),
        description = start.plans.filter { it.id != plan.id }
            .joinToString(" · ") { "${it.titleText(resources)}: ${it.hoursText(resources)}" },
        onClick = start::choosePlan
    )
}

/** A highlighted note with its own buttons. [bottom] is smaller when it ends with a text button, which has its own space. */
@Composable
internal fun NoticeCard(title: String, text: String?, bottom: Dp = 16.dp, actions: (@Composable () -> Unit)? = null) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            actions?.let {
                Column(modifier = Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { it() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoosePlanSheet(
    plans: List<SubscriptionPlan>,
    trialPlanId: String,
    busy: Boolean,
    onStart: (SubscriptionPlan) -> Unit,
    onDismiss: () -> Unit
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        ChoosePlanContent(plans, trialPlanId, busy, onStart, onBack = {
            scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
        })
    }
}

@Composable
internal fun ChoosePlanContent(
    plans: List<SubscriptionPlan>,
    trialPlanId: String,
    busy: Boolean,
    onStart: (SubscriptionPlan) -> Unit,
    onBack: () -> Unit
) {
    val resources = LocalResources.current
    var picked by remember { mutableStateOf(trialPlanId) }
    val plan = plans.firstOrNull { it.id == picked } ?: plans.firstOrNull() ?: return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_action_back))
            }
            Text(stringResource(R.string.trial_choose_title), style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            stringResource(R.string.trial_choose_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PlanPicker(
            plans = plans,
            selectedPlanId = plan.id,
            currentPlanId = trialPlanId,
            currentLabel = stringResource(R.string.trial_your_trial),
            enabled = !busy,
            onSelect = { picked = it }
        )
        Button(enabled = !busy, onClick = { onStart(plan) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.trial_start_now_price, plan.titleText(resources), plan.priceToday))
        }
        Text(
            startNowTerms(plan),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** What is paid today and what follows, for next to the button. */
@Composable
internal fun startNowTerms(plan: SubscriptionPlan): String = pluralStringResource(
    storeText(R.plurals.trial_terms_play, R.plurals.trial_terms), plan.monthlyHours, plan.monthlyHours, plan.priceToday
)

/** Our own question before the card is charged. The same words are kept with the payment. */
internal data class StartQuestion(val title: String, val text: String, val pay: String) {
    fun asOneText() = "$title $text [$pay]"

    companion object {
        fun of(plan: SubscriptionPlan, resources: Resources) = StartQuestion(
            title = resources.getString(R.string.trial_ask_title, plan.titleText(resources)),
            text = resources.getQuantityString(R.plurals.trial_ask_text, plan.monthlyHours, plan.monthlyHours, plan.priceToday),
            pay = resources.getString(R.string.trial_ask_pay, plan.priceToday)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AskToStart(plan: SubscriptionPlan, busy: Boolean, onPay: () -> Unit, onDismiss: () -> Unit) {
    val question = StartQuestion.of(plan, LocalResources.current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(question.title) },
        text = { Text(question.text) },
        confirmButton = {
            Button(enabled = !busy, onClick = onPay) {
                if (busy) {
                    LoadingIndicator(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(question.pay)
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_action_cancel)) }
        }
    )
}

@Composable
private fun StartDeclined(busy: Boolean, onAgain: () -> Unit, onOtherCard: (() -> Unit)?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.trial_declined_title)) },
        text = { Text(stringResource(R.string.trial_declined_text)) },
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Button(enabled = !busy, onClick = onAgain, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.trial_declined_again))
                }
                if (onOtherCard != null) {
                    TextButton(enabled = !busy, onClick = onOtherCard, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.trial_declined_card))
                    }
                }
                TextButton(enabled = !busy, onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.plus_launch_dismiss))
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlanStartedSheet(step: StartStep.Started, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        PlanStartedContent(step, onDone = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } })
    }
}

@Composable
internal fun PlanStartedContent(step: StartStep.Started, onDone: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            stringResource(R.string.trial_started_title, step.plan.titleText(LocalResources.current)),
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            listOfNotNull(
                pluralStringResource(R.plurals.trial_started_hours, step.hours, step.hours),
                if (step.waiting > 0) pluralStringResource(R.plurals.trial_started_waiting, step.waiting, step.waiting) else null
            ).joinToString(" "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.common_done)) }
    }
}
