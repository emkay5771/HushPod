package app.hushpod.automute.engine

import kotlin.math.max
import kotlin.math.min

/**
 * Methodology #5: Evaluation Methodology (Editorial-Loss Budget + Ad-Free Controls).
 *
 * Replays a labeled episode corpus (including ad-free control episodes targeting 0.0 s
 * false positives) and reports:
 * - Ad-second recall (%)
 * - Editorial seconds removed per audio hour (s/hr)
 * - Ad-free control false-positive seconds (s)
 * - Precision / F1 on ad seconds
 */
object AdEvaluationHarness {

    data class IntervalSec(val startSec: Double, val endSec: Double) {
        val durationSec: Double get() = (endSec - startSec).coerceAtLeast(0.0)
    }

    data class LabeledEpisode(
        val id: String,
        val durationSec: Double,
        val isAdFreeControl: Boolean,
        val groundTruthAds: List<IntervalSec>
    )

    data class EpisodeScore(
        val episodeId: String,
        val isAdFreeControl: Boolean,
        val truePositiveSec: Double,
        val falsePositiveSec: Double,
        val falseNegativeSec: Double,
        val groundTruthAdSec: Double,
        val predictedAdSec: Double
    )

    data class CorpusReport(
        val episodeScores: List<EpisodeScore>,
        val totalAudioHours: Double,
        val adSecondRecallPct: Double,
        val adSecondPrecisionPct: Double,
        val editorialRemovedSecPerHour: Double,
        val adFreeControlFalsePositiveSec: Double,
        val adFreeControlCount: Int
    )

    private fun mergeIntervals(intervals: List<IntervalSec>): List<IntervalSec> {
        val valid = intervals.filter { it.endSec > it.startSec }.sortedBy { it.startSec }
        if (valid.isEmpty()) return emptyList()
        val out = ArrayList<IntervalSec>(valid.size)
        var cur = valid[0]
        for (i in 1 until valid.size) {
            val nxt = valid[i]
            if (nxt.startSec <= cur.endSec) {
                cur = IntervalSec(cur.startSec, max(cur.endSec, nxt.endSec))
            } else {
                out.add(cur)
                cur = nxt
            }
        }
        out.add(cur)
        return out
    }

    private fun overlapSec(a: List<IntervalSec>, b: List<IntervalSec>): Double {
        var total = 0.0
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            val lo = max(a[i].startSec, b[j].startSec)
            val hi = min(a[i].endSec, b[j].endSec)
            if (hi > lo) total += (hi - lo)
            if (a[i].endSec < b[j].endSec) i++ else j++
        }
        return total
    }

    fun evaluateEpisode(
        episode: LabeledEpisode,
        predictedAds: List<IntervalSec>
    ): EpisodeScore {
        val gt = mergeIntervals(episode.groundTruthAds)
        val pred = mergeIntervals(predictedAds)
        val gtSec = gt.sumOf { it.durationSec }
        val predSec = pred.sumOf { it.durationSec }
        val tp = overlapSec(gt, pred)
        val fp = (predSec - tp).coerceAtLeast(0.0)
        val fn = (gtSec - tp).coerceAtLeast(0.0)
        return EpisodeScore(
            episodeId = episode.id,
            isAdFreeControl = episode.isAdFreeControl,
            truePositiveSec = tp,
            falsePositiveSec = fp,
            falseNegativeSec = fn,
            groundTruthAdSec = gtSec,
            predictedAdSec = predSec
        )
    }

    fun evaluateCorpus(
        episodes: List<LabeledEpisode>,
        predictionsByEpisodeId: Map<String, List<IntervalSec>>
    ): CorpusReport {
        val scores = episodes.map { ep ->
            evaluateEpisode(ep, predictionsByEpisodeId[ep.id].orEmpty())
        }
        val totalAudioHours = episodes.sumOf { it.durationSec } / 3600.0
        val totalTp = scores.sumOf { it.truePositiveSec }
        val totalFp = scores.sumOf { it.falsePositiveSec }
        val totalGt = scores.sumOf { it.groundTruthAdSec }
        val totalPred = scores.sumOf { it.predictedAdSec }

        val recallPct = if (totalGt > 0.0) (totalTp / totalGt) * 100.0 else 100.0
        val precisionPct = if (totalPred > 0.0) (totalTp / totalPred) * 100.0 else 100.0
        val editorialRemovedPerHr = if (totalAudioHours > 0.0) totalFp / totalAudioHours else 0.0
        val controlFp = scores.filter { it.isAdFreeControl }.sumOf { it.falsePositiveSec }
        val controlCount = scores.count { it.isAdFreeControl }

        return CorpusReport(
            episodeScores = scores,
            totalAudioHours = totalAudioHours,
            adSecondRecallPct = recallPct,
            adSecondPrecisionPct = precisionPct,
            editorialRemovedSecPerHour = editorialRemovedPerHr,
            adFreeControlFalsePositiveSec = controlFp,
            adFreeControlCount = controlCount
        )
    }
}
