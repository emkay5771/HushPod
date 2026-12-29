package app.hushpod.billing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Dynamic M3E Variation 4 **HushPod Plus** mark:
 * - From 16 dp: the logo, a waveform with a taller center bar and the app icon's diagonal cut.
 * - Below 16 dp (badges): a plain two-color plus, because the waveform's gaps close up.
 */
@Composable
fun HushPodPlusMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    cutoutColor: Color = MaterialTheme.colorScheme.surface,
    verticalBarColor: Color = MaterialTheme.colorScheme.tertiary,
    waveDotsColor: Color = MaterialTheme.colorScheme.primary
) {
    val merged = size < 16.dp
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 96f
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f

        if (merged) {
            val arm = 68f * s
            val thick = 16f * s
            val cr = CornerRadius(thick / 2f, thick / 2f)
            drawRoundRect(
                color = waveDotsColor,
                topLeft = Offset(cx - arm / 2f, cy - thick / 2f),
                size = Size(arm, thick),
                cornerRadius = cr
            )
            drawRoundRect(
                color = verticalBarColor,
                topLeft = Offset(cx - thick / 2f, cy - arm / 2f),
                size = Size(thick, arm),
                cornerRadius = cr
            )
        } else {
            val bw = 15f * s
            val bh = 66f * s
            val innerR = 8.5f * s
            val outerR = 6.5f * s
            val innerOff = 22f * s
            val outerOff = 38f * s

            drawRoundRect(
                color = waveDotsColor,
                topLeft = Offset(cx - innerOff - innerR, cy - 10.5f * s),
                size = Size(innerR * 2f, 21f * s),
                cornerRadius = CornerRadius(innerR, innerR)
            )
            drawCircle(
                color = waveDotsColor,
                radius = outerR,
                center = Offset(cx - outerOff, cy)
            )
            drawRoundRect(
                color = waveDotsColor,
                topLeft = Offset(cx + innerOff - innerR, cy - 10.5f * s),
                size = Size(innerR * 2f, 21f * s),
                cornerRadius = CornerRadius(innerR, innerR)
            )
            drawCircle(
                color = waveDotsColor,
                radius = outerR,
                center = Offset(cx + outerOff, cy)
            )
            drawRoundRect(
                color = verticalBarColor,
                topLeft = Offset(cx - bw / 2f, cy - bh / 2f),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f)
            )
            drawLine(
                color = cutoutColor,
                start = Offset(cx - 11f * s, cy + 11f * s),
                end = Offset(cx + 11f * s, cy - 11f * s),
                strokeWidth = 5f * s,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun HushPodPlusWordmark(
    modifier: Modifier = Modifier,
    title: String = "HushPod",
    cutoutColor: Color = MaterialTheme.colorScheme.surface,
    style: TextStyle = MaterialTheme.typography.headlineSmall,
    markSize: Dp = 26.dp
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = style,
            fontWeight = FontWeight.Bold
        )
        HushPodPlusMark(
            size = markSize,
            cutoutColor = cutoutColor,
            modifier = Modifier.offset(y = (-4).dp)
        )
    }
}

@Composable
fun HushPodPlusBadge(
    modifier: Modifier = Modifier,
    label: String = "Plus"
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            HushPodPlusMark(
                size = 13.dp,
                cutoutColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
