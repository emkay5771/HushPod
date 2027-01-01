package app.hushpod.ui.component.media

import app.hushpod.ui.dialog.bottomsheet.media.adDisplayLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.dsp.AdSkipEvent
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.ModelManager
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.automute.worker.ModelDownloadWorker

@Composable
fun EpisodeReadinessBadge(
    badge: ReadinessBadge,
    progressPercent: Int = 0,
    onAnalyzeNowClick: (() -> Unit)? = null
) {
    val isActionableNotProcessed = badge == ReadinessBadge.NOT_PROCESSED && onAnalyzeNowClick != null
    val (label, containerColor, contentColor, icon) = when {
        isActionableNotProcessed -> Quad(
            stringResource(R.string.filter_badge_filter),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.AutoMirrored.Rounded.VolumeOff
        )
        badge == ReadinessBadge.READY -> Quad(
            stringResource(R.string.filter_badge_ready),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Rounded.CheckCircle
        )
        badge == ReadinessBadge.WORD_MUTE_READY -> Quad(
            stringResource(R.string.filter_badge_words),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.AutoMirrored.Rounded.VolumeOff
        )
        badge == ReadinessBadge.ANALYZING -> Quad(
            stringResource(R.string.filter_working, progressPercent),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Rounded.HourglassTop
        )
        else -> Quad(
            stringResource(R.string.filter_badge_none),
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.Info
        )
    }

    val clickableModifier = if (onAnalyzeNowClick != null && badge != ReadinessBadge.ANALYZING) {
        Modifier.clickable(onClick = onAnalyzeNowClick)
    } else {
        Modifier
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .then(clickableModifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun OneTapUndoAdSkipBanner(
    event: AdSkipEvent,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                val savedSec = ((event.jumpedToMs - event.jumpedFromMs) / 1000L).coerceAtLeast(0L)
                val savedText = "${savedSec / 60L}:${(savedSec % 60L).toString().padStart(2, '0')}"
                Text(
                    text = stringResource(R.string.car_ad_skipped, adDisplayLabel(event.adWindow), savedText),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            // D1: a full 48 dp touch target (it measured ~28 dp inside the banner).
            TextButton(
                onClick = onUndo,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.common_action_undo), color = MaterialTheme.colorScheme.inversePrimary)
            }
        }
    }
}

@Composable
fun CastingBypassNoticeBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.filter_casting),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
fun HushCastAnalyzeDialog(
    episodeTitle: String,
    isDownloaded: Boolean,
    onDismiss: () -> Unit,
    onAnalyzeDesktop: () -> Unit,
    onAnalyzeOnDevice: () -> Unit,
    onDownloadAudioOnly: () -> Unit
) {
    val context = LocalContext.current
    val desktopConnected = remember(context) {
        HushCastPrefs.isWorkerActive(context)
    }
    val localModelsReady = remember(context) {
        ModelManager(context).areAllModelsReady()
    }

    val title: String
    val body: String
    val primaryLabel: String
    val primaryAction: () -> Unit
    val secondaryLabel: String?
    val secondaryAction: (() -> Unit)?

    when {
        desktopConnected -> {
            title = stringResource(
                if (HushCastPrefs.getWorkerMode(context) == WorkerMode.HUSHCAST_CLOUD) {
                    R.string.filter_dialog_cloud
                } else {
                    R.string.filter_dialog_computer
                }
            )
            body = stringResource(
                if (isDownloaded) R.string.filter_dialog_remote_again else R.string.filter_dialog_remote,
                episodeTitle
            )
            primaryLabel = stringResource(if (isDownloaded) R.string.filter_again else R.string.filter_action)
            primaryAction = onAnalyzeDesktop
            if (localModelsReady) {
                secondaryLabel = stringResource(R.string.filter_dialog_use_phone)
                secondaryAction = onAnalyzeOnDevice
            } else {
                secondaryLabel = null
                secondaryAction = null
            }
        }
        localModelsReady -> {
            title = stringResource(
                if (isDownloaded) R.string.filter_dialog_phone else R.string.filter_needs_download_title
            )
            body = stringResource(
                if (isDownloaded) R.string.filter_dialog_phone_body else R.string.filter_dialog_phone_download,
                episodeTitle
            )
            primaryLabel = stringResource(if (isDownloaded) R.string.filter_action else R.string.filter_download_episode)
            primaryAction = onAnalyzeOnDevice
            if (!isDownloaded) {
                secondaryLabel = stringResource(R.string.filter_download_only)
                secondaryAction = onDownloadAudioOnly
            } else {
                secondaryLabel = null
                secondaryAction = null
            }
        }
        else -> {
            title = stringResource(R.string.filter_dialog_setup)
            body = stringResource(R.string.filter_dialog_setup_body)
            primaryLabel = stringResource(R.string.filter_download_wifi)
            primaryAction = {
                ModelDownloadWorker.enqueue(
                    context = context,
                    includeAdModels = true,
                    allowMetered = false
                )
            }
            if (!isDownloaded) {
                secondaryLabel = stringResource(R.string.filter_download_only)
                secondaryAction = onDownloadAudioOnly
            } else {
                secondaryLabel = null
                secondaryAction = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    primaryAction()
                }
            ) {
                Text(primaryLabel)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (secondaryLabel != null && secondaryAction != null) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            secondaryAction()
                        }
                    ) {
                        Text(secondaryLabel)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            }
        }
    )
}
