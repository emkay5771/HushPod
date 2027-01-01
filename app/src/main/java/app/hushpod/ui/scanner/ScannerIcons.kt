package app.hushpod.ui.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import app.hushpod.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class CuratedScannerIcon(
    val id: String,
    /** English name (also matched by search); the picker shows [labelRes]. */
    val label: String,
    val category: String,
    val vector: ImageVector,
    @StringRes val labelRes: Int
)

/**
 * 25 curated station/playlist icons across Daily, Mood, Topics, and Drive categories
 * matching `scanner_mockups.html` (`ICON_LIBRARY`), plus system channel icons (`UpNext`, `Playlist`, `Radio`).
 */
object ScannerIcons {

    val CATEGORIES = listOf("All", "Daily", "Mood", "Topics", "Drive")

    /** The translated name of a [CATEGORIES] key. */
    @StringRes
    fun categoryLabelRes(category: String): Int = when (category) {
        "Daily" -> R.string.scanner_icon_category_daily
        "Mood" -> R.string.scanner_icon_category_mood
        "Topics" -> R.string.scanner_icon_category_topics
        "Drive" -> R.string.scanner_icon_category_drive
        else -> R.string.station_editor_folder_filter_all
    }

    val CURATED: List<CuratedScannerIcon> = listOf(
        CuratedScannerIcon("Coffee", "Coffee", "Daily", Icons.Rounded.LocalCafe, R.string.scanner_icon_coffee),
        CuratedScannerIcon("Heart", "Heart", "Mood", Icons.Rounded.Favorite, R.string.scanner_icon_heart),
        CuratedScannerIcon("Bolt", "Bolt", "Topics", Icons.Rounded.Bolt, R.string.scanner_icon_bolt),
        CuratedScannerIcon("Book", "Book", "Topics", Icons.AutoMirrored.Rounded.MenuBook, R.string.scanner_icon_book),
        CuratedScannerIcon("Car", "Car", "Drive", Icons.Rounded.DirectionsCar, R.string.scanner_icon_car),
        CuratedScannerIcon("Headphones", "Headphones", "Mood", Icons.Rounded.Headphones, R.string.scanner_icon_headphones),
        CuratedScannerIcon("Sun", "Sun", "Daily", Icons.Rounded.WbSunny, R.string.scanner_icon_sun),
        CuratedScannerIcon("Moon", "Moon", "Daily", Icons.Rounded.DarkMode, R.string.scanner_icon_moon),
        CuratedScannerIcon("Train", "Train", "Drive", Icons.Rounded.Train, R.string.scanner_icon_train),
        CuratedScannerIcon("Mic", "Mic", "Topics", Icons.Rounded.Mic, R.string.scanner_icon_mic),
        CuratedScannerIcon("Globe", "Globe", "Topics", Icons.Rounded.Public, R.string.scanner_icon_globe),
        CuratedScannerIcon("Flame", "Flame", "Mood", Icons.Rounded.LocalFireDepartment, R.string.scanner_icon_flame),
        CuratedScannerIcon("Leaf", "Leaf", "Mood", Icons.Rounded.Eco, R.string.scanner_icon_leaf),
        CuratedScannerIcon("Workout", "Workout", "Daily", Icons.Rounded.FitnessCenter, R.string.scanner_icon_workout),
        CuratedScannerIcon("Music", "Music", "Mood", Icons.Rounded.MusicNote, R.string.scanner_icon_music),
        CuratedScannerIcon("Work", "Work", "Daily", Icons.Rounded.Work, R.string.scanner_icon_work),
        CuratedScannerIcon("Home", "Home", "Daily", Icons.Rounded.Home, R.string.scanner_icon_home),
        CuratedScannerIcon("Sparkles", "Sparkles", "Mood", Icons.Rounded.AutoAwesome, R.string.scanner_icon_sparkles),
        CuratedScannerIcon("Compass", "Compass", "Drive", Icons.Rounded.Explore, R.string.scanner_icon_compass),
        CuratedScannerIcon("Clock", "Clock", "Daily", Icons.Rounded.AccessTime, R.string.scanner_icon_clock),
        CuratedScannerIcon("Kids", "Kids", "Drive", Icons.Rounded.ChildCare, R.string.scanner_icon_kids),
        CuratedScannerIcon("Film", "Film", "Topics", Icons.Rounded.Movie, R.string.scanner_icon_film),
        CuratedScannerIcon("Gamepad", "Gamepad", "Topics", Icons.Rounded.SportsEsports, R.string.scanner_icon_gamepad),
        CuratedScannerIcon("Cook", "Cook", "Daily", Icons.Rounded.Restaurant, R.string.scanner_icon_cook),
        CuratedScannerIcon("Walk", "Walk", "Drive", Icons.AutoMirrored.Rounded.DirectionsWalk, R.string.scanner_icon_walk)
    )

    val DEFAULT_QUICK_IDS = listOf("Coffee", "Heart", "Bolt", "Book", "Car")

    fun resolve(iconId: String?): ImageVector {
        val key = iconId?.trim().orEmpty()
        if (key.equals("UpNext", ignoreCase = true)) return Icons.AutoMirrored.Rounded.PlaylistPlay
        if (key.equals("Playlist", ignoreCase = true)) return Icons.AutoMirrored.Rounded.PlaylistPlay
        if (key.equals("Downloads", ignoreCase = true)) return Icons.Rounded.Download
        if (key.equals("ContinuePlaying", ignoreCase = true)) return Icons.Rounded.Pause
        if (key.equals("NewEpisodes", ignoreCase = true)) return Icons.Rounded.NewReleases
        if (key.equals("Radio", ignoreCase = true)) return Icons.Rounded.Radio
        return CURATED.firstOrNull { it.id.equals(key, ignoreCase = true) }?.vector ?: Icons.Rounded.Radio
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScannerIconPickerSheet(
    selectedIconId: String,
    accentColor: Color,
    containerColor: Color,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }

    // Search matches the translated names as well as the English ones.
    val iconLabels = ScannerIcons.CURATED.associate { it.id to stringResource(it.labelRes) }
    val categoryLabels = ScannerIcons.CATEGORIES.associateWith { stringResource(ScannerIcons.categoryLabelRes(it)) }
    val filtered = remember(search, category, iconLabels, categoryLabels) {
        ScannerIcons.CURATED.filter { icon ->
            val catOk = category == "All" || icon.category.equals(category, ignoreCase = true)
            val q = search.trim()
            val queryOk = q.isEmpty() ||
                icon.label.contains(q, ignoreCase = true) ||
                iconLabels[icon.id].orEmpty().contains(q, ignoreCase = true) ||
                icon.category.contains(q, ignoreCase = true) ||
                categoryLabels[icon.category].orEmpty().contains(q, ignoreCase = true)
            catOk && queryOk
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.station_editor_choose_icon),
                style = MaterialTheme.typography.titleLarge
            )
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.scanner_icon_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ScannerIcons.CATEGORIES.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(categoryLabels[cat].orEmpty()) }
                    )
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 320.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val isSelected = item.id.equals(selectedIconId, ignoreCase = true)
                    val itemLabel = iconLabels[item.id] ?: item.label
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isSelected) containerColor
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) accentColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .selectable(selected = isSelected, role = Role.RadioButton) {
                                onSelect(item.id)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp)
                    ) {
                        Icon(
                            imageVector = item.vector,
                            contentDescription = null,
                            tint = if (isSelected) accentColor else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = itemLabel,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isSelected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
