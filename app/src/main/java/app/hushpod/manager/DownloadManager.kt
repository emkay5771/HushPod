package app.hushpod.manager

import android.content.Context
import app.hushpod.SettingsRepository
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.background.worker.PodcastEpisodeDownloadWorker
import kotlinx.coroutines.launch
import java.io.File

class DownloadManager {
    companion object {
        suspend fun requeueDownloads(
            context: Context,
            db: AppDatabase,
            settingsRepository: SettingsRepository = SettingsRepository(context)
        ) {
            db.podcastEpisodeDownloads().allNotDownloadedSync().forEach { download ->
                PodcastEpisodeDownloadWorker.enqueueDownload(
                    context = context,
                    episodeId = download.episodeId,
                    settingsRepository = settingsRepository,
                    auto = download.startedBy != DownloadStarter.YOU,
                    startedBy = download.startedBy
                )
            }
        }

        suspend fun downloadEpisode(
            context: Context,
            db: AppDatabase,
            episodeId: String,
            auto: Boolean = false,
            downloadMethod: app.hushpod.automute.engine.DownloadAnalysisMethod? = null,
            forceReprocess: Boolean = false,
            forceCloudReprocess: Boolean = false,
            reprocessStage: String? = null,
            /** One of [DownloadStarter]. */
            startedBy: String = if (auto) DownloadStarter.QUEUE else DownloadStarter.YOU,
            /** Whose download it is afterwards. An episode playing on a station was asked for, yet the station removes it. */
            owner: String = startedBy
        ) {
            // Already on the phone, and never filtered.
            if (app.hushpod.local.LocalAudio.isLocal(episodeId)) return
            val existing = db.podcastEpisodeDownloads().getSync(episodeId)
            if (existing == null) {
                db.podcastEpisodeDownloads().add(episodeId, owner, wantedAt = System.currentTimeMillis())
            } else if (!forceReprocess) {
                // Filtering an episode again doesn't change whose download it is.
                val keeper = DownloadStarter.owner(existing.startedBy, owner)
                if (keeper != existing.startedBy) db.podcastEpisodeDownloads().setStartedBy(episodeId, keeper)
            }
            db.podcastEpisodeDownloads().setState(
                episodeId,
                app.hushpod.api.db.model.PodcastEpisodeDownloadState.DOWNLOADING.value
            )
            app.hushpod.api.download.DownloadTracker.update(episodeId, 0L, -1L, "Queued…")
            val willAnalyzeWithWorker =
                downloadMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.DESKTOP ||
                    (downloadMethod == app.hushpod.automute.engine.DownloadAnalysisMethod.AUTO &&
                        app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context))
            if (forceReprocess || willAnalyzeWithWorker) {
                runCatching {
                    val dao = app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context).dao()
                    val current = dao.getStatus(episodeId)
                    val alreadyDone = !forceReprocess &&
                        current?.badge == app.hushpod.automute.dsp.ReadinessBadge.READY.name
                    if (!alreadyDone && current?.badge != app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name) {
                        dao.upsertStatus(
                            // Keeps the rest of the row, so earlier results can come back if this doesn't work out.
                            (current ?: app.hushpod.automute.storage.EpisodeAnalysisStatusEntity(episodeId = episodeId)).copy(
                                badge = app.hushpod.automute.dsp.ReadinessBadge.ANALYZING.name,
                                progressPercent = 0,
                                stageLabel = "Queued…",
                                errorMessage = null
                            )
                        )
                    }
                }
            }

            PodcastEpisodeDownloadWorker.enqueueDownload(
                context = context,
                episodeId = episodeId,
                auto = auto,
                downloadMethod = downloadMethod,
                forceReprocess = forceReprocess,
                forceCloudReprocess = forceCloudReprocess,
                reprocessStage = reprocessStage,
                startedBy = startedBy
            )
        }

        suspend fun deleteEpisodeDownload(
            context: Context,
            db: AppDatabase,
            episode: PodcastEpisodeModel
        ) {
            val downloadFile = episode.craftDownloadFile(context)
            if (downloadFile.exists()) downloadFile.delete()
            val partFile = File(downloadFile.parentFile, "${downloadFile.name}.part")
            if (partFile.exists()) partFile.delete()
            val metaFile = File(downloadFile.parentFile, "${partFile.name}.meta")
            if (metaFile.exists()) metaFile.delete()

            // Capture any persisted server job id before clearing local state so offline delete
            // completes immediately while cancellation runs best-effort in the background.
            val savedWorkerJobId = app.hushpod.automute.engine.HushCastPrefs.getWorkerJobId(context, episode.id)
            val savedWorkerUrl = app.hushpod.automute.engine.HushCastPrefs.getDesktopWorkerUrl(context)
            val savedWorkerToken = app.hushpod.automute.engine.HushCastPrefs.getDesktopWorkerToken(context)

            PodcastEpisodeDownloadWorker.stopDownload(
                context = context,
                episodeId = episode.id
            )

            db.podcastEpisodeDownloads()
                .delete(episode.id)

            runCatching {
                app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context)
                    .dao()
                    .resetEpisodeStatusOnly(episode.id)
            }

            if (savedWorkerJobId != null && savedWorkerUrl.isNotBlank()) {
                val appContext = context.applicationContext
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    try {
                        app.hushpod.automute.desktop.DesktopWorkerClient.cancelJob(
                            savedWorkerUrl,
                            savedWorkerToken,
                            savedWorkerJobId
                        )
                        val currentJobId = app.hushpod.automute.engine.HushCastPrefs.getWorkerJobId(
                            appContext,
                            episode.id
                        )
                        if (app.hushpod.background.work.CloudForcePolicy.shouldClearSavedJobId(
                                currentJobId = currentJobId,
                                cancelledJobId = savedWorkerJobId
                            )
                        ) {
                            app.hushpod.automute.engine.HushCastPrefs.setWorkerJobId(
                                appContext,
                                episode.id,
                                null
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Keep savedWorkerJobId so a future retry/cancel isn't lost on offline failure.
                    }
                }
            }
        }

        fun getDownloadsDirectory(context: Context): File {
            val downloadsDir = File(context.noBackupFilesDir, "downloads")
            downloadsDir.mkdirs()
            return downloadsDir
        }
    }
}