package app.hushpod.ui.route.settings.pane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hushpod.AppColorPalette
import app.hushpod.AppContrast
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.AppPaletteStyle
import app.hushpod.AppThemeMode
import app.hushpod.R
import app.hushpod.billing.HushPodPlusMark
import app.hushpod.billing.PaywallSheet
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.plus.PlusCornerBadge
import app.hushpod.ui.component.plus.PlusDivider
import app.hushpod.ui.component.plus.PlusRowDivider
import app.hushpod.ui.component.settings.SettingsGroupSurface
import app.hushpod.ui.component.settings.settingsGroup
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.theme.AppLook
import app.hushpod.ui.theme.BuiltInTheme
import app.hushpod.ui.theme.LocalDarkTheme
import app.hushpod.ui.theme.LookColor
import app.hushpod.ui.theme.LookState
import app.hushpod.ui.theme.SavedTheme
import app.hushpod.ui.theme.SavedThemes
import app.hushpod.ui.theme.applyDarkStyle
import app.hushpod.ui.theme.applyLightStyle
import app.hushpod.ui.theme.rememberLookScheme
import java.util.UUID
import kotlinx.coroutines.launch

/** The colors on this page. The ready-made themes' own colors only show while one is in use. */
private val FreeColors: List<LookColor> = listOf(
    LookColor.Wallpaper,
    LookColor.Icon,
    LookColor.Palette(AppColorPalette.TEAL)
)
private val PlusColors: List<LookColor> = listOf(
    AppColorPalette.DEFAULT,
    AppColorPalette.INDIGO,
    AppColorPalette.OCEAN,
    AppColorPalette.EMERALD,
    AppColorPalette.AMBER,
    AppColorPalette.CORAL,
    AppColorPalette.ROSE
).map { LookColor.Palette(it) }

private const val COLORS_PER_ROW = 4

/** What the name sheet is for: a new theme, or a new name for a saved one. */
private sealed interface Naming {
    data object New : Naming
    data class Rename(val theme: SavedTheme) : Naming
}

/** Appearance → Customize: every part of the look, and the user's saved themes. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CustomizeThemePane(navigationIcon: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val appearance = LocalSettingsRepository.current.appearance
    val resources = LocalResources.current

    val lookState by appearance.lookState.collectAsState(null)
    val contrast by appearance.contrast.collectAsState(AppContrast.STANDARD)
    val themeMode by appearance.themeMode.collectAsState(AppThemeMode.AUTO)
    val customSeed by appearance.customSeedColor.collectAsState(AppColorPalette.CUSTOM.seedColorHex)
    val plus = rememberPlusAccess()

    var showPaywallSheet by remember { mutableStateOf(false) }
    var showColorSheet by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf<Naming?>(null) }
    val messages = rememberPageMessages { showPaywallSheet = true }
    // A Plus part the user tapped without a plan: only the preview shows it, nothing is saved.
    var trial by remember { mutableStateOf<AppLook?>(null) }
    // After picking a light or dark background the preview shows that side, also in Auto.
    var previewSide by remember { mutableStateOf<Boolean?>(null) }
    val previewDark = previewSide ?: LocalDarkTheme.current

    fun endTrial() {
        trial = null
        messages.clear()
    }

    fun pick(name: String, darkSide: Boolean? = null, change: (AppLook) -> AppLook) {
        val inUse = lookState?.look ?: return
        endTrial()
        if (darkSide != null) previewSide = darkSide
        val next = change(inUse)
        if (plus.isLocked(next, inUse)) {
            trial = next
            messages.showPlus(resources.getString(R.string.plus_preview, name), preview = true)
            return
        }
        scope.launch {
            // A background for the other mode would change nothing on screen.
            if (darkSide == true && themeMode == AppThemeMode.LIGHT) appearance.setThemeMode(AppThemeMode.DARK)
            if (darkSide == false && themeMode == AppThemeMode.DARK) appearance.setThemeMode(AppThemeMode.LIGHT)
            appearance.changeLook { it.pick(change(it.look)) }
        }
    }

    /** Changes the saved themes, then says so (or that it didn't work). */
    fun changeThemes(
        done: String,
        action: String? = null,
        onAction: suspend () -> Unit = {},
        change: (LookState) -> LookState?
    ) {
        endTrial()
        scope.launch {
            if (appearance.changeLook(change)) {
                messages.show(done, action, onAction)
            } else {
                messages.show(resources.getString(R.string.theme_not_saved))
            }
        }
    }

    fun delete(theme: SavedTheme) {
        val before = lookState ?: return
        changeThemes(
            done = resources.getString(R.string.theme_deleted, theme.name),
            action = resources.getString(R.string.common_action_undo),
            onAction = { appearance.changeLook { it.undoDelete(theme.id, before) } }
        ) { it.delete(theme.id) }
    }

    val header: @Composable () -> Unit = {
        lookState?.let { state ->
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MaterialTheme(colorScheme = rememberLookScheme(trial ?: state.look, previewDark, contrast)) {
                    HomeThemePreview(Modifier.fillMaxWidth(), slim = true)
                }
                MixBar(
                    state = state,
                    canSave = !plus.locked,
                    onSave = {
                        endTrial()
                        if (plus.locked) {
                            messages.showPlus(resources.getString(R.string.plus_needed_save_theme))
                        } else {
                            naming = Naming.New
                        }
                    },
                    onUpdate = { theme ->
                        changeThemes(resources.getString(R.string.theme_updated, theme.name)) { it.update() }
                    },
                    onRename = { theme ->
                        endTrial()
                        naming = Naming.Rename(theme)
                    },
                    onDelete = ::delete
                )
                Spacer(Modifier.height(2.dp))
            }
        }
    }
    // The preview stays on screen while the page scrolls, except where it would fill the window.
    val stickyHeader = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    } >= 560.dp

    Scaffold(
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    navigationIcon = navigationIcon,
                    title = { Text(stringResource(R.string.appearance_customize)) }
                )
                if (stickyHeader) header()
            }
        },
        snackbarHost = { PageMessagesHost(messages) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            if (!stickyHeader) item(key = "preview") { header() }
            val state = lookState ?: return@LazyColumn
            val look = state.look

            settingsGroup(
                header = resources.getString(R.string.customize_color),
                description = resources.getString(R.string.customize_color_desc),
                key = "color",
                spaceAbove = 0.dp
            ) {
                row { pos ->
                    SettingsGroupSurface(position = pos, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 12.dp)) {
                        ColorGrid(
                            look = look,
                            darkTheme = previewDark,
                            contrast = contrast,
                            plus = plus,
                            onPick = { color, name -> pick(name) { it.copy(color = color) } },
                            onCustom = {
                                endTrial()
                                if (plus.locked) {
                                    messages.showPlus(resources.getString(R.string.plus_needed_custom_color))
                                } else {
                                    showColorSheet = true
                                }
                            }
                        )
                    }
                }
            }

            settingsGroup(
                header = resources.getString(R.string.customize_light_background),
                description = resources.getString(R.string.customize_light_background_desc),
                key = "light"
            ) {
                row { pos ->
                    SettingsGroupSurface(position = pos, contentPadding = PaddingValues(12.dp)) {
                        val base = rememberLookScheme(look.copy(light = AppLightThemeStyle.DEFAULT), false, contrast)
                        BackgroundTiles(
                            options = AppLightThemeStyle.entries,
                            selected = look.light,
                            name = { stringResource(it.nameRes) },
                            scheme = { style -> remember(base, style) { base.applyLightStyle(style) } },
                            isLocked = { plus.isLocked(look.copy(light = it), look) },
                            plus = plus,
                            onPick = { style, name -> pick(name, darkSide = false) { it.copy(light = style) } }
                        )
                    }
                }
            }

            settingsGroup(
                header = resources.getString(R.string.customize_dark_background),
                description = resources.getString(R.string.customize_dark_background_desc),
                key = "dark"
            ) {
                row { pos ->
                    SettingsGroupSurface(position = pos, contentPadding = PaddingValues(12.dp)) {
                        val base = rememberLookScheme(look.copy(dark = AppDarkThemeStyle.DEFAULT), true, contrast)
                        BackgroundTiles(
                            options = AppDarkThemeStyle.entries,
                            selected = look.dark,
                            name = { stringResource(it.nameRes) },
                            scheme = { style -> remember(base, style) { base.applyDarkStyle(style) } },
                            isLocked = { plus.isLocked(look.copy(dark = it), look) },
                            plus = plus,
                            onPick = { style, name -> pick(name, darkSide = true) { it.copy(dark = style) } }
                        )
                    }
                }
            }

            // The phone makes the wallpaper colors, with its own style and contrast.
            val fromWallpaper = look.color == LookColor.Wallpaper
            settingsGroup(header = resources.getString(R.string.customize_style), key = "style") {
                row { pos ->
                    SettingsGroupSurface(position = pos) {
                        if (fromWallpaper) {
                            NotWithWallpaper()
                        } else {
                            ChoiceChips(
                                options = AppPaletteStyle.entries,
                                selected = look.style,
                                name = { stringResource(it.nameRes) },
                                isLocked = { plus.isLocked(look.copy(style = it), look) },
                                onPick = { style, name -> pick(name) { it.copy(style = style) } }
                            )
                        }
                    }
                }
            }
            settingsGroup(header = resources.getString(R.string.customize_contrast), key = "contrast") {
                row { pos ->
                    SettingsGroupSurface(position = pos) {
                        if (fromWallpaper) {
                            NotWithWallpaper()
                        } else {
                            ChoiceChips(
                                options = AppContrast.entries,
                                selected = contrast,
                                name = { stringResource(it.nameRes) },
                                isLocked = { false },
                                onPick = { level, _ ->
                                    endTrial()
                                    scope.launch { appearance.setContrast(level) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val state = lookState
    if (showColorSheet && state != null) {
        CustomColorSheet(
            look = state.look,
            darkTheme = previewDark,
            contrast = contrast,
            // Starts from the color in use, or from the last color of your own.
            initialSeed = when (val color = state.look.color) {
                is LookColor.Custom -> color.seed
                is LookColor.Palette -> color.palette.seedColorHex
                LookColor.Icon, LookColor.Wallpaper -> customSeed
            },
            onDismiss = { showColorSheet = false },
            onSave = { seed ->
                showColorSheet = false
                scope.launch { appearance.changeLook { it.pick(it.look.copy(color = LookColor.Custom(seed))) } }
            }
        )
    }

    naming?.let { purpose ->
        if (state == null) return@let
        val renamed = (purpose as? Naming.Rename)?.theme
        val otherNames = BuiltInTheme.entries.map { stringResource(it.nameRes) } +
            stringResource(R.string.look_color_custom) +
            state.savedThemes.filter { it.id != renamed?.id }.map { it.name }
        ThemeNameSheet(
            renaming = renamed != null,
            initialName = renamed?.name ?: SavedThemes.freeName(suggestedThemeName(state.look), otherNames),
            otherNames = otherNames,
            onDismiss = { naming = null },
            onSave = { name ->
                naming = null
                if (renamed == null) {
                    val id = UUID.randomUUID().toString()
                    changeThemes(resources.getString(R.string.theme_saved, name)) { it.save(id, name) }
                } else {
                    changeThemes(resources.getString(R.string.theme_renamed, name)) { it.rename(renamed.id, name) }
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
 * Your theme
 * ------------------------------------------------------------------------------------------- */

/** The line under the preview: what's in use, and what can be done with it. */
@Composable
private fun MixBar(
    state: LookState,
    canSave: Boolean,
    onSave: () -> Unit,
    onUpdate: (SavedTheme) -> Unit,
    onRename: (SavedTheme) -> Unit,
    onDelete: (SavedTheme) -> Unit
) {
    val saved = state.savedTheme
    val edited = state.edited?.takeIf { state.isCustom && canSave }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = saved?.name ?: edited?.name ?: stringResource(state.builtIn?.nameRes ?: R.string.look_color_custom),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (edited != null) {
                    Text(
                        text = stringResource(R.string.theme_edited),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            when {
                saved != null -> {
                    IconButton(onClick = { onRename(saved) }) {
                        Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.theme_rename_named, saved.name))
                    }
                    IconButton(onClick = { onDelete(saved) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.theme_delete_named, saved.name))
                    }
                }
                edited != null -> {
                    TextButton(onClick = onSave) { MixBarLabel(stringResource(R.string.theme_save_as_new)) }
                    Button(onClick = { onUpdate(edited) }) { MixBarLabel(stringResource(R.string.theme_update)) }
                }
                state.isCustom -> Button(onClick = onSave) {
                    if (!canSave) {
                        val color = LocalContentColor.current
                        HushPodPlusMark(size = 14.dp, verticalBarColor = color, waveDotsColor = color)
                        Spacer(Modifier.width(6.dp))
                    }
                    MixBarLabel(stringResource(R.string.theme_save))
                }
            }
        }
    }
}

/** Long translations wrap instead of pushing the theme's name out. */
@Composable
private fun MixBarLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.widthIn(max = 104.dp),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center
    )
}

/** "Gold Midnight" from the color and background, or "My theme" when the color has no name. */
@Composable
private fun suggestedThemeName(look: AppLook): String {
    if (look.color == LookColor.Icon || look.color is LookColor.Custom) return stringResource(R.string.theme_name_first)
    val color = stringResource(look.color.nameRes)
    return when {
        look.dark != AppDarkThemeStyle.DEFAULT -> "$color ${stringResource(look.dark.nameRes)}"
        look.light != AppLightThemeStyle.DEFAULT -> "$color ${stringResource(look.light.nameRes)}"
        else -> color
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeNameSheet(
    renaming: Boolean,
    initialName: String,
    otherNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var field by remember { mutableStateOf(TextFieldValue(initialName, TextRange(0, initialName.length))) }
    val name = field.text.trim()
    val taken = SavedThemes.isNameTaken(name, otherNames)
    val canSave = name.isNotEmpty() && !taken
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(if (renaming) R.string.theme_rename_title else R.string.theme_save),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            OutlinedTextField(
                value = field,
                onValueChange = { if (it.text.length <= SavedThemes.MAX_NAME_LENGTH) field = it },
                label = { Text(stringResource(R.string.theme_name)) },
                singleLine = true,
                isError = taken,
                supportingText = { if (taken) Text(stringResource(R.string.theme_name_taken)) },
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(name) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_action_cancel)) }
                Spacer(Modifier.width(8.dp))
                Button(enabled = canSave, onClick = { onSave(name) }) {
                    Text(stringResource(if (renaming) R.string.theme_rename else R.string.common_action_save))
                }
            }
        }
    }
}

/* ---------------------------------------------------------------------------------------------
 * Colors
 * ------------------------------------------------------------------------------------------- */

private val SwatchSize = 46.dp

/** Six dark tiles share a row on a phone, so long names and large fonts shrink a little first. */
private val TileLabelAutoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.5.sp)

@Composable
private fun ColorGrid(
    look: AppLook,
    darkTheme: Boolean,
    contrast: AppContrast,
    plus: PlusAccess,
    onPick: (LookColor, String) -> Unit,
    onCustom: () -> Unit
) {
    fun swatches(colors: List<LookColor>): List<@Composable (Modifier) -> Unit> = colors.map { color ->
        { modifier ->
            val name = stringResource(color.nameRes)
            val selected = look.color == color
            ColorSwatch(
                label = name,
                colors = rememberLookScheme(look.copy(color = color), darkTheme, contrast),
                selected = selected,
                locked = plus.isLocked(look.copy(color = color), look),
                onClick = { onPick(color, name) },
                modifier = modifier
            )
        }
    }

    // A color that isn't in the grid (your own, or a theme's) sits on the Custom swatch.
    val onCustomSwatch = look.color.takeIf { it !in FreeColors && it !in PlusColors }
    val custom: @Composable (Modifier) -> Unit = { modifier ->
        ColorSwatch(
            label = stringResource(onCustomSwatch?.nameRes ?: R.string.look_color_custom),
            colors = onCustomSwatch?.let { rememberLookScheme(look, darkTheme, contrast) },
            selected = onCustomSwatch != null,
            locked = plus.locked && onCustomSwatch == null,
            onClick = onCustom,
            modifier = modifier
        )
    }

    Column(
        modifier = Modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (plus.offered) {
            TileGrid(COLORS_PER_ROW, swatches(FreeColors))
            PlusDivider(unlocked = plus.hasPlus, modifier = Modifier.padding(horizontal = 8.dp))
            TileGrid(COLORS_PER_ROW, swatches(PlusColors) + custom)
        } else {
            TileGrid(COLORS_PER_ROW, swatches(FreeColors + PlusColors) + custom)
        }
        val hint = when (look.color) {
            LookColor.Wallpaper -> R.string.customize_color_wallpaper_hint
            LookColor.Icon -> R.string.customize_color_icon_hint
            else -> null
        }
        if (hint != null) {
            Text(
                text = stringResource(hint),
                modifier = Modifier.padding(horizontal = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** A round swatch: primary on top, tertiary below. Without [colors] it's the "add your own" one. */
@Composable
private fun ColorSwatch(
    label: String,
    colors: ColorScheme?,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ring = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val outline = MaterialTheme.colorScheme.outline
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .size(SwatchSize + 8.dp)
                .border(BorderStroke(2.dp, ring), CircleShape)
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(SwatchSize)) {
                if (colors != null) {
                    drawArc(color = colors.primary, startAngle = 180f, sweepAngle = 180f, useCenter = true)
                    drawArc(color = colors.tertiary, startAngle = 0f, sweepAngle = 180f, useCenter = true)
                } else {
                    drawCircle(
                        color = outline,
                        radius = size.minDimension / 2f - 1.dp.toPx(),
                        style = Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                        )
                    )
                }
            }
            if (colors == null) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
            if (locked) PlusCornerBadge(Modifier.align(Alignment.TopEnd))
        }
        TileLabel(label, selected)
    }
}

@Composable
private fun TileLabel(text: String, selected: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        autoSize = TileLabelAutoSize
    )
}

/* ---------------------------------------------------------------------------------------------
 * Backgrounds, style and contrast
 * ------------------------------------------------------------------------------------------- */

/** One row of backgrounds; the first is free, the others follow the plus sign. */
@Composable
private fun <T> BackgroundTiles(
    options: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    scheme: @Composable (T) -> ColorScheme,
    isLocked: (T) -> Boolean,
    plus: PlusAccess,
    onPick: (T, String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        options.forEachIndexed { index, option ->
            if (index == 1 && plus.offered) {
                PlusRowDivider(unlocked = plus.hasPlus, modifier = Modifier.padding(top = 8.dp), compact = true)
            }
            val label = name(option)
            BackgroundTile(
                label = label,
                scheme = scheme(option),
                selected = option == selected,
                locked = isLocked(option),
                onClick = { onPick(option, label) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BackgroundTile(
    label: String,
    scheme: ColorScheme,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .border(if (selected) 2.dp else 1.dp, ring, RoundedCornerShape(12.dp))
                .padding(if (selected) 3.dp else 2.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.background),
            contentAlignment = Alignment.BottomCenter
        ) {
            // A card on the background, with an accent line, like a row in the app.
            Box(
                Modifier
                    .padding(5.dp)
                    .fillMaxWidth()
                    .height(16.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    Modifier
                        .padding(start = 4.dp)
                        .size(width = 12.dp, height = 3.dp)
                        .clip(CircleShape)
                        .background(scheme.primary)
                )
            }
            if (locked) PlusCornerBadge(Modifier.align(Alignment.TopEnd))
        }
        TileLabel(label, selected)
    }
}

@Composable
private fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    isLocked: (T) -> Boolean,
    onPick: (T, String) -> Unit
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            val label = name(option)
            FilterChip(
                selected = option == selected,
                onClick = { onPick(option, label) },
                label = { Text(label) },
                trailingIcon = if (isLocked(option)) {
                    { PlusCornerBadge() }
                } else null
            )
        }
    }
}

@Composable
private fun NotWithWallpaper() {
    Text(
        text = stringResource(R.string.customize_not_with_wallpaper),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/* ---------------------------------------------------------------------------------------------
 * Your own color
 * ------------------------------------------------------------------------------------------- */

private val SuggestedColors: List<Pair<Int, Long>> = listOf(
    R.string.settings_text_color_red to 0xFFE53935,
    R.string.settings_text_color_pink to 0xFFD81B60,
    R.string.look_color_purple to 0xFF8E24AA,
    R.string.settings_text_color_violet to 0xFF5E35B1,
    R.string.look_color_indigo to 0xFF3949AB,
    R.string.settings_text_color_blue to 0xFF1E88E5,
    R.string.settings_text_color_cyan to 0xFF00ACC1,
    R.string.look_color_teal to 0xFF00897B,
    R.string.settings_text_color_green to 0xFF43A047,
    R.string.settings_text_color_lime to 0xFF9E9D24,
    R.string.look_color_amber to 0xFFFFB300,
    R.string.settings_text_color_brown to 0xFF6D4C41
)

private fun Long.toHex(): String = String.format(java.util.Locale.US, "%06X", this and 0xFFFFFF)

private fun parseHexColor(text: String): Long? {
    val clean = text.trim().removePrefix("#")
    if (clean.length != 6 || !clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return clean.toLongOrNull(16)?.let { it or 0xFF000000L }
}

private fun hueOf(argb: Long): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb.toInt(), hsv)
    return hsv[0]
}

/** Moves [argb] to [hue], keeping enough saturation and brightness to make a usable seed. */
private fun withHue(argb: Long, hue: Float): Long {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb.toInt(), hsv)
    hsv[0] = hue
    hsv[1] = hsv[1].coerceAtLeast(0.45f)
    hsv[2] = hsv[2].coerceIn(0.45f, 0.9f)
    return android.graphics.Color.HSVToColor(hsv).toLong() and 0xFFFFFFFFL
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CustomColorSheet(
    look: AppLook,
    darkTheme: Boolean,
    contrast: AppContrast,
    initialSeed: Long,
    onDismiss: () -> Unit,
    onSave: (seed: Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draftSeed by remember { mutableStateOf(initialSeed) }
    var hue by remember { mutableStateOf(hueOf(initialSeed)) }
    var hexText by remember { mutableStateOf(initialSeed.toHex()) }
    var hexError by remember { mutableStateOf(false) }

    fun setSeed(argb: Long, updateHex: Boolean = true) {
        draftSeed = argb or 0xFF000000L
        hue = hueOf(draftSeed)
        if (updateHex) {
            hexText = draftSeed.toHex()
            hexError = false
        }
    }

    val draftScheme = rememberLookScheme(look.copy(color = LookColor.Custom(draftSeed)), darkTheme, contrast)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        SheetOverscroll {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.customize_custom_color),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )

            MaterialTheme(colorScheme = draftScheme) {
                HomeThemePreview(Modifier.fillMaxWidth())
            }

            SheetLabel(stringResource(R.string.customize_hue))
            HueBar()
            val hueDescription = pluralStringResource(R.plurals.settings_text_color_degrees, hue.toInt(), hue.toInt())
            Slider(
                value = hue,
                onValueChange = { h ->
                    hue = h
                    draftSeed = withHue(draftSeed, h)
                    hexText = draftSeed.toHex()
                    hexError = false
                },
                valueRange = 0f..359f,
                modifier = Modifier.semantics { stateDescription = hueDescription }
            )

            SheetLabel(stringResource(R.string.customize_suggested))
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 6
            ) {
                SuggestedColors.forEach { (nameRes, argb) ->
                    val name = stringResource(nameRes)
                    val selected = (draftSeed and 0xFFFFFF) == (argb and 0xFFFFFF)
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .selectable(selected = selected, role = Role.RadioButton, onClick = { setSeed(argb) })
                            .semantics { contentDescription = name }
                            .border(
                                BorderStroke(2.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
                                CircleShape
                            )
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                    )
                }
            }

            OutlinedTextField(
                value = hexText,
                onValueChange = { text ->
                    val clean = text.removePrefix("#").take(6).uppercase()
                    hexText = clean
                    val parsed = parseHexColor(clean)
                    hexError = clean.length == 6 && parsed == null
                    if (parsed != null) setSeed(parsed, updateHex = false)
                },
                label = { Text(stringResource(R.string.customize_hex)) },
                prefix = { Text("#") },
                singleLine = true,
                isError = hexError,
                supportingText = if (hexError) {
                    { Text(stringResource(R.string.customize_hex_error)) }
                } else null,
                leadingIcon = {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(draftSeed))
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_action_cancel)) }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = !hexError,
                    onClick = { onSave(draftSeed) }
                ) { Text(stringResource(R.string.common_action_save)) }
            }
        }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** The hue spectrum drawn above the hue slider. */
@Composable
private fun HueBar() {
    val colors = remember {
        (0..12).map { i -> Color.hsv(hue = (i * 30f).coerceAtMost(359f), saturation = 0.75f, value = 0.85f) }
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(12.dp)
            .padding(horizontal = 10.dp)
            .clip(CircleShape)
    ) {
        drawRect(brush = Brush.horizontalGradient(colors), topLeft = Offset.Zero, size = Size(size.width, size.height))
    }
}
