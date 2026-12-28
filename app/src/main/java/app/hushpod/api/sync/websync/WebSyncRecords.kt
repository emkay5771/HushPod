package app.hushpod.api.sync.websync

import org.json.JSONObject

/**
 * What each synced record is called and what it holds. The web player reads and writes the same
 * shapes (web-player/src/syncLoop.js), and both sides are listed in docs/WEB_SYNC_DATA.md.
 */
object WebSyncRecords {
    const val SUBSCRIPTION = "subscription"
    const val PLAYBACK = "playback"
    const val FOLDER = "folder"
    /** Written by the phone only: the station's name and the episodes it would play next. */
    const val STATION = "station"
    const val SEGMENTS = "segments"
    const val FILTER_PROFILE = "filter_profile"

    /** Records the server only accepts on a plan that includes filtering. */
    val FILTERING_TYPES = setOf(SEGMENTS, FILTER_PROFILE)

    /** Records that are deleted everywhere when they're deleted on the phone. */
    val REMOVABLE_TYPES = listOf(SUBSCRIPTION, FOLDER, STATION)

    const val FILTER_PROFILE_KEY = "default"

    /**
     * The record's own name, kept inside the encrypted payload. The server only sees a hash of it, so
     * after a recovery (new key, new hashes) this is how each record gets its new name.
     */
    const val RAW_KEY = "_rk"

    fun playbackKey(feedUrl: String, guid: String): String = "$feedUrl\n$guid"

    /** The name from inside a decrypted record. Older records have no [RAW_KEY], so it is worked out. */
    fun rawKeyOf(type: String, payload: JSONObject): String? {
        payload.optString(RAW_KEY).takeIf { it.isNotBlank() }?.let { return it }
        val derived = when (type) {
            SUBSCRIPTION -> payload.optString("feedUrl")
            PLAYBACK -> {
                val feedUrl = payload.optString("feedUrl")
                val guid = payload.optString("guid").ifBlank { payload.optString("audioUrl") }
                if (feedUrl.isBlank() || guid.isBlank()) "" else playbackKey(feedUrl, guid)
            }
            FOLDER, STATION -> payload.optString("id")
            SEGMENTS -> payload.optString("file_sha256")
            FILTER_PROFILE -> FILTER_PROFILE_KEY
            else -> ""
        }
        return derived.takeIf { it.isNotBlank() }
    }
}

/** One thing on this phone, in the exact form it is sent. [json] already includes the raw key. */
data class LocalRecord(
    val type: String,
    val rawKey: String,
    val json: String,
    /** When it last changed, or null for "now". */
    val clientTs: Long? = null,
    val scanVersion: Int? = null,
) {
    val hash: String by lazy { WebSyncCrypto.sha256Hex(json) }
}

/** One entry in Up Next. [key] is the same on every device, unlike the phone's own episode id. */
data class SyncQueueItem(val key: String, val json: String) {
    companion object {
        fun parse(obj: JSONObject): SyncQueueItem? {
            val feedUrl = obj.optString("feedUrl")
            val guid = obj.optString("guid").ifBlank { obj.optString("audioUrl") }
            if (feedUrl.isBlank() || guid.isBlank()) return null
            return SyncQueueItem(WebSyncRecords.playbackKey(feedUrl, guid), obj.toString())
        }
    }
}
