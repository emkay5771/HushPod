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
        get() = (wordMutingEnabled && (
            filterSettings.profanity != ProfanityLevel.OFF ||
                filterSettings.explicit ||
                filterSettings.religious
            )) || adPolicy != AdPolicyMode.OFF
}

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
        val (resolvedWordMuting, filterTier) = when {
            ep?.wordMutingEnabled != null -> ep.wordMutingEnabled to PolicySourceTier.EPISODE_ONE_OFF
            ep?.filterLevel != null -> (ep.filterLevel != ProfanityLevel.OFF || ep.filterExplicit == true || ep.filterReligious == true || globalWordMuting) to PolicySourceTier.EPISODE_ONE_OFF
            activeStation != null && (activeStation.filterLevel != null || activeStation.filterExplicit != null || activeStation.filterReligious != null) -> {
                if (activeStation.isOriginalAudioPreset) {
                    false to PolicySourceTier.STATION
                } else {
                    true to PolicySourceTier.STATION
                }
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

        // 4. hold_until_clean: active station setting when playing a station, else global Wait for Filtering
        val resolvedHoldUntilClean = activeStation?.holdUntilClean ?: globalWaitForFiltering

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
}
