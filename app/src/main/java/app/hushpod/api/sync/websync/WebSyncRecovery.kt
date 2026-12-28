package app.hushpod.api.sync.websync

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** The server's recovery steps. A lost connection throws an [IOException]. */
interface RecoveryServer {
    suspend fun begin(oldAuthToken: String, afterSeq: Int): WebSyncApiClient.ApiResult
    suspend fun stage(oldAuthToken: String, newAuthTokenHash: String, records: JSONArray, reset: Boolean): WebSyncApiClient.ApiResult
    /** The last step. Signed in as this phone, so its own account can be joined to the old one. */
    suspend fun finish(body: JSONObject): WebSyncApiClient.ApiResult
    suspend fun login(authToken: String): WebSyncApiClient.ApiResult
}

/** Where a new key waits until the server has it. */
interface PendingSecret {
    fun load(): ByteArray?
    fun save(secret: ByteArray)
    fun promote()
}

/**
 * Moves an account from a lost phone to this one, using the recovery key.
 *
 * Everything is downloaded, locked again with a brand-new key and uploaded beside the old data. The
 * server then switches over in one step, so a failure at any point leaves the old account working.
 */
class WebSyncRecovery(
    private val server: RecoveryServer,
    private val secret: PendingSecret,
) {
    enum class Problem {
        KEY_FORMAT,
        /** No account has this key. It may have been recovered already, which makes a new key. */
        KEY_NOT_FOUND,
        TWO_PLANS,
        SCAN_RUNNING,
        TOO_MANY_TRIES,
        /** Nothing changed, or it can't be told yet. Trying again is safe. */
        CONNECTION,
        SERVER,
    }

    sealed interface Outcome {
        /** [recoveryKey] is the new one: the key that was typed in no longer works. */
        data class Recovered(val recoveryKey: String, val recoveredAtMs: Long?) : Outcome
        data class Failed(val problem: Problem) : Outcome
    }

    suspend fun recover(typedKey: String): Outcome {
        val oldSecret = runCatching { WebSyncCrypto.decodeRecoveryKey(typedKey) }.getOrNull()
            ?: return Outcome.Failed(Problem.KEY_FORMAT)
        return try {
            recover(oldSecret)
        } catch (_: IOException) {
            Outcome.Failed(Problem.CONNECTION)
        }
    }

    private suspend fun recover(oldSecret: ByteArray): Outcome {
        val oldToken = WebSyncCrypto.deriveAuthToken(oldSecret)
        // Saved before anything is sent. If the last reply is lost, this phone still has the new key.
        val hadPending = secret.load()
        val newSecret = hadPending ?: WebSyncCrypto.generateAccountSecret().also(secret::save)
        val newToken = WebSyncCrypto.deriveAuthToken(newSecret)

        repeat(TRIES) {
            val copy = when (val result = copyEverything(oldToken, oldSecret, newSecret, WebSyncCrypto.sha256Hex(newToken))) {
                is Copied.Done -> result
                is Copied.Refused -> {
                    // An earlier try may have gone through without the reply reaching this phone.
                    if (result.code == 403 && hadPending != null && server.login(newToken).isSuccess) return done(newSecret, null)
                    return Outcome.Failed(problemFor(result.code, ""))
                }
            }
            val res = try {
                server.finish(copy.body)
            } catch (e: IOException) {
                if (server.login(newToken).isSuccess) return done(newSecret, null)
                throw e
            }
            if (res.isSuccess) return done(newSecret, res.body.optLong("recoveredAtMs").takeIf { it > 0 })
            val error = res.body.optString("error")
            // Another device saved something in between: copy again.
            if (error != "ACCOUNT_CHANGED" && error != "STAGED_INCOMPLETE") return Outcome.Failed(problemFor(res.code, error))
        }
        return Outcome.Failed(Problem.SERVER)
    }

    private fun done(newSecret: ByteArray, recoveredAtMs: Long?): Outcome {
        secret.promote()
        return Outcome.Recovered(WebSyncCrypto.encodeRecoveryKey(newSecret), recoveredAtMs)
    }

    private sealed interface Copied {
        class Done(val body: JSONObject) : Copied
        class Refused(val code: Int) : Copied
    }

    private suspend fun copyEverything(oldToken: String, oldSecret: ByteArray, newSecret: ByteArray, newTokenHash: String): Copied {
        val oldKey = WebSyncCrypto.deriveSyncKey(oldSecret)
        val newKey = WebSyncCrypto.deriveSyncKey(newSecret)
        val newHmac = WebSyncCrypto.deriveRecordHmacKey(newKey)
        val staged = HashSet<String>()
        var afterSeq = 0
        var firstBatch = true
        var syncSeq = 0
        while (true) {
            val page = server.begin(oldToken, afterSeq)
            if (!page.isSuccess) return Copied.Refused(page.code)
            if (afterSeq == 0) syncSeq = page.body.getInt("syncSeq")

            val batch = LinkedHashMap<String, JSONObject>()
            page.body.optJSONArray("records")?.objects().orEmpty().forEach { rec ->
                val type = rec.getString("recordType")
                // Records nobody can open can't be carried over.
                val json = runCatching { WebSyncCrypto.decryptAndDecompress(oldKey, rec.getString("payload")) }.getOrNull() ?: return@forEach
                val payload = runCatching { JSONObject(json) }.getOrNull() ?: return@forEach
                val rawKey = WebSyncRecords.rawKeyOf(type, payload) ?: return@forEach
                val keyHash = WebSyncCrypto.hmacKeyHash(newHmac, rawKey)
                batch["$type|$keyHash"] = JSONObject()
                    .put("recordType", type)
                    .put("recordKeyHash", keyHash)
                    .put("clientTs", rec.getLong("clientTs"))
                    .put("payload", WebSyncCrypto.compressAndEncrypt(newKey, payload.put(WebSyncRecords.RAW_KEY, rawKey).toString()))
                    .put("deleted", rec.optBoolean("deleted", false))
                    .apply { if (!rec.isNull("scanVersion")) put("scanVersion", rec.getInt("scanVersion")) }
            }
            if (batch.isNotEmpty()) {
                val res = server.stage(oldToken, newTokenHash, JSONArray(batch.values.toList()), reset = firstBatch)
                if (!res.isSuccess) return Copied.Refused(res.code)
                firstBatch = false
                staged += batch.keys
            }

            if (!page.body.optBoolean("hasMore", false)) {
                val body = JSONObject()
                    .put("oldAuthToken", oldToken)
                    .put("newAuthTokenHash", newTokenHash)
                    .put("expectedSyncSeq", syncSeq)
                if (staged.isEmpty()) body.put("records", JSONArray()) else body.put("stagedCount", staged.size)
                page.body.optJSONObject("queue")?.let { queue ->
                    body.put("expectedQueueRevision", queue.getInt("revision"))
                    val json = runCatching { WebSyncCrypto.decryptAndDecompress(oldKey, queue.getString("payload")) }.getOrNull()
                    if (json != null) {
                        body.put(
                            "queue",
                            JSONObject()
                                .put("revision", queue.getInt("revision"))
                                .put("payload", WebSyncCrypto.compressAndEncrypt(newKey, json)),
                        )
                    }
                }
                return Copied.Done(body)
            }
            afterSeq = page.body.getInt("nextAfterSeq")
        }
    }

    private fun problemFor(code: Int, error: String): Problem = when {
        error == "TWO_ACTIVE_PLANS" -> Problem.TWO_PLANS
        error == "SCAN_IN_PROGRESS" -> Problem.SCAN_RUNNING
        code == 403 -> Problem.KEY_NOT_FOUND
        code == 429 -> Problem.TOO_MANY_TRIES
        else -> Problem.SERVER
    }

    private companion object {
        const val TRIES = 3
    }
}
