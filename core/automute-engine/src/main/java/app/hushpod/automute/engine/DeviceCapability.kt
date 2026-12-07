package app.hushpod.automute.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import app.hushpod.automute.nativebridge.ArmCpuFeatures

/**
 * User-selectable on-device speech filtering quality tiers.
 */
enum class WhisperModelTier(
    val checkpointTag: String,
    val dtwPreset: Int,
    val modelSizeBytes: Long,
    /** Approximate combined download size (Whisper + Silero VAD + Ad Tagger + Qwen3). */
    val estimatedTotalBytes: Long,
    /** Minimum free storage required before starting a fresh OOBE download. */
    val requiredStorageBytes: Long
) {
    FAST(
        checkpointTag = "tiny",
        dtwPreset = 1,
        modelSizeBytes = Transcriber.TINY_EN_SIZE,
        estimatedTotalBytes = 420L * 1024L * 1024L,
        requiredStorageBytes = 500L * 1024L * 1024L
    ),
    BALANCED(
        checkpointTag = "base",
        dtwPreset = 0,
        modelSizeBytes = Transcriber.BASE_EN_SIZE,
        estimatedTotalBytes = 446L * 1024L * 1024L,
        requiredStorageBytes = 550L * 1024L * 1024L
    ),
    BEST_ACCURACY(
        checkpointTag = "small",
        dtwPreset = 2,
        modelSizeBytes = Transcriber.SMALL_EN_SIZE,
        estimatedTotalBytes = 579L * 1024L * 1024L,
        requiredStorageBytes = 700L * 1024L * 1024L
    );

    companion object {
        fun fromNameOrNull(raw: String?): WhisperModelTier? =
            raw?.let { entries.firstOrNull { e -> e.name == it } }
    }
}

enum class DeviceClass {
    ENTRY,
    EVERYDAY,
    FLAGSHIP
}

data class DeviceProfile(
    val deviceClass: DeviceClass,
    val recommendedTier: WhisperModelTier,
    val bestAccuracySupported: Boolean,
    val totalRamGb: Double,
    val mediaPerformanceClass: Int,
    val hasDotProd: Boolean,
    val hasI8mm: Boolean
) {
    fun isTierSupported(tier: WhisperModelTier): Boolean =
        tier != WhisperModelTier.BEST_ACCURACY || bestAccuracySupported
}

/**
 * Classifies Android devices using Google's Media Performance Class standard
 * ([Build.VERSION.MEDIA_PERFORMANCE_CLASS]) combined with direct RAM and ARM CPU capability
 * checks (`asimddp` / `i8mm`) so filtering quality recommendations and gating match real
 * on-device inference performance across both certified and uncertified devices.
 */
object DeviceCapability {
    // Kernel-adjusted usable memory floors matching Android CTS PerformanceClassEvaluator:
    // an 8 GB physical RAM phone reports ~7.0-7.6 GB in ActivityManager.MemoryInfo.totalMem;
    // a 6 GB physical RAM phone reports ~5.2-5.7 GB.
    internal const val FLAGSHIP_USABLE_RAM_BYTES = 7_000_000_000L
    internal const val EVERYDAY_USABLE_RAM_BYTES = 5_000_000_000L
    internal const val MPC_FLAGSHIP = 34 // Android 14+ Media Performance Class (8 GB+ flagship)
    internal const val MPC_EVERYDAY = 31 // Android 12+ Media Performance Class (6 GB+ mid-range)

    fun detect(context: Context): DeviceProfile {
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalMem = memInfo.totalMem
        val isLowRam = am?.isLowRamDevice == true
        val mpc = Build.VERSION.MEDIA_PERFORMANCE_CLASS
        return classify(
            totalRamBytes = totalMem,
            isLowRamDevice = isLowRam,
            mediaPerformanceClass = mpc,
            hasDotProd = ArmCpuFeatures.hasDotProd,
            hasI8mm = ArmCpuFeatures.hasI8mm
        )
    }

    internal fun classify(
        totalRamBytes: Long,
        isLowRamDevice: Boolean,
        mediaPerformanceClass: Int,
        hasDotProd: Boolean,
        hasI8mm: Boolean
    ): DeviceProfile {
        val ramGb = totalRamBytes.coerceAtLeast(0L) / 1_000_000_000.0
        val deviceClass = when {
            isLowRamDevice -> DeviceClass.ENTRY
            hasI8mm && (mediaPerformanceClass >= MPC_FLAGSHIP || totalRamBytes >= FLAGSHIP_USABLE_RAM_BYTES) ->
                DeviceClass.FLAGSHIP
            hasDotProd && (mediaPerformanceClass >= MPC_EVERYDAY || totalRamBytes >= EVERYDAY_USABLE_RAM_BYTES) ->
                DeviceClass.EVERYDAY
            else -> DeviceClass.ENTRY
        }
        return when (deviceClass) {
            DeviceClass.FLAGSHIP -> DeviceProfile(
                deviceClass = DeviceClass.FLAGSHIP,
                recommendedTier = WhisperModelTier.BALANCED,
                bestAccuracySupported = true,
                totalRamGb = ramGb,
                mediaPerformanceClass = mediaPerformanceClass,
                hasDotProd = hasDotProd,
                hasI8mm = hasI8mm
            )
            DeviceClass.EVERYDAY -> DeviceProfile(
                deviceClass = DeviceClass.EVERYDAY,
                recommendedTier = WhisperModelTier.BALANCED,
                bestAccuracySupported = false,
                totalRamGb = ramGb,
                mediaPerformanceClass = mediaPerformanceClass,
                hasDotProd = hasDotProd,
                hasI8mm = hasI8mm
            )
            DeviceClass.ENTRY -> DeviceProfile(
                deviceClass = DeviceClass.ENTRY,
                recommendedTier = WhisperModelTier.FAST,
                bestAccuracySupported = false,
                totalRamGb = ramGb,
                mediaPerformanceClass = mediaPerformanceClass,
                hasDotProd = hasDotProd,
                hasI8mm = hasI8mm
            )
        }
    }
}
