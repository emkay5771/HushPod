package app.hushpod.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class MembershipDurationTest {
    private val day = 86_400L

    @Test
    fun computesTodayDaysMonthsAndYears() {
        val start = 1_700_000_000L
        assertEquals(MembershipDuration.Today, computeMembershipDuration(start, start + 3_600))
        assertEquals(MembershipDuration.Days(1), computeMembershipDuration(start, start + 1 * day))
        assertEquals(MembershipDuration.Days(14), computeMembershipDuration(start, start + 14 * day))
        assertEquals(MembershipDuration.Months(1), computeMembershipDuration(start, start + 30 * day))
        assertEquals(MembershipDuration.Months(5), computeMembershipDuration(start, start + 155 * day))
        assertEquals(MembershipDuration.Years(1, 0), computeMembershipDuration(start, start + 365 * day))
        assertEquals(MembershipDuration.Years(1, 3), computeMembershipDuration(start, start + 455 * day))
        assertEquals(MembershipDuration.Years(2, 0), computeMembershipDuration(start, start + 730 * day))
        // Future timestamps clamp cleanly to Today.
        assertEquals(MembershipDuration.Today, computeMembershipDuration(start + 1000, start))
    }
}
