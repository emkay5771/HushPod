@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)

package app.hushpod.ui.scanner

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.mutableStateListOf
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.scanner.LineupEntryKind
import app.hushpod.scanner.PlaybackOrchestrator
import app.hushpod.scanner.ScannerPalette
import app.hushpod.scanner.StationLineupResult
import app.hushpod.scanner.StationSelectionEngine
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified Lineup & Up Next Sheet (`This station` | `Up Next`) opened from the mini-player queue pill,
 * full player queue button, and Scanner's "Coming up next" header when Scanner is enabled.
 */
@Composable
fun UnifiedLineupSheet(
    focusedStationId: String? = null,
    seedStation: StationWithDetails? = null,
    seedLineup: StationLineupResult? = null,
    seedPlaylist: app.hushpod.api.db.model.ListModel? = null,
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
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val activeSourceRaw by PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val activeSource = remember(activeSourceRaw) { PlaybackStatePrefs.parseSource(activeSourceRaw) }
    // Seeded with the Scanner's station so the channel tab is there on the first frame (F8); it used to
    // appear a frame or two later and flip the selected tab.
    val allStations by remember(db) { db.stations().observeActiveStations() }
        .collectAsState(initial = listOfNotNull(seedStation))
    val scannerLists by remember(db) { db.lists().observeScannerLists() }
        .collectAsState(initial = listOfNotNull(seedPlaylist))

    val targetStationDetails: StationWithDetails? = remember(focusedStationId, activeSource, allStations) {
        when {
            !focusedStationId.isNullOrBlank() -> allStations.firstOrNull { it.station.id == focusedStationId }
            activeSource is ActivePlaybackSource.Station -> allStations.firstOrNull { it.station.id == activeSource.stationId }
            activeSource is ActivePlaybackSource.Playlist -> null
            else -> allStations.firstOrNull()
        }
    }
    val targetPlaylist: app.hushpod.api.db.model.ListModel? = remember(focusedStationId, activeSource, scannerLists) {
        if (!focusedStationId.isNullOrBlank()) null
        else (activeSource as? ActivePlaybackSource.Playlist)?.let { pl ->
            scannerLists.firstOrNull { it.id == pl.listId }
        }
    }
    val hasChannelTab = targetStationDetails != null || targetPlaylist != null

    // Default to "This station/playlist" (0) when focused on or actively playing one; otherwise "Up Next" (1).
    var selectedTab by remember(hasChannelTab, activeSource is ActivePlaybackSource.Station || activeSource is ActivePlaybackSource.Playlist, focusedStationId) {
        mutableIntStateOf(
            if (hasChannelTab && (!focusedStationId.isNullOrBlank() || activeSource is ActivePlaybackSource.Station || activeSource is ActivePlaybackSource.Playlist)) 0 else 1
        )
    }

    var stationLineup by remember {
        mutableStateOf(seedLineup?.takeIf { it.station.id == targetStationDetails?.station?.id })
    }
    var playlistBundles by remember { mutableStateOf(if (targetPlaylist != null) seedPlaylistBundles.orEmpty() else emptyList()) }
    var upNextBundles by remember { mutableStateOf(seedUpNext.orEmpty()) }
    var readinessByEpId by remember { mutableStateOf<Map<String, app.hushpod.automute.dsp.ReadinessBadge>>(emptyMap()) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(stationLineup, upNextBundles, refreshNonce) {
        val ids = buildList {
            stationLineup?.primaryItems?.forEach { add(it.bundle.episode.id) }
            upNextBundles.forEach { add(it.episode.id) }
        }.distinct()
        if (ids.isEmpty()) return@LaunchedEffect
        val map = withContext(Dispatchers.IO) {
            val dao = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context).dao()
            val out = HashMap<String, app.hushpod.automute.dsp.ReadinessBadge>(ids.size)
            for (chunk in ids.chunked(500)) {
                for (st in dao.getStatusesForEpisodes(chunk)) {
                    val b = runCatching { app.hushpod.automute.dsp.ReadinessBadge.valueOf(st.badge) }
                        .getOrDefault(app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED)
                    out[st.episodeId] = b
                }
            }
            out
        }
        readinessByEpId = map
    }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(targetStationDetails, targetPlaylist, activeSourceRaw, playerVm.metadataEpisodeId, playerVm.queue.toList(), refreshNonce) {
        val (loadedUpNext, loadedLineup, loadedPlaylist) = withContext(Dispatchers.IO) {
            val qRows = db.playbackQueue().getQueueSync()
            val qIds = qRows.map { it.episodeId }
            val qById = if (qIds.isEmpty()) emptyMap() else db.podcastEpisodes().getByIds(qIds).associateBy { it.episode.id }
            val uNext = qIds.mapNotNull { qById[it] }

            var lineupRes: StationLineupResult? = null
            var plRes: List<PodcastEpisodeBundle> = emptyList()

            val st = targetStationDetails
            val pl = targetPlaylist
            if (st != null) {
                val subOrigins = db.podcastSubscriptions().allSortedByLastUpdate().mapTo(HashSet()) { it.podcast.origin }
                val pods = db.podcasts().allSync().filter { it.origin in subOrigins }
                val neededOrigins = if (st.station.scopeEnum == StationScope.ALL_SHOWS) {
                    pods.mapTo(HashSet()) { it.origin }
                } else {
                    (st.shows.map { it.origin } +
                        st.detours.mapNotNull { db.podcastEpisodes().getSyncNullable(it.episodeId)?.episode?.origin }).toHashSet()
                }
                val epMap = db.podcastEpisodes().getUnplayedByOriginsLight(neededOrigins.toList()).groupBy { it.episode.origin }
                val globalSpeed = settingsRepository.behavior.playerPlaybackSpeed.first()
                val podcastSpeeds = HashMap<String, Float>(neededOrigins.size)
                for (origin in neededOrigins) {
                    val ps = settingsRepository.behavior.podcastPlaybackSpeed(origin).first()
                    if (ps > 0f) podcastSpeeds[origin] = ps
                }
                val autoMuteDb = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context)
                val allEpIds = epMap.values.flatten().map { it.episode.id }
                val adSegsByEp = if (allEpIds.isEmpty()) emptyMap<String, List<app.hushpod.automute.storage.AdSegmentEntity>>() else {
                    autoMuteDb.dao().getHighConfidenceAdSegmentsForEpisodes(allEpIds).groupBy { it.episodeId }
                }
                val readinessMap = HashMap<String, app.hushpod.scanner.EpisodeCleanReadiness>()
                val allBundles = epMap.values.flatten().associateBy { it.episode.id }
                if (st.station.adPolicy == app.hushpod.automute.dsp.AdPolicyMode.AUTO_SKIP.name) {
                    for ((epId, segs) in adSegsByEp) {
                        val playedMs = (allBundles[epId]?.playState?.state ?: 0) * 1000L
                        val savedMs = segs.sumOf { (it.endMs - maxOf(it.startMs, playedMs)).coerceAtLeast(0L) }
                        if (savedMs > 0L) {
                            readinessMap[epId] = app.hushpod.scanner.EpisodeCleanReadiness(
                                episodeId = epId,
                                badge = app.hushpod.automute.dsp.ReadinessBadge.READY,
                                sponsorSkipSavingsSec = (savedMs / 1000L).toInt()
                            )
                        }
                    }
                }
                lineupRes = StationSelectionEngine.buildLineup(
                    details = st,
                    subscribedPodcasts = pods,
                    episodesByOrigin = epMap,
                    readinessByEpisodeId = readinessMap,
                    effectiveSpeedForPodcast = { pod -> st.station.speed ?: podcastSpeeds[pod.origin] ?: globalSpeed },
                    continuationLimit = 8
                )
            } else if (pl != null) {
                plRes = db.listItems().getAllSync(pl.id)
                    .mapNotNull { li -> li.episode?.let { db.podcastEpisodes().getSyncNullable(it.id) } }
                    .filter { it.playState?.played != true }
            }
            Triple(uNext, lineupRes, plRes)
        }
        upNextBundles = loadedUpNext
        stationLineup = loadedLineup
        playlistBundles = loadedPlaylist
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss
    ) {
        SheetOverscroll {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (hasChannelTab) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            val tabTitle = targetStationDetails?.station?.name ?: targetPlaylist?.name ?: "Channel"
                            val badge = targetStationDetails?.let { stationLineup?.countBadgeText ?: "0" }
                                ?: playlistBundles.size.toString()
                            Text(
                                text = "$tabTitle ($badge)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SegmentedButton(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text(
                                text = "Up Next (${upNextBundles.size})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Up Next (${upNextBundles.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                AnimatedContent(
                    targetState = if (hasChannelTab) selectedTab else 1,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "lineupTabSwitch"
                ) { activeTab ->
                if (activeTab == 0 && targetPlaylist != null && targetStationDetails == null) {
                    val pal = ScannerPalette.deriveForTheme(targetPlaylist.accentColor)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "${targetPlaylist.name} · ${playlistBundles.size} episodes",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 460.dp),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(playlistBundles, key = { _, b -> "pl_${b.episode.id}" }) { _, bundle ->
                                val isNowOnAir = activeSource is ActivePlaybackSource.Playlist &&
                                    activeSource.listId == targetPlaylist.id &&
                                    playerVm.metadataEpisodeId == bundle.episode.id
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isNowOnAir) pal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            scope.launch {
                                                db.lists().setResumeEpisodeId(targetPlaylist.id, bundle.episode.id)
                                                playerVm.tuneSource(PlaybackStatePrefs.listSource(targetPlaylist.id), autoPlay = true)
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ShimmerAsyncImage(
                                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                                            model = bundle.episode.imageUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            targetSizePx = 128
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = bundle.episode.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = bundle.episode.podcastTitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (activeTab == 0 && targetStationDetails != null) {
                    val lineup = stationLineup
                    val pal = ScannerPalette.deriveForTheme(targetStationDetails.station.accentColor)
                    val isThisStationActive = activeSource is ActivePlaybackSource.Station &&
                        activeSource.stationId == targetStationDetails.station.id

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = targetStationDetails.station.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (lineup != null) {
                                val contHint = if (lineup.hasInfiniteContinuation) " · ∞ older unplayed" else ""
                                Text(
                                    text = "${lineup.primaryItems.size} fresh · ${formatListeningSecondsShort(lineup.totalPrimaryAdjustedSec)}$contHint",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!isThisStationActive) {
                                Button(
                                    onClick = {
                                        playerVm.tuneSource(PlaybackStatePrefs.stationSource(targetStationDetails.station.id), autoPlay = true)
                                    }
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Tune")
                                }
                            }
                            onEditStation?.let { edit ->
                                IconButton(onClick = { edit(targetStationDetails) }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit station")
                                }
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 200.dp, max = 460.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val primary = lineup?.primaryItems.orEmpty()
                        if (primary.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "All caught up on fresh episodes for this station.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(primary, key = { _, it -> "p_${it.bundle.episode.id}" }) { idx, item ->
                                val isNowOnAir = isThisStationActive && playerVm.metadataEpisodeId == item.bundle.episode.id
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isNowOnAir) pal.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (isNowOnAir) Modifier.border(1.dp, pal.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                                            else Modifier
                                        )
                                        .clickable {
                                            scope.launch {
                                                db.stations().setResumeEpisodeId(targetStationDetails.station.id, item.bundle.episode.id)
                                                playerVm.tuneSource(
                                                    PlaybackStatePrefs.stationSource(targetStationDetails.station.id),
                                                    autoPlay = true
                                                )
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ShimmerAsyncImage(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(10.dp)),
                                            model = item.bundle.episode.imageUrl ?: item.podcast.imageUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            targetSizePx = 128
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                val pill = when {
                                                    isNowOnAir -> "ON AIR"
                                                    item.kind == LineupEntryKind.DETOUR -> "PLAYING NEXT"
                                                    item.freshBadge != null -> item.freshBadge
                                                    idx == 0 -> "UP FIRST"
                                                    else -> null
                                                }
                                                if (pill != null) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = pal.accent.copy(alpha = 0.18f)
                                                    ) {
                                                        Text(
                                                            text = pill,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = pal.accent,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = item.bundle.episode.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val sub = buildString {
                                                append(item.podcast.fetchTitle())
                                                if (item.adjustedRemainingSec > 0) {
                                                    append(" · ${formatListeningSecondsShort(item.adjustedRemainingSec)}")
                                                }
                                                item.waitHint?.let { append(" · $it") }
                                            }
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        QueueReadinessAction(
                                            db = db,
                                            bundle = item.bundle,
                                            badge = readinessByEpId[item.bundle.episode.id]
                                                ?: app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED,
                                            onTriggered = { refreshNonce++ }
                                        )
                                        IconButton(
                                            onClick = {
                                                if (isNowOnAir) {
                                                    playerVm.dismissCurrentStationEpisode()
                                                } else if (item.kind == LineupEntryKind.DETOUR) {
                                                    scope.launch {
                                                        db.stations().removeDetourEpisode(targetStationDetails.station.id, item.bundle.episode.id)
                                                        if (isThisStationActive) {
                                                            playerVm.tuneSource(PlaybackStatePrefs.stationSource(targetStationDetails.station.id), autoPlay = playerVm.isPlaying)
                                                        }
                                                        refreshNonce++
                                                    }
                                                } else {
                                                    scope.launch {
                                                        PlaybackOrchestrator.dismissEpisodeFromStation(
                                                            db = db,
                                                            stationId = targetStationDetails.station.id,
                                                            episodeId = item.bundle.episode.id
                                                        )
                                                        if (isThisStationActive) {
                                                            playerVm.tuneSource(PlaybackStatePrefs.stationSource(targetStationDetails.station.id), autoPlay = playerVm.isPlaying)
                                                        }
                                                        refreshNonce++
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Skip in this station today",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Continuation preview ("Then more unplayed episodes")
                        val cont = lineup?.continuationItems.orEmpty()
                        if (cont.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Then more unplayed episodes",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                            items(cont.take(4), key = { "c_${it.bundle.episode.id}" }) { item ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            scope.launch {
                                                withContext(Dispatchers.IO) {
                                                    db.stations().setResumeEpisodeId(targetStationDetails.station.id, item.bundle.episode.id)
                                                }
                                                playerVm.tuneSource(
                                                    PlaybackStatePrefs.stationSource(targetStationDetails.station.id),
                                                    autoPlay = true
                                                )
                                                onDismiss()
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = item.bundle.episode.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${item.podcast.fetchTitle()} · ${item.continuationReason ?: "Older unplayed"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Skipped today restore list
                        val dismissed = lineup?.dismissedToday.orEmpty()
                        if (dismissed.isNotEmpty()) {
                            item {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                                Text(
                                    text = "Skipped today (${dismissed.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(dismissed, key = { "d_${it.bundle.episode.id}" }) { d ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = d.bundle.episode.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = d.podcast?.fetchTitle() ?: d.bundle.episode.podcastTitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                PlaybackOrchestrator.restoreDismissedEpisode(
                                                    db = db,
                                                    stationId = targetStationDetails.station.id,
                                                    episodeId = d.bundle.episode.id
                                                )
                                                if (isThisStationActive) {
                                                    playerVm.tuneSource(PlaybackStatePrefs.stationSource(targetStationDetails.station.id), autoPlay = playerVm.isPlaying)
                                                }
                                                refreshNonce++
                                            }
                                        }
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Restore")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Up Next tab
                    val isUpNextActive = activeSource is ActivePlaybackSource.UpNext
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isUpNextActive) "Active manual queue" else "Saved intact while stations play",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!isUpNextActive && upNextBundles.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { playerVm.tuneSource(PlaybackStatePrefs.SOURCE_UP_NEXT, autoPlay = true) }
                                ) {
                                    Text("Switch to Up Next")
                                }
                            }
                            if (upNextBundles.isNotEmpty()) {
                                IconButton(
                                    onClick = { showClearAllConfirm = true }
                                ) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear Up Next")
                                }
                            }
                        }
                    }

                    val localUpNext = remember { mutableStateListOf<PodcastEpisodeBundle>() }
                    LaunchedEffect(upNextBundles) {
                        localUpNext.clear()
                        localUpNext.addAll(upNextBundles)
                    }
                    val upNextListState = rememberLazyListState()
                    val upNextReorderState = rememberReorderableLazyListState(upNextListState) { from, to ->
                        if (from.index in localUpNext.indices && to.index in localUpNext.indices) {
                            localUpNext.add(to.index, localUpNext.removeAt(from.index))
                            if (isUpNextActive) {
                                playerVm.moveQueueItem(from.index, to.index)
                            }
                        }
                    }

                    LazyColumn(
                        state = upNextListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 440.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (localUpNext.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Your manual Up Next queue is empty.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(localUpNext, key = { _, b -> "q_${b.episode.id}" }) { _, bundle ->
                                ReorderableItem(upNextReorderState, key = "q_${bundle.episode.id}") { isDragging ->
                                    val dismissState = rememberSwipeToDismissBoxState(
                                        confirmValueChange = { value ->
                                            if (value != SwipeToDismissBoxValue.Settled) {
                                                if (isUpNextActive) {
                                                    playerVm.dequeue(bundle.episode.id)
                                                } else {
                                                    scope.launch(Dispatchers.IO) {
                                                        db.playbackQueue().remove(bundle.episode.id)
                                                    }
                                                }
                                                localUpNext.remove(bundle)
                                                refreshNonce++
                                                true
                                            } else false
                                        }
                                    )
                                    SwipeToDismissBox(
                                        state = dismissState,
                                        backgroundContent = {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(MaterialTheme.colorScheme.errorContainer)
                                            )
                                        }
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            shadowElevation = if (isDragging) 6.dp else 0.dp,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    val playerIdx = playerVm.queue.indexOf(bundle.episode.id)
                                                    if (isUpNextActive && playerIdx in playerVm.queueIndex.indices) {
                                                        playerVm.playFromQueue(playerIdx)
                                                    } else {
                                                        playerVm.play(context, bundle)
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DragHandle,
                                                    contentDescription = "Reorder",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.draggableHandle(
                                                        onDragStopped = {
                                                            if (!isUpNextActive) {
                                                                val reorderedIds = localUpNext.map { it.episode.id }
                                                                scope.launch(Dispatchers.IO) {
                                                                    db.playbackQueue().replaceQueue(reorderedIds)
                                                                }
                                                            }
                                                        }
                                                    )
                                                )
                                                ShimmerAsyncImage(
                                                    modifier = Modifier
                                                        .size(42.dp)
                                                        .clip(RoundedCornerShape(8.dp)),
                                                    model = bundle.episode.imageUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    targetSizePx = 128
                                                )
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = bundle.episode.title,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = bundle.episode.podcastTitle,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                QueueReadinessAction(
                                                    db = db,
                                                    bundle = bundle,
                                                    badge = readinessByEpId[bundle.episode.id]
                                                        ?: app.hushpod.automute.dsp.ReadinessBadge.NOT_PROCESSED,
                                                    onTriggered = { refreshNonce++ }
                                                )
                                                IconButton(
                                                    onClick = {
                                                        if (isUpNextActive) {
                                                            playerVm.dequeue(bundle.episode.id)
                                                            refreshNonce++
                                                        } else {
                                                            scope.launch(Dispatchers.IO) {
                                                                db.playbackQueue().remove(bundle.episode.id)
                                                                refreshNonce++
                                                            }
                                                        }
                                                    }
                                                ) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Remove from Up Next", modifier = Modifier.size(18.dp))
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
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("Clear Up Next?") },
            text = { Text("Remove all episodes from your manual Up Next queue?") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearAllConfirm = false
                        if (activeSource is ActivePlaybackSource.UpNext) {
                            playerVm.clearQueue()
                        } else {
                            scope.launch(Dispatchers.IO) {
                                db.playbackQueue().replaceQueue(emptyList())
                                refreshNonce++
                            }
                        }
                    }
                ) { Text("Clear all") }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun QueueReadinessAction(
    db: app.hushpod.api.db.AppDatabase,
    bundle: PodcastEpisodeBundle,
    badge: app.hushpod.automute.dsp.ReadinessBadge,
    onTriggered: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    when (badge) {
        app.hushpod.automute.dsp.ReadinessBadge.READY -> {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
            ) {
                Text(
                    text = "Hushed",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        app.hushpod.automute.dsp.ReadinessBadge.ANALYZING,
        app.hushpod.automute.dsp.ReadinessBadge.WORD_MUTE_READY -> {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
            ) {
                Text(
                    text = "Processing…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        else -> {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        scope.launch {
                            app.hushpod.ui.hushcast.HushCastAnalyze.start(
                                context = context,
                                db = db,
                                episodeId = bundle.episode.id,
                                actionMode = app.hushpod.automute.dsp.MuteActionMode.HARD_SILENCE
                            )
                            onTriggered()
                        }
                    }
            ) {
                Text(
                    text = "Process",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
