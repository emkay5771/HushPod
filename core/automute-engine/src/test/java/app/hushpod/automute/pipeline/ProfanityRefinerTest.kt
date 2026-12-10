package app.hushpod.automute.pipeline

import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.engine.Transcriber
import app.hushpod.automute.engine.Word
import app.hushpod.automute.matcher.MuteRule
import app.hushpod.automute.matcher.WordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfanityRefinerTest {
    private val rules = WordMatcher.compileRules(
        listOf(
            MuteRule(id = 1L, pattern = "hell", enabled = true),
            MuteRule(id = 2L, pattern = "fuck", enabled = true)
        ),
        MuteActionMode.HARD_SILENCE
    )

    private fun wordsAt(start: Double, step: Double, vararg tokens: String): List<Word> =
        tokens.mapIndexed { idx, tok ->
            val s = start + idx * step
            Word(s, s + step * 0.85, " $tok")
        }

    @Test
    fun eliminatesFalsePositiveMuteWhenBeam5HearsCleanSpeech() {
        // Greedy/beam-1 misheard "were held" as "will hell"
        val chunk = wordsAt(10.0, 0.3, "if", "the", "election", "will", "hell", "right", "now")
        val beam5 = wordsAt(10.0, 0.3, "if", "the", "election", "were", "held", "right", "now")

        val refined = ProfanityRefiner.refineChunk(
            chunkWords = chunk,
            chunkDurSec = 60.0,
            compiledRules = rules,
            rmsAt = { _, _ -> 0f },
            decodeWindow = { _, _ -> beam5 }
        )

        val mutes = WordMatcher.matchWords(refined, rules)
        assertTrue("False-positive 'hell' should be eliminated", mutes.isEmpty())
        assertTrue(refined.joinToString("") { it.text }.contains("were held"))
    }

    @Test
    fun recoversMissedProfanityFromLeadInConfusable() {
        // Greedy/beam-1 misheard "get the hell off" as "get to how off"
        val chunk = wordsAt(20.0, 0.3, "pick", "up", "his", "hat,", "get", "to", "how", "off", "the", "subway")
        val beam5 = wordsAt(20.0, 0.3, "pick", "up", "his", "hat,", "get", "the", "hell", "off", "the", "subway")

        val refined = ProfanityRefiner.refineChunk(
            chunkWords = chunk,
            chunkDurSec = 60.0,
            compiledRules = rules,
            rmsAt = { _, _ -> 0f },
            decodeWindow = { _, _ -> beam5 }
        )

        val mutes = WordMatcher.matchWords(refined, rules)
        assertEquals(1, mutes.size)
        assertEquals("hell", mutes[0].word.lowercase())
    }

    @Test
    fun recoversDroppedProfanityInActiveSpeechGapAfterLeadIn() {
        // Active-speech 0.45s gap after "what the" where a swear word was dropped
        val chunk = listOf(
            Word(5.0, 5.2, " what"),
            Word(5.2, 5.4, " the"),
            Word(5.95, 6.2, " happened")
        )
        val beam5 = listOf(
            Word(5.0, 5.2, " what"),
            Word(5.2, 5.4, " the"),
            Word(5.5, 5.85, " fuck"),
            Word(5.95, 6.2, " happened")
        )

        val refined = ProfanityRefiner.refineChunk(
            chunkWords = chunk,
            chunkDurSec = 60.0,
            compiledRules = rules,
            rmsAt = { _, _ -> 0.06f },
            decodeWindow = { _, _ -> beam5 },
            enableGapRecovery = true
        )

        val mutes = WordMatcher.matchWords(refined, rules)
        assertEquals(1, mutes.size)
        assertEquals("fuck", mutes[0].word.lowercase())
    }

    @Test
    fun stripsLeakedInitialPromptFromLeadingWords() {
        val leaked = wordsAt(
            0.0, 0.25,
            "Hello,", "and", "welcome", "back", "to", "the", "show.", "Today", "we", "discuss"
        )
        assertEquals(7, Transcriber.promptLeakWordCount(leaked, Transcriber.DEFAULT_INITIAL_PROMPT))

        val normal = wordsAt(0.0, 0.25, "Today", "we", "discuss", "podcasts.")
        assertEquals(0, Transcriber.promptLeakWordCount(normal, Transcriber.DEFAULT_INITIAL_PROMPT))
    }
}
