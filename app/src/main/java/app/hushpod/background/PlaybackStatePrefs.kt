package app.hushpod.background

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface ActivePlaybackSource {
    val raw: String

    data object UpNext : ActivePlaybackSource {
        override val raw: String = PlaybackStatePrefs.SOURCE_UP_NEXT
    }

    data class Station(val stationId: String) : ActivePlaybackSource {
        override val raw: String = "${PlaybackStatePrefs.PREFIX_STATION}$stationId"
    }

    data class Playlist(val listId: Int) : ActivePlaybackSource {
        override val raw: String = "${PlaybackStatePrefs.PREFIX_LIST}$listId"
    }
}

object PlaybackStatePrefs {
    private const val PREFS_NAME = "hushcast_playback_state"
    private const val KEY_LAST_PLAYING_EPISODE_ID = "last_playing_episode_id"
    private const val KEY_PLAYED_EPISODE_ID = "played_episode_id"
    private const val KEY_PLAYED_AT = "played_at"
    private const val KEY_PICKED_UP_EPISODE_IDS = "picked_up_episode_ids"
    private const val KEY_BOOK_PLACE = "book_place"
    private const val KEY_ACTIVE_SOURCE = "active_source"
    private const val KEY_SCANNER_OFF_SOURCE = "scanner_off_source"
    private const val KEY_SCANNER_OFF_WAS_PLAYING = "scanner_off_was_playing"

    const val SOURCE_UP_NEXT = "upnext"
    const val PREFIX_STATION = "station:"
    const val PREFIX_LIST = "list:"

    private val _activeSourceFlow = MutableStateFlow(SOURCE_UP_NEXT)
    val activeSourceFlow: StateFlow<String> = _activeSourceFlow.asStateFlow()

    @Volatile
    private var initialized = false

    fun parseSource(raw: String?): ActivePlaybackSource {
        val trimmed = raw?.trim().orEmpty()
        return when {
            trimmed.startsWith(PREFIX_STATION) -> {
                val id = trimmed.removePrefix(PREFIX_STATION).trim()
                if (id.isNotEmpty()) ActivePlaybackSource.Station(id) else ActivePlaybackSource.UpNext
            }
            trimmed.startsWith(PREFIX_LIST) -> {
                val id = trimmed.removePrefix(PREFIX_LIST).trim().toIntOrNull()
                if (id != null) ActivePlaybackSource.Playlist(id) else ActivePlaybackSource.UpNext
            }
            else -> ActivePlaybackSource.UpNext
        }
    }

    fun stationSource(stationId: String): String = "$PREFIX_STATION$stationId"
    fun listSource(listId: Int): String = "$PREFIX_LIST$listId"

    fun isUpNextActive(context: Context): Boolean =
        parseSource(loadActiveSource(context)) is ActivePlaybackSource.UpNext

    fun loadActiveSource(context: Context): String {
        if (initialized) return _activeSourceFlow.value
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_SOURCE, SOURCE_UP_NEXT)
            ?.takeIf { it.isNotBlank() }
            ?: SOURCE_UP_NEXT
        val normalized = parseSource(raw).raw
        _activeSourceFlow.value = normalized
        initialized = true
        return normalized
    }

    fun loadParsedActiveSource(context: Context): ActivePlaybackSource =
        parseSource(loadActiveSource(context))

    fun saveActiveSource(context: Context, sourceRaw: String) {
        val normalized = parseSource(sourceRaw).raw
        initialized = true
        _activeSourceFlow.value = normalized
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE_SOURCE, normalized)
            .apply()
    }

    /**
     * The station/playlist that was on when the Scanner was last turned off (null when it was Up Next), and
     * whether it was playing, so "Undo" can tune back to it exactly. Written on every turn-off so an older
     * station never comes back.
     */
    fun saveScannerOffSource(context: Context, sourceRaw: String?, wasPlaying: Boolean = false) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                if (sourceRaw.isNullOrBlank()) {
                    remove(KEY_SCANNER_OFF_SOURCE)
                    remove(KEY_SCANNER_OFF_WAS_PLAYING)
                } else {
                    putString(KEY_SCANNER_OFF_SOURCE, sourceRaw)
                    putBoolean(KEY_SCANNER_OFF_WAS_PLAYING, wasPlaying)
                }
            }
    }

    /** Returns and forgets what [saveScannerOffSource] saved: the source and whether it was playing. */
    fun takeScannerOffSource(context: Context): Pair<String, Boolean>? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SCANNER_OFF_SOURCE, null)
        val wasPlaying = prefs.getBoolean(KEY_SCANNER_OFF_WAS_PLAYING, false)
        prefs.edit {
            remove(KEY_SCANNER_OFF_SOURCE)
            remove(KEY_SCANNER_OFF_WAS_PLAYING)
        }
        return raw?.let { it to wasPlaying }
    }

    fun saveLastPlayingEpisodeId(context: Context, episodeId: String?) {
        if (episodeId.isNullOrBlank()) return
        if (!isUpNextActive(context)) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_PLAYING_EPISODE_ID, episodeId)
            .apply()
    }

    /** Up Next opens with this episode the next time HushPod starts, or with the first in the list when it's null. */
    fun replaceLastPlayingEpisodeId(context: Context, episodeId: String?) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_LAST_PLAYING_EPISODE_ID, episodeId) }
    }

    fun loadLastPlayingEpisodeId(context: Context): String? {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_PLAYING_EPISODE_ID, null)
    }

    /**
     * The part of an audiobook (or other folder show) the listener is up to, so the book goes on when Up Next runs
     * out. Set by playing a part, not by a part that came up in Up Next: one queued out of order must not move the
     * book's place. Null when a podcast episode was played instead.
     */
    fun saveBookPlace(context: Context, episodeId: String?) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { if (episodeId == null) remove(KEY_BOOK_PLACE) else putString(KEY_BOOK_PLACE, episodeId) }
        _bookPlaceFlow.value = episodeId
    }

    fun loadBookPlace(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_BOOK_PLACE, null)
            .also { _bookPlaceFlow.value = it }

    private val _bookPlaceFlow = MutableStateFlow<String?>(null)
    val bookPlaceFlow: StateFlow<String?> = _bookPlaceFlow.asStateFlow()

    /** Remembers that [episodeId] was playing just now. */
    fun savePlayedAt(context: Context, episodeId: String, atMs: Long = System.currentTimeMillis()) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_PLAYED_EPISODE_ID, episodeId)
                putLong(KEY_PLAYED_AT, atMs)
            }
    }

    /** When [episodeId] was last playing on this phone, or 0 if something else has played since. */
    fun loadPlayedAt(context: Context, episodeId: String): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return if (prefs.getString(KEY_PLAYED_EPISODE_ID, null) == episodeId) prefs.getLong(KEY_PLAYED_AT, 0L) else 0L
    }

    /** When anything was last playing on this phone. */
    fun loadLastPlayedAt(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_PLAYED_AT, 0L)

    /**
     * Remembers that another device puts [episodeId] in the player and that it hasn't been played here yet.
     * Earlier ones are remembered as long as they're in [upNext]. False when this one already was.
     */
    @Synchronized
    fun addPickedUpEpisodeId(context: Context, episodeId: String, upNext: Collection<String>): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val before = prefs.getStringSet(KEY_PICKED_UP_EPISODE_IDS, null).orEmpty()
        prefs.edit { putStringSet(KEY_PICKED_UP_EPISODE_IDS, before.filter { it in upNext }.toSet() + episodeId) }
        return episodeId !in before
    }

    /** Whether [episodeId] is one from [addPickedUpEpisodeId]. Forgets it if so. */
    @Synchronized
    fun takePickedUpEpisodeId(context: Context, episodeId: String): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(KEY_PICKED_UP_EPISODE_IDS, null).orEmpty()
        if (episodeId !in ids) return false
        prefs.edit { putStringSet(KEY_PICKED_UP_EPISODE_IDS, ids - episodeId) }
        return true
    }
}
