package app.hushpod.billing

import android.app.Activity
import android.content.Context
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.desktop.ServerPlanDto
import kotlinx.coroutines.flow.StateFlow

enum class BillingKind {
    FREE_LOCAL,
    TRIAL,
    SUBSCRIPTION,
    TOPUP
}

enum class CatalogLoadState {
    LOADING,
    READY,
    ERROR
}

data class SubscriptionPlan(
    val id: String,
    val title: String,
    val subtitle: String,
    val priceLabel: String,
    val hoursLabel: String,
    val kind: BillingKind,
    val playProductId: String? = null,
    val isRecommended: Boolean = false,
    val badge: String? = null,
    val trialLabel: String? = null,
    val trialDays: Int? = null,
    val trialHours: Int? = null,
    val isPriceLoaded: Boolean = false,
    /** What it costs to start this plan today, during the free trial. Null when the store can't do that. */
    val startNowPrice: String? = null
)

/** What to tell the user when a purchase fails. The details are for the logs. */
enum class PurchaseProblem {
    NOT_FINISHED,
    NOT_AVAILABLE,

    /** Google has the purchase, but the server hasn't confirmed it. Restoring picks it up. */
    NOT_CONFIRMED,

    /** A plan from outside Google Play hasn't ended yet, so a second one would charge twice. */
    OUTSIDE_PLAN,

    /** The free trial is still running. */
    NOT_STARTED,

    /** This phone has already had its free trial. Nothing was bought. */
    TRIAL_USED
}

sealed interface PurchaseResult {
    data class Success(val entitlement: CloudEntitlementState) : PurchaseResult
    data class Pending(val message: String? = null) : PurchaseResult
    /** A move to a smaller plan is booked. It starts when the month that is already paid ends. */
    data class Booked(val planId: String, val startsEpochSec: Long?) : PurchaseResult
    data class PendingExternalCheckout(val checkoutUrl: String) : PurchaseResult
    data object Cancelled : PurchaseResult
    /** The bank said no. Nothing was charged and nothing changed. */
    data object Declined : PurchaseResult
    /** @param message for the logs. The user sees [problem]. */
    data class Failure(
        val message: String,
        val cause: Throwable? = null,
        val problem: PurchaseProblem = PurchaseProblem.NOT_FINISHED
    ) : PurchaseResult
}

interface BillingProvider {
    val availablePlans: StateFlow<List<SubscriptionPlan>>
    val catalogState: StateFlow<CatalogLoadState>
    suspend fun launchPurchase(activity: Activity, planId: String): PurchaseResult
    suspend fun restorePurchases(): Result<CloudEntitlementState>

    /** The store this version sells through, by the name the server gives it. */
    val store: String

    /** True when the store charges without asking, so HushPod has to ask first. */
    val asksBeforeStarting: Boolean get() = false

    /**
     * Ends the free trial and starts [planId] today for its full price.
     *
     * @param shownText what HushPod asked before the tap, when [asksBeforeStarting]. It's kept with the payment.
     */
    suspend fun startNow(activity: Activity, planId: String, shownText: String? = null): PurchaseResult =
        PurchaseResult.Failure("Can't start $planId early", problem = PurchaseProblem.NOT_AVAILABLE)

    /** Reloads store prices and server plan definitions. */
    suspend fun refreshCatalog() {}

    /** Verifies any unacknowledged or unconsumed Play purchases on startup. */
    suspend fun reconcilePendingPurchases() {}

    /** Whether there is a page where this plan can be changed or canceled. */
    fun canManage(entitlement: CloudEntitlementState): Boolean = entitlement.provider == "PLAY"

    /** @param toAddCard goes straight to where a card is added, if the store has such a page. */
    suspend fun openManagePage(context: Context, entitlement: CloudEntitlementState, toAddCard: Boolean = false): Result<Unit> =
        openManageSubscription(context, entitlement.onHoldPlanId ?: entitlement.planId)

    /** True when a running plan is switched on the manage page, not by buying the other plan. */
    fun switchesOnManagePage(entitlement: CloudEntitlementState): Boolean = false
}

object HushCastPlans {
    const val PLAN_FREE = "free"
    const val PLAN_LITE = "lite"
    const val PLAN_PLUS = "plus"
    const val PLAN_PRO = "pro"
    const val PLAN_TOPUP_10H = "topup_10h"

    const val PLAY_PRODUCT_LITE = "hushpod_lite_monthly"
    const val PLAY_PRODUCT_PLUS = "hushpod_plus_monthly"
    const val PLAY_PRODUCT_PRO = "hushpod_pro_monthly"
    const val PLAY_PRODUCT_TOPUP_10H = "hushpod_topup_10h"

    val defaultPlans: List<SubscriptionPlan> = listOf(
        SubscriptionPlan(
            id = PLAN_LITE,
            title = "Lite",
            subtitle = "Great for a few shows a week",
            priceLabel = "$2.99/mo",
            hoursLabel = "12 hours a month",
            kind = BillingKind.SUBSCRIPTION,
            playProductId = PLAY_PRODUCT_LITE
        ),
        SubscriptionPlan(
            id = PLAN_PLUS,
            title = "Standard",
            subtitle = "Great for daily listeners",
            priceLabel = "$6.99/mo",
            hoursLabel = "50 hours a month",
            kind = BillingKind.SUBSCRIPTION,
            playProductId = PLAY_PRODUCT_PLUS,
            isRecommended = true,
            badge = "Most popular",
            trialHours = 5
        ),
        SubscriptionPlan(
            id = PLAN_PRO,
            title = "Pro",
            subtitle = "Great if you always have something playing",
            priceLabel = "$9.99/mo",
            hoursLabel = "100 hours a month",
            kind = BillingKind.SUBSCRIPTION,
            playProductId = PLAY_PRODUCT_PRO,
            badge = "Best value"
        ),
        SubscriptionPlan(
            id = PLAN_TOPUP_10H,
            title = "Extra hours",
            subtitle = "They don't expire, even if you cancel your plan",
            priceLabel = "$2.99",
            hoursLabel = "10 hours",
            kind = BillingKind.TOPUP,
            playProductId = PLAY_PRODUCT_TOPUP_10H
        ),
        SubscriptionPlan(
            id = PLAN_FREE,
            title = "Free version",
            subtitle = "Filter on this phone, or use your own computer",
            priceLabel = "$0",
            hoursLabel = "No limit",
            kind = BillingKind.FREE_LOCAL,
            isPriceLoaded = true
        )
    )

    fun mergeServerPlans(serverPlans: List<ServerPlanDto>): List<SubscriptionPlan> {
        if (serverPlans.isEmpty()) return defaultPlans
        return serverPlans.mapNotNull { dto ->
            val kind = runCatching { BillingKind.valueOf(dto.kind) }.getOrNull() ?: return@mapNotNull null
            val fallback = defaultPlans.firstOrNull { it.id == dto.id }
            SubscriptionPlan(
                id = dto.id,
                title = dto.title.ifBlank { fallback?.title ?: dto.id },
                subtitle = dto.subtitle.ifBlank { fallback?.subtitle.orEmpty() },
                priceLabel = dto.priceLabel.ifBlank { fallback?.priceLabel.orEmpty() },
                hoursLabel = dto.hoursLabel.ifBlank { fallback?.hoursLabel.orEmpty() },
                kind = kind,
                playProductId = dto.playProductId ?: fallback?.playProductId,
                isRecommended = dto.recommended,
                badge = dto.badge ?: fallback?.badge,
                trialDays = dto.trialDays.takeIf { it > 0 },
                trialHours = (dto.trialSeconds / 3600).takeIf { it > 0 } ?: fallback?.trialHours,
                isPriceLoaded = kind == BillingKind.FREE_LOCAL
            )
        }
    }

    /**
     * The plans that can start today instead of when the free trial ends, with today's prices. Empty when
     * there's no trial from [store], or when the store can't start the trial's own plan early.
     */
    fun startableNow(plans: List<SubscriptionPlan>, entitlement: CloudEntitlementState, store: String): List<SubscriptionPlan> {
        if (!entitlement.isTrial || entitlement.provider != store) return emptyList()
        return plans
            .filter { it.kind == BillingKind.SUBSCRIPTION && it.isPriceLoaded && it.startNowPrice != null }
            .map { it.copy(priceLabel = it.startNowPrice!!, trialDays = null, trialLabel = null) }
            .takeIf { list -> list.any { it.id == entitlement.planId } }
            .orEmpty()
    }

    fun planIdForPlayProduct(productId: String): String? = when (productId) {
        PLAY_PRODUCT_LITE -> PLAN_LITE
        PLAY_PRODUCT_PLUS -> PLAN_PLUS
        PLAY_PRODUCT_PRO -> PLAN_PRO
        PLAY_PRODUCT_TOPUP_10H -> PLAN_TOPUP_10H
        else -> null
    }
}
