package app.hushpod.automute.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParakeetAndPipelineFixesTest {

    @Test
    fun parakeetTokensToWordsJoinsBpeAndShiftsStartBy80Ms() {
        val tokens = arrayOf("\u2581hello", "\u2581fuck", "ing", "\u2581world.")
        val timestamps = floatArrayOf(1.00f, 1.50f, 1.62f, 2.00f)
        val durations = floatArrayOf(0.20f, 0.10f, 0.12f, 0.25f)

        val words = ParakeetTranscriber.tokensToWords(tokens, timestamps, durations, windowOffsetSec = 10.0)
        assertEquals(3, words.size)
        assertEquals(" hello", words[0].text)
        assertEquals(10.92, words[0].start, 0.005)
        assertEquals(" fucking", words[1].text)
        assertEquals(11.42, words[1].start, 0.005)
        assertEquals(11.74, words[1].end, 0.005)
        assertEquals(" world.", words[2].text)
        assertEquals(11.92, words[2].start, 0.005)

        val extended = ParakeetTranscriber.extendWordEnds(words)
        assertEquals(11.86, extended[1].end, 0.005) // 11.74 + 0.12 <= 11.92
    }

    @Test
    fun sentenceSplitterBreaksAcrossPauseOf1500Ms() {
        val words = listOf(
            Word(1.0, 1.4, " cream"),
            Word(1.4, 1.8, " cheese"),
            Word(1.8, 2.2, " com"), // missing period
            Word(4.0, 4.4, " Okay,"), // 1.8s gap
            Word(4.4, 4.9, " patriarch.")
        )
        val segs = SentenceSplitter.split(words)
        assertEquals(2, segs.size)
        assertEquals("cream cheese com", segs[0].text)
        assertEquals("Okay, patriarch.", segs[1].text)
    }

    @Test
    fun cpuTopologyParsesCpusAllowedList() {
        assertEquals(4, CpuTopology.parseCpuListCount("0-3"))
        assertEquals(6, CpuTopology.parseCpuListCount("0-3,6-7"))
        assertEquals(2, CpuTopology.parseCpuListCount("4,7"))
        assertTrue(CpuTopology.allowedCoreCount() >= 1)
    }
}
