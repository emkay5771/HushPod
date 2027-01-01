package app.hushpod.billing

import android.content.Context
import androidx.compose.runtime.Composable
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.desktop.DesktopWorkerClient
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.BuildConfig

/**
 * Lazy singleton wiring for HushCast Cloud entitlement and billing providers.
 */
object HushCastBillingGraph {
    @Volatile
    private var repository: CloudEntitlementRepository? = null

    @Volatile
    private var provider: BillingProvider? = null

    fun entitlementRepository(context: Context): CloudEntitlementRepository {
        return repository ?: synchronized(this) {
            repository ?: run {
                val appContext = context.applicationContext
                if (BuildConfig.HUSHCAST_CLOUD_URL.isNotBlank()) {
                    HushCastPrefs.setCloudBaseUrl(appContext, BuildConfig.HUSHCAST_CLOUD_URL)
                }
                CloudEntitlementRepository(appContext).also { repo ->
                    repository = repo
                    DesktopWorkerClient.cloudTokenRefresher = {
                        if (HushCastPrefs.getWorkerMode(appContext) == WorkerMode.HUSHCAST_CLOUD) {
                            repo.ensureValidToken(forceRefresh = true).getOrNull()
                        } else {
                            null
                        }
                    }
                }
            }
        }
    }

    /**
     * The one billing provider this build has: Google Play Billing in the Play build, Stripe
     * web checkout in the GitHub build (see each flavor's `BillingFlavor`).  A Play build never
     * contains another payment method.
     */
    fun billingProvider(context: Context): BillingProvider {
        return provider ?: synchronized(this) {
            provider ?: BillingFlavor.createProvider(
                context = context.applicationContext,
                entitlementRepository = entitlementRepository(context)
            ).also { provider = it }
        }
    }

    /** Whether "Manage subscription" should open Google Play's subscriptions page. */
    val managesSubscriptionsInPlay: Boolean get() = BillingFlavor.MANAGES_SUBSCRIPTIONS_IN_PLAY

    /** Shown when Restore finds nothing. Null when the store already knows everything that was bought. */
    internal val findPlanDialog: FindPlanContent? get() = BillingFlavor.findPlanDialog
}

internal typealias FindPlanContent = @Composable (onFound: (CloudEntitlementState) -> Unit, onDismiss: () -> Unit) -> Unit

/**
 * HushCast Cloud is built but not launched: the server still needs the fixes in the release
 * review (quota, purchase checks, renewals, cache access).  While this is false, no screen
 * offers the cloud and the app never contacts the cloud server.  Turn it on for a build with
 * `-PhushcastCloudEnabled=true`.
 */
object HushCastCloudFeature {
    val enabled: Boolean get() = BuildConfig.HUSHCAST_CLOUD_ENABLED

    /**
     * Whether themes, icons, sounds and reading along that come with Plus are locked without a plan. The
     * GitHub version locks them even while it doesn't sell Plus, and then says that it's on Google Play.
     */
    val locksExtras: Boolean get() = enabled || !BuildConfig.IS_PLAY_STORE

    /** Whether Plus can only be had in the Google Play version, so this one has no plans to show. */
    val plusOnlyOnPlay: Boolean get() = locksExtras && !enabled
}
