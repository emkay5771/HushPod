package app.hushpod.ui.component.common.swipeable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.SwipeQueuePreference
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class SwipeQueuePromptResult(
    val chosenPreference: SwipeQueuePreference,
    val rememberChoice: Boolean
)

class SwipeQueuePromptRequest(
    val episodeTitle: String,
    val stationId: String,
    val stationName: String,
    val deferred: CompletableDeferred<SwipeQueuePromptResult?>
)

object SwipeQueuePromptController {
    val activeRequest = mutableStateOf<SwipeQueuePromptRequest?>(null)

    suspend fun prompt(
        episodeTitle: String,
        stationId: String,
        stationName: String
    ): SwipeQueuePromptResult? {
        val deferred = CompletableDeferred<SwipeQueuePromptResult?>()
        val req = SwipeQueuePromptRequest(
            episodeTitle = episodeTitle,
            stationId = stationId,
            stationName = stationName,
            deferred = deferred
        )
        withContext(Dispatchers.Main) {
            activeRequest.value?.deferred?.complete(null)
            activeRequest.value = req
        }
        return try {
            deferred.await()
        } finally {
            withContext(Dispatchers.Main) {
                if (activeRequest.value === req) {
                    activeRequest.value = null
                }
            }
        }
    }
}

@Composable
fun SwipeQueuePromptDialogHost() {
    val request = SwipeQueuePromptController.activeRequest.value ?: return
    var rememberChoice by remember(request) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            request.deferred.complete(null)
        },
        title = {
            Text("Where should this play?")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = request.episodeTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                FilledTonalButton(
                    onClick = {
                        request.deferred.complete(
                            SwipeQueuePromptResult(SwipeQueuePreference.STATION_NEXT, rememberChoice)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Radio, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Play next in ${request.stationName}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            request.deferred.complete(
                                SwipeQueuePromptResult(SwipeQueuePreference.UP_NEXT_TOP, rememberChoice)
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.QueuePlayNext, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text("Play next in Up Next", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            request.deferred.complete(
                                SwipeQueuePromptResult(SwipeQueuePreference.UP_NEXT_BOTTOM, rememberChoice)
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text("Play last in Up Next", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { rememberChoice = !rememberChoice }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = rememberChoice,
                        onCheckedChange = { rememberChoice = it }
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Remember my choice for swipes",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { request.deferred.complete(null) }) {
                Text("Cancel")
            }
        }
    )
}

data class SwipeableItemActionStyle(
    val icon: ImageVector,
    val backgroundColor: Color,
    val activeBackgroundColor: Color,
    val iconTint: Color,
    val activeIconTint: Color
)

data class SwipeableItemActionResult(
    val isDismissed: Boolean,
    val message: String,
    val onUndo: suspend () -> Unit,
    /** False for plain notices (nothing to undo): the snackbar shows no Undo button. */
    val showUndo: Boolean = true,
    /**
     * Runs when the snackbar goes away without Undo: timed out, swiped away, replaced by another
     * message, or the screen closed.  Used to make deferred actions (item 2) final.
     */
    val onTimeout: (suspend () -> Unit)? = null
)

abstract class SwipeableItemAction(
    val style: @Composable () -> SwipeableItemActionStyle,
    val onActionHandler: @Composable () -> (suspend () -> SwipeableItemActionResult),
    /** M11: the action's name, for TalkBack's actions menu ("Play next", "Remove download"). */
    val label: @Composable () -> String = { "" },
    val shortLabel: @Composable () -> String = { "" }
)

interface SwipeableItemActions {
    class DeleteAction(
        label: String = "Delete",
        onAction: suspend () -> SwipeableItemActionResult
    ) : SwipeableItemAction(
        style = {
            SwipeableItemActionStyle(
                icon = Icons.Rounded.Delete,
                backgroundColor = MaterialTheme.colorScheme.errorContainer,
                iconTint = MaterialTheme.colorScheme.onErrorContainer,
                activeBackgroundColor = MaterialTheme.colorScheme.error,
                activeIconTint = MaterialTheme.colorScheme.onError,
            )
        },
        onActionHandler = {
            onAction
        },
        label = { label },
        shortLabel = { "Delete" }
    )

    class CheckAction(
        isChecked: Boolean = false,
        label: String? = null,
        onAction: suspend () -> SwipeableItemActionResult
    ) : SwipeableItemAction(
        style = {
            SwipeableItemActionStyle(
                icon = if (isChecked) Icons.Rounded.RemoveDone else Icons.Rounded.Check,
                backgroundColor = MaterialTheme.colorScheme.tertiaryContainer,
                iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                activeBackgroundColor = MaterialTheme.colorScheme.tertiary,
                activeIconTint = MaterialTheme.colorScheme.onTertiary,
            )
        },
        onActionHandler = {
            onAction
        },
        label = { label ?: if (isChecked) "Mark as unplayed" else "Mark as played" },
        shortLabel = { if (isChecked) "Unplayed" else "Played" }
    )

    class ResetAction(
        label: String = "Reset progress",
        onAction: suspend () -> SwipeableItemActionResult
    ) : SwipeableItemAction(
        style = {
            SwipeableItemActionStyle(
                icon = Icons.Rounded.RestartAlt,
                backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                activeBackgroundColor = MaterialTheme.colorScheme.secondary,
                activeIconTint = MaterialTheme.colorScheme.onSecondary,
            )
        },
        onActionHandler = {
            onAction
        },
        label = { label },
        shortLabel = { "Reset" }
    )

    /**
     * S7: [inQueue] comes from the list's one Set of queued ids.  Without it (callers that don't
     * pass one) the queue is checked here.
     */
    class QueueAction(
        bundle: app.hushpod.api.db.model.PodcastEpisodeBundle,
        playNext: Boolean,
        playerVm: app.hushpod.ui.vm.MediaPlayerViewModel,
        inQueue: Boolean? = null
    ) : SwipeableItemAction(
        style = {
            val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
            val activeSource = PlaybackStatePrefs.parseSource(activeSourceRaw)
            val queued = (activeSource is ActivePlaybackSource.UpNext) &&
                (inQueue ?: playerVm.queue.contains(bundle.episode.id))
            SwipeableItemActionStyle(
                icon = when {
                    queued -> Icons.Rounded.PlaylistRemove
                    playNext -> Icons.Rounded.VerticalAlignTop
                    else -> Icons.Rounded.VerticalAlignBottom
                },
                backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                activeBackgroundColor = MaterialTheme.colorScheme.primary,
                activeIconTint = MaterialTheme.colorScheme.onPrimary,
            )
        },
        onActionHandler = actionHandler@{
            val context = androidx.compose.ui.platform.LocalContext.current
            val db = LocalDatabase.current
            val settingsRepository = LocalSettingsRepository.current
            return@actionHandler inner@{
                val scannerOn = runCatching { settingsRepository.scanner.scannerEnabled.first() }.getOrDefault(true)
                val activeSource = PlaybackStatePrefs.parseSource(PlaybackStatePrefs.activeSourceFlow.value)
                val activeStationId = if (scannerOn) {
                    (activeSource as? ActivePlaybackSource.Station)?.stationId
                } else {
                    null
                }

                if (activeStationId != null && playNext) {
                    val stationDetails = withContext(Dispatchers.IO) {
                        db.stations().getStationSync(activeStationId)
                    }
                    if (stationDetails != null) {
                        val savedPref = runCatching {
                            settingsRepository.scanner.swipeQueuePreference.first()
                        }.getOrDefault(SwipeQueuePreference.ASK)

                        val chosenPref: SwipeQueuePreference? = if (savedPref == SwipeQueuePreference.ASK) {
                            val promptResult = SwipeQueuePromptController.prompt(
                                episodeTitle = bundle.episode.title,
                                stationId = activeStationId,
                                stationName = stationDetails.station.name
                            )
                            if (promptResult?.rememberChoice == true) {
                                settingsRepository.scanner.setSwipeQueuePreference(promptResult.chosenPreference)
                            }
                            promptResult?.chosenPreference
                        } else {
                            savedPref
                        }

                        if (chosenPref == null) {
                            return@inner SwipeableItemActionResult(
                                isDismissed = false,
                                message = "",
                                onUndo = {},
                                showUndo = false
                            )
                        }

                        when (chosenPref) {
                            SwipeQueuePreference.STATION_NEXT, SwipeQueuePreference.ASK -> {
                                withContext(Dispatchers.Main) {
                                    playerVm.playNextInStation(context, activeStationId, bundle)
                                }
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = "Playing next in ${stationDetails.station.name}",
                                    onUndo = {
                                        withContext(Dispatchers.IO) {
                                            db.stations().removeDetourEpisode(activeStationId, bundle.episode.id)
                                        }
                                        withContext(Dispatchers.Main) {
                                            if (PlaybackStatePrefs.activeSourceFlow.value == "station:$activeStationId") {
                                                playerVm.tuneSource("station:$activeStationId", autoPlay = playerVm.isPlaying)
                                            }
                                        }
                                    }
                                )
                            }
                            SwipeQueuePreference.UP_NEXT_TOP -> {
                                withContext(Dispatchers.Main) {
                                    playerVm.playNext(context, bundle)
                                }
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = "Will play next in Up Next",
                                    onUndo = {
                                        withContext(Dispatchers.Main) {
                                            playerVm.dequeue(bundle.episode.id)
                                        }
                                    }
                                )
                            }
                            SwipeQueuePreference.UP_NEXT_BOTTOM -> {
                                withContext(Dispatchers.Main) {
                                    playerVm.enqueue(context, bundle)
                                }
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = "Added to the end of Up Next",
                                    onUndo = {
                                        withContext(Dispatchers.Main) {
                                            playerVm.dequeue(bundle.episode.id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                val queued = (activeSource is ActivePlaybackSource.UpNext) && withContext(Dispatchers.Main) {
                    playerVm.queue.contains(bundle.episode.id)
                }
                if (queued) {
                    withContext(Dispatchers.Main) {
                        playerVm.dequeue(bundle.episode.id)
                    }
                    SwipeableItemActionResult(
                        isDismissed = false,
                        message = "Removed from Up Next",
                        onUndo = {
                            withContext(Dispatchers.Main) {
                                if (playNext) playerVm.playNext(context, bundle)
                                else playerVm.enqueue(context, bundle)
                            }
                        }
                    )
                } else {
                    withContext(Dispatchers.Main) {
                        if (playNext) playerVm.playNext(context, bundle)
                        else playerVm.enqueue(context, bundle)
                    }
                    SwipeableItemActionResult(
                        isDismissed = false,
                        message = if (playNext) {
                            if (activeStationId != null) "Will play next in Up Next" else "Will play next"
                        } else {
                            "Added to the end of Up Next"
                        },
                        onUndo = {
                            withContext(Dispatchers.Main) {
                                playerVm.dequeue(bundle.episode.id)
                            }
                        }
                    )
                }
            }
        },
        label = {
            val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
            val activeSource = PlaybackStatePrefs.parseSource(activeSourceRaw)
            val queued = (activeSource is ActivePlaybackSource.UpNext) &&
                (inQueue ?: playerVm.queue.contains(bundle.episode.id))
            when {
                queued -> "Remove from Up Next"
                playNext -> "Play next"
                else -> "Play last"
            }
        },
        shortLabel = {
            val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
            val activeSource = PlaybackStatePrefs.parseSource(activeSourceRaw)
            val queued = (activeSource is ActivePlaybackSource.UpNext) &&
                (inQueue ?: playerVm.queue.contains(bundle.episode.id))
            when {
                queued -> "Remove"
                playNext -> "Next"
                else -> "End"
            }
        }
    )

    /**
     * Item 2: removing a download is deferred until the Undo snackbar times out
     * ([PendingDownloadDeletes]), and the episode that's in the player is never removed.
     * [playerVm] tells which episode that is; without it the check can't run, so pass it.
     */
    class DownloadAction(
        bundle: app.hushpod.api.db.model.PodcastEpisodeBundle,
        playerVm: app.hushpod.ui.vm.MediaPlayerViewModel? = null
    ) : SwipeableItemAction(
        style = {
            // From the database row, not File.exists(): this runs for every row while composing.
            val showsDownloaded = bundle.isShownAsDownloaded()
            SwipeableItemActionStyle(
                icon = if (showsDownloaded) Icons.Rounded.Delete else Icons.Rounded.Download,
                backgroundColor = if (showsDownloaded) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                iconTint = if (showsDownloaded) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                activeBackgroundColor = if (showsDownloaded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                activeIconTint = if (showsDownloaded) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondary,
            )
        },
        onActionHandler = actionHandler@{
            val context = androidx.compose.ui.platform.LocalContext.current
            val db = LocalDatabase.current
            val tracker = PendingDownloadDeletes.tracker
            return@actionHandler inner@{
                val id = bundle.episode.id
                val fileExists = withContext(Dispatchers.IO) {
                    bundle.episode.craftDownloadFile(context).exists()
                }
                val isCurrent = withContext(Dispatchers.Main) { playerVm?.metadataEpisodeId == id }
                when (decideDownloadSwipe(fileExists, tracker.isPending(id), isCurrent)) {
                    DownloadSwipeDecision.BLOCKED_PLAYING -> SwipeableItemActionResult(
                        isDismissed = false,
                        message = CANT_REMOVE_PLAYING_MESSAGE,
                        onUndo = { },
                        showUndo = false
                    )

                    DownloadSwipeDecision.RESTORE_PENDING -> {
                        tracker.undo(id)
                        SwipeableItemActionResult(
                            isDismissed = false,
                            message = DOWNLOAD_KEPT_MESSAGE,
                            onUndo = { },
                            showUndo = false
                        )
                    }

                    DownloadSwipeDecision.MARK_PENDING -> {
                        tracker.mark(id)
                        SwipeableItemActionResult(
                            isDismissed = false,
                            message = DOWNLOAD_REMOVED_MESSAGE,
                            // Instant: the file was never touched.
                            onUndo = { tracker.undo(id) },
                            onTimeout = {
                                val stillCurrent = withContext(Dispatchers.Main) {
                                    playerVm?.metadataEpisodeId == id
                                }
                                if (tracker.commit(id, isCurrentEpisode = stillCurrent)) {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            app.hushpod.manager.DownloadManager.deleteEpisodeDownload(
                                                context = context,
                                                db = db,
                                                episode = bundle.episode
                                            )
                                        }
                                    } finally {
                                        tracker.finish(id)
                                    }
                                }
                            }
                        )
                    }

                    DownloadSwipeDecision.DOWNLOAD -> {
                        app.hushpod.manager.DownloadManager.downloadEpisode(
                            context = context,
                            db = db,
                            episodeId = id
                        )
                        SwipeableItemActionResult(
                            isDismissed = false,
                            message = "Downloading episode",
                            onUndo = {
                                app.hushpod.manager.DownloadManager.deleteEpisodeDownload(
                                    context = context,
                                    db = db,
                                    episode = bundle.episode
                                )
                            }
                        )
                    }
                }
            }
        },
        label = {
            if (bundle.isShownAsDownloaded()) "Remove download" else "Download"
        }
    )
}

/** Downloaded per the database, and not waiting to be removed (item 2). */
fun app.hushpod.api.db.model.PodcastEpisodeBundle.isShownAsDownloaded(): Boolean =
    download?.state == PodcastEpisodeDownloadState.DOWNLOADED.value &&
        episode.id !in PendingDownloadDeletes.hiddenIds

@Composable
fun buildEpisodeSwipeAction(
    actionType: app.hushpod.EpisodeSwipeAction,
    bundle: app.hushpod.api.db.model.PodcastEpisodeBundle,
    playerVm: app.hushpod.ui.vm.MediaPlayerViewModel,
    /** S7: from the list's Set of queued ids; null checks the queue here. */
    inQueue: Boolean? = null,
    onMarkPlayed: suspend (Boolean) -> Unit
): SwipeableItemAction? {
    val isCurrentlyPlayed = bundle.playState?.played == true
    val markedAsPlayed = stringResource(R.string.snackbar_marked_as_played)
    val markedAsUnplayed = stringResource(R.string.snackbar_marked_as_unplayed)

    return when (actionType) {
        app.hushpod.EpisodeSwipeAction.PLAY_NEXT -> SwipeableItemActions.QueueAction(
            bundle = bundle,
            playNext = true,
            playerVm = playerVm,
            inQueue = inQueue
        )
        app.hushpod.EpisodeSwipeAction.PLAY_LAST -> SwipeableItemActions.QueueAction(
            bundle = bundle,
            playNext = false,
            playerVm = playerVm,
            inQueue = inQueue
        )
        app.hushpod.EpisodeSwipeAction.MARK_PLAYED -> SwipeableItemActions.CheckAction(
            isChecked = isCurrentlyPlayed,
            onAction = {
                val markPlayed = !isCurrentlyPlayed
                onMarkPlayed(markPlayed)
                SwipeableItemActionResult(
                    isDismissed = false,
                    message = if (markPlayed) markedAsPlayed else markedAsUnplayed,
                    onUndo = { onMarkPlayed(!markPlayed) }
                )
            }
        )
        app.hushpod.EpisodeSwipeAction.DOWNLOAD -> SwipeableItemActions.DownloadAction(
            bundle = bundle,
            playerVm = playerVm
        )
        app.hushpod.EpisodeSwipeAction.NONE -> null
    }
}

fun consolidateSecondarySwipeAction(
    primary: app.hushpod.EpisodeSwipeAction,
    secondary: app.hushpod.EpisodeSwipeAction,
    inQueue: Boolean
): app.hushpod.EpisodeSwipeAction {
    val isPrimaryQueue = primary == app.hushpod.EpisodeSwipeAction.PLAY_NEXT ||
        primary == app.hushpod.EpisodeSwipeAction.PLAY_LAST
    val isSecondaryQueue = secondary == app.hushpod.EpisodeSwipeAction.PLAY_NEXT ||
        secondary == app.hushpod.EpisodeSwipeAction.PLAY_LAST
    return if (inQueue && isPrimaryQueue && isSecondaryQueue) {
        app.hushpod.EpisodeSwipeAction.NONE
    } else {
        secondary
    }
}
