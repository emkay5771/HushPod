package app.hushpod.scanner

import app.hushpod.api.db.model.StationModel
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.background.PlaybackSpeedResolver

/**
 * Per-episode temporary audio override ("Just this episode" in [PlayerHushCastSheet]).
 * Lives only for the active episode and clears automatically when the episode changes or finishes.
 */
data class EpisodeAudioOverride(
    val episodeId: String,
    val wordMutingEnabled: Boolean? = null,
    val filterLevel: ProfanityLevel? = null,
    val filterExplicit: Boolean? = null,
    val filterReligious: Boolean? = null,
    val adPolicy: AdPolicyMode? = null,
    val speed: Float? = null
) {
    val hasAnyOverride: Boolean
        get() = wordMutingEnabled != null ||
            filterLevel != null ||
            filterExplicit != null ||
            filterReligious != null ||
            adPolicy != null ||
            speed != null
}

/**
 * Station-tier audio profile extracted from an active [StationModel].
 * Null fields mean "Use default" (fall through to Per-Podcast -> Global).
 */
data class StationAudioProfile(
    val stationId: String,
    val stationName: String,
    val filterLevel: ProfanityLevel? = null,
    val filterExplicit: Boolean? = null,
    val filterReligious: Boolean? = null,
    val adPolicy: AdPolicyMode? = null,
    val speed: Float? = null,
    val holdUntilClean: Boolean = false
) {
    val isOriginalAudioPreset: Boolean
        get() = filterLevel == ProfanityLevel.OFF &&
            filterExplicit == false &&
            filterReligious == false &&
            adPolicy == AdPolicyMode.OFF

    companion object {
        fun fromStation(station: StationModel): StationAudioProfile {
            return StationAudioProfile(
                stationId = station.id,
                stationName = station.name,
                filterLevel = station.filterLevel?.let { runCatching { ProfanityLevel.valueOf(it) }.getOrNull() },
                filterExplicit = station.filterExplicit,
                filterReligious = station.filterReligious,
                adPolicy = station.adPolicy?.let { runCatching { AdPolicyMode.valueOf(it) }.getOrNull() },
                speed = station.speed?.takeIf { !it.isNaN() && it > 0f },
                holdUntilClean = station.holdUntilClean
            )
        }
    }
}

enum class PolicySourceTier {
    EPISODE_ONE_OFF,
    STATION,
    PODCAST,
    GLOBAL
}

data class ResolvedAudioPolicy(
    val wordMutingEnabled: Boolean,
    val filterSettings: FilterSettings,
    val adPolicy: AdPolicyMode,
    val speed: Float,
    val holdUntilClean: Boolean,
    val filterTier: PolicySourceTier,
    val adTier: PolicySourceTier,
    val speedTier: PolicySourceTier
) {
    val isAnyProtectionActive: Boolean
        get() = wordMutingEnabled || adPolicy != AdPolicyMode.OFF

    /** The same, with nothing filtered and nothing to wait for. Speed stays. */
    fun asOriginalAudio(): ResolvedAudioPolicy =
        copy(wordMutingEnabled = false, adPolicy = AdPolicyMode.OFF, holdUntilClean = false)

    /**
     * How a file from a folder on the phone plays: as it was recorded, or with the words on the listener's list
     * bleeped and never past what's filtered. Ads are left in, because nothing looks for them in these files.
     *
     * @param bleeps the show's own switch. The one for podcasts doesn't count here.
     * @param original "Original audio for this part" is on.
     * @param hasOwnWords there are words of the listener's own on the list, and they're on.
     */
    fun forFolderFile(
        bleeps: Boolean,
        original: Boolean,
        stationIsOriginal: Boolean,
        globalFilters: FilterSettings,
        hasOwnWords: Boolean
    ): ResolvedAudioPolicy =
        if (!bleeps || original) {
            asOriginalAudio()
        } else {
            copy(
                wordMutingEnabled = true,
                adPolicy = AdPolicyMode.OFF,
                holdUntilClean = true,
                // A station of originals says nothing about which words this show is bleeped for.
                filterSettings = (if (stationIsOriginal) globalFilters else filterSettings).orUsualWords(hasOwnWords)
            )
        }
}

/** Nothing is on the word list, which is how it is for anyone who skipped setup. */
fun FilterSettings.isWordListOff(hasOwnWords: Boolean): Boolean =
    profanity == ProfanityLevel.OFF && !explicit && !religious && !hasOwnWords

/** With nothing on the list, "Bleep words" would bleep nothing at all. So it bleeps what Standard does. */
fun FilterSettings.orUsualWords(hasOwnWords: Boolean): FilterSettings =
    if (isWordListOff(hasOwnWords)) copy(profanity = ProfanityLevel.STANDARD) else this

/**
 * Pure 4-tier audio policy resolver:
 *   Tier 1: Episode One-Off ("Just this episode")
 *   Tier 2: Active Station Audio Profile (when playing from a station)
 *   Tier 3: Per-Podcast Preference
 *   Tier 4: Global Default
 *
 * MuteActionMode and AdAutoSkipScope remain global across all tiers.
 */
object AudioPolicyResolver {

    fun resolve(
        episodeId: String?,
        episodeOverride: EpisodeAudioOverride?,
        activeStation: StationAudioProfile?,
        podcastWordMuting: Boolean?,
        podcastProfanityLevel: ProfanityLevel?,
        podcastAdPolicy: AdPolicyMode?,
        podcastSpeed: Float?,
        globalWordMuting: Boolean,
        globalFilters: FilterSettings,
        globalAdPolicy: AdPolicyMode,
        globalSpeed: Float,
        globalWaitForFiltering: Boolean
    ): ResolvedAudioPolicy {
        val ep = episodeOverride?.takeIf { !episodeId.isNullOrBlank() && it.episodeId == episodeId && it.hasAnyOverride }

        // 1. Profanity level & word muting enabled
        val hasStationFilterOverride = activeStation != null &&
            (activeStation.filterLevel != null || activeStation.filterExplicit != null || activeStation.filterReligious != null)
        val lowerWordMutingFallback = podcastWordMuting ?: if (podcastProfanityLevel != null) true else globalWordMuting
        val (resolvedWordMuting, filterTier) = when {
            ep?.wordMutingEnabled != null -> ep.wordMutingEnabled to PolicySourceTier.EPISODE_ONE_OFF
            ep?.filterLevel != null || ep?.filterExplicit != null || ep?.filterReligious != null -> {
                val enabled = ep.filterLevel != ProfanityLevel.OFF ||
                    ep.filterExplicit == true ||
                    ep.filterReligious == true ||
                    lowerWordMutingFallback
                enabled to PolicySourceTier.EPISODE_ONE_OFF
            }
            hasStationFilterOverride -> {
                val st = activeStation!!
                val stationBuiltInOff = st.filterLevel == ProfanityLevel.OFF &&
                    st.filterExplicit == false &&
                    st.filterReligious == false
                val enabled = when {
                    st.isOriginalAudioPreset -> false
                    stationBuiltInOff -> lowerWordMutingFallback
                    else -> true
                }
                enabled to PolicySourceTier.STATION
            }
            podcastWordMuting != null -> podcastWordMuting to PolicySourceTier.PODCAST
            podcastProfanityLevel != null -> true to PolicySourceTier.PODCAST
            else -> globalWordMuting to PolicySourceTier.GLOBAL
        }

        val resolvedProfanity: ProfanityLevel = when {
            ep?.wordMutingEnabled == false -> ProfanityLevel.OFF
            ep?.filterLevel != null -> ep.filterLevel
            activeStation?.filterLevel != null -> activeStation.filterLevel
            podcastWordMuting == false -> ProfanityLevel.OFF
            podcastProfanityLevel != null -> podcastProfanityLevel
            else -> globalFilters.profanity
        }

        val resolvedExplicit: Boolean = when {
            ep?.wordMutingEnabled == false -> false
            ep?.filterExplicit != null -> ep.filterExplicit
            activeStation?.filterExplicit != null -> activeStation.filterExplicit
            podcastWordMuting == false -> false
            else -> globalFilters.explicit
        }

        val resolvedReligious: Boolean = when {
            ep?.wordMutingEnabled == false -> false
            ep?.filterReligious != null -> ep.filterReligious
            activeStation?.filterReligious != null -> activeStation.filterReligious
            podcastWordMuting == false -> false
            else -> globalFilters.religious
        }

        // 2. Ad policy
        val (resolvedAdPolicy, adTier) = when {
            ep?.adPolicy != null -> ep.adPolicy to PolicySourceTier.EPISODE_ONE_OFF
            activeStation?.adPolicy != null -> activeStation.adPolicy to PolicySourceTier.STATION
            podcastAdPolicy != null -> podcastAdPolicy to PolicySourceTier.PODCAST
            else -> globalAdPolicy to PolicySourceTier.GLOBAL
        }

        // 3. Playback speed
        val (resolvedSpeed, speedTier) = when {
            PlaybackSpeedResolver.hasOverride(ep?.speed) -> ep!!.speed!! to PolicySourceTier.EPISODE_ONE_OFF
            PlaybackSpeedResolver.hasOverride(activeStation?.speed) -> activeStation!!.speed!! to PolicySourceTier.STATION
            PlaybackSpeedResolver.hasOverride(podcastSpeed) -> podcastSpeed!! to PolicySourceTier.PODCAST
            else -> PlaybackSpeedResolver.resolve(null, globalSpeed) to PolicySourceTier.GLOBAL
        }

        // 4. hold_until_clean: respect global Wait for Filtering unless the station is Original audio
        val resolvedHoldUntilClean = if (activeStation?.isOriginalAudioPreset == true) {
            false
        } else {
            (activeStation?.holdUntilClean == true) || globalWaitForFiltering
        }

        return ResolvedAudioPolicy(
            wordMutingEnabled = resolvedWordMuting,
            filterSettings = FilterSettings(
                profanity = resolvedProfanity,
                explicit = resolvedExplicit,
                religious = resolvedReligious
            ),
            adPolicy = resolvedAdPolicy,
            speed = resolvedSpeed,
            holdUntilClean = resolvedHoldUntilClean,
            filterTier = filterTier,
            adTier = adTier,
            speedTier = speedTier
        )
    }

    /** Formats playback speed cleanly using rounded hundredths so e.g. 1.15f never truncates to "1.14×". */
    fun formatSpeed(speed: Float): String {
        val safe = speed.takeIf { !it.isNaN() && it > 0f } ?: 1.0f
        val hundredths = kotlin.math.round(safe * 100f).toInt()
        val rounded = hundredths / 100f
        val text = if (hundredths % 100 == 0) {
            String.format(java.util.Locale.US, "%.1f", rounded)
        } else if (hundredths % 10 == 0) {
            String.format(java.util.Locale.US, "%.1f", rounded)
        } else {
            String.format(java.util.Locale.US, "%.2f", rounded)
        }
        return "${text}×"
    }

    /**
     * What "Use default" resolves to given the user's current global HushPod settings and optional per-show
     * customizations, as data. The UI words it in the listener's language; [describeDefaultAudioPolicy] is
     * the English version.
     */
    fun summarizeDefaultAudioPolicy(
        globalWordMuting: Boolean,
        globalFilters: FilterSettings,
        globalAdPolicy: AdPolicyMode,
        customizedShowsCount: Int = 0
    ): DefaultAudioPolicySummary {
        val words = if (!globalWordMuting) {
            null
        } else {
            when (globalFilters.profanity) {
                ProfanityLevel.STRICT -> DefaultWordPolicy.STRICT
                ProfanityLevel.STANDARD -> DefaultWordPolicy.STANDARD
                ProfanityLevel.LIGHT -> DefaultWordPolicy.LIGHT
                ProfanityLevel.OFF -> when {
                    globalFilters.explicit && globalFilters.religious -> DefaultWordPolicy.SKIP_EXPLICIT_AND_RELIGIOUS
                    globalFilters.explicit -> DefaultWordPolicy.SKIP_EXPLICIT
                    globalFilters.religious -> DefaultWordPolicy.SKIP_RELIGIOUS
                    else -> null
                }
            }
        }
        return DefaultAudioPolicySummary(
            words = words,
            skipsAds = globalAdPolicy == AdPolicyMode.AUTO_SKIP,
            customizedShowsCount = customizedShowsCount.coerceAtLeast(0)
        )
    }

    /**
     * Human-readable explanation of what "Use default" resolves to given the user's current
     * global HushPod settings and optional per-show customizations (English; the UI uses
     * [summarizeDefaultAudioPolicy]).
     */
    fun describeDefaultAudioPolicy(
        globalWordMuting: Boolean,
        globalFilters: FilterSettings,
        globalAdPolicy: AdPolicyMode,
        customizedShowsCount: Int = 0
    ): String {
        val s = summarizeDefaultAudioPolicy(globalWordMuting, globalFilters, globalAdPolicy, customizedShowsCount)
        val wordPart = when (s.words) {
            DefaultWordPolicy.STRICT -> "Strict profanity"
            DefaultWordPolicy.STANDARD -> "Word muting"
            DefaultWordPolicy.LIGHT -> "Light profanity"
            DefaultWordPolicy.SKIP_EXPLICIT_AND_RELIGIOUS -> "Skip explicit & religious"
            DefaultWordPolicy.SKIP_EXPLICIT -> "Skip explicit"
            DefaultWordPolicy.SKIP_RELIGIOUS -> "Skip religious"
            null -> null
        }
        val adPart = if (s.skipsAds) "Skip ads" else null
        val summary = when {
            wordPart != null && adPart != null -> "Currently: $wordPart + $adPart"
            wordPart != null -> "Currently: $wordPart only"
            adPart != null -> "Currently: $adPart only"
            else -> "Currently: Original audio (no filtering)"
        }
        return if (s.customizedShowsCount > 0) {
            val noun = if (s.customizedShowsCount == 1) "show" else "shows"
            "$summary · ${s.customizedShowsCount} $noun customized"
        } else {
            summary
        }
    }

    /**
     * Unified policy badges shared by the Scanner On Air card and the mini player's station rail, as data
     * (the UI words them in the listener's language; [buildStationPolicyBadges] is the English version).
     * Handles preset names, custom filter combinations, and explicit 1.0× speed locks when global speed != 1.0×.
     */
    fun stationPolicyBadges(
        station: StationModel,
        globalSpeed: Float = 1.0f,
        includeProtectionPreset: Boolean = true,
        includeHoldAndOffline: Boolean = true
    ): List<StationPolicyBadge> = buildList {
        if (includeProtectionPreset) {
            val preset = when {
                station.filterLevel == ProfanityLevel.STRICT.name &&
                    station.filterExplicit == true &&
                    station.filterReligious == true &&
                    station.adPolicy == AdPolicyMode.AUTO_SKIP.name -> StationPolicyBadge.FamilyFriendly
                station.filterLevel == ProfanityLevel.STANDARD.name &&
                    station.filterExplicit == false &&
                    station.filterReligious == false &&
                    station.adPolicy == AdPolicyMode.AUTO_SKIP.name -> StationPolicyBadge.Balanced
                station.filterLevel == ProfanityLevel.OFF.name &&
                    station.filterExplicit == false &&
                    station.filterReligious == false &&
                    station.adPolicy == AdPolicyMode.AUTO_SKIP.name -> StationPolicyBadge.AdsOnly
                station.filterLevel == ProfanityLevel.OFF.name &&
                    station.filterExplicit == false &&
                    station.filterReligious == false &&
                    station.adPolicy == AdPolicyMode.OFF.name -> StationPolicyBadge.OriginalAudio
                station.filterLevel != null ||
                    station.filterExplicit != null ||
                    station.filterReligious != null ||
                    station.adPolicy != null -> StationPolicyBadge.CustomFilter
                else -> null
            }
            if (preset != null) add(preset)
        }
        val stSpeed = station.speed?.takeIf { !it.isNaN() && it > 0f }
        if (stSpeed != null) {
            val differsFromNormal = kotlin.math.abs(stSpeed - 1.0f) > 0.01f
            val differsFromGlobal = kotlin.math.abs(stSpeed - globalSpeed) > 0.01f
            if (differsFromNormal || differsFromGlobal) {
                add(StationPolicyBadge.Speed(stSpeed))
            }
        }
        if (includeHoldAndOffline) {
            if (station.holdUntilClean) add(StationPolicyBadge.WaitUntilChecked)
            if (station.downloadedOnly) add(StationPolicyBadge.DownloadedOnly)
        }
    }

    /** English badge words for [stationPolicyBadges] (logs and non-UI callers). */
    fun buildStationPolicyBadges(
        station: StationModel,
        globalSpeed: Float = 1.0f,
        includeProtectionPreset: Boolean = true,
        includeHoldAndOffline: Boolean = true
    ): List<String> = stationPolicyBadges(station, globalSpeed, includeProtectionPreset, includeHoldAndOffline).map {
        when (it) {
            StationPolicyBadge.FamilyFriendly -> "Family-friendly"
            StationPolicyBadge.Balanced -> "Balanced"
            StationPolicyBadge.AdsOnly -> "Ads only"
            StationPolicyBadge.OriginalAudio -> "Original audio"
            StationPolicyBadge.CustomFilter -> "Custom filter"
            is StationPolicyBadge.Speed -> formatSpeed(it.speed)
            StationPolicyBadge.WaitUntilChecked -> "Wait until checked"
            StationPolicyBadge.DownloadedOnly -> "Offline only"
        }
    }
}

/** A station's audio badge (see [AudioPolicyResolver.stationPolicyBadges]). */
sealed interface StationPolicyBadge {
    data object FamilyFriendly : StationPolicyBadge
    data object Balanced : StationPolicyBadge
    data object AdsOnly : StationPolicyBadge
    data object OriginalAudio : StationPolicyBadge
    data object CustomFilter : StationPolicyBadge
    data class Speed(val speed: Float) : StationPolicyBadge
    data object WaitUntilChecked : StationPolicyBadge
    data object DownloadedOnly : StationPolicyBadge
}

/** The word-filter half of [DefaultAudioPolicySummary]. */
enum class DefaultWordPolicy {
    STRICT,
    STANDARD,
    LIGHT,
    SKIP_EXPLICIT_AND_RELIGIOUS,
    SKIP_EXPLICIT,
    SKIP_RELIGIOUS
}

/** What "Use default" plays like (see [AudioPolicyResolver.summarizeDefaultAudioPolicy]). */
data class DefaultAudioPolicySummary(
    val words: DefaultWordPolicy?,
    val skipsAds: Boolean,
    val customizedShowsCount: Int
)
