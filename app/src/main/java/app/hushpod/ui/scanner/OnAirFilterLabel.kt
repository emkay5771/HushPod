package app.hushpod.ui.scanner

import androidx.annotation.StringRes
import app.hushpod.R
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.scanner.ResolvedAudioPolicy

/** What the On Air card says about the filtering of the episode it shows. */
enum class OnAirFilterLabel(@param:StringRes private val onAir: Int, @param:StringRes private val paused: Int) {
    ORIGINAL(R.string.scanner_status_on_air_original, R.string.scanner_status_paused_original),
    CLEAN(R.string.scanner_status_on_air_clean, R.string.scanner_status_paused_clean),
    ADS_SKIPPED(R.string.scanner_status_on_air_ads, R.string.scanner_status_paused_ads),
    READY(R.string.scanner_status_on_air_ready, R.string.scanner_status_paused_ready),

    /** The filtering line only exists for "On air". A paused episode just isn't filtered yet. */
    FILTERING(R.string.scanner_status_checking_audio, R.string.scanner_status_paused_not_filtered),
    NOT_FILTERED(R.string.scanner_status_on_air_not_filtered, R.string.scanner_status_paused_not_filtered);

    @StringRes
    fun textRes(playing: Boolean): Int = if (playing) onAir else paused
}

/**
 * The settings say what should be filtered, [shield] says what has been. "Clean" and "Ads skipped" need both:
 * until 1.5.0 (31) the settings alone were enough, so an episode that was never filtered was called clean.
 */
fun onAirFilterLabel(policy: ResolvedAudioPolicy?, shield: ShieldState): OnAirFilterLabel = when {
    policy == null -> OnAirFilterLabel.READY
    !policy.isAnyProtectionActive -> OnAirFilterLabel.ORIGINAL
    shield == ShieldState.CHECKING -> OnAirFilterLabel.FILTERING
    shield == ShieldState.READY -> when {
        policy.wordMutingEnabled -> OnAirFilterLabel.CLEAN
        policy.adPolicy == AdPolicyMode.AUTO_SKIP -> OnAirFilterLabel.ADS_SKIPPED
        else -> OnAirFilterLabel.READY
    }
    // Only the words were looked for, as in files from a folder. That's all there is to do when ads are left alone.
    shield == ShieldState.WORD_MUTE_ONLY && policy.wordMutingEnabled ->
        if (policy.adPolicy == AdPolicyMode.OFF) OnAirFilterLabel.CLEAN else OnAirFilterLabel.READY
    else -> OnAirFilterLabel.NOT_FILTERED
}
