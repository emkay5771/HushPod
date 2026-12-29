package app.hushpod.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

data class AppIconOption(
    val id: String,
    val snakeId: String,
    val aliasName: String,
    val name: String,
    val isPro: Boolean,
    val bgColorHex: Long,
    val bgGradientEndHex: Long? = null,
    val micColorHex: Long,
    val waveInnerHex: Long,
    val waveOuterHex: Long,
    val cutColorHex: Long,
    val themeSeedColorHex: Long,
    val isPlusClassic: Boolean = false
)

object AppIconCatalog {
    val DEFAULT_ID = "teal-dark"

    val all: List<AppIconOption> = listOf(
        AppIconOption(
            id = "teal-dark",
            snakeId = "teal_dark",
            aliasName = ".Default",
            name = "Deep Teal & Mint",
            isPro = false,
            bgColorHex = 0xFF0B2B26,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFF99F6E4,
            waveOuterHex = 0xFF2DD4BF,
            cutColorHex = 0xFF0B2B26,
            themeSeedColorHex = 0xFF0F766E
        ),
        AppIconOption(
            id = "mint-light",
            snakeId = "mint_light",
            aliasName = ".IconMintLight",
            name = "Soft Mint (Light)",
            isPro = false,
            bgColorHex = 0xFFDFF7F2,
            micColorHex = 0xFF09332D,
            waveInnerHex = 0xFF0F766E,
            waveOuterHex = 0xFF5EEAD4,
            cutColorHex = 0xFFDFF7F2,
            themeSeedColorHex = 0xFF14B8A6
        ),
        AppIconOption(
            id = "obsidian-gold",
            snakeId = "obsidian_gold",
            aliasName = ".IconObsidianGold",
            name = "Obsidian & Gold",
            isPro = true,
            bgColorHex = 0xFF081816,
            micColorHex = 0xFFFEF3C7,
            waveInnerHex = 0xFF5EEAD4,
            waveOuterHex = 0xFFFCD34D,
            cutColorHex = 0xFF081816,
            themeSeedColorHex = 0xFFD97706
        ),
        AppIconOption(
            id = "plus-classic",
            snakeId = "plus_classic",
            aliasName = ".IconPlusClassic",
            name = "HushPod⁺ Classic",
            isPro = true,
            bgColorHex = 0xFF0B2B26,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFF99F6E4,
            waveOuterHex = 0xFF2DD4BF,
            cutColorHex = 0xFF0B2B26,
            themeSeedColorHex = 0xFF0F766E,
            isPlusClassic = true
        ),
        AppIconOption(
            id = "sage-light",
            snakeId = "sage_light",
            aliasName = ".IconSageLight",
            name = "Eucalyptus Sage (Light)",
            isPro = true,
            bgColorHex = 0xFFE6F0E8,
            micColorHex = 0xFF183524,
            waveInnerHex = 0xFF2E6F4E,
            waveOuterHex = 0xFF7DB896,
            cutColorHex = 0xFFE6F0E8,
            themeSeedColorHex = 0xFF2E6F4E
        ),
        AppIconOption(
            id = "sage-dark",
            snakeId = "sage_dark",
            aliasName = ".IconSageDark",
            name = "Forest Sage (Dark)",
            isPro = true,
            bgColorHex = 0xFF12241B,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFB7E4C7,
            waveOuterHex = 0xFF52B788,
            cutColorHex = 0xFF12241B,
            themeSeedColorHex = 0xFF40916C
        ),
        AppIconOption(
            id = "slate-seafoam",
            snakeId = "slate_seafoam",
            aliasName = ".IconSlateSeafoam",
            name = "Charcoal Teal & Seafoam",
            isPro = true,
            bgColorHex = 0xFF1A2628,
            micColorHex = 0xFFF4FBF9,
            waveInnerHex = 0xFFA7F3D0,
            waveOuterHex = 0xFF5EEAD4,
            cutColorHex = 0xFF1A2628,
            themeSeedColorHex = 0xFF2A9D8F
        ),
        AppIconOption(
            id = "indigo-dark",
            snakeId = "indigo_dark",
            aliasName = ".IconIndigoDark",
            name = "Deep Indigo & Lavender",
            isPro = true,
            bgColorHex = 0xFF1E1052,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFD8CCFF,
            waveOuterHex = 0xFF8B5CF6,
            cutColorHex = 0xFF1E1052,
            themeSeedColorHex = 0xFF6D28D9
        ),
        AppIconOption(
            id = "royal-grad",
            snakeId = "royal_grad",
            aliasName = ".IconRoyalGrad",
            name = "Royal Violet Gradient",
            isPro = true,
            bgColorHex = 0xFF24115C,
            bgGradientEndHex = 0xFF6D28D9,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFE9D5FF,
            waveOuterHex = 0xFFA78BFA,
            cutColorHex = 0xFF4A1D96,
            themeSeedColorHex = 0xFF7C3AED
        ),
        AppIconOption(
            id = "lavender-light",
            snakeId = "lavender_light",
            aliasName = ".IconLavenderLight",
            name = "Pixel Lavender (Light)",
            isPro = true,
            bgColorHex = 0xFFEAE4FF,
            micColorHex = 0xFF2E1065,
            waveInnerHex = 0xFF6D28D9,
            waveOuterHex = 0xFFB79CFF,
            cutColorHex = 0xFFEAE4FF,
            themeSeedColorHex = 0xFF8B5CF6
        ),
        AppIconOption(
            id = "periwinkle-dark",
            snakeId = "periwinkle_dark",
            aliasName = ".IconPeriwinkleDark",
            name = "M3E Periwinkle Slate",
            isPro = true,
            bgColorHex = 0xFF243154,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFDCE3FA,
            waveOuterHex = 0xFF8EA4E2,
            cutColorHex = 0xFF243154,
            themeSeedColorHex = 0xFF42568A
        ),
        AppIconOption(
            id = "periwinkle-light",
            snakeId = "periwinkle_light",
            aliasName = ".IconPeriwinkleLight",
            name = "Soft Periwinkle (Light)",
            isPro = true,
            bgColorHex = 0xFFDCE3FA,
            micColorHex = 0xFF15244A,
            waveInnerHex = 0xFF42568A,
            waveOuterHex = 0xFF8EA4E2,
            cutColorHex = 0xFFDCE3FA,
            themeSeedColorHex = 0xFF5B73B8
        ),
        AppIconOption(
            id = "plum-dark",
            snakeId = "plum_dark",
            aliasName = ".IconPlumDark",
            name = "Midnight Plum & Lilac",
            isPro = true,
            bgColorHex = 0xFF261033,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFF5D0FE,
            waveOuterHex = 0xFFC084FC,
            cutColorHex = 0xFF261033,
            themeSeedColorHex = 0xFF9333EA
        ),
        AppIconOption(
            id = "terracotta-dark",
            snakeId = "terracotta_dark",
            aliasName = ".IconTerracottaDark",
            name = "Deep Terracotta & Peach",
            isPro = true,
            bgColorHex = 0xFF3B1612,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFFFD6C9,
            waveOuterHex = 0xFFFB923C,
            cutColorHex = 0xFF3B1612,
            themeSeedColorHex = 0xFFEA580C
        ),
        AppIconOption(
            id = "coral-light",
            snakeId = "coral_light",
            aliasName = ".IconCoralLight",
            name = "Soft Coral (Light)",
            isPro = true,
            bgColorHex = 0xFFFFE8E0,
            micColorHex = 0xFF4A140B,
            waveInnerHex = 0xFFC2410C,
            waveOuterHex = 0xFFFB923C,
            cutColorHex = 0xFFFFE8E0,
            themeSeedColorHex = 0xFFF97316
        ),
        AppIconOption(
            id = "ocean-cyan",
            snakeId = "ocean_cyan",
            aliasName = ".IconOceanCyan",
            name = "Deep Ocean Cyan",
            isPro = true,
            bgColorHex = 0xFF0B2536,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFBAE6FD,
            waveOuterHex = 0xFF38BDF8,
            cutColorHex = 0xFF0B2536,
            themeSeedColorHex = 0xFF0284C7
        ),
        AppIconOption(
            id = "charcoal-amber",
            snakeId = "charcoal_amber",
            aliasName = ".IconCharcoalAmber",
            name = "Charcoal & Warm Amber",
            isPro = true,
            bgColorHex = 0xFF1B1B1F,
            micColorHex = 0xFFFFFFFF,
            waveInnerHex = 0xFFFDE68A,
            waveOuterHex = 0xFFF59E0B,
            cutColorHex = 0xFF1B1B1F,
            themeSeedColorHex = 0xFFD97706
        )
    )

    val defaultIcon: AppIconOption get() = all.first()

    fun findById(id: String): AppIconOption = all.firstOrNull { it.id == id } ?: defaultIcon
}

object AppIconManager {
    private const val NAMESPACE = "app.hushpod"

    /** The icon picked since the app started; Icon colors follow it right away. */
    private var picked by mutableStateOf<AppIconOption?>(null)

    /** The icon found at the first look, so drawing doesn't ask Android about every icon again. */
    @Volatile
    private var found: AppIconOption? = null

    fun knownIcon(context: Context): AppIconOption =
        picked ?: found ?: currentIcon(context).also { found = it }

    fun currentIcon(context: Context): AppIconOption {
        val pm = context.packageManager
        val pkg = context.packageName
        for (option in AppIconCatalog.all) {
            val component = ComponentName(pkg, "$NAMESPACE${option.aliasName}")
            val state = runCatching { pm.getComponentEnabledSetting(component) }.getOrDefault(
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            )
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                return option
            }
        }
        return AppIconCatalog.defaultIcon
    }

    fun applyIcon(context: Context, selected: AppIconOption) {
        picked = selected
        val pm = context.packageManager
        val pkg = context.packageName
        // Enable the target alias first so the launcher never sees zero enabled launcher aliases.
        pm.setComponentEnabledSetting(
            ComponentName(pkg, "$NAMESPACE${selected.aliasName}"),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        for (option in AppIconCatalog.all) {
            if (option.id == selected.id) continue
            pm.setComponentEnabledSetting(
                ComponentName(pkg, "$NAMESPACE${option.aliasName}"),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}

/** The current app icon; recomposes when the user picks another one. */
@Composable
fun rememberCurrentAppIcon(): AppIconOption = AppIconManager.knownIcon(LocalContext.current)
