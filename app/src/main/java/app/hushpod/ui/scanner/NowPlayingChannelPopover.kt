package app.hushpod.ui.scanner

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

    val isDark = ScannerPalette.isAppDarkTheme()
    val peach = if (isDark) Color(0xFFF7B98B) else Color(0xFF8F4C1C)

    val channels = buildList {
        add(
            PopoverChannel(
                index = 0,
                sourceRaw = PlaybackStatePrefs.SOURCE_UP_NEXT,
                title = "Up Next",
                subtitle = "Manual queue",
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                accentHex = "#F7B98B",
                isActive = activeSource is ActivePlaybackSource.UpNext
            )
        )
        stations.forEachIndexed { i, st ->
            add(
                PopoverChannel(
                    index = 1 + i,
                    sourceRaw = PlaybackStatePrefs.stationSource(st.station.id),
                    title = st.station.name,
                    subtitle = st.station.modeEnum.label,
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
                    subtitle = "Playlist",
                    icon = pl.systemList()?.icon ?: ScannerIcons.resolve(pl.iconId ?: "Headphones"),
                    accentHex = pl.accentColor,
                    isActive = (activeSource as? ActivePlaybackSource.Playlist)?.listId == pl.id
                )
            )
        }
    }

    // Unseen dots, the Up Next count and the next show: reuse ScannerTabCache when warm (zero DB
    // lineup rebuild), falling back to one dial load only if the cache is cold.
    val cachedDial = ScannerTabCache.lastChannels
    var unseen by remember {
        mutableStateOf(cachedDial.filter { it.hasUnseen }.mapTo(HashSet()) { it.source.raw })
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
                val unseenSet = dial.filter { it.hasUnseen }.mapTo(HashSet()) { it.source.raw }
                val queueCount = db.playbackQueue().getQueueSync().size
                val active = dial.firstOrNull { it.source.raw == activeSource.raw }
                val upcoming = active?.lineup?.allPlayableItems?.map { it.bundle }
                    ?: active?.previewBundles.orEmpty()
                val next = upcoming.firstOrNull { it.episode.id != currentEpisodeId }?.episode?.podcastTitle
                Triple(unseenSet, queueCount, next)
            }
        }.onSuccess { (unseenSet, queueCount, next) ->
            unseen = unseenSet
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
        AnimatedVisibility(
            visibleState = transition,
            enter = fadeIn(tween(150)) + scaleIn(
                initialScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = tween(220, easing = M3E_EMPHASIZED_DECELERATE)
            ),
            exit = fadeOut(tween(110)) + scaleOut(
                targetScale = 0.98f,
                transformOrigin = TransformOrigin(0.5f, 0f),
                animationSpec = tween(110)
            )
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .shadow(24.dp, RoundedCornerShape(16.dp), clip = false)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Switch station",
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = peach
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        channels.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    if (activeSource !is ActivePlaybackSource.UpNext) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(0, PlaybackStatePrefs.SOURCE_UP_NEXT) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = upNextCount?.let { "Switch to Up Next ($it)" } ?: "Switch to Up Next",
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "CH 0 →",
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = peach
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = buildNextLabel(nextShow),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Done",
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = peach,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun buildNextLabel(nextShow: String?): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        append("Next: ")
        val strong = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
        pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = strong))
        append(nextShow ?: "…")
        pop()
    }

@Composable
private fun ChannelTile(
    channel: PopoverChannel,
    hasUnseen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = ScannerPalette.deriveForTheme(channel.accentHex)
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = if (channel.isActive) pal.container else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (channel.isActive) pal.accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = channel.icon,
                    contentDescription = null,
                    tint = pal.accent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = channel.title,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (channel.isActive) pal.accent else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasUnseen) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .shadow(4.dp, CircleShape, ambientColor = pal.accent, spotColor = pal.accent)
                            .clip(CircleShape)
                            .background(pal.accent)
                    )
                }
            }
            Spacer(Modifier.height(1.dp))
            Text(
                text = channel.subtitle,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
