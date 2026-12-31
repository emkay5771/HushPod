package app.hushpod.ui.component.media

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import app.hushpod.R
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.local.LocalAudio
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.scanner.audioCheckMessageRes
import app.hushpod.ui.theme.Typography
import app.hushpod.utils.getEpisodeId
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaItemListItem(
    modifier: Modifier = Modifier,
    dragModifier: Modifier = Modifier,
    mediaItem: MediaItem,
    index: Int = 0,
    count: Int = 0,
    showDragHandle: Boolean = true,
    overlineTag: String? = null,
    overlineTagContainerColor: Color? = null,
    overlineTagContentColor: Color? = null,
    supportingMeta: String? = null,
    colors: ListItemColors? = null,
    onMoveToTop: (() -> Unit)? = null,
    onOpenDetails: (() -> Unit)? = null,
    onDismissAction: (() -> Unit)? = null,
    /** Spoken label of the ✕ button; defaults to "Remove". */
    dismissContentDescription: String? = null,
    onClick: () -> Unit
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedMoveToTop = onMoveToTop
    val context = LocalContext.current
    val resources = LocalResources.current
    val appDb = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val episodeId = remember(mediaItem) { mediaItem.getEpisodeId().orEmpty() }
    val autoMuteDb = remember(context) { AutoMuteDatabase.getInstance(context) }
    // Watch only this episode's status, so a progress tick on another episode doesn't recompose every row.
    val initialStatus = remember(episodeId, autoMuteDb) { autoMuteDb.statusMapFlow.value[episodeId] }
    val analysisStatus by remember(episodeId, autoMuteDb) {
        autoMuteDb.statusMapFlow.map { it[episodeId] }.distinctUntilChanged()
    }.collectAsState(initial = initialStatus)
    val readinessBadge = remember(analysisStatus?.badge) {
        runCatching {
            analysisStatus?.badge?.let { ReadinessBadge.valueOf(it) }
        }.getOrNull() ?: ReadinessBadge.NOT_PROCESSED
    }
    val isQueuedForWorker = readinessBadge == ReadinessBadge.ANALYZING &&
        (analysisStatus?.progressPercent ?: 0) == 0 &&
        analysisStatus?.stageLabel.orEmpty().startsWith("Queued", ignoreCase = true)

    SegmentedListItem(
        modifier = if (count == 1)
            modifier.clip(RoundedCornerShape(16.dp))
        else
            modifier,
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(
            index = index,
            count = count
        ),
        colors = colors ?: ListItemDefaults.segmentedColors(),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showDragHandle) {
                    Box(
                        modifier = dragModifier.size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = stringResource(R.string.lineup_item_reorder),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
                app.hushpod.ui.dialog.ShimmerAsyncImage(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    model = mediaItem.mediaMetadata.artworkUri ?: mediaItem.mediaMetadata.artworkData,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    contentDescription = null,
                    targetSizePx = 128
                )
            }
        },
        overlineContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    modifier = Modifier.weight(1f, fill = false),
                    text = mediaItem.mediaMetadata.artist?.toString().orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (!overlineTag.isNullOrBlank()) {
                    val tagContainer = overlineTagContainerColor ?: MaterialTheme.colorScheme.tertiaryContainer
                    val tagContent = overlineTagContentColor ?: MaterialTheme.colorScheme.onTertiaryContainer
                    Surface(
                        shape = CircleShape,
                        color = tagContainer
                    ) {
                        Text(
                            text = overlineTag,
                            style = Typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = tagContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                val badgeLabel = if (app.hushpod.local.LocalAudio.isLocal(episodeId)) null else when (readinessBadge) {
                    ReadinessBadge.READY -> stringResource(R.string.lineup_item_badge_hushed)
                    ReadinessBadge.WORD_MUTE_READY -> stringResource(R.string.lineup_item_badge_word_mute)
                    ReadinessBadge.ANALYZING -> when {
                        isQueuedForWorker -> stringResource(R.string.lineup_item_badge_queued)
                        (analysisStatus?.progressPercent ?: 0) > 0 -> "${analysisStatus?.progressPercent}%"
                        else -> stringResource(R.string.lineup_item_badge_processing)
                    }
                    ReadinessBadge.NOT_PROCESSED -> null
                }
                if (badgeLabel != null) {
                    val containerColor = when {
                        isQueuedForWorker -> MaterialTheme.colorScheme.surfaceContainerHighest
                        readinessBadge == ReadinessBadge.READY -> MaterialTheme.colorScheme.primaryContainer
                        readinessBadge == ReadinessBadge.WORD_MUTE_READY -> MaterialTheme.colorScheme.secondaryContainer
                        readinessBadge == ReadinessBadge.ANALYZING -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val contentColor = when {
                        isQueuedForWorker -> MaterialTheme.colorScheme.onSurfaceVariant
                        readinessBadge == ReadinessBadge.READY -> MaterialTheme.colorScheme.onPrimaryContainer
                        readinessBadge == ReadinessBadge.WORD_MUTE_READY -> MaterialTheme.colorScheme.onSecondaryContainer
                        readinessBadge == ReadinessBadge.ANALYZING -> MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = containerColor
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = if (readinessBadge == ReadinessBadge.READY) 4.dp else 6.dp,
                                end = 6.dp,
                                top = 2.dp,
                                bottom = 2.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (readinessBadge == ReadinessBadge.READY) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_hushcast_monochrome),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = contentColor
                                )
                            }
                            Text(
                                text = badgeLabel,
                                style = Typography.labelSmall,
                                color = contentColor
                            )
                        }
                    }
                }
            }
        },
        supportingContent = supportingMeta?.let { meta ->
            {
                Text(
                    text = meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!LocalAudio.isLocal(episodeId)) when (readinessBadge) {
                    ReadinessBadge.ANALYZING -> {
                        if (isQueuedForWorker) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = stringResource(R.string.lineup_item_queued_for_worker),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp)
                                    .size(18.dp)
                            )
                        } else {
                            val pct = analysisStatus?.progressPercent ?: 0
                            if (pct > 0) {
                                CircularProgressIndicator(
                                    progress = { (pct / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp)
                                        .size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                LoadingIndicator(
                                    modifier = Modifier
                                        .padding(horizontal = 6.dp)
                                        .size(22.dp)
                                )
                            }
                        }
                    }
                    ReadinessBadge.READY -> Unit
                    ReadinessBadge.WORD_MUTE_READY,
                    ReadinessBadge.NOT_PROCESSED -> {
                        var showAnalyzeDialog by remember { mutableStateOf(false) }

                        if (showAnalyzeDialog) {
                            HushCastAnalyzeDialog(
                                episodeTitle = mediaItem.mediaMetadata.title?.toString().orEmpty(),
                                isDownloaded = false,
                                onDismiss = { showAnalyzeDialog = false },
                                onAnalyzeDesktop = {
                                    scope.launch {
                                        app.hushpod.manager.DownloadManager.downloadEpisode(
                                            context = context,
                                            db = appDb,
                                            episodeId = episodeId,
                                            downloadMethod = app.hushpod.automute.engine.DownloadAnalysisMethod.DESKTOP
                                        )
                                    }
                                },
                                onAnalyzeOnDevice = {
                                    scope.launch {
                                        app.hushpod.manager.DownloadManager.downloadEpisode(
                                            context = context,
                                            db = appDb,
                                            episodeId = episodeId,
                                            downloadMethod = app.hushpod.automute.engine.DownloadAnalysisMethod.ON_DEVICE
                                        )
                                    }
                                },
                                onDownloadAudioOnly = {
                                    scope.launch {
                                        app.hushpod.manager.DownloadManager.downloadEpisode(
                                            context = context,
                                            db = appDb,
                                            episodeId = episodeId,
                                            downloadMethod = app.hushpod.automute.engine.DownloadAnalysisMethod.SKIP_ANALYSIS
                                        )
                                    }
                                }
                            )
                        }

                        IconButton(
                            onClick = {
                                scope.launch {
                                    val outcome = app.hushpod.ui.hushcast.HushCastAnalyze.start(
                                        context = context,
                                        db = appDb,
                                        episodeId = episodeId,
                                        actionMode = HushCastEngineBridge.defaultActionMode
                                    )
                                    if (outcome == app.hushpod.ui.hushcast.HushCastAnalyze.Outcome.NEEDS_DOWNLOAD) {
                                        showAnalyzeDialog = true
                                    } else {
                                        Toast.makeText(
                                            context,
                                            resources.getString(audioCheckMessageRes(outcome)),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = stringResource(R.string.lineup_item_process)
                            )
                        }
                    }
                }

                onOpenDetails?.let { openDetails ->
                    IconButton(onClick = openDetails) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = stringResource(R.string.common_info)
                        )
                    }
                }

                onDismissAction?.let { dismiss ->
                    IconButton(onClick = dismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = dismissContentDescription
                                ?: stringResource(R.string.lineup_item_remove)
                        )
                    }
                }
            }
        }
    ) {
        Text(
            text = mediaItem.mediaMetadata.title?.toString().orEmpty(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}