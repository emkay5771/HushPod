package app.hushpod.api.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import app.hushpod.api.db.model.LocalFileModel
import app.hushpod.api.db.model.LocalShowModel
import app.hushpod.api.db.model.LocalShowSize
import app.hushpod.api.db.model.PodcastEpisodeBundle
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalAudioDao {
    @Query("SELECT * FROM localShow")
    fun observeShows(): Flow<List<LocalShowModel>>

    @Query("SELECT * FROM localShow")
    suspend fun allShows(): List<LocalShowModel>

    @Query("SELECT * FROM localShow WHERE origin = :origin")
    fun observeShow(origin: String): Flow<LocalShowModel?>

    @Query("SELECT * FROM localShow WHERE origin = :origin")
    suspend fun getShow(origin: String): LocalShowModel?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putShow(show: LocalShowModel)

    @Query("UPDATE localShow SET missing = :missing WHERE origin = :origin AND missing != :missing")
    suspend fun setMissing(origin: String, missing: Boolean)

    @Query("UPDATE localShow SET sortOrder = :order WHERE origin = :origin")
    suspend fun setOrder(origin: String, order: String)

    @Query(
        "UPDATE localShow SET treeUri = :treeUri, documentId = :documentId, folderPath = :folderPath, missing = 0 WHERE origin = :origin"
    )
    suspend fun setFolder(origin: String, treeUri: String, documentId: String, folderPath: String)

    @Query("UPDATE localShow SET kind = :kind WHERE origin = :origin")
    suspend fun setKind(origin: String, kind: String)

    /** Only these columns, so switching something here never undoes a folder check running at the same time. */
    @Query(
        """
        UPDATE localShow SET bleep = :bleep, readAlong = :readAlong, chargingOnly = :chargingOnly,
            allParts = :allParts, startedNow = :startedNow
        WHERE origin = :origin
        """
    )
    suspend fun setFiltering(
        origin: String,
        bleep: Boolean,
        readAlong: Boolean,
        chargingOnly: Boolean,
        allParts: Boolean,
        startedNow: Boolean
    )

    @Query("SELECT origin FROM localShow WHERE bleep = 1")
    fun observeBleepedOrigins(): Flow<List<String>>

    @Query("SELECT origin FROM localShow WHERE bleep = 1")
    suspend fun bleepedOrigins(): List<String>

    @Query("SELECT size FROM localFile WHERE episodeId = :episodeId")
    suspend fun sizeOf(episodeId: String): Long?

    @Query("SELECT * FROM localFile WHERE origin = :origin")
    suspend fun getFiles(origin: String): List<LocalFileModel>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFiles(files: List<LocalFileModel>)

    @Query("SELECT COUNT(*) AS files, COALESCE(SUM(size), 0) AS bytes FROM localFile WHERE origin = :origin")
    fun observeSize(origin: String): Flow<LocalShowSize>

    @Query("SELECT path FROM localFile WHERE episodeId = :episodeId")
    fun observePath(episodeId: String): Flow<String?>

    /** The show's files in play order. */
    @Transaction
    @Query("SELECT * FROM podcastEpisode WHERE origin = :origin ORDER BY pubDate ASC")
    suspend fun partsInOrder(origin: String): List<PodcastEpisodeBundle>

    @Transaction
    @Query("SELECT * FROM podcastEpisode WHERE origin = :origin ORDER BY pubDate ASC")
    fun observePartsInOrder(origin: String): Flow<List<PodcastEpisodeBundle>>

    /** Files of [origins] finished since [sinceSec]: "One part a day" stations stop there. */
    @Transaction
    @Query(
        """
        SELECT e.* FROM podcastEpisode e
        INNER JOIN podcastEpisodePlayState ps ON ps.episodeId = e.id
        WHERE e.origin IN (:origins) AND ps.played = 1 AND ps.state > 0 AND ps.lastUpdate >= :sinceSec
        LIMIT 200
        """
    )
    suspend fun partsFinishedSince(origins: List<String>, sinceSec: Long): List<PodcastEpisodeBundle>

    /** To hear a finished show again from the start. */
    @Query("UPDATE podcastEpisodePlayState SET played = 0, state = 0 WHERE episodeId IN (SELECT id FROM podcastEpisode WHERE origin = :origin)")
    suspend fun markAllUnplayed(origin: String)

    @Query("UPDATE podcast SET title = :title WHERE origin = :origin")
    suspend fun setTitle(origin: String, title: String)

    @Query("UPDATE podcastEpisode SET podcastTitle = :title WHERE origin = :origin")
    suspend fun setTitleOnFiles(origin: String, title: String)

    // ---- When a show is removed ----

    @Query("DELETE FROM playbackQueue WHERE episodeId IN (SELECT id FROM podcastEpisode WHERE origin = :origin)")
    suspend fun forgetInQueue(origin: String)

    @Query("DELETE FROM listItem WHERE contentId = :origin OR contentId IN (SELECT id FROM podcastEpisode WHERE origin = :origin)")
    suspend fun forgetInPlaylists(origin: String)

    @Query("DELETE FROM station_show WHERE origin = :origin")
    suspend fun forgetInStations(origin: String)
}
