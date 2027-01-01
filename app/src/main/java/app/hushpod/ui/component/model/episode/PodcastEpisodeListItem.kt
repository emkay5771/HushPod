package app.hushpod.ui.component.model.episode

import androidx.compose.ui.platform.LocalResources
import app.hushpod.ui.theme.expressiveMenuShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.download.DownloadTracker
import app.hushpod.local.isLocal
import app.hushpod.manager.DownloadManager
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.formatPubDate
import app.hushpod.ui.local.localOverline
import kotlinx.coroutines.launch
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun PodcastEpisodeListItem(
    modifier: Modifier = Modifier,
    bundle: PodcastEpisodeBundle,
    overlineText: String = if (bundle.episode.isLocal) {
        localOverline(bundle.episode)
    } else {
        LocalContext.current.let { ctx ->
            remember(bundle.episode.pubDate) {
                formatPubDate(ctx, bundle.episode.pubDate)
            }
        }
    },
    titleText: String = bundle.episode.title,
    descriptionText: String = bundle.episode.description,
    leadingContent: @Composable (() -> Unit)? = null,
    supportingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable () -> Unit = { },
    index: Int = 0,
    count: Int = 0,
    isSelected: Boolean = false,
    showArtwork: Boolean = true,
    /** S7: from the list's one Set of queued ids.  Null looks it up here. */
    inQueue: Boolean? = null,
    /** S7: pass the list's player view model so each row doesn't look it up. */
    playerVm: MediaPlayerViewModel? = null,
    onLongClick: (() -> Unit)? = null,
    onBeforePlay: (suspend () -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.segmentedColors(),
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val db = app.hushpod.ui.helper.LocalDatabase.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val playerVm = playerVm ?: viewModel<MediaPlayerViewModel>()
    val autoMuteDb = remember(context) { AutoMuteDatabase.getInstance(context) }
    val analysisStatus by remember(bundle.episode.id, autoMuteDb) {
        autoMuteDb.statusMapFlow
            .map { it[bundle.episode.id] }
            .distinctUntilChanged()
    }.collectAsState(initial = null)
    val downloadProgress by remember(bundle.episode.id) {
        DownloadTracker.progress
            .map { it[bundle.episode.id] }
            .distinctUntilChanged()
    }.collectAsState(initial = null)
    val readinessBadge = remember(analysisStatus?.badge) {
        runCatching {
            analysisStatus?.badge?.let { ReadinessBadge.valueOf(it) }
        }.getOrNull() ?: ReadinessBadge.NOT_PROCESSED
    }

    val isPlayed = bundle.playState?.played == true
    val durationSec = bundle.episode.duration
    val progressSec = bundle.playState?.state ?: 0
    val hasProgress = !isPlayed && durationSec > 0 && progressSec > 0
    val progressFraction = if (hasProgress) {
        (progressSec.toFloat() / durationSec.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val formattedDuration = remember(resources, durationSec, progressSec, isPlayed) {
        formatPocketCastsDuration(
            resources = resources,
            durationSec = durationSec,
            progressSec = progressSec,
            isPlayed = isPlayed
        )
    }

    // Item 2: a download waiting in the "Download removed · Undo" window already looks removed.
    val removalPending = bundle.episode.id in app.hushpod.ui.component.common.swipeable.PendingDownloadDeletes.hiddenIds
    val isDownloaded = !removalPending && bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value
    val isDownloading = !removalPending && bundle.download?.state == PodcastEpisodeDownloadState.DOWNLOADING.value
    val isFailed = !removalPending && bundle.download?.state == PodcastEpisodeDownloadState.FAILED.value
    // A file from the phone may be filtered only for its words, so what that means is for its show's page to say.
    val isFolderFile = app.hushpod.local.LocalAudio.isLocal(bundle.episode.id)
    val isProcessed = !isFolderFile &&
        (readinessBadge == ReadinessBadge.READY || readinessBadge == ReadinessBadge.WORD_MUTE_READY)
    val isAnalyzing = !isFolderFile && readinessBadge == ReadinessBadge.ANALYZING
    val isInQueue = inQueue ?: playerVm.queue.contains(bundle.episode.id)
    // S7: derived per row, so play/pause elsewhere only recomposes the row it concerns.
    val isCurrentlyEpisode by remember(playerVm, bundle.episode.id) {
        androidx.compose.runtime.derivedStateOf { playerVm.metadataEpisodeId == bundle.episode.id }
    }
    val isActivelyPlaying by remember(playerVm, bundle.episode.id) {
        androidx.compose.runtime.derivedStateOf {
            playerVm.metadataEpisodeId == bundle.episode.id && playerVm.isPlaying
        }
    }

    val shape = episodeRowShape(index = index, count = count)

    // D1: one spoken summary of the row's state, e.g. "Played, downloaded, HushPod ready".
    val stateSummary = episodeRowStateDescription(
        isPlayed = isPlayed,
        hasProgress = hasProgress,
        isInQueue = isInQueue,
        isDownloaded = isDownloaded,
        isDownloading = isDownloading,
        downloadFailed = isFailed,
        isProcessed = isProcessed,
        isAnalyzing = isAnalyzing,
        isPlayingNow = isActivelyPlaying
    ).map { stringResource(it) }.joinToString(", ")
    val selectLabel = stringResource(R.string.library_text_row_select)
    val playNextLabel = stringResource(R.string.scanner_play_next)
    val playLastLabel = stringResource(R.string.scanner_play_last)
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        colors.containerColor
    }

    var showContextMenu by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    val clickModifier = if (onLongClick != null) {
        Modifier
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(selectLabel) {
                        onLongClick()
                        true
                    },
                    CustomAccessibilityAction(playNextLabel) {
                        playerVm.playNext(context, bundle)
                        true
                    },
                    CustomAccessibilityAction(playLastLabel) {
                        playerVm.enqueue(context, bundle)
                        true
                    }
                )
            }
    } else {
        Modifier
            .combinedClickable(
                onClick = onClick,
                onLongClick = { showContextMenu = true }
            )
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(playNextLabel) {
                        playerVm.playNext(context, bundle)
                        true
                    },
                    CustomAccessibilityAction(playLastLabel) {
                        playerVm.enqueue(context, bundle)
                        true
                    }
                )
            }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        androidx.compose.material3.DropdownMenu(
            shape = expressiveMenuShape,
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false }
        ) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(playNextLabel) },
                onClick = {
                    showContextMenu = false
                    playerVm.playNext(context, bundle)
                }
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(playLastLabel) },
                onClick = {
                    showContextMenu = false
                    playerVm.enqueue(context, bundle)
                }
            )
            if (!isDownloaded && !isDownloading && !bundle.episode.isLocal) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.common_action_download)) },
                    onClick = {
                        showContextMenu = false
                        scope.launch {
                            DownloadManager.downloadEpisode(context, db, bundle.episode.id)
                        }
                    }
                )
            }
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(if (isPlayed) stringResource(R.string.library_text_mark_unplayed) else stringResource(R.string.common_action_mark_as_played)) },
                onClick = {
                    showContextMenu = false
                    scope.launch {
                        db.podcastEpisodePlayStates().savePlayed(bundle.episode.id, !isPlayed)
                        if (!isPlayed) {
                            playerVm.removeEpisodeFromPlaybackAndQueue(bundle.episode.id)
                        }
                    }
                }
            )
        }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(clickModifier)
            .semantics {
                stateDescription = stateSummary
                if (onLongClick != null) selected = isSelected
            },
        shape = shape,
        color = containerColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier.size(52.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.station_editor_selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            } else if (leadingContent != null) {
                leadingContent()
            } else if (showArtwork) {
                ShimmerAsyncImage(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    model = bundle.episode.imageUrl,
                    contentScale = ContentScale.Crop,
                    contentDescription = stringResource(R.string.common_cover_image),
                    targetSizePx = 128
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .alpha(if (isPlayed) 0.6f else 1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (bundle.episode.new && !isPlayed) {
                        Text(
                            text = stringResource(R.string.common_new_uppercase),
                            style = Typography.labelSmallEmphasized,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
                    val epTypeLabel = when (bundle.episode.episodeType) {
                        "trailer" -> stringResource(R.string.episode_type_trailer).uppercase(locale)
                        "bonus" -> stringResource(R.string.episode_type_bonus).uppercase(locale)
                        else -> null
                    }
                    if (epTypeLabel != null) {
                        Text(
                            text = epTypeLabel,
                            style = Typography.labelSmallEmphasized,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    val episodeNumberLabel = bundle.episode.episodeNumber?.takeIf { it > 0 && !bundle.episode.isLocal }?.let {
                        stringResource(R.string.episode_number_short, it)
                    }
                    val formattedOverline = buildString {
                        episodeNumberLabel?.let { append(it).append(" · ") }
                        append(overlineText)
                    }

                    if (formattedOverline.isNotEmpty()) Text(
                        text = formattedOverline.uppercase(locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (bundle.episode.explicit) {
                        app.hushpod.ui.component.model.podcast.ExplicitBadge()
                    }
                }

                Text(
                    text = titleText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isInQueue) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            contentDescription = stringResource(R.string.library_text_row_in_up_next_icon),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    when {
                        isDownloading -> {
                            val pct = downloadProgress?.percent
                            val label = downloadProgress?.sourceLabel.orEmpty()
                            val statusText = when {
                                label.isNotBlank() && (downloadProgress?.totalBytes ?: -1L) <= 0L -> app.hushpod.ui.hushcast.filterStepText(context, label)
                                pct != null && pct >= 0 -> stringResource(R.string.library_text_row_downloading_percent, pct)
                                else -> stringResource(R.string.common_downloading)
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                        isAnalyzing -> {
                            val pct = analysisStatus?.progressPercent ?: 0
                            Text(
                                text = stringResource(R.string.filter_working, pct),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                        isFailed -> {
                            Surface(
                                onClick = {
                                    scope.launch {
                                        DownloadManager.downloadEpisode(context, db, bundle.episode.id)
                                    }
                                },
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.common_action_retry),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                        else -> {
                            if (isDownloaded) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = stringResource(R.string.common_downloaded),
                                    tint = Color(0xFF4CAF50),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            if (isProcessed) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = stringResource(R.string.filter_badge_ready),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    if (formattedDuration.isNotEmpty()) {
                        Text(
                            text = formattedDuration,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    if (isPlayed) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = stringResource(R.string.common_state_played),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    trailingContent()
                }

                supportingContent?.invoke()
            }

            // Right: circular play/pause/replay button with progress ring
            Box(
                modifier = Modifier.size(38.dp),
                contentAlignment = Alignment.Center
            ) {
                if (hasProgress && !isActivelyPlaying) {
                    CircularProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier.size(38.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
                Surface(
                    onClick = {
                        if (!isCurrentlyEpisode) {
                            if (onBeforePlay != null) {
                                scope.launch {
                                    onBeforePlay()
                                    playerVm.play(context, bundle)
                                }
                            } else {
                                playerVm.play(context, bundle)
                            }
                        } else if (playerVm.isPlaying) {
                            playerVm.pause()
                        } else if (playerVm.canResumeCurrentEpisode) {
                            playerVm.play()
                        } else {
                            if (onBeforePlay != null) {
                                scope.launch {
                                    onBeforePlay()
                                    playerVm.play(context, bundle)
                                }
                            } else {
                                playerVm.play(context, bundle)
                            }
                        }
                    },
                    shape = if (isActivelyPlaying) RoundedCornerShape(10.dp) else CircleShape,
                    color = when {
                        isActivelyPlaying -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    border = if (!hasProgress || isActivelyPlaying) {
                        BorderStroke(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else null,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when {
                                isActivelyPlaying -> Icons.Rounded.Pause
                                isPlayed -> Icons.Rounded.Replay
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = when {
                                isActivelyPlaying -> stringResource(R.string.common_action_pause)
                                isPlayed -> stringResource(R.string.library_text_row_replay)
                                else -> stringResource(R.string.common_action_play)
                            },
                            tint = when {
                                isActivelyPlaying -> MaterialTheme.colorScheme.onPrimary
                                else -> MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
    }
}

/**
 * The row's outline: one rounded card when it's alone, otherwise its slot in the segmented
 * group.  M11: swipe rows pass the same shape to [app.hushpod.ui.component.common.swipeable.SwipeableItem]
 * so the action tray behind the row has matching corners.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun episodeRowShape(index: Int, count: Int): androidx.compose.ui.graphics.Shape =
    if (count <= 1) {
        RoundedCornerShape(16.dp)
    } else {
        ListItemDefaults.segmentedShapes(index = index, count = count).shape
    }

/** D1: what TalkBack says about an episode row's state, most important first, as string resources. */
fun episodeRowStateDescription(
    isPlayed: Boolean,
    hasProgress: Boolean,
    isInQueue: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    downloadFailed: Boolean,
    isProcessed: Boolean,
    isAnalyzing: Boolean,
    isPlayingNow: Boolean
): List<Int> {
    val parts = ArrayList<Int>(5)
    when {
        isPlayingNow -> parts += R.string.scanner_key_playing
        isPlayed -> parts += R.string.common_state_played
        hasProgress -> parts += R.string.library_text_in_progress
        else -> parts += R.string.library_text_row_state_unplayed
    }
    if (isInQueue) parts += R.string.library_text_row_state_in_up_next
    when {
        isDownloading -> parts += R.string.library_text_row_state_downloading
        downloadFailed -> parts += R.string.library_text_row_state_download_failed
        isDownloaded -> parts += R.string.library_text_row_state_downloaded
    }
    when {
        isAnalyzing -> parts += R.string.library_text_row_state_filtering
        isProcessed -> parts += R.string.filter_badge_ready
    }
    return parts
}

private fun formatPocketCastsDuration(
    resources: android.content.res.Resources,
    durationSec: Int,
    progressSec: Int,
    isPlayed: Boolean
): String {
    if (durationSec <= 0) return ""
    val remainingSec = if (!isPlayed && progressSec > 0) {
        (durationSec - progressSec).coerceAtLeast(60)
    } else {
        durationSec
    }
    val totalMin = (remainingSec / 60).coerceAtLeast(1)
    val hours = totalMin / 60
    val mins = totalMin % 60
    val base = when {
        hours > 0 && mins > 0 -> resources.getString(R.string.station_editor_duration_hours_minutes, hours, mins)
        hours > 0 -> resources.getString(R.string.station_editor_duration_hours, hours)
        else -> resources.getString(R.string.station_editor_duration_minutes, mins)
    }
    return if (!isPlayed && progressSec > 0) resources.getString(R.string.format_play_time_left, base) else base
}