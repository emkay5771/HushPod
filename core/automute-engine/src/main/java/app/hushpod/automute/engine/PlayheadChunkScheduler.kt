package app.hushpod.automute.engine

import kotlin.math.ceil
import kotlin.math.min

/**
 * Methodology #1: Playhead-First Chunked ASR & Targeted DAI-Gap Scheduling.
 *
 * Orders audio chunks starting at the user's current playhead (plus a forward lookahead
 * buffer so live playback stays uninterrupted), then backfills earlier/later chunks.
 * Chunk sizes and cooperative thermal yield budgets adapt to the v1.0.9 [DeviceClass].
 */
object PlayheadChunkScheduler {

    data class ChunkSpec(
        val index: Int,
        val startSec: Double,
        val endSec: Double,
        val isPlayheadPriority: Boolean
    ) {
        val durationSec: Double get() = (endSec - startSec).coerceAtLeast(0.0)
    }

    data class TierChunkPolicy(
        val deviceClass: DeviceClass,
        val chunkDurationSec: Double,
        val overlapSec: Double,
        val lookaheadChunks: Int,
        val minDaiGapForAsrSec: Double,
        val thermalYieldMsPerChunk: Long
    )

    fun policyFor(deviceClass: DeviceClass): TierChunkPolicy = when (deviceClass) {
        DeviceClass.ENTRY -> TierChunkPolicy(
            deviceClass = DeviceClass.ENTRY,
            chunkDurationSec = 60.0,
            overlapSec = 5.0,
            lookaheadChunks = 2,
            minDaiGapForAsrSec = 15.0,
            thermalYieldMsPerChunk = 150L
        )
        DeviceClass.EVERYDAY -> TierChunkPolicy(
            deviceClass = DeviceClass.EVERYDAY,
            chunkDurationSec = 120.0,
            overlapSec = 5.0,
            lookaheadChunks = 2,
            minDaiGapForAsrSec = 15.0,
            thermalYieldMsPerChunk = 60L
        )
        DeviceClass.FLAGSHIP -> TierChunkPolicy(
            deviceClass = DeviceClass.FLAGSHIP,
            chunkDurationSec = 180.0,
            overlapSec = 5.0,
            lookaheadChunks = 2,
            minDaiGapForAsrSec = 12.0,
            thermalYieldMsPerChunk = 0L
        )
    }

    /**
     * Builds the ordered list of chunks to transcribe.
     *
     * Priority order:
     * 1. Active playhead chunk (`playheadIdx`)
     * 2. Forward lookahead chunks (`playheadIdx + 1 .. playheadIdx + lookaheadChunks`)
     * 3. Remaining forward chunks to episode end
     * 4. Earlier chunks (`0 .. playheadIdx - 1`) in forward order
     */
    fun scheduleChunks(
        durationSec: Double,
        playheadSec: Double = 0.0,
        deviceClass: DeviceClass = DeviceClass.EVERYDAY
    ): List<ChunkSpec> {
        if (durationSec <= 0.0) return emptyList()
        val policy = policyFor(deviceClass)
        val stride = policy.chunkDurationSec
        val count = ceil(durationSec / stride).toInt().coerceAtLeast(1)

        val all = (0 until count).map { idx ->
            val start = idx * stride
            val end = min(durationSec, start + stride + policy.overlapSec)
            ChunkSpec(index = idx, startSec = start, endSec = end, isPlayheadPriority = false)
        }

        val clampedPlayhead = playheadSec.coerceIn(0.0, (durationSec - 0.001).coerceAtLeast(0.0))
        val playheadIdx = (clampedPlayhead / stride).toInt().coerceIn(0, count - 1)
        val priorityEnd = min(count - 1, playheadIdx + policy.lookaheadChunks)

        val ordered = ArrayList<ChunkSpec>(count)
        for (i in playheadIdx..priorityEnd) {
            ordered.add(all[i].copy(isPlayheadPriority = true))
        }
        for (i in (priorityEnd + 1) until count) {
            ordered.add(all[i])
        }
        for (i in 0 until playheadIdx) {
            ordered.add(all[i])
        }
        return ordered
    }

    /**
     * Filters and prioritizes DAI insertion gaps for targeted window-only ASR.
     * Gaps shorter than [TierChunkPolicy.minDaiGapForAsrSec] are skipped to avoid
     * wasting Whisper cycles on micro-drifts; remaining gaps are ordered by proximity
     * to [playheadSec] (preferring upcoming gaps ahead of the playhead).
     */
    fun prioritizeDaiGaps(
        gapsSec: List<Pair<Double, Double>>,
        playheadSec: Double,
        deviceClass: DeviceClass
    ): List<Pair<Double, Double>> {
        val minGap = policyFor(deviceClass).minDaiGapForAsrSec
        return gapsSec
            .filter { (s, e) -> (e - s) >= minGap }
            .sortedWith(
                compareBy<Pair<Double, Double>>(
                    // Upcoming or containing playhead first (0), past gaps second (1)
                    { (_, e) -> if (e >= playheadSec) 0 else 1 },
                    { (s, _) -> kotlin.math.abs(s - playheadSec) }
                )
            )
    }
}
