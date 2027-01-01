package app.hushpod.billing

import app.hushpod.automute.desktop.CloudEntitlementState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WaitForPurchaseTest {
    private val none = CloudEntitlementState()
    private val lite = CloudEntitlementState(planId = "lite", status = "ACTIVE", includedSeconds = 100, remainingSeconds = 40)
    private val pro = lite.copy(planId = "pro")

    @Test
    fun `keeps looking until the plan shows up, also after a failed request`() = runTest {
        val answers = ArrayDeque(listOf(Result.success(none), Result.failure(Exception("offline")), Result.success(lite)))
        assertEquals(lite, waitForPurchase(none, topUp = false) { answers.removeFirst() })
        assertEquals(4_000L, currentTime)
    }

    @Test
    fun `stops looking as soon as the trial is turned down`() = runTest {
        val refused = CloudEntitlementState(provider = "STRIPE", trialRefused = true)
        val answers = ArrayDeque(listOf(Result.success(none), Result.success(refused)))
        assertNull(waitForPurchase(none, topUp = false) { answers.removeFirst() })
        // Buying a plan afterwards is found as usual.
        assertEquals(lite, waitForPurchase(refused, topUp = false) { Result.success(lite) })
    }

    @Test
    fun `gives up after about 15 seconds`() = runTest {
        assertNull(waitForPurchase(none, topUp = false) { Result.success(none) })
        assertEquals(15_000L, currentTime)
    }

    @Test
    fun `a plan the person already had is not a new purchase`() {
        assertFalse(hasNewPurchase(lite, lite, topUp = false))
        assertTrue(hasNewPurchase(lite, pro, topUp = false))
        assertFalse(hasNewPurchase(lite, lite, topUp = true))
        assertTrue(hasNewPurchase(lite, lite.copy(topupSeconds = 36_000), topUp = true))
        val onlyHours = CloudEntitlementState(planId = "topup", status = "ACTIVE", topupSeconds = 10, remainingSeconds = 10)
        assertFalse(hasNewPurchase(none, onlyHours, topUp = false))
        assertTrue(hasNewPurchase(onlyHours, lite, topUp = false))
    }

    @Test
    fun `a trial that became a paid plan is a new purchase`() {
        assertTrue(hasNewPurchase(lite.copy(isTrial = true), lite, topUp = false))
        assertFalse(hasNewPurchase(lite.copy(isTrial = true), lite.copy(isTrial = true), topUp = false))
    }

    @Test
    fun `a trial whose first payment failed is not a started plan`() {
        val trial = CloudEntitlementState(planId = "plus", status = "ACTIVE", provider = "STRIPE", isTrial = true, remainingSeconds = 60)
        val late = trial.copy(status = "GRACE", isTrial = false)
        assertFalse(hasNewPurchase(trial, late, topUp = false))
        assertTrue(hasNewPurchase(trial, late.copy(status = "ACTIVE"), topUp = false))
    }

    @Test
    fun `a payment counts as failed only when the server says so`() {
        val late = CloudEntitlementState(planId = "plus", status = "GRACE", provider = "STRIPE")
        assertTrue(late.isLate)
        assertTrue(late.copy(status = "ON_HOLD").isLate)
        assertFalse(late.copy(isStale = true).isLate) // Offline after the month ended.
        assertFalse(late.copy(status = "ACTIVE").isLate)
        assertFalse(late.copy(status = "PAUSED").isLate)
        // On hold, with bought hours that still work.
        assertTrue(CloudEntitlementState(planId = "topup", status = "ACTIVE", provider = "PLAY", onHoldPlanId = "pro").isLate)
    }

    @Test
    fun `manage subscription opens the plan's own page in Google Play`() {
        val list = "https://play.google.com/store/account/subscriptions"
        assertEquals("$list?sku=hushpod_pro_monthly&package=app.hushpod", manageSubscriptionUrl("app.hushpod", HushCastPlans.PLAN_PRO))
        assertEquals("$list?package=app.hushpod", manageSubscriptionUrl("app.hushpod", "topup"))
        assertEquals("$list?package=app.hushpod", manageSubscriptionUrl("app.hushpod", null))
    }
}
