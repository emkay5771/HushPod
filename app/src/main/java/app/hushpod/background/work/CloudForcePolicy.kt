package app.hushpod.background.work

import app.hushpod.automute.engine.WorkerMode

/**
 * Single source of truth for whether a request sends `force = true` to the cloud gateway
 * (bypassing the user's own cached result, the shared canonical cache, and DAI reuse) and
 * whether to show the cloud-hours warning dialog before running.
 */
object CloudForcePolicy {
    fun shouldSendCloudForce(
        forceCloudReprocess: Boolean,
        reprocessStage: String?,
        isRetry: Boolean
    ): Boolean = if (reprocessStage != null) {
        // Stage reprocessing (e.g. SUMMARY_CHAPTERS, ALIGN_WORDS) requires force=true
        // on both first attempt and fallback retry without a saved job (self-hosted worker checks both).
        true
    } else if (isRetry) {
        false
    } else {
        forceCloudReprocess
    }

    fun shouldReattachSavedJob(
        savedJobId: String?,
        reprocessStage: String?,
        isRetry: Boolean,
        forceCloudReprocess: Boolean = false
    ): Boolean =
        savedJobId != null && (isRetry || (reprocessStage == null && !forceCloudReprocess))

    fun shouldClearSavedJobId(
        currentJobId: String?,
        cancelledJobId: String
    ): Boolean = currentJobId == cancelledJobId

    fun isReattachableState(state: String?): Boolean =
        state != null && state != "FAILED" && state != "CANCELLED"

    fun shouldShowStageReprocessOptions(
        workerMode: WorkerMode,
        isWorkerActive: Boolean
    ): Boolean = !(isWorkerActive && workerMode == WorkerMode.HUSHCAST_CLOUD)

    fun shouldShowCloudHoursWarning(
        workerMode: WorkerMode,
        isWorkerActive: Boolean,
        isExplicitReprocess: Boolean,
        reprocessStage: String?
    ): Boolean =
        isWorkerActive &&
            workerMode == WorkerMode.HUSHCAST_CLOUD &&
            (isExplicitReprocess || reprocessStage != null)
}
