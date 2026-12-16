package app.hushpod.scanner

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class TonalStationPalette(
    val name: String,
    val accentHex: String,
    val accentOnHex: String,
    val containerHex: String,
    val accentArgb: Int,
    val accentOnArgb: Int,
    val containerArgb: Int,
    /**
     * The accent tone for text and icons that sit on [container] or on the app's surfaces. Same hue as
     * [accent], stepped lighter (dark theme) or darker (light theme) until it reaches 4.5:1 on both.
     */
    val accentTextArgb: Int = accentArgb
) {
    /** The station's identity color: use it for big fills (dial, chips, filled buttons, borders). */
    val accent: Color get() = Color(accentArgb)

    /** Text and icons drawn on an [accent] fill (at least 4.5:1). */
    val accentOn: Color get() = Color(accentOnArgb)
    val container: Color get() = Color(containerArgb)

    /** Accent-colored text and icons on [container] or the app surfaces (at least 4.5:1). */
    val accentText: Color get() = Color(accentTextArgb)
    val accentTextHex: String get() = ScannerPalette.toHex(accentTextArgb)

    /** Accent-colored text or icon for any other [background]: same hue, stepped until 4.5:1. */
    fun accentTextOn(background: Color): Color {
        val bg = background.toArgb() or (0xFF shl 24)
        val lighten = ScannerPalette.relativeLuminance(bg) < 0.18
        return Color(ScannerPalette.legibleTone(accentArgb, intArrayOf(bg), lighten))
    }
}

/**
 * Curated dark-mode Material 3 Expressive tonal station palettes + custom hex derivation
 * matching `scanner_mockups.html` (`COLOR_PALETTES` & `deriveM3EPalette`).
 *
 * Contrast (WCAG 2.x): [TonalStationPalette.accentOn] is the higher-contrast ink on the accent fill, and
 * [TonalStationPalette.accentText] is the accent tone for text/icons on the container and app surfaces;
 * both reach at least [MIN_TEXT_CONTRAST]. The identity fill ([TonalStationPalette.accent]) is unchanged.
 */
object ScannerPalette {

    const val MIN_TEXT_CONTRAST = 4.5

    private const val WHITE_ARGB = -0x1 // #FFFFFF
    private const val BLACK_ARGB = -0x1000000 // #000000
    private const val DARK_INK_ARGB = -0xedeae5 // #12151B

    // The lightest surface a station's text can sit on in the dark themes (surfaceContainerHighest of the
    // app's dark schemes is #222F4A…#37302B; Material dynamic dark is tone 22) and the darkest one in the
    // light themes (Material/dynamic light surfaceContainerHighest is tone 90). Text passing against these
    // passes against every surface of that theme.
    private const val DARK_SURFACE_REF_ARGB = -0xc5c0b6 // #3A3F4A
    private const val LIGHT_SURFACE_REF_ARGB = -0x25231e // #DADCE2

    private val HEX_6_REGEX = Regex("^#[0-9a-fA-F]{6}$")

    val PRESETS: List<TonalStationPalette> = listOf(
        preset("Lavender", "#D0BCFF", "#381E72", "#3E3359"),
        preset("Mint", "#A7F3D0", "#064E3B", "#1F3A2E"),
        preset("Peach", "#F7B98B", "#4A280D", "#4B3222"),
        preset("Sky", "#93C5FD", "#1E3A8A", "#22324A"),
        preset("Coral", "#FCA5A5", "#450A0A", "#442327"),
        preset("Periwinkle", "#C4B5FD", "#2E1065", "#2A2340")
    )

    val EXTENDED_HEX_SWATCHES: List<String> = listOf(
        "#FF8A65", "#4DB6AC", "#F06292", "#AED581", "#7986CB", "#4DD0E1",
        "#FFB74D", "#81C784", "#FFD54F", "#BA68C8", "#90A4AE", "#E57373"
    )

    @androidx.compose.runtime.Composable
    fun isAppDarkTheme(): Boolean =
        androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f

    @androidx.compose.runtime.Composable
    fun deriveForTheme(rawHex: String?): TonalStationPalette {
        val isDark = isAppDarkTheme()
        return derive(rawHex, isDark = isDark)
    }

    // derive() is pure and runs for every channel on most recompositions (dial, dock, preset bank, cards), and
    // the light-theme path does a contrast search each time; there are only a handful of accents in use.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, TonalStationPalette>()

    fun derive(rawHex: String?, isDark: Boolean = true): TonalStationPalette {
        val cacheKey = (rawHex ?: "") + if (isDark) "|d" else "|l"
        cache[cacheKey]?.let { return it }
        val palette = deriveUncached(rawHex, isDark)
        if (cache.size >= 128) cache.clear()
        cache[cacheKey] = palette
        return palette
    }

    private fun deriveUncached(rawHex: String?, isDark: Boolean): TonalStationPalette {
        val normalized = normalizeHex(rawHex)
        if (isDark) {
            PRESETS.firstOrNull { it.accentHex.equals(normalized, ignoreCase = true) }?.let { return it }
        }

        val r = normalized.substring(1, 3).toInt(16)
        val g = normalized.substring(3, 5).toInt(16)
        val b = normalized.substring(5, 7).toInt(16)

        if (!isDark) {
            // Light mode: darken bright pastel accents for the identity fill and derive a soft tonal container
            fun darkenChannel(c: Int): Int = (c * 0.56 + 24 * 0.44).roundToInt().coerceIn(0, 255)
            val lr = darkenChannel(r)
            val lg = darkenChannel(g)
            val lb = darkenChannel(b)
            val lightAccentHex = String.format(java.util.Locale.US, "#%02X%02X%02X", lr, lg, lb)

            fun lightContainerChannel(c: Int, base: Int): Int = (base * 0.82 + c * 0.18).roundToInt().coerceIn(0, 255)
            val cr = lightContainerChannel(r, 246)
            val cg = lightContainerChannel(g, 244)
            val cb = lightContainerChannel(b, 252)
            val containerHex = String.format(java.util.Locale.US, "#%02X%02X%02X", cr, cg, cb)

            return build("CustomLight", lightAccentHex, curatedOnHex = null, containerHex = containerHex, isDark = false)
        }

        fun mixChannel(c: Int, base: Int): Int = (base * 0.76 + c * 0.24).roundToInt().coerceIn(0, 255)
        val cr = mixChannel(r, 22)
        val cg = mixChannel(g, 25)
        val cb = mixChannel(b, 32)
        val containerHex = String.format(java.util.Locale.US, "#%02X%02X%02X", cr, cg, cb)

        return build("Custom", normalized, curatedOnHex = null, containerHex = containerHex, isDark = true)
    }

    fun normalizeHex(rawHex: String?): String {
        val candidate = rawHex?.trim()?.let { if (it.startsWith("#")) it else "#$it" }.orEmpty()
        return if (HEX_6_REGEX.matches(candidate)) candidate.uppercase(java.util.Locale.US) else "#D0BCFF"
    }

    // ---- WCAG contrast helpers (pure, unit-tested) ----

    /** WCAG 2.x relative luminance of an opaque ARGB color. */
    fun relativeLuminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((argb shr 16) and 0xFF)
        val g = channel((argb shr 8) and 0xFF)
        val b = channel(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** WCAG 2.x contrast ratio (1.0…21.0) between two opaque ARGB colors. */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /**
     * Ink for text/icons on an [accentArgb] fill: white or the dark ink, whichever has the higher contrast.
     * Mid-tone fills where neither reaches [MIN_TEXT_CONTRAST] get pure black (always >= 4.58:1 there).
     */
    fun pickOnColor(accentArgb: Int): Int {
        val white = contrastRatio(accentArgb, WHITE_ARGB)
        val ink = contrastRatio(accentArgb, DARK_INK_ARGB)
        val best = if (white >= ink) WHITE_ARGB else DARK_INK_ARGB
        if (max(white, ink) >= MIN_TEXT_CONTRAST) return best
        return if (contrastRatio(accentArgb, BLACK_ARGB) >= white) BLACK_ARGB else WHITE_ARGB
    }

    /**
     * Steps [fgArgb]'s HSL lightness (hue and saturation kept) lighter or darker until it reaches
     * [minRatio] against every color in [backgrounds]. Returns [fgArgb] unchanged when it already does.
     */
    fun legibleTone(
        fgArgb: Int,
        backgrounds: IntArray,
        lighten: Boolean,
        minRatio: Double = MIN_TEXT_CONTRAST
    ): Int {
        val opaque = fgArgb or (0xFF shl 24)
        if (backgrounds.all { contrastRatio(opaque, it) >= minRatio }) return opaque
        val hsl = rgbToHsl(opaque)
        var lightness = hsl[2]
        while (true) {
            lightness = if (lighten) min(1f, lightness + 0.02f) else max(0f, lightness - 0.02f)
            val candidate = hslToArgb(hsl[0], hsl[1], lightness)
            if (backgrounds.all { contrastRatio(candidate, it) >= minRatio }) return candidate
            if (lightness <= 0f || lightness >= 1f) return candidate
        }
    }

    internal fun toHex(argb: Int): String =
        String.format(java.util.Locale.US, "#%06X", argb and 0xFFFFFF)

    private fun rgbToHsl(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d == 0f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h, s.coerceIn(0f, 1f), l)
    }

    private fun hslToArgb(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun to255(v: Float): Int = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (to255(r1) shl 16) or (to255(g1) shl 8) or to255(b1)
    }

    // ---- Palette assembly ----

    private fun preset(
        name: String,
        accentHex: String,
        accentOnHex: String,
        containerHex: String
    ): TonalStationPalette = build(name, accentHex, accentOnHex, containerHex, isDark = true)

    private fun build(
        name: String,
        accentHex: String,
        curatedOnHex: String?,
        containerHex: String,
        isDark: Boolean
    ): TonalStationPalette {
        val accentArgb = parseHexArgb(accentHex)
        val containerArgb = parseHexArgb(containerHex)
        // A curated on-color is kept only while it is legible; otherwise the higher-contrast ink wins.
        val onArgb = curatedOnHex?.let { parseHexArgb(it) }
            ?.takeIf { contrastRatio(it, accentArgb) >= MIN_TEXT_CONTRAST }
            ?: pickOnColor(accentArgb)
        val surfaceRef = if (isDark) DARK_SURFACE_REF_ARGB else LIGHT_SURFACE_REF_ARGB
        val textArgb = legibleTone(accentArgb, intArrayOf(containerArgb, surfaceRef), lighten = isDark)
        return TonalStationPalette(
            name = name,
            accentHex = accentHex,
            accentOnHex = curatedOnHex?.takeIf { parseHexArgb(it) == onArgb } ?: toHex(onArgb),
            containerHex = containerHex,
            accentArgb = accentArgb,
            accentOnArgb = onArgb,
            containerArgb = containerArgb,
            accentTextArgb = textArgb
        )
    }

    private fun parseHexArgb(hex: String): Int {
        val rgb = hex.removePrefix("#").toInt(16)
        return (0xFF shl 24) or (rgb and 0xFFFFFF)
    }
}
