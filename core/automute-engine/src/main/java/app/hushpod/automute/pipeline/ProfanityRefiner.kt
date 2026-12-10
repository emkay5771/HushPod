package app.hushpod.automute.pipeline

import app.hushpod.automute.engine.Word
import app.hushpod.automute.matcher.WordMatcher

/**
 * Targeted second-pass beam-search refiner for on-device Whisper word muting.
 *
 * Runs per 60s chunk while native PCM is still in memory:
 * 1. **False-positive verification:** Re-decodes a short +/-2.0s window with beam_size=5 around
 *    every candidate mute hit. If beam-5 hears a non-matching phrase (e.g. "were held" instead of
 *    "will hell"), replaces the misheard span so clean speech is not muted.
 * 2. **Missed-word recovery:** Scans for high-risk phonetic confusables (e.g. "to how", "fox",
 *    "ship", "ducking") and active-speech gaps after common lead-in words ("the", "get", "oh",
 *    "holy", etc.), re-decodes up to [MAX_SUSPECT_WINDOWS_PER_CHUNK] tiny +/-1.5s windows with
 *    beam_size=5, and splices in beam-5 words ONLY when a real enabled mute rule matches.
 */
object ProfanityRefiner {
    const val REFINEMENT_BEAM_SIZE = 5
    private const val VERIFY_PAD_SEC = 2.0
    private const val RECOVER_PAD_SEC = 1.5
    private const val SPLICE_MARGIN_SEC = 0.35
    private const val MAX_SUSPECT_WINDOWS_PER_CHUNK = 3
    private const val MIN_GAP_SEC = 0.25
    private const val MAX_GAP_SEC = 1.8
    private const val MIN_GAP_RMS = 0.025f
    private val CLEAN_RE = Regex("[^a-z']")

    private val LEAD_IN_WORDS = setOf(
        "the", "a", "oh", "holy", "full", "piece", "of", "so", "no", "what",
        "this", "that", "my", "your", "some", "get", "dont", "don't", "give"
    )

    // Common Whisper base.en/tiny.en mishearings of profanity tokens.
    private val CONFUSABLE_WORDS = setOf(
        "how", "held", "hail", "heal", "heck",
        "fox", "fork", "fudge", "funk", "duck", "ducking", "tucking", "trucking",
        "buck", "bucking", "pluck", "plucking", "freaking", "fricking",
        "ship", "sheet", "shoot", "shut", "shuck", "shed", "sit", "sitting",
        "beach", "pitch", "stitch", "witch", "ditch", "bass", "ash",
        "dam", "dame", "cram", "crab", "scrap"
    )

    // Words like "how" or "sit" are super common on their own, so only treat them as suspect when
    // preceded by a profanity lead-in (e.g. "get to how" / "what the how" / "oh sit").
    private val LEAD_IN_REQUIRED_CONFUSABLES = setOf(
        "how", "held", "sit", "sitting", "ship", "sheet", "shoot", "shut", "shed",
        "pitch", "rich", "ditch", "bass", "ash", "dam", "crab", "scrap", "duck", "buck", "fork", "fox"
    )

    private data class SuspectWindow(
        val centerStart: Double,
        val centerEnd: Double,
        val isCandidateHit: Boolean,
        val priority: Double
    )

    private fun norm(text: String): String = text.lowercase().replace(CLEAN_RE, "")

    /**
     * Refines [chunkWords] (chunk-local seconds) against [compiledRules] using [decodeWindow]
     * (which re-decodes `[startSec, endSec)` at `beam_size = 5`) and [rmsAt] for active-speech
     * gap detection. Returns the refined word list in chunk-local seconds.
     */
    fun refineChunk(
        chunkWords: List<Word>,
        chunkDurSec: Double,
        compiledRules: WordMatcher.CompiledRules,
        rmsAt: (Double, Double) -> Float,
        decodeWindow: (Double, Double) -> List<Word>,
        enableGapRecovery: Boolean = false
    ): List<Word> {
        if (chunkWords.isEmpty() || chunkDurSec <= 0.5) return chunkWords

        var words = chunkWords

        // Pass 1: Verify every candidate mute hit with beam_size = 5 to eliminate false positives.
        val initialHits = WordMatcher.matchWords(words, compiledRules, prePadMs = 0L, postPadMs = 0L)
        val verifiedWindows = ArrayList<Pair<Double, Double>>(initialHits.size)
        for (hit in initialHits) {
            val h0 = hit.startMs / 1000.0
            val h1 = hit.endMs / 1000.0
            if (verifiedWindows.any { (a, b) -> h0 <= b + 0.5 && h1 >= a - 0.5 }) continue
            verifiedWindows.add(h0 to h1)

            val w0 = (h0 - VERIFY_PAD_SEC).coerceAtLeast(0.0)
            val w1 = (h1 + VERIFY_PAD_SEC).coerceAtMost(chunkDurSec)
            val beamWords = decodeWindow(w0, w1)
            if (beamWords.isEmpty()) continue

            val beamHits = WordMatcher.matchWords(beamWords, compiledRules, prePadMs = 0L, postPadMs = 0L)
            val confirmed = beamHits.any { bh ->
                val b0 = bh.startMs / 1000.0
                val b1 = bh.endMs / 1000.0
                b0 <= h1 + 0.6 && b1 >= h0 - 0.6
            }
            if (!confirmed) {
                // Beam-5 heard clean speech where greedy/beam-1 heard profanity: splice beam-5 words in.
                words = spliceWindow(words, beamWords, h0 - SPLICE_MARGIN_SEC, h1 + SPLICE_MARGIN_SEC)
            }
        }

        // Pass 2: Recover missed profanity in suspect confusable / active-speech gap windows.
        val suspects = findSuspectWindows(words, verifiedWindows, rmsAt, enableGapRecovery)
        for (s in suspects) {
            val w0 = (s.centerStart - RECOVER_PAD_SEC).coerceAtLeast(0.0)
            val w1 = (s.centerEnd + RECOVER_PAD_SEC).coerceAtMost(chunkDurSec)
            val beamWords = decodeWindow(w0, w1)
            if (beamWords.isEmpty()) continue

            val recoveredHits = WordMatcher.matchWords(beamWords, compiledRules, prePadMs = 0L, postPadMs = 0L)
                .filter { bh ->
                    val b0 = bh.startMs / 1000.0
                    val b1 = bh.endMs / 1000.0
                    b0 <= s.centerEnd + 0.45 && b1 >= s.centerStart - 0.45
                }
            if (recoveredHits.isNotEmpty()) {
                val r0 = recoveredHits.minOf { it.startMs / 1000.0 } - SPLICE_MARGIN_SEC
                val r1 = recoveredHits.maxOf { it.endMs / 1000.0 } + SPLICE_MARGIN_SEC
                words = spliceWindow(words, beamWords, r0, r1)
            }
        }

        return words
    }

    private fun findSuspectWindows(
        words: List<Word>,
        alreadyChecked: List<Pair<Double, Double>>,
        rmsAt: (Double, Double) -> Float,
        enableGapRecovery: Boolean = false
    ): List<SuspectWindow> {
        val candidates = ArrayList<SuspectWindow>()

        // Type A: High-risk confusables (e.g. "get to how" -> "get the hell", "ducking" -> "fucking")
        for (i in words.indices) {
            val tok = norm(words[i].text)
            if (tok !in CONFUSABLE_WORDS) continue
            val prev1 = if (i >= 1) norm(words[i - 1].text) else ""
            val prev2 = if (i >= 2) norm(words[i - 2].text) else ""
            val hasLeadIn = prev1 in LEAD_IN_WORDS ||
                (prev1 == "to" && prev2 in LEAD_IN_WORDS) ||
                prev2 in LEAD_IN_WORDS
            if (tok in LEAD_IN_REQUIRED_CONFUSABLES && !hasLeadIn) continue

            val c0 = words[i].start
            val c1 = words[i].end
            if (alreadyChecked.any { (a, b) -> c0 <= b + 0.5 && c1 >= a - 0.5 }) continue
            val prio = if (tok !in LEAD_IN_REQUIRED_CONFUSABLES) 4.0 else 2.5
            candidates.add(SuspectWindow(c0, c1, isCandidateHit = false, priority = prio))
        }

        // Type B: Active-speech gaps right after a profanity lead-in word (disabled by default per Rev 4)
        if (enableGapRecovery) {
            for (i in 0 until words.lastIndex) {
                val prevTok = norm(words[i].text)
                if (prevTok !in LEAD_IN_WORDS) continue
                val g0 = words[i].end
                val g1 = words[i + 1].start
                val gap = g1 - g0
                if (gap < MIN_GAP_SEC || gap > MAX_GAP_SEC) continue
                if (alreadyChecked.any { (a, b) -> g0 <= b + 0.5 && g1 >= a - 0.5 }) continue
                val rms = rmsAt(g0 + 0.04, g1 - 0.04)
                if (rms >= MIN_GAP_RMS) {
                    candidates.add(SuspectWindow(g0, g1, isCandidateHit = false, priority = 1.0 + rms * 20.0))
                }
            }
        }

        if (candidates.isEmpty()) return emptyList()
        candidates.sortByDescending { it.priority }
        val selected = ArrayList<SuspectWindow>(MAX_SUSPECT_WINDOWS_PER_CHUNK)
        for (cand in candidates) {
            if (selected.size >= MAX_SUSPECT_WINDOWS_PER_CHUNK) break
            if (selected.any { s -> cand.centerStart <= s.centerEnd + 1.5 && cand.centerEnd >= s.centerStart - 1.5 }) {
                continue
            }
            selected.add(cand)
        }
        return selected
    }

    /**
     * Replaces words in [original] whose midpoint lies inside `[replaceStart, replaceEnd]` with
     * the corresponding words from [replacement] whose midpoint lies inside the same span.
     */
    internal fun spliceWindow(
        original: List<Word>,
        replacement: List<Word>,
        replaceStart: Double,
        replaceEnd: Double
    ): List<Word> {
        val mid: (Word) -> Double = { (it.start + it.end) * 0.5 }
        val repSlice = replacement.filter { w ->
            val m = mid(w)
            m in replaceStart..replaceEnd && w.text.isNotBlank()
        }
        if (repSlice.isEmpty()) return original

        val out = ArrayList<Word>(original.size + repSlice.size)
        var inserted = false
        for (w in original) {
            val m = mid(w)
            if (m < replaceStart) {
                out.add(w)
            } else if (m <= replaceEnd) {
                if (!inserted) {
                    out.addAll(repSlice)
                    inserted = true
                }
            } else {
                if (!inserted) {
                    out.addAll(repSlice)
                    inserted = true
                }
                out.add(w)
            }
        }
        if (!inserted) {
            out.addAll(repSlice)
        }
        return out
    }
}
