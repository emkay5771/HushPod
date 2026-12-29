package app.hushpod.billing

import app.hushpod.automute.desktop.CloudEntitlementState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutOfHoursTest {
    private fun step(
        isAuto: Boolean = false,
        cloudOnly: Boolean = false,
        alreadyFiltered: Boolean = false,
        usePhone: Boolean = false,
        phoneReady: Boolean = true,
        hasPlan: Boolean = true,
    ) = outOfHoursStep(isAuto, cloudOnly, alreadyFiltered, usePhone, phoneReady, hasPlan)

    @Test
    fun `a member is asked first, and never again after choosing this phone`() {
        assertEquals(OutOfHoursStep.ASK, step())
        assertEquals(OutOfHoursStep.ASK, step(cloudOnly = true))
        assertEquals(OutOfHoursStep.FILTER_ON_PHONE, step(usePhone = true))
        assertEquals(OutOfHoursStep.FILTER_ON_PHONE, step(usePhone = true, cloudOnly = true))
    }

    @Test
    fun `automatic downloads are filtered on this phone when it can`() {
        assertEquals(OutOfHoursStep.FILTER_ON_PHONE, step(isAuto = true))
        assertEquals(OutOfHoursStep.ASK, step(isAuto = true, phoneReady = false))
    }

    @Test
    fun `an episode waits for the filter files once this phone is chosen`() {
        assertEquals(OutOfHoursStep.WAIT_FOR_FILES, step(usePhone = true, phoneReady = false))
    }

    @Test
    fun `an earlier result is kept`() {
        assertEquals(OutOfHoursStep.KEEP_RESULTS, step(alreadyFiltered = true, cloudOnly = true, usePhone = true))
        assertEquals(OutOfHoursStep.KEEP_RESULTS, step(alreadyFiltered = true, cloudOnly = true, isAuto = true))
    }

    @Test
    fun `without a plan nobody is asked`() {
        assertEquals(OutOfHoursStep.FILTER_ON_PHONE, step(hasPlan = false))
        assertEquals(OutOfHoursStep.SAVE_ONLY, step(hasPlan = false, phoneReady = false))
        assertEquals(OutOfHoursStep.STOP, step(hasPlan = false, cloudOnly = true))
    }

    @Test
    fun `several episodes share one question`() {
        val state = OutOfHoursState()
            .turnedDown("a", 0, OutOfHoursStep.ASK, asked = false)
            .turnedDown("b", 0, OutOfHoursStep.ASK, asked = false)
        assertTrue(state.open)
        assertEquals(setOf("a", "b"), state.waiting)
    }

    @Test
    fun `not now is respected until the user asks to filter something`() {
        val quiet = OutOfHoursState().turnedDown("a", 0, OutOfHoursStep.ASK, asked = false).notNow()
        assertFalse(quiet.open)
        assertTrue(quiet.waiting.isEmpty())
        assertEquals(quiet, quiet.turnedDown("b", 0, OutOfHoursStep.ASK, asked = false))
        assertTrue(quiet.turnedDown("b", 0, OutOfHoursStep.ASK, asked = true).open)
    }

    @Test
    fun `filtering again says the earlier result is kept`() {
        val state = OutOfHoursState().turnedDown("a", 0, OutOfHoursStep.KEEP_RESULTS, asked = true)
        assertTrue(state.open && state.keepsFiltering)
        assertTrue(state.waiting.isEmpty())
        assertFalse(OutOfHoursState().turnedDown("a", 0, OutOfHoursStep.KEEP_RESULTS, asked = false).open)
    }

    @Test
    fun `only more hours than before count as new`() {
        val state = OutOfHoursState().turnedDown("a", 1_200, OutOfHoursStep.ASK, asked = false)
        fun plan(seconds: Int) = CloudEntitlementState(planId = "plus", status = "ACTIVE", remainingSeconds = seconds)
        assertFalse(state.hasNewHours(plan(1_200)))
        assertFalse(state.hasNewHours(plan(0)))
        assertTrue(state.hasNewHours(plan(37_200)))
        assertFalse(OutOfHoursState().hasNewHours(plan(37_200)))
    }
}
