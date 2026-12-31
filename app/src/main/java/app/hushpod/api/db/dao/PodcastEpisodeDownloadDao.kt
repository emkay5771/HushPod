package app.hushpod.api.db.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import app.hushpod.api.db.model.PodcastEpisodeDownloadBundle
import app.hushpod.api.db.model.PodcastEpisodeDownloadModel
import app.hushpod.api.db.model.PodcastEpisodeDownloadState
import kotlinx.coroutines.flow.Flow

@Dao
interface PodcastEpisodeDownloadDao {
    @Transaction
    @Query("SELECT * FROM podcastEpisodeDownload ORDER BY state ASC, timestamp DESC")
    fun all(): PagingSource<Int, PodcastEpisodeDownloadBundle>

    @Transaction
    @Query("SELECT d.* FROM podcastEpisodeDownload d, podcastEpisodePlayState p WHERE d.episodeId = p.episodeId AND p.played ORDER BY d.timestamp DESC")
    suspend fun allPlayedByTimestamp(): List<PodcastEpisodeDownloadBundle>

    @Transaction
    @Query("SELECT d.* FROM podcastEpisodeDownload d, podcastEpisodePlayState p WHERE d.episodeId = p.episodeId AND p.played AND p.lastUpdate < :maxPlayStateUpdateSec ORDER BY d.timestamp DESC")
    suspend fun allPlayedOlderThan(maxPlayStateUpdateSec: Long): List<PodcastEpisodeDownloadBundle>

    @Transaction
    @Query("SELECT * FROM podcastEpisodeDownload ORDER BY RANDOM()")
    suspend fun allRandomSync(): List<PodcastEpisodeDownloadBundle>

    @Query("SELECT * FROM podcastEpisodeDownload WHERE state != :downloadedStateValue")
    suspend fun allNotDownloadedSync(downloadedStateValue: Int = PodcastEpisodeDownloadState.DOWNLOADED.value): List<PodcastEpisodeDownloadModel>

    @Transaction
    @Query("SELECT * FROM podcastEpisodeDownload WHERE episodeId=:episodeId")
    fun get(episodeId: String): Flow<PodcastEpisodeDownloadBundle?>

    @Query("SELECT * FROM podcastEpisodeDownload WHERE episodeId=:episodeId")
    suspend fun getSync(episodeId: String): PodcastEpisodeDownloadModel?

    @Transaction
    @Query("SELECT * FROM podcastEpisodeDownload WHERE state = :downloadedStateValue AND timestamp > 0 AND timestamp < :timestamp")
    suspend fun getOlderThanSync(
        timestamp: Long,
        downloadedStateValue: Int = PodcastEpisodeDownloadState.DOWNLOADED.value
    ): List<PodcastEpisodeDownloadBundle>

    @Query("SELECT SUM(size) FROM podcastEpisodeDownload WHERE state = :downloadedStateValue")
    fun totalSize(downloadedStateValue: Int = PodcastEpisodeDownloadState.DOWNLOADED.value): Flow<Long>

    @Query("INSERT INTO podcastEpisodeDownload (episodeId,state,progress,size,timestamp,startedBy,wantedAt) VALUES (:episodeId,0,0,0,0,:startedBy,:wantedAt)")
    suspend fun add(episodeId: String, startedBy: String = "", wantedAt: Long = 0L)

    @Query("UPDATE podcastEpisodeDownload SET startedBy=:startedBy WHERE episodeId=:episodeId")
    suspend fun setStartedBy(episodeId: String, startedBy: String)

    @Query("UPDATE podcastEpisodeDownload SET wantedAt=:now WHERE episodeId IN (:episodeIds)")
    suspend fun setWanted(episodeIds: List<String>, now: Long)

    @Transaction
    @Query("SELECT * FROM podcastEpisodeDownload WHERE startedBy LIKE 'station:%'")
    suspend fun byStationsSync(): List<PodcastEpisodeDownloadBundle>

    @Query("SELECT * FROM podcastEpisodeDownload WHERE startedBy LIKE 'station:%' AND state = :downloadedStateValue")
    fun savedByStations(downloadedStateValue: Int = PodcastEpisodeDownloadState.DOWNLOADED.value): Flow<List<PodcastEpisodeDownloadModel>>

    /** Every episode in Up Next or a playlist. */
    @Query("SELECT episodeId FROM playbackQueue UNION SELECT contentId FROM listItem")
    suspend fun queuedOrListedIds(): List<String>

    @Query("UPDATE podcastEpisodeDownload SET state=:stateValue WHERE episodeId=:episodeId")
    suspend fun setState(episodeId: String, stateValue: Int)

    @Query("UPDATE podcastEpisodeDownload SET state=2, filename=:filename, size=:size, progress=:size, timestamp=:timestamp WHERE episodeId=:episodeId")
    suspend fun registerDownload(
        episodeId: String,
        filename: String,
        size: Long = 0L,
        timestamp: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM podcastEpisodeDownload WHERE episodeId=:episodeId")
    suspend fun delete(episodeId: String)
}