package app.hushpod.background.car

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import app.hushpod.CarTabKeys
import app.hushpod.R
import app.hushpod.ui.formatPubDate
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.background.ActivePlaybackSource

/** Media ids of the car's browse tree. */
object CarIds {
    const val ROOT = "root"
    const val TAB_STATIONS = "tab:stations"
    const val TAB_UP_NEXT = "tab:up_next"
    const val TAB_NEW = "tab:new_episodes"
    const val TAB_PODCASTS = "tab:subscriptions"
    const val TAB_DOWNLOADS = "tab:downloads"

    /** Tabs of 1.0.47 and earlier. A car can still ask for them from a screen it kept. */
    const val LEGACY_CONTINUE = "tab:continue_playing"
    const val LEGACY_LOCAL = "tab:locally_available"

    const val CHANNEL_UP_NEXT = "channel:up_next"
    const val STATION_PREFIX = "station:"
    const val LIST_PREFIX = "list:"
    const val PODCAST_PREFIX = "podcast:"
    const val EPISODE_PREFIX = "episode:"

    /** Joins a station or playlist id and an episode id in the rows of that station's or playlist's list. */
    const val CHANNEL_EPISODE_SEPARATOR = "/episode:"

    fun station(id: String) = STATION_PREFIX + id
    fun playlist(id: Int) = "$LIST_PREFIX$id"
    fun podcast(origin: String) = PODCAST_PREFIX + origin
    fun episode(id: String) = EPISODE_PREFIX + id

    /**
     * An episode row inside a station's or playlist's list, "station:<id>/episode:<id>" or
     * "list:<id>/episode:<id>", so tapping it plays the episode within that station or playlist.
     * [channelId] is the list's own id ([station] or [playlist]).
     */
    fun channelEpisode(channelId: String, episodeId: String) = channelId + CHANNEL_EPISODE_SEPARATOR + episodeId

    /** An episode media id, taken apart. [channelId] is set for a row inside a station or playlist. */
    data class EpisodeRef(val episodeId: String, val channelId: String?)

    /** The episode [mediaId] names ("episode:<id>" or a [channelEpisode] row), or null when it names something else. */
    fun parseEpisode(mediaId: String): EpisodeRef? {
        if (mediaId.startsWith(EPISODE_PREFIX)) {
            val id = mediaId.removePrefix(EPISODE_PREFIX)
            return if (id.isEmpty()) null else EpisodeRef(id, null)
        }
        val isStation = mediaId.startsWith(STATION_PREFIX)
        if (!isStation && !mediaId.startsWith(LIST_PREFIX)) return null
        // Station ids are UUIDs and list ids numbers, so the first separator ends the channel id.
        val sep = mediaId.indexOf(CHANNEL_EPISODE_SEPARATOR)
        if (sep < 0) return null
        val channelId = mediaId.substring(0, sep)
        val episodeId = mediaId.substring(sep + CHANNEL_EPISODE_SEPARATOR.length)
        if (episodeId.isEmpty()) return null
        val validChannel = if (isStation) {
            channelId.length > STATION_PREFIX.length
        } else {
            channelId.removePrefix(LIST_PREFIX).toIntOrNull() != null
        }
        return if (validChannel) EpisodeRef(episodeId, channelId) else null
    }

    /** The episode id in [mediaId] ("episode:<id>" or a [channelEpisode] row), or null. */
    fun episodeIdOf(mediaId: String): String? = parseEpisode(mediaId)?.episodeId

    /** A station's or playlist's own list ("station:<id>", "list:<id>"), not one of its episode rows. */
    fun isChannelList(mediaId: String): Boolean = channelSource(mediaId) != null

    /** The station or playlist whose list [mediaId] is ("station:<id>", "list:<id>"); null for anything else. */
    fun channelSource(mediaId: String): ActivePlaybackSource? {
        if (parseEpisode(mediaId) != null) return null
        return when {
            mediaId.startsWith(STATION_PREFIX) ->
                mediaId.removePrefix(STATION_PREFIX).takeIf { it.isNotBlank() }?.let { ActivePlaybackSource.Station(it) }
            mediaId.startsWith(LIST_PREFIX) ->
                mediaId.removePrefix(LIST_PREFIX).toIntOrNull()?.let { ActivePlaybackSource.Playlist(it) }
            else -> null
        }
    }

    /** The car list of [source]: the Up Next channel, or "station:<id>" / "list:<id>". */
    fun channel(source: ActivePlaybackSource): String = when (source) {
        is ActivePlaybackSource.UpNext -> CHANNEL_UP_NEXT
        is ActivePlaybackSource.Station -> station(source.stationId)
        is ActivePlaybackSource.Playlist -> playlist(source.listId)
    }
}

/** Custom session commands the car uses: row actions in lists and buttons on Now Playing. */
object CarActions {
    const val ADD_UP_NEXT = "app.hushcast.car.ADD_UP_NEXT"
    const val DOWNLOAD = "app.hushcast.car.DOWNLOAD"
    const val MARK_PLAYED = "app.hushcast.car.MARK_PLAYED"

    const val SKIP_AD = "app.hushcast.car.SKIP_AD"
    const val UNDO_SKIP = "app.hushcast.car.UNDO_SKIP"
    const val NEXT_CHAPTER = "app.hushcast.car.NEXT_CHAPTER"
    const val SKIP_EPISODE = "app.hushcast.car.SKIP_EPISODE"
    const val UNDO_SKIP_EPISODE = "app.hushcast.car.UNDO_SKIP_EPISODE"

    val ROW = listOf(ADD_UP_NEXT, DOWNLOAD, MARK_PLAYED)
    val NOW_PLAYING = listOf(SKIP_AD, UNDO_SKIP, NEXT_CHAPTER, SKIP_EPISODE, UNDO_SKIP_EPISODE)
}

/** Extras keys Media3 has no constant for. */
object CarKeys {
    /** Browse action result: a short message the car shows. */
    const val ACTION_RESULT_MESSAGE = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE"

    /** Browse action result: ask the car to reload the row (its actions changed). */
    const val ACTION_RESULT_REFRESH_ITEM = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM"

    /**
     * Metadata extra of the playing item: the media id the subtitle opens when tapped (the podcast's
     * episodes). Same value as androidx.car.app.mediaextensions.MetadataExtras.KEY_SUBTITLE_LINK_MEDIA_ID.
     */
    const val SUBTITLE_LINK_MEDIA_ID = "androidx.car.app.mediaextensions.KEY_SUBTITLE_LINK_MEDIA_ID"
}

/** What an episode row knows about itself, to pick its actions. */
data class CarRowState(
    val inUpNext: Boolean,
    val isCurrent: Boolean,
    val downloadState: Int?,
    val played: Boolean
)

object CarRowActions {
    /** Only the actions that would change something, in a fixed order. */
    fun forEpisode(s: CarRowState): List<String> = buildList {
        if (!s.inUpNext && !s.isCurrent) add(CarActions.ADD_UP_NEXT)
        if (s.downloadState != PodcastEpisodeDownloadState.DOWNLOADED.value &&
            s.downloadState != PodcastEpisodeDownloadState.DOWNLOADING.value
        ) add(CarActions.DOWNLOAD)
        if (!s.played) add(CarActions.MARK_PLAYED)
    }
}

/** Builds the browse tree's items. Everything here is cheap; the lists' data comes from [CarLibrary]. */
@UnstableApi
class CarMediaItems(private val context: Context) {

    val strings = CarStrings(
        episodeNumber = context.getString(R.string.car_episode_number),
        timeLeft = context.getString(R.string.car_time_left),
        played = context.getString(R.string.car_played),
        adUntil = context.getString(R.string.car_ad_until),
        adSkipped = context.getString(R.string.car_ad_skipped),
        durationHoursMinutes = context.getString(R.string.car_duration_hours_minutes),
        durationHours = context.getString(R.string.car_duration_hours),
        durationMinutes = context.getString(R.string.car_duration_minutes)
    )

    fun string(id: Int): String = context.getString(id)

    fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    fun quantityString(id: Int, quantity: Int, vararg args: Any): String =
        context.resources.getQuantityString(id, quantity, *args)

    /** Web artwork as a content:// URI the car can load ([CarArtworkProvider]); null when there is none. */
    private fun artworkUri(url: String?): Uri? = CarArtworkProvider.uriFor(context, url)

    /** android.resource://<package>/drawable/<name>, which the car loads itself. */
    fun resourceUri(@DrawableRes id: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName)
        .appendPath(context.resources.getResourceTypeName(id))
        .appendPath(context.resources.getResourceEntryName(id))
        .build()

    fun root(): MediaItem = MediaItem.Builder()
        .setMediaId(CarIds.ROOT)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setIsPlayable(false)
                .setIsBrowsable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build()
        )
        .build()

    /** The tabs, in order, within the host's [limit]: Downloads goes first, then New. */
    fun tabs(limit: Int = 4, scannerEnabled: Boolean = false, order: List<String> = CarTabKeys.DEFAULT): List<MediaItem> =
        CarSections.tabsWithin(CarSections.orderTabs(allTabs(scannerEnabled), order) { tabKey(it.mediaId) }, limit) { it.mediaId }

    private fun tabKey(mediaId: String): String = when (mediaId) {
        CarIds.TAB_STATIONS, CarIds.TAB_UP_NEXT -> CarTabKeys.PRIMARY
        CarIds.TAB_NEW -> CarTabKeys.NEW
        CarIds.TAB_PODCASTS -> CarTabKeys.PODCASTS
        CarIds.TAB_DOWNLOADS -> CarTabKeys.DOWNLOADS
        else -> mediaId
    }

    private fun allTabs(scannerEnabled: Boolean): List<MediaItem> = listOf(
        if (scannerEnabled) {
            tab(CarIds.TAB_STATIONS, R.string.car_tab_stations, R.drawable.ic_car_stations, MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
        } else {
            tab(CarIds.TAB_UP_NEXT, R.string.route_up_next, R.drawable.ic_car_up_next, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
        },
        tab(CarIds.TAB_NEW, R.string.car_tab_new, R.drawable.ic_car_new, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
        tab(CarIds.TAB_PODCASTS, R.string.car_tab_podcasts, R.drawable.ic_car_podcasts, MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS),
        tab(CarIds.TAB_DOWNLOADS, R.string.car_tab_downloads, R.drawable.ic_car_downloads, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
    )

    /** A playable channel tile inside the car's Stations tab (Up Next slot 0, a Station, or an enabled Playlist). */
    fun stationChannel(
        mediaId: String,
        title: String,
        subtitle: String,
        artworkUri: Uri?,
        groupTitle: String? = null
    ): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setDisplayTitle(title)
                .setSubtitle(subtitle)
                .apply {
                    if (artworkUri != null) setArtworkUri(artworkUri)
                    else setArtworkUri(resourceUri(R.drawable.ic_car_stations))
                }
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                .setExtras(
                    Bundle().apply {
                        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                        if (groupTitle != null) {
                            putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
                        }
                    }
                )
                .build()
        )
        .build()

    private fun tab(id: String, title: Int, @DrawableRes icon: Int, type: Int): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(context.getString(title))
                .setArtworkUri(resourceUri(icon))
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(type)
                .setExtras(
                    Bundle().apply {
                        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                    }
                )
                .build()
        )
        .build()

    /**
     * A podcast tile; its episodes open as a list. Browse-only: Android Auto plays a tile that is also
     * playable when tapped, so its list could never be opened. [newCount] (the phone's new episodes)
     * replaces the author on the tile when there are any.
     */
    fun podcast(p: PodcastModel, groupTitle: String? = null, newCount: Int = 0): MediaItem = MediaItem.Builder()
        .setMediaId(CarIds.podcast(p.origin))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(p.fetchTitle())
                .setSubtitle(
                    if (newCount > 0) quantityString(R.plurals.car_podcast_new_episodes, newCount, newCount)
                    else p.author.takeIf { it.isNotBlank() }
                )
                // No artist: Auto shows it in place of the subtitle on a tile, which hid the new count.
                .apply { artworkUri(p.imageUrl)?.let { setArtworkUri(it) } }
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST)
                .setExtras(
                    Bundle().apply {
                        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                        if (groupTitle != null) putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
                    }
                )
                .build()
        )
        .build()

    /**
     * An episode row. It has no URI: tapping it sends [mediaId] ("episode:<id>", or a
     * [CarIds.channelEpisode] row inside a station or playlist), which the session resolves (with the
     * saved position) in onSetMediaItems.
     * @param podcastName set in lists that mix podcasts (the podcast's display name), so the
     *   subtitle leads with it; null inside a podcast.
     */
    fun episode(
        b: PodcastEpisodeBundle,
        podcastName: String?,
        actions: List<String>,
        groupTitle: String? = null,
        mediaId: String = CarIds.episode(b.episode.id)
    ): MediaItem {
        val e = b.episode
        val positionSec = b.playState?.state ?: 0
        val played = b.playState?.played == true
        val completion = CarText.completion(played, positionSec, e.duration)

        val extras = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS, completion.status)
            completion.percentage?.let { putDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, it) }
            if (e.explicit) putLong(MediaConstants.EXTRAS_KEY_IS_EXPLICIT, MediaConstants.EXTRAS_VALUE_ATTRIBUTE_PRESENT)
            putLong(
                MediaConstants.EXTRAS_KEY_DOWNLOAD_STATUS,
                when (if (app.hushpod.local.LocalAudio.isLocal(e.origin)) PodcastEpisodeDownloadState.DOWNLOADED.value else b.download?.state) {
                    PodcastEpisodeDownloadState.DOWNLOADED.value -> MediaConstants.EXTRAS_VALUE_STATUS_DOWNLOADED
                    PodcastEpisodeDownloadState.DOWNLOADING.value -> MediaConstants.EXTRAS_VALUE_STATUS_DOWNLOADING
                    else -> MediaConstants.EXTRAS_VALUE_STATUS_NOT_DOWNLOADED
                }
            )
            if (groupTitle != null) putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle)
        }

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(e.title)
                    .setDisplayTitle(e.title)
                    .setSubtitle(
                        CarText.episodeSubtitle(
                            strings,
                            podcastName = podcastName,
                            episodeNumber = e.episodeNumber.takeUnless { app.hushpod.local.LocalAudio.isLocal(e.origin) },
                            durationSec = e.duration,
                            positionSec = positionSec,
                            played = played,
                            // Inside one podcast the date tells episodes apart; mixed lists lead with the podcast.
                            dateLabel = if (podcastName == null && e.pubDate > 0L && !app.hushpod.local.LocalAudio.isLocal(e.origin)) formatPubDate(context, e.pubDate) else null
                        )
                    )
                    .setArtist(podcastName ?: e.podcastTitle)
                    .apply { artworkUri(e.imageUrl)?.let { setArtworkUri(it) } }
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setSupportedCommands(actions)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }
}
