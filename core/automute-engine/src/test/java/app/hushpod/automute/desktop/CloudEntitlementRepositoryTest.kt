package app.hushpod.automute.desktop

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class CloudEntitlementRepositoryTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String

    private val authCalls = AtomicInteger(0)
    private var currentToken = "jwt-token-1"
    private var failNextEntitlementWith401 = false
    private var currentEntitlementJson = """
        {
          "planId": "free",
          "status": "EXPIRED",
          "provider": "NONE",
          "periodEndEpochSec": null,
          "includedSeconds": 0,
          "usedSeconds": 0,
          "topupSeconds": 0,
          "remainingSeconds": 0
        }
    """.trimIndent()

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/auth/device") { ex ->
            authCalls.incrementAndGet()
            val body = ex.requestBody.bufferedReader().readText()
            assertTrue(body.contains("device-uuid-123"))
            val resp = """{"accessToken":"$currentToken","userId":"usr_1","expiresAtEpochSec":2000000000}"""
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/me/entitlement") { ex ->
            if (failNextEntitlementWith401) {
                failNextEntitlementWith401 = false
                val bytes = """{"error":"UNAUTHORIZED"}""".toByteArray()
                ex.sendResponseHeaders(401, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
                return@createContext
            }
            val auth = ex.requestHeaders.getFirst("Authorization")
            assertEquals("Bearer $currentToken", auth)
            val bytes = currentEntitlementJson.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/me/trial") { ex ->
            assertEquals("POST", ex.requestMethod)
            val resp = """
                {
                  "planId": "trial",
                  "status": "ACTIVE",
                  "provider": "TRIAL",
                  "periodEndEpochSec": 1900000000,
                  "includedSeconds": 14400,
                  "usedSeconds": 0,
                  "topupSeconds": 0,
                  "remainingSeconds": 14400
                }
            """.trimIndent()
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/billing/play/verify") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            assertTrue(body.contains("play-tok-999"))
            assertTrue(body.contains("hushcast_plus_monthly"))
            val resp = """
                {
                  "planId": "plus",
                  "status": "ACTIVE",
                  "provider": "PLAY",
                  "periodEndEpochSec": 1900000000,
                  "includedSeconds": 90000,
                  "usedSeconds": 0,
                  "topupSeconds": 0,
                  "remainingSeconds": 90000
                }
            """.trimIndent()
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/billing/stripe/checkout") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            assertTrue(body.contains("pro"))
            val resp = """{"checkoutUrl":"https://checkout.stripe.com/c/pay/cs_test_123"}"""
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/v1/me") { ex ->
            assertEquals("DELETE", ex.requestMethod)
            val resp = """{"deleted":true}"""
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private class InMemoryAuthStore(private val url: String) : CloudAuthStore {
        private var jwt = ""
        private var exp = 0L
        private var cachedJson: String? = null
        override fun getBaseUrl(): String = url
        override fun getDeviceId(): String = "device-uuid-123"
        override fun getJwt(): String = jwt
        override fun getJwtExpiresEpochSec(): Long = exp
        override fun setJwt(token: String, expiresAtEpochSec: Long) {
            jwt = token
            exp = expiresAtEpochSec
        }
        override fun getCachedEntitlementJson(): String? = cachedJson
        override fun setCachedEntitlementJson(json: String?) {
            cachedJson = json
        }
        override fun clearAuth() {
            jwt = ""
            exp = 0L
            cachedJson = null
        }
    }

    @Test
    fun `device auth, trial activation, play verify, stripe checkout, and delete account`() = runBlocking {
        val store = InMemoryAuthStore(baseUrl)
        val repo = CloudEntitlementRepository(store = store, clockEpochSec = { 1_700_000_000L })

        val initial = repo.refreshEntitlement().getOrThrow()
        assertEquals("free", initial.planId)
        assertFalse(initial.hasActiveCloudAccess)
        assertEquals(1, authCalls.get())

        val trial = repo.activateTrialIfEligible().getOrThrow()
        assertEquals("trial", trial.planId)
        assertEquals(14400, trial.remainingSeconds)
        assertTrue(trial.hasActiveCloudAccess)

        val verified = repo.verifyPlayPurchase("play-tok-999", "hushcast_plus_monthly").getOrThrow()
        assertEquals("plus", verified.planId)
        assertEquals("PLAY", verified.provider)
        assertEquals(90000, verified.includedSeconds)

        val checkoutUrl = repo.createStripeCheckoutUrl("pro").getOrThrow()
        assertEquals("https://checkout.stripe.com/c/pay/cs_test_123", checkoutUrl)

        repo.deleteCloudAccount().getOrThrow()
        assertEquals("", store.getJwt())
        assertNull(store.getCachedEntitlementJson())
        assertEquals("free", repo.entitlementState.value.planId)
        assertFalse(repo.entitlementState.value.hasActiveCloudAccess)
    }

    private class TrialPhone(val store: CloudAuthStore) : CloudAuthStore by store {
        var counted = false
        override fun getTrialPhoneCode() = "c0de"
        override fun isTrialPhoneCounted() = counted
        override fun setTrialPhoneCounted() {
            counted = true
        }
    }

    /** Answers like the server: [asked] has each request about the phone, and [hadTrial] is null without a connection. */
    private class TrialServer(var hadTrial: Boolean?, var onTrial: Boolean = false) : CloudHttpTransport {
        val asked = mutableListOf<String?>()
        override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?): CloudHttpTransport.HttpResponse {
            if (!url.endsWith("/v1/me/trial-phone")) {
                return CloudHttpTransport.HttpResponse(200, """{"planId":"plus","status":"ACTIVE","provider":"STRIPE","isTrial":$onTrial,"remainingSeconds":10}""")
            }
            asked += jsonBody
            val answer = hadTrial ?: throw java.io.IOException("Offline")
            return CloudHttpTransport.HttpResponse(200, """{"hadTrial":$answer}""")
        }
    }

    private fun phone() = TrialPhone(InMemoryAuthStore("https://example.test").apply { setJwt("ok", 2_000_000_000L) })

    @Test
    fun `a phone is counted once its free trial runs, and again only after a failure`() = runBlocking {
        val server = TrialServer(hadTrial = null)
        val store = phone()
        val repo = CloudEntitlementRepository(store, server) { 1_700_000_000L }
        repo.refreshEntitlement().getOrThrow()
        assertEquals("a paid plan doesn't count", 0, server.asked.size)

        server.onTrial = true
        assertTrue("the plan still arrives", repo.refreshEntitlement().getOrThrow().isTrial)
        assertFalse(store.counted)
        server.hadTrial = true
        repeat(3) { repo.refreshEntitlement().getOrThrow() }
        assertTrue(store.counted)
        assertEquals(2, server.asked.size)
        assertEquals("""{"phoneCode":"c0de"}""", server.asked.last())
    }

    @Test
    fun `a trial that is already used is noticed right before buying`() = runBlocking {
        val server = TrialServer(hadTrial = null)
        val repo = CloudEntitlementRepository(phone(), server) { 1_700_000_000L }
        assertFalse("without an answer the trial goes ahead", repo.trialIsNoLongerFree())
        server.hadTrial = false
        assertFalse(repo.trialIsNoLongerFree())
        server.hadTrial = true
        assertTrue(repo.trialIsNoLongerFree())
        assertTrue(repo.phoneHadTrial.value)
        assertFalse("the screen shows it now, so the paid plan can be bought", repo.trialIsNoLongerFree())
    }

    @Test
    fun `Stripe's page gets the phone's code only while a trial is possible`() = runBlocking {
        val sent = mutableListOf<String?>()
        val transport = object : CloudHttpTransport {
            override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?): CloudHttpTransport.HttpResponse {
                if (url.endsWith("/checkout")) sent += jsonBody
                return CloudHttpTransport.HttpResponse(
                    200,
                    if (url.endsWith("/checkout")) """{"checkoutUrl":"https://example.test"}"""
                    else """{"planId":"free","status":"EXPIRED","provider":"STRIPE"}"""
                )
            }
        }
        val repo = CloudEntitlementRepository(phone(), transport) { 1_700_000_000L }
        repo.createStripeCheckoutUrl("plus").getOrThrow()
        repo.refreshEntitlement().getOrThrow()
        repo.createStripeCheckoutUrl("plus").getOrThrow()
        assertEquals(listOf("""{"planId":"plus","phoneCode":"c0de"}""", """{"planId":"plus"}"""), sent)
    }

    @Test
    fun `the phone's own ID isn't sent`() {
        val code = trialPhoneCode("9774d56d682e549c")
        assertTrue(code.matches(Regex("[0-9a-f]{64}")))
        assertFalse("9774d56d" in code)
        assertEquals(code, trialPhoneCode("9774d56d682e549c"))
    }

    @Test
    fun `401 triggers re-auth and retry once`() = runBlocking {
        val store = InMemoryAuthStore(baseUrl)
        store.setJwt("stale-jwt", 2_000_000_000L)
        failNextEntitlementWith401 = true
        currentToken = "fresh-jwt-2"

        val repo = CloudEntitlementRepository(store = store, clockEpochSec = { 1_700_000_000L })
        val res = repo.refreshEntitlement().getOrThrow()
        assertEquals("free", res.planId)
        assertEquals(1, authCalls.get())
        assertEquals("fresh-jwt-2", store.getJwt())
    }

    @Test
    fun `network failure preserves active cached entitlement with stale grace flag`() = runBlocking {
        val store = InMemoryAuthStore(baseUrl)
        val failingTransport = object : CloudHttpTransport {
            override suspend fun request(
                method: String,
                url: String,
                bearerToken: String?,
                jsonBody: String?
            ): CloudHttpTransport.HttpResponse {
                throw java.io.IOException("Offline")
            }
        }
        store.setJwt("jwt-ok", 2_000_000_000L)
        store.setCachedEntitlementJson(
            """{"planId":"plus","status":"ACTIVE","provider":"PLAY","periodEndEpochSec":1700010000,"includedSeconds":90000,"usedSeconds":1000,"topupSeconds":0,"remainingSeconds":89000}"""
        )

        val repo = CloudEntitlementRepository(
            store = store,
            transport = failingTransport,
            clockEpochSec = { 1_700_020_000L } // 10_000s past periodEnd -> within 72h grace
        )
        val result = repo.refreshEntitlement()
        assertTrue(result.isFailure)
        assertTrue(repo.entitlementState.value.isStale)
        assertEquals("GRACE", repo.entitlementState.value.status)
        assertTrue(repo.entitlementState.value.hasActiveCloudAccess)
    }

    @Test
    fun `network failure past 72h grace window transitions active entitlement to EXPIRED`() = runBlocking {
        val store = InMemoryAuthStore(baseUrl)
        val failingTransport = object : CloudHttpTransport {
            override suspend fun request(
                method: String,
                url: String,
                bearerToken: String?,
                jsonBody: String?
            ): CloudHttpTransport.HttpResponse {
                throw java.io.IOException("Offline")
            }
        }
        store.setJwt("jwt-ok", 2_000_000_000L)
        store.setCachedEntitlementJson(
            """{"planId":"plus","status":"ACTIVE","provider":"PLAY","periodEndEpochSec":1700010000,"includedSeconds":90000,"usedSeconds":1000,"topupSeconds":0,"remainingSeconds":89000}"""
        )

        val pastGraceEpoch = 1_700_010_000L + (72L * 3600L) + 1L
        val repo = CloudEntitlementRepository(
            store = store,
            transport = failingTransport,
            clockEpochSec = { pastGraceEpoch }
        )
        val result = repo.refreshEntitlement()
        assertTrue(result.isFailure)
        assertEquals("EXPIRED", repo.entitlementState.value.status)
        assertTrue(repo.entitlementState.value.isStale)
        assertFalse(repo.entitlementState.value.hasActiveCloudAccess)
        assertTrue(store.getCachedEntitlementJson()?.contains("\"status\":\"EXPIRED\"") == true)
    }

    // ---- Signing in with the Web Sync key (item 5) ----

    private class SecretAuthStore(var pending: Boolean) : CloudAuthStore {
        var promoted = 0
        private var jwt = ""
        private var exp = 0L
        override fun getBaseUrl(): String = "https://cloud.test"
        override fun getDeviceId(): String = "device-uuid-123"
        override fun getWebSyncAuthToken(): String = "secret-token"
        override fun isWebSyncSecretPending(): Boolean = pending
        override fun promotePendingWebSyncSecret() {
            promoted++
            pending = false
        }
        override fun getJwt(): String = jwt
        override fun getJwtExpiresEpochSec(): Long = exp
        override fun setJwt(token: String, expiresAtEpochSec: Long) {
            jwt = token
            exp = expiresAtEpochSec
        }
        override fun getCachedEntitlementJson(): String? = null
        override fun setCachedEntitlementJson(json: String?) = Unit
        override fun clearAuth() = Unit
    }

    /** Answers the two sign-in addresses and writes down which were asked. */
    private class SignInServer(private val secretCode: Int, private val deviceCode: Int) : CloudHttpTransport {
        val asked = mutableListOf<String>()
        override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?): CloudHttpTransport.HttpResponse {
            val name = url.substringAfterLast("/")
            asked += name
            val code = if (name == "secret") secretCode else deviceCode
            val body = if (code == 200) """{"accessToken":"from-$name","userId":"u","expiresAtEpochSec":2000000000}""" else """{"error":"NO"}"""
            return CloudHttpTransport.HttpResponse(code, body)
        }
    }

    private fun signIn(store: CloudAuthStore, server: SignInServer) = runBlocking {
        CloudEntitlementRepository(store = store, transport = server, clockEpochSec = { 1_700_000_000L }).ensureValidToken()
    }

    @Test
    fun `waiting key the server already has is kept as the real key`() {
        val store = SecretAuthStore(pending = true)
        val server = SignInServer(secretCode = 200, deviceCode = 403)
        assertEquals("from-secret", signIn(store, server).getOrThrow())
        assertEquals(1, store.promoted)
        assertEquals(listOf("secret"), server.asked)
    }

    @Test
    fun `waiting key the server never got falls back to the device sign-in`() {
        val store = SecretAuthStore(pending = true)
        val server = SignInServer(secretCode = 401, deviceCode = 200)
        assertEquals("from-device", signIn(store, server).getOrThrow())
        assertEquals("the key stays waiting, to be sent again", 0, store.promoted)
        assertEquals(listOf("secret", "device"), server.asked)
    }

    @Test
    fun `refused key in use never falls back to the device sign-in`() {
        val store = SecretAuthStore(pending = false)
        val server = SignInServer(secretCode = 401, deviceCode = 200)
        assertTrue(signIn(store, server).isFailure)
        assertEquals(listOf("secret"), server.asked)
    }

    private fun answering(code: Int, body: String) = CloudEntitlementRepository(
        store = SecretAuthStore(pending = false),
        transport = object : CloudHttpTransport {
            override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?) =
                if (url.contains("/auth/")) CloudHttpTransport.HttpResponse(200, """{"accessToken":"t","userId":"u","expiresAtEpochSec":2000000000}""")
                else CloudHttpTransport.HttpResponse(code, body)
        },
        clockEpochSec = { 1_700_000_000L }
    )

    @Test
    fun `the billing page can open where a card is added`() = runBlocking {
        val bodies = mutableListOf<String?>()
        val repo = CloudEntitlementRepository(
            store = SecretAuthStore(pending = false),
            transport = object : CloudHttpTransport {
                override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?): CloudHttpTransport.HttpResponse {
                    if (url.contains("/auth/")) return CloudHttpTransport.HttpResponse(200, """{"accessToken":"t","userId":"u","expiresAtEpochSec":2000000000}""")
                    bodies += jsonBody
                    return CloudHttpTransport.HttpResponse(200, """{"portalUrl":"https://billing.stripe.com/p/x"}""")
                }
            },
            clockEpochSec = { 1_700_000_000L }
        )
        repo.createStripePortalUrl().getOrThrow()
        repo.createStripePortalUrl(toAddCard = true).getOrThrow()
        assertEquals(listOf("{}", """{"page":"card"}"""), bodies)
    }

    @Test
    fun `billing errors show the server's sentence, never raw data`() = runBlocking {
        assertEquals("https://billing.stripe.com/p/x", answering(200, """{"portalUrl":"https://billing.stripe.com/p/x"}""").createStripePortalUrl().getOrThrow())
        val refused = answering(409, """{"error":"ALREADY_SUBSCRIBED","message":"You already have a plan"}""")
        assertEquals("You already have a plan", refused.createStripeCheckoutUrl("pro").exceptionOrNull()?.message)
        val broken = answering(502, "<html>Bad gateway</html>").verifyPlayPurchase("tok", "p").exceptionOrNull()?.message
        assertEquals("Play purchase verification failed (HTTP 502)", broken)
    }

    @Test
    fun `an account whose plan couldn't be canceled is not deleted`() = runBlocking {
        val error = answering(503, """{"error":"PLAN_NOT_CANCELED","message":"x"}""").deleteCloudAccount().exceptionOrNull()
        assertTrue(error is PlanNotCanceledException)
    }

    @Test
    fun `a Stripe plan is read, and no plan is not an error`() = runBlocking {
        assertNull(answering(200, """{"plan":null}""").fetchStripePlan().getOrThrow())
        val plan = answering(200, """{"plan":{"planId":"plus","status":"ON_HOLD","isTrial":false,"renews":true,"endsEpochSec":9,"later":1}}""")
            .fetchStripePlan().getOrThrow()!!
        assertEquals(StripePlan("plus", "ON_HOLD", renews = true, endsEpochSec = 9), plan)
        assertTrue(plan.isUnpaid)
        assertTrue("an error is not an answer", answering(502, "{}").fetchStripePlan().isFailure)
    }

    @Test
    fun `turning off renewal saves the plan that comes back`() = runBlocking {
        val repo = answering(
            200,
            """{"plan":{"planId":"plus","status":"ACTIVE","renews":false,"endsEpochSec":9},"entitlement":{"planId":"plus","status":"ACTIVE","provider":"STRIPE","autoRenewing":false,"includedSeconds":5,"remainingSeconds":5}}"""
        )
        assertFalse(repo.turnOffStripeRenewal().getOrThrow()!!.renews)
        assertEquals("STRIPE", repo.entitlementState.value.provider)
        assertFalse(repo.entitlementState.value.autoRenewing)
        assertEquals("free", answering(502, "{}").also { assertTrue(it.turnOffStripeRenewal().isFailure) }.entitlementState.value.planId)
    }
}
