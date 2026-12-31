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
}
