package app.hushpod.local

import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.local.PartFilter.DONE
import app.hushpod.local.PartFilter.FAILED
import app.hushpod.local.PartFilter.NOT_YET
import app.hushpod.local.PartFilter.RUNNING
import app.hushpod.local.PartFilter.STOPPED
import app.hushpod.scanner.AudioPolicyResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFilterPlanTest {
    /** Parts "1", "2"… as far as [filters] say. */
    private fun show(
        vararg filters: PartFilter,
        current: Int = 1,
        played: Set<Int> = emptySet(),
        all: Boolean = false,
        waits: Boolean = false,
        origin: String = "book"
    ) = FilterShow(
        origin = origin,
        parts = filters.mapIndexed { i, filter -> FilterPart("${i + 1}", i + 1, (i + 1) in played, filter) },
        currentId = "$current",
        allParts = all,
        waits = waits
    )

    private fun FilterShow.next() = LocalFilterPlan.remaining(this).map { it.id }
    private fun FilterShow.state(files: BookFilterState? = null, charging: Boolean = false, other: Boolean = false) =
        LocalFilterPlan.state(this, files, percent = 40, charging = charging, otherShow = other)

    @Test
    fun `only the part being played and the next one, unless the whole book was asked for`() {
        assertEquals(listOf("2", "3"), show(NOT_YET, NOT_YET, NOT_YET, NOT_YET, current = 2).next())
        assertEquals(listOf("3"), show(NOT_YET, DONE, NOT_YET, NOT_YET, current = 2).next())
        assertEquals(listOf("2", "3", "4", "1"), show(NOT_YET, NOT_YET, NOT_YET, NOT_YET, current = 2, all = true).next())
        // The part in the player counts even when it was heard before; the one after it doesn't.
        assertEquals(listOf("1", "3"), show(NOT_YET, NOT_YET, NOT_YET, current = 1, played = setOf(1, 2)).next())
    }

    @Test
    fun `failed and stopped parts aren't tried again by themselves`() {
        assertEquals(listOf("2"), show(FAILED, NOT_YET, NOT_YET).next())
        assertTrue(show(STOPPED, DONE).next().isEmpty())
    }

    @Test
    fun `a show that waits for the charger lets another go first`() {
        val waiting = show(NOT_YET, waits = true)
        val free = show(NOT_YET, origin = "other")
        assertEquals(FilterJobs("other", listOf("1"), chargingOnly = false), LocalFilterPlan.jobs(listOf(waiting, free), charging = false))
        assertEquals(FilterJobs("book", listOf("1"), chargingOnly = true), LocalFilterPlan.jobs(listOf(waiting, free), charging = true))
        // On its own it's handed to Android, which starts it once the phone is charging.
        assertEquals(FilterJobs("book", listOf("1"), chargingOnly = true), LocalFilterPlan.jobs(listOf(waiting), charging = false))
        assertNull(LocalFilterPlan.jobs(listOf(show(DONE, DONE)), charging = true))
    }

    @Test
    fun `the part being played goes first`() {
        val jobs = FilterJobs("book", listOf("1", "2"), chargingOnly = false)
        assertTrue(LocalFilterPlan.stays("1", jobs, QueuedPart(false, after = null)))
        assertTrue(LocalFilterPlan.stays("2", jobs, QueuedPart(false, after = "1")))
        // The one before it is done, so it moved up. It isn't started over.
        assertTrue(LocalFilterPlan.stays("1", jobs, QueuedPart(false, after = "0")))
        // The listener went back a part: both were queued the other way round.
        assertFalse(LocalFilterPlan.stays("1", jobs, QueuedPart(false, after = "2")))
        assertFalse(LocalFilterPlan.stays("2", jobs, QueuedPart(false, after = null)))
        assertFalse(LocalFilterPlan.stays("2", jobs, QueuedPart(false, after = "0")))
        assertFalse(LocalFilterPlan.stays("1", jobs, QueuedPart(true, after = null)))
    }

    @Test
    fun `what the card says`() {
        assertEquals(BookFilterState.FilesMissing, show(NOT_YET).state(files = BookFilterState.FilesMissing))
        assertEquals(BookFilterState.AllReady, show(DONE).state(files = BookFilterState.FilesMissing))
        assertEquals(BookFilterState.WaitingForCharger, show(NOT_YET, waits = true).state())
        assertEquals(BookFilterState.Working(1, 0), show(NOT_YET, waits = true).state(charging = true))
        assertEquals(BookFilterState.Working(2, 40), show(DONE, RUNNING, NOT_YET).state())
        assertEquals(BookFilterState.OtherShow, show(NOT_YET).state(other = true))
        assertEquals(BookFilterState.NextReady, show(DONE, DONE, NOT_YET).state())
        assertEquals(BookFilterState.Failed(1, "1"), show(FAILED, NOT_YET).state())
        assertEquals(BookFilterState.Stopped, show(STOPPED, DONE).state())
        // Nobody waits for parts that were heard before bleeping was turned on.
        assertEquals(BookFilterState.AllReady, show(NOT_YET, DONE, DONE, current = 2, played = setOf(1)).state())
    }

    @Test
    fun `percentages and minutes`() {
        assertEquals(0, LocalFilterPlan.percent(0))
        assertEquals(50, LocalFilterPlan.percent(32))
        assertEquals(99, LocalFilterPlan.percent(100))
        assertNull(LocalFilterPlan.minutesUntil(600_000, 0, null))
        assertEquals(1, LocalFilterPlan.minutesUntil(600_000, 0, 10.0))
        assertEquals(3, LocalFilterPlan.minutesUntil(1_500_000, 0, 10.0))
        assertNull(LocalFilterPlan.minutesUntil(Long.MAX_VALUE / 2, 0, 1.0))
    }

    private fun policy(
        bleeps: Boolean,
        original: Boolean = false,
        stationIsOriginal: Boolean = false,
        filters: FilterSettings = FilterSettings(),
        hasOwnWords: Boolean = false
    ) = AudioPolicyResolver.resolve(
        episodeId = "local-folder:book:1",
        episodeOverride = null,
        activeStation = null,
        podcastWordMuting = null,
        podcastProfanityLevel = null,
        podcastAdPolicy = null,
        podcastSpeed = 0f,
        globalWordMuting = false,
        globalFilters = filters,
        globalAdPolicy = AdPolicyMode.AUTO_SKIP,
        globalSpeed = 1f,
        globalWaitForFiltering = false
    ).forFolderFile(bleeps, original, stationIsOriginal, filters, hasOwnWords)

    @Test
    fun `a book is bleeped by its own switch and never plays ahead of its words`() {
        val on = policy(bleeps = true)
        assertTrue(on.wordMutingEnabled && on.holdUntilClean)
        assertEquals(AdPolicyMode.OFF, on.adPolicy)
        for (off in listOf(policy(bleeps = false), policy(bleeps = true, original = true))) {
            assertFalse(off.wordMutingEnabled || off.holdUntilClean)
            assertEquals(AdPolicyMode.OFF, off.adPolicy)
        }
    }

    @Test
    fun `an empty word list still bleeps the usual words`() {
        assertEquals(ProfanityLevel.STANDARD, policy(bleeps = true).filterSettings.profanity)
        assertEquals(ProfanityLevel.STANDARD, policy(bleeps = true, stationIsOriginal = true).filterSettings.profanity)
        // Anything on the list counts as a choice, and it's kept.
        assertEquals(ProfanityLevel.OFF, policy(bleeps = true, hasOwnWords = true).filterSettings.profanity)
        for (chosen in listOf(FilterSettings(explicit = true), FilterSettings(religious = true), FilterSettings(ProfanityLevel.LIGHT))) {
            assertEquals(chosen, policy(bleeps = true, filters = chosen).filterSettings)
        }
    }
}
