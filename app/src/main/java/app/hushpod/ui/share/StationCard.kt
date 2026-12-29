package app.hushpod.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.ContextCompat
import app.hushpod.R
import app.hushpod.api.db.model.StationDurationFilter
import app.hushpod.api.db.model.StationMode
import app.hushpod.api.db.model.StationScope
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.scanner.ScannerPalette
import app.hushpod.ui.scanner.labelRes
import app.hushpod.ui.share.ShareCardCanvas.CONTENT_WIDTH
import app.hushpod.ui.share.ShareCardCanvas.HEIGHT
import app.hushpod.ui.share.ShareCardCanvas.PADDING
import app.hushpod.ui.share.ShareCardCanvas.WIDTH
import app.hushpod.ui.share.ShareCardCanvas.drawCover
import app.hushpod.ui.share.ShareCardCanvas.drawLayout
import app.hushpod.ui.share.ShareCardCanvas.drawLine
import app.hushpod.ui.share.ShareCardCanvas.drawLogo
import app.hushpod.ui.share.ShareCardCanvas.fitText
import app.hushpod.ui.share.ShareCardCanvas.textPaint
import kotlin.math.cos
import kotlin.math.sin

/**
 * What the picture of a shared station shows. It's made only from what the link itself carries, and private
 * feeds are taken out of that first, so they can't get into the picture.
 */
internal class StationCardContent(
    val name: String,
    val accentColor: String,
    val mode: StationMode,
    val length: StationDurationFilter,
    val podcastCount: Int,
    /** Title and picture address of the podcasts whose covers are shown. */
    val covers: List<Pair<String, String>>
)

internal const val STATION_CARD_COVERS = 5

/** [scope] is the station's own: one that plays every podcast has no covers, or the picture would show a whole library. */
internal fun stationCardContent(payload: HushStationSharePayload, scope: StationScope) = StationCardContent(
    name = payload.name.trim(),
    accentColor = payload.accentColor,
    mode = StationMode.fromDb(payload.mode),
    length = StationDurationFilter.fromDb(payload.durationFilter),
    podcastCount = payload.shows.size,
    covers = if (scope == StationScope.ALL_SHOWS) {
        emptyList()
    } else {
        payload.shows.take(STATION_CARD_COVERS).map { it.title to it.imageUrl }
    }
)

/** The card's colors: a deep background in the station's own color, with text that's easy to read on it. */
internal data class StationCardColors(val background: Int, val text: Int, val accent: Int)

internal fun stationCardColors(accentHex: String): StationCardColors {
    val accent = ScannerPalette.normalizeHex(accentHex).drop(1).toInt(16) or (0xFF shl 24)
    val (hue, saturation) = hueAndSaturation(accent)
    val background = hsl(hue, (saturation * 0.6f).coerceAtMost(0.5f), 0.2f)
    return StationCardColors(
        background = background,
        text = hsl(hue, saturation.coerceAtMost(0.6f), 0.95f),
        accent = ScannerPalette.legibleTone(accent, intArrayOf(background), lighten = true)
    )
}

private fun hueAndSaturation(argb: Int): Pair<Float, Float> {
    val r = (argb shr 16 and 0xFF) / 255f
    val g = (argb shr 8 and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    if (delta == 0f) return 0f to 0f
    val hue = when (max) {
        r -> ((g - b) / delta + 6f) % 6f
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    } * 60f
    return hue to delta / (1f - kotlin.math.abs(max + min - 1f)).coerceAtLeast(0.001f)
}

private fun hsl(hue: Float, saturation: Float, lightness: Float): Int {
    val amplitude = saturation * minOf(lightness, 1f - lightness)
    fun channel(n: Int): Int {
        val k = (n + hue / 30f) % 12f
        val value = lightness - amplitude * maxOf(-1f, minOf(k - 3f, 9f - k, 1f))
        return Math.round(value.coerceIn(0f, 1f) * 255f)
    }
    return (0xFF shl 24) or (channel(0) shl 16) or (channel(8) shl 8) or channel(4)
}

private const val COVER_GAP = 23.8f
private const val COVER_SIZE = (CONTENT_WIDTH - COVER_GAP * (STATION_CARD_COVERS - 1)) / STATION_CARD_COVERS

internal suspend fun createStationCard(context: Context, content: StationCardContent): Bitmap {
    val covers = ShareCardFiles.loadCovers(context, content.covers, (COVER_SIZE * 2).toInt())
    return StationCardRenderer.draw(context, content, covers)
}

internal object StationCardRenderer {
    private const val LOGO = 105f

    fun draw(context: Context, content: StationCardContent, covers: List<ShareCardCover>): Bitmap {
        val colors = stationCardColors(content.accentColor)
        val (bitmap, canvas) = ShareCardCanvas.newCard(colors.background)

        val iconSize = 71f
        ContextCompat.getDrawable(context, R.drawable.ic_car_stations)?.mutate()?.apply {
            setTint(colors.accent)
            setBounds(PADDING.toInt(), PADDING.toInt(), (PADDING + iconSize).toInt(), (PADDING + iconSize).toInt())
            draw(canvas)
        }
        val kind = textPaint(context, 45f, 600, colors.accent)
        canvas.drawLine(context.getString(R.string.card_station_kind), PADDING + iconSize + 22f, PADDING + iconSize / 2, kind)

        var y = PADDING + iconSize + 32f
        y = canvas.drawLayout(
            fitText(content.name, textPaint(context, 136f, 700, colors.text, -0.045f), CONTENT_WIDTH, 2, 84f, lineSpacing = 0.9f),
            PADDING, y
        )
        y += 28f
        val detail = textPaint(context, 47.5f, 400, colors.text).apply { alpha = 209 }
        for (line in listOf(countLine(context, content), orderLine(context, content))) {
            y = canvas.drawLayout(fitText(line, detail, CONTENT_WIDTH, 1, 34f), PADDING, y) + 8f
        }

        y += 50f
        covers.forEachIndexed { index, cover ->
            val x = PADDING + index * (COVER_SIZE + COVER_GAP)
            val box = RectF(x, y, x + COVER_SIZE, y + COVER_SIZE)
            canvas.drawRoundRect(box, 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors.background
                setShadowLayer(26f, 0f, 10f, 0x47000000)
            })
            canvas.drawCover(context, cover, box, 28f, blend(colors.background, colors.accent, 0.3f), colors.text)
        }

        drawDial(canvas, colors)
        val dialColor = blend(colors.background, colors.text, 0.07f)
        val brand = textPaint(context, 46f, 700, colors.text, -0.02f)
        val brandWidth = LOGO + 22f + brand.measureText("HushPod")
        val brandLeft = (WIDTH - brandWidth) / 2f
        val brandCenter = HEIGHT - 65f - LOGO / 2
        canvas.drawLogo(brandLeft, brandCenter - LOGO / 2, LOGO, mic = colors.text, waves = colors.accent, cut = dialColor)
        canvas.drawLine("HushPod", brandLeft + LOGO + 22f, brandCenter, brand)
        return bitmap
    }

    private fun countLine(context: Context, content: StationCardContent): String =
        if (content.podcastCount > 0) {
            context.resources.getQuantityString(R.plurals.card_station_podcasts, content.podcastCount, content.podcastCount)
        } else {
            context.getString(R.string.card_station_own_podcasts)
        }

    private fun orderLine(context: Context, content: StationCardContent): String = listOfNotNull(
        context.getString(content.mode.labelRes()),
        content.length.takeIf { it != StationDurationFilter.ANY }?.let { context.getString(it.labelRes()) }
    ).joinToString(" · ")

    /** The Scanner's dial, rising from the bottom edge. */
    private fun drawDial(canvas: android.graphics.Canvas, colors: StationCardColors) {
        val unit = WIDTH / 400f
        val centerX = WIDTH / 2f
        val centerY = HEIGHT.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.text
            alpha = 18
        }
        canvas.drawCircle(centerX, centerY, 136f * unit, paint)
        paint.strokeCap = Paint.Cap.ROUND
        fun ray(angle: Double, from: Float, to: Float) = canvas.drawLine(
            centerX + (cos(angle) * from * unit).toFloat(), centerY + (sin(angle) * from * unit).toFloat(),
            centerX + (cos(angle) * to * unit).toFloat(), centerY + (sin(angle) * to * unit).toFloat(),
            paint
        )
        paint.strokeWidth = 2.5f * unit
        for (tick in 0..40) {
            val big = tick % 5 == 0
            paint.alpha = if (big) 153 else 71
            ray(Math.PI + Math.PI * tick / 40, if (big) 150f else 158f, 168f)
        }
        paint.color = colors.accent
        paint.strokeWidth = 7f * unit
        ray(-Math.PI / 2 + 0.33, 112f, 172f)
    }

    private fun blend(under: Int, over: Int, amount: Float): Int {
        fun channel(shift: Int): Int {
            val a = under shr shift and 0xFF
            val b = over shr shift and 0xFF
            return Math.round(a + (b - a) * amount) shl shift
        }
        return (0xFF shl 24) or channel(16) or channel(8) or channel(0)
    }
}
