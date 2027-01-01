package app.hushpod.automute.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import app.hushpod.automute.engine.HushCastPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@Serializable
data class CloudEntitlementState(
    val planId: String = "free",
    val status: String = "EXPIRED",
    val provider: String = "NONE",
    val isTrial: Boolean = false,
    val autoRenewing: Boolean = false,
    val periodEndEpochSec: Long? = null,
    val memberSinceEpochSec: Long? = null,
    val includedSeconds: Int = 0,
    val usedSeconds: Int = 0,
    val topupSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val isStale: Boolean = false,
    val lastSyncedEpochSec: Long = 0L,
    val errorMessage: String? = null,
    /** A plan without hours until its late payment goes through. [planId] is then "free", or "topup" with bought hours. */
    val onHoldPlanId: String? = null,
    /** The free trial didn't start because its card already had one. Nothing was charged. */
    val trialRefused: Boolean = false
) {
    val totalAvailableSeconds: Int
        get() = (includedSeconds + topupSeconds).coerceAtLeast(0)

    val hasActiveCloudAccess: Boolean
        get() = (status == "ACTIVE" || status == "GRACE") && remainingSeconds > 0

    val isGrace: Boolean
        get() = status == "GRACE"

    /**
     * The last payment failed. A stale plan doesn't count: offline, it only means the month is over and the
     * app couldn't ask yet.
     */
    val isLate: Boolean
        get() = !isStale && (status == "GRACE" || status == "ON_HOLD" || onHoldPlanId != null)

    val isQuotaExhausted: Boolean
        get() = (status == "ACTIVE" || status == "GRACE") && remainingSeconds <= 0

    /** Has a plan, also when this month's hours are used up. */
    val hasPlan: Boolean
        get() = hasActiveCloudAccess || isQuotaExhausted
}

@Serializable
data class DeviceAuthRequest(
    val deviceId: String,
    val integrityToken: String? = null
)

@Serializable
data class SecretAuthRequest(
    val deviceId: String,
    val authToken: String
)

@Serializable
data class DeviceAuthResponse(
    val accessToken: String,
    val userId: String,
    val expiresAtEpochSec: Long
)

@Serializable
data class EntitlementResponseDto(
    val planId: String = "free",
    val status: String = "EXPIRED",
    val provider: String = "NONE",
    val isTrial: Boolean = false,
    val autoRenewing: Boolean = false,
    val periodEndEpochSec: Long? = null,
    val memberSinceEpochSec: Long? = null,
    val includedSeconds: Int = 0,
    val usedSeconds: Int = 0,
    val topupSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val onHoldPlanId: String? = null,
    val trialRefused: Boolean = false
)

@Serializable
data class ServerPlanDto(
    val id: String,
    val title: String = "",
    val subtitle: String = "",
    val priceLabel: String = "",
    val hoursLabel: String = "",
    val kind: String = "SUBSCRIPTION",
    val playProductId: String? = null,
    val includedSeconds: Int = 0,
    val trialDays: Int = 0,
    val trialSeconds: Int = 0,
    val recommended: Boolean = false,
    val badge: String? = null
)

@Serializable
data class PlansCatalogResponseDto(
    val plans: List<ServerPlanDto> = emptyList()
)

@Serializable
data class DeletionCodeResponseDto(
    val userId: String,
    val deletionCode: String
)

@Serializable
data class PlayVerifyRequest(
    val purchaseToken: String,
    val productId: String
)

@Serializable
data class StripeCheckoutRequest(
    val planId: String,
    /** Only while a free trial is possible. Stripe's page then leaves it out when the phone had one. */
    val phoneCode: String? = null
)

@Serializable
data class StripeCheckoutResponse(
    val checkoutUrl: String
)

@Serializable
data class StripePortalResponse(
    val portalUrl: String
)

/** A plan that was bought through Stripe and hasn't ended, as Stripe sees it now. */
@Serializable
data class StripePlan(
    val planId: String,
    val status: String,
    val isTrial: Boolean = false,
    /** It will charge again. */
    val renews: Boolean = false,
    val endsEpochSec: Long? = null
) {
    /** The last payment didn't go through, or the plan is on hold for it. */
    val isUnpaid: Boolean get() = status != "ACTIVE"
}

@Serializable
private data class StripePlanResponse(val plan: StripePlan? = null)

/** Billing answers can carry the account's plan as it is after the call. */
@Serializable
private data class WithEntitlement(val entitlement: EntitlementResponseDto? = null)

@Serializable
private data class CloudErrorBody(val message: String? = null)

@Serializable
data class DeleteAccountResponse(
    val deleted: Boolean = false
)

open class CloudApiException(
    val statusCode: Int,
    message: String
) : IllegalStateException(message)

/** The account wasn't deleted, because its plan would have kept charging. */
class PlanNotCanceledException(statusCode: Int) : CloudApiException(statusCode, "The plan couldn't be canceled")

@Serializable
private data class TrialPhoneRequest(val phoneCode: String)

@Serializable
private data class TrialPhoneResponse(val hadTrial: Boolean = false)

interface CloudAuthStore {
    fun getBaseUrl(): String
    fun getDeviceId(): String
    fun getUserId(): String? = null
    fun setUserId(userId: String?) {}
    fun getWebSyncAuthToken(): String? = null
    fun isWebSyncSecretPending(): Boolean = false
    fun promotePendingWebSyncSecret() {}
    fun getJwt(): String
    fun getJwtExpiresEpochSec(): Long
    fun setJwt(token: String, expiresAtEpochSec: Long)
    fun getCachedEntitlementJson(): String?
    fun setCachedEntitlementJson(json: String?)
    fun clearAuth()

    /** Stands for this phone when it asks for a free trial. Null when there is nothing to make it from. */
    fun getTrialPhoneCode(): String? = null
    /** The server already knows that this phone had its free trial. */
    fun isTrialPhoneCounted(): Boolean = false
    fun setTrialPhoneCounted() {}
}

class PrefsCloudAuthStore(context: Context) : CloudAuthStore {
    private val appContext = context.applicationContext

    override fun getBaseUrl(): String = HushCastPrefs.getCloudBaseUrl(appContext)
    override fun getDeviceId(): String = HushCastPrefs.getDeviceId(appContext)
    override fun getUserId(): String? = HushCastPrefs.getCloudUserId(appContext)
    override fun setUserId(userId: String?) = HushCastPrefs.setCloudUserId(appContext, userId)
    override fun getWebSyncAuthToken(): String? = CloudEntitlementRepository.webSyncAuthTokenProvider?.invoke(appContext)
    override fun isWebSyncSecretPending(): Boolean =
        CloudEntitlementRepository.webSyncSecretPendingProvider?.invoke(appContext) ?: false
    override fun promotePendingWebSyncSecret() {
        CloudEntitlementRepository.promotePendingWebSyncSecret?.invoke(appContext)
    }
    override fun getJwt(): String = HushCastPrefs.getCloudJwt(appContext)
    override fun getJwtExpiresEpochSec(): Long = HushCastPrefs.getCloudJwtExpiresEpochSec(appContext)
    override fun setJwt(token: String, expiresAtEpochSec: Long) =
        HushCastPrefs.setCloudJwt(appContext, token, expiresAtEpochSec)

    override fun getCachedEntitlementJson(): String? = HushCastPrefs.getCachedEntitlementJson(appContext)
    override fun setCachedEntitlementJson(json: String?) = HushCastPrefs.setCachedEntitlementJson(appContext, json)
    /**
     * Android gives each app its own ID, which stays the same after a reinstall and changes with a factory
     * reset. Only a code made from it leaves the phone, and the code can't be turned back into the ID.
     */
    @SuppressLint("HardwareIds")
    override fun getTrialPhoneCode(): String? =
        Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() }
            ?.let { trialPhoneCode(it) }

    override fun isTrialPhoneCounted(): Boolean = HushCastPrefs.isTrialPhoneCounted(appContext)
    override fun setTrialPhoneCounted() = HushCastPrefs.setTrialPhoneCounted(appContext)

    override fun clearAuth() {
        HushCastPrefs.clearCloudAuth(appContext, clearDeviceId = false)
        CloudEntitlementRepository.onCloudAccountDeleted?.invoke(appContext)
    }
}

internal fun trialPhoneCode(androidId: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest("hushpod free trial:$androidId".toByteArray())
        .joinToString("") { "%02x".format(it) }

interface CloudHttpTransport {
    data class HttpResponse(val code: Int, val body: String)

    suspend fun request(
        method: String,
        url: String,
        bearerToken: String? = null,
        jsonBody: String? = null
    ): HttpResponse
}

object HttpUrlConnectionCloudTransport : CloudHttpTransport {
    override suspend fun request(
        method: String,
        url: String,
        bearerToken: String?,
        jsonBody: String?
    ): CloudHttpTransport.HttpResponse = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 30_000
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            CloudHttpTransport.HttpResponse(code = code, body = body)
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Manages anonymous device JWT authentication, entitlement syncing, trial activation,
 * Play/Stripe verification calls, local grace cache, and cloud account deletion.
 */
class CloudEntitlementRepository(
    private val store: CloudAuthStore,
    private val transport: CloudHttpTransport = HttpUrlConnectionCloudTransport,
    private val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    constructor(context: Context) : this(PrefsCloudAuthStore(context))

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val authMutex = Mutex()

    private val _entitlementState = MutableStateFlow(loadInitialCachedState())
    val entitlementState: StateFlow<CloudEntitlementState> = _entitlementState.asStateFlow()

    private val _phoneHadTrial = MutableStateFlow(false)

    /** This phone has already had its free trial, maybe on another account. See [checkPhoneTrial]. */
    val phoneHadTrial: StateFlow<Boolean> = _phoneHadTrial.asStateFlow()

    private fun loadInitialCachedState(): CloudEntitlementState {
        val raw = store.getCachedEntitlementJson() ?: return CloudEntitlementState()
        return runCatching { json.decodeFromString<CloudEntitlementState>(raw) }
            .getOrDefault(CloudEntitlementState())
    }

    suspend fun ensureValidToken(
        forceRefresh: Boolean = false,
        integrityToken: String? = null
    ): Result<String> = authMutex.withLock {
        val now = clockEpochSec()
        val existing = store.getJwt()
        val expires = store.getJwtExpiresEpochSec()
        if (!forceRefresh && existing.isNotBlank() && expires > now + TOKEN_EXPIRY_LEEWAY_SEC) {
            return@withLock Result.success(existing)
        }
        return@withLock runCatching {
            val baseUrl = store.getBaseUrl().trim().trimEnd('/')
            val deviceId = store.getDeviceId()
            val secretAuthToken = store.getWebSyncAuthToken()?.takeIf { it.isNotBlank() }
            val isPendingSecret = store.isWebSyncSecretPending()

            val resp = if (secretAuthToken != null) {
                val secretResp = requestSecretAuth(baseUrl, deviceId, secretAuthToken)
                if (secretResp.code in 200..299 && isPendingSecret) {
                    // Server accepted the upgrade earlier even though the reply was lost; promote now (#5).
                    store.promotePendingWebSyncSecret()
                }
                if (secretResp.code == 401 && isPendingSecret) {
                    // Server never received the upgrade request for this pending secret; fall back to device login.
                    val req = DeviceAuthRequest(deviceId = deviceId, integrityToken = integrityToken)
                    transport.request(
                        method = "POST",
                        url = "$baseUrl/v1/auth/device",
                        bearerToken = null,
                        jsonBody = json.encodeToString(req)
                    )
                } else {
                    secretResp
                }
            } else {
                val req = DeviceAuthRequest(
                    deviceId = deviceId,
                    integrityToken = integrityToken
                )
                val deviceResp = transport.request(
                    method = "POST",
                    url = "$baseUrl/v1/auth/device",
                    bearerToken = null,
                    jsonBody = json.encodeToString(req)
                )
                if (deviceResp.code == 403 && deviceResp.body.contains("ACCOUNT_UPGRADED")) {
                    val retrySecret = store.getWebSyncAuthToken()?.takeIf { it.isNotBlank() }
                        ?: throw CloudApiException(
                            deviceResp.code,
                            "Account requires Web Sync secret auth (HTTP 403): ${deviceResp.body}"
                        )
                    requestSecretAuth(baseUrl, deviceId, retrySecret)
                } else {
                    deviceResp
                }
            }

            if (resp.code !in 200..299) {
                throw CloudApiException(resp.code, "Device auth failed (HTTP ${resp.code}): ${resp.body}")
            }
            val parsed = json.decodeFromString<DeviceAuthResponse>(resp.body)
            store.setUserId(parsed.userId)
            store.setJwt(parsed.accessToken, parsed.expiresAtEpochSec)
            parsed.accessToken
        }
    }

    private suspend fun requestSecretAuth(
        baseUrl: String,
        deviceId: String,
        authToken: String
    ): CloudHttpTransport.HttpResponse {
        val req = SecretAuthRequest(deviceId = deviceId, authToken = authToken)
        return transport.request(
            method = "POST",
            url = "$baseUrl/v1/auth/secret",
            bearerToken = null,
            jsonBody = json.encodeToString(req)
        )
    }

    fun getUserId(): String? = store.getUserId()

    suspend fun fetchPlans(): Result<List<ServerPlanDto>> = runCatchingCancellable {
        val baseUrl = store.getBaseUrl().trim().trimEnd('/')
        val resp = transport.request(
            method = "GET",
            url = "$baseUrl/v1/plans",
            bearerToken = null,
            jsonBody = null
        )
        if (resp.code !in 200..299) {
            throw CloudApiException(resp.code, "Plans fetch failed (HTTP ${resp.code}): ${resp.body}")
        }
        json.decodeFromString<PlansCatalogResponseDto>(resp.body).plans
    }

    suspend fun rotateDeletionCode(): Result<DeletionCodeResponseDto> = runCatchingCancellable {
        val resp = executeAuthenticated("POST", "/v1/me/deletion-code/rotate", jsonBody = "{}")
        if (resp.code !in 200..299) {
            throw CloudApiException(resp.code, "Deletion code rotation failed (HTTP ${resp.code}): ${resp.body}")
        }
        json.decodeFromString<DeletionCodeResponseDto>(resp.body)
    }

    suspend fun refreshEntitlement(): Result<CloudEntitlementState> {
        return try {
            val resp = executeAuthenticated("GET", "/v1/me/entitlement")
            if (resp.code !in 200..299) {
                throw CloudApiException(resp.code, "Entitlement refresh failed (HTTP ${resp.code}): ${resp.body}")
            }
            val dto = json.decodeFromString<EntitlementResponseDto>(resp.body)
            val fresh = dto.toState(clockEpochSec())
            persistState(fresh)
            countTrialPhone(fresh)
            Result.success(fresh)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val fallback = applyGraceFallback(_entitlementState.value, t.message)
            if (fallback != null) {
                persistState(fallback)
            }
            Result.failure(t)
        }
    }

    /** Asks the server whether this phone has had its free trial. During a trial, this also counts the phone. */
    suspend fun checkPhoneTrial(): Result<Boolean> = runCatchingCancellable {
        val code = store.getTrialPhoneCode() ?: return@runCatchingCancellable false
        val resp = executeAuthenticated("POST", "/v1/me/trial-phone", json.encodeToString(TrialPhoneRequest(code)))
        if (resp.code !in 200..299) throw CloudApiException(resp.code, "Trial check failed (HTTP ${resp.code})")
        val hadTrial = json.decodeFromString<TrialPhoneResponse>(resp.body).hadTrial
        if (hadTrial) store.setTrialPhoneCounted()
        _phoneHadTrial.value = hadTrial
        hadTrial
    }

    /**
     * For right before a free trial is bought. True when the phone turns out to have had one while the
     * screen still offered it. Without an answer the trial goes ahead.
     */
    suspend fun trialIsNoLongerFree(): Boolean = !phoneHadTrial.value && checkPhoneTrial().getOrDefault(false)

    /** When this fails, the next refresh tries again. */
    private suspend fun countTrialPhone(state: CloudEntitlementState) {
        if (state.isTrial && !store.isTrialPhoneCounted()) checkPhoneTrial()
    }

    suspend fun activateTrialIfEligible(): Result<CloudEntitlementState> = runCatchingCancellable {
        val resp = executeAuthenticated("POST", "/v1/me/trial", jsonBody = "{}")
        if (resp.code !in 200..299) {
            throw CloudApiException(resp.code, "Trial activation failed (HTTP ${resp.code}): ${resp.body}")
        }
        val dto = json.decodeFromString<EntitlementResponseDto>(resp.body)
        val fresh = dto.toState(clockEpochSec())
        persistState(fresh)
        fresh
    }

    suspend fun verifyPlayPurchase(
        purchaseToken: String,
        productId: String
    ): Result<CloudEntitlementState> = runCatchingCancellable {
        val body = json.encodeToString(PlayVerifyRequest(purchaseToken = purchaseToken, productId = productId))
        val resp = executeAuthenticated("POST", "/v1/billing/play/verify", jsonBody = body)
        if (resp.code !in 200..299) {
            throw billingError(resp, "Play purchase verification failed")
        }
        val dto = json.decodeFromString<EntitlementResponseDto>(resp.body)
        val fresh = dto.toState(clockEpochSec())
        persistState(fresh)
        countTrialPhone(fresh)
        fresh
    }

    suspend fun createStripeCheckoutUrl(planId: String): Result<String> = runCatchingCancellable {
        val body = json.encodeToString(
            StripeCheckoutRequest(planId, store.getTrialPhoneCode().takeIf { entitlementState.value.provider == "NONE" })
        )
        val resp = executeAuthenticated("POST", "/v1/billing/stripe/checkout", jsonBody = body)
        if (resp.code !in 200..299) {
            throw billingError(resp, "Stripe checkout failed")
        }
        val parsed = json.decodeFromString<StripeCheckoutResponse>(resp.body)
        parsed.checkoutUrl
    }

    /**
     * Stripe's page for changing or canceling the plan, or only for adding a card. The link only works for
     * a short time.
     */
    suspend fun createStripePortalUrl(toAddCard: Boolean = false): Result<String> = runCatchingCancellable {
        val body = if (toAddCard) """{"page":"card"}""" else "{}"
        val resp = executeAuthenticated("POST", "/v1/billing/stripe/portal", jsonBody = body)
        if (resp.code !in 200..299) throw billingError(resp, "Billing page failed")
        json.decodeFromString<StripePortalResponse>(resp.body).portalUrl
    }

    /**
     * The Stripe plan that hasn't ended, or null. [entitlementState] can't answer that: with a plan on hold
     * and top-up hours left, it only names the hours.
     */
    suspend fun fetchStripePlan(): Result<StripePlan?> = runCatchingCancellable {
        val resp = executeAuthenticated("GET", "/v1/billing/stripe/plan")
        if (resp.code !in 200..299) throw billingError(resp, "Plan check failed")
        json.decodeFromString<StripePlanResponse>(resp.body).plan
    }

    /** A paid plan then runs until its end date, and an unpaid one ends now. Returns what is left. */
    suspend fun turnOffStripeRenewal(): Result<StripePlan?> = billingCall("/v1/billing/stripe/renewal-off", "{}")
        .mapCatching { json.decodeFromString<StripePlanResponse>(it).plan }

    /** For billing calls that only one version of the app makes. Saves the plan when the answer has it. */
    suspend fun billingCall(path: String, jsonBody: String): Result<String> = runCatchingCancellable {
        val resp = executeAuthenticated("POST", path, jsonBody = jsonBody)
        if (resp.code !in 200..299) throw billingError(resp, "Billing call failed")
        json.decodeFromString<WithEntitlement>(resp.body).entitlement?.let { persistState(it.toState(clockEpochSec())) }
        resp.body
    }

    /** Shows the server's own sentence, which is written for people, when it sent one. */
    private fun billingError(resp: CloudHttpTransport.HttpResponse, what: String): CloudApiException {
        val message = runCatching { json.decodeFromString<CloudErrorBody>(resp.body).message }.getOrNull()
        return CloudApiException(resp.code, message?.takeIf { it.isNotBlank() } ?: "$what (HTTP ${resp.code})")
    }

    suspend fun deleteCloudAccount(): Result<Unit> = runCatchingCancellable {
        val resp = executeAuthenticated("DELETE", "/v1/me")
        if (resp.code !in 200..299) {
            if (resp.body.contains("PLAN_NOT_CANCELED")) throw PlanNotCanceledException(resp.code)
            throw CloudApiException(resp.code, "Account deletion failed (HTTP ${resp.code}): ${resp.body}")
        }
        store.clearAuth()
        _entitlementState.value = CloudEntitlementState()
    }

    private suspend fun executeAuthenticated(
        method: String,
        path: String,
        jsonBody: String? = null
    ): CloudHttpTransport.HttpResponse {
        val baseUrl = store.getBaseUrl().trim().trimEnd('/')
        var token = ensureValidToken(forceRefresh = false).getOrThrow()
        var resp = transport.request(method, "$baseUrl$path", bearerToken = token, jsonBody = jsonBody)
        if (resp.code == 401) {
            token = ensureValidToken(forceRefresh = true).getOrThrow()
            resp = transport.request(method, "$baseUrl$path", bearerToken = token, jsonBody = jsonBody)
        }
        return resp
    }

    private fun persistState(state: CloudEntitlementState) {
        _entitlementState.value = state
        store.setCachedEntitlementJson(json.encodeToString(state))
    }

    private fun applyGraceFallback(
        cached: CloudEntitlementState,
        errorMessage: String?
    ): CloudEntitlementState? {
        if (cached.status != "ACTIVE" && cached.status != "GRACE") return null
        val now = clockEpochSec()
        val end = cached.periodEndEpochSec
        val withinGrace = end == null || now <= end + OFFLINE_GRACE_WINDOW_SEC
        if (!withinGrace) {
            return cached.copy(
                status = "EXPIRED",
                isStale = true,
                errorMessage = errorMessage
            )
        }
        val nextStatus = if (end != null && now > end) "GRACE" else cached.status
        return cached.copy(
            status = nextStatus,
            isStale = true,
            errorMessage = errorMessage
        )
    }

    private fun EntitlementResponseDto.toState(nowEpochSec: Long): CloudEntitlementState =
        CloudEntitlementState(
            planId = planId,
            status = status,
            provider = provider,
            // The server keeps the trial's hours until the first payment, but the trial itself is over.
            isTrial = isTrial && status != "GRACE" && status != "ON_HOLD",
            autoRenewing = autoRenewing,
            periodEndEpochSec = periodEndEpochSec,
            memberSinceEpochSec = memberSinceEpochSec,
            includedSeconds = includedSeconds,
            usedSeconds = usedSeconds,
            topupSeconds = topupSeconds,
            remainingSeconds = remainingSeconds,
            isStale = false,
            lastSyncedEpochSec = nowEpochSec,
            errorMessage = null,
            onHoldPlanId = onHoldPlanId,
            trialRefused = trialRefused
        )

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Result.failure(t)
    }

    companion object {
        private const val TOKEN_EXPIRY_LEEWAY_SEC = 60L
        private const val OFFLINE_GRACE_WINDOW_SEC = 72L * 3600L

        /**
         * Hook registered by `:app` so `PrefsCloudAuthStore` returns the HKDF-derived auth token
         * from the saved (or pending) Web Sync Account Secret without creating a circular dependency.
         */
        @Volatile
        var webSyncAuthTokenProvider: ((Context) -> String?)? = null

        @Volatile
        var webSyncSecretPendingProvider: ((Context) -> Boolean)? = null

        @Volatile
        var promotePendingWebSyncSecret: ((Context) -> Unit)? = null

        /** The deleted account's key can't sign in again; keeping it would block a new account. */
        @Volatile
        var onCloudAccountDeleted: ((Context) -> Unit)? = null
    }
}
