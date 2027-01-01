package app.hushpod.billing

import android.content.Context
import app.hushpod.automute.desktop.CloudEntitlementRepository

/**
 * GitHub (foss) build: web checkout through Stripe.  No Google Play Billing library: the
 * GitHub APK must work on phones without Play services. Restore re-reads the entitlement from
 * HushCast Cloud, and [findPlanDialog] brings back a plan from another phone.
 */
internal object BillingFlavor {
    @Suppress("UNUSED_PARAMETER")
    fun createProvider(context: Context, entitlementRepository: CloudEntitlementRepository): BillingProvider =
        StripeWebBillingProvider(entitlementRepository)

    /** Stripe subscriptions are not on Google Play's subscriptions page. */
    const val MANAGES_SUBSCRIPTIONS_IN_PLAY: Boolean = false

    val findPlanDialog: FindPlanContent? = { onFound, onDismiss -> FindPlanDialog(onFound, onDismiss) }
}
