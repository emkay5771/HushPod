package app.hushpod.ui.scanner

import android.content.Context
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.background.ActivePlaybackSource
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Takes [bundle] out of Up Next and returns how to put it back where it was, or null when it isn't in Up Next.
 * Works whether Up Next is what's playing (the player's list) or waiting (the saved queue), and Undo checks
 * again when it runs, because the listener may have tuned elsewhere in between.
 */
internal suspend fun removeFromUpNextWithUndo(
    context: Context,
    db: AppDatabase,
    playerVm: MediaPlayerViewModel,
    bundle: PodcastEpisodeBundle
): (suspend () -> Unit)? {
    val epId = bundle.episode.id
    val position: Int
    if (PlaybackStatePrefs.isUpNextActive(context)) {
        position = playerVm.queue.indexOf(epId)
        if (position < 0) return null
        playerVm.dequeue(epId)
    } else {
        val saved = withContext(Dispatchers.IO) { db.playbackQueue().getQueueSync().map { it.episodeId } }
        position = saved.indexOf(epId)
        if (position < 0) return null
        withContext(Dispatchers.IO) { db.playbackQueue().remove(epId) }
    }
    return {
        if (PlaybackStatePrefs.isUpNextActive(context)) {
            if (epId !in playerVm.queue) {
                // The MediaItem (a file check) is built only now, off the main thread.
                val mediaItem = withContext(Dispatchers.IO) {
                    bundle.createMediaItem(context, activeSource = ActivePlaybackSource.UpNext.raw)
                }
                playerVm.insertInQueue(position, mediaItem)
            }
        } else {
            withContext(Dispatchers.IO) {
                val now = db.playbackQueue().getQueueSync().map { it.episodeId }.toMutableList()
                if (epId !in now) {
                    now.add(position.coerceIn(0, now.size), epId)
                    db.playbackQueue().replaceQueue(now)
                }
            }
        }
    }
}
