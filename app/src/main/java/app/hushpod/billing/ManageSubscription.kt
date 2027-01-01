package app.hushpod.billing

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Opens the page where this plan is changed or canceled, or null when this build has none for it.
 * After coming back, the plan is loaded again, so a change shows without a tap.
 */
@Composable
fun rememberManageSubscription(entitlement: CloudEntitlementState, toAddCard: Boolean = false): (() -> Unit)? {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val provider = remember(context) { HushCastBillingGraph.billingProvider(context) }
    var opened by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!opened) return@LifecycleEventEffect
        opened = false
        scope.launch {
            val repo = HushCastBillingGraph.entitlementRepository(context)
            for (wait in listOf(0L, 3_000L, 5_000L)) {
                delay(wait)
                repo.refreshEntitlement()
            }
        }
    }

    if (!provider.canManage(entitlement)) return null
    return {
        scope.launch {
            provider.openManagePage(context, entitlement, toAddCard)
                .onSuccess { opened = true }
                .onFailure {
                    Toast.makeText(context, resources.getString(R.string.billing_manage_failed), Toast.LENGTH_LONG).show()
                }
        }
    }
}

/** How long to wait before each look for a new purchase, about 15 seconds in all. */
internal val PURCHASE_CHECKS_MS = listOf(0L, 2_000L, 2_000L, 3_000L, 4_000L, 4_000L)

/** The store's message to our server can take a few seconds, so look more than once. Null when nothing came. */
internal suspend fun waitForPurchase(
    before: CloudEntitlementState,
    topUp: Boolean,
    checksMs: List<Long> = PURCHASE_CHECKS_MS,
    refresh: suspend () -> Result<CloudEntitlementState>
): CloudEntitlementState? {
    for (wait in checksMs) {
        delay(wait)
        val now = refresh().getOrNull() ?: continue
        if (hasNewPurchase(before, now, topUp)) return now
        if (now.trialRefused && !before.trialRefused) return null
    }
    return null
}

internal fun hasNewPurchase(before: CloudEntitlementState, now: CloudEntitlementState, topUp: Boolean): Boolean {
    if (topUp) return now.topupSeconds > before.topupSeconds
    return now.hasSubscription &&
        (!before.hasSubscription || now.planId != before.planId || (before.isTrial && !now.isTrial && !now.isLate))
}

/** A monthly plan that is running, not only bought hours. */
internal val CloudEntitlementState.hasSubscription: Boolean
    get() = hasPlan && planId in setOf(HushCastPlans.PLAN_LITE, HushCastPlans.PLAN_PLUS, HushCastPlans.PLAN_PRO)

/**
 * One free week for each person and each phone. Google Play already leaves it out for people who had one,
 * but it doesn't know about the phone.
 */
internal fun List<SubscriptionPlan>.withoutUsedTrial(
    entitlement: CloudEntitlementState,
    playDecides: Boolean,
    phoneHadTrial: Boolean
): List<SubscriptionPlan> =
    if (!phoneHadTrial && (playDecides || entitlement.provider == "NONE")) this
    else map { it.copy(trialDays = null, trialLabel = null) }
