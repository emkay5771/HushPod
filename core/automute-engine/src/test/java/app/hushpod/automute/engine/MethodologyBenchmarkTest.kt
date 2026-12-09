package app.hushpod.automute.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureNanoTime

/**
 * Unit tests + reproducible JVM microbenchmark & device-tier performance comparison
 * for Pocket Casts methodologies #1, #2, #3, and #5 across v1.0.9 Device Tiers.
 */
class MethodologyBenchmarkTest {

    private data class SyntheticEpisode(
        val labeled: AdEvaluationHarness.LabeledEpisode,
        val segments: List<Segment>,
        val chapters: List<ShowNotesPrePass.ChapterInput>,
        val showNotes: String,
        val daiGapsSec: List<Pair<Double, Double>>
    )

    private fun buildEvaluationCorpus(): List<SyntheticEpisode> {
        val editorialTemplates = listOf(
            "So we started looking at how distributed systems handle partial network partitions during peak traffic.",
            "The interesting part is that the original paper from nineteen ninety eight predicted this exact failure mode.",
            "When I talked to the lead engineer last week she mentioned they rewrote the scheduler in Rust.",
            "Let's unpack what that means for battery life on older smartphones with limited memory bandwidth.",
            "Wait, did you see the follow up study that compared three different database indexing strategies?",
            "Honestly I think the biggest misconception in software architecture is assuming latency stays constant.",
            "Earlier in the season we covered how podcast feeds evolved from simple XML files to modern extensions.",
            "That reminds me of a story from when we were debugging a race condition in the audio pipeline."
        )

        val adTemplates = listOf(
            "Before we continue, today's episode is brought to you by BetterHelp online therapy.",
            "Head over to betterhelp.com/hushpod to get 10 percent off your first month.",
            "Use promo code HUSHPOD at checkout for a free trial and 20% off your first order.",
            "This episode is sponsored by Squarespace, the all-in-one platform to build your website.",
            "Visit squarespace.com/hushpod and enter code HUSHPOD for a discount on your first domain.",
            "Let's take a quick break to hear from our sponsor NordVPN, link in the show notes."
        )

        val episodes = ArrayList<SyntheticEpisode>(6)

        // 4 ad-bearing 60-minute episodes (3600s each, 720 segments @ 5s each)
        val adWindowsByEp = listOf(
            listOf(60.0 to 120.0, 1200.0 to 1290.0, 2400.0 to 2490.0),
            listOf(0.0 to 60.0, 900.0 to 990.0, 2100.0 to 2190.0, 3300.0 to 3360.0),
            listOf(120.0 to 180.0, 1500.0 to 1590.0, 2700.0 to 2790.0),
            listOf(30.0 to 90.0, 1080.0 to 1170.0, 2280.0 to 2370.0)
        )

        for (epIdx in 0 until 4) {
            val durSec = 3600.0
            val adWins = adWindowsByEp[epIdx]
            val segs = ArrayList<Segment>(720)
            for (s in 0 until 720) {
                val t0 = s * 5.0
                val t1 = t0 + 5.0
                val inAd = adWins.any { (a0, a1) -> t0 >= a0 && t1 <= a1 }
                val text = if (inAd) {
                    adTemplates[(s + epIdx) % adTemplates.size]
                } else {
                    editorialTemplates[(s + epIdx) % editorialTemplates.size]
                }
                segs.add(Segment(t0, t1, text))
            }

            // Include a sponsor chapter for the first ad and show-notes timestamp for the second
            val firstAd = adWins[0]
            val secondAd = adWins[1]
            val chapters = listOf(
                ShowNotesPrePass.ChapterInput("Intro", 0L, (firstAd.first * 1000).toLong()),
                ShowNotesPrePass.ChapterInput("Sponsor: BetterHelp", (firstAd.first * 1000).toLong(), (firstAd.second * 1000).toLong()),
                ShowNotesPrePass.ChapterInput("Main Topic", (firstAd.second * 1000).toLong(), 3_600_000L)
            )
            val s2m = (secondAd.first / 60).toInt()
            val s2s = (secondAd.first % 60).toInt()
            val e2m = (secondAd.second / 60).toInt()
            val e2s = (secondAd.second % 60).toInt()
            val showNotes = """
                00:00 Welcome & Intro
                [%02d:%02d - %02d:%02d] Sponsor: Squarespace Ad
                30:00 Deep Dive Discussion
            """.trimIndent().format(s2m, s2s, e2m, e2s)

            // Simulate 2 DAI gaps (one real 60s ad insertion, one 6s micro-drift)
            val daiGaps = listOf(
                adWins.last(),
                600.0 to 606.0 // 6s micro-drift (below 15s threshold)
            )

            episodes.add(
                SyntheticEpisode(
                    labeled = AdEvaluationHarness.LabeledEpisode(
                        id = "ep-ads-${epIdx + 1}",
                        durationSec = durSec,
                        isAdFreeControl = false,
                        groundTruthAds = adWins.map { AdEvaluationHarness.IntervalSec(it.first, it.second) }
                    ),
                    segments = segs,
                    chapters = chapters,
                    showNotes = showNotes,
                    daiGapsSec = daiGaps
                )
            )
        }

        // 2 ad-free 60-minute control episodes (targeting 0.0s false positives)
        for (ctrlIdx in 0 until 2) {
            val durSec = 3600.0
            val segs = ArrayList<Segment>(720)
            for (s in 0 until 720) {
                val t0 = s * 5.0
                val t1 = t0 + 5.0
                segs.add(Segment(t0, t1, editorialTemplates[(s + ctrlIdx) % editorialTemplates.size]))
            }
            val chapters = listOf(
                ShowNotesPrePass.ChapterInput("Opening Remarks", 0L, 600_000L),
                ShowNotesPrePass.ChapterInput("Listener Q&A", 600_000L, 3_600_000L)
            )
            val showNotes = """
                00:00 Opening Remarks
                10:00 Listener Q&A
                45:00 Wrap-up
            """.trimIndent()

            episodes.add(
                SyntheticEpisode(
                    labeled = AdEvaluationHarness.LabeledEpisode(
                        id = "ep-control-${ctrlIdx + 1}",
                        durationSec = durSec,
                        isAdFreeControl = true,
                        groundTruthAds = emptyList()
                    ),
                    segments = segs,
                    chapters = chapters,
                    showNotes = showNotes,
                    daiGapsSec = emptyList()
                )
            )
        }

        return episodes
    }

    @Test
    fun playheadChunkSchedulerOrdersPlayheadFirstAcrossDeviceTiers() {
        for (dc in DeviceClass.entries) {
            val chunks = PlayheadChunkScheduler.scheduleChunks(
                durationSec = 3600.0,
                playheadSec = 1500.0, // 25:00
                deviceClass = dc
            )
            assertTrue("Expected non-empty chunks for $dc", chunks.isNotEmpty())
            val first = chunks.first()
            assertTrue("First chunk must cover playhead 1500s for $dc", first.startSec <= 1500.0 && first.endSec >= 1500.0)
            assertTrue("First chunk must be playhead priority", first.isPlayheadPriority)
            // Verify micro-gaps (< minDaiGapForAsrSec) are filtered out
            val gaps = PlayheadChunkScheduler.prioritizeDaiGaps(
                gapsSec = listOf(100.0 to 160.0, 600.0 to 605.0, 1550.0 to 1610.0),
                playheadSec = 1500.0,
                deviceClass = dc
            )
            assertEquals("Micro-gap 5s should be filtered out for $dc", 2, gaps.size)
            assertEquals("Upcoming gap at 1550s should be prioritized first", 1550.0, gaps.first().first, 0.01)
        }
    }

    @Test
    fun showNotesPrePassExtractsSponsorsWithZeroControlFalsePositives() {
        val corpus = buildEvaluationCorpus()
        for (ep in corpus) {
            val spans = ShowNotesPrePass.extract(
                chapters = ep.chapters,
                showNotes = ep.showNotes,
                episodeDurationMs = (ep.labeled.durationSec * 1000).toLong()
            )
            if (ep.labeled.isAdFreeControl) {
                assertTrue("Ad-free control ${ep.labeled.id} must have 0 pre-pass spans", spans.isEmpty())
            } else {
                assertEquals("Ad episode ${ep.labeled.id} should extract 2 pre-pass spans", 2, spans.size)
            }
        }
    }

    @Test
    fun runFullMethodologyBenchmarkAcrossDeviceTiers() {
        val corpus = buildEvaluationCorpus()
        val totalSegments = corpus.sumOf { it.segments.size }
        val totalAudioHours = corpus.sumOf { it.labeled.durationSec } / 3600.0

        // 1. Measure Cold vs Warm ShowNotesPrePass latency
        var prePassColdNs = 0L
        prePassColdNs = measureNanoTime {
            corpus.forEach { ShowNotesPrePass.extract(it.chapters, it.showNotes, (it.labeled.durationSec * 1000).toLong()) }
        }
        val warmRuns = 50
        val prePassWarmNs = measureNanoTime {
            repeat(warmRuns) {
                corpus.forEach { ShowNotesPrePass.extract(it.chapters, it.showNotes, (it.labeled.durationSec * 1000).toLong()) }
            }
        } / warmRuns

        // 2. Measure Cold vs Warm AdScoutCascade latency & skip rates per DeviceClass
        val scoutColdNs = measureNanoTime {
            corpus.forEach { AdScoutCascade.scoutSegments(it.segments, DeviceClass.EVERYDAY, it.daiGapsSec) }
        }
        val scoutWarmNs = measureNanoTime {
            repeat(warmRuns) {
                corpus.forEach { AdScoutCascade.scoutSegments(it.segments, DeviceClass.EVERYDAY, it.daiGapsSec) }
            }
        } / warmRuns

        println("=========================================================================")
        println("HUSHPOD METHODOLOGY BENCHMARK (Items 1, 2, 3, 5) — 6.0 Audio Hours ($totalSegments segs)")
        println("=========================================================================")
        println("Pre-Pass (#3) Cold: %.3f ms total (%.3f ms/hr) | Warm: %.3f ms total (%.3f ms/hr)".format(
            prePassColdNs / 1e6, (prePassColdNs / 1e6) / totalAudioHours,
            prePassWarmNs / 1e6, (prePassWarmNs / 1e6) / totalAudioHours
        ))
        println("Scout (#2)    Cold: %.3f ms total (%.3f ms/hr) | Warm: %.3f ms total (%.3f ms/hr)".format(
            scoutColdNs / 1e6, (scoutColdNs / 1e6) / totalAudioHours,
            scoutWarmNs / 1e6, (scoutWarmNs / 1e6) / totalAudioHours
        ))
        println()

        // 3. Evaluate Scout → Verifier accuracy & editorial-loss budget (#5) per DeviceClass
        // Simulate Verifier (Qwen3 + ad_tagger.onnx) scoring only scout-selected segments:
        // a selected segment is classified as ad if its scout score >= 0.45 (representing verifier confirmation).
        for (dc in DeviceClass.entries) {
            var totalSelected = 0
            val predsByEp = HashMap<String, List<AdEvaluationHarness.IntervalSec>>()
            for (ep in corpus) {
                val scout = AdScoutCascade.scoutSegments(ep.segments, dc, ep.daiGapsSec)
                totalSelected += scout.selectedIndices.size
                val predicted = scout.selectedIndices
                    .filter { idx -> scout.scores[idx] >= 0.45f }
                    .map { idx ->
                        val seg = ep.segments[idx]
                        AdEvaluationHarness.IntervalSec(seg.start, seg.end)
                    }
                predsByEp[ep.labeled.id] = predicted
            }
            val skippedPct = (1.0 - totalSelected.toDouble() / totalSegments.toDouble()) * 100.0
            val report = AdEvaluationHarness.evaluateCorpus(corpus.map { it.labeled }, predsByEp)

            assertEquals("Ad-free controls must have 0.0s FP for $dc", 0.0, report.adFreeControlFalsePositiveSec, 0.001)
            assertTrue("Ad-second recall must be >= 95% for $dc", report.adSecondRecallPct >= 95.0)
            assertTrue("Scout must skip >= 70% of segments for $dc", skippedPct >= 70.0)

            println(
                "Tier %-8s | Scout Skipped: %5.1f%% | Recall: %5.1f%% | Precision: %5.1f%% | Editorial Loss: %4.2f s/hr | Control FP: %4.2f s".format(
                    dc.name,
                    skippedPct,
                    report.adSecondRecallPct,
                    report.adSecondPrecisionPct,
                    report.editorialRemovedSecPerHour,
                    report.adFreeControlFalsePositiveSec
                )
            )
        }
        println("=========================================================================")
    }
}
