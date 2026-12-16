package app.hushpod.ui.scanner

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.scanner.ScannerPalette
import kotlinx.coroutines.delay

/** How long every Scanner "… · Undo" stays up before accessibility scaling (one value everywhere). */
const val UNDO_VISIBLE_MS = 6_000L

/** Resting height: keeps the embedded Undo button at a >= 48 dp hit target. */
private const val UNDO_STRIP_HEIGHT_DP = 56f

/**
 * [UNDO_VISIBLE_MS], lengthened when the user asked Android for more time to act (Accessibility → Time to take
 * action), as Material snackbars do.
 */
@Composable
fun rememberUndoTimeoutMs(): Long {
    val a11y = LocalAccessibilityManager.current
    return remember(a11y) {
        a11y?.calculateRecommendedTimeoutMillis(
            UNDO_VISIBLE_MS,
            containsIcons = true,
            containsText = true,
            containsControls = true
        ) ?: UNDO_VISIBLE_MS
    }
}

/**
 * The one Undo pattern of the Scanner: the in-list strip with the dashed outline and a countdown bar in the
 * channel's accent. Used by the Scanner's "Coming up next", the lineup sheet and Now Playing.
 *
 * It runs its own timer and calls [onTimeout] when it runs out; a new [key] restarts it. TalkBack announces it
 * (polite live region) and reads Undo as a button.
 */
@Composable
fun ScannerUndoStrip(
    key: Any,
    message: String,
    detail: String?,
    accent: Color,
    onUndo: () -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.SkipNext,
    /** Height of the row the strip replaces, so it folds down from it instead of jumping. */
    fromRowHeightPx: Int = 0,
    /**
     * When the strip expires (SystemClock.elapsedRealtime), for a caller that runs the timeout itself because the
     * strip can be off screen (in a scrolled list) when it should expire. Null: the strip times out on its own.
     */
    deadlineElapsedMs: Long? = null
) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val density = LocalDensity.current
    val timeoutMs = rememberUndoTimeoutMs()
    val latestOnTimeout by rememberUpdatedState(onTimeout)
    val stripHeight = remember(key) {
        Animatable(
            if (fromRowHeightPx > 0) with(density) { fromRowHeightPx.toDp().value.coerceAtLeast(UNDO_STRIP_HEIGHT_DP) }
            else UNDO_STRIP_HEIGHT_DP
        )
    }
    LaunchedEffect(key) {
        stripHeight.animateTo(UNDO_STRIP_HEIGHT_DP, tween(260, easing = M3E_EMPHASIZED_DECELERATE))
    }
    val remainingMs = remember(key, deadlineElapsedMs) {
        deadlineElapsedMs?.let { (it - SystemClock.elapsedRealtime()).coerceIn(0L, timeoutMs) } ?: timeoutMs
    }
    val countdown = remember(key) { Animatable(remainingMs.toFloat() / timeoutMs.coerceAtLeast(1L)) }
    LaunchedEffect(key) {
        countdown.animateTo(0f, tween(remainingMs.toInt(), easing = LinearEasing))
    }
    if (deadlineElapsedMs == null) {
        LaunchedEffect(key) {
            delay(timeoutMs)
            latestOnTimeout()
        }
    }
    // "Undo" sits on a light wash of the accent: step the accent until it reads at 4.5:1 there.
    val undoInk = remember(accent, surface) {
        val bg = accent.copy(alpha = 0.16f).compositeOver(surface).toArgb()
        Color(ScannerPalette.legibleTone(accent.toArgb(), intArrayOf(bg), lighten = ScannerPalette.relativeLuminance(bg) < 0.18))
    }
    val undoLabel = stringResource(R.string.scanner_action_undo)
    Box(
        modifier = modifier
            // Height and countdown are read at layout/draw time only, so their animations never recompose.
            .layout { measurable, constraints ->
                val minH = stripHeight.value.dp.roundToPx().coerceAtMost(constraints.maxHeight)
                val placeable = measurable.measure(constraints.copy(minHeight = maxOf(constraints.minHeight, minH)))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .clip(RoundedCornerShape(12.dp))
            .background(surface.copy(alpha = 0.6f))
            .drawWithCache {
                val stroke = 1.dp.toPx()
                val dashed = Stroke(
                    width = stroke,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                )
                val corner = CornerRadius(12.dp.toPx() - stroke / 2f)
                onDrawBehind {
                    drawRoundRect(
                        color = outline,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = corner,
                        style = dashed
                    )
                }
            }
            .semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite },
        propagateMinConstraints = true
    ) {
        // The countdown bar draws in its own layer so its frames don't redraw the outline.
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer()
                .drawBehind {
                    val barH = 2.dp.toPx()
                    drawRect(
                        color = accent.copy(alpha = 0.55f),
                        topLeft = Offset(12.dp.toPx(), size.height - barH - 3.dp.toPx()),
                        size = Size((size.width - 24.dp.toPx()) * countdown.value, barH)
                    )
                }
        )
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = undoInk,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = buildAnnotatedString {
                    append(message)
                    if (!detail.isNullOrBlank()) {
                        append(" · ")
                        pushStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface))
                        append(detail)
                        pop()
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClickLabel = undoLabel, role = Role.Button, onClick = onUndo),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(undoLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = undoInk)
                }
            }
        }
    }
}
