package app.hushpod.automute

import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.engine.Word
import app.hushpod.automute.matcher.BuiltInFilters
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.MuteRule
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.automute.matcher.Severity
import app.hushpod.automute.matcher.WordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchOnceFilterTest {

    @Test
    fun `match-once preserves distinct ruleIds on adjacent hits and filters dynamically across tiers`() {
        val strongWord = BuiltInFilters.shownProfanity(Severity.STRONG).first()
        val mildWord = BuiltInFilters.shownProfanity(Severity.MILD).first()
        val customRule = MuteRule(
            id = 42L,
            pattern = "spoilerword",
            isRegex = false,
            category = "Custom",
            enabled = true,
            actionMode = MuteActionMode.HARD_SILENCE
        )

        val allRules = BuiltInFilters.rulesFor(BuiltInFilters.ALL_STRICT_SETTINGS) + customRule
        val compiled = WordMatcher.compileRules(allRules, MuteActionMode.HARD_SILENCE)

        // Adjacent overlapping-pad hits from different severity tiers + custom rule:
        val transcript = listOf(
            Word(1.00, 1.25, " $strongWord"),
            Word(1.27, 1.50, " $mildWord"),
            Word(3.00, 3.30, " spoilerword")
        )

        val windows = WordMatcher.matchWords(
            words = transcript,
            compiled = compiled,
            prePadMs = 80L,
            postPadMs = 100L,
            mergeAcrossRules = false
        )

        // Even though strongWord (end+100 = 1350) and mildWord (start-80 = 1190) overlap in padding,
        // mergeAcrossRules = false keeps their distinct ruleIds intact for instant station switching!
        assertEquals(3, windows.size)

        fun activeWordsFor(settings: FilterSettings): Set<String> {
            return windows.filter { w ->
                !BuiltInFilters.isBuiltInId(w.ruleId) || BuiltInFilters.isRuleActiveFor(w.ruleId, settings)
            }.map { it.word.lowercase() }.toSet()
        }

        // Strict station ("Family Carpool"): mutes strong + mild + custom
        val strictMuted = activeWordsFor(FilterSettings(profanity = ProfanityLevel.STRICT, explicit = true, religious = true))
        assertTrue(strongWord in strictMuted)
        assertTrue(mildWord in strictMuted)
        assertTrue("spoilerword" in strictMuted)

        // Light station: mutes strong + custom, lets mild word play cleanly
        val lightMuted = activeWordsFor(FilterSettings(profanity = ProfanityLevel.LIGHT, explicit = false, religious = false))
        assertTrue(strongWord in lightMuted)
        assertFalse(mildWord in lightMuted)
        assertTrue("spoilerword" in lightMuted)

        // Built-in off (custom rules still active when word muting is enabled): only custom rule muted
        val offBuiltIn = activeWordsFor(FilterSettings(profanity = ProfanityLevel.OFF, explicit = false, religious = false))
        assertFalse(strongWord in offBuiltIn)
        assertFalse(mildWord in offBuiltIn)
        assertTrue("spoilerword" in offBuiltIn)
    }
}
