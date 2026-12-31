package app.hushpod.api.db.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** What a show made from a folder on the phone is. It decides the wording and the icon, not how it plays. */
enum class LocalKind(val dbValue: String) {
    AUDIOBOOK("audiobook"),
    AUDIO("audio");

    companion object {
        fun fromDb(raw: String?): LocalKind = entries.firstOrNull { it.dbValue == raw } ?: AUDIO
    }
}

/** How a folder's files are put in order. */
enum class LocalOrder(val dbValue: String) {
    /** The disc and track numbers saved in the files; by file name when they don't give a clear order. */
    TRACK("track"),
    NAME("name");

    companion object {
        fun fromDb(raw: String?): LocalOrder = entries.firstOrNull { it.dbValue == raw } ?: TRACK
    }
}

/**
 * A folder on the phone that is listed as a show. The show itself is an ordinary `podcast` row whose origin starts
 * with [app.hushpod.local.LocalAudio.ORIGIN_PREFIX]; everything only a folder has lives here.
 */
@Entity(
    tableName = "localShow",
    foreignKeys = [ForeignKey(
        entity = PodcastModel::class,
        parentColumns = ["origin"],
        childColumns = ["origin"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class LocalShowModel(
    @PrimaryKey
    @ColumnInfo("origin")
    val origin: String,
    @ColumnInfo("kind")
    val kind: String,
    @ColumnInfo("sortOrder")
    val sortOrder: String,
    /** The folder the listener picked: HushPod's read permission belongs to this address. */
    @ColumnInfo("treeUri")
    val treeUri: String,
    /** The show's own folder, which is the picked folder or one inside it. */
    @ColumnInfo("documentId")
    val documentId: String,
    /** The folder as people read it, e.g. "Audiobooks › Sherlock Holmes". */
    @ColumnInfo("folderPath")
    val folderPath: String,
    /** The folder couldn't be read the last time HushPod looked: moved, renamed, deleted, or on a card that's out. */
    @ColumnInfo("missing")
    val missing: Boolean = false,
    /** When it was added, in epoch seconds. Its files' dates are counted from here, so date order is play order. */
    @ColumnInfo("addedAt")
    val addedAt: Long,
    /** Words on the listener's list are bleeped in this show. */
    @ColumnInfo("bleep", defaultValue = "0")
    val bleep: Boolean = false,
    /** Its words are read out of the audio to follow along with (Plus), whether they're bleeped or not. */
    @ColumnInfo("readAlong", defaultValue = "0")
    val readAlong: Boolean = false,
    /** Filter this show only while the phone is charging. The setting for the whole app comes before it. */
    @ColumnInfo("chargingOnly", defaultValue = "0")
    val chargingOnly: Boolean = false,
    /** Filter every part, and not just the one being played and the next. */
    @ColumnInfo("allParts", defaultValue = "0")
    val allParts: Boolean = false,
    /** "Filter now" was chosen: this once, don't wait for the charger. */
    @ColumnInfo("startedNow", defaultValue = "0")
    val startedNow: Boolean = false
) {
    val wantsWords: Boolean get() = bleep || readAlong
    val kindEnum: LocalKind get() = LocalKind.fromDb(kind)
    val orderEnum: LocalOrder get() = LocalOrder.fromDb(sortOrder)
}

/** One file of a [LocalShowModel], next to its ordinary `podcastEpisode` row. */
@Entity(
    tableName = "localFile",
    foreignKeys = [ForeignKey(
        entity = PodcastEpisodeModel::class,
        parentColumns = ["id"],
        childColumns = ["episodeId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["origin"])]
)
data class LocalFileModel(
    @PrimaryKey
    @ColumnInfo("episodeId")
    val episodeId: String,
    @ColumnInfo("origin")
    val origin: String,
    /** Path inside the show's folder, e.g. "CD 1/03 The Speckled Band.mp3". */
    @ColumnInfo("path")
    val path: String,
    @ColumnInfo("size")
    val size: Long,
    /** Last modified, in epoch milliseconds; 0 when the phone doesn't say. */
    @ColumnInfo("modified")
    val modified: Long,
    @ColumnInfo("track")
    val track: Int? = null,
    @ColumnInfo("disc")
    val disc: Int? = null
)

/** A folder show's size, for its Info tab. */
data class LocalShowSize(
    val files: Int,
    val bytes: Long
)
