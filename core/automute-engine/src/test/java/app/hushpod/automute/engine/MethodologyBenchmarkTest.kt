package app.hushpod.automute.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureNanoTime

/**
 * Unit tests + reproducible JVM microbenchmark for methodologies #1, #3, and #5
 * across v1.0.9 Device Tiers (ENTRY, EVERYDAY, FLAGSHIP).
 */
class MethodologyBenchmarkTest {

    private data class SyntheticEpisode(
        val labeled: AdEvaluationHarness.LabeledEpisode,
        val chapters: List<ShowNotesPrePass.ChapterInput>,
        val showNotes: String,
        val daiGapsSec: List<Pair<Double, Double>>
    )

    private fun buildEvaluationCorpus(): List<SyntheticEpisode> {
        val episodes = ArrayList<SyntheticEpisode>(6)
        val adWindowsByEp = listOf(
            listOf(60.0 to 120.0, 1200.0 to 1290.0),
            listOf(0.0 to 60.0, 900.0 to 990.0),
            listOf(120.0 to 180.0, 1500.0 to 1590.0),
            listOf(30.0 to 90.0, 1080.0 to 1170.0)
        )

        for (epIdx in 0 until 4) {
            val durSec = 3600.0
            val adWins = adWindowsByEp[epIdx]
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

            episodes.add(
                SyntheticEpisode(
                    labeled = AdEvaluationHarness.LabeledEpisode(
                        id = "ep-ads-${epIdx + 1}",
                        durationSec = durSec,
                        isAdFreeControl = false,
                        groundTruthAds = adWins.map { AdEvaluationHarness.IntervalSec(it.first, it.second) }
                    ),
                    chapters = chapters,
                    showNotes = showNotes,
                    daiGapsSec = listOf(secondAd, 600.0 to 606.0)
                )
            )
        }

        for (ctrlIdx in 0 until 2) {
            episodes.add(
                SyntheticEpisode(
                    labeled = AdEvaluationHarness.LabeledEpisode(
                        id = "ep-control-${ctrlIdx + 1}",
                        durationSec = 3600.0,
                        isAdFreeControl = true,
                        groundTruthAds = emptyList()
                    ),
                    chapters = listOf(
                        ShowNotesPrePass.ChapterInput("Opening Remarks", 0L, 600_000L),
                        ShowNotesPrePass.ChapterInput("Listener Q&A", 600_000L, 3_600_000L)
                    ),
                    showNotes = "00:00 Opening Remarks\n10:00 Listener Q&A\n45:00 Wrap-up",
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
                playheadSec = 1500.0,
                deviceClass = dc
            )
            assertTrue("Expected non-empty chunks for $dc", chunks.isNotEmpty())
            val first = chunks.first()
            assertTrue("First chunk must cover playhead 1500s for $dc", first.startSec <= 1500.0 && first.endSec >= 1500.0)
            assertTrue("First chunk must be playhead priority", first.isPlayheadPriority)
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
    fun showNotesPrePassAndEvaluationHarnessMeetEditorialBudget() {
        val corpus = buildEvaluationCorpus()
        val totalAudioHours = corpus.sumOf { it.labeled.durationSec } / 3600.0

        val coldNs = measureNanoTime {
            corpus.forEach { ShowNotesPrePass.extract(it.chapters, it.showNotes, (it.labeled.durationSec * 1000).toLong()) }
        }
        val warmRuns = 50
        val warmNs = measureNanoTime {
            repeat(warmRuns) {
                corpus.forEach { ShowNotesPrePass.extract(it.chapters, it.showNotes, (it.labeled.durationSec * 1000).toLong()) }
            }
        } / warmRuns

        val predsByEp = corpus.associate { ep ->
            val spans = ShowNotesPrePass.extract(ep.chapters, ep.showNotes, (ep.labeled.durationSec * 1000).toLong())
            ep.labeled.id to spans.map { AdEvaluationHarness.IntervalSec(it.startMs / 1000.0, it.endMs / 1000.0) }
        }
        val report = AdEvaluationHarness.evaluateCorpus(corpus.map { it.labeled }, predsByEp)

        assertEquals("Ad-free controls must have 0.0s FP", 0.0, report.adFreeControlFalsePositiveSec, 0.001)
        assertEquals("Editorial loss must be 0.0 s/hr for exact pre-pass spans", 0.0, report.editorialRemovedSecPerHour, 0.001)
        assertEquals("Pre-pass recall must be 100%", 100.0, report.adSecondRecallPct, 0.01)

        println("Pre-Pass (#3) Cold: %.3f ms/hr | Warm: %.3f ms/hr | Recall: %.1f%% | Editorial Loss: %.2f s/hr | Control FP: %.2f s".format(
            (coldNs / 1e6) / totalAudioHours,
            (warmNs / 1e6) / totalAudioHours,
            report.adSecondRecallPct,
            report.editorialRemovedSecPerHour,
            report.adFreeControlFalsePositiveSec
        ))
    }
}
