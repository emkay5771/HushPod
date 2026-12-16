package app.hushpod.scanner

import android.os.Bundle
import androidx.media3.common.MediaItem
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Process-wide "the playing station's lineup may have changed" signal.
 *
 * Station rows, shows, detours and dismissals are watched by the service through Room; this bus covers the
 * changes Room can't attribute to one station: an episode finished or was marked played anywhere, feeds
 * refreshed, a playlist was edited. The service answers by rebuilding the lineup and replacing only the items
 * AFTER the current one, so the current episode never restarts or rewinds.
 */
object LineupRefreshBus {
    private val _events = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<Unit> = _events.asSharedFlow()

    /** Bumped by every [invalidate], so a screen that wasn't listening can tell its cached lineups are stale. */
    @Volatile
    var version: Long = 0L
        private set

    fun invalidate() {
        version++
        _events.tryEmit(Unit)
    }
}

/**
 * Everything needed to put a skipped episode back exactly where it was: same item, same position,
 * same play/pause state. Lives in the service; the UI only holds [id].
 */
internal data class SkipUndoToken(
    val id: String,
    val episodeId: String,
    val title: String,
    val sourceRaw: String,
    val stationId: String?,
    val isPlaylist: Boolean,
    val mediaItem: MediaItem,
    val positionMs: Long,
    val wasPlaying: Boolean,
    /** Marked played rather than skipped: Undo also makes it unplayed again. */
    val markedPlayed: Boolean = false,
    /** Where it sat in Up Next before "Mark played" took it out, to put it back on Undo. */
    val upNextIndex: Int? = null,
    /** (playlist id, position) of the auto-remove playlists "Mark played" took it out of. */
    val autoRemoveSpots: List<Pair<Int, Int>> = emptyList()
)

/** What the UI gets back from a skip: enough to show "Skipped until tomorrow · Undo" and to undo it. */
data class SkipResult(
    val tokenId: String,
    val episodeId: String,
    val title: String,
    val stationId: String?,
    val isPlaylist: Boolean,
    /** The station's "Day starts at" hour, when the skip ends ([SkipReturn]); null for a playlist. */
    val dayStartHour: Int? = null
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_TOKEN, tokenId)
        putString(KEY_EPISODE, episodeId)
        putString(KEY_TITLE, title)
        putString(KEY_STATION, stationId)
        putBoolean(KEY_IS_PLAYLIST, isPlaylist)
        dayStartHour?.let { putInt(KEY_DAY_START_HOUR, it) }
    }

    companion object {
        private const val KEY_TOKEN = "skip_token"
        private const val KEY_EPISODE = "skip_episode"
        private const val KEY_TITLE = "skip_title"
        private const val KEY_STATION = "skip_station"
        private const val KEY_IS_PLAYLIST = "skip_is_playlist"
        private const val KEY_DAY_START_HOUR = "skip_day_start_hour"

        fun fromBundle(b: Bundle?): SkipResult? {
            val token = b?.getString(KEY_TOKEN) ?: return null
            return SkipResult(
                tokenId = token,
                episodeId = b.getString(KEY_EPISODE).orEmpty(),
                title = b.getString(KEY_TITLE).orEmpty(),
                stationId = b.getString(KEY_STATION),
                isPlaylist = b.getBoolean(KEY_IS_PLAYLIST, false),
                dayStartHour = if (b.containsKey(KEY_DAY_START_HOUR)) b.getInt(KEY_DAY_START_HOUR) else null
            )
        }
    }
}
