package app.hushpod.api.sync.websync

import app.hushpod.PackSound
import app.hushpod.SoundChoice
import app.hushpod.automute.dsp.AdAutoSkipScope
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.AdWindow
import app.hushpod.automute.dsp.BleepStyle
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.dsp.MuteWindow
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.automute.matcher.ProfanityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebSyncScansTest {
    private val sure = AdWindow(10_000, 40_000, 0.95f, true, "Sponsor", "sponsor_ad")
    private val unsure = AdWindow(50_000, 60_000, 0.7f, false, "Maybe", "sponsor_ad")
    private val intro = AdWindow(0, 5_000, 0.95f, true, "Intro", "boilerplate")

    private fun actions(
        policy: AdPolicyMode,
        scope: AdAutoSkipScope = AdAutoSkipScope.HIGH_CONFIDENCE_ONLY,
        mutes: List<MuteWindow> = emptyList(),
    ) = WebSyncScans.segments(mutes, listOf(unsure, sure, intro), policy, scope, setOf("sponsor_ad")).objects()
        .joinToString { "${it.getLong("start_ms")} ${it.getString("action")} ${it.getString("label")}".trim() }

    @Test
    fun skipsOnlyWhatThePhoneSkips_andMarksTheRest() {
        assertEquals("0 mark Intro, 10000 skip Sponsor, 50000 mark Maybe", actions(AdPolicyMode.AUTO_SKIP))
        assertEquals("0 mark Intro, 10000 skip Sponsor, 50000 skip Maybe", actions(AdPolicyMode.AUTO_SKIP, AdAutoSkipScope.MODERATE_AND_HIGH))
        assertEquals("0 mark Intro, 10000 mark Sponsor, 50000 mark Maybe", actions(AdPolicyMode.MARK_ONLY))
        assertEquals("", actions(AdPolicyMode.OFF))
    }

    @Test
    fun eachMuteStyleHasItsBrowserAction_andTheWordItselfIsNotSent() {
        val expected = listOf("mute", "volume_duck", "micro_skip", "bleep", "bleep")
        assertEquals(expected, MuteActionMode.entries.map(WebSyncScans::actionFor))
        val mutes = listOf(
            MuteWindow(1_000, 1_400, "secret", actionMode = MuteActionMode.BEEP),
            MuteWindow(2_000, 2_400, "allowed", actionMode = MuteActionMode.BEEP, enabled = false),
        )
        assertEquals("1000 bleep", actions(AdPolicyMode.OFF, mutes = mutes))
    }

    @Test
    fun theBrowserGetsTheNameOfTheSound_andTheSoftToneForAddedOnes() {
        assertEquals(listOf("soft", "warm", "classic"), BleepStyle.entries.map { WebSyncScans.soundFor(SoundChoice.Tone(it)) })
        assertEquals("quack", WebSyncScans.soundFor(SoundChoice.Pack(PackSound.QUACK)))
        assertEquals("soft", WebSyncScans.soundFor(SoundChoice.Own("content://bell")))
    }

    @Test
    fun aShowOnlySendsWhatItDoesDifferently() {
        assertNull(WebSyncScans.showFilters(null, null, null, null))
        val own = WebSyncScans.showFilters(false, ProfanityLevel.STRICT, AdPolicyMode.MARK_ONLY, setOf("sponsor_ad", "house_promo"))!!
        assertEquals(false, own.getBoolean("wordMuting"))
        assertEquals("STRICT", own.getString("profanity"))
        assertEquals("MARK_ONLY", own.getString("adPolicy"))
        assertEquals("""["house_promo","sponsor_ad"]""", own.getJSONArray("adSkipClasses").toString())
        assertEquals(1, WebSyncScans.showFilters(true, null, null, null)!!.length())
    }

    @Test
    fun theBrowserKnowsWhetherFilteringOnThePhoneUsesHours() {
        assertEquals("phone", WebSyncScans.filtersOn(WorkerMode.OFF, isActive = false))
        assertEquals("phone", WebSyncScans.filtersOn(WorkerMode.HUSHCAST_CLOUD, isActive = false))
        assertEquals("cloud", WebSyncScans.filtersOn(WorkerMode.HUSHCAST_CLOUD, isActive = true))
        assertEquals("computer", WebSyncScans.filtersOn(WorkerMode.SELF_HOSTED, isActive = true))
    }
}
