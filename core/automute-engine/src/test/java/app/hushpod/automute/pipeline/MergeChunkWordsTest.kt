package app.hushpod.automute.pipeline

import app.hushpod.automute.engine.Word
import org.junit.Assert.assertEquals
import org.junit.Test

class MergeChunkWordsTest {
    private fun wordsAt(startSec: Double, stepSec: Double, vararg tokens: String): List<Word> =
        tokens.mapIndexed { idx, tok ->
            val s = startSec + idx * stepSec
            Word(s, s + stepSec * 0.9, " $tok")
        }

    @Test
    fun stripsRepeatedPhraseAcrossChunkBoundaryWithHyphenationDifference() {
        val all = mutableListOf<Word>()
        val chunk0 = wordsAt(
            58.0, 0.3,
            "And", "in", "the", "background,", "you", "can", "see", "the", "12-year-old", "boy"
        )
        AutoMuteAnalyzer.mergeChunkWords(0.0, chunk0, all)

        // Chunk 1 starts at 55.0s -> overlapMidSec = 57.5s; DTW jitter shifts the repeated phrase past 57.5s
        val chunk1 = wordsAt(
            3.0, 0.3,
            "background,", "you", "can", "see", "the", "12", "year", "old", "boy", "who", "is", "harassing"
        )
        AutoMuteAnalyzer.mergeChunkWords(55.0, chunk1, all)

        val text = all.joinToString(" ") { it.text.trim() }
        assertEquals("And in the background, you can see the 12-year-old boy who is harassing", text)
    }

    @Test
    fun stripsExactRepeatedPhraseAtSeam() {
        val all = mutableListOf<Word>()
        val chunk0 = wordsAt(58.0, 0.25, "screaming,", "film", "through", "the", "window", "and", "you", "can")
        AutoMuteAnalyzer.mergeChunkWords(0.0, chunk0, all)

        val chunk1 = wordsAt(2.8, 0.25, "film", "through", "the", "window", "and", "you", "can", "see", "his", "body")
        AutoMuteAnalyzer.mergeChunkWords(55.0, chunk1, all)

        val text = all.joinToString(" ") { it.text.trim() }
        assertEquals("screaming, film through the window and you can see his body", text)
    }

    @Test
    fun dropsTruncatedEdgeWordsAndAvoidsDroppedWordsOnDtwLag() {
        val all = mutableListOf<Word>()
        // Chunk 0 has a truncated partial word "harass" at 59.9s after the clean phrase
        val chunk0 = wordsAt(56.0, 0.35, "you", "can", "see", "the", "boy", "harass")
        AutoMuteAnalyzer.mergeChunkWords(0.0, chunk0, all)

        // Chunk 1 has a garbled leading word "uh" at 55.2s, then matches "you can see the boy" and completes "harassing"
        val chunk1 = wordsAt(0.2, 0.35, "uh", "you", "can", "see", "the", "boy", "harassing", "people")
        AutoMuteAnalyzer.mergeChunkWords(55.0, chunk1, all)

        val text = all.joinToString(" ") { it.text.trim() }
        assertEquals("you can see the boy harassing people", text)
    }

    @Test
    fun preservesSpeechAfterSilenceAcrossChunkBoundary() {
        val all = mutableListOf<Word>()
        // Chunk 0 ends well before the 55s overlap window (silence from 48s..56s)
        val chunk0 = wordsAt(47.0, 0.3, "end", "of", "first", "topic.")
        AutoMuteAnalyzer.mergeChunkWords(0.0, chunk0, all)

        // Chunk 1 starts speaking at 56.0s (local 1.0s)
        val chunk1 = wordsAt(1.0, 0.3, "Now", "on", "to", "the", "next", "story.")
        AutoMuteAnalyzer.mergeChunkWords(55.0, chunk1, all)

        val text = all.joinToString(" ") { it.text.trim() }
        assertEquals("end of first topic. Now on to the next story.", text)
    }

    @Test
    fun deduplicatesSingleRepeatedWordInFallbackPath() {
        val all = mutableListOf<Word>()
        val chunk0 = wordsAt(56.8, 0.4, "Pause.", "Yeah.")
        AutoMuteAnalyzer.mergeChunkWords(0.0, chunk0, all)

        // Chunk 1 starts with the same single word "Yeah." right after 57.5s
        val chunk1 = wordsAt(2.6, 0.4, "Yeah.", "Exactly.")
        AutoMuteAnalyzer.mergeChunkWords(55.0, chunk1, all)

        val text = all.joinToString(" ") { it.text.trim() }
        assertEquals("Pause. Yeah. Exactly.", text)
    }
}
