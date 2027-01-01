package app.hushpod.api.db.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.util.UUID

enum class StationScope(val dbValue: String) {
    SELECTED_SHOWS("SELECTED_SHOWS"),
    ALL_SHOWS("ALL_SHOWS");

    companion object {
        fun fromDb(raw: String?): StationScope =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: SELECTED_SHOWS
    }
}

enum class StationMode(val dbValue: String, val label: String, val description: String) {
    MY_ORDER("MY_ORDER", "My order", "Follows your show order from top to bottom"),
    NEWEST_FIRST("NEWEST_FIRST", "Newest first", "Plays the latest unplayed drop across shows"),
    SHORTEST_FIRST("SHORTEST_FIRST", "Shortest first", "Starts with the quickest listens first"),
    CATCH_UP("CATCH_UP", "Catch up", "Today's news first, then your backlog from oldest to newest");

    companion object {
        fun fromDb(raw: String?): StationMode =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: MY_ORDER
    }
}

enum class StationDurationFilter(val dbValue: String, val label: String) {
    ANY("ANY", "Any length"),
    UNDER_20M("UNDER_20M", "Under 20m"),
    TWENTY_TO_45M("20_TO_45M", "20–45m"),
    OVER_45M("OVER_45M", "Over 45m");

    fun matches(durationSec: Int): Boolean = when (this) {
        ANY -> true
        UNDER_20M -> durationSec in 1 until (20 * 60)
        TWENTY_TO_45M -> durationSec in (20 * 60)..(45 * 60)
        OVER_45M -> durationSec > (45 * 60)
    }

    companion object {
        fun fromDb(raw: String?): StationDurationFilter =
            entries.firstOrNull {
                it.dbValue.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: ANY
    }
}

enum class StationRecencyFilter(val dbValue: String, val label: String) {
    ANYTIME("ANYTIME", "Anytime"),
    TODAY("TODAY", "Today"),
    LAST_24H("LAST_24H", "Last 24h"),
    PAST_WEEK("PAST_WEEK", "Past week"),
    PAST_MONTH("PAST_MONTH", "Past month");

    companion object {
        fun fromDb(raw: String?): StationRecencyFilter =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: ANYTIME
    }
}

enum class StationFallback(val dbValue: String, val label: String) {
    KEEP_PLAYING("KEEP_PLAYING", "Keep playing"),
    ROLLOVER_STATION("ROLLOVER_STATION", "Another station"),
    RETURN_TO_UP_NEXT("RETURN_TO_UP_NEXT", "My Up Next"),
    STOP("STOP", "Stop playing");

    companion object {
        fun fromDb(raw: String?): StationFallback =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: KEEP_PLAYING
    }
}

enum class ShowOrderingOverride(val dbValue: String, val label: String) {
    AUTO("AUTO", "Automatic"),
    NEWEST_FIRST("NEWEST_FIRST", "Newest first"),
    OLDEST_FIRST("OLDEST_FIRST", "Oldest first");

    companion object {
        fun fromDb(raw: String?): ShowOrderingOverride =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

enum class SerializedPacing(val dbValue: String, val label: String) {
    ONE_PER_CYCLE("ONE_PER_CYCLE", "1 ep / day"),
    CONTINUOUS("CONTINUOUS", "All in order");

    companion object {
        fun fromDb(raw: String?): SerializedPacing =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: ONE_PER_CYCLE
    }
}

enum class PodcastShowTypeOverride(val dbValue: String, val label: String) {
    AUTO("AUTO", "Automatic"),
    NEWS("NEWS", "Latest episode only"),
    SERIAL("SERIAL", "In order from the start"),
    EPISODIC("EPISODIC", "Any order");

    companion object {
        fun fromDb(raw: String?): PodcastShowTypeOverride =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

/** What a station does with an episode that isn't filtered yet. */
enum class StationWait { SAME_AS_APP, PLAY, WAIT }

@Entity(
    tableName = "station",
    indices = [
        Index(value = ["sort_order"]),
        Index(value = ["source_folder_id"])
    ]
)
data class StationModel(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "icon_id")
    val iconId: String = "Coffee",
    @ColumnInfo(name = "accent_color")
    val accentColor: String = "#D0BCFF",
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "scope")
    val scope: String = StationScope.SELECTED_SHOWS.dbValue,
    @ColumnInfo(name = "mode")
    val mode: String = StationMode.MY_ORDER.dbValue,
    @ColumnInfo(name = "duration_filter")
    val durationFilter: String = StationDurationFilter.ANY.dbValue,
    @ColumnInfo(name = "recency_filter")
    val recencyFilter: String = StationRecencyFilter.ANYTIME.dbValue,
    @ColumnInfo(name = "day_start_hour", defaultValue = "0")
    val dayStartHour: Int = 0,
    @ColumnInfo(name = "downloaded_only", defaultValue = "0")
    val downloadedOnly: Boolean = false,
    /**
     * "Download ahead", in hours. Null is Off and [NEXT_EPISODE] is only the next episode, while the station plays.
     * It used to be a number of episodes, hence the name.
     */
    @ColumnInfo(name = "keep_offline_count")
    val keepOfflineCount: Int? = DEFAULT_HOURS_AHEAD,
    @ColumnInfo(name = "fallback")
    val fallback: String = StationFallback.KEEP_PLAYING.dbValue,
    @ColumnInfo(name = "rollover_station_id")
    val rolloverStationId: String? = null,
    @ColumnInfo(name = "filter_level")
    val filterLevel: String? = null,
    @ColumnInfo(name = "filter_explicit")
    val filterExplicit: Boolean? = null,
    @ColumnInfo(name = "filter_religious")
    val filterReligious: Boolean? = null,
    @ColumnInfo(name = "ad_policy")
    val adPolicy: String? = null,
    @ColumnInfo(name = "speed")
    val speed: Float? = null,
    @ColumnInfo(name = "hold_until_clean", defaultValue = "0")
    val holdUntilClean: Boolean = false,
    /** Plays unfiltered episodes even when the app's own setting is to wait. See [wait]. */
    @ColumnInfo(name = "play_unfiltered", defaultValue = "0")
    val playUnfiltered: Boolean = false,
    @ColumnInfo(name = "source_folder_id")
    val sourceFolderId: String? = null,
    @ColumnInfo(name = "resume_episode_id")
    val resumeEpisodeId: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null
) {
    val scopeEnum: StationScope get() = StationScope.fromDb(scope)
    val modeEnum: StationMode get() = StationMode.fromDb(mode)
    val durationFilterEnum: StationDurationFilter get() = StationDurationFilter.fromDb(durationFilter)
    val recencyFilterEnum: StationRecencyFilter get() = StationRecencyFilter.fromDb(recencyFilter)
    val fallbackEnum: StationFallback get() = StationFallback.fromDb(fallback)

    val wait: StationWait
        get() = when {
            holdUntilClean -> StationWait.WAIT
            playUnfiltered -> StationWait.PLAY
            else -> StationWait.SAME_AS_APP
        }

    /** The next episode gets ready while this station plays. With hours chosen it's usually there already. */
    val getsNextReady: Boolean get() = keepOfflineCount != null

    companion object {
        const val DEFAULT_HOURS_AHEAD = 3
        const val NEXT_EPISODE = 0
    }
}

@Entity(
    tableName = "station_show",
    primaryKeys = ["station_id", "origin"],
    foreignKeys = [
        ForeignKey(
            entity = StationModel::class,
            parentColumns = ["id"],
            childColumns = ["station_id"],
            onDelete = CASCADE
        )
    ],
    indices = [
        Index(value = ["station_id"]),
        Index(value = ["origin"])
    ]
)
data class StationShowModel(
    @ColumnInfo(name = "station_id")
    val stationId: String,
    @ColumnInfo(name = "origin")
    val origin: String,
    @ColumnInfo(name = "priority_rank")
    val priorityRank: Int,
    @ColumnInfo(name = "ordering_override", defaultValue = "AUTO")
    val orderingOverride: String = ShowOrderingOverride.AUTO.dbValue,
    @ColumnInfo(name = "serialized_pacing", defaultValue = "ONE_PER_CYCLE")
    val serializedPacing: String = SerializedPacing.ONE_PER_CYCLE.dbValue
) {
    val orderingOverrideEnum: ShowOrderingOverride get() = ShowOrderingOverride.fromDb(orderingOverride)
    val serializedPacingEnum: SerializedPacing get() = SerializedPacing.fromDb(serializedPacing)
}

@Entity(
    tableName = "station_dismissal",
    primaryKeys = ["station_id", "episode_id"],
    foreignKeys = [
        ForeignKey(
            entity = StationModel::class,
            parentColumns = ["id"],
            childColumns = ["station_id"],
            onDelete = CASCADE
        )
    ],
    indices = [
        Index(value = ["station_id"]),
        Index(value = ["episode_id"])
    ]
)
data class StationDismissalModel(
    @ColumnInfo(name = "station_id")
    val stationId: String,
    @ColumnInfo(name = "episode_id")
    val episodeId: String,
    @ColumnInfo(name = "dismissed_at")
    val dismissedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "expires_daily", defaultValue = "0")
    val expiresDaily: Boolean = false
)

@Entity(
    tableName = "station_detour",
    foreignKeys = [
        ForeignKey(
            entity = StationModel::class,
            parentColumns = ["id"],
            childColumns = ["station_id"],
            onDelete = CASCADE
        )
    ],
    indices = [
        Index(value = ["station_id"]),
        Index(value = ["episode_id"])
    ]
)
data class StationDetourModel(
    @PrimaryKey
    @ColumnInfo(name = "detour_id")
    val detourId: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "station_id")
    val stationId: String,
    @ColumnInfo(name = "episode_id")
    val episodeId: String,
    @ColumnInfo(name = "position_order")
    val positionOrder: Int,
    @ColumnInfo(name = "added_at")
    val addedAt: Long = System.currentTimeMillis()
)

data class StationWithDetails(
    @Embedded
    val station: StationModel,
    @Relation(
        parentColumn = "id",
        entityColumn = "station_id"
    )
    val shows: List<StationShowModel> = emptyList(),
    @Relation(
        parentColumn = "id",
        entityColumn = "station_id"
    )
    val dismissals: List<StationDismissalModel> = emptyList(),
    @Relation(
        parentColumn = "id",
        entityColumn = "station_id"
    )
    val detours: List<StationDetourModel> = emptyList()
) {
    val orderedShows: List<StationShowModel>
        get() = shows.sortedBy { it.priorityRank }

    val orderedDetours: List<StationDetourModel>
        get() = detours.sortedWith(compareBy<StationDetourModel> { it.positionOrder }.thenBy { it.addedAt })
}
