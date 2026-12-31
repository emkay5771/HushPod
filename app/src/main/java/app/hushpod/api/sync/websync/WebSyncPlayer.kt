package app.hushpod.api.sync.websync

import androidx.media3.common.MediaItem
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * The running player, for Web Sync. While Up Next is playing, the player's own list is the real one
 * and is saved over the database, so a change from another device has to go through here.
 */
interface WebSyncPlayer {
    /** The currently loaded episode id, if any. */
    suspend fun currentEpisodeId(): String? = null

    /** The episodes after the current one, or null when the player isn't playing from Up Next. */
    suspend fun upNextIds(): List<String>?

    /** Replaces the episodes after the current one, unless they no longer match [expected]. */
    suspend fun replaceUpNext(expected: List<String>, ids: List<String>, newItems: Map<String, MediaItem>): Boolean

    /** Moves the episode that's loaded but paused. False when it's playing: the phone is ahead then. */
    suspend fun moveIfPaused(episodeId: String, positionMs: Long): Boolean

    /** Playing, or about to: also while it waits for an episode to be filtered. */
    suspend fun isBusy(): Boolean

    /**
     * Swaps the paused episode [expected] for [next] at [positionMs]. [keep] makes [expected] again at the position
     * it's given, to go on top of Up Next, or is null when it's finished. Without a [next], Up Next moves on to its
     * first episode. Returns the position [expected] was at, or null, with nothing changed, when the player is
     * busy or has another episode by now.
     */
    suspend fun swapPaused(expected: String, next: MediaItem?, positionMs: Long, keep: ((positionMs: Long) -> MediaItem)?): Long?

    /** Fills an empty player, paused. False when it isn't empty. */
    suspend fun loadIfEmpty(items: List<MediaItem>, positionMs: Long): Boolean

    companion object {
        /** Something from another device has just been put in the player. */
        val pickedUp = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        /** Set while the playback service is running. */
        @Volatile
        var current: WebSyncPlayer? = null
    }
}
