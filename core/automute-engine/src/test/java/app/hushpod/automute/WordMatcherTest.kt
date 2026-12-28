package app.hushpod.automute

import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.engine.Word
import app.hushpod.automute.matcher.MuteRule
import app.hushpod.automute.matcher.PresetDictionaries
import app.hushpod.automute.matcher.WordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordMatcherTest {

    @Test
    fun matchesMaskedProfanityAndPluralsWithPadding() {
        val words = listOf(
            Word(1.0, 1.3, " What"),
            Word(1.3, 1.6, " the"),
            Word(1.6, 2.0, " f***"),
            Word(2.0, 2.3, " is"),
            Word(2.3, 2.7, " going"),
            Word(5.0, 5.4, " fucks")
        )
        val rules = PresetDictionaries.profanityRules(MuteActionMode.HARD_SILENCE)
        val windows = WordMatcher.matchWords(words, rules, prePadMs = 80L, postPadMs = 100L)

        assertEquals(2, windows.size)
        // Adjacent 300ms words ("the" and "is") bound overlap to max(15, 300/4) = 75ms
        assertEquals(1525L, windows[0].startMs)
        assertEquals(2075L, windows[0].endMs)
        // Isolated word ("fucks") with 2.3s gap before extends back up to MAX_PRE_GAP_EXTENSION_MS (300ms)
        assertEquals(4700L, windows[1].startMs)
        assertEquals(5500L, windows[1].endMs)
    }

    @Test
    fun preGapExtensionCoversRequiredCases() {
        val rules = PresetDictionaries.profanityRules(MuteActionMode.HARD_SILENCE)

        // 1. 410 ms gap (64:09 case) -> 300 ms before swear
        val gap410 = WordMatcher.matchWords(
            listOf(Word(1.0, 1.5, "hey"), Word(1.91, 2.3, "fuck")),
            rules, prePadMs = 80L, postPadMs = 100L
        )
        assertEquals(1610L, gap410[0].startMs)
        assertEquals(2400L, gap410[0].endMs)

        // 2. 200 ms gap -> exact end of previous word
        val gap200 = WordMatcher.matchWords(
            listOf(Word(1.0, 1.5, "hey"), Word(1.70, 2.1, "fuck")),
            rules, prePadMs = 80L, postPadMs = 100L
        )
        assertEquals(1500L, gap200[0].startMs)
        assertEquals(2200L, gap200[0].endMs)

        // 3. 50 ms gap or no gap -> same as today (neighbor-bounded overlap)
        val gap50 = WordMatcher.matchWords(
            listOf(Word(1.0, 1.4, "hey"), Word(1.45, 1.8, "fuck")),
            rules, prePadMs = 80L, postPadMs = 100L
        )
        assertEquals(1370L, gap50[0].startMs) // 1450 - min(80, 50 + 100)
        val gap0 = WordMatcher.matchWords(
            listOf(Word(1.0, 1.4, "hey"), Word(1.40, 1.8, "fuck")),
            rules, prePadMs = 80L, postPadMs = 100L
        )
        assertEquals(1320L, gap0[0].startMs) // 1400 - min(80, 0 + 100)

        // 4. Swear is the first word -> same as today (full prePadMs)
        val firstWord = WordMatcher.matchWords(
            listOf(Word(1.0, 1.4, "fuck"), Word(1.4, 1.8, "yeah")),
            rules, prePadMs = 80L, postPadMs = 100L
        )
        assertEquals(920L, firstWord[0].startMs)

        // 5. 0 ms padding -> starts exactly at swear (leaves ProfanityRefiner untouched)
        val zeroPad = WordMatcher.matchWords(
            listOf(Word(1.0, 1.5, "hey"), Word(1.91, 2.3, "fuck")),
            rules, prePadMs = 0L, postPadMs = 0L
        )
        assertEquals(1910L, zeroPad[0].startMs)
        assertEquals(2300L, zeroPad[0].endMs)

        // 6. Two-word phrase -> based on gap before its first word
        val phraseRules = listOf(MuteRule(id = 1, pattern = "brand name", actionMode = MuteActionMode.HARD_SILENCE))
        val phrase = WordMatcher.matchWords(
            listOf(Word(1.0, 1.5, "hey"), Word(1.91, 2.2, "brand"), Word(2.2, 2.6, "name")),
            phraseRules, prePadMs = 80L, postPadMs = 100L
        )
        assertEquals(1610L, phrase[0].startMs) // 1910 - 300
        assertEquals(2700L, phrase[0].endMs)

        // 7. Tight (40/60), Balanced (80/100), and Wide (150/180) -> rule applies to all three
        val sample = listOf(Word(1.0, 1.5, "hey"), Word(1.91, 2.3, "fuck"))
        for (precision in app.hushpod.automute.engine.MuteTimingPrecision.entries) {
            val w = WordMatcher.matchWords(sample, rules, prePadMs = precision.prePadMs, postPadMs = precision.postPadMs)
            assertEquals("Expected 300ms pre-gap extension for ${precision.name}", 1610L, w[0].startMs)
            assertEquals(2300L + precision.postPadMs, w[0].endMs)
        }
    }

    @Test
    fun boundsPaddingAgainstShortAdjacentWords() {
        val words = listOf(
            Word(1.00, 1.12, " a"),      // 120ms -> maxOverlap = 30ms
            Word(1.12, 1.40, " fuck"),
            Word(1.40, 1.48, " it")      // 80ms  -> maxOverlap = 20ms
        )
        val rules = PresetDictionaries.profanityRules(MuteActionMode.HARD_SILENCE)
        val windows = WordMatcher.matchWords(words, rules, prePadMs = 80L, postPadMs = 100L)

        assertEquals(1, windows.size)
        assertEquals(1090L, windows[0].startMs) // 1120 - 30
        assertEquals(1420L, windows[0].endMs)   // 1400 + 20
    }

    @Test
    fun matchesCompoundPhrasesAndRegex() {
        val words = listOf(
            Word(0.5, 0.8, " This"),
            Word(0.8, 1.1, " is"),
            Word(1.1, 1.5, " brand"),
            Word(1.5, 1.9, " name"),
            Word(3.0, 3.5, " sponsor123")
        )
        val rules = listOf(
            MuteRule(id = 1, pattern = "brand name", actionMode = MuteActionMode.VOLUME_DUCK),
            MuteRule(id = 2, pattern = "^sponsor\\d+$", isRegex = true, actionMode = MuteActionMode.SAMPLE_DROP_MICRO_SKIP)
        )
        val windows = WordMatcher.matchWords(words, rules, prePadMs = 50L, postPadMs = 50L)

        assertEquals(2, windows.size)
        assertTrue(windows.any { it.actionMode == MuteActionMode.VOLUME_DUCK && it.word == "brand name" })
        assertTrue(windows.any { it.actionMode == MuteActionMode.SAMPLE_DROP_MICRO_SKIP && it.word == "sponsor123" })
    }
}
