package app.hushpod.automute.engine

import android.content.Context
import android.os.PowerManager
import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Detects big/performance CPU cores via sysfs cpufreq so inference threads avoid slow
 * efficiency cores that cause contention and thermal throttling.
 */
object CpuTopology {
    private val cachedPerformanceCores: Int by lazy { detectPerformanceCores() }

    /**
     * S11: Dedicated analysis thread at nice priority 4 (below audio/UI, above background=10).
     */
    val analysisDispatcher: CoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread({
                Process.setThreadPriority(4)
                r.run()
            }, "HushCast-Analysis")
        }.asCoroutineDispatcher()
    }

    fun performanceCoreCount(): Int = cachedPerformanceCores

    /** Threads for analysis right now (heat, playback, and sched_getaffinity cpuset); see [AnalysisThrottle]. */
    fun recommendedThreads(context: Context): Int =
        min(AnalysisThrottle.threads(context), allowedCoreCount()).coerceAtLeast(1)

    /**
     * Parses `Cpus_allowed_list:` from `/proc/self/status` so background/throttled cpusets
     * don't over-subscribe worker threads onto fewer allowed cores.
     */
    fun allowedCoreCount(): Int {
        val status = runCatching { File("/proc/self/status").takeIf { it.canRead() }?.readLines() }.getOrNull()
            ?: return Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val line = status.firstOrNull { it.startsWith("Cpus_allowed_list:") }
            ?.substringAfter(':')
            ?.trim()
            ?: return Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        return parseCpuListCount(line).coerceAtLeast(1)
    }

    internal fun parseCpuListCount(raw: String): Int {
        if (raw.isBlank()) return 1
        var count = 0
        for (part in raw.split(',')) {
            val p = part.trim()
            if (p.isEmpty()) continue
            val dash = p.indexOf('-')
            if (dash > 0) {
                val lo = p.substring(0, dash).toIntOrNull()
                val hi = p.substring(dash + 1).toIntOrNull()
                if (lo != null && hi != null && hi >= lo) {
                    count += (hi - lo + 1)
                }
            } else if (p.toIntOrNull() != null) {
                count += 1
            }
        }
        return count.coerceAtLeast(1)
    }

    private fun detectPerformanceCores(): Int {
        val total = Runtime.getRuntime().availableProcessors()
        // Prefer kernel cpu_capacity (reflects true IPC + clock per core, avoiding 2+6 A55 miscounts)
        val capacities = ArrayList<Long>(total)
        for (i in 0 until total) {
            val f = File("/sys/devices/system/cpu/cpu$i/cpu_capacity")
            if (f.canRead()) {
                runCatching { f.readText().trim().toLong() }.getOrNull()?.let { capacities.add(it) }
            }
        }
        if (capacities.isNotEmpty()) {
            val maxCap = capacities.maxOrNull() ?: return max(1, min(4, total))
            val threshold = maxCap / 2L
            val fastCores = capacities.count { it >= threshold }
            return fastCores.coerceIn(2, min(4, total.coerceAtLeast(2)))
        }

        val freqs = ArrayList<Long>(total)
        for (i in 0 until total) {
            val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            if (f.canRead()) {
                runCatching { f.readText().trim().toLong() }.getOrNull()?.let { freqs.add(it) }
            }
        }
        if (freqs.isEmpty()) return max(1, min(4, total))
        val maxFreq = freqs.maxOrNull() ?: return max(1, min(4, total))
        val threshold = (maxFreq * 0.78).toLong()
        val fastCores = freqs.count { it >= threshold }
        return fastCores.coerceIn(2, min(4, total.coerceAtLeast(2)))
    }

    fun isThermallyThrottled(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
    }

    fun thermalStatusLabel(context: Context): String {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return "Normal"
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE,
            PowerManager.THERMAL_STATUS_LIGHT -> "Normal"
            PowerManager.THERMAL_STATUS_MODERATE -> "Warm"
            PowerManager.THERMAL_STATUS_SEVERE -> "Hot (throttling likely)"
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Overheating (throttled)"
            else -> "Normal"
        }
    }
}
