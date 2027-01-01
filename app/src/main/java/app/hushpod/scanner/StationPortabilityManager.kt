package app.hushpod.scanner

import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.db.model.SerializedPacing
import app.hushpod.api.db.model.ShowOrderingOverride
import app.hushpod.api.db.model.StationDurationFilter
import app.hushpod.api.db.model.StationFallback
import app.hushpod.api.db.model.StationMode
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationRecencyFilter
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.api.opml.model.OpmlOutline
import app.hushpod.utils.normalizeOrigin
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

@Serializable
data class HushStationSharePayload(
    val format: String = FORMAT_HUSHSTATION,
    val version: Int = CURRENT_VERSION,
    val name: String,
    @SerialName("icon_id")
    val iconId: String = "Coffee",
    @SerialName("accent_color")
    val accentColor: String = "#D0BCFF",
    val scope: String = StationScope.SELECTED_SHOWS.dbValue,
    val mode: String = StationMode.MY_ORDER.dbValue,
    @SerialName("duration_filter")
    val durationFilter: String = StationDurationFilter.ANY.dbValue,
    @SerialName("recency_filter")
    val recencyFilter: String = StationRecencyFilter.ANYTIME.dbValue,
    @SerialName("day_start_hour")
    val dayStartHour: Int = 0,
    // Added after v1 shipped (still format v1): older links omit them and import with these defaults,
    // which match what an import created before (no downloads-only, keep 5 hours ready offline).
    @SerialName("downloaded_only")
    val downloadedOnly: Boolean = false,
    /** Hours. 0 is only the next episode, null is off. Older versions read it as a number of episodes. */
    @SerialName("keep_offline_count")
    val keepOfflineCount: Int? = DEFAULT_KEEP_OFFLINE_COUNT,
    val fallback: String = StationFallback.KEEP_PLAYING.dbValue,
    @SerialName("audio_profile")
    val audioProfile: HushStationAudioDto? = null,
    val shows: List<HushStationShowDto> = emptyList()
) {
    companion object {
        const val FORMAT_HUSHSTATION = "hushstation"
        const val CURRENT_VERSION = 1
        const val DEFAULT_KEEP_OFFLINE_COUNT = 5
        /** Most "keep ready offline" hours an import accepts (the editor offers 3, 5 and 10). */
        const val MAX_KEEP_OFFLINE_COUNT = 10
    }
}

@Serializable
data class HushStationAudioDto(
    @SerialName("filter_level")
    val filterLevel: String? = null,
    @SerialName("filter_explicit")
    val filterExplicit: Boolean? = null,
    @SerialName("filter_religious")
    val filterReligious: Boolean? = null,
    @SerialName("ad_policy")
    val adPolicy: String? = null,
    val speed: Float? = null,
    @SerialName("hold_until_clean")
    val holdUntilClean: Boolean = false,
    @SerialName("play_unfiltered")
    val playUnfiltered: Boolean = false
)

@Serializable
data class HushStationShowDto(
    val title: String,
    @SerialName("feed_url")
    val feedUrl: String,
    @SerialName("podcast_guid")
    val podcastGuid: String = "",
    @SerialName("html_url")
    val htmlUrl: String = "",
    @SerialName("image_url")
    val imageUrl: String = "",
    @SerialName("ordering_override")
    val orderingOverride: String = ShowOrderingOverride.AUTO.dbValue,
    @SerialName("serialized_pacing")
    val serializedPacing: String = SerializedPacing.ONE_PER_CYCLE.dbValue
)

data class ExportedStationResult(
    val payload: HushStationSharePayload,
    val prettyJson: String,
    val shareUrl: String,
    val customSchemeUrl: String,
    val strippedPrivateFeedCount: Int
)

data class MatchedImportShow(
    val dto: HushStationShowDto,
    val matchedPodcast: PodcastModel?
)

/**
 * Open portability for Scanner stations:
 * - `.hushstation.json` (v1)
 * - Compact deflate + base64url share links (`https://hushpod.app/s#<payload>` & `hushpod://station#<payload>`)
 * - OPML 2.0 nested `<outline text="Station Name">` export & import
 * - Private/tokenized RSS feed stripping (never strips public feeds merely because of `<podcast:locked>` or `<itunes:block>`).
 */
object StationPortabilityManager {

    const val WEB_SHARE_PREFIX = "https://hushpod.app/s#"
    const val CUSTOM_SCHEME_PREFIX = "hushpod://station#"

    private val prettyJsonCodec = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val compactJsonCodec = Json {
        prettyPrint = false
        encodeDefaults = false
        ignoreUnknownKeys = true
    }

    private val PRIVATE_QUERY_KEYS = setOf(
        "token", "key", "auth", "sig", "signature", "secret", "jwt", "access_token", "api_key"
    )

    private val PRIVATE_HOST_SUFFIXES = listOf(
        "patreon.com",
        "supercast.com",
        "memberfulcontent.com",
        "memberful.com",
        "supportingcast.fm",
        "glow.fm"
    )

    // Matches >=24-char random hex, UUIDv4, or base64url tokens in URL path segments
    private val HEX_TOKEN_SEGMENT = Regex("^[0-9a-fA-F]{24,}$")
    private val UUID_TOKEN_SEGMENT = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val BASE64_TOKEN_SEGMENT = Regex("^[A-Za-z0-9_-]{24,}$")
    private const val MAX_DECOMPRESSED_BYTES = 512 * 1024

    /**
     * Checks whether a podcast or feed URL appears to contain private/member credentials or tokens.
     * Note: `<podcast:locked>` and `<itunes:block>` are standard public-feed tags and are NEVER treated as private.
     */
    fun isPrivatePodcast(podcast: PodcastModel): Boolean {
        if (podcast.isPrivateFeed || app.hushpod.local.LocalAudio.isLocal(podcast.origin)) return true
        return isPrivateFeedUrl(podcast.fetchFeedUrl()) || isPrivateFeedUrl(podcast.origin)
    }

    fun isPrivateFeedUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed.contains("@")

        // 1. user:pass@ basic auth in authority
        if (!uri.userInfo.isNullOrBlank()) return true
        if (uri.rawAuthority?.contains("@") == true) return true

        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val path = uri.rawPath.orEmpty()
        val pathLower = path.lowercase(Locale.ROOT)

        // 2. Known member-only private feed hosts / endpoints
        if (PRIVATE_HOST_SUFFIXES.any { host == it || host.endsWith(".$it") }) return true
        if ((host == "substack.com" || host.endsWith(".substack.com")) &&
            (pathLower.contains("/api/v1/podcast/private") || pathLower.contains("/private/"))
        ) {
            return true
        }

        // 3. Query parameters carrying auth tokens/keys
        val rawQuery = uri.rawQuery.orEmpty()
        if (rawQuery.isNotBlank()) {
            for (pair in rawQuery.split("&")) {
                val key = pair.substringBefore("=").trim().lowercase(Locale.ROOT)
                if (key in PRIVATE_QUERY_KEYS ||
                    key.contains("token") ||
                    key.contains("secret") ||
                    key.contains("auth") ||
                    key.contains("pass")
                ) {
                    return true
                }
            }
        }

        // 4. >=24-char random hex, UUID, or mixed-case/digit base64url token path segments
        //    (exclude ordinary human-readable slug segments like "the-vergecast-podcast-feed")
        val segments = path.split("/").filter { it.length >= 24 }
        for (seg in segments) {
            val baseSeg = seg.substringBefore(".")
            if (baseSeg.length < 24) continue
            if (HEX_TOKEN_SEGMENT.matches(baseSeg) || UUID_TOKEN_SEGMENT.matches(baseSeg)) return true
            if (BASE64_TOKEN_SEGMENT.matches(baseSeg)) {
                val hasDigit = baseSeg.any { it.isDigit() }
                val hasUpper = baseSeg.any { it.isUpperCase() }
                val hasLower = baseSeg.any { it.isLowerCase() }
                val hyphenCount = baseSeg.count { it == '-' }
                // Human slugs are lowercase words separated by multiple hyphens; tokens mix case/digits with few hyphens
                if (hyphenCount <= 1 && ((hasDigit && (hasUpper || hasLower)) || (hasUpper && hasLower))) {
                    return true
                }
            }
        }

        return false
    }

    fun exportStation(
        details: StationWithDetails,
        podcastsByOrigin: Map<String, PodcastModel>,
        allSubscribedPodcasts: List<PodcastModel> = podcastsByOrigin.values.toList()
    ): ExportedStationResult {
        val station = details.station
        val candidateShows: List<Pair<PodcastModel, StationShowModel?>> = when (station.scopeEnum) {
            StationScope.ALL_SHOWS -> allSubscribedPodcasts
                .sortedBy { it.fetchTitle().lowercase(Locale.ROOT) }
                .map { it to null }
            StationScope.SELECTED_SHOWS -> details.orderedShows.mapNotNull { s ->
                podcastsByOrigin[s.origin]?.let { it to s }
            }
        }

        var strippedCount = 0
        val exportedShows = ArrayList<HushStationShowDto>()
        for ((pod, stationShow) in candidateShows) {
            if (isPrivatePodcast(pod)) {
                strippedCount++
                continue
            }
            exportedShows += HushStationShowDto(
                title = pod.fetchTitle(),
                feedUrl = pod.fetchFeedUrl(),
                podcastGuid = pod.podcastGuid,
                htmlUrl = pod.link,
                imageUrl = pod.imageUrl,
                orderingOverride = stationShow?.orderingOverride ?: ShowOrderingOverride.AUTO.dbValue,
                serializedPacing = stationShow?.serializedPacing ?: SerializedPacing.ONE_PER_CYCLE.dbValue
            )
        }

        val hasAudioProfile = station.filterLevel != null ||
            station.filterExplicit != null ||
            station.filterReligious != null ||
            station.adPolicy != null ||
            station.speed != null ||
            station.holdUntilClean ||
            station.playUnfiltered

        val payload = HushStationSharePayload(
            name = station.name,
            iconId = station.iconId,
            accentColor = station.accentColor,
            scope = if (station.scopeEnum == StationScope.ALL_SHOWS && exportedShows.isNotEmpty()) {
                // Shared stations materialize concrete show lists so recipients know which shows are included
                StationScope.SELECTED_SHOWS.dbValue
            } else {
                station.scope
            },
            mode = station.mode,
            durationFilter = station.durationFilter,
            recencyFilter = station.recencyFilter,
            dayStartHour = station.dayStartHour,
            downloadedOnly = station.downloadedOnly,
            keepOfflineCount = station.keepOfflineCount,
            fallback = if (station.fallbackEnum == StationFallback.ROLLOVER_STATION) {
                StationFallback.KEEP_PLAYING.dbValue
            } else {
                station.fallback
            },
            audioProfile = if (hasAudioProfile) {
                HushStationAudioDto(
                    filterLevel = station.filterLevel,
                    filterExplicit = station.filterExplicit,
                    filterReligious = station.filterReligious,
                    adPolicy = station.adPolicy,
                    speed = station.speed,
                    holdUntilClean = station.holdUntilClean,
                    playUnfiltered = station.playUnfiltered
                )
            } else null,
            shows = exportedShows
        )

        val fragment = encodeUrlFragment(payload)
        return ExportedStationResult(
            payload = payload,
            prettyJson = prettyJsonCodec.encodeToString(payload),
            shareUrl = "$WEB_SHARE_PREFIX$fragment",
            customSchemeUrl = "$CUSTOM_SCHEME_PREFIX$fragment",
            strippedPrivateFeedCount = strippedCount
        )
    }

    /**
     * Encodes [payload] into a compact deflate-raw + URL-safe Base64 (no padding) fragment.
     * Note: share links omit `image_url` / `html_url` if needed to stay compact under 2 KB even for 20+ shows.
     */
    fun encodeUrlFragment(payload: HushStationSharePayload): String {
        val slimPayload = payload.copy(
            shows = payload.shows.map { it.copy(htmlUrl = "", imageUrl = "") }
        )
        val jsonBytes = compactJsonCodec.encodeToString(slimPayload).toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.BEST_COMPRESSION, /* nowrap = */ true)
        try {
            DeflaterOutputStream(bos, deflater).use { it.write(jsonBytes) }
        } finally {
            deflater.end()
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bos.toByteArray())
    }

    /**
     * Parses a [HushStationSharePayload] from:
     * - Raw `.hushstation.json` text
     * - Full `https://hushpod.app/s#<payload>` or `hushpod://station#<payload>` URL
     * - Bare base64url fragment (raw deflate, zlib deflate, gzip, or uncompressed JSON)
     */
    fun decodePayload(rawInput: String): HushStationSharePayload? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        // Direct JSON file / string
        if (trimmed.startsWith("{")) {
            return runCatching {
                compactJsonCodec.decodeFromString<HushStationSharePayload>(trimmed)
            }.getOrNull()?.takeIf { it.name.isNotBlank() }
        }

        // URL with #fragment or ?s= param or bare fragment
        val fragment = when {
            "#" in trimmed -> trimmed.substringAfter("#").trim()
            "s=" in trimmed -> trimmed.substringAfter("s=").substringBefore("&").trim()
            else -> trimmed
        }
        if (fragment.isEmpty()) return null

        val bytes = runCatching {
            val normalized = fragment.replace('+', '-').replace('/', '_').trimEnd('=')
            Base64.getUrlDecoder().decode(normalized)
        }.getOrNull() ?: return null

        val jsonText = tryInflateRawDeflate(bytes)
            ?: tryInflateZlib(bytes)
            ?: tryGunzip(bytes)
            ?: runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
            ?: return null

        return runCatching {
            compactJsonCodec.decodeFromString<HushStationSharePayload>(jsonText)
        }.getOrNull()?.takeIf { it.name.isNotBlank() }
    }

    fun isStationShareUri(uriString: String?): Boolean {
        val raw = uriString?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val lower = raw.lowercase(Locale.ROOT)
        return lower.startsWith("hushpod://station") ||
            lower.startsWith("https://hushpod.app/s") ||
            lower.startsWith("http://hushpod.app/s") ||
            lower.endsWith(".hushstation.json") ||
            lower.endsWith(".hushstation")
    }

    /**
     * Matches imported shows against existing subscriptions:
     * 1. Non-blank `<podcast:guid>` exact match (case-insensitive)
     * 2. Normalized feed URL match (`normalizeOrigin()`)
     */
    fun matchImportedShows(
        shows: List<HushStationShowDto>,
        subscribedPodcasts: List<PodcastModel>
    ): List<MatchedImportShow> {
        val byGuid = subscribedPodcasts
            .filter { it.podcastGuid.isNotBlank() }
            .associateBy { it.podcastGuid.trim().lowercase(Locale.ROOT) }

        val byNormalizedUrl = HashMap<String, PodcastModel>(subscribedPodcasts.size * 2)
        for (pod in subscribedPodcasts) {
            byNormalizedUrl[pod.origin.normalizeOrigin().lowercase(Locale.ROOT)] = pod
            if (pod.feedUrl.isNotBlank()) {
                byNormalizedUrl[pod.feedUrl.normalizeOrigin().lowercase(Locale.ROOT)] = pod
            }
        }

        return shows.map { dto ->
            val guidKey = dto.podcastGuid.trim().lowercase(Locale.ROOT)
            val urlKey = dto.feedUrl.trim().normalizeOrigin().lowercase(Locale.ROOT)
            val matched = (if (guidKey.isNotEmpty()) byGuid[guidKey] else null)
                ?: (if (urlKey.isNotEmpty()) byNormalizedUrl[urlKey] else null)
            MatchedImportShow(dto = dto, matchedPodcast = matched)
        }
    }

    /**
     * [desired] when no station in [existingNames] has that name (trimmed, case-insensitive), otherwise the
     * first free "Name (2)", "Name (3)"… An already numbered "Name (2)" continues at "Name (3)".
     */
    fun uniqueStationName(desired: String, existingNames: Collection<String>): String {
        val trimmed = desired.trim()
        val taken = existingNames.mapTo(HashSet()) { it.trim().lowercase(Locale.ROOT) }
        if (trimmed.lowercase(Locale.ROOT) !in taken) return trimmed
        val numbered = NUMBERED_NAME.matchEntire(trimmed)
        val base = numbered?.groupValues?.get(1)?.trimEnd()?.takeIf { it.isNotEmpty() } ?: trimmed
        var n = numbered?.groupValues?.get(2)?.toIntOrNull()?.plus(1)?.coerceAtLeast(2) ?: 2
        while ("$base ($n)".lowercase(Locale.ROOT) in taken) n++
        return "$base ($n)"
    }

    private val NUMBERED_NAME = Regex("^(.*) \\((\\d{1,6})\\)$")

    fun toStationEntities(
        payload: HushStationSharePayload,
        resolvedOriginsInOrder: List<String>,
        sortOrder: Int,
        nowMs: Long = System.currentTimeMillis(),
        matchedDtosByOrigin: Map<String, HushStationShowDto> = emptyMap(),
        // Names of the stations already on this phone: a clashing import becomes "Name (2)".
        existingStationNames: Collection<String> = emptyList(),
        // Used only when the payload has no name; the import sheet passes a localized one.
        fallbackName: String = "Imported station"
    ): Pair<StationModel, List<StationShowModel>> {
        val stationId = UUID.randomUUID().toString()
        val audio = payload.audioProfile
        val station = StationModel(
            id = stationId,
            name = uniqueStationName(payload.name.trim().ifBlank { fallbackName }, existingStationNames),
            iconId = payload.iconId.ifBlank { "Coffee" },
            accentColor = payload.accentColor.ifBlank { "#D0BCFF" },
            sortOrder = sortOrder,
            scope = StationScope.fromDb(payload.scope).dbValue,
            mode = StationMode.fromDb(payload.mode).dbValue,
            durationFilter = StationDurationFilter.fromDb(payload.durationFilter).dbValue,
            recencyFilter = StationRecencyFilter.fromDb(payload.recencyFilter).dbValue,
            dayStartHour = payload.dayStartHour.coerceIn(0, 23),
            downloadedOnly = payload.downloadedOnly,
            keepOfflineCount = payload.keepOfflineCount
                ?.takeIf { it >= StationModel.NEXT_EPISODE }
                ?.coerceAtMost(HushStationSharePayload.MAX_KEEP_OFFLINE_COUNT),
            fallback = StationFallback.fromDb(payload.fallback).let {
                if (it == StationFallback.ROLLOVER_STATION) StationFallback.KEEP_PLAYING else it
            }.dbValue,
            filterLevel = audio?.filterLevel,
            filterExplicit = audio?.filterExplicit,
            filterReligious = audio?.filterReligious,
            adPolicy = audio?.adPolicy,
            speed = audio?.speed,
            holdUntilClean = audio?.holdUntilClean ?: false,
            playUnfiltered = audio?.playUnfiltered ?: false,
            createdAt = nowMs,
            updatedAt = nowMs
        )

        val dtoByNormalizedUrl = payload.shows.associateBy {
            it.feedUrl.trim().normalizeOrigin().lowercase(Locale.ROOT)
        }
        val shows = resolvedOriginsInOrder.distinct().mapIndexed { idx, origin ->
            val dto = matchedDtosByOrigin[origin]
                ?: dtoByNormalizedUrl[origin.normalizeOrigin().lowercase(Locale.ROOT)]
            StationShowModel(
                stationId = stationId,
                origin = origin,
                priorityRank = idx,
                orderingOverride = ShowOrderingOverride.fromDb(dto?.orderingOverride).dbValue,
                serializedPacing = SerializedPacing.fromDb(dto?.serializedPacing).dbValue
            )
        }
        return station to shows
    }

    /**
     * Converts active stations into OPML 2.0 nested `<outline text="Station Name">` groups (excluding private feeds
     * when [excludePrivateFeeds] is true), followed by ungrouped subscriptions.
     */
    fun buildOpmlOutlinesWithStations(
        podcasts: List<PodcastModel>,
        stations: List<StationWithDetails>,
        excludePrivateFeeds: Boolean = true
    ): List<OpmlOutline> {
        val withFeeds = podcasts.filterNot { app.hushpod.local.LocalAudio.isLocal(it.origin) }
        val eligiblePodcasts = if (excludePrivateFeeds) withFeeds.filterNot { isPrivatePodcast(it) } else withFeeds
        val eligibleByOrigin = eligiblePodcasts.associateBy { it.origin }
        val groupedOrigins = HashSet<String>()
        val stationOutlines = ArrayList<OpmlOutline>()

        for (details in stations) {
            if (details.station.scopeEnum != StationScope.SELECTED_SHOWS) continue
            val children = details.orderedShows.mapNotNull { s ->
                val pod = eligibleByOrigin[s.origin] ?: return@mapNotNull null
                groupedOrigins += pod.origin
                pod.toOpmlOutline()
            }
            if (children.isNotEmpty()) {
                stationOutlines += OpmlOutline(
                    text = details.station.name,
                    title = details.station.name,
                    outlines = children
                )
            }
        }

        val ungrouped = eligiblePodcasts
            .filterNot { it.origin in groupedOrigins }
            .map { it.toOpmlOutline() }

        return stationOutlines + ungrouped
    }

    /**
     * Extracts nested folder/station groups from a parsed OPML body (`<outline text="Group"><outline xmlUrl="..."/></outline>`).
     */
    fun extractOpmlStationGroups(topOutlines: List<OpmlOutline>): List<Pair<String, List<String>>> {
        val groups = ArrayList<Pair<String, List<String>>>()
        for (outline in topOutlines) {
            if (!outline.xmlUrl.isNullOrBlank() || outline.outlines.isEmpty()) continue
            val groupName = (outline.text?.takeIf { it.isNotBlank() } ?: outline.title?.takeIf { it.isNotBlank() })
                ?.trim()
                ?: continue
            val childUrls = ArrayList<String>()
            fun collectUrls(nodes: List<OpmlOutline>) {
                for (n in nodes) {
                    val u = n.xmlUrl?.trim()?.takeIf { it.isNotBlank() }
                    if (u != null) childUrls += u
                    if (n.outlines.isNotEmpty()) collectUrls(n.outlines)
                }
            }
            collectUrls(outline.outlines)
            if (childUrls.isNotEmpty()) {
                groups += groupName to childUrls.distinct()
            }
        }
        return groups
    }

    private fun readBoundedUtf8(input: java.io.InputStream): String? {
        val buf = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > MAX_DECOMPRESSED_BYTES) return null
            out.write(buf, 0, n)
        }
        val text = out.toString(Charsets.UTF_8.name())
        return text.takeIf { it.trimStart().startsWith("{") }
    }

    private fun tryInflateRawDeflate(bytes: ByteArray): String? = runCatching {
        val inflater = Inflater(/* nowrap = */ true)
        try {
            InflaterInputStream(ByteArrayInputStream(bytes), inflater).use { readBoundedUtf8(it) }
        } finally {
            inflater.end()
        }
    }.getOrNull()

    private fun tryInflateZlib(bytes: ByteArray): String? = runCatching {
        val inflater = Inflater(/* nowrap = */ false)
        try {
            InflaterInputStream(ByteArrayInputStream(bytes), inflater).use { readBoundedUtf8(it) }
        } finally {
            inflater.end()
        }
    }.getOrNull()

    private fun tryGunzip(bytes: ByteArray): String? = runCatching {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { readBoundedUtf8(it) }
    }.getOrNull()
}
