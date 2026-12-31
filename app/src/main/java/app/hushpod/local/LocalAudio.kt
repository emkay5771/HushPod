package app.hushpod.local

import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.automute.storage.FOLDER_FILE_ID_PREFIX
import java.security.MessageDigest

/**
 * Shows made from a folder on the phone: audiobooks and other audio the listener already has.
 *
 * They're ordinary `podcast` and `podcastEpisode` rows, so Up Next, playlists, stations, history and the player work
 * on them unchanged. What doesn't apply to them (downloading, skipping ads, feeds, syncing) checks [isLocal]. Their
 * words are filtered on this phone, when the listener turns that on ([LocalFilter]).
 */
object LocalAudio {
    const val ORIGIN_PREFIX = FOLDER_FILE_ID_PREFIX

    /** True for a folder show's origin, and for its files' episode ids, which start with it. */
    fun isLocal(originOrEpisodeId: String?): Boolean = originOrEpisodeId?.startsWith(ORIGIN_PREFIX) == true

    /**
     * How close to the end counts as finished. Podcasts end with credits, so theirs is a minute and a half; in a
     * book that would skip the last page of every part.
     */
    fun nearEndMs(originOrEpisodeId: String?): Long = if (isLocal(originOrEpisodeId)) 5_000L else 90_000L

    /**
     * What a file's filtering is saved under. Podcasts use a hash of the whole file, which would take minutes for a
     * book and mix up two copies of the same one. A file that changes is caught when its folder is read.
     */
    fun filterKey(episodeId: String, size: Long): String =
        MessageDigest.getInstance("SHA-256").digest("$episodeId|$size".toByteArray())
            .joinToString("") { "%02x".format(it) }
}

val PodcastModel.isLocal: Boolean get() = LocalAudio.isLocal(origin)
val PodcastEpisodeModel.isLocal: Boolean get() = LocalAudio.isLocal(origin)
