package app.hushpod.ui.theme

import app.hushpod.AppColorPalette
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle

/** The colors, backgrounds and style anyone can use. Contrast is always free. */
private val FreeParts: Set<Any> = setOf(
    LookColor.Wallpaper,
    LookColor.Icon,
    LookColor.Palette(AppColorPalette.TEAL),
    AppPaletteStyle.TONAL,
    AppLightThemeStyle.DEFAULT,
    AppDarkThemeStyle.DEFAULT
)

private fun AppLook.parts(): List<Any> = listOf(color, style, light, dark)

/**
 * Whether switching to this look needs Plus. Only the choice is locked: whatever is already
 * [inUse] keeps working without a plan, and can still be combined with the free parts.
 */
fun AppLook.needsPlus(inUse: AppLook, plusOffered: Boolean, hasPlus: Boolean): Boolean =
    plusOffered && !hasPlus && (parts() - FreeParts - inUse.parts().toSet()).isNotEmpty()
