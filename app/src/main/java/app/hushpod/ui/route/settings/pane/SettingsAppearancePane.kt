package app.hushpod.ui.route.settings.pane

import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hushpod.AppContrast
import app.hushpod.AppThemeMode
import app.hushpod.R
import app.hushpod.billing.PaywallSheet
import app.hushpod.ui.component.plus.PlusCornerBadge
import app.hushpod.ui.component.plus.PlusDivider
import app.hushpod.ui.component.plus.PlusRowDivider
import app.hushpod.ui.component.settings.SegmentedButtonLabel
import app.hushpod.ui.component.settings.SettingsGroupSurface
import app.hushpod.ui.component.settings.SettingsListItem
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.route.settings.SettingsPaneKey
import app.hushpod.ui.theme.AppIconCatalog
import app.hushpod.ui.theme.AppIconManager
import app.hushpod.ui.theme.AppIconOption
import app.hushpod.ui.theme.AppLook
import app.hushpod.ui.theme.BuiltInTheme
import app.hushpod.ui.theme.LocalDarkTheme
import app.hushpod.ui.theme.LookState
import app.hushpod.ui.theme.needsPlus
import app.hushpod.ui.theme.rememberCurrentAppIcon
import app.hushpod.ui.theme.rememberLookScheme
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

enum class AppearanceSettingsSection { HUB, CUSTOMIZE }

@kotlinx.parcelize.Parcelize
@Serializable
data class SettingsAppearanceKey(
    val section: AppearanceSettingsSection = AppearanceSettingsSection.HUB
) : SettingsPaneKey()

@Composable
fun SettingsAppearancePane(
    section: AppearanceSettingsSection = AppearanceSettingsSection.HUB,
    navigationIcon: @Composable () -> Unit,
    onNavigate: (SettingsPaneKey) -> Unit = {}
) {
    when (section) {
        AppearanceSettingsSection.HUB -> AppearanceHub(
            navigationIcon = navigationIcon,
            onCustomize = { onNavigate(SettingsAppearanceKey(AppearanceSettingsSection.CUSTOMIZE)) }
        )
        AppearanceSettingsSection.CUSTOMIZE -> CustomizeThemePane(navigationIcon = navigationIcon)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceHub(
    navigationIcon: @Composable () -> Unit,
    onCustomize: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val appearance = LocalSettingsRepository.current.appearance

    val themeMode by appearance.themeMode.collectAsState(AppThemeMode.AUTO)
    val lookState by appearance.lookState.collectAsState(null)
    val contrast by appearance.contrast.collectAsState(AppContrast.STANDARD)
    val artworkColors by appearance.enableArtworkColors.collectAsState(true)
    val blurBackground by appearance.playerBlurBackground.collectAsState(false)
    val blurSheets by appearance.playerBlurSheets.collectAsState(true)
    val blurAvailable = rememberCrossWindowBlurEnabled()

    val context = LocalContext.current
    val resources = LocalResources.current
    val isDark = LocalDarkTheme.current
    val listState = rememberLazyListState()
    val plus = rememberPlusAccess()
    val currentIcon = rememberCurrentAppIcon()
    var showPaywallSheet by remember { mutableStateOf(false) }
    var pendingIconChange by remember { mutableStateOf<AppIconOption?>(null) }
    val messages = rememberPageMessages { showPaywallSheet = true }
    // A Plus theme the user tapped without a plan: only the preview shows it, nothing is saved.
    var trial by remember { mutableStateOf<AppLook?>(null) }

    fun endTrial() {
        trial = null
        messages.clear()
    }

    fun pick(look: AppLook, name: String) {
        val inUse = lookState?.look ?: return
        endTrial()
        if (plus.isLocked(look, inUse)) {
            trial = look
            messages.showPlus(resources.getString(R.string.plus_preview, name), preview = true)
            scope.launch { listState.animateScrollToItem(0) }
        } else if (look != inUse) {
            scope.launch { appearance.changeLook { it.pick(look) } }
        }
    }

    fun customize() {
        endTrial()
        onCustomize()
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = navigationIcon,
                title = { Text(stringResource(R.string.route_settings_appearance)) }
            )
        },
        snackbarHost = { PageMessagesHost(messages) }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            settingsGroup(key = "preview", spaceAbove = 0.dp) {
                row { pos ->
                    SettingsGroupSurface(position = pos) {
                        val shown = trial
                        if (shown == null) {
                            HomeThemePreview(Modifier.fillMaxWidth())
                        } else {
                            MaterialTheme(colorScheme = rememberLookScheme(shown, isDark, contrast)) {
                                HomeThemePreview(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }

            item(key = "mode") {
                ThemeModeButtons(
                    selected = themeMode,
                    onSelect = { mode -> scope.launch { appearance.setThemeMode(mode) } },
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            settingsGroup(
                header = resources.getString(R.string.appearance_theme),
                description = resources.getString(R.string.appearance_theme_desc),
                key = "theme"
            ) {
                row { pos ->
                    SettingsGroupSurface(
                        position = pos,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        lookState?.let { state ->
                            ThemeTiles(
                                state = state,
                                contrast = contrast,
                                darkSides = when (themeMode) {
                                    AppThemeMode.AUTO -> listOf(false, true)
                                    AppThemeMode.LIGHT -> listOf(false)
                                    AppThemeMode.DARK -> listOf(true)
                                },
                                plus = plus,
                                onPick = ::pick,
                                onCustomize = ::customize
                            )
                        }
                    }
                }
                row { pos ->
                    SettingsListItem(
                        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        label = stringResource(R.string.appearance_customize),
                        description = stringResource(R.string.appearance_customize_desc),
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
                        },
                        index = pos.index,
                        count = pos.count,
                        onClick = ::customize
                    )
                }
            }

            settingsGroup(header = resources.getString(R.string.appearance_app_icon_section), key = "app_icon") {
                row { pos ->
                    SettingsGroupSurface(position = pos) {
                        AppIconRow(
                            current = currentIcon,
                            plus = plus,
                            onPick = { icon, locked ->
                                endTrial()
                                if (locked) {
                                    messages.showPlus(resources.getString(R.string.plus_needed_for, icon.name))
                                } else {
                                    pendingIconChange = icon
                                }
                            }
                        )
                    }
                }
            }

            settingsGroup(header = resources.getString(R.string.player_look), key = "player") {
                row { pos ->
                    SettingsSwitchListItem(
                        checked = artworkColors,
                        onCheckedChange = { checked -> scope.launch { appearance.setEnableArtworkColors(checked) } },
                        icon = { Icon(Icons.Rounded.Colorize, contentDescription = null) },
                        label = stringResource(R.string.player_artwork_colors),
                        description = stringResource(R.string.player_artwork_colors_desc),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        checked = blurBackground,
                        onCheckedChange = { checked -> scope.launch { appearance.setPlayerBlurBackground(checked) } },
                        icon = { Icon(Icons.Rounded.BlurOn, contentDescription = null) },
                        label = stringResource(R.string.player_blur_background),
                        description = stringResource(R.string.player_blur_background_desc),
                        index = pos.index,
                        count = pos.count
                    )
                }
                row { pos ->
                    SettingsSwitchListItem(
                        checked = blurSheets,
                        onCheckedChange = { checked -> scope.launch { appearance.setPlayerBlurSheets(checked) } },
                        icon = { Icon(Icons.Rounded.Layers, contentDescription = null) },
                        label = stringResource(R.string.player_blur_sheets),
                        description = if (blurAvailable) {
                            stringResource(R.string.player_blur_sheets_desc)
                        } else {
                            stringResource(R.string.player_blur_unavailable)
                        },
                        enabled = blurAvailable,
                        index = pos.index,
                        count = pos.count
                    )
                }
            }
        }
    }

    pendingIconChange?.let { targetIcon ->
        AlertDialog(
            onDismissRequest = { pendingIconChange = null },
            title = { Text(stringResource(R.string.appearance_app_icon_change_title)) },
            text = { Text(stringResource(R.string.appearance_app_icon_change_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingIconChange = null
                        AppIconManager.applyIcon(context, targetIcon)
                    }
                ) {
                    Text(stringResource(R.string.appearance_app_icon_change_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingIconChange = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    if (plus.offered) {
        PaywallSheet(
            visible = showPaywallSheet,
            onDismiss = { showPaywallSheet = false }
        )
    }
}

/* ---------------------------------------------------------------------------------------------
 * Themes
 * ------------------------------------------------------------------------------------------- */

/** The free themes, the Plus themes, the user's own, and Custom last. */
@Composable
private fun ThemeTiles(
    state: LookState,
    contrast: AppContrast,
    darkSides: List<Boolean>,
    plus: PlusAccess,
    onPick: (AppLook, String) -> Unit,
    onCustomize: () -> Unit
) {
    @Composable
    fun Tile(name: String, look: AppLook, selected: Boolean, own: Boolean, modifier: Modifier) {
        ThemeTile(
            name = name,
            look = look,
            contrast = contrast,
            darkSides = darkSides,
            selected = selected,
            locked = !selected && plus.isLocked(look, state.look),
            // Tapping your own theme again opens it for changes.
            onClick = { if (selected && own) onCustomize() else onPick(look, name) },
            modifier = modifier
        )
    }

    fun builtIn(themes: List<BuiltInTheme>): List<@Composable (Modifier) -> Unit> = themes.map { theme ->
        { modifier -> Tile(stringResource(theme.nameRes), theme.look, state.builtIn == theme, own = false, modifier) }
    }

    val saved: List<@Composable (Modifier) -> Unit> = state.savedThemes.map { theme ->
        { modifier -> Tile(theme.name, theme.look, state.savedTheme?.id == theme.id, own = true, modifier) }
    }
    val custom: @Composable (Modifier) -> Unit = { modifier ->
        val name = stringResource(R.string.look_color_custom)
        val mix = state.mix
        if (mix != null) {
            Tile(name, mix.look, state.isCustom, own = true, modifier)
        } else {
            ThemeTile(
                name = name,
                look = null,
                contrast = contrast,
                darkSides = darkSides,
                selected = false,
                locked = plus.locked,
                onClick = onCustomize,
                modifier = modifier
            )
        }
    }
    val (free, withPlus) = remember {
        BuiltInTheme.entries.partition { !it.look.needsPlus(AppLook(), plusOffered = true, hasPlus = false) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Without saved themes, Custom simply follows the last theme.
        val afterThemes = if (saved.isEmpty()) listOf(custom) else emptyList()
        if (plus.offered) {
            TileGrid(THEMES_PER_ROW, builtIn(free))
            PlusDivider(unlocked = plus.hasPlus, modifier = Modifier.padding(horizontal = 4.dp))
            TileGrid(THEMES_PER_ROW, builtIn(withPlus) + afterThemes)
        } else {
            TileGrid(THEMES_PER_ROW, builtIn(free + withPlus) + afterThemes)
        }
        if (saved.isNotEmpty()) {
            Text(
                text = stringResource(R.string.appearance_your_themes),
                modifier = Modifier
                    .padding(start = 4.dp, top = 4.dp)
                    .semantics { heading() },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TileGrid(THEMES_PER_ROW, saved + custom)
        }
    }
}

/* ---------------------------------------------------------------------------------------------
 * Mode
 * ------------------------------------------------------------------------------------------- */

private class ThemeModeOption(
    val mode: AppThemeMode,
    @param:StringRes val label: Int,
    @param:StringRes val shortLabel: Int,
    val icon: ImageVector
)

private val ThemeModeOptions = listOf(
    ThemeModeOption(AppThemeMode.AUTO, R.string.appearance_mode_automatic, R.string.appearance_mode_automatic_short, Icons.Rounded.BrightnessAuto),
    ThemeModeOption(AppThemeMode.LIGHT, R.string.appearance_mode_light, R.string.appearance_mode_light, Icons.Rounded.LightMode),
    ThemeModeOption(AppThemeMode.DARK, R.string.appearance_mode_dark, R.string.appearance_mode_dark, Icons.Rounded.DarkMode)
)

/**
 * Which theme-mode labels fit one connected toggle button: (useShortLabels, showIcons).
 * The button's content is its horizontal padding (10 dp each side), then the icon (18 dp) and its
 * spacing (8 dp) when shown, then the label.
 */
internal fun themeModeLabelChoice(segmentWidth: Dp, fullLabelWidth: Dp, shortLabelWidth: Dp): Pair<Boolean, Boolean> {
    val padding = 20.dp
    val iconRoom = 26.dp
    return when {
        fullLabelWidth + iconRoom + padding <= segmentWidth -> false to true
        shortLabelWidth + iconRoom + padding <= segmentWidth -> true to true
        else -> true to false
    }
}

/**
 * Automatic / Light / Dark.  On narrow screens or with large fonts the labels would be clipped,
 * so this measures them first: full labels with icons when they fit, then "Auto" with icons, then
 * "Auto" without icons.  Measured for the connected toggle buttons this row uses (their padding,
 * the icon and its spacing, and the gaps between buttons); see [themeModeLabelChoice].
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeModeButtons(
    selected: AppThemeMode,
    onSelect: (AppThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val labelStyle = MaterialTheme.typography.labelLarge
        val density = LocalDensity.current
        val gaps = androidx.compose.material3.ButtonGroupDefaults.ConnectedSpaceBetween * (ThemeModeOptions.size - 1)
        val segmentWidth = (maxWidth - gaps) / ThemeModeOptions.size
        val fullLabels = ThemeModeOptions.map { stringResource(it.label) }
        val shortLabels = ThemeModeOptions.map { stringResource(it.shortLabel) }
        val (useShortLabels, showIcons) = remember(segmentWidth, labelStyle, density, fullLabels, shortLabels) {
            fun widest(labels: List<String>): Dp = with(density) {
                labels.maxOf { measurer.measure(it, labelStyle, maxLines = 1).size.width }.toDp()
            }
            themeModeLabelChoice(
                segmentWidth = segmentWidth,
                fullLabelWidth = widest(fullLabels),
                shortLabelWidth = widest(shortLabels)
            )
        }
        app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
            options = ThemeModeOptions,
            selected = ThemeModeOptions.first { it.mode == selected },
            onSelect = { onSelect(it.mode) }
        ) { option ->
            if (showIcons) {
                Icon(
                    imageVector = option.icon,
                    contentDescription = null,
                    modifier = Modifier.size(androidx.compose.material3.ButtonDefaults.IconSize)
                )
                Spacer(Modifier.size(androidx.compose.material3.ButtonDefaults.IconSpacing))
            }
            // The icon is laid out beside the label here (not reserved inside it, as a segmented
            // button does), so the label must not reserve icon room a second time.
            SegmentedButtonLabel(
                text = stringResource(if (useShortLabels) option.shortLabel else option.label),
                hasIcon = false
            )
        }
    }
}

/* ---------------------------------------------------------------------------------------------
 * App icon
 * ------------------------------------------------------------------------------------------- */

@Composable
private fun AppIconRow(
    current: AppIconOption,
    plus: PlusAccess,
    onPick: (icon: AppIconOption, locked: Boolean) -> Unit
) {
    val (plusIcons, freeIcons) = remember { AppIconCatalog.all.partition { it.isPro } }

    @Composable
    fun Card(icon: AppIconOption) {
        val selected = icon.id == current.id
        val locked = icon.isPro && plus.locked && !selected
        AppIconPreviewCard(
            icon = icon,
            selected = selected,
            locked = locked,
            onClick = { if (!selected) onPick(icon, locked) }
        )
    }

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(4.dp)
    ) {
        items(freeIcons, key = { it.id }) { Card(it) }
        // Without Plus on offer there are only the free icons.
        if (plus.offered) {
            item(key = "plus_divider") { PlusRowDivider(unlocked = plus.hasPlus) }
            items(plusIcons, key = { it.id }) { Card(it) }
        }
    }
}

@Composable
private fun AppIconPreviewCard(
    icon: AppIconOption,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit
) {
    Box {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            color = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            border = if (selected) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
            modifier = Modifier.width(88.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    AppIconCanvas(icon = icon, modifier = Modifier.fillMaxSize())
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp)
                                .size(16.dp)
                                .background(MaterialTheme.colorScheme.surface, CircleShape)
                        )
                    }
                }
                Text(
                    text = icon.name,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
        if (locked) {
            PlusCornerBadge(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            )
        }
    }
}

@Composable
private fun AppIconCanvas(
    icon: AppIconOption,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 72f
        val sy = size.height / 72f
        val s = minOf(sx, sy)
        val ox = -18f * s
        val oy = -18f * s

        val bgBrush = if (icon.bgGradientEndHex != null) {
            Brush.linearGradient(
                colors = listOf(Color(icon.bgColorHex), Color(icon.bgGradientEndHex)),
                start = Offset(0f, size.height),
                end = Offset(size.width, 0f)
            )
        } else {
            Brush.linearGradient(
                colors = listOf(Color(icon.bgColorHex), Color(icon.bgColorHex))
            )
        }
        drawRect(brush = bgBrush)

        val cx = ox + 54f * s
        val cy = oy + 54f * s

        // Concentric broadcast arcs: r=22 and r=31 (right arcs taller on HushPod+ Classic)
        drawArc(
            color = Color(icon.waveInnerHex),
            startAngle = 144f,
            sweepAngle = 72f,
            useCenter = false,
            topLeft = Offset(cx - 22f * s, cy - 22f * s),
            size = Size(44f * s, 44f * s),
            style = Stroke(width = 4.8f * s, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color(icon.waveInnerHex),
            startAngle = if (icon.isPlusClassic) -20f else -36f,
            sweepAngle = if (icon.isPlusClassic) 56f else 72f,
            useCenter = false,
            topLeft = Offset(cx - 22f * s, cy - 22f * s),
            size = Size(44f * s, 44f * s),
            style = Stroke(width = 4.8f * s, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color(icon.waveOuterHex),
            startAngle = 140f,
            sweepAngle = 80f,
            useCenter = false,
            topLeft = Offset(cx - 31f * s, cy - 31f * s),
            size = Size(62f * s, 62f * s),
            style = Stroke(width = 4.4f * s, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color(icon.waveOuterHex),
            startAngle = if (icon.isPlusClassic) -20f else -40f,
            sweepAngle = if (icon.isPlusClassic) 60f else 80f,
            useCenter = false,
            topLeft = Offset(cx - 31f * s, cy - 31f * s),
            size = Size(62f * s, 62f * s),
            style = Stroke(width = 4.4f * s, cap = StrokeCap.Round)
        )

        // Minimalist geometric mic capsule
        drawRoundRect(
            color = Color(icon.micColorHex),
            topLeft = Offset(ox + 47f * s, oy + 36f * s),
            size = Size(14f * s, 25f * s),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(7f * s, 7f * s)
        )
        // Mic cradle arc
        drawArc(
            color = Color(icon.micColorHex),
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(ox + 40.5f * s, oy + 42f * s),
            size = Size(27f * s, 27f * s),
            style = Stroke(width = 5f * s, cap = StrokeCap.Round)
        )
        // Full negative-space hush cut
        drawLine(
            color = Color(icon.cutColorHex),
            start = Offset(ox + 40.5f * s, oy + 68.5f * s),
            end = Offset(ox + 67.5f * s, oy + 41.5f * s),
            strokeWidth = 6.4f * s,
            cap = StrokeCap.Round
        )
        if (icon.isPlusClassic) {
            val px = ox + 71.5f * s
            val py = oy + 34.5f * s
            val arm = 6.8f * s
            drawLine(
                color = Color(0xFFFCD34D),
                start = Offset(px - arm, py),
                end = Offset(px + arm, py),
                strokeWidth = 4.8f * s,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color(0xFFFCD34D),
                start = Offset(px, py - arm),
                end = Offset(px, py + arm),
                strokeWidth = 4.8f * s,
                cap = StrokeCap.Round
            )
        }
    }
}

/* ---------------------------------------------------------------------------------------------
 * Blur availability
 * ------------------------------------------------------------------------------------------- */

/**
 * Whether the system currently allows cross-window blur.  Some devices turn it off, and battery
 * saver does too, so this listens for changes while the screen is shown.
 */
@Composable
private fun rememberCrossWindowBlurEnabled(): Boolean {
    val context = LocalContext.current
    val windowManager = remember(context) { context.getSystemService(WindowManager::class.java) }
    var enabled by remember(windowManager) { mutableStateOf(windowManager?.isCrossWindowBlurEnabled ?: false) }
    DisposableEffect(windowManager) {
        val wm = windowManager ?: return@DisposableEffect onDispose { }
        val listener = java.util.function.Consumer<Boolean> { enabled = it }
        wm.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        onDispose { wm.removeCrossWindowBlurEnabledListener(listener) }
    }
    return enabled
}
