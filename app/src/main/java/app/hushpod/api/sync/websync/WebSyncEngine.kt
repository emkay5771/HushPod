package app.hushpod.api.sync.websync

import org.json.JSONArray
import org.json.JSONObject

/** The server calls a sync run needs. A lost connection throws; anything else is an [WebSyncApiClient.ApiResult]. */
interface WebSyncRemote {
    suspend fun pull(sinceSeq: Int): WebSyncApiClient.ApiResult
    suspend fun push(clientNowMs: Long, records: JSONArray): WebSyncApiClient.ApiResult
    suspend fun getQueue(): WebSyncApiClient.ApiResult
    suspend fun postQueue(expectedRevision: Int, payload: String): WebSyncApiClient.ApiResult
}

/** The phone's library, as a sync run sees it. */
interface WebSyncLocal {
    enum class Applied {
        /** Saved on the phone. */
        SAVED,
        /** The phone has something newer, or doesn't use this. */
        KEPT_LOCAL,
        /** Couldn't be saved right now (a feed that didn't answer). Try again later. */
        LATER,
    }

    sealed interface QueueSaved {
        /** Up Next changed while the merge was being worked out. */
        data object ChangedMeanwhile : QueueSaved
        /** Saved, except for these entries, which couldn't be found. */
        data class Saved(val missing: Set<String>) : QueueSaved
    }

    data class CurrentEpisode(val item: SyncQueueItem, val playedAtMs: Long)

    suspend fun records(types: Set<String>): List<LocalRecord>
    suspend fun apply(type: String, rawKey: String, payload: JSONObject, deleted: Boolean): Applied
    /** The phone's current episode and when it was last playing here. */
    suspend fun currentEpisode(): CurrentEpisode? = null
    /** When anything last played on this phone. */
    suspend fun lastPlayedAtMs(): Long
    /** Now Playing can't be changed: the phone is playing, or it has a station or playlist on. */
    suspend fun isBusy(): Boolean
    /** Looks for an episode from another device, also in its feed. False when it can't be found right now. */
    suspend fun find(item: SyncQueueItem): Boolean
    /** Puts an episode another device played in Now Playing, paused. False when that's not possible right now. */
    suspend fun showPaused(item: SyncQueueItem): Boolean
    /**
     * Another device finished an episode at [atMs]. If it's still in Now Playing here, Up Next moves on, paused.
     * False when that's not possible right now.
     */
    suspend fun dropFinished(atMs: Long): Boolean
    suspend fun queue(): List<SyncQueueItem>
    suspend fun replaceQueue(expected: List<String>, items: List<SyncQueueItem>): QueueSaved
}

/**
 * One two-way sync: download, save to the library, send what changed here, then join Up Next.
 *
 * Nothing is lost if the app stops halfway. Downloads are on disk before the position moves forward,
 * a record counts as sent only after the server says so, and running any step twice changes nothing.
 */
class WebSyncEngine(
    private val remote: WebSyncRemote,
    private val local: WebSyncLocal,
    private val store: WebSyncStateStore,
    private val state: WebSyncState,
    private val syncKey: ByteArray,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    enum class Outcome {
        OK,
        /** The server or connection failed. Try again soon. */
        RETRY,
        /** This account's plan doesn't include Web Sync right now. */
        NOT_ALLOWED,
    }

    private val hmacKey = WebSyncCrypto.deriveRecordHmacKey(syncKey)

    suspend fun sync(): Outcome {
        startOverIfLibraryIsGone()
        pull().let { if (it != Outcome.OK) return it }
        applyInbox()
        val pushed = push()
        if (pushed != Outcome.OK) return pushed
        return syncQueue()
    }

    /**
     * A library that suddenly has no shows at all was cleared or restored, not edited: get everything
     * back instead of unsubscribing the other devices too.
     */
    private suspend fun startOverIfLibraryIsGone() {
        val shows = state.synced.count { (id, s) ->
            id.startsWith("${WebSyncRecords.SUBSCRIPTION}|") && s.localHash != null
        }
        if (shows >= MIN_SHOWS_TO_CALL_IT_LOST && local.records(setOf(WebSyncRecords.SUBSCRIPTION)).isEmpty()) {
            state.reset(state.accountTag)
            store.save(state)
        }
    }

    private suspend fun pull(): Outcome {
        while (true) {
            val res = remote.pull(state.cursor)
            if (!res.isSuccess) return outcomeOf(res.code)
            val records = res.body.optJSONArray("records")?.objects().orEmpty()
            for (rec in records) {
                val type = rec.optString("recordType")
                val keyHash = rec.optString("recordKeyHash")
                // A record this key can't open can't be used by this phone, now or later.
                val json = runCatching { WebSyncCrypto.decryptAndDecompress(syncKey, rec.optString("payload")) }.getOrNull()
                    ?: continue
                state.inbox[WebSyncState.inboxId(type, keyHash)] = InboxRecord(
                    type = type,
                    keyHash = keyHash,
                    json = json,
                    deleted = rec.optBoolean("deleted", false),
                    firstSeenMs = nowMs(),
                )
            }
            // The new position is saved in the same write as the records it covers.
            state.cursor = maxOf(state.cursor, res.body.optInt("serverSeq", state.cursor))
            store.save(state)
            if (!res.body.optBoolean("hasMore", false) || records.isEmpty()) return Outcome.OK
        }
    }

    private class Incoming(val inboxId: String, val record: InboxRecord, val id: String, val rawKey: String, val payload: JSONObject) {
        val hash = if (record.deleted) DELETED else WebSyncCrypto.sha256Hex(record.json)
    }

    private suspend fun applyInbox(isDue: (Incoming) -> Boolean = { it.record.nextTryMs <= nowMs() }) {
        val waiting = state.inbox.toList().mapNotNull { (inboxId, record) ->
            val payload = runCatching { JSONObject(record.json) }.getOrNull()
            val rawKey = payload?.let { WebSyncRecords.rawKeyOf(record.type, it) }
            val item = if (payload == null || rawKey == null) null else {
                Incoming(inboxId, record, WebSyncState.recordId(record.type, rawKey), rawKey, payload)
            }
            // Unusable, or our own change coming back.
            if (item == null || state.synced[item.id]?.remoteHash == item.hash) {
                state.inbox.remove(inboxId)
                null
            } else {
                item.takeIf(isDue)
            }
        }.sortedBy { it.record.type != WebSyncRecords.SUBSCRIPTION } // a show before its episodes
        if (waiting.isEmpty()) {
            store.save(state)
            return
        }

        val types = waiting.map { it.record.type }.toSet()
        val before = local.records(types).associateBy { WebSyncState.recordId(it.type, it.rawKey) }
        val saved = LinkedHashMap<String, String>()

        for (item in waiting) {
            val inboxId = item.inboxId
            val record = item.record
            val id = item.id
            val remoteHash = item.hash
            val synced = state.synced[id]
            val localHash = before[id]?.hash
            if (record.type == WebSyncRecords.SUBSCRIPTION) {
                // Followed or unfollowed here since the last sync: that choice wins, and is sent below.
                val unfollowedHere = localHash == null && synced?.localHash != null && !record.deleted
                val followedHere = localHash != null && synced?.localHash == null && record.deleted
                if (unfollowedHere || followedHere) {
                    state.synced[id] = SyncedRecord(synced?.localHash, remoteHash)
                    state.inbox.remove(inboxId)
                    continue
                }
            }
            // Edited or deleted here since the last sync: the phone's version wins, and is sent below.
            if (record.type == WebSyncRecords.FOLDER && localHash != synced?.localHash) {
                state.synced[id] = SyncedRecord(synced?.localHash, remoteHash)
                state.inbox.remove(inboxId)
                continue
            }
            when (local.apply(record.type, item.rawKey, item.payload, record.deleted)) {
                WebSyncLocal.Applied.SAVED -> {
                    saved[id] = remoteHash
                    state.inbox.remove(inboxId)
                }
                WebSyncLocal.Applied.KEPT_LOCAL -> {
                    state.synced[id] = SyncedRecord(localHash = null, remoteHash = remoteHash)
                    state.inbox.remove(inboxId)
                }
                WebSyncLocal.Applied.LATER -> {
                    if (nowMs() - record.firstSeenMs > INBOX_KEEP_MS) {
                        state.inbox.remove(inboxId)
                    } else {
                        val wait = (FIRST_RETRY_MS shl record.attempts.coerceAtMost(7)).coerceAtMost(LAST_RETRY_MS)
                        state.inbox[inboxId] = record.copy(attempts = record.attempts + 1, nextTryMs = nowMs() + wait)
                    }
                }
            }
        }

        if (saved.isNotEmpty()) {
            // Read back what the phone now holds: its version can differ a little (whole seconds, the
            // feed's own title), and that isn't a change to send back.
            val after = local.records(types).associateBy { WebSyncState.recordId(it.type, it.rawKey) }
            saved.forEach { (id, remoteHash) -> state.synced[id] = SyncedRecord(after[id]?.hash, remoteHash) }
        }
        store.save(state)
    }

    private class Outgoing(val id: String, val record: JSONObject, val hash: String?, val size: Int)

    private suspend fun push(): Outcome {
        val now = nowMs()
        val includeFiltering = state.filteringRetryMs <= now
        val types = buildSet {
            add(WebSyncRecords.SUBSCRIPTION)
            add(WebSyncRecords.PLAYBACK)
            add(WebSyncRecords.FOLDER)
            add(WebSyncRecords.STATION)
            if (includeFiltering) addAll(WebSyncRecords.FILTERING_TYPES)
        }
        val current = local.records(types)
        val present = current.mapTo(HashSet()) { WebSyncState.recordId(it.type, it.rawKey) }

        val changed = current.mapNotNull { rec ->
            val id = WebSyncState.recordId(rec.type, rec.rawKey)
            if (state.synced[id]?.localHash == rec.hash) null
            else encode(id, rec.type, rec.rawKey, rec.json, rec.clientTs ?: now, rec.scanVersion, deleted = false, hash = rec.hash)
        }
        // Old progress and scans aren't removed. They just stop being updated.
        val removed = state.synced.entries.mapNotNull { (id, s) ->
            val type = WebSyncRecords.REMOVABLE_TYPES.firstOrNull { id.startsWith("$it|") }
            // Stations come only from the phone, so one it doesn't have (after a recovery) goes away too.
            val wasHere = s.localHash != null || (type == WebSyncRecords.STATION && s.remoteHash != DELETED)
            if (type == null || !wasHere || id in present) return@mapNotNull null
            val rawKey = id.removePrefix("$type|")
            val json = JSONObject().put(WebSyncRecords.RAW_KEY, rawKey)
            if (type == WebSyncRecords.SUBSCRIPTION) json.put("feedUrl", rawKey)
            encode(id, type, rawKey, json.toString(), now, null, deleted = true, hash = null)
        }

        val (filtering, general) = (changed + removed).partition {
            it.record.getString("recordType") in WebSyncRecords.FILTERING_TYPES
        }
        for (batch in batches(general) + batches(filtering)) {
            val res = remote.push(nowMs(), JSONArray(batch.map { it.record }))
            if (!res.isSuccess) return outcomeOf(res.code)
            val isFiltering = batch.first().record.getString("recordType") in WebSyncRecords.FILTERING_TYPES
            if (isFiltering && res.body.optInt("accepted") == 0 && res.body.optInt("skipped") >= batch.size) {
                // The plan doesn't include filtering now. Offer them again later, in case it comes back.
                state.filteringRetryMs = nowMs() + FILTERING_RETRY_MS
                store.save(state)
                return Outcome.OK
            }
            batch.forEach { state.synced[it.id] = SyncedRecord(it.hash, it.hash ?: DELETED) }
            store.save(state)
        }
        forgetOldEntries(present)
        return Outcome.OK
    }

    /** Progress and scans that are too old to send are only kept here up to a point. */
    private fun forgetOldEntries(present: Set<String>) {
        var extra = state.synced.size - MAX_SYNCED_ENTRIES
        if (extra <= 0) return
        val old = state.synced.keys.filter { id ->
            id !in present && WebSyncRecords.REMOVABLE_TYPES.none { id.startsWith("$it|") }
        }
        for (id in old) {
            if (extra-- <= 0) break
            state.synced.remove(id)
        }
        store.save(state)
    }

    private fun encode(
        id: String,
        type: String,
        rawKey: String,
        json: String,
        clientTs: Long,
        scanVersion: Int?,
        deleted: Boolean,
        hash: String?,
    ): Outgoing? {
        val payload = WebSyncCrypto.compressAndEncrypt(syncKey, json)
        if (payload.length > MAX_PAYLOAD_CHARS) return null
        val record = JSONObject()
            .put("recordType", type)
            .put("recordKeyHash", WebSyncCrypto.hmacKeyHash(hmacKey, rawKey))
            .put("clientTs", clientTs)
            .put("payload", payload)
            .put("deleted", deleted)
        if (scanVersion != null) record.put("scanVersion", scanVersion)
        return Outgoing(id, record, hash, payload.length)
    }

    private fun batches(all: List<Outgoing>): List<List<Outgoing>> {
        val out = ArrayList<MutableList<Outgoing>>()
        var size = 0
        for (item in all) {
            if (out.isEmpty() || out.last().size >= MAX_BATCH || size + item.size > MAX_BATCH_CHARS) {
                out.add(ArrayList())
                size = 0
            }
            out.last().add(item)
            size += item.size
        }
        return out
    }

    /**
     * Another device played or finished something after this phone last played, so Now Playing follows it, as
     * long as nothing is playing here. Returns the episode it now shows, if that's a different one.
     */
    private suspend fun followOtherDevice(item: SyncQueueItem?, atMs: Long): String? {
        if (atMs <= state.followedAtMs || local.lastPlayedAtMs() >= atMs || local.isBusy()) return null
        var shown: String? = null
        if (item == null) {
            if (!local.dropFinished(atMs)) return null
        } else if (local.currentEpisode()?.item?.key != item.key) {
            if (state.followMissingAtMs == atMs && nowMs() < state.followRetryMs) return null
            if (!local.find(item)) {
                state.followMissingAtMs = atMs
                state.followRetryMs = nowMs() + FIRST_RETRY_MS
                store.save(state)
                return null
            }
            // Where it was left can have arrived before the phone knew the episode.
            applyInbox { it.record.type == WebSyncRecords.PLAYBACK && it.rawKey == item.key }
            if (!local.showPaused(item)) return null
            shown = item.key
        }
        state.followedAtMs = atMs
        store.save(state)
        return shown
    }

    private suspend fun syncQueue(): Outcome {
        var shown: String? = null
        repeat(QUEUE_TRIES) {
            val res = remote.getQueue()
            if (!res.isSuccess) return outcomeOf(res.code)
            val revision = res.body.optInt("revision", 0)
            val remoteQueueObj = if (res.body.isNull("payload")) {
                null
            } else {
                // Never replace a list this phone can't read.
                val json = runCatching {
                    WebSyncCrypto.decryptAndDecompress(syncKey, res.body.getString("payload"))
                }.getOrNull() ?: return Outcome.OK
                JSONObject(json)
            }
            val remoteItems = remoteQueueObj?.optJSONArray("items")?.objects().orEmpty().mapNotNull(SyncQueueItem::parse)
            val remoteCurrent = remoteQueueObj?.optJSONObject("current")?.toString()
            val remoteCurrentAt = remoteQueueObj?.optLong("currentAt") ?: 0L
            followOtherDevice(remoteQueueObj?.optJSONObject("current")?.let(SyncQueueItem::parse), remoteCurrentAt)?.let { shown = it }

            // The device that played last decides, also when it finished the episode and left nothing.
            val phoneCurrent = local.currentEpisode()?.takeIf { it.playedAtMs >= remoteCurrentAt }
            val nextCurrent = phoneCurrent?.item?.json ?: remoteCurrent
            val nextCurrentAt = phoneCurrent?.playedAtMs ?: remoteCurrentAt

            val localItems = local.queue()
            val localKeys = localItems.map { it.key }
            val baseKeys = state.queueBase.map { it.key }
            // An entry this phone couldn't find is still wanted: it isn't a removal.
            val missing = state.queueMissing - localKeys.toSet()
            val wanted = if (missing.isEmpty()) localKeys else {
                val inLocal = localKeys.toSet()
                QueueMerge.weave(localKeys, baseKeys.filter { it in inLocal || it in missing })
            }
            // What has just moved to Now Playing isn't also coming up.
            val merged = QueueMerge.merge(baseKeys, wanted, remoteItems.map { it.key }).filter { it != shown }

            val byKey = LinkedHashMap<String, SyncQueueItem>()
            (state.queueBase + remoteItems + localItems).forEach { byKey[it.key] = it } // the phone's own details win
            val items = merged.mapNotNull { byKey[it] }

            val lookAgain = state.queueMissingRetryMs <= nowMs()
            val forPhone = if (lookAgain) items else items.filter { it.key !in missing }
            var stillMissing = missing.intersect(merged.toSet())
            if (forPhone.map { it.key } != localKeys) {
                when (val saved = local.replaceQueue(localKeys, forPhone)) {
                    WebSyncLocal.QueueSaved.ChangedMeanwhile -> return@repeat
                    is WebSyncLocal.QueueSaved.Saved -> {
                        stillMissing = if (lookAgain) saved.missing else stillMissing + saved.missing
                        if (saved.missing.isNotEmpty()) state.queueMissingRetryMs = nowMs() + FIRST_RETRY_MS * 4
                    }
                }
            }

            if (items.map { it.json } != remoteItems.map { it.json } || nextCurrent != remoteCurrent) {
                val json = JSONObject()
                    .put("items", JSONArray(items.map { JSONObject(it.json) }))
                    .put("current", nextCurrent?.let(::JSONObject) ?: JSONObject.NULL)
                    .put("currentAt", nextCurrentAt)
                    .toString()
                val post = remote.postQueue(revision, WebSyncCrypto.compressAndEncrypt(syncKey, json))
                if (post.code == 409) return@repeat // another device saved first: join with that one too
                if (!post.isSuccess) return outcomeOf(post.code)
            }
            state.queueBase = items
            state.queueMissing = stillMissing
            store.save(state)
            return Outcome.OK
        }
        return Outcome.RETRY
    }

    private fun outcomeOf(code: Int): Outcome = if (code == 403) Outcome.NOT_ALLOWED else Outcome.RETRY

    companion object {
        /** Ties saved state to the key, so turning sync on again or recovering starts over by itself. */
        fun accountTag(syncKey: ByteArray): String =
            WebSyncCrypto.hmacKeyHash(WebSyncCrypto.deriveRecordHmacKey(syncKey), "account-tag").take(16)

        private const val DELETED = "deleted"
        private const val MAX_BATCH = 100
        private const val MAX_BATCH_CHARS = 1_500_000
        private const val MAX_PAYLOAD_CHARS = 262_144
        private const val QUEUE_TRIES = 4
        private const val MAX_SYNCED_ENTRIES = 4_000
        private const val MIN_SHOWS_TO_CALL_IT_LOST = 3
        private const val FIRST_RETRY_MS = 15 * 60_000L
        private const val LAST_RETRY_MS = 24 * 3_600_000L
        private const val INBOX_KEEP_MS = 30 * 24 * 3_600_000L
        private const val FILTERING_RETRY_MS = 6 * 3_600_000L
    }
}
