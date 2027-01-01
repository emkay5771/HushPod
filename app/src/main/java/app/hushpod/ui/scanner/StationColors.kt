package app.hushpod.ui.scanner

import androidx.annotation.StringRes
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.hushpod.R
import app.hushpod.scanner.ScannerPalette

/** What a screen reader calls the colors you can pick for a station or playlist. */
@StringRes
internal fun stationColorName(hex: String): Int = when (ScannerPalette.normalizeHex(hex)) {
    "#D0BCFF" -> R.string.station_color_lavender
    "#A7F3D0" -> R.string.station_color_mint
    "#F7B98B" -> R.string.station_color_peach
    "#93C5FD" -> R.string.station_color_sky
    "#FCA5A5" -> R.string.station_color_coral
    "#C4B5FD" -> R.string.station_color_periwinkle
    "#FF8A65" -> R.string.station_color_orange
    "#4DB6AC" -> R.string.station_color_teal
    "#F06292" -> R.string.station_color_pink
    "#AED581" -> R.string.station_color_light_green
    "#7986CB" -> R.string.station_color_indigo
    "#4DD0E1" -> R.string.station_color_turquoise
    "#FFB74D" -> R.string.station_color_light_orange
    "#81C784" -> R.string.station_color_green
    "#FFD54F" -> R.string.station_color_yellow
    "#BA68C8" -> R.string.station_color_purple
    "#90A4AE" -> R.string.station_color_blue_gray
    "#E57373" -> R.string.station_color_red
    else -> R.string.station_editor_custom_color
}

/** One of several colors or icons without text: a screen reader says what it is, and which one is picked. */
internal fun Modifier.pickable(selected: Boolean, name: String, onClick: () -> Unit): Modifier =
    selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = name }
