package app.hushpod.automute

import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A user's Cancel holds off automatic re-queueing (play, tune, prewarm) for 12 hours. */
class AnalysisCancelHoldTest {

    private val now = 1_800_000_000_000L
    private val hour = 60L * 60L * 1000L

    private fun status(stage: String, updatedAt: Long) = EpisodeAnalysisStatusEntity(
        episodeId = "ep1",
        badge = ReadinessBadge.NOT_PROCESSED.name,
        stageLabel = stage,
        updatedAt = updatedAt
    )

    @Test
    fun cancelledRecently_isHeld() {
        assertTrue(EpisodeAnalysisWorker.isHeldByUserCancel(status("Cancelled", now - hour), now))
        assertTrue(EpisodeAnalysisWorker.isHeldByUserCancel(status("Cancelled (Word-Mute Ready)", now - 11 * hour), now))
    }

    @Test
    fun cancelledOverTwelveHoursAgo_isNotHeld() {
        assertFalse(EpisodeAnalysisWorker.isHeldByUserCancel(status("Cancelled", now - 12 * hour), now))
    }

    @Test
    fun otherStagesAndMissingStatus_areNotHeld() {
        assertFalse(EpisodeAnalysisWorker.isHeldByUserCancel(null, now))
        assertFalse(EpisodeAnalysisWorker.isHeldByUserCancel(status("Queued", now), now))
        assertFalse(EpisodeAnalysisWorker.isHeldByUserCancel(status("Failed", now), now))
    }

    @Test
    fun clockSkewIntoTheFuture_isNotHeld() {
        assertFalse(EpisodeAnalysisWorker.isHeldByUserCancel(status("Cancelled", now + hour), now))
    }
}
