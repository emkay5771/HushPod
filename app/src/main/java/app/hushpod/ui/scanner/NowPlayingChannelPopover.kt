package app.hushpod.ui.scanner

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.ListModel
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.scanner.PlaybackOrchestrator
import app.hushpod.scanner.ScannerPalette
import app.hushpod.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One tile of the Now Playing channel popover. */
private data class PopoverChannel(
    val index: Int,
    val sourceRaw: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentHex: String?,
    val isActive: Boolean
)

/**
 * Mockup `#playerStationDrawer` (F6): the floating "Switch station" panel under the Now Playing
 * station pill, which replaces the plain dropdown. It has a two-column grid of channel tiles in channel
 * order (Up Next is CH 0), a "Switch to Up Next" row when another channel is playing, and a
 * "Next: <show> · Done" footer. Unseen dots use the same per-channel seen timestamps as the
 * Scanner's preset keys.
 *
 * The panel draws at once from the station and list rows the sheet already observes. The unseen
 * dots, the Up Next count and "Next:" come from one dial load when it opens.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NowPlayingChannelPopover(
    expanded: Boolean,
    onDismiss: () -> Unit,
    activeSource: ActivePlaybackSource,
    stations: List<StationWithDetails>,
    playlists: List<ListModel>,
    favoritesTitle: String,
    currentEpisodeId: String?,
    db: AppDatabase,
    settingsRepository: SettingsRepository,
    onSelect: (index: Int, sourceRaw: String) -> Unit
) {
    val transition = remember { MutableTransitionState(false) }
    transition.targetState = expanded
    if (!transition.currentState && !transition.targetState) return

    val primaryAccent = MaterialTheme.colorScheme.primary

    val channels = buildList {
        stations.forEachIndexed { i, st ->
            add(
                PopoverChannel(
                    index = 1 + i,
                    sourceRaw = PlaybackStatePrefs.stationSource(st.station.id),
                    title = st.station.name,
                    subtitle = st.station.modeEnum.displayLabel(),
                    icon = ScannerIcons.resolve(st.station.iconId),
                    accentHex = st.station.accentColor,
                    isActive = (activeSource as? ActivePlaybackSource.Station)?.stationId == st.station.id
                )
            )
        }
        playlists.forEachIndexed { i, pl ->
            add(
                PopoverChannel(
                    index = 1 + stations.size + i,
                    sourceRaw = PlaybackStatePrefs.listSource(pl.id),
                    title = if (pl.systemList() != null) favoritesTitle else pl.name,
                    subtitle = androidx.compose.ui.res.stringResource(app.hushpod.R.string.scanner_popover_playlist_sub),
                    icon = pl.systemList()?.icon ?: ScannerIcons.resolve(pl.iconId ?: "Headphones"),
                    accentHex = pl.accentColor ?: app.hushpod.scanner.ChannelAccent.PLAYLIST_DEFAULT,
                    isActive = (activeSource as? ActivePlaybackSource.Playlist)?.listId == pl.id
                )
            )
        }
    }

    // Unseen dots, the Up Next count and the next show: reuse ScannerTabCache when warm (zero DB
    // lineup rebuild), falling back to one dial load only if the cache is cold. The dots compare each channel's
    // newest content with when it was last tuned (live), like the Scanner does: the cached flag is from build time.
    val cachedDial = ScannerTabCache.lastChannels
    val seenTimestamps by settingsRepository.scanner.channelSeenTimestamps.collectAsState(initial = null)
    var newestByRaw by remember { mutableStateOf(cachedDial.associate { it.source.raw to it.newestContentAt }) }
    val unseen = remember(newestByRaw, seenTimestamps) {
        val seen = seenTimestamps ?: return@remember emptySet<String>()
        newestByRaw.filter { (raw, newest) -> newest > (seen[raw] ?: 0L) }.keys
    }
    var upNextCount by remember {
        mutableStateOf(
            cachedDial.firstOrNull { it.source is ActivePlaybackSource.UpNext }?.previewBundles?.size
        )
    }
    var nextShow by remember {
        val active = cachedDial.firstOrNull { it.source.raw == activeSource.raw }
        val upcoming = active?.lineup?.allPlayableItems?.map { it.bundle }
            ?: active?.previewBundles.orEmpty()
        mutableStateOf(upcoming.firstOrNull { it.episode.id != currentEpisodeId }?.episode?.podcastTitle)
    }
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) {
                val dial = ScannerTabCache.lastChannels.takeIf { it.isNotEmpty() }
                    ?: PlaybackOrchestrator.getOrderedDialChannels(db, settingsRepository)
                val newest = dial.associate { it.source.raw to it.newestContentAt }
                val queueCount = db.playbackQueue().getQueueSync().size
                val active = dial.firstOrNull { it.source.raw == activeSource.raw }
                val upcoming = active?.lineup?.allPlayableItems?.map { it.bundle }
                    ?: active?.previewBundles.orEmpty()
                val next = upcoming.firstOrNull { it.episode.id != currentEpisodeId }?.episode?.podcastTitle
                Triple(newest, queueCount, next)
            }
        }.onSuccess { (newest, queueCount, next) ->
            newestByRaw = newest
            upNextCount = queueCount
            nextShow = next
        }
    }

    val gapPx = with(LocalDensity.current) { 8.dp.roundToPx() }
    val positionProvider = remember(gapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset = IntOffset(
                x = ((windowSize.width - popupContentSize.width) / 2).coerceAtLeast(0),
                y = anchorBounds.bottom + gapPx
            )
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        val motionScheme = MaterialTheme.motionScheme
        AnimatedVisibility(
            visibleState = transition,
            enter = fadeIn(motionScheme.defaultEffectsSpec()) + scaleIn(
                initialScale = 0.94f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = motionScheme.defaultSpatialSpec()
            ),
            exit = fadeOut(motionScheme.fastEffectsSpec()) + scaleOut(
                targetScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = motionScheme.fastSpatialSpec()
            )
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .shadow(24.dp, RoundedCornerShape(20.dp), clip = false)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = androidx.compose.ui.res.stringResource(app.hushpod.R.string.scanner_popover_title),
                        style = app.hushpod.ui.theme.Typography.labelSmallEmphasized,
                        color = primaryAccent
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        channels.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { ch ->
                                    ChannelTile(
                                        channel = ch,
                                        hasUnseen = !ch.isActive && ch.sourceRaw in unseen,
                                        onClick = { onSelect(ch.index, ch.sourceRaw) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    val isUpNextActive = activeSource is ActivePlaybackSource.UpNext
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isUpNextActive) primaryAccent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (isUpNextActive) primaryAccent else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelect(0, PlaybackStatePrefs.SOURCE_UP_NEXT) }
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = null,
                                tint = if (isUpNextActive) primaryAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = upNextCount?.let {
                                    androidx.compose.ui.res.stringResource(app.hushpod.R.string.scanner_popover_switch_to_up_next_count, it)
                                } ?: androidx.compose.ui.res.stringResource(app.hushpod.R.string.lineup_action_switch_to_up_next),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isUpNextActive) primaryAccent else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = androidx.compose.ui.res.stringResource(
                                    if (isUpNextActive) app.hushpod.R.string.scanner_popover_active
                                    else app.hushpod.R.string.scanner_popover_go_to_up_next
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryAccent
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = buildNextLabel(nextShow),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(androidx.compose.ui.res.stringResource(app.hushpod.R.string.common_done), color = primaryAccent)
                        }
                    }
                }
            }
        }
    }
}

/** "Next: <show>" with the show in bold (the translated template decides where the name goes). */
@Composable
private fun buildNextLabel(nextShow: String?): androidx.compose.ui.text.AnnotatedString {
    val name = nextShow ?: "…"
    val full = androidx.compose.ui.res.stringResource(app.hushpod.R.string.station_editor_cue_next, name)
    val strong = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
    val start = full.lastIndexOf(name)
    return androidx.compose.ui.text.buildAnnotatedString {
        append(full)
        if (start >= 0) {
            addStyle(
                androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = strong),
                start,
                start + name.length
            )
        }
    }
}

@Composable
private fun ChannelTile(
    channel: PopoverChannel,
    hasUnseen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val newEpisodesLabel = androidx.compose.ui.res.stringResource(app.hushpod.R.string.scanner_a11y_new_episodes)
    val pal = channel.accentHex?.let { ScannerPalette.deriveForTheme(it) }
    val activeAccent = pal?.accent ?: MaterialTheme.colorScheme.primary
    val activeAccentText = pal?.accentText ?: MaterialTheme.colorScheme.primary
    val activeContainer = pal?.container ?: MaterialTheme.colorScheme.primaryContainer
    val shape = RoundedCornerShape(14.dp)
    Surface(
        shape = shape,
        color = if (channel.isActive) activeContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            if (channel.isActive) 1.5.dp else 1.dp,
            if (channel.isActive) activeAccent else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(shape)
            // A selected state, and the unseen dot is spoken.
            .selectable(selected = channel.isActive, role = Role.Tab, onClick = onClick)
            .semantics { if (hasUnseen) stateDescription = newEpisodesLabel }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = channel.icon,
                    contentDescription = null,
                    tint = activeAccentText,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = channel.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (channel.isActive) activeAccentText else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasUnseen) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .shadow(4.dp, CircleShape, ambientColor = activeAccent, spotColor = activeAccent)
                            .clip(CircleShape)
                            .background(activeAccent)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = channel.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
