package app.hushpod.manager

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.rss.FetchPodcastClient
import app.hushpod.api.rss.FetchPodcastClientResult
import app.hushpod.api.rss.withFeedExtras
import app.hushpod.utils.normalizeOrigin
import app.hushpod.utils.rss.toPodcast
import app.hushpod.utils.rss.toPodcastEpisode

interface AddPodcastResult {
    data class Duplicate(val duplicate: PodcastModel) : AddPodcastResult
    data class Created(val podcast: PodcastModel) : AddPodcastResult
}

class PodcastManager(
    val db: AppDatabase
) {

    private val fetchPodcastClient = FetchPodcastClient()

    suspend fun fetchPodcastFeed(
        origin: String
    ): Pair<PodcastModel, List<PodcastEpisodeModel>> {
        val response = fetchPodcastClient.fetchNoCache(origin)

        if(response !is FetchPodcastClientResult.Success)
            throw Exception(response.toString())

        val podcast = response.rssChannel.toPodcast(origin, response.fileSize, null, response.extras.language, response.extras)
        val episodes = response.rssChannel.items.map { item ->
            item.toPodcastEpisode(podcast = podcast, extras = response.extras)
                .withFeedExtras(response.extras.lookup(item))
        }

        return podcast to episodes
    }

    /**
     * Persists a single episode (and its parent podcast metadata if not already stored)
     * without subscribing to the podcast. Used when queuing or saving an episode from
     * the Discover preview sheet.
     */
    suspend fun ensureEpisodePersistedWithoutSubscribing(
        podcast: PodcastModel,
        episode: PodcastEpisodeModel,
        seedColor: Color?
    ) {
        val colorArgb = seedColor?.toArgb() ?: podcast.imageSeedColor
        val existing = findExisting(podcast.origin)
        val targetOrigin = existing?.origin ?: podcast.origin
        if (existing == null) {
            podcast.imageSeedColor = colorArgb
            db.podcasts().insertAll(podcast)
        }
        val episodeToInsert = if (episode.origin != targetOrigin || (episode.imageSeedColor == 0 && colorArgb != 0)) {
            episode.copy(
                origin = targetOrigin,
                imageSeedColor = if (episode.imageSeedColor != 0) episode.imageSeedColor else colorArgb
            )
        } else {
            episode
        }
        db.podcastEpisodes().insertAllAndUpdateNewEpisodesCount(
            targetOrigin,
            episodeToInsert
        )
    }

    suspend fun addPodcast(
        origin: String,
        seedColor: Color?
    ): AddPodcastResult {
        findExisting(origin)?.let { existing ->
            if (db.podcastSubscriptions().getSync(existing.origin) != null) {
                return AddPodcastResult.Duplicate(
                    duplicate = existing
                )
            }
        }

        val (podcast, episodes) = fetchPodcastFeed(origin)

        return addPodcast(podcast, episodes, seedColor, true)
    }

    suspend fun addPodcast(
        podcast: PodcastModel,
        episodes: List<PodcastEpisodeModel>,
        seedColor: Color?,
        duplicateCheck: Boolean = true
    ): AddPodcastResult {
        if(duplicateCheck) findExisting(podcast.origin)?.let { existing ->
            if (db.podcastSubscriptions().getSync(existing.origin) != null) {
                return AddPodcastResult.Duplicate(
                    duplicate = existing
                )
            }
            val colorArgb = seedColor?.toArgb() ?: existing.imageSeedColor
            val targetEpisodes = episodes.map { ep ->
                ep.copy(
                    origin = existing.origin,
                    imageSeedColor = colorArgb
                )
            }
            db.podcastEpisodes().insertAllAndUpdateNewEpisodesCount(
                existing.origin,
                *targetEpisodes.toTypedArray()
            )
            db.podcastSubscriptions().subscribe(existing.origin)
            return AddPodcastResult.Created(
                podcast = existing
            )
        }

        podcast.imageSeedColor = seedColor?.toArgb() ?: 0
        episodes.forEach { it.imageSeedColor = podcast.imageSeedColor }

        db.podcasts().insertAll(podcast)
        db.podcastEpisodes().insertAllAndUpdateNewEpisodesCount(
            podcast.origin,
            *episodes.toTypedArray()
        )
        db.podcastSubscriptions().subscribe(podcast.origin)

        return AddPodcastResult.Created(
            podcast = podcast
        )
    }

    /**
     * Looks up an existing podcast by origin, tolerating cosmetic URL
     * rewrites a sync service may apply (gpodder.net lowercases scheme/host
     * and turns an empty path into "/") in either direction - the stored
     * origin or the given one may be the rewritten one.
     */
    private suspend fun findExisting(origin: String): PodcastModel? {
        db.podcasts().getSync(origin)?.let { return it }

        val normalized = origin.normalizeOrigin()
        if(normalized != origin) db.podcasts().getSync(normalized)?.let { return it }
        db.podcasts().getSync("$normalized/")?.let { return it }

        // Case differences alone aren't caught above since the DAO does an
        // exact match - fall back to a case-insensitive comparison.
        db.podcasts().getSyncCaseInsensitive(normalized)?.let { return it }
        return db.podcasts().getSyncCaseInsensitive("$normalized/")
    }

}