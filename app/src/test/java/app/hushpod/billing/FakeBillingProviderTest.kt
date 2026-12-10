package app.hushpod.billing

import app.hushpod.automute.desktop.CloudEntitlementState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeBillingProviderTest {

    @Test
    fun `exposes all expected HushPod plans`() {
        val provider = FakeBillingProvider()
        val ids = provider.availablePlans.value.map { it.id }
        assertEquals(
            listOf(
                HushCastPlans.PLAN_LITE,
                HushCastPlans.PLAN_PLUS,
                HushCastPlans.PLAN_PRO,
                HushCastPlans.PLAN_TOPUP_10H,
                HushCastPlans.PLAN_FREE
            ),
            ids
        )
    }

    @Test
    fun `subscriptions and topup update entitlement deterministically`() = runTest {
        val provider = FakeBillingProvider()

        val liteRes = provider.purchasePlan(HushCastPlans.PLAN_LITE)
        assertTrue(liteRes is PurchaseResult.Success)
        assertEquals("lite", (liteRes as PurchaseResult.Success).entitlement.planId)
        assertEquals(12 * 3600, liteRes.entitlement.includedSeconds)

        val plusRes = provider.purchasePlan(HushCastPlans.PLAN_PLUS)
        assertTrue(plusRes is PurchaseResult.Success)
        assertEquals("plus", (plusRes as PurchaseResult.Success).entitlement.planId)
        assertEquals(50 * 3600, plusRes.entitlement.includedSeconds)

        val topupRes = provider.purchasePlan(HushCastPlans.PLAN_TOPUP_10H)
        assertTrue(topupRes is PurchaseResult.Success)
        assertEquals(10 * 3600, (topupRes as PurchaseResult.Success).entitlement.topupSeconds)
        assertEquals(60 * 3600, topupRes.entitlement.remainingSeconds)
    }

    @Test
    fun `failure, cancellation, and restore behave as expected`() = runTest {
        val provider = FakeBillingProvider()

        provider.nextFailureMessage = "Card declined"
        val failRes = provider.purchasePlan(HushCastPlans.PLAN_PLUS)
        assertTrue(failRes is PurchaseResult.Failure)
        assertEquals("Card declined", (failRes as PurchaseResult.Failure).message)

        provider.simulateCancel = true
        val cancelRes = provider.purchasePlan(HushCastPlans.PLAN_PRO)
        assertEquals(PurchaseResult.Cancelled, cancelRes)

        provider.restoreStateOverride = CloudEntitlementState(
            planId = HushCastPlans.PLAN_PRO,
            status = "ACTIVE",
            provider = "PLAY",
            includedSeconds = 100 * 3600,
            remainingSeconds = 90 * 3600
        )
        val restored = provider.restorePurchases().getOrThrow()
        assertEquals("pro", restored.planId)
        assertEquals(90 * 3600, restored.remainingSeconds)
    }

    @Test
    fun `launchPurchase delegates to purchasePlan`() = runTest {
        val provider = FakeBillingProvider()
        val result = provider.launchPurchase(android.app.Activity(), HushCastPlans.PLAN_PLUS)
        assertTrue(result is PurchaseResult.Success)
        assertEquals("plus", (result as PurchaseResult.Success).entitlement.planId)
    }
}
