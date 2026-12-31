package app.hushpod.api.sync.websync

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** The gateway's rules for records and Up Next (routes/webSyncData.ts), in memory. */
class FakeServer : WebSyncRemote {
    data class Row(val type: String, val keyHash: String, val seq: Int, val clientTs: Long, val scanVersion: Int?, val payload: String, val deleted: Boolean)

    val rows = LinkedHashMap<String, Row>()
    var seq = 0
    var queueRevision = 0
    var queuePayload: String? = null
    var filteringAllowed = true
    var allowed = true
    var pageSize = 3
    var pushes = 0
    /** Throws on the call with this number, before the server sees it. */
    var failBefore: Int? = null
    /** Throws on the call with this number, after the server has saved it (a lost reply). */
    var failAfter: Int? = null
    var onGetQueue: suspend () -> Unit = {}
    private var calls = 0

    private suspend fun call(body: suspend () -> WebSyncApiClient.ApiResult): WebSyncApiClient.ApiResult {
        val n = ++calls
        if (n == failBefore) throw IOException("no connection")
        if (!allowed) return WebSyncApiClient.ApiResult(403, JSONObject().put("error", "FEATURE_DISABLED"))
        val result = body()
        if (n == failAfter) throw IOException("reply lost")
        return result
    }

    override suspend fun pull(sinceSeq: Int) = call {
        val page = rows.values.filter { it.seq > sinceSeq }.sortedBy { it.seq }.take(pageSize)
        ok(
            JSONObject()
                .put("records", JSONArray(page.map {
                    JSONObject().put("recordType", it.type).put("recordKeyHash", it.keyHash).put("serverSeq", it.seq)
                        .put("clientTs", it.clientTs).put("payload", it.payload).put("deleted", it.deleted)
                }))
                .put("serverSeq", page.lastOrNull()?.seq ?: sinceSeq)
                .put("hasMore", page.size == pageSize),
        )
    }

    override suspend fun push(clientNowMs: Long, records: JSONArray) = call {
        pushes++
        var accepted = 0
        var skipped = 0
        records.objects().forEach { rec ->
            val type = rec.getString("recordType")
            val id = "$type|${rec.getString("recordKeyHash")}"
            val old = rows[id]
            val scan = if (rec.has("scanVersion")) rec.getInt("scanVersion") else null
            val ts = rec.getLong("clientTs")
            val newer = old == null ||
                if (type == "segments" && (scan ?: 0) != (old.scanVersion ?: 0)) (scan ?: 0) > (old.scanVersion ?: 0) else ts >= old.clientTs
            if ((type in WebSyncRecords.FILTERING_TYPES && !filteringAllowed) || !newer) {
                skipped++
            } else {
                rows[id] = Row(type, rec.getString("recordKeyHash"), ++seq, ts, scan, rec.getString("payload"), rec.getBoolean("deleted"))
                accepted++
            }
        }
        ok(JSONObject().put("serverSeq", seq).put("accepted", accepted).put("skipped", skipped))
    }

    override suspend fun getQueue() = call {
        val result = ok(JSONObject().put("revision", queueRevision).put("payload", queuePayload ?: JSONObject.NULL))
        onGetQueue()
        result
    }

    override suspend fun postQueue(expectedRevision: Int, payload: String) = call {
        if (expectedRevision != queueRevision) {
            WebSyncApiClient.ApiResult(409, JSONObject().put("revision", queueRevision).put("payload", queuePayload ?: JSONObject.NULL))
        } else {
            queueRevision++
            queuePayload = payload
            ok(JSONObject().put("revision", queueRevision))
        }
    }

    private fun ok(body: JSONObject) = WebSyncApiClient.ApiResult(200, body)
}

/** A phone's library in memory. It stores whole seconds and its own titles, like the real one. */
class FakeLibrary : WebSyncLocal {
    data class Progress(val positionSec: Int, val played: Boolean, val listenedAtSec: Long)

    val shows = LinkedHashMap<String, String>()
    val progress = LinkedHashMap<String, Progress>()
    val scans = LinkedHashMap<String, String>()
    /** Folder id to its name and shows. */
    val folders = LinkedHashMap<String, Pair<String, List<String>>>()
    /** Station id to its name. */
    val stations = LinkedHashMap<String, String>()
    var upNext = listOf<String>()
    var current: String? = null
    var currentPlayedAt = 0L
    /** When anything last played here, also something that isn't current any more. */
    var lastPlayedAt = 0L
    /** Playing, or with a station on. */
    var busy = false
    /** Episodes the phone has never seen, and has to get from their feed. */
    val unknown = mutableSetOf<String>()
    var lookups = 0
    /** Feeds that don't answer right now. */
    val downFeeds = mutableSetOf<String>()
    var beforeReplace: () -> Unit = {}

    override suspend fun records(types: Set<String>): List<LocalRecord> = buildList {
        if (WebSyncRecords.SUBSCRIPTION in types) shows.forEach { (feed, title) ->
            add(LocalRecord("subscription", feed, JSONObject().put("feedUrl", feed).put("title", title).put("_rk", feed).toString()))
        }
        if (WebSyncRecords.PLAYBACK in types) progress.forEach { (key, p) ->
            val (feed, guid) = key.split("\n")
            add(LocalRecord("playback", key, playback(feed, guid, p.positionSec * 1000L, p.played, p.listenedAtSec * 1000), p.listenedAtSec * 1000))
        }
        if (WebSyncRecords.FOLDER in types) folders.forEach { (id, folder) ->
            add(LocalRecord("folder", id, folder(id, folder.first, folder.second)))
        }
        if (WebSyncRecords.STATION in types) stations.forEach { (id, name) ->
            add(LocalRecord("station", id, JSONObject().put("id", id).put("name", name).put("_rk", id).toString()))
        }
        if (WebSyncRecords.SEGMENTS in types) scans.forEach { (sha, json) ->
            add(LocalRecord("segments", sha, json, scanVersion = 1))
        }
    }

    override suspend fun apply(type: String, rawKey: String, payload: JSONObject, deleted: Boolean): WebSyncLocal.Applied {
        when (type) {
            "subscription" -> {
                if (deleted) shows.remove(rawKey)
                else if (rawKey in downFeeds) return WebSyncLocal.Applied.LATER
                else if (rawKey !in shows) shows[rawKey] = "Feed title of $rawKey"
            }
            "playback" -> {
                if (rawKey in unknown) return WebSyncLocal.Applied.LATER
                val at = payload.getLong("listenedAt") / 1000
                if (deleted || (progress[rawKey]?.listenedAtSec ?: 0) >= at) return WebSyncLocal.Applied.KEPT_LOCAL
                progress[rawKey] = Progress((payload.getLong("positionMs") / 1000).toInt(), payload.getBoolean("played"), at)
            }
            "folder" -> {
                if (deleted) folders.remove(rawKey)
                else folders[rawKey] = payload.getString("name") to payload.getJSONArray("feedUrls").let { a -> List(a.length(), a::getString) }
            }
            else -> return WebSyncLocal.Applied.KEPT_LOCAL
        }
        return WebSyncLocal.Applied.SAVED
    }

    override suspend fun currentEpisode(): WebSyncLocal.CurrentEpisode? =
        current?.takeUnless { progress[it]?.played == true }?.let { WebSyncLocal.CurrentEpisode(item(it), currentPlayedAt) }

    override suspend fun lastPlayedAtMs(): Long = maxOf(lastPlayedAt, currentPlayedAt)

    override suspend fun isBusy(): Boolean = busy

    override suspend fun find(item: SyncQueueItem): Boolean {
        lookups++
        if (item.key.substringBefore("\n") in downFeeds) return false
        unknown.remove(item.key)
        return true
    }

    override suspend fun showPaused(item: SyncQueueItem): Boolean {
        if (busy) return false
        moveOnTo(item.key, playedAt = 0)
        return true
    }

    override suspend fun dropFinished(atMs: Long): Boolean {
        if (busy) return false
        if (progress[current]?.played == true) moveOnTo(upNext.firstOrNull(), playedAt = atMs)
        return true
    }

    private fun moveOnTo(next: String?, playedAt: Long) {
        lastPlayedAt = maxOf(lastPlayedAt, currentPlayedAt)
        val keep = current?.takeUnless { it == next || progress[it]?.played == true }
        upNext = (listOfNotNull(keep) + upNext).distinct() - setOfNotNull(next)
        current = next
        currentPlayedAt = if (next == null) 0 else playedAt
    }

    override suspend fun queue(): List<SyncQueueItem> = upNext.map(::item)

    override suspend fun replaceQueue(expected: List<String>, items: List<SyncQueueItem>): WebSyncLocal.QueueSaved {
        beforeReplace().also { beforeReplace = {} }
        if (upNext != expected) return WebSyncLocal.QueueSaved.ChangedMeanwhile
        val (missing, found) = items.partition { it.key.substringBefore("\n") in downFeeds && it.key !in upNext }
        upNext = found.map { it.key }
        return WebSyncLocal.QueueSaved.Saved(missing.map { it.key }.toSet())
    }

    companion object {
        fun item(key: String): SyncQueueItem {
            val (feed, guid) = key.split("\n")
            return SyncQueueItem.parse(JSONObject().put("feedUrl", feed).put("guid", guid).put("title", "Episode $guid"))!!
        }

        fun folder(id: String, name: String, shows: List<String>): String =
            JSONObject().put("id", id).put("name", name).put("feedUrls", JSONArray(shows)).put("_rk", id).toString()

        fun playback(feed: String, guid: String, positionMs: Long, played: Boolean, listenedAt: Long): String =
            JSONObject().put("feedUrl", feed).put("guid", guid).put("positionMs", positionMs).put("played", played)
                .put("listenedAt", listenedAt).put("_rk", "$feed\n$guid").toString()
    }
}
