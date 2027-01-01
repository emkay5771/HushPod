package app.hushpod.ui.hushcast

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.hushpod.R
import app.hushpod.SoundChoice
import app.hushpod.automute.dsp.MuteActionMode

/**
 * One name per mute mode, used by Settings, the player's HushCast sheet and episode rows, so the
 * same mode never has three different names.  BEEP and CUSTOM_SOUND are both shown as "Sound":
 * which sound plays is picked from one "Mute sound" list ([SoundRow]).
 */
object HushCastLabels {

    /** The choices shown to users, in order. */
    val userModes: List<MuteActionMode> = listOf(
        MuteActionMode.HARD_SILENCE,
        MuteActionMode.VOLUME_DUCK,
        MuteActionMode.BEEP,
        MuteActionMode.SAMPLE_DROP_MICRO_SKIP
    )

    @Composable
    fun modeLabel(mode: MuteActionMode): String = when (mode) {
        MuteActionMode.HARD_SILENCE -> stringResource(R.string.oobe_mute_silence)
        MuteActionMode.VOLUME_DUCK -> stringResource(R.string.oobe_mute_duck)
        MuteActionMode.SAMPLE_DROP_MICRO_SKIP -> stringResource(R.string.oobe_mute_skip)
        MuteActionMode.BEEP, MuteActionMode.CUSTOM_SOUND -> stringResource(R.string.settings_text_muting_mode_sound)
    }

    @Composable
    fun modeDescription(mode: MuteActionMode): String = when (mode) {
        MuteActionMode.HARD_SILENCE -> stringResource(R.string.settings_text_muting_mode_silence_desc)
        MuteActionMode.VOLUME_DUCK -> stringResource(R.string.settings_text_muting_mode_lower_desc)
        MuteActionMode.SAMPLE_DROP_MICRO_SKIP -> stringResource(R.string.settings_text_muting_mode_skip_desc)
        MuteActionMode.BEEP, MuteActionMode.CUSTOM_SOUND -> stringResource(R.string.settings_text_muting_mode_sound_desc)
    }

    /** True when [selected] is shown as the same choice as [mode] ("Sound" covers both sound modes). */
    fun sameUserChoice(mode: MuteActionMode, selected: MuteActionMode): Boolean =
        mode == selected || (isSound(mode) && isSound(selected))

    fun isSound(mode: MuteActionMode): Boolean =
        mode == MuteActionMode.BEEP || mode == MuteActionMode.CUSTOM_SOUND

    /** The mode to save when the user picks [mode] from [userModes]: "Sound" plays the [sound] they chose last. */
    fun resolveUserChoice(mode: MuteActionMode, sound: SoundChoice): MuteActionMode =
        if (isSound(mode)) sound.muteMode else mode
}
