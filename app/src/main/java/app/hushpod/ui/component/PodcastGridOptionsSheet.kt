package app.hushpod.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.SubscriptionsBadgeMode
import app.hushpod.SubscriptionsLayout
import app.hushpod.SubscriptionsSort
import app.hushpod.ui.theme.Typography

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastGridOptionsSheet(
    layout: SubscriptionsLayout,
    sort: SubscriptionsSort,
    badgeMode: SubscriptionsBadgeMode,
    showGridTitles: Boolean,
    hasFolders: Boolean,
    reorderMode: Boolean,
    onLayoutChange: (SubscriptionsLayout) -> Unit,
    onSortChange: (SubscriptionsSort) -> Unit,
    onBadgeModeChange: (SubscriptionsBadgeMode) -> Unit,
    onShowGridTitlesChange: (Boolean) -> Unit,
    onToggleReorderMode: (Boolean) -> Unit,
    onNewFolder: () -> Unit,
    onOrganizeFolders: () -> Unit,
    onDismiss: () -> Unit,
    /** False where folders aren't shown (Subscriptions): hides the folder buttons. */
    showFolderActions: Boolean = true
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(stringResource(R.string.library_text_podcast_options), style = Typography.titleLargeEmphasized, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(16.dp))

            Text(stringResource(R.string.settings_layout), style = Typography.labelLarge, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(8.dp))
            val layoutOptions = listOf(
                SubscriptionsLayout.LARGE_GRID to stringResource(R.string.library_text_grid_large),
                SubscriptionsLayout.SMALL_GRID to stringResource(R.string.library_text_grid_small),
                SubscriptionsLayout.LIST to stringResource(R.string.library_text_grid_list)
            )
            app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                options = layoutOptions,
                selected = layoutOptions.first { it.first == layout },
                onSelect = { onLayoutChange(it.first) }
            ) { (_, label) ->
                Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.library_text_grid_sort_by), style = Typography.labelLarge, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(8.dp))
            val sortOptions = listOf(
                SubscriptionsSort.RECENTLY_ADDED to stringResource(R.string.route_new_episodes),
                SubscriptionsSort.A_Z to "A–Z",
                SubscriptionsSort.CUSTOM to stringResource(R.string.look_color_custom)
            )
            app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                options = sortOptions,
                selected = sortOptions.first { it.first == sort },
                onSelect = { onSortChange(it.first) }
            ) { (_, label) ->
                Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }

            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.library_text_grid_badges), style = Typography.labelLarge, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(8.dp))
            val badgeOptions = listOf(
                SubscriptionsBadgeMode.UNPLAYED_COUNT to stringResource(R.string.library_text_grid_badge_count),
                SubscriptionsBadgeMode.LATEST_ONLY to stringResource(R.string.library_text_grid_badge_dot),
                SubscriptionsBadgeMode.OFF to stringResource(R.string.station_editor_off)
            )
            app.hushpod.ui.component.common.ConnectedSingleChoiceGroup(
                options = badgeOptions,
                selected = badgeOptions.first { it.first == badgeMode },
                onSelect = { onBadgeModeChange(it.first) }
            ) { (_, label) ->
                Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }

            val gridHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            if (layout != SubscriptionsLayout.LIST) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.library_text_grid_reorder), style = Typography.bodyLarge)
                    Switch(
                        checked = reorderMode,
                        onCheckedChange = { checked ->
                            gridHaptic.performHapticFeedback(
                                if (checked) androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn
                                else androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff
                            )
                            onToggleReorderMode(checked)
                        }
                    )
                }
            }

            if (layout == SubscriptionsLayout.LARGE_GRID) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.library_text_grid_show_titles), style = Typography.bodyLarge)
                    Switch(
                        checked = showGridTitles,
                        onCheckedChange = { checked ->
                            gridHaptic.performHapticFeedback(
                                if (checked) androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn
                                else androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOff
                            )
                            onShowGridTitlesChange(checked)
                        }
                    )
                }
            }

            if (showFolderActions) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onNewFolder()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.library_text_folder_new))
            }
            if (hasFolders) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOrganizeFolders()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.library_text_folder_organize))
                }
            }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
