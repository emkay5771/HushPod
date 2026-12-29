package app.hushpod.api.sync.websync

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * HTTP client for HushPod Cloud Gateway Web Sync routes (accounts, pairing, devices, and sync).
 */
class WebSyncApiClient(
    private val baseUrl: String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(90, TimeUnit.SECONDS)
        .build(),
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val normalizedBase = baseUrl.trimEnd('/')

    data class ApiResult(val code: Int, val body: JSONObject) {
        val isSuccess: Boolean get() = code in 200..299
    }

    private fun execute(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
    ): ApiResult {
        val reqBuilder = Request.Builder().url("$normalizedBase$path")
        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $token")
        }
        val reqBody = body?.toString()?.toRequestBody(jsonMedia)
        when (method) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post(reqBody ?: "{}".toRequestBody(jsonMedia))
            "PATCH" -> reqBuilder.patch(reqBody ?: "{}".toRequestBody(jsonMedia))
            "DELETE" -> reqBuilder.delete(reqBody)
        }
        return send(reqBuilder)
    }

    private fun send(request: Request.Builder): ApiResult =
        client.newCall(request.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val json = if (raw.isNotBlank()) runCatching { JSONObject(raw) }.getOrDefault(JSONObject()) else JSONObject()
            ApiResult(resp.code, json)
        }

    fun upgradeAccount(accessToken: String, authTokenHash: String, deviceName: String): ApiResult =
        execute(
            "POST",
            "/v1/accounts/upgrade",
            token = accessToken,
            body = JSONObject()
                .put("authTokenHash", authTokenHash)
                .put("deviceName", deviceName),
        )

    fun loginWithSecret(deviceId: String, authToken: String): ApiResult =
        execute(
            "POST",
            "/v1/auth/secret",
            body = JSONObject()
                .put("deviceId", deviceId)
                .put("authToken", authToken),
        )

    fun recoverBegin(oldAuthToken: String, afterSeq: Int): ApiResult =
        execute(
            "POST",
            "/v1/accounts/recover/begin",
            body = JSONObject().put("oldAuthToken", oldAuthToken).put("afterSeq", afterSeq),
        )

    fun recoverStage(oldAuthToken: String, newAuthTokenHash: String, records: JSONArray, reset: Boolean): ApiResult =
        execute(
            "POST",
            "/v1/accounts/recover/stage",
            body = JSONObject()
                .put("oldAuthToken", oldAuthToken)
                .put("newAuthTokenHash", newAuthTokenHash)
                .put("records", records)
                .put("reset", reset),
        )

    fun recoverFinish(body: JSONObject, accessToken: String?): ApiResult =
        execute("POST", "/v1/accounts/recover", token = accessToken, body = body)

    /** Removes stored files that are locked with a key from before a recovery. */
    fun purgeFilesBefore(accessToken: String, beforeMs: Long): ApiResult =
        execute("POST", "/v1/sync-files/purge-before", token = accessToken, body = JSONObject().put("beforeMs", beforeMs))

    /** Removes the scanned audio kept for linked browsers, except for scans this phone is still saving. */
    fun deleteCloudAudio(accessToken: String, keepJobIds: Collection<String>): ApiResult =
        execute(
            "POST",
            "/v1/sync-files/delete-cloud-audio",
            token = accessToken,
            body = JSONObject().put("keepJobIds", JSONArray(keepJobIds)),
        )

    fun putFingerprint(accessToken: String, keyHash: String, encrypted: ByteArray): ApiResult =
        send(
            Request.Builder()
                .url("$normalizedBase/v1/sync-fingerprints/$keyHash")
                .header("Authorization", "Bearer $accessToken")
                .put(encrypted.toRequestBody("application/octet-stream".toMediaType())),
        )

    fun putTranscript(accessToken: String, keyHash: String, encrypted: ByteArray): ApiResult =
        send(
            Request.Builder()
                .url("$normalizedBase/v1/sync-transcripts/$keyHash")
                .header("Authorization", "Bearer $accessToken")
                .put(encrypted.toRequestBody("application/octet-stream".toMediaType())),
        )

    fun getPairInfo(accessToken: String, sessionId: String): ApiResult =
        execute("GET", "/v1/pair/info/$sessionId", token = accessToken)

    fun approvePair(
        accessToken: String,
        sessionId: String,
        encryptedSyncKey: String,
        pairingCodeHash: String,
    ): ApiResult =
        execute(
            "POST",
            "/v1/pair/approve",
            token = accessToken,
            body = JSONObject()
                .put("sessionId", sessionId)
                .put("encryptedSyncKey", encryptedSyncKey)
                .put("pairingCodeHash", pairingCodeHash),
        )

    fun listDevices(accessToken: String): ApiResult =
        execute("GET", "/v1/devices", token = accessToken)

    fun renameDevice(accessToken: String, deviceId: String, deviceName: String): ApiResult =
        execute(
            "PATCH",
            "/v1/devices/$deviceId",
            token = accessToken,
            body = JSONObject().put("deviceName", deviceName),
        )

    fun revokeDevice(accessToken: String, deviceId: String): ApiResult =
        execute("DELETE", "/v1/devices/$deviceId", token = accessToken)

    fun pushSync(accessToken: String, clientNowMs: Long, records: JSONArray): ApiResult =
        execute(
            "POST",
            "/v1/sync/push",
            token = accessToken,
            body = JSONObject()
                .put("clientNowMs", clientNowMs)
                .put("records", records),
        )

    fun pullSync(accessToken: String, sinceSeq: Int, limit: Int = 200): ApiResult =
        execute("GET", "/v1/sync/pull?since=$sinceSeq&limit=$limit", token = accessToken)

    fun getQueue(accessToken: String): ApiResult =
        execute("GET", "/v1/sync/queue", token = accessToken)

    fun postQueue(accessToken: String, expectedRevision: Int, encryptedPayload: String): ApiResult =
        execute(
            "POST",
            "/v1/sync/queue",
            token = accessToken,
            body = JSONObject()
                .put("expectedRevision", expectedRevision)
                .put("payload", encryptedPayload),
        )
}
