package app.hushpod.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.hushpod.AppColorPalette
import app.hushpod.AppContrast
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the real color schemes: every color on every background must stay readable. */
class LookContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val (dark, light) = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sorted()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun surfaces(cs: ColorScheme) = listOf(
        "background" to cs.background,
        "surface" to cs.surface,
        "container lowest" to cs.surfaceContainerLowest,
        "container low" to cs.surfaceContainerLow,
        "container" to cs.surfaceContainer,
        "container high" to cs.surfaceContainerHigh,
        "container highest" to cs.surfaceContainerHighest
    )

    private fun problems(name: String, cs: ColorScheme): List<String> = buildList {
        fun check(what: String, a: Color, b: Color, atLeast: Double) {
            val ratio = contrast(a, b)
            if (ratio < atLeast) add("$name: $what is %.2f, needs $atLeast".format(ratio))
        }
        surfaces(cs).forEach { (surface, color) ->
            check("text on $surface", cs.onSurface, color, 4.5)
            check("secondary text on $surface", cs.onSurfaceVariant, color, 4.5)
            check("primary on $surface", cs.primary, color, 3.0)
            check("tertiary on $surface", cs.tertiary, color, 3.0)
        }
        // Section headers are small primary text on the page, links on a card.
        check("primary text on surface", cs.primary, cs.surface, 4.5)
        check("primary text on container", cs.primary, cs.surfaceContainer, 4.5)
        check("on primary", cs.onPrimary, cs.primary, 4.5)
        check("on tertiary", cs.onTertiary, cs.tertiary, 4.5)
        check("on primary container", cs.onPrimaryContainer, cs.primaryContainer, 4.5)
        check("on secondary container", cs.onSecondaryContainer, cs.secondaryContainer, 4.5)
        check("on tertiary container", cs.onTertiaryContainer, cs.tertiaryContainer, 4.5)
    }

    /** All palettes, every icon's color, and own colors at the edges of what can be picked. */
    private val colors: List<LookColor> =
        (AppColorPalette.entries - AppColorPalette.CUSTOM).map { LookColor.Palette(it) } +
            AppIconCatalog.all.map { LookColor.Custom(it.themeSeedColorHex) } +
            listOf(0xFFFFFF00, 0xFF00FF00, 0xFF0000FF, 0xFFFF0000, 0xFF000000, 0xFFFFFFFF, 0xFF808080)
                .map { LookColor.Custom(it) }

    private fun assertReadable(styles: List<AppPaletteStyle>) {
        val problems = colors.flatMap { color ->
            styles.flatMap { style ->
                AppContrast.entries.flatMap { contrast ->
                    AppLightThemeStyle.entries.flatMap { light ->
                        val look = AppLook(color, style, light = light)
                        problems("$color $style $contrast light $light", lookColorScheme(look, false, contrast))
                    } + AppDarkThemeStyle.entries.flatMap { dark ->
                        val look = AppLook(color, style, dark = dark)
                        problems("$color $style $contrast dark $dark", lookColorScheme(look, true, contrast))
                    }
                }
            }
        }
        assertTrue("${problems.size} problems:\n" + problems.take(60).joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `every color is readable on every background`() = assertReadable(listOf(AppPaletteStyle.TONAL))

    @Test
    fun `the other color styles are readable too`() = assertReadable(AppPaletteStyle.entries - AppPaletteStyle.TONAL)

    @Test
    fun `more contrast never means less`() {
        BuiltInTheme.entries.filter { it.look.color is LookColor.Palette }.forEach { theme ->
            listOf(false, true).forEach { dark ->
                val steps = AppContrast.entries.map { level ->
                    val cs = lookColorScheme(theme.look, dark, level)
                    contrast(cs.onSurfaceVariant, cs.surfaceContainer) to contrast(cs.primary, cs.surface)
                }
                assertTrue("$theme dark=$dark: $steps", steps == steps.sortedBy { it.first } && steps == steps.sortedBy { it.second })
            }
        }
    }

    @Test
    fun `the theme colors are the designed ones`() {
        fun accents(theme: BuiltInTheme, dark: Boolean) =
            lookColorScheme(theme.look, dark).let { listOf(it.primary, it.tertiary) }
        fun colors(vararg hex: Long) = hex.map { Color(it) }

        assertEquals(colors(0xFF7A5200, 0xFF1D6A5D), accents(BuiltInTheme.AFTER_HOURS, dark = false))
        assertEquals(colors(0xFFF2B66D, 0xFF6FD6C4), accents(BuiltInTheme.AFTER_HOURS, dark = true))
        assertEquals(colors(0xFFA3341F, 0xFF25695F), accents(BuiltInTheme.NEWSPRINT, dark = false))
        assertEquals(colors(0xFFFF9D85, 0xFF7CC4BA), accents(BuiltInTheme.NEWSPRINT, dark = true))
        assertEquals(colors(0xFF8A4A22, 0xFF2B638B), accents(BuiltInTheme.PINE, dark = false))
        assertEquals(colors(0xFFE6A477, 0xFF8FC7F0), accents(BuiltInTheme.PINE, dark = true))
        assertEquals(colors(0xFF805600, 0xFFA3341F), accents(BuiltInTheme.AMBER_DIAL, dark = false))
        assertEquals(colors(0xFFFFB020, 0xFFF0806A), accents(BuiltInTheme.AMBER_DIAL, dark = true))

        assertEquals(Color(0xFFF6F0E2), lookColorScheme(BuiltInTheme.NEWSPRINT.look, false).surface)
        assertEquals(Color(0xFF1A1614), lookColorScheme(BuiltInTheme.NEWSPRINT.look, true).surface)
    }

    @Test
    fun `purple without changes is still the original scheme`() {
        val purple = AppLook(LookColor.Palette(AppColorPalette.DEFAULT))
        assertEquals(Purple40, lookColorScheme(purple, false).primary)
        assertEquals(Purple80, lookColorScheme(purple, true).primary)
    }
}
