package app.hushpod.ui.component.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Looks like [SettingsListItem], for rows that only say something: there's nothing to tap. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsInfoRow(
    label: String,
    position: SettingsGroupPosition,
    description: String? = null,
    icon: ImageVector? = null,
    trailing: String? = null
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = position.index, count = position.count),
        modifier = if (position.count == 1) Modifier.clip(RoundedCornerShape(16.dp)) else Modifier,
        leadingContent = icon?.let { { Box(Modifier.padding(8.dp)) { Icon(it, contentDescription = null) } } },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = trailing?.let { { Text(it, style = MaterialTheme.typography.titleSmall) } },
        verticalAlignment = Alignment.CenterVertically,
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        content = { Text(label) }
    )
}
