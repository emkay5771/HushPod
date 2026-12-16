package app.hushpod.scanner

import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.PodcastShowTypeOverride
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The episode's publish time in epoch **milliseconds**, which is what every Scanner rule works in.
 * `podcastEpisode.pubDate` is stored in epoch **seconds** (`parsePubDate` returns `epochSecond`, and
 * `formatPubDate` reads it with `ofEpochSecond`), so reading it raw put every episode in January 1970:
 * Today/24h/week/month filters matched nothing, "New today" never showed, auto-news aged out at once,
 * cadence detection saw no recent drops and unseen dots compared seconds with milliseconds.
 * Values that already look like milliseconds (after March 1973) pass through unchanged.
 */
val PodcastEpisodeModel.pubDateMs: Long
    get() = normalizePubDateMs(pubDate)

fun normalizePubDateMs(raw: Long): Long = if (raw in 1L until 100_000_000_000L) raw * 1000L else raw

enum class ResolvedShowType {
    NEWS,
    SERIAL,
    EPISODIC
}

data class ClassifiedShow(
    val type: ResolvedShowType,
    val isAutoClassified: Boolean,
    val distinctReleaseDays14d: Int
)

data class MultiPartTitleKey(
    val normalizedStem: String,
    val partNumber: Int
)

/**
 * Pure show classification and episode-title heuristics for Scanner:
 * 1. Explicit per-show override (`PodcastSettingsView`) always wins when not `AUTO`.
 * 2. Automatic classification:
 *    - `itunes:type == "serial"` -> [ResolvedShowType.SERIAL] (beats category heuristics)
 *    - `"Daily News"` category + >= 4 release days in past 14d -> [ResolvedShowType.NEWS]
 *    - `"News"` category + >= 8 release days in past 14d + short/dated episodes -> [ResolvedShowType.NEWS]
 *    - Otherwise -> [ResolvedShowType.EPISODIC]
 */
object ShowTypeClassifier {

    private const val FOURTEEN_DAYS_MS = 14L * 24 * 60 * 60 * 1000
    const val AUTO_NEWS_MAX_AGE_MS = 36L * 60 * 60 * 1000

    private val PROMO_PREFIX_REGEX = Regex(
        pattern = "^\\s*(?:trailer|introducing|presenting|announcing|preview|out\\s+today)\\b[\\s:—\\-|]*",
        option = RegexOption.IGNORE_CASE
    )
    private val FEED_DROP_REGEX = Regex("\\bfeed\\s+drop\\b", RegexOption.IGNORE_CASE)
    private val TRAILER_SUFFIX_REGEX = Regex("(?:[\\s:—\\-|(\\[])+trailer[)\\]]?\\s*$", RegexOption.IGNORE_CASE)
    private val BRACKET_PREVIEW_SUFFIX_REGEX = Regex("\\[[^\\]]*\\bpreview\\b[^\\]]*\\]\\s*$", RegexOption.IGNORE_CASE)

    private val DATED_TITLE_REGEX = Regex(
        pattern = "\\b(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|\\d{1,2}/\\d{1,2})\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val PART_PATTERNS = listOf(
        // "Title — Part 2", "Title: Pt. 2", "(Part 2)", "Part 2: Subtitle"
        Regex("^(.*?)[\\s:—\\-|(]*(?:part|pt\\.?)\\s*(\\d{1,2})(?:\\s*of\\s*\\d{1,2})?[)\\s:—\\-|]*(.*)$", RegexOption.IGNORE_CASE),
        // "Title (2/3)"
        Regex("^(.*?)\\s*\\((\\d{1,2})\\s*/\\s*\\d{1,2}\\)\\s*$", RegexOption.IGNORE_CASE),
        // Trailing numeral: "Supernova in the East 1", "Supernova in the East II" -> numeric
        Regex("^(.{4,}?)\\s+(\\d{1,2})\\s*$")
    )

    fun classify(
        podcast: PodcastModel,
        episodes: List<PodcastEpisodeModel>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ClassifiedShow {
        val cutoff14d = nowMs - FOURTEEN_DAYS_MS
        val recentNonTrailers = episodes.filter { ep ->
            ep.pubDateMs in cutoff14d..(nowMs + 86_400_000L) && !isTrailerOrPromo(ep)
        }
        val distinctDays = recentNonTrailers
            .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).toLocalDate() }
            .distinct()
            .size

        when (podcast.showTypeOverrideEnum()) {
            PodcastShowTypeOverride.NEWS -> return ClassifiedShow(ResolvedShowType.NEWS, isAutoClassified = false, distinctReleaseDays14d = distinctDays)
            PodcastShowTypeOverride.SERIAL -> return ClassifiedShow(ResolvedShowType.SERIAL, isAutoClassified = false, distinctReleaseDays14d = distinctDays)
            PodcastShowTypeOverride.EPISODIC -> return ClassifiedShow(ResolvedShowType.EPISODIC, isAutoClassified = false, distinctReleaseDays14d = distinctDays)
            PodcastShowTypeOverride.AUTO -> Unit
        }

        if (podcast.itunesType.trim().equals("serial", ignoreCase = true)) {
            return ClassifiedShow(ResolvedShowType.SERIAL, isAutoClassified = true, distinctReleaseDays14d = distinctDays)
        }

        val catsLower = podcast.categoriesJson.lowercase(Locale.ROOT)
        val hasDailyNews = catsLower.contains("daily news")
        val hasNews = catsLower.contains("news")

        if (hasDailyNews && distinctDays >= 4) {
            return ClassifiedShow(ResolvedShowType.NEWS, isAutoClassified = true, distinctReleaseDays14d = distinctDays)
        }

        if (hasNews && distinctDays >= 8) {
            val sample = recentNonTrailers.ifEmpty { episodes.take(10) }
            val knownDurations = sample.map { it.duration }.filter { it > 0 }.sorted()
            val medianDurSec = if (knownDurations.isNotEmpty()) {
                knownDurations[knownDurations.size / 2]
            } else {
                0
            }
            val datedRatio = if (sample.isNotEmpty()) {
                sample.count { DATED_TITLE_REGEX.containsMatchIn(it.title) || it.title.length <= 52 }.toFloat() / sample.size
            } else {
                0f
            }
            if ((medianDurSec in 1..(45 * 60)) || datedRatio >= 0.5f) {
                return ClassifiedShow(ResolvedShowType.NEWS, isAutoClassified = true, distinctReleaseDays14d = distinctDays)
            }
        }

        return ClassifiedShow(ResolvedShowType.EPISODIC, isAutoClassified = true, distinctReleaseDays14d = distinctDays)
    }

    /**
     * Returns true if [episode] is a trailer or cross-promotional feed drop that Scanner should skip.
     * `episodeType == "bonus"` is allowed unless its title matches a promo/feed-drop pattern.
     */
    fun isTrailerOrPromo(episode: PodcastEpisodeModel): Boolean {
        if (episode.episodeType.trim().equals("trailer", ignoreCase = true)) return true
        return isPromoTitle(episode.title)
    }

    fun isPromoTitle(rawTitle: String): Boolean {
        val title = rawTitle.trim()
        if (title.isEmpty()) return false
        if (PROMO_PREFIX_REGEX.containsMatchIn(title)) {
            // Guard against legitimate titles like "Out Today in Science" only if no separator follows;
            // PROMO_PREFIX_REGEX matches "Introducing: ...", "Trailer - ...", "Preview: ...", etc.
            val lower = title.lowercase(Locale.ROOT)
            if (lower.startsWith("out today")) {
                val rest = title.drop("out today".length).trimStart()
                if (rest.isNotEmpty() && rest[0] !in charArrayOf(':', '—', '-', '|', '!')) {
                    return false
                }
            }
            return true
        }
        if (FEED_DROP_REGEX.containsMatchIn(title)) return true
        if (TRAILER_SUFFIX_REGEX.containsMatchIn(title)) return true
        if (BRACKET_PREVIEW_SUFFIX_REGEX.containsMatchIn(title)) return true
        return false
    }

    /**
     * Extracts a normalized stem + part index for multi-part episodes (e.g. "The Ghost Ship — Part 1" and
     * "The Ghost Ship — Part 2", or "Part 1: Setup" / "Part 2: Payoff" within the same show).
     */
    fun extractMultiPartKey(origin: String, rawTitle: String): MultiPartTitleKey? {
        val trimmed = rawTitle.trim()
        if (trimmed.isEmpty()) return null
        for (regex in PART_PATTERNS) {
            val match = regex.matchEntire(trimmed) ?: continue
            val prefix = match.groupValues.getOrElse(1) { "" }.trim()
            val partNum = match.groupValues.getOrElse(2) { "" }.toIntOrNull() ?: continue
            if (partNum <= 0) continue
            // Avoid mistaking a year (e.g. "2026") or large episode number at end of title for a 2-digit part
            if (regex == PART_PATTERNS.last() && partNum > 20) continue
            val stemSource = prefix.ifBlank { "$origin::__leading_part__" }
            val normalizedStem = stemSource
                .lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
                .ifBlank { origin.lowercase(Locale.ROOT) }
            return MultiPartTitleKey("$origin::$normalizedStem", partNum)
        }
        return null
    }

    /**
     * Median local drop time of the non-trailer episodes, rounded to 15-minute intervals
     * (e.g. 8:00 or 8:15) instead of flattening minutes to :00.
     */
    private fun medianDropTime(
        episodes: List<PodcastEpisodeModel>,
        zoneId: ZoneId
    ): LocalTime? {
        val minsOfDay = episodes
            .asSequence()
            .filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }
            .map { ep ->
                val z = Instant.ofEpochMilli(ep.pubDateMs).atZone(zoneId)
                z.hour * 60 + z.minute
            }
            .sorted()
            .toList()
        if (minsOfDay.isEmpty()) return null
        val medianMin = minsOfDay[minsOfDay.size / 2]
        val roundedMin = (((medianMin + 7) / 15) * 15) % (24 * 60)
        return LocalTime.of(roundedMin / 60, roundedMin % 60)
    }

    /** English clock text for a drop time ("8:00 AM", "8:15 AM"). */
    private fun formatDropTimeUs(time: LocalTime): String =
        (if (time.minute == 0) US_HOUR_FORMAT else US_MINUTE_FORMAT).format(time)

    private val US_HOUR_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:00 a", Locale.US)
    private val US_MINUTE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    /**
     * When today's episode of a frequent show should arrive, if yesterday's episode is the one up now and the
     * show's usual release time today hasn't come yet (the lineup's "New around 8:15 AM · Skip to wait for it").
     * Rounded to 15 minutes. [recentShowEpisodes] should include played episodes: a listener who keeps up has
     * almost nothing unplayed, and the schedule comes from what the show released, not what is left.
     */
    fun estimateUpcomingDropTime(
        episode: PodcastEpisodeModel,
        recentShowEpisodes: List<PodcastEpisodeModel>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): LocalTime? {
        val nowZoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val epDate = Instant.ofEpochMilli(episode.pubDateMs).atZone(zoneId).toLocalDate()
        val today = nowZoned.toLocalDate()
        if (epDate != today.minusDays(1)) return null

        val nonTrailers = recentShowEpisodes
            .filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }
            .sortedByDescending { it.pubDateMs }
            .take(14)
        if (nonTrailers.size < 5) return null
        // Already dropped an episode today? No wait hint needed.
        if (nonTrailers.any { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).toLocalDate() == today }) {
            return null
        }

        val distinctDays14d = nonTrailers
            .filter { it.pubDateMs >= nowMs - FOURTEEN_DAYS_MS }
            .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).toLocalDate() }
            .distinct()
            .size
        if (distinctDays14d < 4) return null

        val releaseMins = nonTrailers
            .map {
                val z = Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId)
                z.hour * 60 + z.minute
            }
            .sorted()
        // Round once and judge "not yet" on the time that will be shown: a median of 8:07 at 8:05 would
        // otherwise read "New around 8:00 AM", already past; a time that rounds past midnight is tomorrow.
        val roundedMin = ((releaseMins[releaseMins.size / 2] + 7) / 15) * 15
        val nowMin = nowZoned.hour * 60 + nowZoned.minute
        if (roundedMin >= 24 * 60 || roundedMin < nowMin) return null
        return LocalTime.of(roundedMin / 60, roundedMin % 60)
    }

    /**
     * Whole days since the episode came out (0 = today, negative for a future date), or null without a date.
     * The UI words it ("Today", "Yesterday", "3d ago"); [formatRelativeReleaseAge] is the English version.
     */
    fun releaseAgeDays(
        pubDateMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Int? {
        if (pubDateMs <= 0L) return null
        val epDate = Instant.ofEpochMilli(pubDateMs).atZone(zoneId).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return java.time.temporal.ChronoUnit.DAYS.between(epDate, today).toInt()
    }

    /** Relative release age label for lineup / editorial cards (e.g. "Today", "Yesterday", "3d ago"). */
    fun formatRelativeReleaseAge(
        pubDateMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val days = releaseAgeDays(pubDateMs, nowMs, zoneId) ?: return ""
        return when {
            days <= 0 -> "Today"
            days == 1 -> "Yesterday"
            days < 14 -> "${days}d ago"
            else -> "${days / 7}w ago"
        }
    }

    /**
     * Passive cadence insight shown in the Station Wizard/Editor Live Preview, as data (the UI words it;
     * [computeCadenceInsight] is the English version). Null when there is nothing to say.
     */
    fun cadenceInsight(
        podcasts: List<PodcastModel>,
        episodesByOrigin: Map<String, List<PodcastEpisodeModel>>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): CadenceInsight? {
        if (podcasts.isEmpty()) return null
        val dailyMinutes = ArrayList<Int>()
        val weeklyDays = LinkedHashSet<java.time.DayOfWeek>()
        var serialCount = 0
        var weeklyCount = 0

        for (pod in podcasts) {
            val eps = episodesByOrigin[pod.origin].orEmpty()
            val cls = classify(pod, eps, nowMs, zoneId)
            val recent = eps
                .asSequence()
                .filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }
                .sortedByDescending { it.pubDateMs }
                .take(14)
                .toList()
            when (cls.type) {
                ResolvedShowType.SERIAL -> serialCount++
                ResolvedShowType.NEWS -> {
                    recent.take(10).mapTo(dailyMinutes) {
                        val z = Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId)
                        z.hour * 60 + z.minute
                    }
                }
                ResolvedShowType.EPISODIC -> {
                    if (cls.distinctReleaseDays14d >= 4) {
                        recent.take(10).mapTo(dailyMinutes) {
                            val z = Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId)
                            z.hour * 60 + z.minute
                        }
                    } else {
                        weeklyCount++
                        val dates = recent
                            .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).toLocalDate() }
                            .distinct()
                            .take(8)
                        val counts = dates.groupingBy { it.dayOfWeek }.eachCount()
                        val recurring = counts.filterValues { it >= 2 }.keys
                        val pickedDays = if (recurring.isNotEmpty()) recurring else counts.keys
                        weeklyDays.addAll(pickedDays)
                    }
                }
            }
        }

        val dailyTime = if (dailyMinutes.isNotEmpty()) {
            val sortedMins = dailyMinutes.sorted()
            val medianMin = sortedMins[sortedMins.size / 2]
            val roundedMin = (((medianMin + 7) / 15) * 15) % (24 * 60)
            LocalTime.of(roundedMin / 60, roundedMin % 60)
        } else {
            null
        }
        if (dailyTime == null && weeklyCount == 0 && serialCount == 0) return null
        return CadenceInsight(
            dailyDropTime = dailyTime,
            weeklyShows = weeklyCount,
            weeklyDays = weeklyDays.sortedBy { it.value }.take(4),
            serialShows = serialCount
        )
    }

    /**
     * Passive cadence insight shown in the Station Wizard/Editor Live Preview
     * (e.g. "Daily drops by ~7:15 AM · 2 weekly (Tue & Fri)"). English; the UI uses [cadenceInsight].
     */
    fun computeCadenceInsight(
        podcasts: List<PodcastModel>,
        episodesByOrigin: Map<String, List<PodcastEpisodeModel>>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String? {
        val insight = cadenceInsight(podcasts, episodesByOrigin, nowMs, zoneId) ?: return null
        val parts = ArrayList<String>(3)
        insight.dailyDropTime?.let { parts += "Daily drops by ~${formatDropTimeUs(it)}" }
        if (insight.weeklyShows > 0) {
            val dayNames = insight.weeklyDays.joinToString(", ") {
                it.getDisplayName(java.time.format.TextStyle.SHORT, Locale.US)
            }
            parts += if (dayNames.isNotEmpty()) "${insight.weeklyShows} weekly ($dayNames)" else "${insight.weeklyShows} weekly"
        }
        if (insight.serialShows > 0) {
            parts += "${insight.serialShows} serialized"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /**
     * Per-show estimated release timing / cadence for the visual show organizer, as data (the UI words it;
     * [computeShowCadenceLabel] is the English version).
     */
    fun showCadence(
        podcast: PodcastModel,
        episodes: List<PodcastEpisodeModel>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ShowCadence {
        val cls = classify(podcast, episodes, nowMs, zoneId)
        if (cls.type == ResolvedShowType.SERIAL) return ShowCadence.InOrder
        val nonTrailers = episodes
            .asSequence()
            .filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }
            .sortedByDescending { it.pubDateMs }
            .take(18)
            .toList()
        val medianTime = medianDropTime(nonTrailers, zoneId)

        val fiveWeeksAgoMs = nowMs - 35L * 24 * 60 * 60 * 1000
        val recentDates = nonTrailers
            .filter { it.pubDateMs >= fiveWeeksAgoMs }
            .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).toLocalDate() }
            .distinct()
            .ifEmpty {
                nonTrailers.take(10)
                    .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).toLocalDate() }
                    .distinct()
            }

        val dayCounts = recentDates.groupingBy { it.dayOfWeek }.eachCount()
        val weekdayDrops = dayCounts.filterKeys { it.value in 1..5 }.values.sum()
        val weekendDrops = dayCounts.filterKeys { it.value in 6..7 }.values.sum()
        val distinctWeekdaysHit = dayCounts.keys.count { it.value in 1..5 }
        val isWeekdaysPattern = (distinctWeekdaysHit >= 4 && weekendDrops <= 1 && weekdayDrops >= 5) ||
            (cls.type == ResolvedShowType.NEWS && distinctWeekdaysHit >= 4 && weekendDrops == 0)

        if (isWeekdaysPattern) return ShowCadence.Weekdays(medianTime)

        if (cls.type == ResolvedShowType.NEWS || cls.distinctReleaseDays14d >= 6) {
            return ShowCadence.Daily(medianTime, isNewsDaily = true)
        }

        val recurringDays = if (recentDates.size >= 4) {
            dayCounts.filterValues { it >= 2 }.keys
        } else {
            emptySet()
        }
        val activeDays = (if (recurringDays.isNotEmpty()) recurringDays else dayCounts.keys)
            .sortedBy { it.value }

        return when (activeDays.size) {
            0 -> ShowCadence.NoSchedule
            1, 2, 3 -> ShowCadence.OnDays(activeDays, medianTime)
            4 -> if (activeDays.map { it.value } == listOf(1, 2, 3, 4)) {
                ShowCadence.OnDays(activeDays, medianTime, isRange = true)
            } else {
                ShowCadence.TimesPerWeek(4, medianTime)
            }
            else -> if (weekendDrops == 0) ShowCadence.Weekdays(medianTime) else ShowCadence.Daily(medianTime, isNewsDaily = false)
        }
    }

    /**
     * Per-show estimated release timing / cadence subtitle for the visual show organizer
     * (e.g. "Weekdays · ~11:00 AM", "Daily · ~6:15 AM", "Tue & Fri · ~8:30 AM", "Plays in order").
     * English; the UI uses [showCadence].
     */
    fun computeShowCadenceLabel(
        podcast: PodcastModel,
        episodes: List<PodcastEpisodeModel>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        fun day(d: java.time.DayOfWeek) = d.getDisplayName(java.time.format.TextStyle.SHORT, Locale.US)
        fun withTime(summary: String, time: LocalTime?) =
            if (time != null) "$summary · ~${formatDropTimeUs(time)}" else summary
        return when (val c = showCadence(podcast, episodes, nowMs, zoneId)) {
            ShowCadence.InOrder -> "Plays in order"
            is ShowCadence.Weekdays -> withTime("Weekdays", c.dropTime)
            is ShowCadence.Daily -> when {
                c.dropTime == null -> "Daily"
                c.isNewsDaily -> "Daily · drops ~${formatDropTimeUs(c.dropTime)}"
                else -> withTime("Daily", c.dropTime)
            }
            is ShowCadence.OnDays -> {
                val summary = when {
                    c.isRange -> "${day(c.days.first())}–${day(c.days.last())}"
                    c.days.size == 1 -> day(c.days[0])
                    c.days.size == 2 -> c.days.joinToString(" & ") { day(it) }
                    else -> "${day(c.days[0])}, ${day(c.days[1])} & ${day(c.days[2])}"
                }
                when {
                    c.dropTime != null -> withTime(summary, c.dropTime)
                    c.days.size == 1 -> "Weekly · $summary"
                    else -> summary
                }
            }
            is ShowCadence.TimesPerWeek -> withTime("${c.count}×/wk", c.dropTime)
            ShowCadence.NoSchedule -> "Episodic"
        }
    }
}

/** How a show releases episodes (see [ShowTypeClassifier.showCadence]). */
sealed interface ShowCadence {
    /** A serial show: it plays in order. */
    data object InOrder : ShowCadence

    /** New episodes on weekdays, around [dropTime] when known. */
    data class Weekdays(val dropTime: LocalTime?) : ShowCadence

    /** New episodes every day; [isNewsDaily] marks a daily news show. */
    data class Daily(val dropTime: LocalTime?, val isNewsDaily: Boolean) : ShowCadence

    /** One to three set days, or a Monday-to-Thursday run ([isRange]). */
    data class OnDays(val days: List<java.time.DayOfWeek>, val dropTime: LocalTime?, val isRange: Boolean = false) : ShowCadence

    /** [count] set days a week that aren't a run. */
    data class TimesPerWeek(val count: Int, val dropTime: LocalTime?) : ShowCadence

    /** No recent dates to go by. */
    data object NoSchedule : ShowCadence
}

/** The station preview's release summary (see [ShowTypeClassifier.cadenceInsight]). */
data class CadenceInsight(
    val dailyDropTime: LocalTime?,
    val weeklyShows: Int,
    val weeklyDays: List<java.time.DayOfWeek>,
    val serialShows: Int
)
