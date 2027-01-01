package app.hushpod.ui.component.common.swipeable

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.SwipeQueuePreference
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.local.isLocal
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
    val isPlaylist: Boolean = false,
    val deferred: CompletableDeferred<SwipeQueuePromptResult?>
)

object SwipeQueuePromptController {
    val activeRequest = mutableStateOf<SwipeQueuePromptRequest?>(null)

    suspend fun prompt(
        episodeTitle: String,
        stationId: String,
        stationName: String,
        isPlaylist: Boolean = false
    ): SwipeQueuePromptResult? {
        val deferred = CompletableDeferred<SwipeQueuePromptResult?>()
        val req = SwipeQueuePromptRequest(
            episodeTitle = episodeTitle,
            stationId = stationId,
            stationName = stationName,
            isPlaylist = isPlaylist,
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
    var rememberChoice by remember(request) { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = {
            request.deferred.complete(null)
        },
        title = {
            Text(stringResource(R.string.scanner_swipe_prompt_title))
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = if (request.isPlaylist) Icons.AutoMirrored.Rounded.PlaylistAdd else Icons.Rounded.Radio,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (request.isPlaylist) {
                            stringResource(R.string.scanner_add_to_playlist, request.stationName)
                        } else {
                            stringResource(R.string.scanner_play_next_in_station, request.stationName)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) {
                            request.deferred.complete(
                                SwipeQueuePromptResult(SwipeQueuePreference.UP_NEXT_TOP, rememberChoice)
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.QueuePlayNext, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.scanner_play_next_in_up_next), style = MaterialTheme.typography.labelLarge)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) {
                            request.deferred.complete(
                                SwipeQueuePromptResult(SwipeQueuePreference.UP_NEXT_BOTTOM, rememberChoice)
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.scanner_play_last_in_up_next), style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (!request.isPlaylist) {
                    Spacer(Modifier.height(2.dp))

                    // One control for TalkBack: the row toggles, the checkbox only shows the state.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .toggleable(
                                value = rememberChoice,
                                role = Role.Checkbox,
                                onValueChange = { rememberChoice = it }
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = rememberChoice,
                            onCheckedChange = null
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.scanner_swipe_remember_choice),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { request.deferred.complete(null) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.lineup_action_cancel))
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
        label: String? = null,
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
        label = { label ?: stringResource(R.string.common_action_delete) },
        shortLabel = { stringResource(R.string.common_action_delete) }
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
        label = { label ?: if (isChecked) stringResource(R.string.library_text_mark_unplayed) else stringResource(R.string.common_action_mark_as_played) },
        shortLabel = { if (isChecked) stringResource(R.string.library_text_swipe_unplayed_short) else stringResource(R.string.common_state_played) }
    )

    class ResetAction(
        label: String? = null,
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
        label = { label ?: stringResource(R.string.library_text_swipe_reset_progress) },
        shortLabel = { stringResource(R.string.library_text_swipe_reset_short) }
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
            // Messages read strings at action time; LocalResources follows a language change (LocalContext doesn't).
            val resources = androidx.compose.ui.platform.LocalResources.current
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
                val activePlaylistId = if (scannerOn) {
                    (activeSource as? ActivePlaybackSource.Playlist)?.listId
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
                                stationName = stationDetails.station.name,
                                isPlaylist = false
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
                                    // The detour's term is "Queued next".
                                    message = resources.getString(R.string.scanner_queued_next_on, stationDetails.station.name),
                                    onUndo = {
                                        // The service drops the detour from what plays next by itself (a
                                        // re-tune here restarted the current episode).
                                        withContext(Dispatchers.IO) {
                                            db.stations().removeDetourEpisode(activeStationId, bundle.episode.id)
                                        }
                                    }
                                )
                            }
                            SwipeQueuePreference.UP_NEXT_TOP -> {
                                val upNextBefore = savedUpNextSnapshot(db)
                                withContext(Dispatchers.Main) {
                                    playerVm.playNext(context, bundle)
                                }
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = resources.getString(R.string.scanner_will_play_next_in_up_next),
                                    onUndo = {
                                        undoUpNextAdd(context, db, playerVm, bundle.episode.id, upNextBefore)
                                    }
                                )
                            }
                            SwipeQueuePreference.UP_NEXT_BOTTOM -> {
                                val upNextBefore = savedUpNextSnapshot(db)
                                withContext(Dispatchers.Main) {
                                    playerVm.enqueue(context, bundle)
                                }
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = resources.getString(R.string.scanner_added_to_end_of_up_next),
                                    onUndo = {
                                        undoUpNextAdd(context, db, playerVm, bundle.episode.id, upNextBefore)
                                    }
                                )
                            }
                        }
                    }
                } else if (activePlaylistId != null && playNext) {
                    val activePlaylist = withContext(Dispatchers.IO) {
                        db.lists().getSync(activePlaylistId)
                    }
                    if (activePlaylist != null && !activePlaylist.isSystemList) {
                        val savedPref = runCatching {
                            settingsRepository.scanner.swipeQueuePreference.first()
                        }.getOrDefault(SwipeQueuePreference.ASK)

                        val chosenPref: SwipeQueuePreference? = when (savedPref) {
                            SwipeQueuePreference.UP_NEXT_TOP, SwipeQueuePreference.UP_NEXT_BOTTOM -> savedPref
                            else -> SwipeQueuePromptController.prompt(
                                episodeTitle = bundle.episode.title,
                                stationId = activePlaylistId.toString(),
                                stationName = activePlaylist.name,
                                isPlaylist = true
                            )?.chosenPreference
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
                                val existingBefore = withContext(Dispatchers.IO) {
                                    db.listItems().getNullable(activePlaylist.id, bundle.episode.id)
                                }
                                val insertedItem = if (existingBefore == null) {
                                    withContext(Dispatchers.IO) {
                                        val nextPos = db.listItems().getNextPosition(activePlaylist.id) ?: 0
                                        db.listItems().addListItemAndRefreshItemCount(
                                            listId = activePlaylist.id,
                                            contentId = bundle.episode.id,
                                            isPodcast = false,
                                            position = nextPos
                                        )
                                        db.listItems().getNullable(activePlaylist.id, bundle.episode.id)
                                    }
                                } else null
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = if (existingBefore != null) {
                                        resources.getString(R.string.scanner_already_in_playlist, activePlaylist.name)
                                    } else {
                                        resources.getString(R.string.scanner_added_to_playlist, activePlaylist.name)
                                    },
                                    showUndo = insertedItem != null,
                                    onUndo = {
                                        if (insertedItem != null) {
                                            withContext(Dispatchers.IO) {
                                                db.listItems().deleteAndReindex(
                                                    listId = activePlaylist.id,
                                                    itemId = insertedItem.id,
                                                    deletedPosition = insertedItem.position
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                            SwipeQueuePreference.UP_NEXT_TOP -> {
                                val upNextBefore = savedUpNextSnapshot(db)
                                withContext(Dispatchers.Main) {
                                    playerVm.playNext(context, bundle)
                                }
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = resources.getString(R.string.scanner_will_play_next_in_up_next),
                                    onUndo = {
                                        undoUpNextAdd(context, db, playerVm, bundle.episode.id, upNextBefore)
                                    }
                                )
                            }
                            SwipeQueuePreference.UP_NEXT_BOTTOM -> {
                                val upNextBefore = savedUpNextSnapshot(db)
                                withContext(Dispatchers.Main) {
                                    playerVm.enqueue(context, bundle)
                                }
                                return@inner SwipeableItemActionResult(
                                    isDismissed = false,
                                    message = resources.getString(R.string.scanner_added_to_end_of_up_next),
                                    onUndo = {
                                        undoUpNextAdd(context, db, playerVm, bundle.episode.id, upNextBefore)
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
                        message = resources.getString(R.string.lineup_undo_removed_from_up_next),
                        onUndo = {
                            withContext(Dispatchers.Main) {
                                if (playNext) playerVm.playNext(context, bundle)
                                else playerVm.enqueue(context, bundle)
                            }
                        }
                    )
                } else {
                    // With Up Next playing the player only adds an episode that isn't queued yet.
                    // With anything else on air this edits the saved Up Next, so keep what it held.
                    val upNextBefore = if (activeSource is ActivePlaybackSource.UpNext) null else savedUpNextSnapshot(db)
                    withContext(Dispatchers.Main) {
                        if (playNext) playerVm.playNext(context, bundle)
                        else playerVm.enqueue(context, bundle)
                    }
                    SwipeableItemActionResult(
                        isDismissed = false,
                        message = resources.getString(
                            when {
                                !playNext -> R.string.scanner_added_to_end_of_up_next
                                activeSource !is ActivePlaybackSource.UpNext -> R.string.scanner_will_play_next_in_up_next
                                else -> R.string.scanner_will_play_next
                            }
                        ),
                        onUndo = {
                            undoUpNextAdd(context, db, playerVm, bundle.episode.id, upNextBefore)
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
            val outsideUpNext = activeSource !is ActivePlaybackSource.UpNext
            val onAirLabel = if (playNext && !queued) playNextOnAirLabel(activeSource) else null
            onAirLabel ?: stringResource(
                when {
                    queued -> R.string.lineup_action_remove_from_up_next
                    playNext && outsideUpNext -> R.string.scanner_play_next_in_up_next
                    playNext -> R.string.scanner_play_next
                    outsideUpNext -> R.string.scanner_play_last_in_up_next
                    else -> R.string.scanner_play_last
                }
            )
        },
        shortLabel = {
            val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
            val activeSource = PlaybackStatePrefs.parseSource(activeSourceRaw)
            val queued = (activeSource is ActivePlaybackSource.UpNext) &&
                (inQueue ?: playerVm.queue.contains(bundle.episode.id))
            when {
                queued -> stringResource(R.string.lineup_swipe_remove)
                playNext -> stringResource(R.string.library_text_swipe_next_short)
                else -> stringResource(R.string.library_text_swipe_end_short)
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
            val resources = androidx.compose.ui.platform.LocalResources.current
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
                        message = resources.getString(R.string.library_text_swipe_cant_remove_playing),
                        onUndo = { },
                        showUndo = false
                    )

                    DownloadSwipeDecision.RESTORE_PENDING -> {
                        tracker.undo(id)
                        SwipeableItemActionResult(
                            isDismissed = false,
                            message = resources.getString(R.string.library_text_swipe_download_kept),
                            onUndo = { },
                            showUndo = false
                        )
                    }

                    DownloadSwipeDecision.MARK_PENDING -> {
                        tracker.mark(id)
                        SwipeableItemActionResult(
                            isDismissed = false,
                            message = resources.getString(R.string.library_text_swipe_download_removed),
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
                            message = resources.getString(R.string.library_text_swipe_downloading),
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
            if (bundle.isShownAsDownloaded()) stringResource(R.string.library_text_swipe_remove_download) else stringResource(R.string.common_action_download)
        }
    )
}

/**
 * The name of a Play next swipe while a station or playlist is on air, or null when it is the plain
 * Up Next action.  Follows the saved swipe choice the same way [SwipeableItemActions.QueueAction]'s
 * handler does, so TalkBack names the place the episode will really go.
 */
@Composable
private fun playNextOnAirLabel(activeSource: ActivePlaybackSource): String? {
    val settingsRepository = LocalSettingsRepository.current
    return when (activeSource) {
        is ActivePlaybackSource.Station -> {
            // Null while the Scanner is off or the station is gone: the handler falls back to Up Next then too.
            val station = app.hushpod.ui.scanner.LocalActiveScannerStation.current
                ?.takeIf { it.station.id == activeSource.stationId }
            if (station == null) {
                null
            } else {
                val pref by settingsRepository.scanner.swipeQueuePreference.collectAsState(initial = SwipeQueuePreference.ASK)
                when (pref) {
                    SwipeQueuePreference.STATION_NEXT -> stringResource(R.string.scanner_play_next_in_station, station.station.name)
                    SwipeQueuePreference.UP_NEXT_TOP -> stringResource(R.string.scanner_play_next_in_up_next)
                    SwipeQueuePreference.UP_NEXT_BOTTOM -> stringResource(R.string.scanner_play_last_in_up_next)
                    SwipeQueuePreference.ASK -> stringResource(R.string.scanner_swipe_play_next_ask)
                }
            }
        }
        is ActivePlaybackSource.Playlist -> {
            // System lists (Favorites) have fixed ids and take the plain Up Next path.
            val isSystemList = app.hushpod.api.db.model.SystemLists.entries.any { it.id == activeSource.listId }
            val scannerOn by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
            if (isSystemList || !scannerOn) {
                null
            } else {
                val pref by settingsRepository.scanner.swipeQueuePreference.collectAsState(initial = SwipeQueuePreference.ASK)
                when (pref) {
                    SwipeQueuePreference.UP_NEXT_TOP -> stringResource(R.string.scanner_play_next_in_up_next)
                    SwipeQueuePreference.UP_NEXT_BOTTOM -> stringResource(R.string.scanner_play_last_in_up_next)
                    // A playlist always asks for these ("Add to playlist" or one of the Up Next spots).
                    SwipeQueuePreference.ASK, SwipeQueuePreference.STATION_NEXT -> stringResource(R.string.scanner_swipe_play_next_ask)
                }
            }
        }
        is ActivePlaybackSource.UpNext -> null
    }
}

/**
 * The saved Up Next (episode ids in order), read before a swipe adds to it while a station or
 * playlist plays.  playNext then moves an episode that's already queued to the top and enqueue leaves
 * it where it is, so Undo needs this to put it back instead of removing it.
 */
private suspend fun savedUpNextSnapshot(db: AppDatabase): List<String> = withContext(Dispatchers.IO) {
    db.playbackQueue().getQueueSync().map { it.episodeId }
}

/**
 * Undo for a swipe that added [episodeId] to Up Next.  [savedBefore] is [savedUpNextSnapshot] from
 * before the swipe, or null if Up Next itself was playing (the player then only adds an episode that
 * wasn't queued, so taking it out again is right).  An episode that was queued before is never removed.
 */
private suspend fun undoUpNextAdd(
    context: Context,
    db: AppDatabase,
    playerVm: app.hushpod.ui.vm.MediaPlayerViewModel,
    episodeId: String,
    savedBefore: List<String>?
) {
    if (savedBefore != null && !PlaybackStatePrefs.isUpNextActive(context)) {
        withContext(Dispatchers.IO) {
            val current = db.playbackQueue().getQueueSync().map { it.episodeId }
            db.playbackQueue().replaceQueue(restoreUpNextOrder(savedBefore, current, episodeId))
        }
        return
    }
    // Up Next is in the player (it was playing, or was tuned to since): only take out what the swipe added.
    if (savedBefore == null || episodeId !in savedBefore) {
        withContext(Dispatchers.Main) {
            playerVm.dequeue(episodeId)
        }
    }
}

/**
 * [current] with [episodeId] back where it was in [before] (right after the entries that were ahead
 * of it), or without it if it wasn't queued before.  Equals [before] when nothing else changed in
 * between; entries added or removed since are kept.
 */
internal fun restoreUpNextOrder(before: List<String>, current: List<String>, episodeId: String): List<String> {
    val others = current.filter { it != episodeId }
    val oldIndex = before.indexOf(episodeId)
    if (oldIndex < 0) return others
    val ahead = before.subList(0, oldIndex).toSet()
    val at = others.indexOfLast { it in ahead } + 1
    return others.subList(0, at) + episodeId + others.subList(at, others.size)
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
        app.hushpod.EpisodeSwipeAction.DOWNLOAD -> if (bundle.episode.isLocal) null else SwipeableItemActions.DownloadAction(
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
