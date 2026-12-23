package app.hushpod.api.db.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Star
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.hushpod.R
import java.util.UUID

enum class SystemLists(
    val id: Int,
    val label: Int,
    val icon: ImageVector,
    val onlyEpisodes: Boolean,
    val hideFromSaveToList: Boolean = false,
    val isSmartFilter: Boolean = false
) {
    FAVORITES(-2, R.string.system_lists_favorites_label, Icons.Rounded.Star, true, true, false),
    DOWNLOADS(-3, R.string.route_downloads, Icons.Rounded.Download, true, true, true),
    CONTINUE_PLAYING(-4, R.string.route_continue_playing, Icons.Rounded.Pause, true, true, true),
    NEW_EPISODES(-5, R.string.route_new_episodes, Icons.Rounded.NewReleases, true, true, true);
}

@Entity(
    tableName = "list",
    indices = [
        Index(value = ["sync_uuid"], unique = true)
    ]
)
data class ListModel(
    @PrimaryKey(true)
    @ColumnInfo("id")
    val id: Int = 0,
    @ColumnInfo("name")
    val name: String,
    @ColumnInfo("description")
    val description: String,
    @ColumnInfo("itemCount")
    val itemCount: Int = 0,
    @ColumnInfo("imageUrls")
    val imageUrls: String? = null, // separated by \n for simplicity
    @ColumnInfo("createdAt")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo("isSystemList")
    val isSystemList: Boolean = false,
    @ColumnInfo(name = "icon_id")
    val iconId: String? = null,
    @ColumnInfo(name = "accent_color")
    val accentColor: String? = null,
    @ColumnInfo(name = "show_on_scanner", defaultValue = "0")
    val showOnScanner: Boolean = false,
    @ColumnInfo(name = "remove_played", defaultValue = "0")
    val removePlayed: Boolean = false,
    @ColumnInfo(name = "resume_episode_id")
    val resumeEpisodeId: String? = null,
    @ColumnInfo(name = "sync_uuid", defaultValue = "")
    val syncUuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null
) {
    fun systemList(): SystemLists? {
        if(!isSystemList) return null
        return SystemLists.entries.firstOrNull { it.id == id }
    }

    fun getImageUrls(): List<String> {
        return imageUrls?.split("\n")?.filter { it.isNotBlank() }
            ?: listOf()
    }
}