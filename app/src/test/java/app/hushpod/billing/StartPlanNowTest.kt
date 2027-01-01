package app.hushpod.billing

import app.hushpod.automute.desktop.CloudEntitlementState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartPlanNowTest {
    private val trial = CloudEntitlementState(planId = "plus", status = "ACTIVE", provider = "PLAY", isTrial = true, includedSeconds = 10)
    private val plans = HushCastPlans.defaultPlans.map {
        it.copy(isPriceLoaded = true, startNowPrice = it.priceLabel.takeIf { _ -> it.kind == BillingKind.SUBSCRIPTION })
    }

    @Test
    fun `during the trial every monthly plan can start today`() {
        val now = HushCastPlans.startableNow(plans, trial, "PLAY")
        assertEquals(listOf("lite", "plus", "pro"), now.map { it.id })
        assertTrue(now.all { it.trialDays == null })
        assertEquals("$6.99", now.first { it.id == "plus" }.priceToday)
        assertEquals(50, now.first { it.id == "plus" }.monthlyHours)
    }

    @Test
    fun `nothing is offered without a trial from this store, or without its own plan`() {
        assertTrue(HushCastPlans.startableNow(plans, trial.copy(isTrial = false), "PLAY").isEmpty())
        assertTrue(HushCastPlans.startableNow(plans, trial, "STRIPE").isEmpty())
        assertTrue(HushCastPlans.startableNow(plans.map { if (it.id == "plus") it.copy(startNowPrice = null) else it }, trial, "PLAY").isEmpty())
        assertTrue(HushCastPlans.startableNow(plans.map { it.copy(isPriceLoaded = false) }, trial, "PLAY").isEmpty())
    }

    @Test
    fun `a saved plan from outside Google Play is known before the server answers`() {
        val stripe = trial.copy(provider = "STRIPE", isTrial = false, autoRenewing = true, periodEndEpochSec = 5)
        val plan = outsidePlanOf(stripe)!!
        assertEquals(5L, plan.endsEpochSec)
        assertTrue(plan.renews && !plan.isUnpaid)
        assertTrue(outsidePlanOf(stripe.copy(planId = "free", status = "ON_HOLD", includedSeconds = 0))!!.isUnpaid)
        assertNull(outsidePlanOf(trial))
        assertNull(outsidePlanOf(stripe.copy(planId = "free", status = "EXPIRED")))
        assertNull("only bought hours", outsidePlanOf(stripe.copy(planId = "topup", includedSeconds = 0, topupSeconds = 9)))
    }

    @Test
    fun `it says when it is the only plan or one of two`() {
        val plan = outsidePlanOf(trial.copy(provider = "STRIPE", autoRenewing = true))!!
        assertTrue(OutsidePlan(plan, googlePlanRuns = false, busy = false) {}.run { blocksPlans && !paysTwice })
        assertTrue(OutsidePlan(plan, googlePlanRuns = true, busy = false) {}.run { !blocksPlans && paysTwice })
        assertTrue(OutsidePlan(plan.copy(renews = false), googlePlanRuns = true, busy = false) {}.run { !blocksPlans && !paysTwice })
        assertTrue(OutsidePlan(null, googlePlanRuns = false, busy = false) {}.run { !blocksPlans && !paysTwice })
    }
}
