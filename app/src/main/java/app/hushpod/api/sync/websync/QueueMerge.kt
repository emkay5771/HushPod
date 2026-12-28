package app.hushpod.api.sync.websync

/**
 * Joins two edits of Up Next made since they last agreed ([base]).
 *
 * An episode stays if both sides have it or either side just added it, and goes if either side
 * removed it. The side that reordered the list decides the order (the phone, if both did).
 */
object QueueMerge {
    fun merge(base: List<String>, local: List<String>, remote: List<String>): List<String> {
        val inBase = base.toSet()
        val inLocal = local.toSet()
        val inRemote = remote.toSet()
        fun keep(key: String) = key !in inBase || (key in inLocal && key in inRemote)

        val shared = { list: List<String> -> list.filter { it in inBase && it in inLocal && it in inRemote } }
        val phoneMovedSomething = shared(local) != shared(base)
        val (first, second) = if (phoneMovedSomething) local to remote else remote to local

        val result = first.distinct().filter(::keep).toMutableList()
        return weave(result, second.distinct().filter(::keep))
    }

    /** Adds what's in [other] but not in [into], each one right after the episode it follows there. */
    fun weave(into: List<String>, other: List<String>): List<String> {
        val result = into.toMutableList()
        val present = result.toMutableSet()
        var previous: String? = null
        for (key in other) {
            if (present.add(key)) {
                val at = previous?.let { result.indexOf(it) + 1 } ?: 0
                result.add(at, key)
            }
            previous = key
        }
        return result
    }
}
