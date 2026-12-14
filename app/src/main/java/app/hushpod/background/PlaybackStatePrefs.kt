package app.hushpod.background

import android.content.Context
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
    private const val KEY_ACTIVE_SOURCE = "active_source"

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

    fun saveLastPlayingEpisodeId(context: Context, episodeId: String?) {
        if (episodeId.isNullOrBlank()) return
        if (!isUpNextActive(context)) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_PLAYING_EPISODE_ID, episodeId)
            .apply()
    }

    fun loadLastPlayingEpisodeId(context: Context): String? {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_PLAYING_EPISODE_ID, null)
    }
}
