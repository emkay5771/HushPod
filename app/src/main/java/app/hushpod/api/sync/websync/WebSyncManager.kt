package app.hushpod.api.sync.websync

import android.content.Context
import android.util.Log
import app.hushpod.automute.engine.HushCastPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/** Turning Web Sync on and off, linking a browser, and moving an account from a lost phone. */
class WebSyncManager(
    context: Context,
    private val keyStore: WebSyncKeyStore = WebSyncKeyStore(context),
) {
    private val appContext = context.applicationContext
    private val session by lazy { WebSyncSession(appContext) }

    data class QrPayload(val sessionId: String, val webPubKeyBase64: String) {
        /** Kept out of logs. */
        override fun toString() = "QrPayload"
    }

    /** The code to type in the browser, or why it couldn't be made. */
    data class ApprovalResult(val pairingCode: String?, val expired: Boolean = false)

    enum class EnableProblem { UNREADABLE_KEY, NO_PLAN, FAILED }

    sealed interface EnableResult {
        data class On(val recoveryKey: String) : EnableResult
        data class Failed(val problem: EnableProblem) : EnableResult
    }

    /**
     * Turns Web Sync on. The new key is saved before it's sent, so a lost reply never locks the
     * account: the same key is tried again. A saved key that can't be read is never replaced.
     */
    suspend fun enable(): EnableResult = withContext(Dispatchers.IO) {
        val secret = when (val state = keyStore.loadAccountSecretState()) {
            is WebSyncKeyStore.SecretLoadState.Loaded -> state.secret
            is WebSyncKeyStore.SecretLoadState.Corrupt -> return@withContext EnableResult.Failed(EnableProblem.UNREADABLE_KEY)
            WebSyncKeyStore.SecretLoadState.Missing ->
                keyStore.loadPendingSecret() ?: WebSyncCrypto.generateAccountSecret().also(keyStore::savePendingSecret)
        }
        val tokenHash = WebSyncCrypto.sha256Hex(WebSyncCrypto.deriveAuthToken(secret))
        val res = orNull { session.call { api, token -> api.upgradeAccount(token, tokenHash, deviceName()) } }
        when {
            res?.isSuccess == true -> {
                keyStore.promotePendingSecret()
                turnedOn()
                EnableResult.On(WebSyncCrypto.encodeRecoveryKey(secret))
            }
            res?.code == 403 -> EnableResult.Failed(EnableProblem.NO_PLAN)
            else -> EnableResult.Failed(EnableProblem.FAILED)
        }
    }

    /**
     * Unlinks every browser, deletes the cloud audio kept for them, and stops syncing. The account key
     * stays on the phone, because it's now also this phone's sign-in for the plan. False, and still on,
     * when the browsers couldn't be unlinked or the audio couldn't be deleted.
     */
    suspend fun turnOff(): Boolean {
        val browsers = linkedBrowsers() ?: return false
        if (!browsers.all { unlink(it.id) }) return false
        // Off first, so a scan that finishes now deletes its own copy. The ones still being saved are
        // left for the phone to finish; it deletes them right after.
        keyStore.turnedOff = true
        val savingJobs = HushCastPrefs.getWorkerJobIds(appContext)
        val deleted = orNull { session.call { api, token -> api.deleteCloudAudio(token, savingJobs) } }?.isSuccess == true
        if (!deleted) {
            keyStore.turnedOff = false
            return false
        }
        WebSyncWorker.cancel(appContext)
        keyStore.linkedBrowserNames = emptyList()
        return true
    }

    data class LinkedBrowser(val id: String, val name: String)

    /** Null when the list couldn't be read. */
    suspend fun linkedBrowsers(): List<LinkedBrowser>? {
        val res = orNull { session.call { api, token -> api.listDevices(token) } }?.takeIf { it.isSuccess } ?: return null
        return res.body.optJSONArray("devices")?.objects().orEmpty()
            .filter { it.optString("role") != PRIMARY_PHONE && it.isNull("revokedAt") }
            .map { LinkedBrowser(it.getString("deviceId"), it.optString("deviceName")) }
            .also { list ->
                keyStore.linkedBrowserNames = list.map { it.name }
                if (list.isNotEmpty()) keyStore.recoveryKeyDue = true
            }
    }

    suspend fun unlink(deviceId: String): Boolean {
        val res = orNull { session.call { api, token -> api.revokeDevice(token, deviceId) } } ?: return false
        return res.isSuccess || res.code == 404
    }

    /** What the browser that showed this code calls itself. */
    suspend fun browserName(qr: QrPayload): String? =
        orNull { session.call { api, token -> api.getPairInfo(token, qr.sessionId) } }
            ?.takeIf { it.isSuccess }?.body?.optString("deviceName")?.takeIf { it.isNotBlank() }

    /**
     * Links the browser that showed this code. It gets only the sync key, locked so that no one else
     * can read it, and never the account key.
     */
    suspend fun approveBrowser(qr: QrPayload): ApprovalResult = withContext(Dispatchers.IO) {
        val secret = keyStore.loadAccountSecret() ?: return@withContext ApprovalResult(null)
        val pairingCode = WebSyncCrypto.generatePairingCode()
        val envelope = try {
            WebSyncCrypto.wrapSyncKeyForBrowser(WebSyncCrypto.deriveSyncKey(secret), qr.webPubKeyBase64, qr.sessionId)
        } catch (e: Exception) {
            Log.w("WebSync", "wrapSyncKeyForBrowser failed: ${e.javaClass.simpleName}")
            return@withContext ApprovalResult(null)
        }
        val res = orNull {
            session.call { api, token -> api.approvePair(token, qr.sessionId, envelope, WebSyncCrypto.sha256Hex(pairingCode)) }
        }
        when {
            res?.isSuccess == true -> {
                keyStore.recoveryKeyDue = true
                WebSyncWorker.enqueueNow(appContext)
                ApprovalResult(pairingCode)
            }
            else -> {
                Log.w("WebSync", "approvePair failed: HTTP ${res?.code}")
                ApprovalResult(null, expired = res != null && res.code in setOf(404, 409, 410))
            }
        }
    }

    suspend fun recover(typedKey: String): WebSyncRecovery.Outcome = withContext(Dispatchers.IO) {
        val deviceId = HushCastPrefs.getDeviceId(appContext)
        val server = object : RecoveryServer {
            override suspend fun begin(oldAuthToken: String, afterSeq: Int) = session.api.recoverBegin(oldAuthToken, afterSeq)

            override suspend fun stage(oldAuthToken: String, newAuthTokenHash: String, records: JSONArray, reset: Boolean) =
                session.api.recoverStage(oldAuthToken, newAuthTokenHash, records, reset)

            override suspend fun finish(body: JSONObject) = session.api.recoverFinish(
                body.put("newDeviceId", deviceId).put("newDeviceName", deviceName()),
                // Without a login of its own this phone simply takes over the old account.
                accessToken = orNull { session.token(forceRefresh = true) },
            )

            override suspend fun login(authToken: String) = session.api.loginWithSecret(deviceId, authToken)
        }
        val pending = object : PendingSecret {
            override fun load() = keyStore.loadPendingSecret()
            override fun save(secret: ByteArray) = keyStore.savePendingSecret(secret)
            override fun promote() = keyStore.promotePendingSecret()
        }
        val outcome = WebSyncRecovery(server, pending).recover(typedKey)
        if (outcome is WebSyncRecovery.Outcome.Recovered) {
            keyStore.recoveryKeySaved = false
            keyStore.recoveryKeyLaterAtMs = 0 // This is a new key, so an earlier "Later" doesn't count.
            keyStore.recoveryKeyDue = true
            keyStore.purgeFilesBeforeMs = outcome.recoveredAtMs ?: System.currentTimeMillis()
            // The saved login belongs to this phone's earlier account.
            orNull { session.token(forceRefresh = true) }
            turnedOn()
        }
        outcome
    }

    private fun turnedOn() {
        keyStore.turnedOff = false
        WebSyncTriggers.start(appContext)
        WebSyncWorker.enqueueNow(appContext)
    }

    private suspend fun <T> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("WebSync", "API call failed: ${e.javaClass.simpleName}: ${e.message}")
        null
    }

    companion object {
        const val PRIMARY_PHONE = "primary_phone"
        private const val PUBLIC_KEY_BYTES = 32
        private val LINK = Regex("(?:https://hushpod\\.app/link|hushpod://link)/?#([\\w-]+)\\.([\\w-]+)", RegexOption.IGNORE_CASE)

        fun isBrowserLink(text: String): Boolean =
            text.substringBefore('#').trimEnd('/').lowercase() in setOf("https://hushpod.app/link", "hushpod://link")

        /** Reads a browser's code: the link it shows now, or the JSON that older pages show. */
        fun parseQrPayload(rawText: String): QrPayload? = runCatching {
            val text = rawText.trim()
            val link = LINK.matchEntire(text)
            if (link != null) {
                val (sessionId, key) = link.destructured
                val bytes = Base64.getUrlDecoder().decode(key)
                if (bytes.size == PUBLIC_KEY_BYTES) QrPayload(sessionId, Base64.getEncoder().encodeToString(bytes)) else null
            } else {
                val obj = JSONObject(text)
                val sessionId = obj.optString("s").ifBlank { obj.optString("sessionId") }
                val webPubKey = obj.optString("k").ifBlank { obj.optString("webPubKey") }
                if (sessionId.isBlank() || webPubKey.isBlank()) null else QrPayload(sessionId, webPubKey)
            }
        }.getOrNull()

        fun deviceName(): String = android.os.Build.MODEL.orEmpty().take(64).ifBlank { "Android phone" }
    }
}
