package app.hushpod.scanner

import app.hushpod.R
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.ui.scanner.OnAirFilterLabel
import app.hushpod.ui.scanner.ShieldState
import app.hushpod.ui.scanner.onAirFilterLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class OnAirFilterLabelTest {

    private fun policy(words: Boolean, ads: AdPolicyMode) = ResolvedAudioPolicy(
        wordMutingEnabled = words,
        filterSettings = FilterSettings(),
        adPolicy = ads,
        speed = 1f,
        holdUntilClean = false,
        filterTier = PolicySourceTier.GLOBAL,
        adTier = PolicySourceTier.GLOBAL,
        speedTier = PolicySourceTier.GLOBAL
    )

    private val both = policy(words = true, ads = AdPolicyMode.AUTO_SKIP)
    private val wordsOnly = policy(words = true, ads = AdPolicyMode.OFF)
    private val adsOnly = policy(words = false, ads = AdPolicyMode.AUTO_SKIP)

    @Test
    fun `an episode that wasn't filtered is never called clean or free of ads`() {
        val unfinished = listOf(ShieldState.NOT_CHECKED, ShieldState.FAILED, ShieldState.QUEUED)
        for (rules in listOf(both, wordsOnly, adsOnly)) {
            for (shield in unfinished) {
                assertEquals("$shield", OnAirFilterLabel.NOT_FILTERED, onAirFilterLabel(rules, shield))
            }
            assertEquals(OnAirFilterLabel.FILTERING, onAirFilterLabel(rules, ShieldState.CHECKING))
        }
    }

    @Test
    fun `a filtered episode says what was done`() {
        assertEquals(OnAirFilterLabel.CLEAN, onAirFilterLabel(both, ShieldState.READY))
        assertEquals(OnAirFilterLabel.CLEAN, onAirFilterLabel(wordsOnly, ShieldState.READY))
        assertEquals(OnAirFilterLabel.ADS_SKIPPED, onAirFilterLabel(adsOnly, ShieldState.READY))
    }

    @Test
    fun `with only the words filtered, the ads still count`() {
        assertEquals(OnAirFilterLabel.CLEAN, onAirFilterLabel(wordsOnly, ShieldState.WORD_MUTE_ONLY))
        assertEquals(OnAirFilterLabel.READY, onAirFilterLabel(both, ShieldState.WORD_MUTE_ONLY))
        assertEquals(OnAirFilterLabel.NOT_FILTERED, onAirFilterLabel(adsOnly, ShieldState.WORD_MUTE_ONLY))
    }

    @Test
    fun `original audio stays original, and nothing is claimed before the rules are known`() {
        val original = policy(words = false, ads = AdPolicyMode.OFF)
        ShieldState.entries.forEach {
            assertEquals(OnAirFilterLabel.ORIGINAL, onAirFilterLabel(original, it))
            assertEquals(OnAirFilterLabel.READY, onAirFilterLabel(null, it))
        }
    }

    @Test
    fun `a paused episode never says it's on air`() {
        assertEquals(
            R.string.scanner_status_paused_not_filtered,
            OnAirFilterLabel.FILTERING.textRes(playing = false)
        )
    }
}
