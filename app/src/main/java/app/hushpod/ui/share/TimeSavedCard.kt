package app.hushpod.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.text.format.DateFormat
import app.hushpod.R
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.automute.storage.AutoMuteDao
import app.hushpod.automute.storage.ReclaimedMoment
import app.hushpod.scanner.StationPortabilityManager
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
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The month or year a card is about, in the phone's own time zone. */
internal sealed interface TimeSavedPeriod {
    val firstDay: LocalDate
    val dayAfter: LocalDate

    /** One bar for each day of a month, or each month of a year. */
    val barCount: Int
    fun barOf(day: LocalDate): Int

    data class Month(val month: YearMonth) : TimeSavedPeriod {
        override val firstDay: LocalDate get() = month.atDay(1)
        override val dayAfter: LocalDate get() = month.plusMonths(1).atDay(1)
        override val barCount get() = month.lengthOfMonth()
        override fun barOf(day: LocalDate) = day.dayOfMonth - 1
    }

    data class WholeYear(val year: Year) : TimeSavedPeriod {
        override val firstDay: LocalDate get() = year.atDay(1)
        override val dayAfter: LocalDate get() = year.plusYears(1).atDay(1)
        override val barCount get() = 12
        override fun barOf(day: LocalDate) = day.monthValue - 1
    }

    fun startMs(zone: ZoneId): Long = firstDay.atStartOfDay(zone).toInstant().toEpochMilli()
    fun endMs(zone: ZoneId): Long = dayAfter.atStartOfDay(zone).toInstant().toEpochMilli()
}

/** "December 2026" or "2026". */
internal fun TimeSavedPeriod.title(locale: Locale): String = when (this) {
    is TimeSavedPeriod.Month -> month
        .format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMM"), locale))
        .capitalized(locale)
    is TimeSavedPeriod.WholeYear -> year.toString()
}

/** "December" */
internal fun YearMonth.monthName(locale: Locale): String =
    month.getDisplayName(TextStyle.FULL_STANDALONE, locale).capitalized(locale)

private fun String.capitalized(locale: Locale) = replaceFirstChar { it.titlecase(locale) }

/** What was skipped in a period. */
internal class TimeSavedSummary(
    val period: TimeSavedPeriod,
    val totalMs: Long,
    /** Milliseconds per bar. Days or months that haven't come yet are left out, so they aren't drawn as quiet. */
    val bars: List<Long>,
    /** Podcast addresses, most time saved first. */
    val podcasts: List<String>,
    val episodeIds: Set<String>
)

internal fun summarizeTimeSaved(
    period: TimeSavedPeriod,
    moments: List<ReclaimedMoment>,
    zone: ZoneId,
    today: LocalDate
): TimeSavedSummary {
    val bars = LongArray(period.barCount)
    val byPodcast = LinkedHashMap<String, Long>()
    val episodeIds = LinkedHashSet<String>()
    var total = 0L
    for (moment in moments) {
        val day = Instant.ofEpochMilli(moment.createdAt).atZone(zone).toLocalDate()
        if (day < period.firstDay || day >= period.dayAfter || moment.savedMs <= 0L) continue
        bars[period.barOf(day)] += moment.savedMs
        total += moment.savedMs
        episodeIds += moment.episodeId
        if (moment.podcastOrigin.isNotBlank()) byPodcast.merge(moment.podcastOrigin, moment.savedMs, Long::plus)
    }
    val lastSaved = bars.indexOfLast { it > 0L }
    val shown = when {
        today >= period.dayAfter -> period.barCount
        today < period.firstDay -> lastSaved + 1
        else -> maxOf(period.barOf(today), lastSaved) + 1
    }
    return TimeSavedSummary(
        period = period,
        totalMs = total,
        bars = bars.take(shown),
        podcasts = byPodcast.entries.sortedByDescending { it.value }.map { it.key },
        episodeIds = episodeIds
    )
}

/** How many more episodes fit in the saved time, using the length of the episodes it was saved in. */
internal fun moreEpisodes(totalMs: Long, episodeLengthsSec: List<Int>): Int {
    val lengths = episodeLengthsSec.filter { it > 0 }
    if (lengths.isEmpty()) return 0
    return (totalMs / 1000.0 / lengths.average()).toInt()
}

/**
 * The podcasts that may be on the card, most time saved first. Private feeds and podcasts that are gone from
 * the phone are left out.
 */
internal class TimeSavedPodcasts(
    val shown: List<PodcastModel>,
    /** The podcast that really is at the top, or null when that one is private or gone. */
    val top: PodcastModel?
)

internal fun podcastsForCard(origins: List<String>, podcasts: List<PodcastModel>): TimeSavedPodcasts {
    val byOrigin = podcasts.associateBy { it.origin }
    fun shareable(origin: String) = byOrigin[origin]?.takeUnless { StationPortabilityManager.isPrivatePodcast(it) }
    return TimeSavedPodcasts(
        shown = origins.mapNotNull(::shareable).take(MAX_COVERS),
        top = origins.firstOrNull()?.let(::shareable)
    )
}

private const val MAX_COVERS = 3
private const val COVER_PX = 103

internal class TimeSavedCardContent(
    val summary: TimeSavedSummary,
    val moreEpisodes: Int,
    val covers: List<ShareCardCover>,
    val topPodcast: String?
)

/** Reads everything the card needs from the phone's own databases. */
internal suspend fun loadTimeSavedCard(
    context: Context,
    dao: AutoMuteDao,
    db: AppDatabase,
    period: TimeSavedPeriod,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone)
): TimeSavedCardContent {
    val summary = summarizeTimeSaved(period, dao.reclaimedBetween(period.startMs(zone), period.endMs(zone)), zone, today)
    val lengths = summary.episodeIds.chunked(500).flatMap { db.podcastEpisodes().durationsSync(it) }
    val podcasts = podcastsForCard(summary.podcasts, db.podcasts().allSync())
    return TimeSavedCardContent(
        summary = summary,
        moreEpisodes = moreEpisodes(summary.totalMs, lengths),
        covers = ShareCardFiles.loadCovers(context, podcasts.shown.map { it.fetchTitle() to it.imageUrl }, COVER_PX * 2),
        topPodcast = podcasts.top?.fetchTitle()?.takeIf { it.isNotBlank() }
    )
}

/** The big number on the card, split into its parts: "4" "h" "12" "m". */
internal fun timeParts(totalMs: Long, hours: String, minutes: String, seconds: String): List<Pair<String, String>> {
    val totalSec = (totalMs / 1000).coerceAtLeast(0)
    if (totalSec in 1..59) return listOf("$totalSec" to seconds)
    val h = totalSec / 3600
    val m = totalSec % 3600 / 60
    return buildList {
        if (h > 0) add("$h" to hours)
        if (m > 0 || h == 0L) add("$m" to minutes)
    }
}

internal object TimeSavedCardRenderer {
    private const val BACKGROUND = 0xFF0D3532.toInt()
    private const val TEXT = 0xFFE8F7F3.toInt()
    private const val SOFT_TEXT = 0xFFA5CFC7.toInt()
    private const val NOTE_TEXT = 0xFFC7E4DE.toInt()
    private const val MINT = 0xFF5EEAD4.toInt()
    private const val QUIET = 0xFF2A5A55.toInt()

    private const val BAR_AREA = 335f
    private const val BAR_GAP = 9.7f
    private const val QUIET_DOT = 17f
    private const val LOGO = 105f

    fun draw(context: Context, content: TimeSavedCardContent, showPodcasts: Boolean): Bitmap {
        val (bitmap, canvas) = ShareCardCanvas.newCard(BACKGROUND)
        val summary = content.summary
        val left = PADDING

        // Top: the month or year, the time and what it is.
        var y = canvas.drawLayout(
            fitText(summary.period.title(ShareCardCanvas.localeOf(context)), textPaint(context, 45f, 400, SOFT_TEXT), CONTENT_WIDTH, 1, 30f),
            left, PADDING
        )
        y += 16f
        y = drawTime(context, canvas, summary.totalMs, y)
        y += 30f
        y = canvas.drawLayout(
            fitText(context.getString(R.string.card_saved_what), textPaint(context, 69f, 600, TEXT, -0.02f), CONTENT_WIDTH, 2, 48f),
            left, y
        )

        // Bottom: the logo line, and the podcasts or the note above it.
        val logoCenter = HEIGHT - PADDING - LOGO / 2
        canvas.drawLogo(left, logoCenter - LOGO / 2, LOGO, mic = 0xFFF4FBF9.toInt(), waves = MINT, cut = BACKGROUND)
        canvas.drawLine("HushPod", left + LOGO + 22f, logoCenter, textPaint(context, 46f, 700, TEXT, -0.02f))
        val site = textPaint(context, 38f, 500, TEXT).apply { alpha = 204 }
        canvas.drawLine(SITE, WIDTH - PADDING - site.measureText(SITE), logoCenter, site)

        val noteBottom = HEIGHT - PADDING - LOGO - 54f
        val noteTop = drawNote(context, canvas, content, showPodcasts, noteBottom)

        drawBars(canvas, summary, centerY = (y + noteTop) / 2f, height = minOf(BAR_AREA, noteTop - y - 60f))
        return bitmap
    }

    private fun drawTime(context: Context, canvas: android.graphics.Canvas, totalMs: Long, top: Float): Float {
        val parts = timeParts(
            totalMs,
            context.getString(R.string.card_unit_hours),
            context.getString(R.string.card_unit_minutes),
            context.getString(R.string.card_unit_seconds)
        )
        val number = textPaint(context, 270f, 700, TEXT, -0.055f)
        val unit = textPaint(context, 135f, 700, MINT, -0.03f)
        fun width() = parts.sumOf { (n, u) ->
            (number.measureText(n) + unit.measureText(u)).toDouble() + number.textSize * 0.04
        } + (parts.size - 1) * number.textSize * 0.1
        // "1.284 sa 45 dk" still has to fit.
        val full = width()
        if (full > CONTENT_WIDTH) {
            val scale = (CONTENT_WIDTH / full).toFloat()
            number.textSize *= scale
            unit.textSize *= scale
        }
        val baseline = top + 270f * 0.86f
        var x = PADDING - number.textSize * 0.03f
        parts.forEachIndexed { index, (n, u) ->
            if (index > 0) x += number.textSize * 0.1f
            canvas.drawText(n, x, baseline, number)
            x += number.measureText(n) + number.textSize * 0.04f
            canvas.drawText(u, x, baseline, unit)
            x += unit.measureText(u)
        }
        return baseline
    }

    /** Draws the line above the logo and returns its top. */
    private fun drawNote(
        context: Context,
        canvas: android.graphics.Canvas,
        content: TimeSavedCardContent,
        showPodcasts: Boolean,
        bottom: Float
    ): Float {
        val withCovers = showPodcasts && content.covers.isNotEmpty()
        val note = when {
            withCovers -> content.topPodcast?.let { context.getString(R.string.card_saved_most_from, it) }
            content.moreEpisodes > 0 -> context.resources.getQuantityString(
                R.plurals.card_saved_more_episodes, content.moreEpisodes, content.moreEpisodes
            )
            else -> null
        }
        var x = PADDING
        if (withCovers) {
            for (cover in content.covers) {
                canvas.drawCover(
                    context, cover, RectF(x, bottom - COVER_PX, x + COVER_PX, bottom), 22f,
                    fallbackBackground = QUIET, fallbackText = TEXT
                )
                x += COVER_PX + 26f
            }
        }
        if (note != null) {
            val text = fitText(note, textPaint(context, 41f, 400, NOTE_TEXT), WIDTH - PADDING - x, 2, 34f)
            val rowHeight = if (withCovers) COVER_PX.toFloat() else text.height.toFloat()
            canvas.drawLayout(text, x, bottom - rowHeight / 2 - text.height / 2f)
        }
        // Always the covers' height, so turning them on doesn't move the bars.
        return bottom - COVER_PX
    }

    private fun drawBars(canvas: android.graphics.Canvas, summary: TimeSavedSummary, centerY: Float, height: Float) {
        val slots = summary.period.barCount
        val width = (CONTENT_WIDTH - BAR_GAP * (slots - 1)) / slots
        val most = summary.bars.maxOrNull() ?: 0L
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        summary.bars.forEachIndexed { index, ms ->
            val barHeight = if (ms > 0L && most > 0L) height * (0.14f + 0.86f * ms / most) else QUIET_DOT
            paint.color = if (ms > 0L) MINT else QUIET
            val x = PADDING + index * (width + BAR_GAP)
            // On the yearly card a quiet month is a dot in the middle of its place, not a wide dash.
            val inset = if (ms > 0L) 0f else ((width - QUIET_DOT) / 2f).coerceAtLeast(0f)
            val rect = RectF(x + inset, centerY - barHeight / 2, x + width - inset, centerY + barHeight / 2)
            val radius = minOf(rect.width(), rect.height()) / 2f
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    private const val SITE = "hushpod.app"
}
