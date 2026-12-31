@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.hushpod.ui.scanner

import app.hushpod.local.LocalAudio
import app.hushpod.local.isLocal
import app.hushpod.ui.theme.expressiveMenuShape
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.manager.DownloadManager
import app.hushpod.ui.component.media.HushCastAnalyzeDialog
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.hushcast.HushCastAnalyze
import app.hushpod.ui.theme.Typography
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/*
 * Shared pieces of every Scanner lineup (the Full lineup sheet's three tabs and the Scanner's
 * "Coming up next"): one row, one status shield, one pair of chips and one empty state.
 * The Undo strip lives in ScannerUndoStrip.kt.
 */

// ---------------------------------------------------------------------------------------------
// Status shield
// ---------------------------------------------------------------------------------------------

/** Where an episode's HushCast audio check stands, as the lineup shield shows it. */
/** FAILED: the last check stopped with an error (a red shield with "!"; tap tries again). */
enum class ShieldState { NOT_CHECKED, FAILED, WORD_MUTE_ONLY, QUEUED, CHECKING, READY }

@Immutable
data class ShieldStatus(val state: ShieldState, val progressPercent: Int = 0) {
    /** The shield is also the "Check audio" button while the episode hasn't had a full check. */
    val canCheck: Boolean
        get() = state == ShieldState.NOT_CHECKED || state == ShieldState.FAILED || state == ShieldState.WORD_MUTE_ONLY
}

private fun EpisodeAnalysisStatusEntity?.toShieldStatus(): ShieldStatus {
    val badge = this?.badge?.let { runCatching { ReadinessBadge.valueOf(it) }.getOrNull() }
        ?: ReadinessBadge.NOT_PROCESSED
    return when (badge) {
        ReadinessBadge.READY -> ShieldStatus(ShieldState.READY, 100)
        ReadinessBadge.WORD_MUTE_READY -> ShieldStatus(ShieldState.WORD_MUTE_ONLY)
        ReadinessBadge.NOT_PROCESSED -> if (this?.errorMessage.isNullOrBlank()) {
            ShieldStatus(ShieldState.NOT_CHECKED)
        } else {
            // A failed check used to fall back to "not checked" silently, so a tap looked like it did nothing.
            ShieldStatus(ShieldState.FAILED)
        }
        ReadinessBadge.ANALYZING -> {
            val pct = (this?.progressPercent ?: 0).coerceIn(0, 100)
            val stage = this?.stageLabel.orEmpty()
            val waiting = pct == 0 &&
                (stage.startsWith("Queued", ignoreCase = true) || stage.startsWith("Waiting", ignoreCase = true))
            if (waiting) ShieldStatus(ShieldState.QUEUED) else ShieldStatus(ShieldState.CHECKING, pct)
        }
    }
}

/**
 * One episode's shield status: watches only this episode's entry of the status map, so a progress tick on
 * another episode doesn't recompose this row.
 */
@Composable
fun rememberShieldStatus(episodeId: String): ShieldStatus {
    val context = LocalContext.current
    val autoMuteDb = remember(context) { AutoMuteDatabase.getInstance(context.applicationContext) }
    val flow = remember(episodeId, autoMuteDb) {
        autoMuteDb.statusMapFlow
            .map { it[episodeId] }
            .distinctUntilChanged()
            .map { it.toShieldStatus() }
            .distinctUntilChanged()
    }
    val initial = remember(episodeId, autoMuteDb) { autoMuteDb.statusMapFlow.value[episodeId].toShieldStatus() }
    val status by flow.collectAsState(initial = initial)
    return status
}

/**
 * What tapping the shield (or "Check audio" in a row menu) does, exactly like the old ✨ button: start the check,
 * offer the download dialog when the episode has to be downloaded first, otherwise confirm with a toast.
 */
@Composable
fun rememberAudioCheckAction(
    episodeId: String,
    episodeTitle: String,
    isDownloaded: Boolean
): () -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val db = LocalDatabase.current
    val scope = rememberCoroutineScope()
    var showDialog by remember(episodeId) { mutableStateOf(false) }
    if (showDialog) {
        HushCastAnalyzeDialog(
            episodeTitle = episodeTitle,
            isDownloaded = isDownloaded,
            onDismiss = { showDialog = false },
            onAnalyzeDesktop = {
                scope.launch {
                    DownloadManager.downloadEpisode(
                        context = context,
                        db = db,
                        episodeId = episodeId,
                        downloadMethod = DownloadAnalysisMethod.DESKTOP
                    )
                }
            },
            onAnalyzeOnDevice = {
                scope.launch {
                    DownloadManager.downloadEpisode(
                        context = context,
                        db = db,
                        episodeId = episodeId,
                        downloadMethod = DownloadAnalysisMethod.ON_DEVICE
                    )
                }
            },
            onDownloadAudioOnly = {
                scope.launch {
                    DownloadManager.downloadEpisode(
                        context = context,
                        db = db,
                        episodeId = episodeId,
                        downloadMethod = DownloadAnalysisMethod.SKIP_ANALYSIS
                    )
                }
            }
        )
    }
    return remember(episodeId, context, resources, db, scope) {
        {
            scope.launch {
                val outcome = HushCastAnalyze.start(
                    context = context,
                    db = db,
                    episodeId = episodeId,
                    actionMode = HushCastEngineBridge.defaultActionMode
                )
                if (outcome == HushCastAnalyze.Outcome.NEEDS_DOWNLOAD) {
                    showDialog = true
                } else {
                    Toast.makeText(context, resources.getString(audioCheckMessageRes(outcome)), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

/** The confirmation for an audio-check [outcome]. */
fun audioCheckMessageRes(outcome: HushCastAnalyze.Outcome): Int = when (outcome) {
    HushCastAnalyze.Outcome.SENT_TO_WORKER -> R.string.lineup_check_sent_to_worker
    HushCastAnalyze.Outcome.STARTED_ON_DEVICE -> R.string.lineup_check_started_on_device
    HushCastAnalyze.Outcome.WAITING_FOR_CHARGER -> R.string.lineup_check_waiting_for_charger
    HushCastAnalyze.Outcome.NEEDS_DOWNLOAD -> R.string.lineup_check_started_on_device
}

/**
 * The HushCast shield: the episode's readiness AND the "Check audio" action in one 48 dp slot, drawn with the
 * shield icons the episode lists and Now Playing use. Not checked = outlined shield (tap checks) · failed = red
 * shield with "!" (tap retries) · words only = half-filled shield in secondary (tap = full check) · queued = clock ·
 * checking = progress ring around the shield · clean & ready = filled shield in primary (not clickable).
 */
@Composable
fun StatusShield(
    status: ShieldStatus,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val description = when (status.state) {
        ShieldState.NOT_CHECKED -> stringResource(R.string.lineup_shield_not_checked)
        ShieldState.FAILED -> stringResource(R.string.lineup_shield_failed)
        ShieldState.WORD_MUTE_ONLY -> stringResource(R.string.lineup_shield_word_mute)
        ShieldState.QUEUED -> stringResource(R.string.lineup_shield_queued)
        ShieldState.CHECKING -> if (status.progressPercent > 0) {
            stringResource(R.string.lineup_shield_checking_percent, status.progressPercent)
        } else {
            stringResource(R.string.lineup_shield_checking)
        }
        ShieldState.READY -> stringResource(R.string.lineup_shield_ready)
    }
    val checkLabel = stringResource(R.string.lineup_action_check_audio)
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .then(
                if (status.canCheck) {
                    Modifier.clickable(onClickLabel = checkLabel, role = Role.Button, onClick = onCheck)
                } else {
                    Modifier
                }
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        when (status.state) {
            ShieldState.NOT_CHECKED -> ShieldIcon(Icons.Outlined.Shield, tint = cs.onSurfaceVariant)
            ShieldState.FAILED -> ShieldIcon(Icons.Rounded.GppMaybe, tint = cs.error)
            // Half-filled: words are done, ads aren't checked yet. The shape, not only the colour, sets it apart from ready.
            ShieldState.WORD_MUTE_ONLY -> Box(contentAlignment = Alignment.Center) {
                ShieldIcon(Icons.Outlined.Shield, tint = cs.secondary)
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = cs.secondary,
                    modifier = Modifier
                        .size(24.dp)
                        .drawWithContent { clipRect(top = size.height / 2f) { this@drawWithContent.drawContent() } }
                )
            }
            ShieldState.QUEUED -> ShieldIcon(Icons.Rounded.Schedule, tint = cs.onSurfaceVariant)
            ShieldState.CHECKING -> Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (status.progressPercent > 0) {
                    CircularProgressIndicator(
                        progress = { (status.progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.size(32.dp),
                        strokeWidth = 2.5.dp
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        strokeWidth = 2.5.dp
                    )
                }
                ShieldIcon(Icons.Outlined.Shield, tint = cs.primary, size = 16.dp)
            }
            ShieldState.READY -> ShieldIcon(Icons.Rounded.Shield, tint = cs.primary)
        }
    }
}

/** Convenience: the shield for one episode, watching its own status and running its own check. */
@Composable
fun StatusShield(
    episodeId: String,
    episodeTitle: String,
    isDownloaded: Boolean,
    modifier: Modifier = Modifier
) {
    // Files from the phone aren't filtered.
    if (LocalAudio.isLocal(episodeId)) return
    val status = rememberShieldStatus(episodeId)
    val check = rememberAudioCheckAction(episodeId, episodeTitle, isDownloaded)
    StatusShield(status = status, onCheck = check, modifier = modifier)
}

/** One state of the shield: the same shield icons as the episode lists and Now Playing. */
@Composable
private fun ShieldIcon(icon: ImageVector, tint: Color, size: Dp = 24.dp) {
    Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
}

// ---------------------------------------------------------------------------------------------
// Chips
// ---------------------------------------------------------------------------------------------

/** "New today · 2h ago": secondary container with a dot (the Scanner's Coming up look). */
@Composable
fun FreshChip(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(cs.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(cs.secondary)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSecondaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** "New around 7 AM · …", "Waiting for Wi-Fi to download": tertiary container with a clock. */
@Composable
fun WaitChip(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Schedule
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(cs.tertiaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = cs.onTertiaryContainer,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onTertiaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Translated FreshChip text for an episode released today ("New today · Just now" / "New today · 2h ago"). */
@Composable
fun freshChipLabel(pubDateMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val hours = ((nowMs - pubDateMs).coerceAtLeast(0L) / 3_600_000L).toInt()
    return if (hours <= 0) {
        stringResource(R.string.lineup_chip_new_today_just_now)
    } else {
        stringResource(R.string.lineup_chip_new_today_hours_ago, hours)
    }
}

/** Listening time in words the listener reads at a glance ("45 min", "1 hr 5 min"), translated. */
@Composable
fun formatListeningTime(totalSec: Int): String {
    val totalMin = ((totalSec.coerceAtLeast(0) + 59) / 60).coerceAtLeast(1)
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> stringResource(R.string.lineup_time_hours_minutes, h, m)
        h > 0 -> stringResource(R.string.lineup_time_hours, h)
        else -> stringResource(R.string.lineup_time_minutes, m)
    }
}

// ---------------------------------------------------------------------------------------------
// Row
// ---------------------------------------------------------------------------------------------

/** The pill before the show name ("ON AIR" with live EQ bars, "IN PROGRESS"). */
@Immutable
data class LineupRowTag(
    val text: String,
    val color: Color,
    val showEq: Boolean = false,
    val eqPlaying: Boolean = false,
    val eqAnimate: Boolean = false
)

/**
 * The row's one action (the second trailing slot). [label] is what the long-press menu and TalkBack list;
 * [contentDescription] names the episode for the button ("Skip {title} until tomorrow"). [icon] says what the
 * action does, using the app's own symbols: SkipNext for a skip (it comes back), PlaylistRemove for taking an
 * episode out of a queue. No ✕: it reads as "delete".
 */
@Immutable
data class LineupRowAction(
    val label: String,
    val contentDescription: String,
    val icon: ImageVector,
    /** A text button ("Restore") instead of an icon. */
    val showAsText: Boolean = false,
    val onClick: () -> Unit
)

/** Extra long-press menu entries, also offered to TalkBack (e.g. "Move up" / "Move down"). */
@Immutable
data class LineupMenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val onClick: () -> Unit
)

/**
 * One lineup row, used by every tab of the Full lineup sheet and by the Scanner's "Coming up next".
 *
 * 48 dp art · overline (tag + show name) · title (2 lines) · optional chips · meta, then exactly two 48 dp slots:
 * the [StatusShield] and the row [action]. Episode info lives on long-press (a small menu that also offers
 * "Check audio" and the action); everything in the menu is also a TalkBack custom action.
 *
 * When the row's long press is taken by something else (drag to reorder), pass [longPressOpensMenu] = false and
 * open the menu through [menuExpanded] / [onMenuExpandedChange].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LineupRow(
    bundle: PodcastEpisodeBundle,
    showName: String,
    onClick: () -> Unit,
    onOpenInfo: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    containerColor: Color = Color.Unspecified,
    tag: LineupRowTag? = null,
    freshLabel: String? = null,
    waitLabel: String? = null,
    meta: String? = null,
    dimmed: Boolean = false,
    action: LineupRowAction? = null,
    /** A second button, under [action] (the On Air row's "Mark played & play next"). */
    secondaryAction: LineupRowAction? = null,
    extraMenuItems: List<LineupMenuItem> = emptyList(),
    onClickLabel: String? = null,
    longPressOpensMenu: Boolean = true,
    menuExpanded: Boolean = false,
    onMenuExpandedChange: ((Boolean) -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val episodeId = bundle.episode.id
    val title = bundle.episode.title
    val isDownloaded = bundle.download?.state == app.hushpod.api.db.model.PodcastEpisodeDownloadState.DOWNLOADED.value
    val status = rememberShieldStatus(episodeId)
    val startCheck = rememberAudioCheckAction(episodeId, title, isDownloaded)

    var internalMenu by remember { mutableStateOf(false) }
    val menuOpen = if (onMenuExpandedChange != null) menuExpanded else internalMenu
    val setMenu: (Boolean) -> Unit = onMenuExpandedChange ?: { internalMenu = it }

    val infoLabel = stringResource(R.string.lineup_action_episode_info)
    val checkLabel = stringResource(R.string.lineup_action_check_audio)
    val moreLabel = stringResource(R.string.lineup_action_more_options)
    val a11yActions = buildList {
        action?.let { a -> add(CustomAccessibilityAction(a.label) { a.onClick(); true }) }
        secondaryAction?.let { a -> add(CustomAccessibilityAction(a.label) { a.onClick(); true }) }
        extraMenuItems.forEach { item -> add(CustomAccessibilityAction(item.label) { item.onClick(); true }) }
        add(CustomAccessibilityAction(infoLabel) { onOpenInfo(); true })
        if (status.canCheck && !bundle.episode.isLocal) add(CustomAccessibilityAction(checkLabel) { startCheck(); true })
    }

    val shape = ListItemDefaults.segmentedShapes(index = index, count = count).shape
    val background = if (containerColor.isSpecified) containerColor else ListItemDefaults.segmentedColors().containerColor

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(background)
                .combinedClickable(
                    onClickLabel = onClickLabel,
                    onLongClickLabel = if (longPressOpensMenu) moreLabel else null,
                    onLongClick = if (longPressOpensMenu) {
                        {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            setMenu(true)
                        }
                    } else {
                        null
                    },
                    onClick = onClick
                )
                .semantics { customActions = a11yActions }
                .heightIn(min = 72.dp)
                .padding(start = if (leading != null) 0.dp else 12.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leading?.invoke()
            ShimmerAsyncImage(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp)),
                model = bundle.episode.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (dimmed) 0.45f else 1f,
                colorFilter = if (dimmed) GREYSCALE else null,
                targetSizePx = 128
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tag?.let { RowTagPill(it) }
                    Text(
                        text = showName,
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (dimmed) cs.onSurfaceVariant else cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (freshLabel != null || waitLabel != null) {
                    FlowRow(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        freshLabel?.let { FreshChip(it) }
                        waitLabel?.let { WaitChip(it) }
                    }
                }
                if (!meta.isNullOrBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = cs.onSurfaceVariant,
                        // Release age, length and time left can outgrow one line on long episodes: wrap, never cut.
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!bundle.episode.isLocal) StatusShield(status = status, onCheck = startCheck)
            if (secondaryAction != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RowActionButton(secondaryAction)
                    RowActionButton(action)
                }
            } else {
                RowActionButton(action)
            }
        }
        DropdownMenu(
            shape = expressiveMenuShape,
            expanded = menuOpen,
            onDismissRequest = { setMenu(false) },
            offset = DpOffset(x = 64.dp, y = 0.dp)
        ) {
            DropdownMenuItem(
                text = { Text(infoLabel) },
                leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                onClick = {
                    setMenu(false)
                    onOpenInfo()
                }
            )
            if (status.canCheck) {
                DropdownMenuItem(
                    text = { Text(checkLabel) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Shield, contentDescription = null)
                    },
                    onClick = {
                        setMenu(false)
                        startCheck()
                    }
                )
            }
            extraMenuItems.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    leadingIcon = if (item.icon != null) {
                        { Icon(item.icon, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        setMenu(false)
                        item.onClick()
                    }
                )
            }
            listOfNotNull(action, secondaryAction).forEach { a ->
                DropdownMenuItem(
                    text = { Text(a.label) },
                    leadingIcon = if (a.showAsText) {
                        null
                    } else {
                        { Icon(a.icon, contentDescription = null) }
                    },
                    onClick = {
                        setMenu(false)
                        a.onClick()
                    }
                )
            }
        }
    }
}

private val GREYSCALE = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
private fun RowActionButton(action: LineupRowAction?) {
    when {
        action == null -> Spacer(Modifier.size(48.dp))
        action.showAsText -> TextButton(
            onClick = action.onClick,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = action.contentDescription }
        ) {
            Text(action.label, maxLines = 1)
        }
        else -> IconButton(
            onClick = action.onClick,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = action.contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RowTagPill(tag: LineupRowTag) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(tag.color.copy(alpha = 0.16f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (tag.showEq) {
            OnAirEqBars(color = tag.color, playing = tag.eqPlaying, animate = tag.eqAnimate)
        }
        Text(
            text = tag.text,
            style = Typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = tag.color,
            maxLines = 1
        )
    }
}

/**
 * The Scanner's on-air equaliser, small: four bars bouncing while playing (only with motion on; the phase is read
 * in the draw phase, so it never recomposes the row), resting low while paused.
 */
@Composable
internal fun OnAirEqBars(color: Color, playing: Boolean, animate: Boolean, modifier: Modifier = Modifier) {
    val phase: State<Float>? = if (animate && playing) {
        rememberInfiniteTransition(label = "lineupEq").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing)),
            label = "lineupEqPhase"
        )
    } else {
        null
    }
    Canvas(
        modifier = modifier
            .width(14.dp)
            .height(10.dp)
    ) {
        val barW = 2.dp.toPx()
        val gap = (size.width - barW * 4) / 3f
        val delays = floatArrayOf(0f, 140f, 280f, 90f)
        val t = phase?.value
        for (i in 0 until 4) {
            val scale = if (t == null) {
                if (playing) 0.7f else 0.28f
            } else {
                val local = (((t * 950f - delays[i]) % 950f) + 950f) % 950f / 950f
                val tri = if (local < 0.5f) local * 2f else (1f - local) * 2f
                0.32f + 0.68f * FastOutSlowInEasing.transform(tri)
            }
            val h = size.height * scale
            drawRoundRect(
                color = color.copy(alpha = if (playing) 1f else 0.5f),
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Empty state
// ---------------------------------------------------------------------------------------------

/** The one empty state of every lineup (station, playlist, Up Next), with an optional action under the text. */
@Composable
fun EmptyLineup(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    /** Smaller padding and icon, for the Scanner's own "Coming up next". */
    compact: Boolean = false,
    action: (@Composable () -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = if (compact) 0.dp else 12.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 16.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                contentDescription = null,
                modifier = Modifier.size(if (compact) 28.dp else 36.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = Typography.titleMediumEmphasized,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = body,
                style = Typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (action != null) {
                Spacer(Modifier.height(12.dp))
                action()
            }
        }
    }
}
