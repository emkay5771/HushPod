package app.hushpod.ui.scanner

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.hushpod.R
import app.hushpod.ScannerLayout
import app.hushpod.api.db.model.SerializedPacing
import app.hushpod.api.db.model.StationDurationFilter
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationMode
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationRecencyFilter
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.scanner.AudioPolicyResolver
import app.hushpod.scanner.CadenceInsight
import app.hushpod.scanner.DefaultAudioPolicySummary
import app.hushpod.scanner.DefaultWordPolicy
import app.hushpod.scanner.DialChannelDescriptor
import app.hushpod.scanner.ShowCadence
import app.hushpod.scanner.ShowTypeClassifier
import app.hushpod.scanner.SkipReturn
import app.hushpod.scanner.StationPolicyBadge
import app.hushpod.ui.hushcast.HushCastAnalyze
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// Translated words for Scanner data. The models keep their English `label`s for logs, the database and
// other non-UI callers; everything the Scanner shows goes through these.

// ---- Station enums ----

@StringRes
internal fun StationMode.labelRes(): Int = when (this) {
    StationMode.MY_ORDER -> R.string.station_editor_mode_my_order
    StationMode.NEWEST_FIRST -> R.string.station_editor_mode_newest_first
    StationMode.SHORTEST_FIRST -> R.string.station_editor_mode_shortest_first
    StationMode.CATCH_UP -> R.string.station_editor_mode_catch_up
}

@StringRes
internal fun StationMode.descriptionRes(): Int = when (this) {
    StationMode.MY_ORDER -> R.string.station_editor_mode_my_order_description
    StationMode.NEWEST_FIRST -> R.string.station_editor_mode_newest_first_description
    StationMode.SHORTEST_FIRST -> R.string.station_editor_mode_shortest_first_description
    StationMode.CATCH_UP -> R.string.station_editor_mode_catch_up_description
}

@StringRes
internal fun StationDurationFilter.labelRes(): Int = when (this) {
    StationDurationFilter.ANY -> R.string.station_editor_length_any
    StationDurationFilter.UNDER_20M -> R.string.station_editor_length_under_20
    StationDurationFilter.TWENTY_TO_45M -> R.string.station_editor_length_20_to_45
    StationDurationFilter.OVER_45M -> R.string.station_editor_length_over_45
}

@StringRes
internal fun StationRecencyFilter.labelRes(): Int = when (this) {
    StationRecencyFilter.ANYTIME -> R.string.station_editor_recency_anytime
    StationRecencyFilter.TODAY -> R.string.station_editor_recency_today
    StationRecencyFilter.LAST_24H -> R.string.station_editor_recency_last_24_hours
    StationRecencyFilter.PAST_WEEK -> R.string.station_editor_recency_past_week
    StationRecencyFilter.PAST_MONTH -> R.string.station_editor_recency_past_month
}

@StringRes
internal fun StationFallback.labelRes(): Int = when (this) {
    StationFallback.KEEP_PLAYING -> R.string.station_editor_fallback_keep_playing
    StationFallback.ROLLOVER_STATION -> R.string.station_editor_fallback_another_station
    StationFallback.RETURN_TO_UP_NEXT -> R.string.station_editor_fallback_up_next
    StationFallback.STOP -> R.string.station_editor_fallback_stop
}

@StringRes
internal fun SerializedPacing.labelRes(): Int = when (this) {
    SerializedPacing.ONE_PER_CYCLE -> R.string.station_editor_pacing_one_per_day
    SerializedPacing.CONTINUOUS -> R.string.station_editor_pacing_all_in_order
}

/** The station's play style ("My order", "Newest first", …), translated. */
@Composable
fun StationMode.displayLabel(): String = stringResource(labelRes())

/** What the station does when its fresh episodes run out, translated. */
@Composable
fun StationFallback.displayLabel(): String = stringResource(labelRes())

// ---- Dial layout ----

@StringRes
fun ScannerLayout.labelRes(): Int = when (this) {
    ScannerLayout.THUMB_ARC -> R.string.scanner_layout_thumb_arc
    ScannerLayout.JOG -> R.string.scanner_layout_jog
    ScannerLayout.MODERN -> R.string.scanner_layout_modern
}

@StringRes
fun ScannerLayout.descriptionRes(): Int = when (this) {
    ScannerLayout.THUMB_ARC -> R.string.scanner_layout_thumb_arc_description
    ScannerLayout.JOG -> R.string.scanner_layout_jog_description
    ScannerLayout.MODERN -> R.string.scanner_layout_modern_description
}

@Composable
fun ScannerLayout.displayLabel(): String = stringResource(labelRes())

// ---- Dial channels ----

/** The channel's name: the translated "Up Next", or the station or playlist name. */
@Composable
fun DialChannelDescriptor.displayTitle(): String =
    if (source is ActivePlaybackSource.UpNext) stringResource(R.string.scanner_channel_up_next) else title

/** The name in ALL CAPS for the VFD and preset bank ("UP NEXT" comes from the resource). */
@Composable
fun DialChannelDescriptor.displayTitleCaps(): String =
    if (source is ActivePlaybackSource.UpNext) {
        stringResource(R.string.scanner_vfd_up_next)
    } else {
        title.uppercase(currentLocale())
    }

/** The line under the channel name: "Episodes you picked", "Playlist" or the station's play style. */
@Composable
fun DialChannelDescriptor.displaySubtitle(): String = when (source) {
    is ActivePlaybackSource.UpNext -> stringResource(R.string.scanner_popover_up_next_sub)
    is ActivePlaybackSource.Playlist -> stringResource(R.string.scanner_popover_playlist_sub)
    is ActivePlaybackSource.Station -> stationDetails?.station?.modeEnum?.displayLabel() ?: subtitle
}

/** The "CH 2/5" readout ([stationNumber] counts stations from 1; Up Next is CH 0, playlists read "PLAYLIST"). */
@Composable
fun channelReadout(source: ActivePlaybackSource, stationNumber: Int, stationCount: Int): String = when (source) {
    is ActivePlaybackSource.UpNext -> stringResource(R.string.scanner_readout_channel, 0, stationCount)
    is ActivePlaybackSource.Playlist -> stringResource(R.string.scanner_readout_playlist)
    is ActivePlaybackSource.Station -> stringResource(R.string.scanner_readout_channel, stationNumber, stationCount)
}

// ---- Audio policy ----

@Composable
fun StationPolicyBadge.displayLabel(): String = when (this) {
    StationPolicyBadge.FamilyFriendly -> stringResource(R.string.station_editor_preset_family)
    StationPolicyBadge.Balanced -> stringResource(R.string.station_editor_preset_balanced)
    StationPolicyBadge.AdsOnly -> stringResource(R.string.station_editor_preset_ads_only)
    StationPolicyBadge.OriginalAudio -> stringResource(R.string.station_editor_preset_original)
    StationPolicyBadge.CustomFilter -> stringResource(R.string.scanner_badge_custom_filter)
    is StationPolicyBadge.Speed -> AudioPolicyResolver.formatSpeed(speed)
    StationPolicyBadge.WaitUntilChecked -> stringResource(R.string.station_editor_wait_until_checked)
    StationPolicyBadge.DownloadedOnly -> stringResource(R.string.scanner_badge_downloaded_only)
}

/** The station's audio chips ("Balanced", "1.5×", "Wait until checked"), translated. */
@Composable
fun stationPolicyBadgeLabels(
    station: StationModel,
    globalSpeed: Float,
    includeHoldAndOffline: Boolean = true
): List<String> {
    val badges = remember(station, globalSpeed, includeHoldAndOffline) {
        AudioPolicyResolver.stationPolicyBadges(
            station = station,
            globalSpeed = globalSpeed,
            includeHoldAndOffline = includeHoldAndOffline
        )
    }
    return badges.map { it.displayLabel() }
}

/** "Currently: Word muting + Skip ads" for the "Use default" audio choice, translated. */
@Composable
fun DefaultAudioPolicySummary.displayText(): String {
    val wordsRes = when (words) {
        DefaultWordPolicy.STRICT -> R.string.scanner_policy_words_strict
        DefaultWordPolicy.STANDARD -> R.string.scanner_policy_words_standard
        DefaultWordPolicy.LIGHT -> R.string.scanner_policy_words_light
        DefaultWordPolicy.SKIP_EXPLICIT_AND_RELIGIOUS -> R.string.scanner_policy_skip_explicit_religious
        DefaultWordPolicy.SKIP_EXPLICIT -> R.string.scanner_policy_skip_explicit
        DefaultWordPolicy.SKIP_RELIGIOUS -> R.string.scanner_policy_skip_religious
        null -> null
    }
    val wordPart = wordsRes?.let { stringResource(it) }
    val adPart = if (skipsAds) stringResource(R.string.scanner_policy_skip_ads) else null
    val summary = when {
        wordPart != null && adPart != null -> stringResource(R.string.scanner_policy_currently_both, wordPart, adPart)
        wordPart != null -> stringResource(R.string.scanner_policy_currently_only, wordPart)
        adPart != null -> stringResource(R.string.scanner_policy_currently_only, adPart)
        else -> stringResource(R.string.scanner_policy_currently_original)
    }
    return if (customizedShowsCount > 0) {
        pluralStringResource(R.plurals.scanner_policy_customized_shows, customizedShowsCount, summary, customizedShowsCount)
    } else {
        summary
    }
}

// ---- Release timing ----

/** "Today", "Yesterday", "3d ago", "2w ago" for an episode's release date; empty without a date. */
@Composable
fun releaseAgeLabel(pubDateMs: Long): String {
    val days = ShowTypeClassifier.releaseAgeDays(pubDateMs) ?: return ""
    return when {
        days <= 0 -> stringResource(R.string.station_editor_recency_today)
        days == 1 -> stringResource(R.string.scanner_age_yesterday)
        days < 14 -> pluralStringResource(R.plurals.scanner_age_days_ago, days, days)
        else -> pluralStringResource(R.plurals.scanner_age_weeks_ago, days / 7, days / 7)
    }
}

/** A show's release pattern ("Weekdays · ~11:00 AM", "Tue & Fri", "Plays in order"), translated. */
@Composable
fun ShowCadence.displayLabel(): String {
    val locale = currentLocale()
    val timeFormatter = rememberDropTimeFormatter()
    val cadence = this
    val summary: String
    val time: LocalTime?
    when (cadence) {
        ShowCadence.InOrder -> return stringResource(R.string.scanner_cadence_in_order)
        ShowCadence.NoSchedule -> return stringResource(R.string.scanner_cadence_no_schedule)
        is ShowCadence.Weekdays -> {
            summary = stringResource(R.string.scanner_cadence_weekdays)
            time = cadence.dropTime
        }
        is ShowCadence.Daily -> {
            summary = stringResource(R.string.scanner_cadence_daily)
            time = cadence.dropTime
        }
        is ShowCadence.TimesPerWeek -> {
            summary = stringResource(R.string.scanner_cadence_times_per_week, cadence.count)
            time = cadence.dropTime
        }
        is ShowCadence.OnDays -> {
            val names = cadence.days.map { it.shortName(locale) }
            summary = when {
                names.isEmpty() -> ""
                cadence.isRange -> stringResource(R.string.scanner_cadence_day_range, names.first(), names.last())
                names.size == 1 -> names[0]
                names.size == 2 -> stringResource(R.string.scanner_cadence_two_days, names[0], names[1])
                else -> stringResource(R.string.scanner_cadence_three_days, names[0], names[1], names[2])
            }
            if (cadence.dropTime == null && names.size == 1) {
                return stringResource(R.string.scanner_cadence_weekly_on, summary)
            }
            time = cadence.dropTime
        }
    }
    return if (time != null) {
        stringResource(R.string.scanner_cadence_with_time, summary, timeFormatter.format(time))
    } else {
        summary
    }
}

/** The station preview's release summary ("New daily episodes by ~7:15 AM · 2 weekly shows (Tue, Fri)"). */
@Composable
fun CadenceInsight.displayLabel(): String {
    val locale = currentLocale()
    val timeFormatter = rememberDropTimeFormatter()
    val parts = ArrayList<String>(3)
    dailyDropTime?.let { parts += stringResource(R.string.scanner_insight_daily, timeFormatter.format(it)) }
    if (weeklyShows > 0) {
        val dayNames = weeklyDays.joinToString(", ") { it.shortName(locale) }
        parts += if (dayNames.isNotEmpty()) {
            pluralStringResource(R.plurals.scanner_insight_weekly_on_days, weeklyShows, weeklyShows, dayNames)
        } else {
            pluralStringResource(R.plurals.scanner_insight_weekly, weeklyShows, weeklyShows)
        }
    }
    if (serialShows > 0) {
        parts += pluralStringResource(R.plurals.scanner_insight_serial, serialShows, serialShows)
    }
    return parts.joinToString(" · ")
}

private fun DayOfWeek.shortName(locale: Locale): String = getDisplayName(TextStyle.SHORT, locale)

@Composable
private fun currentLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT

/** Clock text in the phone's own style (12- or 24-hour, the language's order). */
@Composable
private fun rememberDropTimeFormatter(): DateTimeFormatter {
    val context = LocalContext.current
    val locale = currentLocale()
    val is24Hour = DateFormat.is24HourFormat(context)
    return remember(locale, is24Hour) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hm" else "hm"), locale)
    }
}

// ---- Skip times ----

/**
 * Words for when a station skip ends and when a show's next episode should arrive, with clock times in the
 * phone's own style. Plain functions (not composables), so click handlers can build an Undo message too.
 */
class SkipTexts internal constructor(
    private val resources: android.content.res.Resources,
    private val clock: DateTimeFormatter
) {
    fun clock(time: LocalTime): String = clock.format(time)

    private fun hour(ret: SkipReturn): String = clock(LocalTime.of(ret.hour, 0))

    /** Undo strip: "Skipped until tomorrow", "Skipped until 5:00 PM" or "Skipped until 5:00 PM tomorrow". */
    fun skipped(ret: SkipReturn): String = when {
        ret.isMidnight -> resources.getString(R.string.scanner_undo_skipped_until_tomorrow)
        ret.isTomorrow -> resources.getString(R.string.scanner_undo_skipped_until_time_tomorrow, hour(ret))
        else -> resources.getString(R.string.scanner_undo_skipped_until_time, hour(ret))
    }

    /** Undo strip after skipping yesterday's episode to wait for today's: "Skipped · New episode around 8:00 AM". */
    fun skippedForNewEpisode(expectedAt: LocalTime): String =
        resources.getString(R.string.scanner_undo_skipped_new_around, clock(expectedAt))

    /** A station skip button: "Skip until tomorrow", "Skip until 5:00 PM" or "Skip until 5:00 PM tomorrow". */
    fun skipAction(ret: SkipReturn): String = when {
        ret.isMidnight -> resources.getString(R.string.lineup_action_skip_until_tomorrow)
        ret.isTomorrow -> resources.getString(R.string.lineup_action_skip_until_time_tomorrow, hour(ret))
        else -> resources.getString(R.string.lineup_action_skip_until_time, hour(ret))
    }

    /** The same, naming the episode, for TalkBack. */
    fun skipAction(ret: SkipReturn, title: String): String = when {
        ret.isMidnight -> resources.getString(R.string.lineup_action_skip_until_tomorrow_named, title)
        ret.isTomorrow -> resources.getString(R.string.lineup_action_skip_until_time_tomorrow_named, title, hour(ret))
        else -> resources.getString(R.string.lineup_action_skip_until_time_named, title, hour(ret))
    }

    /** "Skipped today" header: "Resets tomorrow", "Resets at 5:00 PM" or "Resets at 5:00 PM tomorrow". */
    fun resets(ret: SkipReturn): String = when {
        ret.isMidnight -> resources.getString(R.string.lineup_section_resets_tomorrow)
        ret.isTomorrow -> resources.getString(R.string.lineup_section_resets_at_tomorrow, hour(ret))
        else -> resources.getString(R.string.lineup_section_resets_at, hour(ret))
    }

    /** Wait chip on yesterday's episode: "New around 8:00 AM · Skip to wait for it". */
    fun waitChip(expectedAt: LocalTime): String =
        resources.getString(R.string.lineup_chip_new_around, clock(expectedAt))
}

@Composable
fun rememberSkipTexts(): SkipTexts {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val clock = rememberDropTimeFormatter()
    return remember(context, configuration, clock) { SkipTexts(context.resources, clock) }
}

/** When a station skip made now ends. Read when the label is drawn, so it follows the clock across the hour. */
fun skipReturnNow(dayStartHour: Int): SkipReturn = SkipReturn.at(System.currentTimeMillis(), dayStartHour)

// ---- Audio check ----

/** The confirmation after retrying a held episode's audio check (translated; HushCastAnalyze.retryMessage is English). */
@StringRes
fun audioCheckRetryMessageRes(outcome: HushCastAnalyze.Outcome): Int = when (outcome) {
    HushCastAnalyze.Outcome.NEEDS_DOWNLOAD -> R.string.scanner_check_downloading_first
    HushCastAnalyze.Outcome.WAITING_FOR_CHARGER -> R.string.scanner_check_waiting_for_charger
    else -> audioCheckMessageRes(outcome)
}
