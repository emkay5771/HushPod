package app.hushpod.automute.dsp

import kotlinx.serialization.Serializable

@Serializable
enum class MuteActionMode {
    HARD_SILENCE,
    VOLUME_DUCK,
    SAMPLE_DROP_MICRO_SKIP,
    BEEP,
    CUSTOM_SOUND
}

@Serializable
enum class AdPolicyMode {
    AUTO_SKIP,
    MARK_ONLY,
    OFF
}

@Serializable
enum class AdAutoSkipScope {
    HIGH_CONFIDENCE_ONLY,
    MODERATE_AND_HIGH,
    ALL_DETECTED
}

/** Whether an ad is skipped by itself with these settings. Playback and Web Sync both use this rule. */
fun AdWindow.isAutoSkipped(scope: AdAutoSkipScope, classes: Set<String>): Boolean =
    adClass in classes && when (scope) {
        AdAutoSkipScope.HIGH_CONFIDENCE_ONLY -> isHighConfidence || confidence >= 0.80f
        AdAutoSkipScope.MODERATE_AND_HIGH -> isHighConfidence || confidence >= 0.65f
        AdAutoSkipScope.ALL_DETECTED -> true
    }

enum class ReadinessBadge {
    NOT_PROCESSED,
    ANALYZING,
    WORD_MUTE_READY,
    READY
}

@Serializable
data class MuteWindow(
    val startMs: Long,
    val endMs: Long,
    val word: String,
    val ruleId: Long = 0L,
    val actionMode: MuteActionMode = MuteActionMode.HARD_SILENCE,
    val enabled: Boolean = true
)

@Serializable
data class AdWindow(
    val startMs: Long,
    val endMs: Long,
    val confidence: Float,
    val isHighConfidence: Boolean = confidence >= 0.80f,
    val label: String = if (confidence >= 0.80f) "Sponsor / Ad" else "Suggested Ad",
    val adClass: String = "sponsor_ad"
)
