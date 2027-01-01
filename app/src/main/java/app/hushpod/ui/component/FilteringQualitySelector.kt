@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.hushpod.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.engine.DeviceClass
import app.hushpod.automute.engine.DeviceProfile
import app.hushpod.automute.engine.WhisperModelTier
import app.hushpod.ui.route.oobe.OobeDownloadGate

private data class QualityWarning(
    val titleRes: Int,
    val bodyRes: Int,
    val isStrong: Boolean = false
)

private fun warningForSelection(
    tier: WhisperModelTier,
    profile: DeviceProfile
): QualityWarning? {
    if (tier == profile.recommendedTier) return null
    return when {
        profile.deviceClass == DeviceClass.ENTRY && tier == WhisperModelTier.BALANCED -> QualityWarning(
            titleRes = R.string.oobe_quality_warn_balanced_on_entry_title,
            bodyRes = R.string.oobe_quality_warn_balanced_on_entry_body,
            isStrong = true
        )
        profile.deviceClass != DeviceClass.ENTRY && tier == WhisperModelTier.FAST -> QualityWarning(
            titleRes = R.string.oobe_quality_warn_fast_on_capable_title,
            bodyRes = R.string.oobe_quality_warn_fast_on_capable_body,
            isStrong = false
        )
        profile.deviceClass == DeviceClass.FLAGSHIP && tier == WhisperModelTier.BEST_ACCURACY -> QualityWarning(
            titleRes = R.string.oobe_quality_warn_best_on_flagship_title,
            bodyRes = R.string.oobe_quality_warn_best_on_flagship_body,
            isStrong = false
        )
        else -> null
    }
}

private fun descriptionResFor(tier: WhisperModelTier, profile: DeviceProfile): Int = when (tier) {
    WhisperModelTier.FAST ->
        if (profile.deviceClass == DeviceClass.ENTRY) R.string.oobe_quality_fast_desc_entry
        else R.string.oobe_quality_fast_desc_other
    WhisperModelTier.BALANCED ->
        if (profile.deviceClass == DeviceClass.ENTRY) R.string.oobe_quality_balanced_desc_entry
        else R.string.oobe_quality_balanced_desc_other
    WhisperModelTier.BEST_ACCURACY -> when (profile.deviceClass) {
        DeviceClass.FLAGSHIP -> R.string.oobe_quality_best_desc_flagship
        DeviceClass.EVERYDAY -> R.string.oobe_quality_best_desc_everyday
        DeviceClass.ENTRY -> R.string.oobe_quality_best_desc_entry
    }
}

private fun titleResFor(tier: WhisperModelTier): Int = when (tier) {
    WhisperModelTier.FAST -> R.string.oobe_quality_fast
    WhisperModelTier.BALANCED -> R.string.oobe_quality_balanced
    WhisperModelTier.BEST_ACCURACY -> R.string.oobe_quality_best
}

/**
 * Plain-English 3-tier filtering quality selector shared between OOBE and Settings.
 * Dynamically marks the hardware-recommended tier, disables Best accuracy on non-flagship
 * devices, and shows a clear contextual warning when the user picks a non-recommended tier.
 */
@Composable
fun FilteringQualitySelector(
    selectedTier: WhisperModelTier,
    deviceProfile: DeviceProfile,
    onSelectTier: (WhisperModelTier) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showTotalSize: Boolean = true,
    tierReady: (WhisperModelTier) -> Boolean = { false }
) {
    val tiers = WhisperModelTier.entries
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        tiers.forEachIndexed { index, tier ->
            val supported = deviceProfile.isTierSupported(tier)
            val isSelected = supported && selectedTier == tier
            val isRecommended = deviceProfile.recommendedTier == tier
            val rowEnabled = enabled && supported
            val shape = when {
                tiers.size == 1 -> RoundedCornerShape(20.dp)
                index == 0 -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
                index == tiers.lastIndex -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                else -> RoundedCornerShape(6.dp)
            }
            val containerColor = when {
                !supported -> MaterialTheme.colorScheme.surfaceContainerLowest
                isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            }
            val border = if (isSelected) {
                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }

            Surface(
                onClick = { if (rowEnabled) onSelectTier(tier) },
                enabled = rowEnabled,
                shape = shape,
                color = containerColor,
                border = border,
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (supported) 1f else 0.55f)
                    .semantics {
                        role = Role.RadioButton
                        this.selected = isSelected
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                        enabled = rowEnabled,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Text(
                                    text = stringResource(titleResFor(tier)),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (isRecommended) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    ) {
                                        Text(
                                            text = stringResource(R.string.oobe_quality_recommended),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (!supported) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Text(
                                            text = stringResource(R.string.oobe_quality_unavailable),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            if (supported) {
                                val trailingLabel = if (showTotalSize) {
                                    stringResource(
                                        R.string.oobe_quality_size_approx,
                                        OobeDownloadGate.formatMb(tier.estimatedTotalBytes)
                                    )
                                } else {
                                    when {
                                        isSelected && tierReady(tier) -> stringResource(R.string.scanner_popover_active)
                                        tierReady(tier) -> stringResource(R.string.common_downloaded)
                                        else -> OobeDownloadGate.formatMb(tier.modelSizeBytes)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = trailingLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected && !showTotalSize && tierReady(tier)) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(descriptionResFor(tier, deviceProfile)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        val warning = warningForSelection(selectedTier, deviceProfile)
        if (warning != null) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (warning.isStrong) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val tint = if (warning.isStrong) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                    Icon(
                        imageVector = if (warning.isStrong) Icons.Rounded.WarningAmber else Icons.Rounded.Info,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier
                            .size(18.dp)
                            .padding(top = 1.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(warning.titleRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = tint
                        )
                        Text(
                            text = stringResource(warning.bodyRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}
