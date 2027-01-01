package app.hushpod.billing

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudEntitlementState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URI
import java.util.UUID

/**
 * Alternate / Stripe Web Billing provider opening Stripe Checkout in Chrome Custom Tabs.
 */
class StripeWebBillingProvider(
    private val entitlementRepository: CloudEntitlementRepository
) : BillingProvider {

    override val store = "STRIPE"

    /** The card was added for the trial, so Stripe charges it without showing anything. */
    override val asksBeforeStarting = true

    private val _availablePlans = MutableStateFlow(
        HushCastPlans.defaultPlans.map {
            it.copy(
                trialDays = if (it.id == HushCastPlans.PLAN_PLUS) 7 else it.trialDays,
                isPriceLoaded = true,
                startNowPrice = it.priceLabel
            )
        }
    )
    override val availablePlans: StateFlow<List<SubscriptionPlan>> = _availablePlans.asStateFlow()

    private val _catalogState = MutableStateFlow(CatalogLoadState.READY)
    override val catalogState: StateFlow<CatalogLoadState> = _catalogState.asStateFlow()

    override suspend fun refreshCatalog() {
        val serverPlans = entitlementRepository.fetchPlans().getOrNull() ?: return
        _availablePlans.value = HushCastPlans.mergeServerPlans(serverPlans).map { plan ->
            plan.copy(
                isPriceLoaded = true,
                startNowPrice = plan.priceLabel
            )
        }
        _catalogState.value = CatalogLoadState.READY
    }

    override suspend fun launchPurchase(activity: Activity, planId: String): PurchaseResult {
        return try {
            when (planId) {
                HushCastPlans.PLAN_FREE -> PurchaseResult.Success(entitlementRepository.entitlementState.value)
                else -> executeExternalCheckout(planId) { validUrl -> openInBrowser(activity, validUrl) }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            PurchaseResult.Failure(t.message ?: "Unable to start web checkout", t)
        }
    }

    override suspend fun startNow(activity: Activity, planId: String, shownText: String?): PurchaseResult = try {
        startNow(planId, shownText = shownText) { openInBrowser(activity, it) }
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        PurchaseResult.Failure(t.message ?: "Unable to start the plan", t, PurchaseProblem.NOT_STARTED)
    }

    @Serializable
    private data class StartNowRequest(val planId: String, val requestId: String, val shownText: String? = null)

    @Serializable
    private data class StartNowAnswer(val result: String, val confirmUrl: String? = null)

    /**
     * Each call is one tap on "Pay". When the connection drops, the same request goes out once more, and the
     * server knows it by its [requestId] and doesn't charge again.
     */
    internal suspend fun startNow(
        planId: String,
        requestId: String = UUID.randomUUID().toString(),
        shownText: String? = null,
        openPage: (String) -> Unit
    ): PurchaseResult {
        val body = json.encodeToString(StartNowRequest(planId, requestId, shownText))
        val send = suspend { entitlementRepository.billingCall(START_NOW_PATH, body) }
        val first = send()
        val sent = if (first.exceptionOrNull() is IOException) send() else first
        val answer = sent.mapCatching { json.decodeFromString<StartNowAnswer>(it) }.getOrElse { err ->
            // It may have worked anyway, or the trial had just ended.
            val now = entitlementRepository.refreshEntitlement().getOrNull()
            if (now != null && now.hasSubscription && !now.isTrial && !now.isLate) return PurchaseResult.Success(now)
            return PurchaseResult.Failure(err.message ?: "Unable to start the plan", err, PurchaseProblem.NOT_STARTED)
        }
        return when (answer.result) {
            "started" -> PurchaseResult.Success(entitlementRepository.entitlementState.value)
            "failed" -> PurchaseResult.Declined
            "confirm" -> {
                val url = validateCheckoutUrl(answer.confirmUrl.orEmpty()).getOrElse { err ->
                    return PurchaseResult.Failure(err.message ?: "Invalid page", err, PurchaseProblem.NOT_STARTED)
                }
                openPage(url)
                PurchaseResult.PendingExternalCheckout(url)
            }
            else -> {
                val before = entitlementRepository.entitlementState.value
                waitForPurchase(before, topUp = false) { entitlementRepository.refreshEntitlement() }
                    ?.let { PurchaseResult.Success(it) }
                    ?: PurchaseResult.Pending()
            }
        }
    }

    internal suspend fun executeExternalCheckout(
        planId: String,
        launchTab: (String) -> Unit
    ): PurchaseResult {
        val offersTrial = planId == HushCastPlans.PLAN_PLUS && entitlementRepository.entitlementState.value.provider == "NONE"
        if (offersTrial && entitlementRepository.trialIsNoLongerFree()) {
            return PurchaseResult.Failure("This phone had its trial", problem = PurchaseProblem.TRIAL_USED)
        }
        val rawUrl = entitlementRepository.createStripeCheckoutUrl(planId).getOrThrow()
        val validUrl = validateCheckoutUrl(rawUrl).getOrElse { err ->
            return PurchaseResult.Failure(err.message ?: "Invalid checkout URL", err)
        }
        launchTab(validUrl)
        return PurchaseResult.PendingExternalCheckout(validUrl)
    }

    internal fun validateCheckoutUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Checkout URL must use https://"))
        }
        val uri = runCatching { URI(trimmed) }.getOrElse {
            return Result.failure(IllegalArgumentException("Invalid checkout URL", it))
        }
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Checkout URL must have a valid https host"))
        }
        return Result.success(trimmed)
    }

    private fun openInBrowser(context: Context, url: String) {
        val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
        if (context !is Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tab.launchUrl(context, url.toUri())
    }

    override fun canManage(entitlement: CloudEntitlementState): Boolean = when (entitlement.provider) {
        "STRIPE" -> entitlement.status != "EXPIRED"
        else -> super.canManage(entitlement)
    }

    override fun switchesOnManagePage(entitlement: CloudEntitlementState): Boolean =
        entitlement.provider != "NONE" &&
            (entitlement.hasSubscription || entitlement.onHoldPlanId != null || entitlement.status == "ON_HOLD" || entitlement.status == "PAUSED")

    override suspend fun openManagePage(context: Context, entitlement: CloudEntitlementState, toAddCard: Boolean): Result<Unit> {
        if (entitlement.provider != "STRIPE") return super.openManagePage(context, entitlement, toAddCard)
        return entitlementRepository.createStripePortalUrl(toAddCard)
            .mapCatching { validateCheckoutUrl(it).getOrThrow() }
            .mapCatching { openInBrowser(context, it) }
    }

    override suspend fun restorePurchases(): Result<CloudEntitlementState> =
        entitlementRepository.refreshEntitlement()

    private companion object {
        const val START_NOW_PATH = "/v1/billing/stripe/start-now"
        val json = Json { ignoreUnknownKeys = true }
    }
}
