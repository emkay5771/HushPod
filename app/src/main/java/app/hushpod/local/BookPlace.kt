package app.hushpod.local

import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeBundle

/** Where a book goes on once Up Next is empty. */
object BookPlace {
    /**
     * The next part to play: the first unplayed one from the listener's place on, leaving out the one playing and
     * the ones already in Up Next. Null when there's no place, the folder is missing, or the book is finished.
     */
    suspend fun next(
        db: AppDatabase,
        placeEpisodeId: String?,
        playingId: String?,
        queuedIds: Collection<String>
    ): PodcastEpisodeBundle? {
        if (!LocalAudio.isLocal(placeEpisodeId)) return null
        val origin = db.podcastEpisodes().getSyncNullable(placeEpisodeId!!)?.episode?.origin ?: return null
        if (db.localAudio().getShow(origin)?.missing != false) return null
        return next(db.localAudio().partsInOrder(origin), placeEpisodeId, playingId, queuedIds)
    }

    /**
     * Where Continue goes on: the part listened to last, or the first unplayed one after it when that one is done.
     * With nothing left after it, the first unplayed part there is. Null when everything is played.
     */
    fun resume(partsInOrder: List<PodcastEpisodeBundle>): PodcastEpisodeBundle? {
        val last = partsInOrder.withIndex()
            .filter { (_, p) -> p.playState?.let { it.played || it.state > 0 } == true }
            .maxWithOrNull(compareBy({ it.value.playState?.lastUpdate ?: 0L }, { it.index }))
            ?.index ?: 0
        return partsInOrder.drop(last).firstOrNull { it.playState?.played != true }
            ?: partsInOrder.firstOrNull { it.playState?.played != true }
    }

    fun next(
        partsInOrder: List<PodcastEpisodeBundle>,
        placeEpisodeId: String?,
        playingId: String?,
        queuedIds: Collection<String>
    ): PodcastEpisodeBundle? {
        val from = partsInOrder.indexOfFirst { it.episode.id == placeEpisodeId }
        if (from < 0) return null
        return partsInOrder.drop(from).firstOrNull {
            it.playState?.played != true && it.episode.id != playingId && it.episode.id !in queuedIds
        }
    }
}
