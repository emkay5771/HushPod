package app.hushpod.ui.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class CuratedScannerIcon(
    val id: String,
    val label: String,
    val category: String,
    val vector: ImageVector
)

/**
 * 25 curated station/playlist icons across Daily, Mood, Topics, and Drive categories
 * matching `scanner_mockups.html` (`ICON_LIBRARY`), plus system channel icons (`UpNext`, `Playlist`, `Radio`).
 */
object ScannerIcons {

    val CATEGORIES = listOf("All", "Daily", "Mood", "Topics", "Drive")

    val CURATED: List<CuratedScannerIcon> = listOf(
        CuratedScannerIcon("Coffee", "Coffee", "Daily", Icons.Rounded.LocalCafe),
        CuratedScannerIcon("Heart", "Heart", "Mood", Icons.Rounded.Favorite),
        CuratedScannerIcon("Bolt", "Bolt", "Topics", Icons.Rounded.Bolt),
        CuratedScannerIcon("Book", "Book", "Topics", Icons.AutoMirrored.Rounded.MenuBook),
        CuratedScannerIcon("Car", "Car", "Drive", Icons.Rounded.DirectionsCar),
        CuratedScannerIcon("Headphones", "Headphones", "Mood", Icons.Rounded.Headphones),
        CuratedScannerIcon("Sun", "Sun", "Daily", Icons.Rounded.WbSunny),
        CuratedScannerIcon("Moon", "Moon", "Daily", Icons.Rounded.DarkMode),
        CuratedScannerIcon("Train", "Train", "Drive", Icons.Rounded.Train),
        CuratedScannerIcon("Mic", "Mic", "Topics", Icons.Rounded.Mic),
        CuratedScannerIcon("Globe", "Globe", "Topics", Icons.Rounded.Public),
        CuratedScannerIcon("Flame", "Flame", "Mood", Icons.Rounded.LocalFireDepartment),
        CuratedScannerIcon("Leaf", "Leaf", "Mood", Icons.Rounded.Eco),
        CuratedScannerIcon("Workout", "Workout", "Daily", Icons.Rounded.FitnessCenter),
        CuratedScannerIcon("Music", "Music", "Mood", Icons.Rounded.MusicNote),
        CuratedScannerIcon("Work", "Work", "Daily", Icons.Rounded.Work),
        CuratedScannerIcon("Home", "Home", "Daily", Icons.Rounded.Home),
        CuratedScannerIcon("Sparkles", "Sparkles", "Mood", Icons.Rounded.AutoAwesome),
        CuratedScannerIcon("Compass", "Compass", "Drive", Icons.Rounded.Explore),
        CuratedScannerIcon("Clock", "Clock", "Daily", Icons.Rounded.AccessTime),
        CuratedScannerIcon("Kids", "Kids", "Drive", Icons.Rounded.ChildCare),
        CuratedScannerIcon("Film", "Film", "Topics", Icons.Rounded.Movie),
        CuratedScannerIcon("Gamepad", "Gamepad", "Topics", Icons.Rounded.SportsEsports),
        CuratedScannerIcon("Cook", "Cook", "Daily", Icons.Rounded.Restaurant),
        CuratedScannerIcon("Walk", "Walk", "Drive", Icons.AutoMirrored.Rounded.DirectionsWalk)
    )

    val DEFAULT_QUICK_IDS = listOf("Coffee", "Heart", "Bolt", "Book", "Car")

    fun resolve(iconId: String?): ImageVector {
        val key = iconId?.trim().orEmpty()
        if (key.equals("UpNext", ignoreCase = true)) return Icons.AutoMirrored.Rounded.PlaylistPlay
        if (key.equals("Playlist", ignoreCase = true)) return Icons.AutoMirrored.Rounded.PlaylistPlay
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

    val filtered = remember(search, category) {
        ScannerIcons.CURATED.filter { icon ->
            val catOk = category == "All" || icon.category.equals(category, ignoreCase = true)
            val q = search.trim()
            val queryOk = q.isEmpty() ||
                icon.label.contains(q, ignoreCase = true) ||
                icon.category.contains(q, ignoreCase = true)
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
                text = "Choose icon",
                style = MaterialTheme.typography.titleLarge
            )
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text("Search 25 icons…") },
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
                        label = { Text(cat) }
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
                            .clickable {
                                onSelect(item.id)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp)
                    ) {
                        Icon(
                            imageVector = item.vector,
                            contentDescription = item.label,
                            tint = if (isSelected) accentColor else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.label,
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
