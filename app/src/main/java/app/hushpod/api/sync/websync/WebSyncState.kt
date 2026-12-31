package app.hushpod.api.sync.websync

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What this phone and the server last agreed on for one record. A null [localHash] means "not on the phone". */
data class SyncedRecord(val localHash: String?, val remoteHash: String?)

/** A downloaded record that isn't in the phone's library yet, for example because a feed didn't answer. */
data class InboxRecord(
    val type: String,
    val keyHash: String,
    val json: String,
    val deleted: Boolean,
    val firstSeenMs: Long,
    val attempts: Int = 0,
    val nextTryMs: Long = 0,
)

/** Everything Web Sync has to remember between runs. */
class WebSyncState {
    /** Which account and key this belongs to. A different one starts over. */
    var accountTag: String = ""
    var cursor: Int = 0
    val synced = LinkedHashMap<String, SyncedRecord>()
    val inbox = LinkedHashMap<String, InboxRecord>()
    var queueBase: List<SyncQueueItem> = emptyList()
    /** Up Next entries the phone couldn't find yet. They stay in the list for the other devices. */
    var queueMissing: Set<String> = emptySet()
    var queueMissingRetryMs: Long = 0
    /** The last thing another device played or finished that Now Playing has followed, so it's followed only once. */
    var followedAtMs: Long = 0
    /** The same for an episode the phone couldn't find, and when to look again. */
    var followMissingAtMs: Long = 0
    var followRetryMs: Long = 0
    /** The phone's own feed address -> the address the other devices use for that show. */
    val feedAliases = LinkedHashMap<String, String>()
    val uploadedFingerprints = LinkedHashSet<String>()
    val uploadedTranscripts = LinkedHashSet<String>()
    /** After the server refuses filtering records (plan ended), when to offer them again. */
    var filteringRetryMs: Long = 0

    fun reset(tag: String) {
        accountTag = tag
        cursor = 0
        synced.clear()
        inbox.clear()
        queueBase = emptyList()
        queueMissing = emptySet()
        queueMissingRetryMs = 0
        followedAtMs = 0
        followMissingAtMs = 0
        followRetryMs = 0
        feedAliases.clear()
        uploadedFingerprints.clear()
        uploadedTranscripts.clear()
        filteringRetryMs = 0
    }

    fun toJson(): String = JSONObject().apply {
        put("version", VERSION)
        put("accountTag", accountTag)
        put("cursor", cursor)
        put("synced", JSONObject().also { out ->
            synced.forEach { (id, s) ->
                out.put(id, JSONArray().put(s.localHash ?: JSONObject.NULL).put(s.remoteHash ?: JSONObject.NULL))
            }
        })
        put("inbox", JSONArray().also { out ->
            inbox.values.forEach { r ->
                out.put(
                    JSONObject()
                        .put("type", r.type)
                        .put("keyHash", r.keyHash)
                        .put("json", r.json)
                        .put("deleted", r.deleted)
                        .put("firstSeenMs", r.firstSeenMs)
                        .put("attempts", r.attempts)
                        .put("nextTryMs", r.nextTryMs),
                )
            }
        })
        put("queueBase", JSONArray().also { out -> queueBase.forEach { out.put(JSONObject(it.json)) } })
        put("queueMissing", JSONArray(queueMissing.toList()))
        put("queueMissingRetryMs", queueMissingRetryMs)
        put("followedAtMs", followedAtMs)
        put("followMissingAtMs", followMissingAtMs)
        put("followRetryMs", followRetryMs)
        put("feedAliases", JSONObject().also { out -> feedAliases.forEach { (k, v) -> out.put(k, v) } })
        put("uploadedFingerprints", JSONArray(uploadedFingerprints.toList()))
        put("uploadedTranscripts", JSONArray(uploadedTranscripts.toList()))
        put("filteringRetryMs", filteringRetryMs)
    }.toString()

    companion object {
        /** Raise this when a new kind of record is added, so every phone downloads everything again once. */
        private const val VERSION = 2

        fun fromJson(raw: String): WebSyncState = WebSyncState().apply {
            val obj = JSONObject(raw)
            require(obj.getInt("version") == VERSION) { "Saved by another version" }
            accountTag = obj.getString("accountTag")
            cursor = obj.getInt("cursor")
            obj.getJSONObject("synced").let { all ->
                all.keys().forEach { id ->
                    val pair = all.getJSONArray(id)
                    synced[id] = SyncedRecord(pair.stringOrNull(0), pair.stringOrNull(1))
                }
            }
            obj.getJSONArray("inbox").objects().forEach { r ->
                val record = InboxRecord(
                    type = r.getString("type"),
                    keyHash = r.getString("keyHash"),
                    json = r.getString("json"),
                    deleted = r.getBoolean("deleted"),
                    firstSeenMs = r.getLong("firstSeenMs"),
                    attempts = r.getInt("attempts"),
                    nextTryMs = r.getLong("nextTryMs"),
                )
                inbox[inboxId(record.type, record.keyHash)] = record
            }
            queueBase = obj.getJSONArray("queueBase").objects().mapNotNull(SyncQueueItem::parse)
            queueMissing = obj.getJSONArray("queueMissing").strings().toSet()
            queueMissingRetryMs = obj.optLong("queueMissingRetryMs")
            followedAtMs = obj.optLong("followedAtMs")
            followMissingAtMs = obj.optLong("followMissingAtMs")
            followRetryMs = obj.optLong("followRetryMs")
            obj.getJSONObject("feedAliases").let { all -> all.keys().forEach { feedAliases[it] = all.getString(it) } }
            uploadedFingerprints += obj.getJSONArray("uploadedFingerprints").strings()
            uploadedTranscripts += obj.optJSONArray("uploadedTranscripts")?.strings().orEmpty()
            filteringRetryMs = obj.optLong("filteringRetryMs")
        }

        fun inboxId(type: String, keyHash: String) = "$type|$keyHash"
        fun recordId(type: String, rawKey: String) = "$type|$rawKey"
    }
}

/** Saves the state so that a stop at any moment leaves the old file or the new one, never half of one. */
class WebSyncStateStore(private val file: File) {
    /** A file that can't be read starts over: everything is downloaded and compared again. */
    fun load(accountTag: String): WebSyncState {
        val saved = runCatching { if (file.exists()) WebSyncState.fromJson(file.readText()) else null }.getOrNull()
        if (saved != null && saved.accountTag == accountTag) return saved
        return WebSyncState().apply { reset(accountTag) }
    }

    fun save(state: WebSyncState) {
        file.parentFile?.mkdirs()
        val next = File(file.path + ".new")
        next.outputStream().use { out ->
            out.write(state.toJson().toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        check(next.renameTo(file)) { "Couldn't save the Web Sync state" }
    }

    fun delete() {
        file.delete()
        File(file.path + ".new").delete()
    }
}

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
private fun JSONArray.stringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)
