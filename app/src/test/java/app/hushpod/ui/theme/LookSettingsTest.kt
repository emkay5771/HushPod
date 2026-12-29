package app.hushpod.ui.theme

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import app.hushpod.AppColorPalette
import app.hushpod.AppContrast
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import app.hushpod.SettingsKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookSettingsTest {
    private val iconSeed = 0xFF0F766E

    private fun migrated(existing: Boolean, vararg pairs: Preferences.Pair<*>): MutablePreferences =
        mutablePreferencesOf(*pairs).also { LookSettings.migrateOnce(it, existing) { iconSeed } }

    private fun look(preferences: Preferences) = LookSettings.readLook(preferences)

    // --- First start of this version ---

    @Test
    fun `a new install starts with icon colors`() {
        // Other migrations have already written their own notes by then.
        val prefs = migrated(existing = false, SettingsKeys.OOBE_UPGRADE_CHECKED to true, SettingsKeys.SCANNER_BOTTOM_BAR_MIGRATED to true)
        assertEquals(AppLook(LookColor.Icon), look(prefs))
        assertEquals(BuiltInTheme.ICON, LookSettings.read(prefs).builtIn)
    }

    @Test
    fun `an existing user who never touched the colors keeps wallpaper colors`() {
        assertEquals(AppLook(LookColor.Wallpaper), look(migrated(existing = true)))
    }

    @Test
    fun `a restored backup on a new phone counts as existing`() {
        val wallpaper = AppLook(LookColor.Wallpaper)
        assertEquals(wallpaper, look(migrated(existing = false, SettingsKeys.OOBE_COMPLETED to true)))
        assertEquals(wallpaper, look(migrated(existing = false, SettingsKeys.APPEARANCE_CONTRAST to AppContrast.HIGH.name)))
        assertEquals(wallpaper, look(migrated(existing = false, SettingsKeys.APPEARANCE_THEME_MODE to "DARK")))
    }

    @Test
    fun `purple and every other saved look stays`() {
        val prefs = migrated(
            existing = true,
            SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS to false,
            SettingsKeys.APPEARANCE_PALETTE_STYLE to AppPaletteStyle.VIBRANT.name,
            SettingsKeys.APPEARANCE_DARK_THEME_STYLE to AppDarkThemeStyle.FOREST.name
        )
        assertEquals(
            AppLook(LookColor.Palette(AppColorPalette.DEFAULT), AppPaletteStyle.VIBRANT, dark = AppDarkThemeStyle.FOREST),
            look(prefs)
        )
        assertTrue(LookSettings.read(prefs).isCustom)
    }

    @Test
    fun `a color copied from the current icon becomes icon colors`() {
        val prefs = migrated(
            existing = true,
            SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS to false,
            SettingsKeys.APPEARANCE_COLOR_PALETTE to AppColorPalette.CUSTOM.name,
            SettingsKeys.APPEARANCE_CUSTOM_SEED_COLOR to iconSeed,
            SettingsKeys.APPEARANCE_DARK_THEME_STYLE to AppDarkThemeStyle.AMOLED.name
        )
        assertEquals(AppLook(LookColor.Icon, dark = AppDarkThemeStyle.AMOLED), look(prefs))
    }

    @Test
    fun `any other custom color stays`() {
        val prefs = migrated(
            existing = true,
            SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS to false,
            SettingsKeys.APPEARANCE_COLOR_PALETTE to AppColorPalette.CUSTOM.name,
            SettingsKeys.APPEARANCE_CUSTOM_SEED_COLOR to 0xFF123456
        )
        assertEquals(AppLook(LookColor.Custom(0xFF123456)), look(prefs))
    }

    @Test
    fun `an icon color left over behind wallpaper colors changes nothing`() {
        val prefs = migrated(
            existing = true,
            SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS to true,
            SettingsKeys.APPEARANCE_COLOR_PALETTE to AppColorPalette.CUSTOM.name,
            SettingsKeys.APPEARANCE_CUSTOM_SEED_COLOR to iconSeed
        )
        assertEquals(AppLook(LookColor.Wallpaper), look(prefs))
    }

    @Test
    fun `it runs once`() {
        val prefs = migrated(existing = true)
        LookSettings.migrateOnce(prefs, isExistingUser = false) { iconSeed }
        assertEquals(AppLook(LookColor.Wallpaper), look(prefs))
    }

    // --- Reading and writing ---

    @Test
    fun `every kind of look survives writing and reading`() {
        val prefs = mutablePreferencesOf()
        val looks = BuiltInTheme.entries.map { it.look } +
            AppLook(LookColor.Custom(0xFF123456), AppPaletteStyle.NEUTRAL, AppLightThemeStyle.SAGE, AppDarkThemeStyle.DIM) +
            AppLook(LookColor.Icon, AppPaletteStyle.EXPRESSIVE)
        looks.forEach { look ->
            LookSettings.write(prefs, LookSettings.read(prefs).pick(look))
            assertEquals(look, look(prefs))
        }
        assertEquals("the last own color is remembered", 0xFF123456, LookSettings.readCustomSeed(prefs))
    }

    @Test
    fun `the unsaved mix and the theme it came from are remembered`() {
        val prefs = mutablePreferencesOf()
        val mix = AppLook(LookColor.Icon, dark = AppDarkThemeStyle.FOREST)
        val change = mix.copy(light = AppLightThemeStyle.PAPER)
        LookSettings.write(prefs, LookSettings.read(prefs).pick(mix).save("a", "Woods")!!)
        assertNull(prefs[SettingsKeys.APPEARANCE_CUSTOM_MIX])
        LookSettings.write(prefs, LookSettings.read(prefs).pick(change))
        LookSettings.write(prefs, LookSettings.read(prefs).pick(BuiltInTheme.PINE.look))

        assertEquals(CustomMix(change, "a"), LookSettings.read(prefs).mix)
    }

    @Test
    fun `an unreadable theme list is never overwritten`() {
        val prefs = mutablePreferencesOf(SettingsKeys.APPEARANCE_SAVED_THEMES to "{broken")
        LookSettings.write(prefs, LookSettings.read(prefs).pick(BuiltInTheme.PINE.look))
        LookSettings.write(prefs, LookState(BuiltInTheme.ICON.look, listOf(SavedTheme("a", "Woods", AppLook()))))
        assertEquals("{broken", prefs[SettingsKeys.APPEARANCE_SAVED_THEMES])
        assertEquals(BuiltInTheme.ICON.look, look(prefs))
    }

    @Test
    fun `unknown names read as the defaults`() {
        val prefs = mutablePreferencesOf(
            SettingsKeys.APPEARANCE_ENABLE_DYNAMIC_COLORS to false,
            SettingsKeys.APPEARANCE_COLOR_PALETTE to "PLAID",
            SettingsKeys.APPEARANCE_LIGHT_THEME_STYLE to "NEON",
            SettingsKeys.APPEARANCE_CUSTOM_MIX to "not json"
        )
        assertEquals(AppLook(LookColor.Palette(AppColorPalette.DEFAULT)), look(prefs))
    }
}
