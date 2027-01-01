package app.hushpod.ui.component.plus

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.billing.HushPodPlusMark

/**
 * What to say when someone taps something that comes with Plus. [text] is for a version that sells Plus.
 * Elsewhere it says where to get it. [preview]: the tap shows what it looks like, without saving it.
 */
fun plusMessage(resources: Resources, text: String, preview: Boolean = false): String = when {
    !HushCastCloudFeature.plusOnlyOnPlay -> text
    preview -> resources.getString(R.string.plus_on_play_preview)
    else -> resources.getString(R.string.plus_on_play_locked)
}

/** The button next to [plusMessage]. */
@get:StringRes
val plusActionRes: Int
    get() = if (HushCastCloudFeature.plusOnlyOnPlay) R.string.plus_on_play_more else R.string.appearance_app_icon_see_plans

@Composable
private fun plusDividerLabel(unlocked: Boolean): String =
    stringResource(if (unlocked) R.string.plus_divider_unlocked else R.string.plus_divider_locked)

/**
 * The line between what everyone can use and what comes with Plus, for lists and grids.
 * It says "With Plus", or "Unlocked with Plus" for members ([unlocked]).
 */
@Composable
fun PlusDivider(unlocked: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(Modifier.weight(1f))
        PlusPill(plusDividerLabel(unlocked))
        HorizontalDivider(Modifier.weight(1f))
    }
}

/**
 * The same line between items that sit side by side. [compact] is for tight rows: only the plus
 * sign, with the label left to screen readers.
 */
@Composable
fun PlusRowDivider(unlocked: Boolean, modifier: Modifier = Modifier, compact: Boolean = false) {
    val label = plusDividerLabel(unlocked)
    Column(
        modifier = modifier.semantics(mergeDescendants = true) { if (compact) contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)
    ) {
        val lineHeight = if (compact) 10.dp else 22.dp
        VerticalLine(lineHeight)
        if (compact) {
            HushPodPlusMark(size = 11.dp)
        } else {
            PlusPill(stringResource(R.string.billing_plus_badge))
        }
        VerticalLine(lineHeight)
    }
}

@Composable
private fun VerticalLine(height: Dp) {
    Box(
        Modifier
            .width(1.dp)
            .height(height)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

@Composable
private fun PlusPill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            HushPodPlusMark(size = 10.dp, cutoutColor = MaterialTheme.colorScheme.secondaryContainer)
            Text(text = text, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** The small plus in the corner of something that needs Plus. */
@Composable
fun PlusCornerBadge(modifier: Modifier = Modifier) {
    val plus = stringResource(R.string.billing_plus_badge)
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.semantics { contentDescription = plus }
    ) {
        HushPodPlusMark(modifier = Modifier.padding(3.dp), size = 11.dp)
    }
}
