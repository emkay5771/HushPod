package app.hushpod.scanner

import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.PodcastShowTypeOverride
import java.time.Instant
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
     * Estimates a friendly drop hint when yesterday's episode is queued for a frequent show whose typical
     * release hour today hasn't arrived (or is within the next few hours), e.g. "New ~8:00 AM · Dismiss to wait".
     */
    fun estimateUpcomingDropHint(
        episode: PodcastEpisodeModel,
        recentShowEpisodes: List<PodcastEpisodeModel>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String? {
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

        val releaseHours = nonTrailers
            .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).hour }
            .sorted()
        val medianHour = releaseHours[releaseHours.size / 2]
        if (medianHour < nowZoned.hour) return null

        val sampleTime = today.atTime(medianHour, 0).atZone(zoneId)
        val formattedTime = DateTimeFormatter.ofPattern("h:00 a", Locale.US).format(sampleTime)
        return "New ~$formattedTime · Dismiss to wait"
    }

    /** Relative release age label for lineup / editorial cards (e.g. "Today", "Yesterday", "3d ago"). */
    fun formatRelativeReleaseAge(
        pubDateMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        if (pubDateMs <= 0L) return ""
        val epDate = Instant.ofEpochMilli(pubDateMs).atZone(zoneId).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(epDate, today).toInt()
        return when {
            days <= 0 -> "Today"
            days == 1 -> "Yesterday"
            days < 14 -> "${days}d ago"
            else -> "${days / 7}w ago"
        }
    }

    /**
     * Passive cadence insight shown in the Station Wizard/Editor Live Preview
     * (e.g. "Daily drops by ~7:00 AM · plus 2 weekly shows (Tue & Fri)").
     */
    fun computeCadenceInsight(
        podcasts: List<PodcastModel>,
        episodesByOrigin: Map<String, List<PodcastEpisodeModel>>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String? {
        if (podcasts.isEmpty()) return null
        val dailyHours = ArrayList<Int>()
        val weeklyDays = LinkedHashSet<java.time.DayOfWeek>()
        var serialCount = 0
        var weeklyCount = 0

        for (pod in podcasts) {
            val eps = episodesByOrigin[pod.origin].orEmpty()
            val cls = classify(pod, eps, nowMs, zoneId)
            when (cls.type) {
                ResolvedShowType.SERIAL -> serialCount++
                ResolvedShowType.NEWS -> {
                    val recent = eps.filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }.take(10)
                    recent.mapTo(dailyHours) { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).hour }
                }
                ResolvedShowType.EPISODIC -> {
                    if (cls.distinctReleaseDays14d >= 4) {
                        val recent = eps.filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }.take(10)
                        recent.mapTo(dailyHours) { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).hour }
                    } else {
                        weeklyCount++
                        val recent = eps.filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }.take(6)
                        recent.firstOrNull()?.let {
                            weeklyDays += Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).dayOfWeek
                        }
                    }
                }
            }
        }

        val parts = ArrayList<String>(3)
        if (dailyHours.isNotEmpty()) {
            val medianH = dailyHours.sorted()[dailyHours.size / 2]
            val t = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().atTime(medianH, 0)
            parts += "Daily drops by ~${DateTimeFormatter.ofPattern("h:00 a", Locale.US).format(t)}"
        }
        if (weeklyCount > 0) {
            val dayNames = weeklyDays.take(3).joinToString(" & ") {
                it.getDisplayName(java.time.format.TextStyle.SHORT, Locale.US)
            }
            parts += if (dayNames.isNotEmpty()) "$weeklyCount weekly ($dayNames)" else "$weeklyCount weekly"
        }
        if (serialCount > 0) {
            parts += "$serialCount serialized"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /**
     * Per-show estimated release timing / cadence subtitle for the visual show organizer
     * (e.g. "Daily · drops ~6:00 AM", "Tue & Fri · ~9:00 AM", "Plays in order").
     */
    fun computeShowCadenceLabel(
        podcast: PodcastModel,
        episodes: List<PodcastEpisodeModel>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val cls = classify(podcast, episodes, nowMs, zoneId)
        val recent = episodes.filter { !isTrailerOrPromo(it) && it.pubDateMs > 0L }.take(10)
        val medianTimeLabel = recent
            .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).hour }
            .takeIf { it.isNotEmpty() }
            ?.let { hours ->
                val medianH = hours.sorted()[hours.size / 2]
                val t = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().atTime(medianH, 0)
                "~${DateTimeFormatter.ofPattern("h:00 a", Locale.US).format(t)}"
            }
        return when (cls.type) {
            ResolvedShowType.SERIAL -> "Plays in order"
            ResolvedShowType.NEWS -> if (medianTimeLabel != null) "Daily · drops $medianTimeLabel" else "Daily news"
            ResolvedShowType.EPISODIC -> {
                if (cls.distinctReleaseDays14d >= 4) {
                    if (medianTimeLabel != null) "Daily · drops $medianTimeLabel" else "Daily"
                } else {
                    val days = recent.take(6)
                        .map { Instant.ofEpochMilli(it.pubDateMs).atZone(zoneId).dayOfWeek }
                        .distinct()
                        .take(2)
                        .joinToString(" & ") { it.getDisplayName(java.time.format.TextStyle.SHORT, Locale.US) }
                    when {
                        days.isNotEmpty() && medianTimeLabel != null -> "$days · $medianTimeLabel"
                        days.isNotEmpty() -> "Weekly · $days"
                        else -> "Episodic"
                    }
                }
            }
        }
    }
}
