package app.hushpod.background.work

import app.hushpod.automute.engine.WorkerMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudForcePolicyTest {

    @Test
    fun `first manual tap and repeat tap send force false`() {
        assertFalse(
            CloudForcePolicy.shouldSendCloudForce(
                forceCloudReprocess = false,
                reprocessStage = null,
                isRetry = false
            )
        )
    }

    @Test
    fun `automatic rerun and update processing send force false`() {
        assertFalse(
            CloudForcePolicy.shouldSendCloudForce(
                forceCloudReprocess = false,
                reprocessStage = null,
                isRetry = false
            )
        )
    }

    @Test
    fun `explicit confirmed reprocess sends force true`() {
        assertTrue(
            CloudForcePolicy.shouldSendCloudForce(
                forceCloudReprocess = true,
                reprocessStage = null,
                isRetry = false
            )
        )
    }

    @Test
    fun `stage reprocessing sends force true`() {
        assertTrue(
            CloudForcePolicy.shouldSendCloudForce(
                forceCloudReprocess = false,
                reprocessStage = "SUMMARY_CHAPTERS",
                isRetry = false
            )
        )
        assertTrue(
            CloudForcePolicy.shouldSendCloudForce(
                forceCloudReprocess = false,
                reprocessStage = "ALIGN_WORDS",
                isRetry = false
            )
        )
    }

    @Test
    fun `full retries send force false while stage retries keep force true`() {
        assertFalse(
            CloudForcePolicy.shouldSendCloudForce(
                forceCloudReprocess = true,
                reprocessStage = null,
                isRetry = true
            )
        )
        assertTrue(
            CloudForcePolicy.shouldSendCloudForce(
                forceCloudReprocess = true,
                reprocessStage = "SUMMARY_CHAPTERS",
                isRetry = true
            )
        )
    }

    @Test
    fun `reattach policy handles first attempt, retry with saved job, retry without one, and terminal states`() {
        // First attempt of a stage submits a fresh job (does not re-attach to an older job).
        assertFalse(
            CloudForcePolicy.shouldReattachSavedJob(
                savedJobId = "job-1",
                reprocessStage = "SUMMARY_CHAPTERS",
                isRetry = false
            )
        )
        // Retry of a stage with a saved job re-attaches instead of spawning a second paid job.
        assertTrue(
            CloudForcePolicy.shouldReattachSavedJob(
                savedJobId = "job-stage",
                reprocessStage = "SUMMARY_CHAPTERS",
                isRetry = true
            )
        )
        // Retry without a saved job submits a fresh request.
        assertFalse(
            CloudForcePolicy.shouldReattachSavedJob(
                savedJobId = null,
                reprocessStage = "SUMMARY_CHAPTERS",
                isRetry = true
            )
        )
        // Normal (non-stage) run with a saved job re-attaches.
        assertTrue(
            CloudForcePolicy.shouldReattachSavedJob(
                savedJobId = "job-full",
                reprocessStage = null,
                isRetry = false,
                forceCloudReprocess = false
            )
        )
        // First attempt at a confirmed re-process MUST NOT re-attach to a leftover saved job.
        assertFalse(
            CloudForcePolicy.shouldReattachSavedJob(
                savedJobId = "job-old",
                reprocessStage = null,
                isRetry = false,
                forceCloudReprocess = true
            )
        )
        // Retry of a confirmed re-process SHOULD re-attach to its saved job.
        assertTrue(
            CloudForcePolicy.shouldReattachSavedJob(
                savedJobId = "job-reprocess",
                reprocessStage = null,
                isRetry = true,
                forceCloudReprocess = true
            )
        )
        // Clear saved job ID only when it still matches the cancelled job.
        assertTrue(CloudForcePolicy.shouldClearSavedJobId("job-1", "job-1"))
        assertFalse(CloudForcePolicy.shouldClearSavedJobId("job-2", "job-1"))
        assertFalse(CloudForcePolicy.shouldClearSavedJobId(null, "job-1"))
        // Terminal saved jobs are never re-attached.
        assertFalse(CloudForcePolicy.isReattachableState("FAILED"))
        assertFalse(CloudForcePolicy.isReattachableState("CANCELLED"))
        assertFalse(CloudForcePolicy.isReattachableState(null))
        assertTrue(CloudForcePolicy.isReattachableState("STAGING"))
        assertTrue(CloudForcePolicy.isReattachableState("PROCESSING"))
        assertTrue(CloudForcePolicy.isReattachableState("READY"))
    }

    @Test
    fun `cloud hours warning shows only for HushPod Cloud on explicit reprocess or stage`() {
        assertTrue(
            CloudForcePolicy.shouldShowCloudHoursWarning(
                workerMode = WorkerMode.HUSHCAST_CLOUD,
                isWorkerActive = true,
                isExplicitReprocess = true,
                reprocessStage = null
            )
        )
        assertTrue(
            CloudForcePolicy.shouldShowCloudHoursWarning(
                workerMode = WorkerMode.HUSHCAST_CLOUD,
                isWorkerActive = true,
                isExplicitReprocess = false,
                reprocessStage = "SUMMARY_CHAPTERS"
            )
        )
        assertFalse(
            CloudForcePolicy.shouldShowCloudHoursWarning(
                workerMode = WorkerMode.HUSHCAST_CLOUD,
                isWorkerActive = true,
                isExplicitReprocess = false,
                reprocessStage = null
            )
        )
        // Self-hosted desktop worker never shows cloud hours warning
        assertFalse(
            CloudForcePolicy.shouldShowCloudHoursWarning(
                workerMode = WorkerMode.SELF_HOSTED,
                isWorkerActive = true,
                isExplicitReprocess = true,
                reprocessStage = null
            )
        )
        assertFalse(
            CloudForcePolicy.shouldShowCloudHoursWarning(
                workerMode = WorkerMode.SELF_HOSTED,
                isWorkerActive = true,
                isExplicitReprocess = false,
                reprocessStage = "SUMMARY_CHAPTERS"
            )
        )
        // Inactive worker / on-device never shows cloud hours warning
        assertFalse(
            CloudForcePolicy.shouldShowCloudHoursWarning(
                workerMode = WorkerMode.HUSHCAST_CLOUD,
                isWorkerActive = false,
                isExplicitReprocess = true,
                reprocessStage = null
            )
        )
    }

    @Test
    fun `stage reprocess options are hidden only when HushPod Cloud is active`() {
        assertFalse(
            CloudForcePolicy.shouldShowStageReprocessOptions(
                workerMode = WorkerMode.HUSHCAST_CLOUD,
                isWorkerActive = true
            )
        )
        assertTrue(
            CloudForcePolicy.shouldShowStageReprocessOptions(
                workerMode = WorkerMode.SELF_HOSTED,
                isWorkerActive = true
            )
        )
        assertTrue(
            CloudForcePolicy.shouldShowStageReprocessOptions(
                workerMode = WorkerMode.HUSHCAST_CLOUD,
                isWorkerActive = false
            )
        )
        assertTrue(
            CloudForcePolicy.shouldShowStageReprocessOptions(
                workerMode = WorkerMode.SELF_HOSTED,
                isWorkerActive = false
            )
        )
    }
}
