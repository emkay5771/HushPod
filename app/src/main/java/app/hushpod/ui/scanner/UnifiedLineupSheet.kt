@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)

package app.hushpod.ui.scanner

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.R
import app.hushpod.SettingsKeys
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.ListModel
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationDurationFilter
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.scanner.LineupEntryKind
import app.hushpod.scanner.LineupRefreshBus
import app.hushpod.scanner.PlaybackOrchestrator
import app.hushpod.scanner.ResolvedShowType
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.pubDateMs
import app.hushpod.scanner.releasedAtMs
import app.hushpod.scanner.StationLineupItem
import app.hushpod.scanner.StationLineupResult
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.ui.component.common.ConnectedSingleChoiceGroup
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.theme.AppMotion
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.MediaPlayerViewModel
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** One pending "… · Undo". The change is already saved; [undo] puts it back. */
private class LineupUndo(
    val id: Long,
    val message: String,
    val detail: String?,
    val accent: Color,
    /** The same symbol as the row action that made the change. */
    val icon: ImageVector,
    /** A row hidden on the spot by the change, shown again on Undo. */
    val hiddenEpisodeId: String?,
    /**
     * Where the strip shows: in the changed row's place, i.e. right above the row that followed it
     * ([anchorBefore]) or, when it was the last one, right below the row before it ([anchorAfter]).
     * Neither shown (another tab, or the list changed): at the top of the list.
     */
    val anchorBefore: String?,
    val anchorAfter: String?,
    val undo: suspend () -> Unit,
    /** SystemClock.elapsedRealtime when the strip expires. */
    val deadlineElapsedMs: Long
)

private enum class UpNextHeadKind { ON_AIR, IN_PROGRESS }

/** The sheet's lists, for [LineupUndo] anchors: what each one showed, in order, when it last composed. */
private const val TAB_CHANNEL_STATION = 0
private const val TAB_UP_NEXT = 1
private const val TAB_CHANNEL_PLAYLIST = 2

/** Up Next's first row: what Up Next is playing, or (while a station/playlist plays) the episode you were partway through. */
private data class UpNextHead(val bundle: PodcastEpisodeBundle, val kind: UpNextHeadKind)

private data class UpNextLoad(val head: UpNextHead?, val queue: List<PodcastEpisodeBundle>, val totalSec: Int)

private data class PlaylistLoad(val listId: Int, val bundles: List<PodcastEpisodeBundle>, val totalSec: Int)

/** The Scanner's Up Next and default playlist accents (same as the dial). */
private const val UP_NEXT_ACCENT_HEX = "#F7B98B"
private const val PLAYLIST_ACCENT_HEX = "#93C5FD"
private const val CONTINUATION_ROWS = 4
private const val LIVE_PLAYLIST_FAVORITES_ID = -2

/**
 * Full lineup sheet: `This station` / `This playlist` | `Up Next`.
 *
 * Every tab uses the shared [LineupRow], [EmptyLineup] and [ScannerUndoStrip]. Station and playlist edits only
 * write the database: the playback service watches the playing station's rows (and [LineupRefreshBus]) and swaps
 * only what plays AFTER the current episode, so nothing here re-tunes or rewinds what's on air.
 */
@Composable
fun UnifiedLineupSheet(
    focusedStationId: String? = null,
    seedStation: StationWithDetails? = null,
    seedLineup: StationLineupResult? = null,
    seedPlaylist: ListModel? = null,
    seedPlaylistBundles: List<PodcastEpisodeBundle>? = null,
    seedUpNext: List<PodcastEpisodeBundle>? = null,
    onOpenEpisode: (origin: String, id: String) -> Unit,
    onEditStation: ((StationWithDetails) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val db = LocalDatabase.current
    val settingsRepository = LocalSettingsRepository.current
    val playerVm = viewModel<MediaPlayerViewModel>()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val activeSource = remember(activeSourceRaw) { PlaybackStatePrefs.parseSource(activeSourceRaw) }
    val isUpNextActive = activeSource is ActivePlaybackSource.UpNext
    val tapUpNextToPlay by settingsRepository.behavior.tapUpNextToPlay.collectAsState(initial = true)
    val userMotionEnabled by settingsRepository.scanner.tuneMotionEnabled.collectAsState(initial = true)
    val motionEnabled = rememberScannerMotionEnabled(userMotionEnabled)
    val waitingEpisodeId by HushCastEngineBridge.waitingForFilteringEpisodeId.collectAsState()
    val waitingForWifi by HushCastEngineBridge.waitingForWifiFlow.collectAsState()

    // Null until the stations first load (unless the Scanner passed the station in).
    val allStationsOrNull by remember(db) { db.stations().observeActiveStations() }
        .collectAsState(initial = seedStation?.let { listOf(it) })
    val allStations = allStationsOrNull.orEmpty()

    // The playlist the sheet was opened on (the Scanner passes the dial's playlist), else the playing one, even
    // when it isn't shown on the Scanner.
    val focusedPlaylistId: Int? = if (focusedStationId.isNullOrBlank()) seedPlaylist?.id else null
    val targetPlaylistId: Int? = when {
        !focusedStationId.isNullOrBlank() -> null
        focusedPlaylistId != null -> focusedPlaylistId
        activeSource is ActivePlaybackSource.Playlist -> activeSource.listId
        else -> null
    }
    var playlistLoadedId by remember { mutableStateOf(seedPlaylist?.id) }
    val targetPlaylist: ListModel? by remember(db, targetPlaylistId) {
        if (targetPlaylistId == null) flowOf(null)
        else db.lists().get(targetPlaylistId).onEach { playlistLoadedId = targetPlaylistId }
    }.collectAsState(initial = seedPlaylist?.takeIf { it.id == targetPlaylistId })

    val targetStationDetails: StationWithDetails? = remember(focusedStationId, targetPlaylistId, activeSource, allStations) {
        when {
            !focusedStationId.isNullOrBlank() -> allStations.firstOrNull { it.station.id == focusedStationId }
            targetPlaylistId != null -> null
            activeSource is ActivePlaybackSource.Station -> allStations.firstOrNull { it.station.id == activeSource.stationId }
            // While Up Next plays there is no "this station": the sheet is just Up Next.
            else -> null
        }
    }
    val channelFocusedOrPlaying = !focusedStationId.isNullOrBlank() || focusedPlaylistId != null ||
        activeSource is ActivePlaybackSource.Station || activeSource is ActivePlaybackSource.Playlist
    // A station or playlist is coming but hasn't loaded yet (opened from Now Playing): keep its tab and room
    // instead of showing Up Next for a moment and then switching.
    val stationExpected = targetPlaylistId == null &&
        (!focusedStationId.isNullOrBlank() || activeSource is ActivePlaybackSource.Station)
    val resolvingChannel = targetStationDetails == null && targetPlaylist == null && (
        (stationExpected && allStationsOrNull == null) ||
            (targetPlaylistId != null && playlistLoadedId != targetPlaylistId)
        )
    val hasChannelTab = targetStationDetails != null || targetPlaylist != null
    val showsChannelTab = hasChannelTab || resolvingChannel

    // "This station/playlist" (0) when focused on or playing one; otherwise "Up Next" (1).
    var selectedTab by remember(showsChannelTab, channelFocusedOrPlaying) {
        mutableIntStateOf(if (showsChannelTab && channelFocusedOrPlaying) 0 else 1)
    }

    var stationLineup by remember {
        mutableStateOf(seedLineup?.takeIf { it.station.id == targetStationDetails?.station?.id })
    }
    var playlistLoad by remember {
        mutableStateOf(
            seedPlaylistBundles?.let { seeded ->
                targetPlaylistId?.takeIf { seedPlaylist?.id == it }?.let { PlaylistLoad(it, seeded, 0) }
            }
        )
    }
    var loadedChannelKey by remember { mutableStateOf<Any?>(null) }
    var channelLoadedOnce by remember { mutableStateOf(false) }

    var upNextHead by remember { mutableStateOf<UpNextHead?>(null) }
    var upNextBundles by remember { mutableStateOf(seedUpNext.orEmpty()) }
    var upNextTotalSec by remember { mutableIntStateOf(0) }
    var upNextLoaded by remember { mutableStateOf(false) }
    // On-screen copy of the queue: drag moves and removals land here first.
    val localUpNext = remember { mutableStateListOf<PodcastEpisodeBundle>().apply { addAll(seedUpNext.orEmpty()) } }
    var isDragging by remember { mutableStateOf(false) }
    var dragFromIdx by remember { mutableIntStateOf(-1) }
    var dragToIdx by remember { mutableIntStateOf(-1) }

    var refreshNonce by remember { mutableIntStateOf(0) }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    // Rows skipped from this sheet hide at once (and come back on Undo) instead of waiting for the rebuild.
    val locallySkipped = remember { mutableStateListOf<String>() }
    var pendingUndo by remember { mutableStateOf<LineupUndo?>(null) }
    var undoSeq by remember { mutableLongStateOf(0L) }
    val undoTimeoutMs = rememberUndoTimeoutMs()
    // The sheet runs the timeout, not the strip: the strip is a list item and may be scrolled out of view
    // (never composed) when it should expire.
    LaunchedEffect(pendingUndo?.id) {
        val u = pendingUndo ?: return@LaunchedEffect
        delay((u.deadlineElapsedMs - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        if (pendingUndo?.id == u.id) pendingUndo = null
    }

    val stationPalette = ScannerPalette.deriveForTheme(targetStationDetails?.station?.accentColor)
    val playlistPalette = ScannerPalette.deriveForTheme(targetPlaylist?.accentColor ?: PLAYLIST_ACCENT_HEX)
    val upNextPalette = ScannerPalette.deriveForTheme(UP_NEXT_ACCENT_HEX)

    val skipTexts = rememberSkipTexts()
    val msgSkipped = stringResource(R.string.scanner_undo_skipped)
    val msgRemovedFromUpNext = stringResource(R.string.lineup_undo_removed_from_up_next)
    val msgRemovedFromQueue = stringResource(R.string.lineup_undo_removed_from_queue)
    val msgNothingToSkip = stringResource(R.string.lineup_nothing_to_skip)
    val msgMarkedPlayed = stringResource(R.string.lineup_undo_marked_played)
    val upNextName = stringResource(R.string.lineup_up_next_name)
    val favoritesName = stringResource(R.string.system_lists_favorites_label)
    val downloadsName = stringResource(R.string.route_downloads)
    val continuePlayingName = stringResource(R.string.route_continue_playing)
    val newEpisodesName = stringResource(R.string.route_new_episodes)
    val playlistName = targetPlaylist?.let {
        when (it.systemList()) {
            app.hushpod.api.db.model.SystemLists.FAVORITES -> favoritesName
            app.hushpod.api.db.model.SystemLists.DOWNLOADS -> downloadsName
            app.hushpod.api.db.model.SystemLists.CONTINUE_PLAYING -> continuePlayingName
            app.hushpod.api.db.model.SystemLists.NEW_EPISODES -> newEpisodesName
            null -> it.name
        }
    }.orEmpty()

    // Episodes finished or marked played anywhere, feed refreshes: rebuild the shown lineup (debounced).
    LaunchedEffect(Unit) {
        LineupRefreshBus.events.collectLatest {
            delay(300L)
            refreshNonce++
        }
    }

    // P2 (a): Up Next, keyed only on the queue. While Up Next plays, the player's queue is the truth (the saved
    // copy lags it by a debounced write); otherwise the saved queue, led by the episode you were partway through.
    val liveUpNextIds: List<String>? = if (isUpNextActive) {
        playerVm.metadataEpisodeId?.let { listOf(it) + playerVm.queue.toList() }
    } else {
        null
    }
    LaunchedEffect(liveUpNextIds, isUpNextActive) {
        suspend fun apply(headId: String?, headKind: UpNextHeadKind, queueIds: List<String>) {
            val loaded = withContext(Dispatchers.IO) {
                loadUpNext(db, settingsRepository, headId, headKind, queueIds)
            }
            upNextHead = loaded.head
            upNextBundles = loaded.queue
            upNextTotalSec = loaded.totalSec
            upNextLoaded = true
        }
        if (liveUpNextIds != null) {
            apply(liveUpNextIds.first(), UpNextHeadKind.ON_AIR, liveUpNextIds.drop(1))
        } else {
            db.playbackQueue().observeQueue()
                .map { rows -> rows.map { it.episodeId } }
                .distinctUntilChanged()
                .collectLatest { queueIds ->
                    val inProgressId = PlaybackOrchestrator.savedUpNextInProgressId(context, db)
                    apply(inProgressId, UpNextHeadKind.IN_PROGRESS, queueIds)
                }
        }
    }
    LaunchedEffect(upNextBundles, isDragging) {
        if (!isDragging) {
            localUpNext.clear()
            localUpNext.addAll(upNextBundles)
        }
    }

    // P2 (b): the station/playlist lineup, keyed on what changes it (not the resume pointer or timestamps every
    // episode start rewrites), and loaded only while its tab is shown (or once, for the tab's count).
    val stationKey = remember(targetStationDetails) { targetStationDetails?.let(::stationLineupKey) }
    val playlistItemsKey by remember(db, targetPlaylistId) {
        if (targetPlaylistId == null) {
            flowOf(null)
        } else {
            db.listItems().observeAll(targetPlaylistId).map { items -> items.size to items.hashCode() }.distinctUntilChanged()
        }
    }.collectAsState(initial = null)
    val channelLoadKey: Any? = when {
        targetStationDetails != null -> listOf("station", stationKey, refreshNonce)
        targetPlaylistId != null -> playlistItemsKey?.let { listOf("playlist", targetPlaylistId, it, refreshNonce) }
        else -> null
    }
    val wantChannelLoad = hasChannelTab && (selectedTab == 0 || !channelLoadedOnce)
    LaunchedEffect(channelLoadKey, wantChannelLoad) {
        if (channelLoadKey == null || !wantChannelLoad || channelLoadKey == loadedChannelKey) return@LaunchedEffect
        val st = targetStationDetails
        val listId = targetPlaylistId
        if (st != null) {
            val lineup = withContext(Dispatchers.IO) { loadStationLineup(context, db, settingsRepository, st) }
            stationLineup = lineup
            // Skips the rebuilt lineup already reflects no longer need hiding locally.
            val stillListed = lineup.allPlayableItems.mapTo(HashSet()) { it.bundle.episode.id }
            locallySkipped.retainAll { it in stillListed }
        } else if (listId != null) {
            playlistLoad = withContext(Dispatchers.IO) {
                val bundles = PlaybackOrchestrator.resolvePlaylistBundles(db, listId)
                PlaylistLoad(listId, bundles, listeningSec(bundles, settingsRepository.dataStore.data.first()))
            }
        }
        loadedChannelKey = channelLoadKey
        channelLoadedOnce = true
    }

    // Plays the tune/play action, then slides the sheet away instead of removing it in one frame.
    val closeSheet: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }
    val openEpisodeDetails: (String, String) -> Unit = { origin, id ->
        scope.launch {
            sheetState.hide()
            onDismiss()
            onOpenEpisode(origin, id)
        }
    }
    val togglePlayPause: () -> Unit = {
        if (playerVm.isPlaying) playerVm.pause() else playerVm.play()
    }

    // Row ids each list showed when it last composed, so an Undo strip can take the changed row's place.
    val shownRowIds = remember { arrayOfNulls<List<String>>(3) }
    // The rows around [episodeId] in [tab], read before the change hides or removes it.
    fun neighborsOf(tab: Int, episodeId: String?): Pair<String?, String?> {
        val ids = shownRowIds[tab] ?: return null to null
        val i = if (episodeId == null) -1 else ids.indexOf(episodeId)
        if (i < 0) return null to null
        return ids.getOrNull(i + 1) to ids.getOrNull(i - 1)
    }

    fun offerUndo(
        message: String,
        detail: String?,
        accent: Color,
        hiddenEpisodeId: String?,
        icon: ImageVector = Icons.Rounded.SkipNext,
        anchor: Pair<String?, String?> = null to null,
        undo: suspend () -> Unit
    ) {
        undoSeq++
        pendingUndo = LineupUndo(
            undoSeq, message, detail, accent, icon, hiddenEpisodeId,
            anchorBefore = anchor.first,
            anchorAfter = anchor.second,
            undo = undo,
            deadlineElapsedMs = android.os.SystemClock.elapsedRealtime() + undoTimeoutMs
        )
    }
    val performUndo: (LineupUndo) -> Unit = { u ->
        if (pendingUndo?.id == u.id) pendingUndo = null
        u.hiddenEpisodeId?.let { locallySkipped.remove(it) }
        scope.launch { u.undo() }
    }

    // Skip episode for the row that's on air: one service call; Undo puts it back where it was.
    // [expectedNewAt]: the row's "New around 8 AM" time, so the strip says the new episode is coming.
    val skipOnAir: (accent: Color, hideStationRow: String?, expectedNewAt: LocalTime?, tab: Int, rowId: String?) -> Unit =
        { accent, hideId, expectedNewAt, tab, rowId ->
        val anchor = neighborsOf(tab, rowId)
        hideId?.let { if (it !in locallySkipped) locallySkipped.add(it) }
        scope.launch {
            val result = playerVm.skipEpisode()
            if (result == null) {
                hideId?.let { locallySkipped.remove(it) }
                Toast.makeText(context, msgNothingToSkip, Toast.LENGTH_SHORT).show()
                return@launch
            }
            offerUndo(
                message = when {
                    result.isPlaylist -> msgSkipped
                    expectedNewAt != null -> skipTexts.skippedForNewEpisode(expectedNewAt)
                    else -> msgSkipped
                },
                detail = result.title,
                accent = accent,
                hiddenEpisodeId = hideId,
                anchor = anchor
            ) { playerVm.undoSkip(result.tokenId) }
        }
    }

    // Mark played & play next, from the On Air row. [hideStationRow]: the station row to hide until the lineup
    // catches up (a playlist keeps its rows). Undo puts it back unplayed at the same spot.
    val markPlayedOnAir: (accent: Color, hideStationRow: String?, tab: Int, rowId: String) -> Unit =
        { accent, hideId, tab, rowId ->
        val anchor = neighborsOf(tab, rowId)
        hideId?.let { if (it !in locallySkipped) locallySkipped.add(it) }
        scope.launch {
            val result = playerVm.markPlayedAndNext()
            if (result == null) {
                hideId?.let { locallySkipped.remove(it) }
                return@launch
            }
            offerUndo(
                message = msgMarkedPlayed,
                detail = result.title,
                accent = accent,
                hiddenEpisodeId = hideId,
                icon = Icons.Rounded.Done,
                anchor = anchor
            ) { playerVm.undoSkip(result.tokenId) }
        }
    }

    // Mark an upcoming episode as played globally and remove it from the active list/queue, with Undo.
    val markPlayedUpcoming: (PodcastEpisodeBundle, Color, String?, Int, String, Boolean) -> Unit =
        { bundle, accent, hideId, tab, rowId, removeFromUpNextList ->
            val epId = bundle.episode.id
            val anchor = neighborsOf(tab, rowId)
            val prevPlayed = bundle.playState?.played == true
            hideId?.let { if (it !in locallySkipped) locallySkipped.add(it) }
            scope.launch {
                withContext(Dispatchers.IO) {
                    db.podcastEpisodePlayStates().upsertPlayed(epId, true)
                    PlaybackOrchestrator.onEpisodeCompletedGlobally(db, epId)
                }
                val restoreQueue = if (removeFromUpNextList) {
                    removeFromUpNextWithUndo(context, db, playerVm, bundle)
                } else {
                    null
                }
                app.hushpod.scanner.LineupRefreshBus.invalidate()
                offerUndo(
                    message = msgMarkedPlayed,
                    detail = bundle.episode.title,
                    accent = accent,
                    hiddenEpisodeId = hideId,
                    icon = Icons.Rounded.Done,
                    anchor = anchor
                ) {
                    withContext(Dispatchers.IO) {
                        if (!prevPlayed) {
                            db.podcastEpisodePlayStates().upsertPlayed(epId, false)
                        }
                    }
                    restoreQueue?.invoke()
                    app.hushpod.scanner.LineupRefreshBus.invalidate()
                }
            }
        }

    // Station row ✕ / swipe. Reads the playing source and episode when it runs (swipe states keep the lambda from
    // their first composition, and the user may have re-tuned since). Rows that aren't on air only change the
    // database: the service swaps the upcoming items itself, so the current episode never restarts.
    val skipStationRow: (StationWithDetails, StationLineupItem, Boolean, Color) -> Unit = { st, item, isDetour, accent ->
        val bundle = item.bundle
        val epId = bundle.episode.id
        val stationId = st.station.id
        val live = PlaybackStatePrefs.loadParsedActiveSource(context)
        val isOnAir = live is ActivePlaybackSource.Station && live.stationId == stationId &&
            playerVm.metadataEpisodeId == epId
        if (isOnAir) {
            skipOnAir(accent, epId, item.expectedNewAt, TAB_CHANNEL_STATION, epId)
        } else {
            val anchor = neighborsOf(TAB_CHANNEL_STATION, epId)
            if (epId !in locallySkipped) locallySkipped.add(epId)
            scope.launch {
                if (isDetour) {
                    val detoursBefore = withContext(Dispatchers.IO) {
                        val ids = db.stations().getDetoursSync(stationId).map { it.episodeId }
                        db.stations().removeDetourEpisode(stationId, epId)
                        ids
                    }
                    offerUndo(msgRemovedFromQueue, bundle.episode.title, accent, epId, Icons.Rounded.PlaylistRemove, anchor) {
                        withContext(Dispatchers.IO) { db.stations().replaceDetours(stationId, detoursBefore) }
                    }
                } else {
                    val isWaitingForNew = item.expectedNewAt != null
                    PlaybackOrchestrator.dismissEpisodeFromStation(
                        db = db,
                        stationId = stationId,
                        episodeId = epId,
                        expiresDaily = isWaitingForNew
                    )
                    val message = item.expectedNewAt?.let(skipTexts::skippedForNewEpisode)
                        ?: msgSkipped
                    offerUndo(
                        message = message,
                        detail = bundle.episode.title,
                        accent = accent,
                        hiddenEpisodeId = epId,
                        icon = if (isWaitingForNew) Icons.Rounded.Schedule else Icons.Rounded.SkipNext,
                        anchor = anchor
                    ) {
                        PlaybackOrchestrator.restoreDismissedEpisode(db, stationId, epId)
                    }
                }
            }
        }
    }
    val restoreSkipped: (String, String) -> Unit = { stationId, episodeId ->
        scope.launch { PlaybackOrchestrator.restoreDismissedEpisode(db, stationId, episodeId) }
    }

    // A tap honours "Tap Up Next to play" on every tab.
    val playStationEpisode: (StationWithDetails, PodcastEpisodeBundle) -> Unit = { st, bundle ->
        if (tapUpNextToPlay) {
            scope.launch {
                withContext(Dispatchers.IO) { db.stations().setResumeEpisodeId(st.station.id, bundle.episode.id) }
                playerVm.tuneSource(PlaybackStatePrefs.stationSource(st.station.id), autoPlay = true)
                closeSheet()
            }
        } else {
            openEpisodeDetails(bundle.episode.origin, bundle.episode.id)
        }
    }
    val playPlaylistEpisode: (Int, PodcastEpisodeBundle) -> Unit = { listId, bundle ->
        if (tapUpNextToPlay) {
            scope.launch {
                withContext(Dispatchers.IO) { db.lists().setResumeEpisodeId(listId, bundle.episode.id) }
                playerVm.tuneSource(PlaybackStatePrefs.listSource(listId), autoPlay = true)
                closeSheet()
            }
        } else {
            openEpisodeDetails(bundle.episode.origin, bundle.episode.id)
        }
    }
    val playUpNextEpisode: (PodcastEpisodeBundle) -> Unit = { bundle ->
        if (tapUpNextToPlay) {
            val playerIdx = playerVm.queue.indexOf(bundle.episode.id)
            if (PlaybackStatePrefs.isUpNextActive(context) && playerIdx in playerVm.queueIndex.indices) {
                playerVm.playFromQueue(playerIdx)
            } else {
                // Switches to Up Next starting at this episode, keeping the rest of the queue.
                playerVm.play(context, bundle)
            }
            closeSheet()
        } else {
            openEpisodeDetails(bundle.episode.origin, bundle.episode.id)
        }
    }

    // Up Next edits (swipe, ✕, TalkBack actions, drag) all go through these.
    fun persistUpNextMove(fromQ: Int, toQ: Int) {
        upNextBundles = localUpNext.toList()
        if (PlaybackStatePrefs.isUpNextActive(context)) {
            playerVm.moveQueueItem(fromQ, toQ)
        } else {
            val reorderedIds = localUpNext.map { it.episode.id }
            scope.launch { withContext(Dispatchers.IO) { db.playbackQueue().replaceQueue(reorderedIds) } }
        }
    }
    val moveUpNext: (Int, Int) -> Unit = { fromQ, toQ ->
        if (fromQ in localUpNext.indices && toQ in localUpNext.indices && fromQ != toQ) {
            localUpNext.add(toQ, localUpNext.removeAt(fromQ))
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            persistUpNextMove(fromQ, toQ)
        }
    }
    val removeFromUpNext: (PodcastEpisodeBundle) -> Unit = { bundle ->
        val epId = bundle.episode.id
        val removedPos = localUpNext.indexOfFirst { it.episode.id == epId }
        if (removedPos >= 0) {
            val anchor = neighborsOf(TAB_UP_NEXT, epId)
            val snapshotBefore = localUpNext.map { it.episode.id }
            localUpNext.removeAt(removedPos)
            upNextBundles = localUpNext.toList()
            // Checked now, not when the row was composed: the user may have switched sources in this sheet.
            if (PlaybackStatePrefs.isUpNextActive(context)) {
                playerVm.dequeue(epId)
            } else {
                scope.launch { withContext(Dispatchers.IO) { db.playbackQueue().remove(epId) } }
            }
            offerUndo(msgRemovedFromUpNext, bundle.episode.title, upNextPalette.accent, null, Icons.Rounded.PlaylistRemove, anchor) {
                if (PlaybackStatePrefs.isUpNextActive(context)) {
                    // The MediaItem (a file check) is built only now, off the main thread.
                    val mediaItem = withContext(Dispatchers.IO) {
                        bundle.createMediaItem(context, activeSource = ActivePlaybackSource.UpNext.raw)
                    }
                    playerVm.insertInQueue(removedPos, mediaItem)
                } else {
                    withContext(Dispatchers.IO) { db.playbackQueue().replaceQueue(snapshotBefore) }
                }
            }
        }
    }
    val commitDragReorder: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
        if (dragFromIdx >= 0 && dragToIdx >= 0 && dragFromIdx != dragToIdx) {
            // Keep the dropped order on screen: the copy effect refills the list as soon as dragging ends.
            persistUpNextMove(dragFromIdx, dragToIdx)
        }
        isDragging = false
        dragFromIdx = -1
        dragToIdx = -1
    }

    BackHandler(enabled = true) {
        onDismiss()
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        SheetOverscroll {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                val listMaxHeight = (maxHeight * 0.78f).coerceAtLeast(240.dp)
                val upNextCount = (if (upNextHead != null) 1 else 0) + localUpNext.size
                // The lists load as the sheet opens. Their room is set from the first frame, so the sheet springs
                // open at its real size instead of opening short and then jumping taller: with tabs, always the
                // full height (no jumps between tabs either); Up Next alone, sized from the player's queue until
                // its rows arrive.
                val listModifier = if (showsChannelTab) {
                    Modifier.height(listMaxHeight)
                } else {
                    val estimate = if (upNextLoaded) 0.dp else 120.dp + 80.dp * (playerVm.queueItems.size + 1)
                    Modifier.heightIn(min = estimate.coerceAtMost(listMaxHeight), max = listMaxHeight)
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showsChannelTab) {
                        val channelCount: String? = if (targetStationDetails != null) {
                            stationLineup?.takeIf { it.station.id == targetStationDetails.station.id }?.countBadgeText
                        } else {
                            playlistLoad?.takeIf { it.listId == targetPlaylistId }?.bundles?.size?.toString()
                        }
                        val channelTabText = when {
                            targetStationDetails != null && channelCount != null ->
                                stringResource(R.string.lineup_tab_station, channelCount)
                            targetStationDetails != null || (resolvingChannel && stationExpected) ->
                                stringResource(R.string.lineup_tab_station_plain)
                            channelCount != null -> stringResource(R.string.lineup_tab_playlist, channelCount)
                            else -> stringResource(R.string.lineup_tab_playlist_plain)
                        }
                        val upNextTabText = stringResource(R.string.lineup_tab_up_next, upNextCount)
                        ConnectedSingleChoiceGroup(
                            options = listOf(0, 1),
                            selected = selectedTab,
                            onSelect = { selectedTab = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("lineup_channel_switcher")
                        ) { opt ->
                            Text(
                                text = if (opt == 0) channelTabText else upNextTabText,
                                style = Typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(listModifier)
                    ) {
                        val playlist = targetPlaylist
                        val undo = pendingUndo
                        // The one Undo pattern: a strip in the changed row's place (see LineupUndo), else at the top.
                        fun LazyListScope.undoStrip() {
                            if (undo == null) return
                            item(key = "UNDO_${undo.id}", contentType = "undo") {
                                ScannerUndoStrip(
                                    key = undo.id,
                                    message = undo.message,
                                    detail = undo.detail,
                                    accent = undo.accent,
                                    icon = undo.icon,
                                    onUndo = { performUndo(undo) },
                                    onTimeout = { if (pendingUndo?.id == undo.id) pendingUndo = null },
                                    deadlineElapsedMs = undo.deadlineElapsedMs,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 6.dp)
                                        .animateItem(
                                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                            fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                        )
                                )
                            }
                        }

                        // (row id, strip above it) for a list showing [rowIds]; null: the strip goes on top.
                        fun undoAnchorIn(rowIds: List<String>): Pair<String, Boolean>? {
                            val u = undo ?: return null
                            u.anchorBefore?.takeIf { it in rowIds }?.let { return it to true }
                            u.anchorAfter?.takeIf { it in rowIds }?.let { return it to false }
                            return null
                        }
                        // Rows, with the Undo strip spliced in at [anchor] when it's one of them. Indexes passed to
                        // [row] stay the rows' own.
                        fun <T> LazyListScope.rowsWithUndo(
                            rows: List<T>,
                            idOf: (T) -> String,
                            keyOf: (T) -> Any,
                            anchor: Pair<String, Boolean>?,
                            row: @Composable LazyItemScope.(Int, T) -> Unit
                        ) {
                            val at = anchor?.let { (id, above) ->
                                rows.indexOfFirst { idOf(it) == id }.takeIf { it >= 0 }?.let { if (above) it else it + 1 }
                            }
                            if (at == null) {
                                itemsIndexed(rows, key = { _, r -> keyOf(r) }, contentType = { _, _ -> "row" }) { i, r -> row(i, r) }
                                return
                            }
                            itemsIndexed(rows.subList(0, at), key = { _, r -> keyOf(r) }, contentType = { _, _ -> "row" }) { i, r -> row(i, r) }
                            undoStrip()
                            itemsIndexed(rows.subList(at, rows.size), key = { _, r -> keyOf(r) }, contentType = { _, _ -> "row" }) { i, r ->
                                row(at + i, r)
                            }
                        }

                        AnimatedContent(
                            targetState = when {
                                resolvingChannel -> if (selectedTab == 0) -1 else 1
                                hasChannelTab -> selectedTab
                                else -> 1
                            },
                            transitionSpec = AppMotion.contentSwap(),
                            label = "lineupTabSwitch"
                        ) { activeTab ->
                            when {
                                activeTab == -1 -> Box(Modifier.fillMaxWidth().padding(16.dp)) { LineupLoadingRow() }

                                activeTab == 0 && targetStationDetails != null -> {
                                    val st = targetStationDetails
                                    val pal = stationPalette
                                    val isThisStationActive = activeSource is ActivePlaybackSource.Station &&
                                        activeSource.stationId == st.station.id
                                    val lineup = stationLineup?.takeIf { it.station.id == st.station.id }
                                    val onAirId = if (isThisStationActive) playerVm.metadataEpisodeId else null
                                    val primary = lineup?.primaryItems.orEmpty()
                                        .filterNot { it.bundle.episode.id in locallySkipped }
                                    val continuation = lineup?.continuationItems.orEmpty()
                                        .filterNot { it.bundle.episode.id in locallySkipped }
                                        .take(CONTINUATION_ROWS)
                                    val skippedToday = lineup?.dismissedToday.orEmpty()
                                    val queuedNextLabel = stringResource(R.string.lineup_section_queued_next)
                                    val comingUpLabel = stringResource(R.string.lineup_section_coming_up)
                                    // Detours (QUEUED NEXT) come right after the on-air episode in the engine's order.
                                    val segments: List<Pair<String?, List<StationLineupItem>>> = run {
                                        val first = primary.indexOfFirst { it.kind == LineupEntryKind.DETOUR }
                                        val last = primary.indexOfLast { it.kind == LineupEntryKind.DETOUR }
                                        if (first < 0) {
                                            listOf(null to primary)
                                        } else {
                                            listOf(
                                                null to primary.subList(0, first),
                                                queuedNextLabel to primary.subList(first, last + 1),
                                                comingUpLabel to primary.subList(last + 1, primary.size)
                                            ).filter { it.second.isNotEmpty() }
                                        }
                                    }

                                    @Composable
                                    fun StationEpisodeRow(
                                        item: StationLineupItem,
                                        index: Int,
                                        count: Int,
                                        isContinuation: Boolean,
                                        modifier: Modifier
                                    ) {
                                        val bundle = item.bundle
                                        val epId = bundle.episode.id
                                        val title = bundle.episode.title
                                        val isOnAir = onAirId == epId
                                        val isDetour = item.kind == LineupEntryKind.DETOUR && !isOnAir
                                        // On air and persistent skips: "Skip episode".
                                        // Daily wait-for-new rows: "Wait for new".
                                        val skipReturn = skipReturnNow(st.station.dayStartHour)
                                        val isWaitingForNew = !isDetour && !isOnAir && item.expectedNewAt != null
                                        val actionLabel = when {
                                            isOnAir -> stringResource(R.string.lineup_action_skip_episode)
                                            isDetour -> stringResource(R.string.lineup_action_remove_from_queue)
                                            isWaitingForNew -> stringResource(R.string.lineup_action_wait_for_new)
                                            else -> stringResource(R.string.lineup_action_skip_episode)
                                        }
                                        val actionDescription = when {
                                            isOnAir -> stringResource(R.string.lineup_action_skip_episode_named, title)
                                            isDetour -> stringResource(R.string.lineup_action_remove_from_queue_named, title)
                                            isWaitingForNew -> skipTexts.skipAction(skipReturn, title)
                                            else -> stringResource(R.string.lineup_action_skip_episode_named, title)
                                        }
                                        // Backlog rows say "Next in series"; an older episode's release date says the rest.
                                        val reason = if (isContinuation && item.showType == ResolvedShowType.SERIAL) {
                                            stringResource(R.string.lineup_meta_next_in_series)
                                        } else {
                                            null
                                        }
                                        val latestItem by rememberUpdatedState(item)
                                        val latestStation by rememberUpdatedState(st)
                                        LineupSwipeBox(
                                            label = actionLabel,
                                            icon = if (isDetour) Icons.Rounded.PlaylistRemove else Icons.Rounded.SkipNext,
                                            destructive = false,
                                            resetKey = epId to refreshNonce,
                                            onSwiped = {
                                                skipStationRow(
                                                    latestStation,
                                                    latestItem,
                                                    latestItem.kind == LineupEntryKind.DETOUR,
                                                    pal.accent
                                                )
                                            },
                                            shape = ListItemDefaults.segmentedShapes(index, count).shape,
                                            modifier = modifier
                                        ) {
                                            LineupRow(
                                                bundle = bundle,
                                                showName = item.podcast.fetchTitle(),
                                                index = index,
                                                count = count,
                                                containerColor = if (isOnAir) pal.container else Color.Unspecified,
                                                tag = if (isOnAir) onAirTag(pal.accentText, playerVm.isPlaying, motionEnabled) else null,
                                                freshLabel = if (item.freshBadge != null) freshChipLabel(bundle.episode.pubDateMs) else null,
                                                waitLabel = when {
                                                    isOnAir && waitingEpisodeId == epId -> onAirWaitLabel(waitingForWifi)
                                                    else -> item.expectedNewAt?.let(skipTexts::waitChip)
                                                },
                                                meta = lineupRowMeta(
                                                    bundle,
                                                    item.adjustedRemainingSec.takeIf { it > 0 },
                                                    reason,
                                                    withReleaseAge = item.freshBadge == null
                                                ),
                                                action = LineupRowAction(
                                                    label = if (!isDetour && !isOnAir && item.expectedNewAt != null) {
                                                        stringResource(R.string.lineup_action_wait_for_new)
                                                    } else {
                                                        actionLabel
                                                    },
                                                    contentDescription = actionDescription,
                                                    icon = when {
                                                        isDetour -> Icons.Rounded.PlaylistRemove
                                                        !isOnAir && item.expectedNewAt != null -> Icons.Rounded.Schedule
                                                        else -> Icons.Rounded.SkipNext
                                                    },
                                                    onClick = { skipStationRow(st, item, item.kind == LineupEntryKind.DETOUR, pal.accent) }
                                                ),
                                                secondaryAction = if (isOnAir) {
                                                    markPlayedAction(title, true) {
                                                        markPlayedOnAir(pal.accent, epId, TAB_CHANNEL_STATION, epId)
                                                    }
                                                } else {
                                                    null
                                                },
                                                extraMenuItems = if (isOnAir) {
                                                    emptyList()
                                                } else {
                                                    listOf(
                                                        LineupMenuItem(
                                                            stringResource(R.string.lineup_action_mark_played),
                                                            Icons.Rounded.Done
                                                        ) {
                                                            markPlayedUpcoming(bundle, pal.accent, epId, TAB_CHANNEL_STATION, epId, false)
                                                        }
                                                    )
                                                },
                                                onClick = if (isOnAir) togglePlayPause else { { playStationEpisode(st, bundle) } },
                                                onClickLabel = rowClickLabel(isOnAir, playerVm.isPlaying, tapUpNextToPlay),
                                                onOpenInfo = { openEpisodeDetails(bundle.episode.origin, epId) }
                                            )
                                        }
                                    }

                                    LazyColumn(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                                        contentPadding = PaddingValues(16.dp)
                                    ) {
                                        item(key = "ST_HEADER", contentType = "channel_header") {
                                            LineupHeader(
                                                title = headerTitle(isThisStationActive, st.station.name, lineup?.totalPrimaryAdjustedSec),
                                                supporting = if (st.station.downloadedOnly) {
                                                    stringResource(R.string.lineup_station_downloaded_only)
                                                } else {
                                                    null
                                                },
                                                trailing = onEditStation?.let { edit ->
                                                    {
                                                        IconButton(
                                                            onClick = { edit(st) },
                                                            modifier = Modifier.testTag("lineup_edit_station_button")
                                                        ) {
                                                            Icon(
                                                                Icons.Rounded.Edit,
                                                                contentDescription = stringResource(R.string.lineup_action_edit_station)
                                                            )
                                                        }
                                                    }
                                                },
                                                button = if (!isThisStationActive && (primary.isNotEmpty() || continuation.isNotEmpty())) {
                                                    {
                                                        WideTonalButton(
                                                            text = stringResource(R.string.scanner_action_tune_in),
                                                            testTag = "lineup_tune_station_button",
                                                            onClick = {
                                                                playerVm.tuneSource(
                                                                    PlaybackStatePrefs.stationSource(st.station.id),
                                                                    autoPlay = true
                                                                )
                                                            }
                                                        )
                                                    }
                                                } else {
                                                    null
                                                }
                                            )
                                        }
                                        val stationRowIds = primary.map { it.bundle.episode.id } +
                                            continuation.map { it.bundle.episode.id }
                                        shownRowIds[TAB_CHANNEL_STATION] = stationRowIds
                                        val stationAnchor = undoAnchorIn(stationRowIds)
                                        if (stationAnchor == null) undoStrip()

                                        if (lineup == null) {
                                            item(key = "ST_LOADING", contentType = "loading") { LineupLoadingRow() }
                                        } else {
                                            if (primary.isEmpty()) {
                                                item(key = "ST_EMPTY", contentType = "empty") {
                                                    val rollover = if (lineup.effectiveFallback == StationFallback.ROLLOVER_STATION) {
                                                        allStations.firstOrNull {
                                                            it.station.id == st.station.rolloverStationId && it.station.id != st.station.id
                                                        }
                                                    } else {
                                                        null
                                                    }
                                                    val keepsPlaying = lineup.effectiveFallback == StationFallback.KEEP_PLAYING &&
                                                        (continuation.isNotEmpty() || lineup.hasInfiniteContinuation)
                                                    when {
                                                        keepsPlaying -> EmptyLineup(
                                                            title = stringResource(R.string.lineup_empty_keep_playing_title),
                                                            body = stringResource(R.string.lineup_empty_keep_playing_body, st.station.name)
                                                        )
                                                        rollover != null -> EmptyLineup(
                                                            title = stringResource(R.string.lineup_empty_station_title),
                                                            body = stringResource(R.string.lineup_empty_rollover_body, rollover.station.name)
                                                        ) {
                                                            FilledTonalButton(
                                                                onClick = {
                                                                    playerVm.tuneSource(
                                                                        PlaybackStatePrefs.stationSource(rollover.station.id),
                                                                        autoPlay = true
                                                                    )
                                                                },
                                                                modifier = Modifier
                                                                    .heightIn(min = 48.dp)
                                                                    .testTag("lineup_tune_rollover_button")
                                                            ) {
                                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                                Spacer(Modifier.width(6.dp))
                                                                Text(stringResource(R.string.scanner_action_tune_in))
                                                            }
                                                        }
                                                        else -> EmptyLineup(
                                                            title = stringResource(R.string.lineup_empty_station_title),
                                                            body = stringResource(R.string.lineup_empty_station_body, st.station.name)
                                                        )
                                                    }
                                                }
                                            }
                                            segments.forEach { (header, items) ->
                                                if (header != null) {
                                                    item(key = "ST_SECTION_$header", contentType = "section_header") {
                                                        LineupSectionHeader(text = header, color = pal.accentText, caps = true)
                                                    }
                                                }
                                                rowsWithUndo(
                                                    rows = items,
                                                    idOf = { it.bundle.episode.id },
                                                    keyOf = { "p_${it.bundle.episode.id}" },
                                                    anchor = stationAnchor
                                                ) { idx, item ->
                                                    StationEpisodeRow(
                                                        item = item,
                                                        index = idx,
                                                        count = items.size,
                                                        isContinuation = false,
                                                        modifier = Modifier.animateItem(
                                                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                                            fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                                        )
                                                    )
                                                }
                                            }

                                            if (continuation.isNotEmpty()) {
                                                item(key = "ST_CONT_HEADER", contentType = "section_header") {
                                                    LineupSectionHeader(
                                                        text = stringResource(R.string.lineup_section_more_unplayed),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                rowsWithUndo(
                                                    rows = continuation,
                                                    idOf = { it.bundle.episode.id },
                                                    keyOf = { "c_${it.bundle.episode.id}" },
                                                    anchor = stationAnchor
                                                ) { idx, item ->
                                                    StationEpisodeRow(
                                                        item = item,
                                                        index = idx,
                                                        count = continuation.size,
                                                        isContinuation = true,
                                                        modifier = Modifier.animateItem(
                                                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                                            fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                                        )
                                                    )
                                                }
                                            }

                                            if (primary.isNotEmpty() && continuation.isEmpty()) {
                                                when (lineup.effectiveFallback) {
                                                    StationFallback.RETURN_TO_UP_NEXT -> {
                                                        item(key = "ST_END_HEADER", contentType = "section_header") {
                                                            LineupSectionHeader(
                                                                text = stringResource(R.string.lineup_when_station_finishes),
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                        item(key = "ST_END_UP_NEXT", contentType = "continuation_footer") {
                                                            val hasQueue = upNextCount > 0
                                                            Surface(
                                                                onClick = { if (hasQueue) selectedTab = 1 },
                                                                enabled = hasQueue,
                                                                shape = RoundedCornerShape(14.dp),
                                                                color = if (hasQueue) {
                                                                    pal.accent.copy(alpha = 0.10f)
                                                                } else {
                                                                    MaterialTheme.colorScheme.surfaceContainer
                                                                },
                                                                border = BorderStroke(
                                                                    1.dp,
                                                                    if (hasQueue) {
                                                                        pal.accent.copy(alpha = 0.28f)
                                                                    } else {
                                                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                                                    }
                                                                ),
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .testTag("lineup_continuation_up_next")
                                                            ) {
                                                                Row(
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                                ) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .size(36.dp)
                                                                            .clip(RoundedCornerShape(10.dp))
                                                                            .background(
                                                                                if (hasQueue) {
                                                                                    pal.accent.copy(alpha = 0.18f)
                                                                                } else {
                                                                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                                                                }
                                                                            ),
                                                                        contentAlignment = Alignment.Center
                                                                    ) {
                                                                        Icon(
                                                                            imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                                            contentDescription = null,
                                                                            tint = if (hasQueue) pal.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                                                                            modifier = Modifier.size(20.dp)
                                                                        )
                                                                    }
                                                                    Column(modifier = Modifier.weight(1f)) {
                                                                        Text(
                                                                            text = stringResource(R.string.lineup_footer_then_up_next),
                                                                            style = MaterialTheme.typography.titleSmall,
                                                                            color = MaterialTheme.colorScheme.onSurface,
                                                                            maxLines = 1,
                                                                            overflow = TextOverflow.Ellipsis
                                                                        )
                                                                        Text(
                                                                            text = if (hasQueue) {
                                                                                pluralStringResource(
                                                                                    R.plurals.lineup_footer_up_next_queued,
                                                                                    upNextCount,
                                                                                    upNextCount
                                                                                )
                                                                            } else {
                                                                                stringResource(R.string.lineup_footer_up_next_empty)
                                                                            },
                                                                            style = MaterialTheme.typography.bodySmall,
                                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                            maxLines = 2,
                                                                            overflow = TextOverflow.Ellipsis
                                                                        )
                                                                    }
                                                                    if (hasQueue) {
                                                                        Icon(
                                                                            imageVector = Icons.Rounded.ChevronRight,
                                                                            contentDescription = null,
                                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                            modifier = Modifier.size(20.dp)
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }

                                                    StationFallback.ROLLOVER_STATION -> {
                                                        val rollover = allStations.firstOrNull {
                                                            it.station.id == st.station.rolloverStationId && it.station.id != st.station.id
                                                        }
                                                        if (rollover != null) {
                                                            item(key = "ST_END_HEADER", contentType = "section_header") {
                                                                LineupSectionHeader(
                                                                    text = stringResource(R.string.lineup_when_station_finishes),
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                            }
                                                            item(key = "ST_END_ROLLOVER", contentType = "continuation_footer") {
                                                                val rolloverPal = ScannerPalette.deriveForTheme(rollover.station.accentColor)
                                                                Surface(
                                                                    onClick = {
                                                                        playerVm.tuneSource(
                                                                            PlaybackStatePrefs.stationSource(rollover.station.id),
                                                                            autoPlay = true
                                                                        )
                                                                    },
                                                                    shape = RoundedCornerShape(14.dp),
                                                                    color = rolloverPal.accent.copy(alpha = 0.10f),
                                                                    border = BorderStroke(1.dp, rolloverPal.accent.copy(alpha = 0.28f)),
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .testTag("lineup_continuation_rollover")
                                                                ) {
                                                                    Row(
                                                                        modifier = Modifier
                                                                            .fillMaxWidth()
                                                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                                                        verticalAlignment = Alignment.CenterVertically,
                                                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                                    ) {
                                                                        Box(
                                                                            modifier = Modifier
                                                                                .size(36.dp)
                                                                                .clip(RoundedCornerShape(10.dp))
                                                                                .background(rolloverPal.accent.copy(alpha = 0.18f)),
                                                                            contentAlignment = Alignment.Center
                                                                        ) {
                                                                            Icon(
                                                                                imageVector = ScannerIcons.resolve(rollover.station.iconId),
                                                                                contentDescription = null,
                                                                                tint = rolloverPal.accentText,
                                                                                modifier = Modifier.size(18.dp)
                                                                            )
                                                                        }
                                                                        Column(modifier = Modifier.weight(1f)) {
                                                                            Text(
                                                                                text = stringResource(
                                                                                    R.string.lineup_footer_then_station,
                                                                                    rollover.station.name
                                                                                ),
                                                                                style = MaterialTheme.typography.titleSmall,
                                                                                color = MaterialTheme.colorScheme.onSurface,
                                                                                maxLines = 1,
                                                                                overflow = TextOverflow.Ellipsis
                                                                            )
                                                                            Text(
                                                                                text = stringResource(R.string.lineup_footer_tap_to_tune),
                                                                                style = MaterialTheme.typography.bodySmall,
                                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                                maxLines = 1,
                                                                                overflow = TextOverflow.Ellipsis
                                                                            )
                                                                        }
                                                                        Icon(
                                                                            imageVector = Icons.Rounded.ChevronRight,
                                                                            contentDescription = null,
                                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                            modifier = Modifier.size(20.dp)
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }

                                                    StationFallback.STOP -> {
                                                        item(key = "ST_END_STOP", contentType = "continuation_footer") {
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .padding(top = 12.dp, bottom = 4.dp),
                                                                horizontalArrangement = Arrangement.Center,
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Rounded.Stop,
                                                                    contentDescription = null,
                                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    modifier = Modifier.size(16.dp)
                                                                )
                                                                Spacer(Modifier.width(6.dp))
                                                                Text(
                                                                    text = stringResource(R.string.lineup_footer_stops_after_last),
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                            }
                                                        }
                                                    }

                                                    StationFallback.KEEP_PLAYING -> Unit
                                                }
                                            }

                                            if (skippedToday.isNotEmpty()) {
                                                item(key = "ST_SKIPPED_HEADER", contentType = "section_header") {
                                                    LineupSectionHeader(
                                                        text = stringResource(R.string.lineup_section_skipped_today, skippedToday.size),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        trailing = if (skippedToday.any { it.expiresDaily }) {
                                                            skipTexts.resets(skipReturnNow(st.station.dayStartHour))
                                                        } else {
                                                            null
                                                        }
                                                    )
                                                }
                                                itemsIndexed(
                                                    items = skippedToday,
                                                    key = { _, d -> "d_${d.bundle.episode.id}" },
                                                    contentType = { _, _ -> "row" }
                                                ) { idx, d ->
                                                    val bundle = d.bundle
                                                    LineupRow(
                                                        modifier = Modifier.animateItem(
                                                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                                            fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                                        ),
                                                        bundle = bundle,
                                                        showName = d.podcast?.fetchTitle() ?: bundle.episode.podcastTitle,
                                                        index = idx,
                                                        count = skippedToday.size,
                                                        dimmed = true,
                                                        meta = lineupRowMeta(bundle, null, null),
                                                        action = LineupRowAction(
                                                            label = stringResource(R.string.lineup_action_restore),
                                                            contentDescription = stringResource(
                                                                R.string.lineup_action_restore_named,
                                                                bundle.episode.title
                                                            ),
                                                            icon = Icons.Rounded.Restore,
                                                            showAsText = true,
                                                            onClick = { restoreSkipped(st.station.id, bundle.episode.id) }
                                                        ),
                                                        onClick = { openEpisodeDetails(bundle.episode.origin, bundle.episode.id) },
                                                        onClickLabel = stringResource(R.string.lineup_action_open_episode),
                                                        onOpenInfo = { openEpisodeDetails(bundle.episode.origin, bundle.episode.id) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                activeTab == 0 && playlist != null -> {
                                    val pal = playlistPalette
                                    val isThisPlaylistActive = activeSource is ActivePlaybackSource.Playlist &&
                                        activeSource.listId == playlist.id
                                    val load = playlistLoad?.takeIf { it.listId == playlist.id }
                                    val bundles = load?.bundles.orEmpty()
                                    val onAirId = if (isThisPlaylistActive) playerVm.metadataEpisodeId else null

                                    LazyColumn(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                                        contentPadding = PaddingValues(16.dp)
                                    ) {
                                        item(key = "PL_HEADER", contentType = "channel_header") {
                                            LineupHeader(
                                                title = headerTitle(isThisPlaylistActive, playlistName, load?.totalSec),
                                                supporting = load?.let {
                                                    pluralStringResource(R.plurals.lineup_playlist_status, it.bundles.size, it.bundles.size)
                                                },
                                                trailing = null,
                                                button = if (!isThisPlaylistActive && bundles.isNotEmpty()) {
                                                    {
                                                        WideTonalButton(
                                                            text = stringResource(R.string.scanner_action_tune_in),
                                                            testTag = "lineup_tune_playlist_button",
                                                            onClick = {
                                                                playerVm.tuneSource(
                                                                    PlaybackStatePrefs.listSource(playlist.id),
                                                                    autoPlay = true
                                                                )
                                                            }
                                                        )
                                                    }
                                                } else {
                                                    null
                                                }
                                            )
                                        }
                                        val playlistRowIds = bundles.map { it.episode.id }
                                        shownRowIds[TAB_CHANNEL_PLAYLIST] = playlistRowIds
                                        val playlistAnchor = undoAnchorIn(playlistRowIds)
                                        if (playlistAnchor == null) undoStrip()

                                        if (load == null) {
                                            item(key = "PL_LOADING", contentType = "loading") { LineupLoadingRow() }
                                        } else if (bundles.isEmpty()) {
                                            item(key = "PL_EMPTY", contentType = "empty") {
                                                EmptyLineup(
                                                    title = stringResource(R.string.lineup_empty_playlist_title),
                                                    body = stringResource(R.string.lineup_empty_playlist_body, playlistName)
                                                )
                                            }
                                        } else {
                                            rowsWithUndo(
                                                rows = bundles,
                                                idOf = { it.episode.id },
                                                keyOf = { "pl_${it.episode.id}" },
                                                anchor = playlistAnchor
                                            ) { idx, bundle ->
                                                val epId = bundle.episode.id
                                                val isOnAir = onAirId == epId
                                                LineupRow(
                                                    modifier = Modifier.animateItem(
                                                        fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                                        placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                                        fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                                    ),
                                                    bundle = bundle,
                                                    showName = bundle.episode.podcastTitle,
                                                    index = idx,
                                                    count = bundles.size,
                                                    containerColor = if (isOnAir) pal.container else Color.Unspecified,
                                                    tag = if (isOnAir) onAirTag(pal.accentText, playerVm.isPlaying, motionEnabled) else null,
                                                    waitLabel = if (isOnAir && waitingEpisodeId == epId) onAirWaitLabel(waitingForWifi) else null,
                                                    meta = lineupRowMeta(bundle, null, null),
                                                    action = if (isOnAir) {
                                                        LineupRowAction(
                                                            label = stringResource(R.string.lineup_action_skip_episode),
                                                            contentDescription = stringResource(
                                                                R.string.lineup_action_skip_episode_named,
                                                                bundle.episode.title
                                                            ),
                                                            icon = Icons.Rounded.SkipNext,
                                                            onClick = { skipOnAir(pal.accent, null, null, TAB_CHANNEL_PLAYLIST, epId) }
                                                        )
                                                    } else {
                                                        null
                                                    },
                                                    secondaryAction = if (isOnAir) {
                                                        markPlayedAction(bundle.episode.title, true) {
                                                            markPlayedOnAir(pal.accent, null, TAB_CHANNEL_PLAYLIST, epId)
                                                        }
                                                    } else {
                                                        null
                                                    },
                                                    extraMenuItems = if (isOnAir) {
                                                        emptyList()
                                                    } else {
                                                        listOf(
                                                            LineupMenuItem(
                                                                stringResource(R.string.lineup_action_mark_played),
                                                                Icons.Rounded.Done
                                                            ) {
                                                                markPlayedUpcoming(bundle, pal.accent, epId, TAB_CHANNEL_PLAYLIST, epId, false)
                                                            }
                                                        )
                                                    },
                                                    onClick = if (isOnAir) togglePlayPause else { { playPlaylistEpisode(playlist.id, bundle) } },
                                                    onClickLabel = rowClickLabel(isOnAir, playerVm.isPlaying, tapUpNextToPlay),
                                                    onOpenInfo = { openEpisodeDetails(bundle.episode.origin, epId) }
                                                )
                                            }
                                        }
                                    }
                                }

                                else -> {
                                    val pal = upNextPalette
                                    val head = upNextHead
                                    val headOffset = if (head != null) 1 else 0
                                    val total = headOffset + localUpNext.size
                                    val hasAny = total > 0

                                    val upNextListState = rememberLazyListState()
                                    val upNextReorderState = rememberReorderableLazyListState(upNextListState) { from, to ->
                                        // By key: the header, Undo strip and first row aren't part of the queue.
                                        val fromQ = localUpNext.indexOfFirst { upNextKey(it) == from.key }
                                        val toQ = localUpNext.indexOfFirst { upNextKey(it) == to.key }
                                        if (fromQ >= 0 && toQ >= 0 && fromQ != toQ) {
                                            if (dragFromIdx == -1) dragFromIdx = fromQ
                                            dragToIdx = toQ
                                            localUpNext.add(toQ, localUpNext.removeAt(fromQ))
                                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                        }
                                    }

                                    LazyColumn(
                                        state = upNextListState,
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                                        contentPadding = PaddingValues(16.dp)
                                    ) {
                                        item(key = "UN_HEADER", contentType = "channel_header") {
                                            LineupHeader(
                                                title = headerTitle(isUpNextActive, upNextName, upNextTotalSec.takeIf { hasAny }),
                                                supporting = if (!isUpNextActive && hasAny) {
                                                    stringResource(R.string.lineup_up_next_saved_note)
                                                } else {
                                                    null
                                                },
                                                trailing = if (localUpNext.isNotEmpty()) {
                                                    {
                                                        TextButton(
                                                            onClick = { showClearAllConfirm = true },
                                                            modifier = Modifier
                                                                .heightIn(min = 48.dp)
                                                                .testTag("lineup_clear_up_next_button")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.ClearAll,
                                                                contentDescription = stringResource(R.string.lineup_action_clear_up_next),
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                            Spacer(Modifier.width(6.dp))
                                                            Text(stringResource(R.string.lineup_action_clear))
                                                        }
                                                    }
                                                } else {
                                                    null
                                                },
                                                button = if (!isUpNextActive && hasAny) {
                                                    {
                                                        WideTonalButton(
                                                            text = stringResource(R.string.lineup_action_switch_to_up_next),
                                                            testTag = "lineup_switch_to_up_next_button",
                                                            onClick = {
                                                                playerVm.tuneSource(PlaybackStatePrefs.SOURCE_UP_NEXT, autoPlay = true)
                                                            }
                                                        )
                                                    }
                                                } else {
                                                    null
                                                }
                                            )
                                        }
                                        val upNextRowIds = listOfNotNull(head?.bundle?.episode?.id) + localUpNext.map { it.episode.id }
                                        shownRowIds[TAB_UP_NEXT] = upNextRowIds
                                        // Never above the first row: nothing was removed before it.
                                        val upNextAnchor = undoAnchorIn(upNextRowIds)
                                            ?.takeUnless { it.second && it.first == upNextRowIds.firstOrNull() }
                                        if (upNextAnchor == null) undoStrip()

                                        if (!upNextLoaded && localUpNext.isEmpty()) {
                                            item(key = "UN_LOADING", contentType = "loading") { LineupLoadingRow() }
                                        } else if (!hasAny) {
                                            item(key = "UN_EMPTY", contentType = "empty") {
                                                EmptyLineup(
                                                    title = stringResource(R.string.lineup_empty_up_next_title),
                                                    body = stringResource(R.string.lineup_empty_up_next_body)
                                                )
                                            }
                                        } else {
                                            if (head != null) {
                                                item(key = "UN_HEAD_${head.bundle.episode.id}", contentType = "row") {
                                                    val bundle = head.bundle
                                                    val isOnAir = head.kind == UpNextHeadKind.ON_AIR
                                                    LineupRow(
                                                        modifier = Modifier.animateItem(
                                                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                                            fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                                        ),
                                                        bundle = bundle,
                                                        showName = bundle.episode.podcastTitle,
                                                        index = 0,
                                                        count = total,
                                                        containerColor = if (isOnAir) pal.container else Color.Unspecified,
                                                        tag = if (isOnAir) {
                                                            onAirTag(pal.accentText, playerVm.isPlaying, motionEnabled)
                                                        } else {
                                                            LineupRowTag(
                                                                text = stringResource(R.string.lineup_tag_in_progress),
                                                                color = MaterialTheme.colorScheme.secondary
                                                            )
                                                        },
                                                        waitLabel = if (isOnAir && waitingEpisodeId == bundle.episode.id) {
                                                            onAirWaitLabel(waitingForWifi)
                                                        } else {
                                                            null
                                                        },
                                                        meta = lineupRowMeta(bundle, null, null),
                                                        action = if (isOnAir) {
                                                            markPlayedAction(bundle.episode.title, localUpNext.isNotEmpty()) {
                                                                markPlayedOnAir(pal.accent, null, TAB_UP_NEXT, bundle.episode.id)
                                                            }
                                                        } else {
                                                            null
                                                        },
                                                        onClick = if (isOnAir) togglePlayPause else { { playUpNextEpisode(bundle) } },
                                                        onClickLabel = rowClickLabel(isOnAir, playerVm.isPlaying, tapUpNextToPlay),
                                                        onOpenInfo = { openEpisodeDetails(bundle.episode.origin, bundle.episode.id) }
                                                    )
                                                }
                                                // The first queued row was removed: its strip sits right under this one.
                                                if (upNextAnchor?.first == head.bundle.episode.id) undoStrip()
                                            }
                                            rowsWithUndo(
                                                rows = localUpNext,
                                                idOf = { it.episode.id },
                                                keyOf = { upNextKey(it) },
                                                anchor = upNextAnchor?.takeIf { it.first != head?.bundle?.episode?.id }
                                            ) { queueIdx, bundle ->
                                                val itemKey = upNextKey(bundle)
                                                ReorderableItem(
                                                    state = upNextReorderState,
                                                    key = itemKey
                                                ) {
                                                    var menuOpen by remember { mutableStateOf(false) }
                                                    val latestBundle by rememberUpdatedState(bundle)
                                                    // The whole row is a long-press drag handle AND clickable: a long press that
                                                    // never moves consumes nothing, so the row's tap fired on release and played the
                                                    // episode instead of opening the menu. Taps are ignored during a drag gesture
                                                    // and just after it.
                                                    val clickGuardUntil = remember { longArrayOf(0L) }
                                                    val startDrag: () -> Unit = {
                                                        clickGuardUntil[0] = Long.MAX_VALUE
                                                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                        isDragging = true
                                                        dragFromIdx = -1
                                                        dragToIdx = -1
                                                    }
                                                    val handleModifier = Modifier.draggableHandle(
                                                        onDragStarted = { startDrag() },
                                                        onDragStopped = {
                                                            clickGuardUntil[0] = android.os.SystemClock.uptimeMillis() + 400
                                                            commitDragReorder()
                                                        }
                                                    )
                                                    val title = bundle.episode.title
                                                    val removeLabel = stringResource(R.string.lineup_action_remove_from_up_next)
                                                    val moveUpLabel = stringResource(R.string.lineup_action_move_up)
                                                    val moveDownLabel = stringResource(R.string.lineup_action_move_down)
                                                    LineupSwipeBox(
                                                        label = stringResource(R.string.lineup_swipe_remove),
                                                        icon = Icons.Rounded.PlaylistRemove,
                                                        destructive = true,
                                                        resetKey = itemKey,
                                                        onSwiped = { removeFromUpNext(latestBundle) },
                                                        shape = ListItemDefaults.segmentedShapes(queueIdx + headOffset, total).shape
                                                    ) {
                                                        LineupRow(
                                                            modifier = Modifier
                                                                .animateItem(
                                                                    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                                                    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                                                    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
                                                                )
                                                                .longPressDraggableHandle(
                                                                    onDragStarted = { startDrag() },
                                                                    onDragStopped = {
                                                                        // A long press that never moved opens the row menu instead.
                                                                        clickGuardUntil[0] = android.os.SystemClock.uptimeMillis() + 400
                                                                        val moved = dragFromIdx >= 0
                                                                        commitDragReorder()
                                                                        if (!moved) menuOpen = true
                                                                    }
                                                                ),
                                                            leading = {
                                                                Box(
                                                                    modifier = handleModifier.size(48.dp),
                                                                    contentAlignment = Alignment.Center
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Icons.Rounded.DragHandle,
                                                                        contentDescription = null,
                                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                        modifier = Modifier.size(24.dp)
                                                                    )
                                                                }
                                                            },
                                                            bundle = bundle,
                                                            showName = bundle.episode.podcastTitle,
                                                            index = queueIdx + headOffset,
                                                            count = total,
                                                            meta = lineupRowMeta(bundle, null, null),
                                                            action = LineupRowAction(
                                                                label = removeLabel,
                                                                contentDescription = stringResource(
                                                                    R.string.lineup_action_remove_from_up_next_named,
                                                                    title
                                                                ),
                                                                icon = Icons.Rounded.PlaylistRemove,
                                                                onClick = { removeFromUpNext(bundle) }
                                                            ),
                                                            // The same moves as drag, for TalkBack and the menu.
                                                            extraMenuItems = listOfNotNull(
                                                                LineupMenuItem(
                                                                    stringResource(R.string.lineup_action_mark_played),
                                                                    Icons.Rounded.Done
                                                                ) {
                                                                    markPlayedUpcoming(bundle, pal.accent, bundle.episode.id, TAB_UP_NEXT, bundle.episode.id, true)
                                                                },
                                                                if (queueIdx > 0) {
                                                                    LineupMenuItem(moveUpLabel, Icons.Rounded.ArrowUpward) {
                                                                        moveUpNext(queueIdx, queueIdx - 1)
                                                                    }
                                                                } else {
                                                                    null
                                                                },
                                                                if (queueIdx < localUpNext.lastIndex) {
                                                                    LineupMenuItem(moveDownLabel, Icons.Rounded.ArrowDownward) {
                                                                        moveUpNext(queueIdx, queueIdx + 1)
                                                                    }
                                                                } else {
                                                                    null
                                                                }
                                                            ),
                                                            longPressOpensMenu = false,
                                                            menuExpanded = menuOpen,
                                                            onMenuExpandedChange = { menuOpen = it },
                                                            onClick = {
                                                                if (android.os.SystemClock.uptimeMillis() >= clickGuardUntil[0]) {
                                                                    playUpNextEpisode(bundle)
                                                                }
                                                            },
                                                            onClickLabel = rowClickLabel(false, playerVm.isPlaying, tapUpNextToPlay),
                                                            onOpenInfo = { openEpisodeDetails(bundle.episode.origin, bundle.episode.id) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearAllConfirm) {
        val queued = localUpNext.size
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text(stringResource(R.string.lineup_clear_dialog_title)) },
            text = { Text(pluralStringResource(R.plurals.lineup_clear_dialog_body, queued, queued)) },
            dismissButton = {
                TextButton(
                    onClick = { showClearAllConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.lineup_action_cancel)) }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        showClearAllConfirm = false
                        if (PlaybackStatePrefs.isUpNextActive(context)) {
                            playerVm.clearQueue()
                        } else {
                            scope.launch(Dispatchers.IO) {
                                db.playbackQueue().replaceQueue(emptyList())
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.lineup_action_clear)) }
            }
        )
    }
}

private fun upNextKey(bundle: PodcastEpisodeBundle): String = "q_${bundle.episode.id}"

/** Lineup-relevant station state, without the resume pointer and timestamps every episode start rewrites. */
private fun stationLineupKey(d: StationWithDetails): Any =
    d.copy(station = d.station.copy(resumeEpisodeId = null, updatedAt = 0L))

private fun remainingSec(bundle: PodcastEpisodeBundle): Int =
    if (bundle.playState?.played == true) 0
    else (bundle.episode.duration - (bundle.playState?.state ?: 0)).coerceAtLeast(0)

/** Listening time left for [bundles] at each show's playback speed. */
private fun listeningSec(bundles: List<PodcastEpisodeBundle>, prefs: Preferences): Int {
    val global = (prefs[SettingsKeys.BEHAVIOR_PLAYER_PLAYBACK_SPEED] ?: 1f).takeIf { it > 0f } ?: 1f
    var total = 0.0
    for (b in bundles) {
        val perShow = prefs[floatPreferencesKey("podcast_speed_${b.episode.origin.hashCode()}")] ?: 0f
        total += remainingSec(b) / (if (perShow > 0f) perShow else global)
    }
    return total.toInt()
}

private suspend fun loadUpNext(
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    headId: String?,
    headKind: UpNextHeadKind,
    queueIds: List<String>
): UpNextLoad {
    val ids = (listOfNotNull(headId) + queueIds).distinct()
    val byId = if (ids.isEmpty()) {
        emptyMap()
    } else {
        ids.chunked(250).flatMap { db.podcastEpisodes().getByIds(it) }.associateBy { it.episode.id }
    }
    val head = headId?.let { byId[it] }?.let { UpNextHead(it, headKind) }
    val queue = queueIds.filter { it != headId }.distinct().mapNotNull { byId[it] }
    val prefs = settingsRepository.dataStore.data.first()
    return UpNextLoad(head, queue, listeningSec(listOfNotNull(head?.bundle) + queue, prefs))
}

/**
 * The station's lineup for the sheet. Settings are read once per load; detours, dismissals and the resume episode
 * come in the same batched episode load (no per-detour lookups). When the station skips ads automatically,
 * the times subtract the skipped-ad time of every shown episode, whatever the duration filter.
 */
private suspend fun loadStationLineup(
    context: Context,
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    st: StationWithDetails
): StationLineupResult {
    val prefs = settingsRepository.dataStore.data.first()
    val subscribedOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
    val podcasts = db.podcasts().allSync().filter { it.origin in subscribedOrigins }
    val neededOrigins = if (st.station.scopeEnum == StationScope.ALL_SHOWS) {
        podcasts.mapTo(HashSet()) { it.origin }
    } else {
        st.shows.mapTo(HashSet()) { it.origin }
    }
    val extraIds = buildList {
        st.station.resumeEpisodeId?.takeIf { it.isNotBlank() }?.let { add(it) }
        st.detours.forEach { add(it.episodeId) }
        st.dismissals.forEach { add(it.episodeId) }
    }
    val episodesByOrigin = PlaybackOrchestrator.loadEpisodesByOriginBatched(
        db = db,
        origins = neededOrigins,
        extraEpisodeIds = extraIds,
        downloadedOnly = st.station.downloadedOnly
    )
    val historyByOrigin = PlaybackOrchestrator.loadRecentHistoryByOrigin(db, neededOrigins)
    val heardAtByOrigin = PlaybackOrchestrator.loadHeardAtByOrigin(db)

    val globalSpeed = prefs[SettingsKeys.BEHAVIOR_PLAYER_PLAYBACK_SPEED] ?: 1f
    val podcastSpeeds = HashMap<String, Float>(episodesByOrigin.size)
    for (origin in episodesByOrigin.keys) {
        val speed = prefs[floatPreferencesKey("podcast_speed_${origin.hashCode()}")] ?: 0f
        if (speed > 0f) podcastSpeeds[origin] = speed
    }
    val speedFor: (PodcastModel) -> Float = { pod ->
        st.station.speed?.takeIf { it > 0f } ?: podcastSpeeds[pod.origin] ?: globalSpeed
    }
    val globalAdPolicy = runCatching {
        prefs[SettingsKeys.HUSHCAST_AD_POLICY_MODE]?.let { AdPolicyMode.valueOf(it) }
    }.getOrNull() ?: HushCastEngineBridge.defaultAdPolicy
    val stationAdPolicy = st.station.adPolicy?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() } ?: globalAdPolicy
    val autoSkipsAds = stationAdPolicy == AdPolicyMode.AUTO_SKIP

    // Selection needs readiness only to check downloads; ad savings never change which episodes are picked.
    val needsSelectionReadiness = st.station.downloadedOnly || st.station.durationFilterEnum != StationDurationFilter.ANY
    val selectionReadiness = if (needsSelectionReadiness) {
        PlaybackOrchestrator.computeReadinessMap(
            context = context,
            bundles = episodesByOrigin.values.flatten(),
            includeSponsorSavings = false,
            checkDiskFiles = st.station.downloadedOnly
        )
    } else {
        emptyMap()
    }
    val bleepedOrigins = db.localAudio().bleepedOrigins().toSet()
    fun build(readiness: Map<String, app.hushpod.scanner.EpisodeCleanReadiness>) = StationSelectionEngine.buildLineup(
        details = st,
        subscribedPodcasts = podcasts,
        episodesByOrigin = episodesByOrigin,
        historyByOrigin = historyByOrigin,
        heardAtSecByOrigin = heardAtByOrigin,
        bleepedOrigins = bleepedOrigins,
        readinessByEpisodeId = readiness,
        effectiveSpeedForPodcast = speedFor,
        continuationLimit = 8
    )
    val lineup = build(selectionReadiness)
    if (!autoSkipsAds) return lineup
    val shown = lineup.allPlayableItems.map { it.bundle }
    if (shown.isEmpty()) return lineup
    val withSavings = PlaybackOrchestrator.computeReadinessMap(
        context = context,
        bundles = shown,
        includeSponsorSavings = true,
        checkDiskFiles = st.station.downloadedOnly
    )
    if (withSavings.values.none { it.sponsorSkipSavingsSec > 0 }) return lineup
    return build(selectionReadiness + withSavings)
}

/** A tab header's clean two-line title metadata. */
private data class HeaderTitle(val name: String, val playing: Boolean, val time: String?)

/** Clean header title for the lineup sheet: "{name}" with "Playing · {time}" on the supporting line. */
@Composable
private fun headerTitle(playing: Boolean, name: String, totalSec: Int?): HeaderTitle {
    // Non-breaking spaces: "2 hr 8 min" never splits across lines.
    val time = totalSec?.takeIf { it > 0 }?.let { formatListeningTime(it).replace(' ', '\u00A0') }
    return HeaderTitle(name = name, playing = playing, time = time)
}

/**
 * A row's second line: "{reason} · 2d ago · 24 min" before playback starts, or
 * "{reason} · 2d ago · 24 min left" once started (never both full duration and remaining time).
 * The age is left out ([withReleaseAge] false) where the row already shows the "New today" chip.
 */
@Composable
internal fun lineupRowMeta(
    bundle: PodcastEpisodeBundle,
    adjustedRemainingSec: Int?,
    prefix: String?,
    withReleaseAge: Boolean = true
): String? {
    val released = if (withReleaseAge) releaseAgeLabel(bundle.episode.releasedAtMs).takeIf { it.isNotBlank() } else null
    val duration = bundle.episode.duration
    val length = if (duration > 0) {
        val started = (bundle.playState?.state ?: 0) > 0
        val displaySec = (adjustedRemainingSec ?: remainingSec(bundle)).takeIf { it > 0 } ?: duration
        if (started) {
            stringResource(R.string.lineup_time_left, formatListeningTime(displaySec))
        } else {
            formatListeningTime(displaySec)
        }
    } else {
        null
    }
    val parts = listOfNotNull(prefix, released, length)
    if (parts.isEmpty()) return null
    var out = parts.first()
    for (part in parts.drop(1)) out = stringResource(R.string.lineup_meta_join, out, part)
    return out
}

/** The On Air row's "Mark played & play next" ("Mark played" when nothing comes after it). */
@Composable
private fun markPlayedAction(title: String, playsNext: Boolean, onClick: () -> Unit) = LineupRowAction(
    label = stringResource(if (playsNext) R.string.lineup_action_mark_played_next else R.string.lineup_action_mark_played),
    contentDescription = stringResource(
        if (playsNext) R.string.lineup_action_mark_played_next_named else R.string.lineup_action_mark_played_named,
        title
    ),
    icon = Icons.Rounded.Done,
    onClick = onClick
)

@Composable
private fun onAirTag(accent: Color, isPlaying: Boolean, motionEnabled: Boolean) = LineupRowTag(
    text = stringResource(R.string.lineup_tag_on_air),
    color = accent,
    showEq = true,
    eqPlaying = isPlaying,
    eqAnimate = motionEnabled
)

@Composable
private fun onAirWaitLabel(waitingForWifi: Boolean): String = stringResource(
    if (waitingForWifi) R.string.lineup_chip_waiting_for_wifi else R.string.lineup_chip_checking_before_play
)

@Composable
private fun rowClickLabel(isOnAir: Boolean, isPlaying: Boolean, tapToPlay: Boolean): String = stringResource(
    when {
        isOnAir && isPlaying -> R.string.lineup_action_pause
        isOnAir -> R.string.lineup_action_play
        tapToPlay -> R.string.lineup_action_play_episode
        else -> R.string.lineup_action_open_episode
    }
)

/**
 * Header of every tab: the title takes the row's width and wraps to two lines (never cut by the trailing
 * action); the main button sits full-width underneath.
 */
@Composable
private fun LineupHeader(
    title: HeaderTitle,
    supporting: String?,
    trailing: (@Composable () -> Unit)?,
    button: (@Composable () -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title.name,
                    style = Typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                val supportingLine = listOfNotNull(
                    if (title.playing) stringResource(R.string.lineup_header_playing) else null,
                    title.time,
                    supporting
                ).joinToString(" · ").ifEmpty { null }
                if (supportingLine != null) {
                    Text(
                        text = supportingLine,
                        style = Typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            trailing?.invoke()
        }
        button?.invoke()
    }
}

@Composable
private fun WideTonalButton(text: String, testTag: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text)
    }
}

@Composable
private fun LineupSectionHeader(
    text: String,
    color: Color,
    caps: Boolean = false,
    trailing: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = if (caps) {
                Typography.labelMedium.copy(letterSpacing = 1.2.sp)
            } else {
                Typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum")
            },
            fontWeight = if (caps) FontWeight.Bold else null,
            color = color,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = Typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Swipe either way to act on a row. Station rows: neutral background, "Skip until tomorrow". Up Next rows: the red
 * "Remove". The swipe state keeps its first lambda, so it calls the latest [onSwiped] through a holder.
 */
@Composable
private fun LineupSwipeBox(
    label: String,
    icon: ImageVector,
    destructive: Boolean,
    resetKey: Any?,
    onSwiped: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    content: @Composable () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val latestOnSwiped by rememberUpdatedState(onSwiped)
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value != SwipeToDismissBoxValue.Settled) {
                latestOnSwiped()
                true
            } else {
                false
            }
        }
    )
    // A row that comes back (Undo, or a failed skip) must not come back swiped away.
    LaunchedEffect(resetKey) {
        if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }
    LaunchedEffect(dismissState.targetValue) {
        if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) {
            haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    }
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        backgroundContent = {
            val fromStart = dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val cs = MaterialTheme.colorScheme
            val background = if (destructive) cs.errorContainer else cs.surfaceContainerHighest
            val foreground = if (destructive) cs.onErrorContainer else cs.onSurfaceVariant
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(background)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = if (fromStart) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = foreground)
                Spacer(Modifier.width(8.dp))
                Text(text = label, style = Typography.labelLarge, color = foreground, maxLines = 1)
            }
        }
    ) {
        content()
    }
}

@Composable
private fun LineupLoadingRow() {
    val description = stringResource(R.string.lineup_loading)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
        contentAlignment = Alignment.Center
    ) {
        LoadingIndicator(modifier = Modifier.semantics { contentDescription = description })
    }
}
