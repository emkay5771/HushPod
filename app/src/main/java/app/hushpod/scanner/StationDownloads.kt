package app.hushpod.scanner

/** An episode a station has coming up. */
data class ComingUp(
    val id: String,
    val seconds: Int,
    /** The file's real size once it's saved, a guess from its length before that. */
    val bytes: Long,
    val saved: Boolean,
    /** Downloaded by the user, a show or Up Next, so it doesn't count toward the stations' limit. */
    val notOurs: Boolean = false
)

data class StationWish(val stationId: String, val hours: Int, val next: List<ComingUp>)

enum class StoppedBy { NOTHING, LIMIT, PHONE_FULL }

data class StationShare(val episodes: List<ComingUp>, val stoppedBy: StoppedBy) {
    val seconds: Int get() = episodes.sumOf { it.seconds }
    val bytes: Long get() = episodes.sumOf { it.bytes }
}

/** A download a station made, for deciding what to remove. */
data class StationSaved(
    val id: String,
    val bytes: Long,
    /** When it was finished, or null if it hasn't been. */
    val playedAtMs: Long?,
    val wantedAtMs: Long,
    /** Playing, half heard, in Up Next or in a playlist. */
    val inUse: Boolean = false,
    /** Still downloading for a station that was deleted or no longer keeps episodes ready. */
    val pointless: Boolean = false
)

/** How much stations download ahead, and what they remove again. No Android here, so it's easy to test. */
object StationDownloads {
    const val MAX_EPISODES = 20
    const val DEFAULT_LIMIT_GB = 3
    const val NO_LIMIT = 0
    val LIMITS_GB = listOf(1, 3, 5, NO_LIMIT)
    const val GB = 1_000_000_000L

    /** Stations leave at least this much of the phone free. */
    const val KEEP_FREE_BYTES = 2 * GB

    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val PLAYED_FOR_MS = DAY_MS
    private const val UNWANTED_FOR_MS = 3 * DAY_MS

    /** 128 kbps, what most podcasts use. */
    private const val BYTES_PER_SECOND = 16_000L
    private const val USUAL_LENGTH_SECONDS = 45 * 60

    fun lengthOrGuess(seconds: Int): Int = if (seconds > 0) seconds else USUAL_LENGTH_SECONDS

    fun guessBytes(seconds: Int): Long = lengthOrGuess(seconds) * BYTES_PER_SECOND

    /** About how many hours fit, for people who don't think in gigabytes. */
    fun hoursIn(bytes: Long): Int = (bytes / (BYTES_PER_SECOND * 3600)).toInt().let { if (it >= 20) it / 5 * 5 else it }

    fun limitBytes(gb: Int): Long? = if (gb == NO_LIMIT) null else gb * GB

    /** Heard a bit of it in the last three days. */
    fun isRecent(playedMs: Long, nowMs: Long): Boolean = playedMs >= nowMs - UNWANTED_FOR_MS

    /**
     * Every station gets its next episode before any gets a second. A station is done once its hours are filled,
     * so the next one always downloads, however long it is.
     *
     * Leftovers don't count here: they make room when it's needed, see [toRemove].
     *
     * @param inUse station downloads that stay whatever happens, and their size.
     */
    fun share(
        wishes: List<StationWish>,
        limitBytes: Long?,
        freeBytes: Long,
        inUse: Map<String, Long> = emptyMap()
    ): Map<String, StationShare> {
        val picked = wishes.associate { it.stationId to ArrayList<ComingUp>() }
        val stopped = HashMap<String, StoppedBy>()
        val counted = HashSet<String>()
        var used = inUse.values.sum()
        var toDownload = 0L
        for (round in 0 until MAX_EPISODES) {
            for (wish in wishes) {
                if (wish.stationId in stopped) continue
                val mine = picked.getValue(wish.stationId)
                val episode = wish.next.getOrNull(round)
                if (episode == null || mine.sumOf { it.seconds } >= wish.hours * 3600) {
                    stopped[wish.stationId] = StoppedBy.NOTHING
                    continue
                }
                if (episode.id !in counted) {
                    val size = if (episode.notOurs || episode.id in inUse) 0L else episode.bytes
                    val download = if (episode.saved) 0L else episode.bytes
                    if (download > 0L && toDownload + download > freeBytes - KEEP_FREE_BYTES) {
                        stopped[wish.stationId] = StoppedBy.PHONE_FULL
                        continue
                    }
                    if (limitBytes != null && size > 0L && used + size > limitBytes) {
                        stopped[wish.stationId] = StoppedBy.LIMIT
                        continue
                    }
                    counted += episode.id
                    used += size
                    toDownload += download
                }
                mine += episode
            }
        }
        return picked.mapValues { (id, episodes) -> StationShare(episodes, stopped[id] ?: StoppedBy.NOTHING) }
    }

    /**
     * Played for a day, or no longer coming up for three. A download still running for a station that's gone stops right
     * away: it would use data and cloud hours for nothing. When there's no room for what's coming up, the rest goes right
     * away, finished episodes first.
     *
     * @param newBytes what is about to be downloaded.
     */
    fun toRemove(
        saved: List<StationSaved>,
        wanted: Set<String>,
        limitBytes: Long?,
        nowMs: Long,
        newBytes: Long = 0L
    ): Set<String> {
        val free = saved.filter { !it.inUse && (it.id !in wanted || it.playedAtMs != null) }
        val old = free.filter { download ->
            val finished = download.playedAtMs
            when {
                download.pointless -> true
                finished != null -> finished < nowMs - PLAYED_FOR_MS
                else -> download.wantedAtMs < nowMs - UNWANTED_FOR_MS
            }
        }
        val remove = old.mapTo(LinkedHashSet()) { it.id }
        if (limitBytes != null) {
            var used = newBytes + saved.filter { it.id !in remove }.sumOf { it.bytes }
            val next = (free - old.toSet()).sortedWith(
                compareBy({ it.playedAtMs == null }, { it.playedAtMs ?: it.wantedAtMs })
            )
            for (download in next) {
                if (used <= limitBytes) break
                remove += download.id
                used -= download.bytes
            }
        }
        return remove
    }
}
