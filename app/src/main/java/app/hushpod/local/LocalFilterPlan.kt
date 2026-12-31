package app.hushpod.local

/** How far one file's words are. */
enum class PartFilter {
    NOT_YET,
    RUNNING,
    DONE,
    FAILED,

    /** The listener cancelled it from the notification. */
    STOPPED
}

/** One file of a folder show, as far as filtering goes. */
data class FilterPart(
    val id: String,
    val number: Int,
    val played: Boolean,
    val filter: PartFilter
)

/** A show whose words are wanted. */
data class FilterShow(
    val origin: String,
    val parts: List<FilterPart>,
    /** The part being played, or the one Continue would play. */
    val currentId: String?,
    val allParts: Boolean,
    /** Only while the phone is charging. */
    val waits: Boolean
)

/** What to give the phone now, first one first. */
data class FilterJobs(val origin: String, val ids: List<String>, val chargingOnly: Boolean)

/** A file that's in WorkManager's queue already. [after] is the file it waits for, if it was queued as a later one. */
data class QueuedPart(val chargingOnly: Boolean, val after: String?)

/** What a book's card says. */
sealed interface BookFilterState {
    data class Downloading(val megabytes: Int) : BookFilterState
    data object WaitingForWifi : BookFilterState
    data object FilesMissing : BookFilterState
    data object WaitingForCharger : BookFilterState
    data class Working(val part: Int, val percent: Int) : BookFilterState
    data object NextReady : BookFilterState
    data object AllReady : BookFilterState
    data class Failed(val part: Int, val id: String) : BookFilterState
    data object Stopped : BookFilterState

    /** The phone does one file at a time, and it's another show's turn. */
    data object OtherShow : BookFilterState
}

/** Which parts are filtered, and in what order. Decides only; [LocalFilter] does it. */
object LocalFilterPlan {
    /** More than one, so the next starts by itself when the app isn't running. */
    private const val AT_ONCE = 2

    /**
     * The parts to filter, in the order they'll be heard: from the current one on, and then the ones before it. Not
     * every part unless that was asked for: a whole book takes hours of the phone's battery.
     */
    fun wanted(show: FilterShow): List<FilterPart> {
        val from = show.parts.indexOfFirst { it.id == show.currentId }.coerceAtLeast(0)
        val ahead = show.parts.drop(from)
        if (show.allParts) return ahead + show.parts.take(from)
        return ahead.filterIndexed { i, part -> i == 0 || !part.played }.take(2)
    }

    fun remaining(show: FilterShow): List<FilterPart> =
        wanted(show).filter { it.filter == PartFilter.NOT_YET || it.filter == PartFilter.RUNNING }

    /**
     * Whether a queued file can stay as it is. The part being played goes first: when the listener moves back to an
     * earlier one, the later one makes way.
     */
    fun stays(id: String, jobs: FilterJobs, queued: QueuedPart): Boolean {
        if (queued.chargingOnly != jobs.chargingOnly) return false
        val before = jobs.ids.getOrNull(jobs.ids.indexOf(id) - 1)
        return if (before == null) queued.after !in jobs.ids else queued.after == before
    }

    /**
     * @param shows most urgent first.
     * @return null when there's nothing to do. A show that waits for the charger is passed over for one that doesn't,
     * and is queued only when it's the only one left: Android starts it once the phone is charging.
     */
    fun jobs(shows: List<FilterShow>, charging: Boolean): FilterJobs? {
        val open = shows.filter { remaining(it).isNotEmpty() }
        val show = open.firstOrNull { charging || !it.waits } ?: open.firstOrNull() ?: return null
        return FilterJobs(show.origin, remaining(show).take(AT_ONCE).map { it.id }, show.waits)
    }

    /**
     * @param files null when the filter files are there, else what's happening with them.
     * @param otherShow the phone is on another show.
     */
    fun state(
        show: FilterShow,
        files: BookFilterState?,
        percent: Int,
        charging: Boolean,
        otherShow: Boolean
    ): BookFilterState {
        val wanted = wanted(show)
        val left = remaining(show)
        if (left.isNotEmpty() && files != null) return files
        val current = wanted.firstOrNull()
        if (current?.filter == PartFilter.FAILED) return BookFilterState.Failed(current.number, current.id)
        show.parts.firstOrNull { it.filter == PartFilter.RUNNING }
            ?.let { return BookFilterState.Working(it.number, percent) }
        val next = left.firstOrNull()
        if (next == null) {
            wanted.firstOrNull { it.filter == PartFilter.FAILED }?.let { return BookFilterState.Failed(it.number, it.id) }
            return when {
                wanted.any { it.filter == PartFilter.STOPPED } -> BookFilterState.Stopped
                // Parts that were played before this was turned on are never filtered, and nobody waits for them.
                show.parts.all { it.filter == PartFilter.DONE || it.played } -> BookFilterState.AllReady
                else -> BookFilterState.NextReady
            }
        }
        return when {
            show.waits && !charging -> BookFilterState.WaitingForCharger
            otherShow -> BookFilterState.OtherShow
            else -> BookFilterState.Working(next.number, 0)
        }
    }

    /**
     * The worker's own percentage covers everything it does for a podcast; finding the words is from 5 to 59 of it.
     */
    fun percent(workerPercent: Int): Int = ((workerPercent - 5) * 100 / 54).coerceIn(0, 99)

    /** Whole minutes until filtering that has got to [filteredMs] reaches [positionMs], or null when there's no telling. */
    fun minutesUntil(positionMs: Long, filteredMs: Long, speed: Double?): Int? {
        if (speed == null || speed <= 0.0) return null
        val minutes = (positionMs - filteredMs).coerceAtLeast(0L) / speed / 60_000.0
        return if (minutes > 24 * 60) null else kotlin.math.ceil(minutes).toInt().coerceAtLeast(1)
    }
}
