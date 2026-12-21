package app.hushpod.api.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import app.hushpod.api.db.model.StationDetourModel
import app.hushpod.api.db.model.StationDismissalModel
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.db.model.StationWithDetails
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Dao
interface StationDao {

    @Transaction
    @Query("SELECT * FROM station WHERE deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC")
    fun observeActiveStations(): Flow<List<StationWithDetails>>

    @Transaction
    @Query("SELECT * FROM station WHERE deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC")
    suspend fun getActiveStationsSync(): List<StationWithDetails>

    @Transaction
    @Query("SELECT * FROM station WHERE id = :stationId AND deleted_at IS NULL LIMIT 1")
    fun observeStation(stationId: String): Flow<StationWithDetails?>

    @Transaction
    @Query("SELECT * FROM station WHERE id = :stationId AND deleted_at IS NULL LIMIT 1")
    suspend fun getStationSync(stationId: String): StationWithDetails?

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM station WHERE deleted_at IS NULL")
    suspend fun nextSortOrder(): Int

    @Upsert
    suspend fun upsertStation(station: StationModel)

    @Update
    suspend fun updateStation(station: StationModel)

    @Query("DELETE FROM station WHERE id = :stationId")
    suspend fun hardDeleteStation(stationId: String)

    @Query("UPDATE station SET rollover_station_id = NULL, updated_at = :now WHERE rollover_station_id = :deletedStationId")
    suspend fun clearRolloverReferencesTo(deletedStationId: String, now: Long = System.currentTimeMillis())

    /**
     * Active stations whose "When fresh episodes finish" is "Another station" pointing at [stationId]
     * (the stations a delete of [stationId] would switch to Stop). Query it before confirming a delete.
     */
    @Query(
        "SELECT * FROM station WHERE rollover_station_id = :stationId AND id != :stationId " +
            "AND UPPER(TRIM(fallback)) = 'ROLLOVER_STATION' AND deleted_at IS NULL " +
            "ORDER BY sort_order ASC, created_at ASC"
    )
    suspend fun getRolloverDependants(stationId: String): List<StationModel>

    /** Dependants of a deleted rollover target fall back to Stop ("STOP") instead of nothing. */
    @Query(
        "UPDATE station SET fallback = 'STOP', rollover_station_id = NULL, updated_at = :now " +
            "WHERE rollover_station_id = :deletedStationId AND UPPER(TRIM(fallback)) = 'ROLLOVER_STATION'"
    )
    suspend fun stopRolloverDependantsOf(deletedStationId: String, now: Long = System.currentTimeMillis())

    @Transaction
    suspend fun deleteStationAndCleanup(stationId: String, now: Long = System.currentTimeMillis()) {
        // "Another station" with no target silently stopped and blocked Save in its editor: switch to Stop.
        stopRolloverDependantsOf(stationId, now)
        clearRolloverReferencesTo(stationId, now)
        hardDeleteStation(stationId)
    }

    @Query("DELETE FROM station_show WHERE station_id = :stationId")
    suspend fun clearShowsForStation(stationId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStationShows(shows: List<StationShowModel>)

    @Transaction
    suspend fun saveStationWithShows(
        station: StationModel,
        shows: List<StationShowModel>,
        now: Long = System.currentTimeMillis()
    ) {
        upsertStation(station.copy(updatedAt = now))
        clearShowsForStation(station.id)
        if (shows.isNotEmpty()) {
            insertStationShows(
                shows.mapIndexed { idx, s ->
                    s.copy(stationId = station.id, priorityRank = idx)
                }
            )
        }
    }

    @Query("UPDATE station SET sort_order = :sortOrder, updated_at = :now WHERE id = :stationId")
    suspend fun updateSortOrder(stationId: String, sortOrder: Int, now: Long = System.currentTimeMillis())

    @Transaction
    suspend fun reorderStations(orderedIds: List<String>, now: Long = System.currentTimeMillis()) {
        orderedIds.forEachIndexed { idx, id ->
            updateSortOrder(id, idx, now)
        }
    }

    @Query("UPDATE station SET resume_episode_id = :episodeId, updated_at = :now WHERE id = :stationId AND resume_episode_id IS NOT :episodeId")
    suspend fun setResumeEpisodeId(
        stationId: String,
        episodeId: String?,
        now: Long = System.currentTimeMillis()
    )

    // ---- Dismissals ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDismissal(dismissal: StationDismissalModel)

    @Query("DELETE FROM station_dismissal WHERE station_id = :stationId AND episode_id = :episodeId")
    suspend fun removeDismissal(stationId: String, episodeId: String)

    @Query("DELETE FROM station_dismissal WHERE station_id = :stationId AND expires_daily = 1 AND dismissed_at < :cutoffEpochMs")
    suspend fun pruneExpiredDismissals(stationId: String, cutoffEpochMs: Long)

    @Query("SELECT * FROM station_dismissal WHERE station_id = :stationId ORDER BY dismissed_at DESC")
    suspend fun getDismissalsSync(stationId: String): List<StationDismissalModel>

    // ---- Detours ("Play next in [Station]") ----

    @Query("SELECT * FROM station_detour WHERE station_id = :stationId ORDER BY position_order ASC, added_at ASC")
    suspend fun getDetoursSync(stationId: String): List<StationDetourModel>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDetours(detours: List<StationDetourModel>)

    @Query("DELETE FROM station_detour WHERE station_id = :stationId")
    suspend fun clearDetoursForStation(stationId: String)

    @Query("DELETE FROM station_detour WHERE station_id = :stationId AND episode_id = :episodeId")
    suspend fun removeDetourEpisode(stationId: String, episodeId: String)

    @Transaction
    suspend fun playNextDetour(
        stationId: String,
        episodeId: String,
        now: Long = System.currentTimeMillis()
    ) {
        val existing = getDetoursSync(stationId).filterNot { it.episodeId == episodeId }
        val prepended = listOf(
            StationDetourModel(
                detourId = UUID.randomUUID().toString(),
                stationId = stationId,
                episodeId = episodeId,
                positionOrder = 0,
                addedAt = now
            )
        ) + existing.mapIndexed { index, item -> item.copy(positionOrder = index + 1) }
        clearDetoursForStation(stationId)
        insertDetours(prepended)
    }

    @Transaction
    suspend fun replaceDetours(
        stationId: String,
        episodeIds: List<String>,
        now: Long = System.currentTimeMillis()
    ) {
        val existingByEpisode = getDetoursSync(stationId).associateBy { it.episodeId }
        clearDetoursForStation(stationId)
        val rows = episodeIds.distinct().mapIndexed { index, epId ->
            val prev = existingByEpisode[epId]
            StationDetourModel(
                detourId = prev?.detourId ?: UUID.randomUUID().toString(),
                stationId = stationId,
                episodeId = epId,
                positionOrder = index,
                addedAt = prev?.addedAt ?: (now + index)
            )
        }
        if (rows.isNotEmpty()) {
            insertDetours(rows)
        }
    }

    // ---- One-way Folder -> Station sync ----

    @Transaction
    @Query("SELECT * FROM station WHERE source_folder_id = :folderId AND deleted_at IS NULL")
    suspend fun getStationsBySourceFolder(folderId: String): List<StationWithDetails>

    @Query("UPDATE station SET source_folder_id = NULL, updated_at = :now WHERE source_folder_id = :folderId")
    suspend fun unlinkAllForDeletedFolder(folderId: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE station SET source_folder_id = NULL, updated_at = :now WHERE id = :stationId")
    suspend fun unlinkSourceFolder(stationId: String, now: Long = System.currentTimeMillis())

    @Transaction
    suspend fun syncFolderShowsOneWay(
        folderId: String,
        orderedOrigins: List<String>,
        now: Long = System.currentTimeMillis()
    ) {
        val linkedStations = getStationsBySourceFolder(folderId)
        for (details in linkedStations) {
            val prevByOrigin = details.shows.associateBy { it.origin }
            val nextShows = orderedOrigins.distinct().mapIndexed { idx, origin ->
                val prev = prevByOrigin[origin]
                StationShowModel(
                    stationId = details.station.id,
                    origin = origin,
                    priorityRank = idx,
                    orderingOverride = prev?.orderingOverride ?: "AUTO",
                    serializedPacing = prev?.serializedPacing ?: "ONE_PER_CYCLE"
                )
            }
            clearShowsForStation(details.station.id)
            if (nextShows.isNotEmpty()) {
                insertStationShows(nextShows)
            }
            updateStation(details.station.copy(updatedAt = now))
        }
    }

    // ---- Global completion cleanup ----

    @Query("DELETE FROM station_detour WHERE episode_id = :episodeId")
    suspend fun deleteDetoursForCompletedEpisode(episodeId: String)

    @Query("UPDATE station SET resume_episode_id = NULL, updated_at = :now WHERE resume_episode_id = :episodeId")
    suspend fun clearResumeForCompletedEpisode(episodeId: String, now: Long = System.currentTimeMillis())

    @Transaction
    suspend fun onEpisodeCompletedGlobally(episodeId: String, now: Long = System.currentTimeMillis()) {
        deleteDetoursForCompletedEpisode(episodeId)
        clearResumeForCompletedEpisode(episodeId, now)
    }
}
