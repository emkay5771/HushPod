package app.hushpod.ui.dialog.bottomsheet.media

import app.hushpod.automute.engine.Word
import org.junit.Assert.assertEquals
import org.junit.Test

class JoinWordsWithSpacesTest {
    @Test
    fun insertsSpacesBetweenSpaceStrippedCloudWords() {
        val cloudWords = listOf(
            Word(0.0, 0.2, "This"),
            Word(0.2, 0.5, "holiday,"),
            Word(0.5, 0.7, "all"),
            Word(0.7, 1.0, "plans,"),
            Word(1.0, 1.2, "even"),
            Word(1.2, 1.6, "unlimited,"),
            Word(1.6, 1.8, "are"),
            Word(1.8, 2.0, "just"),
            Word(2.0, 2.3, "$15"),
            Word(2.3, 2.4, "a"),
            Word(2.4, 2.7, "month.")
        )
        assertEquals(
            "This holiday, all plans, even unlimited, are just $15 a month.",
            joinWordsWithSpaces(cloudWords)
        )
    }

    @Test
    fun preservesWhisperLeadingSpacesAndAttachedPunctuation() {
        val whisperWords = listOf(
            Word(0.0, 0.2, " We"),
            Word(0.2, 0.3, "'re"),
            Word(0.3, 0.6, " gonna"),
            Word(0.6, 0.9, " stick"),
            Word(0.9, 1.0, ".")
        )
        assertEquals("We're gonna stick.", joinWordsWithSpaces(whisperWords))
    }
}
