package app.hushpod.automute.engine

import kotlin.math.max
import kotlin.math.min

/**
 * Methodology #2: Two-Stage "Scout → Verifier" Text Classifier Cascade.
 *
 * Stage 1 (Scout): Ultra-fast (< 1 ms/hr) lexical + structural + acoustic-boundary scorer
 * that evaluates every transcript segment and flags candidate sponsor windows (+ context margin).
 *
 * Stage 2 (Verifier): Only the scout-selected segments are passed to the heavy neural verifier
 * (`Qwen3-Embedding-0.6B` + `ad_tagger.onnx`), skipping ~75-85% of clearly editorial segments.
 *
 * Device-tier awareness (v1.0.9):
 * - [DeviceClass.ENTRY] & [DeviceClass.EVERYDAY]: Recommended default for on-device ad detection
 *   to cut Qwen3 CPU time & thermal load by ~4-5x.
 * - [DeviceClass.FLAGSHIP]: Can run either full-episode embedding (for embedding-based chapters)
 *   or Scout → Verifier cascade for fast ad-only / low-battery mode.
 */
object AdScoutCascade {

    data class ScoutConfig(
        val scoreThreshold: Float,
        val contextRadiusSegments: Int,
        val useCascadeByDefault: Boolean
    )

    data class ScoutResult(
        val selectedIndices: IntArray,
        val scores: FloatArray,
        val totalSegments: Int,
        val skippedFraction: Double
    )

    fun configFor(deviceClass: DeviceClass): ScoutConfig = when (deviceClass) {
        DeviceClass.ENTRY -> ScoutConfig(
            scoreThreshold = 0.28f,
            contextRadiusSegments = 2,
            useCascadeByDefault = true
        )
        DeviceClass.EVERYDAY -> ScoutConfig(
            scoreThreshold = 0.25f,
            contextRadiusSegments = 3,
            useCascadeByDefault = true
        )
        DeviceClass.FLAGSHIP -> ScoutConfig(
            scoreThreshold = 0.22f,
            contextRadiusSegments = 3,
            useCascadeByDefault = false
        )
    }

    private data class WeightedCue(val pattern: Regex, val weight: Float)

    private val HIGH_SIGNAL_CUES = listOf(
        WeightedCue(Regex("""\b(brought to you by|sponsored by|today'?s sponsor|this episode is brought to you)\b""", RegexOption.IGNORE_CASE), 0.75f),
        WeightedCue(Regex("""\b(promo code|offer code|use code|enter code|discount code|coupon code)\b""", RegexOption.IGNORE_CASE), 0.70f),
        WeightedCue(Regex("""\b(\d{1,2}\s*%|percent off|off your first|free trial|money[- ]back guarantee)\b""", RegexOption.IGNORE_CASE), 0.55f),
        WeightedCue(Regex("""\b(dot\s+com\s+slash|\.com/|go\s+to\s+[a-z0-9-]+\s+dot\s+(com|co|io|org))\b""", RegexOption.IGNORE_CASE), 0.65f),
        WeightedCue(Regex("""\b(check out|head over to|visit|sign up at|download the app|link in the show notes)\b""", RegexOption.IGNORE_CASE), 0.35f),
        WeightedCue(Regex("""\b(betterhelp|squarespace|athletic greens|ag1|nordvpn|expressvpn|audible|hellofresh|factor|casper|brooklinen|mint mobile|rocket money|shopify|ziprecruiter|indeed|draftkings|fanduel|prizepicks|lmnt|liquid i\.?v\.?|manscaped|raycon|aura|incogni|delete\s*me)\b""", RegexOption.IGNORE_CASE), 0.60f)
    )

    private val MEDIUM_SIGNAL_CUES = listOf(
        WeightedCue(Regex("""\b(quick break|short break|word from our sponsor|hear from our sponsor|back after this|right after this)\b""", RegexOption.IGNORE_CASE), 0.45f),
        WeightedCue(Regex("""\b(subscribe|membership|patreon|bonus episodes|ad[- ]free)\b""", RegexOption.IGNORE_CASE), 0.30f),
        WeightedCue(Regex("""\b(save\s+\$?\d+|first\s+order|free\s+shipping|limited\s+time)\b""", RegexOption.IGNORE_CASE), 0.40f)
    )

    /**
     * Scores a single segment's text and optional DAI/pre-pass hint.
     */
    fun scoreSegment(text: String, overlapsDaiGap: Boolean = false): Float {
        if (text.isBlank()) return 0f
        var score = if (overlapsDaiGap) 0.45f else 0f
        for (cue in HIGH_SIGNAL_CUES) {
            if (cue.pattern.containsMatchIn(text)) {
                score += cue.weight
            }
        }
        for (cue in MEDIUM_SIGNAL_CUES) {
            if (cue.pattern.containsMatchIn(text)) {
                score += cue.weight
            }
        }
        return score.coerceIn(0f, 1f)
    }

    /**
     * Runs Stage 1 Scout across all transcript segments and returns the sorted indices
     * of segments that should be forwarded to Stage 2 (Qwen3 + ad_tagger.onnx).
     */
    fun scoutSegments(
        segments: List<Segment>,
        deviceClass: DeviceClass = DeviceClass.EVERYDAY,
        daiCandidateSpansSec: List<Pair<Double, Double>> = emptyList(),
        configOverride: ScoutConfig? = null
    ): ScoutResult {
        if (segments.isEmpty()) {
            return ScoutResult(IntArray(0), FloatArray(0), 0, 1.0)
        }
        val cfg = configOverride ?: configFor(deviceClass)
        val n = segments.size
        val scores = FloatArray(n)
        val selected = BooleanArray(n)

        for (i in 0 until n) {
            val seg = segments[i]
            val inDai = daiCandidateSpansSec.any { (gs, ge) -> seg.start < ge && seg.end > gs }
            val s = scoreSegment(seg.text, overlapsDaiGap = inDai)
            scores[i] = s
            if (s >= cfg.scoreThreshold) {
                val lo = max(0, i - cfg.contextRadiusSegments)
                val hi = min(n - 1, i + cfg.contextRadiusSegments)
                for (j in lo..hi) {
                    selected[j] = true
                }
            }
        }

        val indices = ArrayList<Int>(n / 4)
        for (i in 0 until n) {
            if (selected[i]) indices.add(i)
        }
        val skippedFrac = 1.0 - (indices.size.toDouble() / n.toDouble())
        return ScoutResult(
            selectedIndices = indices.toIntArray(),
            scores = scores,
            totalSegments = n,
            skippedFraction = skippedFrac
        )
    }
}
