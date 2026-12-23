package app.hushpod.api.db.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.hushpod.api.db.model.ListModel
import app.hushpod.api.db.model.ListWithContains
import kotlinx.coroutines.flow.Flow

@Dao
interface ListDao {

    @Query("SELECT * FROM list WHERE isSystemList = 1 AND id = -2 AND deleted_at IS NULL")
    fun allSystem(): PagingSource<Int, ListModel>

    @Query("SELECT * FROM list WHERE isSystemList = 0 AND deleted_at IS NULL ORDER BY createdAt DESC")
    fun allNonSystem(): PagingSource<Int, ListModel>

    @Query("SELECT * FROM list WHERE deleted_at IS NULL ORDER BY isSystemList DESC, createdAt ASC")
    fun observeAllLists(): Flow<List<ListModel>>

    @Query("SELECT * FROM list WHERE deleted_at IS NULL ORDER BY isSystemList DESC, createdAt ASC")
    suspend fun getAllListsSync(): List<ListModel>

    @Query("SELECT * FROM list WHERE show_on_scanner = 1 AND deleted_at IS NULL ORDER BY isSystemList DESC, createdAt ASC")
    fun observeScannerLists(): Flow<List<ListModel>>

    @Query("SELECT * FROM list WHERE show_on_scanner = 1 AND deleted_at IS NULL ORDER BY isSystemList DESC, createdAt ASC")
    suspend fun getScannerListsSync(): List<ListModel>

    @Query(
        """
        SELECT 
            list.*, 
            EXISTS(
                SELECT 1 FROM listItem 
                WHERE listItem.listId = list.id AND listItem.contentId = :contentId
            ) AS contains 
        FROM list WHERE id NOT IN (-2, -3, -4, -5) AND deleted_at IS NULL
    """
    )
    fun allWithContains(contentId: String): PagingSource<Int, ListWithContains>

    @Query("SELECT * FROM list WHERE id = :id")
    fun get(id: Int): Flow<ListModel?>

    @Query("SELECT * FROM list WHERE id = :id LIMIT 1")
    suspend fun getSync(id: Int): ListModel?

    @Insert
    suspend fun create(list: ListModel): Long

    @Query(
        """
        INSERT OR IGNORE INTO list (
            id, name, description, itemCount, createdAt, isSystemList,
            show_on_scanner, remove_played, sync_uuid, updated_at
        ) VALUES (
            -2, 'FAVORITES', 'FAVORITES', 0, 0, 1,
            0, 0, 'system-list-favorites', :now
        )
        """
    )
    suspend fun createFavorites(now: Long = System.currentTimeMillis())

    @Query("UPDATE list SET name = :name, description = :description, updated_at = :updatedAt WHERE id = :id")
    suspend fun edit(
        id: Int,
        name: String,
        description: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE list
        SET name = :name,
            description = :description,
            icon_id = :iconId,
            accent_color = :accentColor,
            show_on_scanner = :showOnScanner,
            remove_played = CASE WHEN isSystemList = 1 THEN 0 ELSE :removePlayed END,
            updated_at = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun editFull(
        id: Int,
        name: String,
        description: String,
        iconId: String?,
        accentColor: String?,
        showOnScanner: Boolean,
        removePlayed: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE list SET show_on_scanner = :showOnScanner, updated_at = :updatedAt WHERE id = :id")
    suspend fun setShowOnScanner(
        id: Int,
        showOnScanner: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        INSERT OR IGNORE INTO list (
            id, name, description, itemCount, createdAt, isSystemList,
            icon_id, accent_color, show_on_scanner, remove_played, sync_uuid, updated_at
        ) VALUES (
            :id, :name, :name, 0, 0, 1,
            :iconId, :accentColor, :showOnScanner, 0, :syncUuid, :now
        )
        """
    )
    suspend fun insertSmartFilterIgnore(
        id: Int,
        name: String,
        iconId: String,
        accentColor: String,
        syncUuid: String,
        showOnScanner: Boolean,
        now: Long = System.currentTimeMillis()
    )

    @androidx.room.Transaction
    suspend fun setSmartFilterOnScanner(
        id: Int,
        name: String,
        iconId: String,
        accentColor: String,
        syncUuid: String,
        showOnScanner: Boolean,
        now: Long = System.currentTimeMillis()
    ) {
        insertSmartFilterIgnore(
            id = id,
            name = name,
            iconId = iconId,
            accentColor = accentColor,
            syncUuid = syncUuid,
            showOnScanner = showOnScanner,
            now = now
        )
        setShowOnScanner(id = id, showOnScanner = showOnScanner, updatedAt = now)
    }

    @Query("UPDATE list SET resume_episode_id = :episodeId WHERE id = :id AND resume_episode_id IS NOT :episodeId")
    suspend fun setResumeEpisodeId(
        id: Int,
        episodeId: String?
    )

    // Leaves updated_at alone: finishing an episode isn't new content, and the Scanner's "new" dot reads updated_at.
    @Query("UPDATE list SET resume_episode_id = NULL WHERE resume_episode_id = :episodeId")
    suspend fun clearResumeForCompletedEpisode(episodeId: String)

    @Update
    suspend fun update(list: ListModel)

    @Query("DELETE FROM list WHERE id = :id")
    suspend fun delete(id: Int)
}