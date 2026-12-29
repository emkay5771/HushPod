package app.hushpod.ui.theme

import app.hushpod.AppColorPalette
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAccessTest {
    private val start = AppLook(LookColor.Icon)
    private fun palette(palette: AppColorPalette) = LookColor.Palette(palette)
    private fun AppLook.locked(inUse: AppLook = start) = needsPlus(inUse, plusOffered = true, hasPlus = false)

    /** Every single change from [start]. */
    private val changes: List<AppLook> = listOf(
        start.copy(color = LookColor.Wallpaper),
        start.copy(color = LookColor.Custom(0xFF123456))
    ) + (AppColorPalette.entries - AppColorPalette.CUSTOM).map { start.copy(color = palette(it)) } +
        AppPaletteStyle.entries.map { start.copy(style = it) } +
        AppLightThemeStyle.entries.map { start.copy(light = it) } +
        AppDarkThemeStyle.entries.map { start.copy(dark = it) }

    @Test
    fun `without Plus only wallpaper, icon colors, teal, tonal and the default backgrounds are free`() {
        assertEquals(
            setOf(start, start.copy(color = LookColor.Wallpaper), start.copy(color = palette(AppColorPalette.TEAL))),
            changes.filterNot { it.locked() }.toSet()
        )
    }

    @Test
    fun `the free ready-made themes are Wallpaper and Icon colors`() {
        assertEquals(
            listOf(BuiltInTheme.WALLPAPER, BuiltInTheme.ICON),
            BuiltInTheme.entries.filterNot { it.look.locked() }
        )
    }

    @Test
    fun `Plus unlocks every look`() {
        assertFalse(changes.any { it.needsPlus(start, plusOffered = true, hasPlus = true) })
    }

    @Test
    fun `nothing is locked where Plus isn't offered`() {
        assertFalse(changes.any { it.needsPlus(start, plusOffered = false, hasPlus = false) })
    }

    @Test
    fun `a look in use stays, and its parts can still be combined with free ones`() {
        val midnightPurple = AppLook(palette(AppColorPalette.DEFAULT), dark = AppDarkThemeStyle.MIDNIGHT)
        assertFalse(midnightPurple.locked(inUse = midnightPurple))
        assertFalse(midnightPurple.copy(color = LookColor.Icon).locked(inUse = midnightPurple))
        assertTrue(midnightPurple.copy(dark = AppDarkThemeStyle.FOREST).locked(inUse = midnightPurple))
        assertTrue("locked again once it was left", midnightPurple.locked(inUse = start))
    }
}
