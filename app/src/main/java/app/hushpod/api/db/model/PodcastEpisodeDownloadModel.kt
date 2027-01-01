package app.hushpod.api.db.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.PrimaryKey
import app.hushpod.R

enum class PodcastEpisodeDownloadState(
    val value: Int,
    val label: Int
) {
    NOT_DOWNLOADED(0, R.string.common_waiting),
    DOWNLOADING(1, R.string.common_downloading),
    DOWNLOADED(2, R.string.common_downloaded),
    FAILED(3, R.string.common_error)
}

/** What asked for a download. Stations only ever remove what they downloaded themselves. */
object DownloadStarter {
    const val YOU = ""

    /** Up Next, or an episode that started playing. */
    const val QUEUE = "queue"

    /** The show's own "download new episodes" setting. */
    const val SHOW = "show"

    /** An older episode, filtered again because the filtering got better. */
    const val AGAIN = "again"

    private const val STATION = "station:"

    fun station(id: String): String = STATION + id

    fun stationOr(id: String?, other: String): String = if (id == null) other else station(id)

    fun stationId(startedBy: String): String? =
        startedBy.takeIf { it.startsWith(STATION) }?.removePrefix(STATION)

    /** Nobody picked these, so they leave the last cloud hours alone. */
    fun isBackground(startedBy: String): Boolean =
        startedBy == SHOW || startedBy == AGAIN || stationId(startedBy) != null

    /** Whose download it is when [next] asks for one that [current] already has. */
    fun owner(current: String?, next: String): String = when {
        current == null || next == YOU -> next
        stationId(current) != null && next == SHOW -> SHOW
        else -> current
    }
}

@Entity(
    tableName = "podcastEpisodeDownload",
    foreignKeys = [ForeignKey(
        entity = PodcastEpisodeModel::class,
        parentColumns = arrayOf("id"),
        childColumns = arrayOf("episodeId"),
        onDelete = CASCADE
    )]
)
data class PodcastEpisodeDownloadModel(
    @PrimaryKey
    @ColumnInfo("episodeId")
    val episodeId: String,
    @ColumnInfo("state")
    val state: Int,
    @ColumnInfo("filename")
    val filename: String? = null,
    @ColumnInfo("progress")
    val progress: Long,
    @ColumnInfo("size")
    val size: Long,
    @ColumnInfo("timestamp")
    val timestamp: Long,
    /** See [DownloadStarter]. Empty for everything downloaded before this was kept. */
    @ColumnInfo("startedBy", defaultValue = "")
    val startedBy: String = DownloadStarter.YOU,
    /** When a station last had this episode coming up, in milliseconds. */
    @ColumnInfo("wantedAt", defaultValue = "0")
    val wantedAt: Long = 0L
) {
    fun parseState(): PodcastEpisodeDownloadState {
        return PodcastEpisodeDownloadState.entries.find { it.value == state }
            ?: PodcastEpisodeDownloadState.NOT_DOWNLOADED
    }
}