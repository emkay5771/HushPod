package app.hushpod.scanner

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.roundToInt

data class TonalStationPalette(
    val name: String,
    val accentHex: String,
    val accentOnHex: String,
    val containerHex: String,
    val accentArgb: Int,
    val accentOnArgb: Int,
    val containerArgb: Int
) {
    val accent: Color get() = Color(accentArgb)
    val accentOn: Color get() = Color(accentOnArgb)
    val container: Color get() = Color(containerArgb)
}

/**
 * Curated dark-mode Material 3 Expressive tonal station palettes + custom hex derivation
 * matching `scanner_mockups.html` (`COLOR_PALETTES` & `deriveM3EPalette`).
 */
object ScannerPalette {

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

    fun derive(rawHex: String?, isDark: Boolean = true): TonalStationPalette {
        val normalized = normalizeHex(rawHex)
        if (isDark) {
            PRESETS.firstOrNull { it.accentHex.equals(normalized, ignoreCase = true) }?.let { return it }
        }

        val r = normalized.substring(1, 3).toInt(16)
        val g = normalized.substring(3, 5).toInt(16)
        val b = normalized.substring(5, 7).toInt(16)

        if (!isDark) {
            // Light mode: darken bright pastel accents for legible foreground/icons and derive soft tonal container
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

            val lum = (0.299 * lr + 0.587 * lg + 0.114 * lb) / 255.0
            val accentOnHex = if (lum > 0.52) "#12151B" else "#FFFFFF"
            return preset("CustomLight", lightAccentHex, accentOnHex, containerHex)
        }

        val lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        val accentOnHex = if (lum > 0.52) "#12151B" else "#FFFFFF"

        fun mixChannel(c: Int, base: Int): Int = (base * 0.76 + c * 0.24).roundToInt().coerceIn(0, 255)
        val cr = mixChannel(r, 22)
        val cg = mixChannel(g, 25)
        val cb = mixChannel(b, 32)
        val containerHex = String.format(java.util.Locale.US, "#%02X%02X%02X", cr, cg, cb)

        return preset("Custom", normalized, accentOnHex, containerHex)
    }

    fun normalizeHex(rawHex: String?): String {
        val candidate = rawHex?.trim()?.let { if (it.startsWith("#")) it else "#$it" }.orEmpty()
        return if (HEX_6_REGEX.matches(candidate)) candidate.uppercase(java.util.Locale.US) else "#D0BCFF"
    }

    private fun preset(
        name: String,
        accentHex: String,
        accentOnHex: String,
        containerHex: String
    ): TonalStationPalette = TonalStationPalette(
        name = name,
        accentHex = accentHex,
        accentOnHex = accentOnHex,
        containerHex = containerHex,
        accentArgb = parseHexArgb(accentHex),
        accentOnArgb = parseHexArgb(accentOnHex),
        containerArgb = parseHexArgb(containerHex)
    )

    private fun parseHexArgb(hex: String): Int {
        val rgb = hex.removePrefix("#").toInt(16)
        return (0xFF shl 24) or (rgb and 0xFFFFFF)
    }
}
