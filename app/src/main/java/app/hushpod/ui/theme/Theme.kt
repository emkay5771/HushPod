package app.hushpod.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.hushpod.AppColorPalette
import app.hushpod.AppContrast
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme

val LocalDarkTheme = staticCompositionLocalOf { false }
val LocalDarkThemeStyle = staticCompositionLocalOf { AppDarkThemeStyle.DEFAULT }
val LocalLightThemeStyle = staticCompositionLocalOf { AppLightThemeStyle.DEFAULT }

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40
)

fun ColorScheme.applyDarkStyle(style: AppDarkThemeStyle): ColorScheme = when (style) {
    AppDarkThemeStyle.DEFAULT -> this
    AppDarkThemeStyle.DIM -> copy(
        background = Color(0xFF191D24),
        surface = Color(0xFF191D24),
        surfaceDim = Color(0xFF14181E),
        surfaceBright = Color(0xFF282E38),
        surfaceContainerLowest = Color(0xFF12151B),
        surfaceContainerLow = Color(0xFF1E232B),
        surfaceContainer = Color(0xFF232831),
        surfaceContainerHigh = Color(0xFF2B313C),
        surfaceContainerHighest = Color(0xFF333A46)
    )
    AppDarkThemeStyle.AMOLED -> copy(
        background = Color(0xFF000000),
        surface = Color(0xFF000000),
        surfaceDim = Color(0xFF000000),
        surfaceBright = Color(0xFF181818),
        surfaceContainerLowest = Color(0xFF000000),
        surfaceContainerLow = Color(0xFF0A0A0A),
        surfaceContainer = Color(0xFF121212),
        surfaceContainerHigh = Color(0xFF1A1A1A),
        surfaceContainerHighest = Color(0xFF222222)
    )
    AppDarkThemeStyle.MIDNIGHT -> copy(
        background = Color(0xFF0B111E),
        surface = Color(0xFF0B111E),
        surfaceDim = Color(0xFF080D17),
        surfaceBright = Color(0xFF1D2840),
        surfaceContainerLowest = Color(0xFF070B14),
        surfaceContainerLow = Color(0xFF101727),
        surfaceContainer = Color(0xFF141D30),
        surfaceContainerHigh = Color(0xFF1B263D),
        surfaceContainerHighest = Color(0xFF222F4A)
    )
    AppDarkThemeStyle.WARM_DARK -> copy(
        background = Color(0xFF1A1614),
        surface = Color(0xFF1A1614),
        surfaceDim = Color(0xFF14110F),
        surfaceBright = Color(0xFF2D2723),
        surfaceContainerLowest = Color(0xFF110E0C),
        surfaceContainerLow = Color(0xFF201C19),
        surfaceContainer = Color(0xFF25201D),
        surfaceContainerHigh = Color(0xFF2E2824),
        surfaceContainerHighest = Color(0xFF37302B)
    )
    AppDarkThemeStyle.FOREST -> copy(
        background = Color(0xFF0E1813),
        surface = Color(0xFF0E1813),
        surfaceDim = Color(0xFF0A120E),
        surfaceBright = Color(0xFF1E3027),
        surfaceContainerLowest = Color(0xFF080F0B),
        surfaceContainerLow = Color(0xFF131F19),
        surfaceContainer = Color(0xFF17251E),
        surfaceContainerHigh = Color(0xFF1F3027),
        surfaceContainerHighest = Color(0xFF273B30)
    )
}

fun ColorScheme.applyLightStyle(style: AppLightThemeStyle): ColorScheme = when (style) {
    AppLightThemeStyle.DEFAULT -> this
    AppLightThemeStyle.PAPER -> copy(
        background = Color(0xFFF6F0E2),
        surface = Color(0xFFF6F0E2),
        surfaceDim = Color(0xFFD5CBB4),
        surfaceBright = Color(0xFFF6F0E2),
        surfaceContainerLowest = Color(0xFFFCF8EE),
        surfaceContainerLow = Color(0xFFF1EADA),
        surfaceContainer = Color(0xFFECE4D2),
        surfaceContainerHigh = Color(0xFFE0D7C1),
        surfaceContainerHighest = Color(0xFFDAD0B9)
    )
    AppLightThemeStyle.MIST -> copy(
        background = Color(0xFFF1F2FB),
        surface = Color(0xFFF1F2FB),
        surfaceDim = Color(0xFFCCD1E6),
        surfaceBright = Color(0xFFF1F2FB),
        surfaceContainerLowest = Color(0xFFFAFAFF),
        surfaceContainerLow = Color(0xFFEBEDF8),
        surfaceContainer = Color(0xFFE4E7F4),
        surfaceContainerHigh = Color(0xFFD8DCEE),
        surfaceContainerHighest = Color(0xFFD2D7EA)
    )
    AppLightThemeStyle.SAGE -> copy(
        background = Color(0xFFEFF4ED),
        surface = Color(0xFFEFF4ED),
        surfaceDim = Color(0xFFC7D4C4),
        surfaceBright = Color(0xFFEFF4ED),
        surfaceContainerLowest = Color(0xFFF8FBF6),
        surfaceContainerLow = Color(0xFFE8EFE6),
        surfaceContainer = Color(0xFFE1EADF),
        surfaceContainerHigh = Color(0xFFD4DFD1),
        surfaceContainerHighest = Color(0xFFCED9CB)
    )
}

/** Puts the chosen light or dark background behind this scheme's colors. */
fun ColorScheme.applyBackground(
    darkTheme: Boolean,
    lightStyle: AppLightThemeStyle,
    darkStyle: AppDarkThemeStyle
): ColorScheme = if (darkTheme) applyDarkStyle(darkStyle) else applyLightStyle(lightStyle)

/** MaterialKolor's palette style for an [AppPaletteStyle]. */
fun AppPaletteStyle.toMaterialKolor(): PaletteStyle = when (this) {
    AppPaletteStyle.TONAL -> PaletteStyle.TonalSpot
    AppPaletteStyle.VIBRANT -> PaletteStyle.Vibrant
    AppPaletteStyle.EXPRESSIVE -> PaletteStyle.Expressive
    AppPaletteStyle.NEUTRAL -> PaletteStyle.Neutral
}

/** The two accents of a ready-made theme's color, which a single seed color can't produce. */
private class Accents(val lightPrimary: Long, val lightTertiary: Long, val darkPrimary: Long, val darkTertiary: Long)

private val ThemeAccents = mapOf(
    AppColorPalette.GOLD to Accents(0xFF7A5200, 0xFF1D6A5D, 0xFFF2B66D, 0xFF6FD6C4),
    AppColorPalette.BRICK to Accents(0xFFA3341F, 0xFF25695F, 0xFFFF9D85, 0xFF7CC4BA),
    AppColorPalette.COPPER to Accents(0xFF8A4A22, 0xFF2B638B, 0xFFE6A477, 0xFF8FC7F0),
    AppColorPalette.AMBER_GLOW to Accents(0xFF805600, 0xFFA3341F, 0xFFFFB020, 0xFFF0806A)
)

/**
 * The app's color scheme for [look].
 *
 * - [wallpaper] is the system's scheme, used with wallpaper colors; [iconSeed] is the current
 *   app icon's color.
 * - Purple with Tonal style and Standard contrast is the original fixed scheme, so installs that
 *   use it look exactly as before.
 * - Everything else is generated by MaterialKolor, which also handles contrast. The theme colors
 *   bring their own two accents; the other styles work from the main one.
 */
fun lookColorScheme(
    look: AppLook,
    darkTheme: Boolean,
    contrast: AppContrast = AppContrast.STANDARD,
    iconSeed: Long = AppIconCatalog.defaultIcon.themeSeedColorHex,
    wallpaper: ColorScheme? = null
): ColorScheme {
    val seed = when (val color = look.color) {
        LookColor.Wallpaper -> null
        LookColor.Icon -> iconSeed
        is LookColor.Palette -> color.palette.seedColorHex
        is LookColor.Custom -> color.seed
    }
    val palette = (look.color as? LookColor.Palette)?.palette
    val accents = ThemeAccents[palette]?.takeIf { look.style == AppPaletteStyle.TONAL }
    val base = when {
        seed == null -> wallpaper ?: if (darkTheme) DarkColorScheme else LightColorScheme
        palette == AppColorPalette.DEFAULT &&
            look.style == AppPaletteStyle.TONAL &&
            contrast == AppContrast.STANDARD -> if (darkTheme) DarkColorScheme else LightColorScheme
        else -> dynamicColorScheme(
            seedColor = Color(seed),
            isDark = darkTheme,
            primary = accents?.let { Color(if (darkTheme) it.darkPrimary else it.lightPrimary) },
            tertiary = accents?.let { Color(if (darkTheme) it.darkTertiary else it.lightTertiary) },
            style = look.style.toMaterialKolor(),
            contrastLevel = contrast.level
        ).let { scheme ->
            // The generator picks its own tone, a little off from the designed color. More
            // contrast needs those tones; at Standard the designed colors are used as they are.
            if (accents == null || contrast != AppContrast.STANDARD) scheme else scheme.copy(
                primary = Color(if (darkTheme) accents.darkPrimary else accents.lightPrimary),
                surfaceTint = Color(if (darkTheme) accents.darkPrimary else accents.lightPrimary),
                tertiary = Color(if (darkTheme) accents.darkTertiary else accents.lightTertiary)
            )
        }
    }
    return base.applyBackground(darkTheme, look.light, look.dark)
}

/** [lookColorScheme] with the phone's wallpaper colors and the current app icon filled in. */
@Composable
fun rememberLookScheme(
    look: AppLook,
    darkTheme: Boolean,
    contrast: AppContrast = AppContrast.STANDARD
): ColorScheme {
    if (look.color == LookColor.Wallpaper) {
        val context = LocalContext.current
        val wallpaper = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return lookColorScheme(look, darkTheme, contrast, wallpaper = wallpaper)
    }
    val iconSeed = if (look.color == LookColor.Icon) rememberCurrentAppIcon().themeSeedColorHex else 0L
    return remember(look, darkTheme, contrast, iconSeed) {
        lookColorScheme(look, darkTheme, contrast, iconSeed)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodiumTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    look: AppLook = AppLook(),
    contrast: AppContrast = AppContrast.STANDARD,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalDarkThemeStyle provides look.dark,
        LocalLightThemeStyle provides look.light
    ) {
        MaterialExpressiveTheme(
            colorScheme = rememberLookScheme(look, darkTheme, contrast),
            typography = Typography,
            content = content
        )
    }
}
