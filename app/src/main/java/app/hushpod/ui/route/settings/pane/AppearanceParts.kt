package app.hushpod.ui.route.settings.pane

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.AppColorPalette
import app.hushpod.AppContrast
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import app.hushpod.R
import app.hushpod.billing.HushCastBillingGraph
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.ui.component.PodiumSnackbarHost
import app.hushpod.ui.component.plus.PlusCornerBadge
import app.hushpod.ui.component.plus.plusActionRes
import app.hushpod.ui.component.plus.plusMessage
import app.hushpod.ui.theme.AppLook
import app.hushpod.ui.theme.LookColor
import app.hushpod.ui.theme.needsPlus
import app.hushpod.ui.theme.rememberLookScheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/* Shared by Appearance and its Customize page. */

/** Whether this build has things that only come with Plus, and whether the user has it. */
internal data class PlusAccess(val offered: Boolean, val hasPlus: Boolean) {
    val locked: Boolean get() = offered && !hasPlus

    fun isLocked(look: AppLook, inUse: AppLook): Boolean = look.needsPlus(inUse, offered, hasPlus)
}

@Composable
internal fun rememberPlusAccess(): PlusAccess {
    val context = LocalContext.current
    val sold = HushCastCloudFeature.enabled
    val repository = remember(context, sold) {
        if (sold) HushCastBillingGraph.entitlementRepository(context) else null
    }
    val entitlement = repository?.entitlementState?.collectAsStateWithLifecycle()?.value
    return PlusAccess(offered = HushCastCloudFeature.locksExtras, hasPlus = entitlement?.hasPlan == true)
}

/** The page's snackbar: a new message replaces the one on screen instead of waiting for it. */
internal class PageMessages(
    val host: SnackbarHostState,
    private val scope: CoroutineScope,
    private val resources: Resources,
    private val onSeePlans: () -> Unit
) {
    private var job: Job? = null

    fun clear() {
        job?.cancel()
    }

    fun show(text: String, action: String? = null, onAction: suspend () -> Unit = {}) {
        job?.cancel()
        job = scope.launch {
            val duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long
            if (host.showSnackbar(text, action, duration = duration) == SnackbarResult.ActionPerformed) onAction()
        }
    }

    /** Says that something comes with Plus, with a button to the plans. [preview]: the page shows it, unsaved. */
    fun showPlus(text: String, preview: Boolean = false) =
        show(plusMessage(resources, text, preview), resources.getString(plusActionRes)) { onSeePlans() }
}

@Composable
internal fun rememberPageMessages(onSeePlans: () -> Unit): PageMessages {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val currentOnSeePlans by rememberUpdatedState(onSeePlans)
    return remember(scope, resources) { PageMessages(SnackbarHostState(), scope, resources) { currentOnSeePlans() } }
}

@Composable
internal fun PageMessagesHost(messages: PageMessages) {
    PodiumSnackbarHost(messages.host) { data ->
        Snackbar(snackbarData = data, shape = RoundedCornerShape(22.dp))
    }
}

/* ---------------------------------------------------------------------------------------------
 * Names
 * ------------------------------------------------------------------------------------------- */

@get:StringRes
internal val LookColor.nameRes: Int
    get() = when (this) {
        LookColor.Wallpaper -> R.string.look_color_wallpaper
        LookColor.Icon -> R.string.look_color_icon
        is LookColor.Custom -> R.string.look_color_custom
        is LookColor.Palette -> when (palette) {
            AppColorPalette.DEFAULT -> R.string.look_color_purple
            AppColorPalette.INDIGO -> R.string.look_color_indigo
            AppColorPalette.OCEAN -> R.string.look_color_ocean
            AppColorPalette.TEAL -> R.string.look_color_teal
            AppColorPalette.EMERALD -> R.string.look_color_emerald
            AppColorPalette.AMBER -> R.string.look_color_amber
            AppColorPalette.CORAL -> R.string.look_color_coral
            AppColorPalette.ROSE -> R.string.look_color_rose
            AppColorPalette.GOLD -> R.string.look_color_gold
            AppColorPalette.BRICK -> R.string.look_color_brick
            AppColorPalette.COPPER -> R.string.look_color_copper
            AppColorPalette.AMBER_GLOW -> R.string.look_color_amber_glow
            AppColorPalette.CUSTOM -> R.string.look_color_custom
        }
    }

@get:StringRes
internal val AppLightThemeStyle.nameRes: Int
    get() = when (this) {
        AppLightThemeStyle.DEFAULT -> R.string.look_background_default
        AppLightThemeStyle.PAPER -> R.string.look_background_paper
        AppLightThemeStyle.MIST -> R.string.look_background_mist
        AppLightThemeStyle.SAGE -> R.string.look_background_sage
    }

@get:StringRes
internal val AppDarkThemeStyle.nameRes: Int
    get() = when (this) {
        AppDarkThemeStyle.DEFAULT -> R.string.look_background_default
        AppDarkThemeStyle.DIM -> R.string.look_background_dim
        AppDarkThemeStyle.AMOLED -> R.string.look_background_black
        AppDarkThemeStyle.MIDNIGHT -> R.string.look_background_midnight
        AppDarkThemeStyle.WARM_DARK -> R.string.look_background_warm
        AppDarkThemeStyle.FOREST -> R.string.look_background_forest
    }

@get:StringRes
internal val AppPaletteStyle.nameRes: Int
    get() = when (this) {
        AppPaletteStyle.TONAL -> R.string.look_style_tonal
        AppPaletteStyle.VIBRANT -> R.string.look_style_vibrant
        AppPaletteStyle.EXPRESSIVE -> R.string.look_style_expressive
        AppPaletteStyle.NEUTRAL -> R.string.look_style_neutral
    }

@get:StringRes
internal val AppContrast.nameRes: Int
    get() = when (this) {
        AppContrast.STANDARD -> R.string.look_contrast_standard
        AppContrast.MEDIUM -> R.string.look_contrast_medium
        AppContrast.HIGH -> R.string.look_contrast_high
    }

/* ---------------------------------------------------------------------------------------------
 * Theme tiles
 * ------------------------------------------------------------------------------------------- */

internal const val THEMES_PER_ROW = 3

/** Lays [tiles] out in equal columns. */
@Composable
internal fun TileGrid(
    columns: Int,
    tiles: List<@Composable (Modifier) -> Unit>,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tiles.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { tile -> tile(Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One theme. [look] null is the empty Custom tile. In Auto it shows the light and the dark side. */
@Composable
internal fun ThemeTile(
    name: String,
    look: AppLook?,
    contrast: AppContrast,
    darkSides: List<Boolean>,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    val outline = MaterialTheme.colorScheme.outline
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.5f)
        ) {
            if (look != null) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .border(
                            if (selected) 2.5.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape
                        )
                ) {
                    darkSides.forEach { dark ->
                        ThemeSide(rememberLookScheme(look, dark, contrast), Modifier.weight(1f))
                    }
                }
            } else {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 1.5.dp.toPx()
                    drawRoundRect(
                        color = outline,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(12.dp.toPx()),
                        style = Stroke(
                            width = stroke,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                        )
                    )
                }
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            if (locked) {
                PlusCornerBadge(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-4).dp)
                )
            }
        }
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/** The background with a card on it that holds the two accent colors. */
@Composable
private fun ThemeSide(scheme: ColorScheme, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxHeight()
            .background(scheme.surface)
            .padding(6.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf(scheme.primary, scheme.tertiary).forEach { accent ->
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 16.dp)
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
        }
    }
}

/* ---------------------------------------------------------------------------------------------
 * Preview
 * ------------------------------------------------------------------------------------------- */

/**
 * A small mock of Home drawn from the current [MaterialTheme.colorScheme]; wrap it in another
 * scheme to preview that one. [slim] leaves out the bottom bar where the preview stays on screen.
 */
@Composable
internal fun HomeThemePreview(modifier: Modifier = Modifier, slim: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val description = stringResource(R.string.appearance_preview)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(cs.background)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(16.dp))
            .clearAndSetSemantics { contentDescription = description }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.car_tab_podcasts),
                style = MaterialTheme.typography.titleSmall,
                color = cs.onBackground,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Rounded.Search, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val shape = Modifier
                .weight(1f)
                .aspectRatio(if (slim) 2.2f else 1f)
            PreviewTile(cs.primaryContainer, cs.primary, shape)
            PreviewTile(cs.secondaryContainer, cs.secondary, shape)
            PreviewTile(cs.tertiaryContainer, cs.tertiary, shape)
        }
        // Mini player
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(cs.surfaceContainerHigh)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(cs.tertiary)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PreviewLine(cs.onSurface, 0.7f)
                PreviewLine(cs.onSurfaceVariant, 0.45f)
            }
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(cs.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(18.dp))
            }
        }
        if (!slim) {
            // Navigation bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainer)
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PreviewNavItem(Icons.Rounded.Home, selected = true)
                PreviewNavItem(Icons.Rounded.Search, selected = false)
                PreviewNavItem(Icons.AutoMirrored.Rounded.ViewList, selected = false)
            }
        }
    }
}

@Composable
private fun PreviewTile(container: Color, accent: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(container),
        contentAlignment = Alignment.BottomStart
    ) {
        Box(
            Modifier
                .padding(6.dp)
                .size(width = 22.dp, height = 5.dp)
                .clip(CircleShape)
                .background(accent)
        )
    }
}

@Composable
private fun PreviewLine(color: Color, fraction: Float) {
    Box(
        Modifier
            .fillMaxWidth(fraction)
            .height(5.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.75f))
    )
}

@Composable
private fun PreviewNavItem(icon: ImageVector, selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (selected) cs.secondaryContainer else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}
