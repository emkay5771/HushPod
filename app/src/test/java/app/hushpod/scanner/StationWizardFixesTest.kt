package app.hushpod.scanner

import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scanner wizard/editor review fixes: palette contrast, import naming + payload, Family Carpool. */
class StationWizardFixesTest {

    // ---- Palette contrast ----

    private val paletteHexes: List<String> =
        (ScannerPalette.PRESETS.map { it.accentHex } +
            ScannerPalette.EXTENDED_HEX_SWATCHES +
            listOf("#3366FF", "#00AA00", "#A7F3D0", "#98FF98"))
            .distinct()

    @Test
    fun everyColorYouCanPickHasItsOwnName() {
        val colors = ScannerPalette.PRESETS.map { it.accentHex } + ScannerPalette.EXTENDED_HEX_SWATCHES
        val names = colors.map { app.hushpod.ui.scanner.stationColorName(it) }
        assertEquals(colors.size, names.toSet().size)
        assertFalse(app.hushpod.R.string.station_editor_custom_color in names)
    }

    private fun argb(hex: String): Int = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()

    @Test
    fun palette_textRolesAndOnColorReachAaContrastInBothThemes() {
        val failures = mutableListOf<String>()
        for (hex in paletteHexes) {
            for (isDark in listOf(true, false)) {
                val p = ScannerPalette.derive(hex, isDark)
                val theme = if (isDark) "dark" else "light"
                val onAccent = ScannerPalette.contrastRatio(p.accentOnArgb, p.accentArgb)
                val textOnContainer = ScannerPalette.contrastRatio(p.accentTextArgb, p.containerArgb)
                if (onAccent < ScannerPalette.MIN_TEXT_CONTRAST) failures += "$hex/$theme accentOn on accent = $onAccent"
                if (textOnContainer < ScannerPalette.MIN_TEXT_CONTRAST) {
                    failures += "$hex/$theme accentText on container = $textOnContainer"
                }
                // Also legible on the plain sheet surface of that theme.
                val surface = if (isDark) argb("#1B1F26") else argb("#F7F8FB")
                val textOnSurface = ScannerPalette.contrastRatio(p.accentTextArgb, surface)
                if (textOnSurface < ScannerPalette.MIN_TEXT_CONTRAST) {
                    failures += "$hex/$theme accentText on surface = $textOnSurface"
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun palette_textToneKeepsHueAndIdentityFillStays() {
        val light = ScannerPalette.derive("#00AA00", isDark = false)
        // The fill is the station's identity color; only the text role moves.
        assertEquals(light.accentHex, ScannerPalette.derive("#00AA00", isDark = false).accentHex)
        val fill = argb(light.accentHex)
        val text = light.accentTextArgb
        // Still green: green channel dominates red and blue.
        val g = (text shr 8) and 0xFF
        assertTrue(g > (text shr 16 and 0xFF) && g > (text and 0xFF))
        assertTrue(ScannerPalette.relativeLuminance(text) <= ScannerPalette.relativeLuminance(fill))
    }

    @Test
    fun palette_pickOnColorPicksTheHigherContrastInk() {
        // Light mint fill takes dark ink; deep blue takes white.
        assertTrue(ScannerPalette.relativeLuminance(ScannerPalette.pickOnColor(argb("#A7F3D0"))) < 0.05)
        assertEquals(-0x1, ScannerPalette.pickOnColor(argb("#1A237E")))
        // A mid-tone where neither white nor the dark ink reaches 4.5:1 still gets an AA ink.
        val mid = argb("#7F7499")
        assertTrue(ScannerPalette.contrastRatio(ScannerPalette.pickOnColor(mid), mid) >= ScannerPalette.MIN_TEXT_CONTRAST)
    }

    // ---- Import naming + payload ----

    @Test
    fun uniqueStationName_addsTheFirstFreeNumber() {
        assertEquals("Morning", StationPortabilityManager.uniqueStationName("Morning", listOf("Evening")))
        assertEquals("Morning (2)", StationPortabilityManager.uniqueStationName("Morning", listOf("morning ")))
        assertEquals(
            "Morning (3)",
            StationPortabilityManager.uniqueStationName("Morning", listOf("Morning", "Morning (2)"))
        )
        assertEquals(
            "Morning (3)",
            StationPortabilityManager.uniqueStationName("Morning (2)", listOf("Morning", "Morning (2)"))
        )
        assertEquals("  Trim  ".trim(), StationPortabilityManager.uniqueStationName("  Trim  ", emptyList()))
    }

    @Test
    fun toStationEntities_renamesADuplicateImport() {
        val payload = HushStationSharePayload(name = "Commute")
        val (station, _) = StationPortabilityManager.toStationEntities(
            payload = payload,
            resolvedOriginsInOrder = emptyList(),
            sortOrder = 0,
            existingStationNames = listOf("Commute", "Commute (2)")
        )
        assertEquals("Commute (3)", station.name)

        val (unnamed, _) = StationPortabilityManager.toStationEntities(
            payload = HushStationSharePayload(name = " "),
            resolvedOriginsInOrder = emptyList(),
            sortOrder = 0,
            fallbackName = "Importierter Sender"
        )
        assertEquals("Importierter Sender", unnamed.name)
    }

    @Test
    fun sharePayload_roundTripsDownloadedOnlyAndKeepOfflineCount() {
        for (keep in listOf(null, 0, 3, 5, 10)) {
            val payload = HushStationSharePayload(name = "Offline", downloadedOnly = true, keepOfflineCount = keep)
            val decoded = StationPortabilityManager.decodePayload(
                StationPortabilityManager.WEB_SHARE_PREFIX + StationPortabilityManager.encodeUrlFragment(payload)
            )
            assertNotNull(decoded)
            assertTrue(decoded!!.downloadedOnly)
            assertEquals(keep, decoded.keepOfflineCount)
            val (station, _) = StationPortabilityManager.toStationEntities(decoded, emptyList(), 0)
            assertTrue(station.downloadedOnly)
            assertEquals(keep, station.keepOfflineCount)
        }
    }

    @Test
    fun sharePayload_olderJsonWithoutTheNewKeysUsesSafeDefaults() {
        val old = """{"format":"hushstation","version":1,"name":"Old link","fallback":"STOP"}"""
        val decoded = StationPortabilityManager.decodePayload(old)
        assertNotNull(decoded)
        assertFalse(decoded!!.downloadedOnly)
        assertEquals(HushStationSharePayload.DEFAULT_KEEP_OFFLINE_COUNT, decoded.keepOfflineCount)
        val (station, _) = StationPortabilityManager.toStationEntities(decoded, emptyList(), 0)
        assertFalse(station.downloadedOnly)
        assertEquals(5, station.keepOfflineCount)
        assertEquals(StationFallback.STOP.dbValue, station.fallback)

        // Too many hours are clamped, zero is only the next episode and a negative number is off.
        val big = StationPortabilityManager.decodePayload(
            """{"name":"Big","keep_offline_count":99,"downloaded_only":true}"""
        )!!
        assertEquals(10, StationPortabilityManager.toStationEntities(big, emptyList(), 0).first.keepOfflineCount)
        val zero = StationPortabilityManager.decodePayload("""{"name":"Zero","keep_offline_count":0}""")!!
        assertEquals(StationModel.NEXT_EPISODE, StationPortabilityManager.toStationEntities(zero, emptyList(), 0).first.keepOfflineCount)
        val negative = StationPortabilityManager.decodePayload("""{"name":"Negative","keep_offline_count":-1}""")!!
        assertNull(StationPortabilityManager.toStationEntities(negative, emptyList(), 0).first.keepOfflineCount)
    }

    // ---- Family Carpool never includes explicit shows ----

    private fun pod(origin: String, categoriesJson: String = "", explicit: Boolean = false) = PodcastModel(
        origin = origin,
        link = "https://example.com/$origin",
        title = origin,
        description = "",
        author = "Host",
        imageUrl = "",
        imageSeedColor = 0,
        languageCode = "en",
        fileSize = 0L,
        feedUrl = origin,
        itunesType = "",
        categoriesJson = categoriesJson,
        explicit = explicit
    )

    private val familyCarpool get() = StationSelectionEngine.STARTER_TEMPLATES.first { it.id == "family_carpool" }

    @Test
    fun familyCarpool_buildsWithNoShowsWhenEveryShowIsExplicit() {
        val pods = listOf(
            pod("https://a.example/feed", categoriesJson = "[\"Kids & Family\"]", explicit = true),
            pod("https://b.example/feed", explicit = true)
        )
        val (_, shows) = familyCarpool.build(pods, emptyMap(), 0)
        assertTrue(shows.isEmpty())
    }

    @Test
    fun familyCarpool_keepsCleanKidsShowsAndDropsExplicitOnes() {
        val pods = listOf(
            pod("https://kids-clean.example/feed", categoriesJson = "[\"Kids & Family\"]"),
            pod("https://kids-explicit.example/feed", categoriesJson = "[\"Kids & Family\"]", explicit = true),
            pod("https://news.example/feed", categoriesJson = "[\"News\"]")
        )
        val (_, shows) = familyCarpool.build(pods, emptyMap(), 0)
        assertEquals(listOf("https://kids-clean.example/feed"), shows.map { it.origin })

        // No kids shows at all: any clean show, never an explicit one.
        val noKids = listOf(
            pod("https://clean.example/feed"),
            pod("https://explicit.example/feed", explicit = true)
        )
        assertEquals(
            listOf("https://clean.example/feed"),
            familyCarpool.build(noKids, emptyMap(), 0).second.map { it.origin }
        )
    }
}
