package app.hushpod.background.work

import android.content.Context
import app.hushpod.api.chapters.EpisodeChapterHelper
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.api.db.model.FEED_EXTRAS_VERSION
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.rss.FetchPodcastClient
import app.hushpod.api.rss.FetchPodcastClientResult
import app.hushpod.api.rss.withFeedExtras
import app.hushpod.manager.DownloadManager
import app.hushpod.utils.rss.computeEpisodeId
import app.hushpod.utils.rss.toPodcast
import app.hushpod.utils.rss.toPodcastEpisode
import java.util.concurrent.CancellationException

class SingularPodcastUpdateWork(
    val context: Context,
    val db: AppDatabase
) {

    private val fetchPodcastClient = FetchPodcastClient()

    suspend fun doWork(
        oldPodcast: PodcastModel
    ): Result<Int> {
        return try {
            if (app.hushpod.local.LocalAudio.isLocal(oldPodcast.origin)) {
                return when (val r = app.hushpod.local.LocalAudioManager(context, db).refresh(oldPodcast.origin)) {
                    is app.hushpod.local.LocalRefresh.Done -> Result.success(r.added)
                    // The page itself says the folder is missing and offers to choose it again.
                    app.hushpod.local.LocalRefresh.Missing -> Result.success(0)
                }
            }
            val episodeIds = db.podcastEpisodes().getEpisodeIds(oldPodcast.origin).toHashSet()
            val response = fetchPodcastClient.fetchNoCache(oldPodcast.fetchFeedUrl())

            if (response !is FetchPodcastClientResult.Success) {
                val failure = response as? FetchPodcastClientResult.Failure
                if (failure?.httpStatusCode == 401 || failure?.httpStatusCode == 403) {
                    db.podcasts().setPrivateFeed(oldPodcast.origin, true)
                }
                val err = failure?.e ?: Exception("Feed refresh failed")
                return Result.failure(err)
            }

            val podcast =
                response.rssChannel.toPodcast(oldPodcast.origin, response.fileSize, oldPodcast, response.extras.language, response.extras)
            db.podcasts().update(podcast)

            val candidateEpisodes = response.rssChannel.items
                .filter { !episodeIds.contains(it.computeEpisodeId(podcast.origin)) }
                .map { item ->
                    item.toPodcastEpisode(podcast = podcast, new = true, extras = response.extras)
                        .withFeedExtras(response.extras.lookup(item))
                }

            val inserted = db.podcastEpisodes()
                .insertAllAndUpdateNewEpisodesCount(
                    podcast.origin, *candidateEpisodes.toTypedArray()
                )

            db.updateKnownEpisodeMetadata(
                podcast = podcast,
                items = response.rssChannel.items,
                extras = response.extras,
                knownEpisodeIds = episodeIds
            )

            // DB writes only; the chapter URLs worth fetching come back for the end.
            val chapterCandidates = runCatching {
                EpisodeChapterHelper.applyFeedExtrasOnRefresh(
                    db = db,
                    origin = podcast.origin,
                    items = response.rssChannel.items,
                    extras = response.extras,
                    newEpisodeIds = inserted.mapTo(HashSet()) { it.id }
                )
            }.onFailure { if (it is CancellationException) throw it else it.printStackTrace() }
                .getOrDefault(emptyList())

            val subscription = db.podcastSubscriptions().getSync(podcast.origin)
            if (inserted.isNotEmpty()) app.hushpod.scanner.LineupRefreshBus.invalidate()
            if (subscription?.enableAutoDownload == true && inserted.isNotEmpty()) {
                for (episode in inserted) {
                    try {
                        DownloadManager.downloadEpisode(
                            context = context,
                            db = db,
                            episodeId = episode.id,
                            auto = true,
                            startedBy = DownloadStarter.SHOW
                        )
                    } catch (c: CancellationException) {
                        throw c
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }

            db.podcastSubscriptions().logUpdate(origin = podcast.origin)
            // This fetch found a new feed URL: the stored validators belong to the old one, so the
            // next periodic refresh must read the new feed unconditionally.
            if (podcast.fetchFeedUrl() != oldPodcast.fetchFeedUrl()) {
                db.podcastSubscriptions().storeCacheValues(
                    origin = podcast.origin,
                    lastModified = "",
                    eTag = "",
                    contentLength = ""
                )
            }
            // A no-cache fetch: the extras are current, so the periodic refresh can skip its
            // one-off unconditional fetch for this podcast.
            if (subscription != null && subscription.extrasVersion != FEED_EXTRAS_VERSION) {
                db.podcastSubscriptions().setExtrasVersion(podcast.origin, FEED_EXTRAS_VERSION)
            }
            app.hushpod.scanner.StationPrewarmScheduler.enqueueAsync(
                context = context,
                onlyForOrigin = podcast.origin
            )

            // Chapters last, without holding up the caller (the podcast screen's refresh).
            EpisodeChapterHelper.launchCandidateChapterFetch(db, chapterCandidates)
            Result.success(inserted.size)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}