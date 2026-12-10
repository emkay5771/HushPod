package app.hushpod.billing

import android.app.Activity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudEntitlementState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI

/**
 * Alternate / Stripe Web Billing provider opening Stripe Checkout in Chrome Custom Tabs.
 */
class StripeWebBillingProvider(
    private val entitlementRepository: CloudEntitlementRepository
) : BillingProvider {

    private val _availablePlans = MutableStateFlow(
        HushCastPlans.defaultPlans.map {
            it.copy(
                trialLabel = if (it.id == HushCastPlans.PLAN_PLUS) "7-day free trial" else null,
                isPriceLoaded = true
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
                trialLabel = if (plan.id == HushCastPlans.PLAN_PLUS) "7-day free trial" else null,
                isPriceLoaded = true
            )
        }
        _catalogState.value = CatalogLoadState.READY
    }

    override suspend fun launchPurchase(activity: Activity, planId: String): PurchaseResult {
        return try {
            when (planId) {
                HushCastPlans.PLAN_FREE -> PurchaseResult.Success(entitlementRepository.entitlementState.value)
                else -> executeExternalCheckout(planId) { validUrl ->
                    CustomTabsIntent.Builder()
                        .setShowTitle(true)
                        .build()
                        .launchUrl(activity, validUrl.toUri())
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            PurchaseResult.Failure(t.message ?: "Unable to start web checkout", t)
        }
    }

    internal suspend fun executeExternalCheckout(
        planId: String,
        launchTab: (String) -> Unit
    ): PurchaseResult {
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

    override suspend fun restorePurchases(): Result<CloudEntitlementState> =
        entitlementRepository.refreshEntitlement()
}
