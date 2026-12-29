package app.hushpod.ui.theme

import androidx.annotation.StringRes
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import app.hushpod.AppColorPalette
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import app.hushpod.R
import app.hushpod.SettingsKeys
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where the app's colors come from. */
sealed interface LookColor {
    /** The phone's wallpaper colors. */
    data object Wallpaper : LookColor

    /** The current app icon's colors; they change with the icon. */
    data object Icon : LookColor

    data class Palette(val palette: AppColorPalette) : LookColor

    /** A color the user picked, as ARGB. */
    data class Custom(val seed: Long) : LookColor
}

/**
 * The app's look: a color with its style, and the backgrounds for light and dark mode.  Contrast
 * and Auto/Light/Dark are separate settings, so changing the theme leaves them alone.
 */
data class AppLook(
    val color: LookColor = LookColor.Wallpaper,
    val style: AppPaletteStyle = AppPaletteStyle.TONAL,
    val light: AppLightThemeStyle = AppLightThemeStyle.DEFAULT,
    val dark: AppDarkThemeStyle = AppDarkThemeStyle.DEFAULT
) {
    /** Wallpaper colors have no style, so a leftover one must not make two equal looks differ. */
    fun normalized(): AppLook =
        if (color == LookColor.Wallpaper) copy(style = AppPaletteStyle.TONAL) else this
}

/** The themes that come with the app. */
enum class BuiltInTheme(@param:StringRes val nameRes: Int, val look: AppLook) {
    WALLPAPER(R.string.look_color_wallpaper, AppLook(LookColor.Wallpaper)),
    ICON(R.string.look_color_icon, AppLook(LookColor.Icon)),
    AFTER_HOURS(
        R.string.theme_after_hours,
        AppLook(LookColor.Palette(AppColorPalette.GOLD), light = AppLightThemeStyle.MIST, dark = AppDarkThemeStyle.MIDNIGHT)
    ),
    NEWSPRINT(
        R.string.theme_newsprint,
        AppLook(LookColor.Palette(AppColorPalette.BRICK), light = AppLightThemeStyle.PAPER, dark = AppDarkThemeStyle.WARM_DARK)
    ),
    PINE(
        R.string.theme_pine,
        AppLook(LookColor.Palette(AppColorPalette.COPPER), light = AppLightThemeStyle.SAGE, dark = AppDarkThemeStyle.FOREST)
    ),
    AMBER_DIAL(
        R.string.theme_amber_dial,
        AppLook(LookColor.Palette(AppColorPalette.AMBER_GLOW), light = AppLightThemeStyle.PAPER, dark = AppDarkThemeStyle.AMOLED)
    )
}

private const val COLOR_WALLPAPER = "WALLPAPER"
private const val COLOR_ICON = "ICON"

private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: fallback

/**
 * A theme the user saved.  Everything is stored as text with a default, so a list written by a
 * newer version (new colors, new fields) can still be read here.
 */
@Serializable
data class SavedTheme(
    val id: String = "",
    val name: String = "",
    val color: String = COLOR_ICON,
    val seed: Long = AppColorPalette.CUSTOM.seedColorHex,
    val style: String = AppPaletteStyle.TONAL.name,
    val light: String = AppLightThemeStyle.DEFAULT.name,
    val dark: String = AppDarkThemeStyle.DEFAULT.name
) {
    constructor(id: String, name: String, look: AppLook) : this(
        id = id,
        name = name,
        color = when (val color = look.color) {
            LookColor.Wallpaper -> COLOR_WALLPAPER
            LookColor.Icon -> COLOR_ICON
            is LookColor.Palette -> color.palette.name
            is LookColor.Custom -> AppColorPalette.CUSTOM.name
        },
        seed = (look.color as? LookColor.Custom)?.seed ?: AppColorPalette.CUSTOM.seedColorHex,
        style = look.style.name,
        light = look.light.name,
        dark = look.dark.name
    )

    val look: AppLook
        get() = AppLook(
            color = when (color) {
                COLOR_WALLPAPER -> LookColor.Wallpaper
                AppColorPalette.CUSTOM.name -> LookColor.Custom(seed or 0xFF000000L)
                else -> AppColorPalette.entries.firstOrNull { it.name == color }
                    ?.let { LookColor.Palette(it) } ?: LookColor.Icon
            },
            style = enumOr(style, AppPaletteStyle.TONAL),
            light = enumOr(light, AppLightThemeStyle.DEFAULT),
            dark = enumOr(dark, AppDarkThemeStyle.DEFAULT)
        ).normalized()
}

object SavedThemes {
    const val MAX_NAME_LENGTH = 24

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /** The saved list; empty when nothing is saved, null when it can't be read. */
    fun parse(raw: String?): List<SavedTheme>? =
        if (raw.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString<List<SavedTheme>>(raw) }.getOrNull()

    fun encode(themes: List<SavedTheme>): String = json.encodeToString(themes)

    fun parseOne(raw: String?): SavedTheme? =
        raw?.let { runCatching { json.decodeFromString<SavedTheme>(it) }.getOrNull() }

    fun encodeOne(theme: SavedTheme): String = json.encodeToString(theme)

    fun isNameTaken(name: String, otherNames: Collection<String>): Boolean =
        otherNames.any { it.trim().equals(name.trim(), ignoreCase = true) }

    /** [base], or "base 2", "base 3"… when it's taken, always short enough to save. */
    fun freeName(base: String, otherNames: Collection<String>): String {
        val short = base.take(MAX_NAME_LENGTH).trim()
        if (!isNameTaken(short, otherNames)) return short
        return generateSequence(2) { it + 1 }
            .map { " $it" }
            .map { number -> base.take(MAX_NAME_LENGTH - number.length).trim() + number }
            .first { !isNameTaken(it, otherNames) }
    }
}

/** A mix the user made that isn't saved. [editedId] is the saved theme it started from. */
data class CustomMix(val look: AppLook, val editedId: String? = null)

/**
 * The look in use together with the user's own themes.  [themes] is null when the saved list
 * can't be read: it is then never written back, so nothing in it is lost.
 */
data class LookState(
    val look: AppLook = AppLook(),
    val themes: List<SavedTheme>? = emptyList(),
    private val storedMix: CustomMix? = null
) {
    val savedThemes: List<SavedTheme> get() = themes.orEmpty()

    /** The theme in use, or null for a look that isn't a ready-made theme. */
    val builtIn: BuiltInTheme? get() = BuiltInTheme.entries.firstOrNull { it.look == look }

    /** The saved theme in use. */
    val savedTheme: SavedTheme? get() = if (builtIn != null) null else savedThemes.firstOrNull { it.look == look }

    /** The look in use is neither a ready-made nor a saved theme. */
    val isCustom: Boolean get() = !isTheme(look)

    /** What the Custom tile stands for: the unsaved mix in use, or the last one. */
    val mix: CustomMix?
        get() = if (isCustom) {
            storedMix?.takeIf { it.look == look } ?: CustomMix(look)
        } else {
            storedMix?.takeUnless { isTheme(it.look) }
        }

    /** The saved theme that's in use or that the mix in use was made from. */
    val edited: SavedTheme?
        get() = savedTheme ?: if (isCustom) savedThemes.firstOrNull { it.id == mix?.editedId } else null

    private fun isTheme(look: AppLook) =
        BuiltInTheme.entries.any { it.look == look } || savedThemes.any { it.look == look }

    /** Uses [next]. An unsaved mix stays available on the Custom tile. */
    fun pick(next: AppLook): LookState {
        val target = next.normalized()
        val nextMix = if (isTheme(target) || target == mix?.look) mix else CustomMix(target, edited?.id)
        return copy(look = target, storedMix = nextMix)
    }

    /** Saves the look in use. Null when the saved list can't be read. */
    fun save(id: String, name: String): LookState? =
        themes?.let { copy(themes = it + SavedTheme(id, name, look), storedMix = null) }

    /** Saves the look in use over the theme it was made from. */
    fun update(): LookState? {
        val target = edited ?: return null
        return change(target.id) { SavedTheme(it.id, it.name, look) }?.copy(storedMix = null)
    }

    fun rename(id: String, name: String): LookState? = change(id) { it.copy(name = name) }

    /** Removes a saved theme. If it's in use, the look stays on as Custom. */
    fun delete(id: String): LookState? {
        val list = themes ?: return null
        val nextMix = if (savedTheme?.id == id) CustomMix(look) else mix
        return copy(themes = list.filterNot { it.id == id }, storedMix = nextMix)
    }

    /** Puts back a theme deleted from [before]. */
    fun undoDelete(id: String, before: LookState): LookState? {
        val list = themes ?: return null
        val index = before.savedThemes.indexOfFirst { it.id == id }
        if (index < 0 || list.any { it.id == id }) return null
        val theme = before.savedThemes[index]
        return copy(
            themes = list.toMutableList().apply { add(index.coerceAtMost(size), theme) },
            storedMix = if (mix?.look == theme.look) before.mix else mix
        )
    }

    private fun change(id: String, block: (SavedTheme) -> SavedTheme): LookState? =
        themes?.let { list -> copy(themes = list.map { if (it.id == id) block(it) else it }) }
}

/** Reads and writes [LookState] in the app's settings. */
internal object LookSettings {
    fun readLook(preferences: Preferences): AppLook = AppLook(
        color = when {
            preferences[SettingsKeys.APPEARANCE_ICON_COLORS] == true -> LookColor.Icon
            // Until 1.2.9 this was the default, and it still is for anyone who never picked a color.
            preferences[SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS] ?: true -> LookColor.Wallpaper
            else -> when (val palette = enumOr(preferences[SettingsKeys.APPEARANCE_COLOR_PALETTE], AppColorPalette.DEFAULT)) {
                AppColorPalette.CUSTOM -> LookColor.Custom(readCustomSeed(preferences))
                else -> LookColor.Palette(palette)
            }
        },
        style = enumOr(preferences[SettingsKeys.APPEARANCE_PALETTE_STYLE], AppPaletteStyle.TONAL),
        light = enumOr(preferences[SettingsKeys.APPEARANCE_LIGHT_THEME_STYLE], AppLightThemeStyle.DEFAULT),
        dark = enumOr(preferences[SettingsKeys.APPEARANCE_DARK_THEME_STYLE], AppDarkThemeStyle.DEFAULT)
    ).normalized()

    fun readCustomSeed(preferences: Preferences): Long =
        (preferences[SettingsKeys.APPEARANCE_CUSTOM_SEED_COLOR] ?: AppColorPalette.CUSTOM.seedColorHex) or 0xFF000000L

    fun read(preferences: Preferences): LookState = LookState(
        look = readLook(preferences),
        themes = SavedThemes.parse(preferences[SettingsKeys.APPEARANCE_SAVED_THEMES]),
        storedMix = SavedThemes.parseOne(preferences[SettingsKeys.APPEARANCE_CUSTOM_MIX])
            ?.let { CustomMix(it.look, it.id.ifBlank { null }) }
    )

    fun write(preferences: MutablePreferences, state: LookState) {
        val before = read(preferences)
        writeLook(preferences, state.look)
        if (before.themes != null && state.themes != null && state.themes != before.themes) {
            preferences[SettingsKeys.APPEARANCE_SAVED_THEMES] = SavedThemes.encode(state.themes)
        }
        when (val mix = state.mix) {
            null -> preferences.remove(SettingsKeys.APPEARANCE_CUSTOM_MIX)
            else -> preferences[SettingsKeys.APPEARANCE_CUSTOM_MIX] =
                SavedThemes.encodeOne(SavedTheme(mix.editedId.orEmpty(), "", mix.look))
        }
    }

    private fun writeLook(preferences: MutablePreferences, look: AppLook) {
        preferences[SettingsKeys.APPEARANCE_ICON_COLORS] = look.color == LookColor.Icon
        preferences[SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS] = look.color == LookColor.Wallpaper
        when (val color = look.color) {
            is LookColor.Palette -> preferences[SettingsKeys.APPEARANCE_COLOR_PALETTE] = color.palette.name
            is LookColor.Custom -> {
                preferences[SettingsKeys.APPEARANCE_COLOR_PALETTE] = AppColorPalette.CUSTOM.name
                preferences[SettingsKeys.APPEARANCE_CUSTOM_SEED_COLOR] = color.seed or 0xFF000000L
            }
            LookColor.Icon, LookColor.Wallpaper -> Unit
        }
        preferences[SettingsKeys.APPEARANCE_PALETTE_STYLE] = look.style.name
        preferences[SettingsKeys.APPEARANCE_LIGHT_THEME_STYLE] = look.light.name
        preferences[SettingsKeys.APPEARANCE_DARK_THEME_STYLE] = look.dark.name
    }

    private val lookKeys: List<Preferences.Key<*>> = listOf(
        SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS,
        SettingsKeys.APPEARANCE_COLOR_PALETTE,
        SettingsKeys.APPEARANCE_CUSTOM_SEED_COLOR,
        SettingsKeys.APPEARANCE_PALETTE_STYLE,
        SettingsKeys.APPEARANCE_CONTRAST,
        SettingsKeys.APPEARANCE_DARK_THEME_STYLE,
        SettingsKeys.APPEARANCE_THEME_MODE
    )

    /**
     * Runs once.  New installs start with Icon colors.  Everyone else keeps their look: with
     * nothing saved that's the old default (wallpaper colors), and a custom color that "Match app
     * theme to icon" copied from the current icon becomes Icon colors, which looks the same.
     *
     * [isExistingUser] comes from outside the settings (the app was updated, or has shows).  The
     * settings are checked too: a backup restored on a new phone brings the old settings file, and
     * a finished setup means the app was already used with the old default.
     */
    fun migrateOnce(preferences: MutablePreferences, isExistingUser: Boolean, iconSeed: () -> Long) {
        if (preferences[SettingsKeys.APPEARANCE_LOOK_MIGRATED] == true) return
        preferences[SettingsKeys.APPEARANCE_LOOK_MIGRATED] = true
        if (preferences[SettingsKeys.APPEARANCE_ICON_COLORS] != null) return

        val usedBefore = isExistingUser ||
            preferences[SettingsKeys.OOBE_COMPLETED] == true ||
            lookKeys.any { it in preferences }
        val color = readLook(preferences).color
        if (!usedBefore || (color is LookColor.Custom && color.seed == iconSeed())) {
            preferences[SettingsKeys.APPEARANCE_ICON_COLORS] = true
            preferences[SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS] = false
        }
    }
}
