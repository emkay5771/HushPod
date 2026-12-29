package app.hushpod.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import app.hushpod.R
import java.util.Locale

/**
 * The drawing tools both sharing cards use.
 *
 * Every card is [WIDTH] × [HEIGHT] pixels and every size is in those pixels, so the picture is the same on
 * every phone: screen density, font size and light or dark mode don't change it. Drawing works on any thread.
 */
internal object ShareCardCanvas {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    /** Space kept free around the content. */
    const val PADDING = 81f
    const val CONTENT_WIDTH = WIDTH - 2 * PADDING

    @Volatile
    private var typefaces: Map<Int, Typeface>? = null

    fun typeface(context: Context, weight: Int): Typeface {
        val loaded = typefaces ?: WEIGHTS.associateWith { loadTypeface(context, it) }.also { typefaces = it }
        return loaded.getValue(weight)
    }

    private val WEIGHTS = listOf(400, 500, 600, 700)

    private fun loadTypeface(context: Context, weight: Int): Typeface = runCatching {
        val font = Font.Builder(context.resources, R.font.google_sans_flex)
            .setFontVariationSettings("'wght' $weight")
            .setWeight(weight)
            .build()
        Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
            .setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
            // For letters and emoji that our own font doesn't have.
            .setSystemFallback("sans-serif")
            .build()
    }.getOrNull() ?: Typeface.create(Typeface.SANS_SERIF, weight, false)

    fun newCard(background: Int): Pair<Bitmap, Canvas> {
        val bitmap = createBitmap(WIDTH, HEIGHT)
        // Text sizes are pixels; without this, drawing on a bitmap can scale to the phone's density.
        bitmap.density = Bitmap.DENSITY_NONE
        return bitmap to Canvas(bitmap).apply { drawColor(background) }
    }

    fun textPaint(
        context: Context,
        size: Float,
        weight: Int,
        color: Int,
        letterSpacing: Float = 0f
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = typeface(context, weight)
        textSize = size
        this.color = color
        this.letterSpacing = letterSpacing
        textLocale = localeOf(context)
    }

    fun localeOf(context: Context): Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()

    /**
     * [text] in at most [maxLines] lines of [width]. The text shrinks to [minSize] before anything is cut off,
     * and only then ends with "…".
     */
    fun fitText(
        text: String,
        paint: TextPaint,
        width: Float,
        maxLines: Int,
        minSize: Float,
        lineSpacing: Float = 1f
    ): StaticLayout {
        val sized = TextPaint(paint)
        fun layout(limitLines: Boolean): StaticLayout {
            val builder = StaticLayout.Builder.obtain(text, 0, text.length, sized, width.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0f, lineSpacing)
                .setBreakStrategy(if (maxLines > 1) LineBreaker.BREAK_STRATEGY_BALANCED else LineBreaker.BREAK_STRATEGY_SIMPLE)
            if (limitLines) builder.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
            return builder.build()
        }
        while (true) {
            val full = layout(limitLines = false)
            // A single long word is broken in the middle rather than cut off; shrink for that, too.
            val longestWord = text.split(' ', '\n').maxOfOrNull { sized.measureText(it) } ?: 0f
            if (full.lineCount <= maxLines && longestWord <= width) return full
            if (sized.textSize <= minSize) return layout(limitLines = true)
            sized.textSize = (sized.textSize * 0.94f).coerceAtLeast(minSize)
        }
    }

    /** Draws [layout] with its top left corner at [x], [y] and returns the y below it. */
    fun Canvas.drawLayout(layout: StaticLayout, x: Float, y: Float): Float {
        withTranslation(x, y) { layout.draw(this) }
        return y + layout.height
    }

    /** One line of text, vertically centered on [centerY]. */
    fun Canvas.drawLine(text: String, x: Float, centerY: Float, paint: TextPaint) {
        val metrics = paint.fontMetrics
        drawText(text, x, centerY - (metrics.ascent + metrics.descent) / 2f, paint)
    }

    /** A cover cropped to a rounded square, or the podcast's first letter when its picture didn't load. */
    fun Canvas.drawCover(
        context: Context,
        cover: ShareCardCover,
        dst: RectF,
        radius: Float,
        fallbackBackground: Int,
        fallbackText: Int
    ) {
        val picture = cover.picture
        if (picture == null) {
            drawRoundRect(dst, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fallbackBackground })
            val letter = firstLetter(cover.title, localeOf(context)) ?: return
            val paint = textPaint(context, dst.height() * 0.46f, 700, fallbackText)
            drawLine(letter, dst.centerX() - paint.measureText(letter) / 2f, dst.centerY(), paint)
            return
        }
        val scale = maxOf(dst.width() / picture.width, dst.height() / picture.height)
        val shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(
            Matrix().apply {
                setScale(scale, scale)
                postTranslate(
                    dst.centerX() - picture.width * scale / 2f,
                    dst.centerY() - picture.height * scale / 2f
                )
            }
        )
        drawRoundRect(
            dst, radius, radius,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        )
    }

    /** The HushPod logo in a square with its top left corner at [x], [y]. [cut] is the color behind it. */
    fun Canvas.drawLogo(x: Float, y: Float, size: Float, mic: Int, waves: Int, cut: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        save()
        // The app icon's 108-unit artwork, cropped to its middle 68 units.
        translate(x, y)
        scale(size / 68f, size / 68f)
        translate(-20f, -20f)
        fun arcs(radius: Float, halfAngle: Float, width: Float) {
            val box = RectF(54f - radius, 54f - radius, 54f + radius, 54f + radius)
            paint.color = waves
            paint.strokeWidth = width
            drawArc(box, 180f - halfAngle, halfAngle * 2, false, paint)
            drawArc(box, -halfAngle, halfAngle * 2, false, paint)
        }
        arcs(radius = 22f, halfAngle = 36f, width = 4.8f)
        arcs(radius = 31f, halfAngle = 40f, width = 4.4f)
        drawRoundRect(47f, 36f, 61f, 61f, 7f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mic })
        paint.color = mic
        paint.strokeWidth = 5f
        drawArc(RectF(40.5f, 42f, 67.5f, 69f), 0f, 180f, false, paint)
        paint.color = cut
        paint.strokeWidth = 6.4f
        drawLine(40.5f, 68.5f, 67.5f, 41.5f, paint)
        restore()
    }

    internal fun firstLetter(title: String, locale: Locale): String? {
        val start = title.indexOfFirst { it.isLetterOrDigit() }
        if (start < 0) return null
        val codePoint = title.codePointAt(start)
        return String(Character.toChars(codePoint)).uppercase(locale)
    }
}

/** A podcast on a card. [picture] is null when it didn't load in time. */
internal class ShareCardCover(val title: String, val picture: Bitmap?)
