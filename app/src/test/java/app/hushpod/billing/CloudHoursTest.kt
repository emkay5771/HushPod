package app.hushpod.billing

import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.automute.desktop.CloudEntitlementState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudHoursTest {
    private val hour = 3600

    private fun plan(included: Int, left: Int, status: String = "ACTIVE", end: Long? = 2_000_000_000L) = CloudEntitlementState(
        planId = "plus", status = status, includedSeconds = included * hour, remainingSeconds = left, periodEndEpochSec = end
    )

    @Test
    fun `a fifth of the plan is kept`() {
        assertEquals(listOf(1, 2, 10, 20), listOf(5, 12, 50, 100).map { plan(it, 0).keptSeconds / hour })
        // Only a top-up.
        assertEquals(2, plan(0, 0).keptSeconds / hour)
    }

    @Test
    fun `only the last hours are kept, and not once they're gone`() {
        assertFalse(plan(50, 10 * hour + 1).isOnLastHours)
        assertTrue(plan(50, 10 * hour).isOnLastHours)
        assertTrue(plan(50, 1).isOnLastHours)
        assertFalse(plan(50, 0).isOnLastHours)
        assertFalse(plan(50, hour, status = "EXPIRED").isOnLastHours)
        assertTrue(plan(50, hour, status = "GRACE").isOnLastHours)
    }

    @Test
    fun `each episode counts once, however often its job is retried`() {
        val station = DownloadStarter.station("a")
        val use = CloudHoursUse()
            .add("jan", station, "Morning", "job1", hour)
            .add("jan", station, "Morning", "job1", hour)
            .add("jan", station, "Early", "job2", hour)
            .add("jan", CloudHours.YOU, null, "job3", 300)
        assertEquals(mapOf(station to 2 * hour, CloudHours.YOU to 300), use.seconds)
        assertEquals("Early", use.names[station])
    }

    @Test
    fun `an episode that used nothing isn't listed`() {
        val use = CloudHoursUse().add("jan", "show:x", "X", "job1", 0)
        assertTrue(use.rows(0).isEmpty())
        assertEquals(setOf("job1"), use.jobs)
    }

    @Test
    fun `it starts over when the plan renews`() {
        val use = CloudHoursUse().add("jan", CloudHours.YOU, null, "job1", hour)
        assertTrue(use.inPeriod("feb").rows(0).isEmpty())
        assertEquals(mapOf(CloudHours.AGAIN to 60), use.add("feb", CloudHours.AGAIN, null, "job2", 60).seconds)
    }

    @Test
    fun `the list adds up to what the server counted, biggest first`() {
        val use = CloudHoursUse()
            .add("jan", CloudHours.YOU, null, "job1", hour)
            .add("jan", "show:x", "X", "job2", 3 * hour)
        assertEquals(
            listOf("show:x" to 3 * hour, CloudHours.YOU to hour, CloudHours.OTHER to 2 * hour),
            use.rows(6 * hour)
        )
        // Rounding, or a plan that isn't up to date yet.
        assertEquals(2, use.rows(4 * hour + 30).size)
        assertEquals(2, use.rows(0).size)
    }

    @Test
    fun `hours go to whoever asked for the episode`() {
        assertEquals("station:a", CloudHours.keyFor(DownloadStarter.station("a"), "feed"))
        assertEquals("show:feed", CloudHours.keyFor(DownloadStarter.SHOW, "feed"))
        assertEquals("feed", CloudHours.originOf("show:feed"))
        assertEquals(CloudHours.YOU, CloudHours.keyFor(DownloadStarter.QUEUE, "feed"))
        assertEquals(CloudHours.YOU, CloudHours.keyFor(DownloadStarter.YOU, "feed"))
        assertEquals(CloudHours.AGAIN, CloudHours.keyFor(DownloadStarter.AGAIN, "feed"))
    }

    @Test
    fun `a period lasts until the plan renews`() {
        val before = 1_999_000_000L
        assertEquals("2000000000", CloudHours.period(plan(50, 1), before))
        assertNotEquals(CloudHours.period(plan(50, 1), before), CloudHours.period(plan(50, 1), 2_000_000_001L))
        // Without a plan's own month, it's the calendar's.
        assertFalse(CloudHours.period(plan(0, 1), before) == "2000000000")
    }
}
