package app.hushpod.api.sync.websync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** How the last sync went, for the settings screen. */
enum class WebSyncStatus { WAITING, OK, FAILED, NO_PLAN, OTHER_SYNC_ON }

/**
 * Android Keystore–backed encrypted storage for the Web Sync Account Secret and sync cursors.
 * The raw 256-bit Account Secret is never stored in plaintext or sent to linked browsers.
 */
class WebSyncKeyStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    sealed class SecretLoadState {
        data object Missing : SecretLoadState()
        data class Loaded(val secret: ByteArray) : SecretLoadState()
        data class Corrupt(val cause: Throwable?) : SecretLoadState()
    }

    fun hasAccountSecret(): Boolean = !prefs.getString(KEY_SECRET_CT, null).isNullOrBlank()

    fun saveAccountSecret(secret: ByteArray) {
        require(secret.size == 32) { "Account secret must be 32 bytes" }
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ct = cipher.doFinal(secret)
        prefs.edit()
            .putString(KEY_SECRET_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_SECRET_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .commit()
    }

    /** Stores a newly generated secret as pending until the server confirms /v1/accounts/upgrade. */
    fun savePendingSecret(secret: ByteArray) {
        require(secret.size == 32) { "Account secret must be 32 bytes" }
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ct = cipher.doFinal(secret)
        prefs.edit()
            .putString(KEY_PENDING_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_PENDING_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .commit()
    }

    fun loadPendingSecret(): ByteArray? = runCatching { decryptPair(KEY_PENDING_IV, KEY_PENDING_CT) }.getOrNull()

    fun promotePendingSecret() {
        val pendingIv = prefs.getString(KEY_PENDING_IV, null) ?: return
        val pendingCt = prefs.getString(KEY_PENDING_CT, null) ?: return
        prefs.edit()
            .putString(KEY_SECRET_IV, pendingIv)
            .putString(KEY_SECRET_CT, pendingCt)
            .remove(KEY_PENDING_IV)
            .remove(KEY_PENDING_CT)
            .commit()
    }

    /** Distinguishes "no secret" from "secret exists but cannot be decrypted" so callers never overwrite. */
    fun loadAccountSecretState(): SecretLoadState {
        val ivB64 = prefs.getString(KEY_SECRET_IV, null)
        val ctB64 = prefs.getString(KEY_SECRET_CT, null)
        if (ivB64.isNullOrBlank() && ctB64.isNullOrBlank()) return SecretLoadState.Missing
        if (ivB64.isNullOrBlank() || ctB64.isNullOrBlank()) return SecretLoadState.Corrupt(null)
        return try {
            val bytes = decryptPair(KEY_SECRET_IV, KEY_SECRET_CT)
                ?: return SecretLoadState.Corrupt(null)
            SecretLoadState.Loaded(bytes)
        } catch (t: Throwable) {
            SecretLoadState.Corrupt(t)
        }
    }

    fun loadAccountSecret(): ByteArray? = (loadAccountSecretState() as? SecretLoadState.Loaded)?.secret

    private fun decryptPair(ivKey: String, ctKey: String): ByteArray? {
        val ivB64 = prefs.getString(ivKey, null) ?: return null
        val ctB64 = prefs.getString(ctKey, null) ?: return null
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key,
            GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)),
        )
        return cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP))
    }

    /** Turned off by the user. The key stays: it's also this phone's sign-in for the plan. */
    var turnedOff: Boolean
        get() = prefs.getBoolean(KEY_TURNED_OFF, false)
        set(value) = prefs.edit().putBoolean(KEY_TURNED_OFF, value).apply()

    val isOn: Boolean get() = hasAccountSecret() && !turnedOff

    var lastSyncAtMs: Long
        get() = prefs.getLong(KEY_LAST_SYNC_AT, 0)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC_AT, value).apply()

    var lastSyncStatus: WebSyncStatus
        get() = WebSyncStatus.entries.firstOrNull { it.name == prefs.getString(KEY_LAST_SYNC_STATUS, null) } ?: WebSyncStatus.WAITING
        set(value) = prefs.edit().putString(KEY_LAST_SYNC_STATUS, value.name).apply()

    /** After a recovery: stored files older than this can't be opened any more and are removed. 0 = nothing to do. */
    var purgeFilesBeforeMs: Long
        get() = prefs.getLong(KEY_PURGE_BEFORE, 0)
        set(value) = prefs.edit().putLong(KEY_PURGE_BEFORE, value).apply()

    var recoveryKeySaved: Boolean
        get() = prefs.getBoolean(KEY_RECOVERY_SAVED, false)
        set(value) = prefs.edit().putBoolean(KEY_RECOVERY_SAVED, value).apply()

    /** Set once there's something to lose: a browser was linked, or the account was moved here. */
    var recoveryKeyDue: Boolean
        get() = prefs.getBoolean(KEY_RECOVERY_DUE, false)
        set(value) = prefs.edit().putBoolean(KEY_RECOVERY_DUE, value).apply()

    /** When "Later" was last chosen for saving the recovery key. 0 = not yet, for this key. */
    var recoveryKeyLaterAtMs: Long
        get() = prefs.getLong(KEY_RECOVERY_LATER_AT, 0)
        set(value) = prefs.edit().putLong(KEY_RECOVERY_LATER_AT, value).apply()

    /** The browsers that were linked when the list was last read, for the Settings row. */
    var linkedBrowserNames: List<String>
        get() = runCatching { JSONArray(prefs.getString(KEY_BROWSER_NAMES, null)).let { a -> List(a.length(), a::getString) } }
            .getOrDefault(emptyList())
        set(value) = prefs.edit().putString(KEY_BROWSER_NAMES, JSONArray(value).toString()).apply()

    /** Forgets the key and everything else, after the cloud account was deleted. */
    fun clear() {
        prefs.edit().clear().commit()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    /** Registers the HKDF auth-token provider with CloudEntitlementRepository so upgraded accounts keep working (#5). */
    fun registerCloudAuthProvider() {
        app.hushpod.automute.desktop.CloudEntitlementRepository.webSyncAuthTokenProvider = { ctx ->
            val ks = WebSyncKeyStore(ctx)
            val secret = ks.loadAccountSecret() ?: ks.loadPendingSecret()
            secret?.let { WebSyncCrypto.deriveAuthToken(it) }
        }
        app.hushpod.automute.desktop.CloudEntitlementRepository.webSyncSecretPendingProvider = { ctx ->
            val ks = WebSyncKeyStore(ctx)
            !ks.hasAccountSecret() && ks.loadPendingSecret() != null
        }
        app.hushpod.automute.desktop.CloudEntitlementRepository.promotePendingWebSyncSecret = { ctx ->
            WebSyncKeyStore(ctx).promotePendingSecret()
            // The upgrade had worked and only its reply was lost, so Web Sync is on from here.
            WebSyncTriggers.start(ctx)
            WebSyncWorker.enqueueNow(ctx)
        }
        app.hushpod.automute.desktop.CloudEntitlementRepository.onCloudAccountDeleted = { ctx ->
            WebSyncWorker.cancel(ctx)
            WebSyncKeyStore(ctx).clear()
            WebSyncWorker.stateStore(ctx).delete()
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "hushpod_web_sync_master_v1"
        private const val PREFS_NAME = "hushpod_web_sync_secure"
        private const val KEY_SECRET_IV = "secret_iv"
        private const val KEY_SECRET_CT = "secret_ct"
        private const val KEY_PENDING_IV = "pending_secret_iv"
        private const val KEY_PENDING_CT = "pending_secret_ct"
        private const val KEY_TURNED_OFF = "turned_off"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
        private const val KEY_PURGE_BEFORE = "purge_files_before"
        private const val KEY_RECOVERY_SAVED = "recovery_key_saved"
        private const val KEY_RECOVERY_DUE = "recovery_key_due"
        private const val KEY_RECOVERY_LATER_AT = "recovery_key_later_at"
        private const val KEY_BROWSER_NAMES = "linked_browser_names"
    }
}

private const val RECOVERY_KEY_REMINDER_GAP_MS = 3 * 24 * 60 * 60 * 1000L

/** "Later" is respected for three days. A time in the future means the clock was changed, so it doesn't count. */
internal fun mayRemindAboutRecoveryKey(laterAtMs: Long, nowMs: Long): Boolean =
    laterAtMs <= 0 || laterAtMs > nowMs || nowMs - laterAtMs >= RECOVERY_KEY_REMINDER_GAP_MS
