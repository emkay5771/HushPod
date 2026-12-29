package app.hushpod

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import app.hushpod.automute.dsp.BleepStyle
import app.hushpod.automute.dsp.MuteActionMode

/**
 * The sounds that come with Plus, for muted words and skipped ads. [id] is saved in settings and
 * sent to linked browsers, so never change one.
 */
enum class PackSound(
    val id: String,
    @param:StringRes val nameRes: Int,
    @param:StringRes val aboutRes: Int,
    @param:RawRes val rawRes: Int
) {
    QUACK("quack", R.string.sound_quack, R.string.sound_quack_about, R.raw.sound_quack),
    WATER_DROP("drop", R.string.sound_drop, R.string.sound_drop_about, R.raw.sound_drop),
    GLASS("glass", R.string.sound_glass, R.string.sound_glass_about, R.raw.sound_glass),
    PLUCK("pluck", R.string.sound_pluck, R.string.sound_pluck_about, R.raw.sound_pluck),
    DRUM("drum", R.string.sound_drum, R.string.sound_drum_about, R.raw.sound_drum),
    DIAL_TURN("dial", R.string.sound_dial, R.string.sound_dial_about, R.raw.sound_dial),
    RADIO_STATIC("static", R.string.sound_static, R.string.sound_static_about, R.raw.sound_static),
    WARM_CHORD("chord", R.string.sound_chord, R.string.sound_chord_about, R.raw.sound_chord);

    companion object {
        /** Null for a sound this version doesn't have; the free sound plays instead. */
        fun fromId(id: String?): PackSound? = entries.firstOrNull { it.id == id }
    }
}

/** A sound picked for muted words or skipped ads. */
sealed interface SoundChoice {
    /** One of the free sounds for muted words. */
    data class Tone(val style: BleepStyle) : SoundChoice

    /** One of the free sounds for skipped ads. */
    data class Skip(val sound: SkipSound) : SoundChoice

    data class Pack(val sound: PackSound) : SoundChoice

    /** A sound the person added. */
    data class Own(val uri: String) : SoundChoice

    /** The mute mode that plays this over a word. */
    val muteMode: MuteActionMode
        get() = if (this is Pack || this is Own) MuteActionMode.CUSTOM_SOUND else MuteActionMode.BEEP

    companion object {
        /** What plays over a muted word. An added sound wins, because only an older version can save both. */
        fun forWords(mode: MuteActionMode?, ownUri: String?, pack: PackSound?, tone: BleepStyle): SoundChoice = when {
            mode == MuteActionMode.BEEP -> Tone(tone)
            !ownUri.isNullOrBlank() -> Own(ownUri)
            pack != null -> Pack(pack)
            else -> Tone(tone)
        }

        fun forAds(ownUri: String?, pack: PackSound?, builtIn: SkipSound): SoundChoice = when {
            !ownUri.isNullOrBlank() -> Own(ownUri)
            pack != null -> Pack(pack)
            else -> Skip(builtIn)
        }
    }
}

/**
 * Whether picking this sound needs Plus. The sound in use never does, so it keeps working after a
 * plan ends, and neither do sounds the person already added.
 */
fun isPlusSound(choice: SoundChoice, inUse: SoundChoice, plusOffered: Boolean, hasPlus: Boolean): Boolean =
    plusOffered && !hasPlus && choice is SoundChoice.Pack && choice != inUse

internal fun Preferences.wordSound(): SoundChoice = SoundChoice.forWords(
    mode = MuteActionMode.entries.firstOrNull { it.name == this[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE] },
    ownUri = this[SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI],
    pack = PackSound.fromId(this[SettingsKeys.HUSHCAST_MUTE_PACK_SOUND]),
    tone = BleepStyle.fromName(this[SettingsKeys.HUSHCAST_BLEEP_STYLE])
)

internal fun Preferences.adSound(): SoundChoice = SoundChoice.forAds(
    ownUri = this[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI],
    pack = PackSound.fromId(this[SettingsKeys.HUSHCAST_SKIP_PACK_SOUND]),
    builtIn = SkipSound.entries.firstOrNull { it.name == this[SettingsKeys.HUSHCAST_SKIP_SOUND] } ?: SkipSound.WHOOSH
)

/** Saves the sound for muted words, and the mute mode that plays it. */
internal fun MutablePreferences.putWordSound(choice: SoundChoice) {
    if (choice is SoundChoice.Skip) return
    remove(SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI)
    remove(SettingsKeys.HUSHCAST_MUTE_PACK_SOUND)
    when (choice) {
        is SoundChoice.Tone -> this[SettingsKeys.HUSHCAST_BLEEP_STYLE] = choice.style.name
        is SoundChoice.Pack -> this[SettingsKeys.HUSHCAST_MUTE_PACK_SOUND] = choice.sound.id
        is SoundChoice.Own -> this[SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI] = choice.uri
    }
    this[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE] = choice.muteMode.name
}

/** Saves the sound for skipped ads. */
internal fun MutablePreferences.putAdSound(choice: SoundChoice) {
    if (choice is SoundChoice.Tone) return
    remove(SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI)
    remove(SettingsKeys.HUSHCAST_SKIP_PACK_SOUND)
    when (choice) {
        is SoundChoice.Skip -> this[SettingsKeys.HUSHCAST_SKIP_SOUND] = choice.sound.name
        is SoundChoice.Pack -> this[SettingsKeys.HUSHCAST_SKIP_PACK_SOUND] = choice.sound.id
        is SoundChoice.Own -> this[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI] = choice.uri
    }
}
