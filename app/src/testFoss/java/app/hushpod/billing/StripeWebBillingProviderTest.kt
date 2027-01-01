package app.hushpod.billing

import app.hushpod.automute.desktop.CloudAuthStore
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.desktop.CloudHttpTransport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class StripeWebBillingProviderTest {

    private class FakeAuthStore : CloudAuthStore {
        private var jwt = "jwt-ok"
        private var exp = 2_000_000_000L
        private var cached: String? = null
        override fun getBaseUrl(): String = "https://api.hushpod.app"
        override fun getDeviceId(): String = "dev-1"
        override fun getJwt(): String = jwt
        override fun getJwtExpiresEpochSec(): Long = exp
        override fun setJwt(token: String, expiresAtEpochSec: Long) {
            jwt = token
            exp = expiresAtEpochSec
        }
        override fun getCachedEntitlementJson(): String? = cached
        override fun setCachedEntitlementJson(json: String?) {
            cached = json
        }
        override fun clearAuth() {
            jwt = ""
            exp = 0L
            cached = null
        }
    }

    private fun providerReturningUrl(checkoutUrl: String): StripeWebBillingProvider {
        val transport = object : CloudHttpTransport {
            override suspend fun request(
                method: String,
                url: String,
                bearerToken: String?,
                jsonBody: String?
            ): CloudHttpTransport.HttpResponse {
                return CloudHttpTransport.HttpResponse(
                    code = 200,
                    body = """{"checkoutUrl":"$checkoutUrl"}"""
                )
            }
        }
        val repo = CloudEntitlementRepository(
            store = FakeAuthStore(),
            transport = transport,
            clockEpochSec = { 1_700_000_000L }
        )
        return StripeWebBillingProvider(repo)
    }

    @Test
    fun `rejects non-https and invalid checkout URLs without launching custom tab`() = runTest {
        val invalidUrls = listOf(
            "http://checkout.stripe.com/c/pay/cs_test_123",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "https://",
            "",
            "not-a-url"
        )
        for (url in invalidUrls) {
            var launched = false
            val provider = providerReturningUrl(url)
            val result = provider.executeExternalCheckout(HushCastPlans.PLAN_PLUS) {
                launched = true
            }
            assertFalse("Should not launch custom tab for invalid URL: $url", launched)
            assertTrue("Expected Failure for URL: $url, got $result", result is PurchaseResult.Failure)
        }
    }

    @Test
    fun `accepts valid https checkout URL and launches custom tab`() = runTest {
        var launchedUrl: String? = null
        val provider = providerReturningUrl("HTTPS://checkout.stripe.com/c/pay/cs_test_123")
        val result = provider.executeExternalCheckout(HushCastPlans.PLAN_PLUS) {
            launchedUrl = it
        }
        assertEquals("HTTPS://checkout.stripe.com/c/pay/cs_test_123", launchedUrl)
        assertTrue(result is PurchaseResult.PendingExternalCheckout)
        assertEquals(
            "HTTPS://checkout.stripe.com/c/pay/cs_test_123",
            (result as PurchaseResult.PendingExternalCheckout).checkoutUrl
        )
    }

    @Test
    fun `a running Stripe plan is managed and switched on its own page`() {
        val provider = providerReturningUrl("https://checkout.stripe.com/x")
        val plus = CloudEntitlementState(planId = "plus", status = "ACTIVE", provider = "STRIPE", includedSeconds = 10, remainingSeconds = 10)
        assertTrue(provider.canManage(plus) && provider.switchesOnManagePage(plus))
        val onHold = plus.copy(planId = "free", status = "ON_HOLD", remainingSeconds = 0)
        assertTrue(provider.canManage(onHold) && provider.switchesOnManagePage(onHold))

        val ended = plus.copy(planId = "free", status = "EXPIRED", remainingSeconds = 0)
        assertFalse(provider.canManage(ended) || provider.switchesOnManagePage(ended))
        val onlyHours = plus.copy(planId = "topup", topupSeconds = 10)
        assertFalse("bought hours are no plan to switch", provider.switchesOnManagePage(onlyHours))
        val never = CloudEntitlementState()
        assertFalse(provider.canManage(never) || provider.switchesOnManagePage(never))
    }

    @Test
    fun `the free week is not offered a second time`() {
        val plans = HushCastPlans.defaultPlans.map { it.copy(trialDays = 7) }
        val used = CloudEntitlementState(provider = "STRIPE")
        val none = CloudEntitlementState()
        fun offered(entitlement: CloudEntitlementState, playDecides: Boolean, phoneHadTrial: Boolean) =
            plans.withoutUsedTrial(entitlement, playDecides, phoneHadTrial)
        assertTrue(offered(used, playDecides = false, phoneHadTrial = false).all { it.trialDays == null })
        assertEquals(plans, offered(none, playDecides = false, phoneHadTrial = false))
        assertEquals(plans, offered(used, playDecides = true, phoneHadTrial = false))
        listOf(true, false).forEach { play ->
            assertTrue(offered(none, playDecides = play, phoneHadTrial = true).all { it.trialDays == null })
        }
    }

    private val trial = """"planId":"plus","status":"ACTIVE","provider":"STRIPE","isTrial":true,"includedSeconds":10,"remainingSeconds":0"""
    private val running = """"planId":"plus","status":"ACTIVE","provider":"STRIPE","isTrial":false,"includedSeconds":10,"remainingSeconds":10"""

    /** Answers start-now with each of [answers] in turn (null: no connection), and says the plan is [plan] when asked. */
    private inner class StartServer(private vararg val answers: Pair<Int, String>?, private val plan: String = trial) : CloudHttpTransport {
        val bodies = mutableListOf<String?>()
        override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?): CloudHttpTransport.HttpResponse {
            if (url.endsWith("/v1/me/entitlement")) return CloudHttpTransport.HttpResponse(200, "{$plan}")
            assertEquals("https://api.hushpod.app/v1/billing/stripe/start-now", url)
            bodies += jsonBody
            val (code, body) = answers[bodies.size - 1] ?: throw IOException("offline")
            return CloudHttpTransport.HttpResponse(code, body)
        }
        val provider = StripeWebBillingProvider(CloudEntitlementRepository(FakeAuthStore(), this, clockEpochSec = { 1_700_000_000L }))
    }

    private val noPage: (String) -> Unit = { error("opened $it") }

    @Test
    fun `starting a plan early saves the new hours`() = runTest {
        val server = StartServer(200 to """{"result":"started","entitlement":{$running}}""")
        val result = server.provider.startNow("plus", "request-1", openPage = noPage) as PurchaseResult.Success
        assertFalse(result.entitlement.isTrial)
        assertEquals(10, result.entitlement.remainingSeconds)
        assertEquals("""{"planId":"plus","requestId":"request-1"}""", server.bodies.single())
    }

    @Test
    fun `what was asked before the payment is sent along, also when it is repeated`() = runTest {
        val server = StartServer(null, 200 to """{"result":"started","entitlement":{$running}}""")
        server.provider.startNow("plus", "request-1", "Start Standard now?", noPage)
        assertEquals(List(2) { """{"planId":"plus","requestId":"request-1","shownText":"Start Standard now?"}""" }, server.bodies)
    }

    @Test
    fun `a dropped connection repeats the same request once`() = runTest {
        val server = StartServer(null, 200 to """{"result":"started","entitlement":{$running}}""")
        assertTrue(server.provider.startNow("pro", openPage = noPage) is PurchaseResult.Success)
        assertEquals(2, server.bodies.size)
        assertEquals("the same tap", server.bodies[0], server.bodies[1])

        val offline = StartServer(null, null)
        assertEquals(PurchaseProblem.NOT_STARTED, (offline.provider.startNow("pro", openPage = noPage) as PurchaseResult.Failure).problem)
        assertEquals(2, offline.bodies.size)
        val refused = StartServer(502 to "{}")
        assertTrue(refused.provider.startNow("pro", openPage = noPage) is PurchaseResult.Failure)
        assertEquals("an answer is not repeated", 1, refused.bodies.size)
    }

    @Test
    fun `each tap is a new request`() = runTest {
        val server = StartServer(200 to """{"result":"failed","entitlement":{$trial}}""", 200 to """{"result":"failed","entitlement":{$trial}}""")
        repeat(2) { assertEquals(PurchaseResult.Declined, server.provider.startNow("plus", openPage = noPage)) }
        assertFalse(server.bodies[0] == server.bodies[1])
    }

    @Test
    fun `the bank's page opens only over https`() = runTest {
        fun server(url: String) = StartServer(200 to """{"result":"confirm","confirmUrl":"$url","entitlement":{$trial}}""")
        var opened: String? = null
        val asked = server("https://hooks.stripe.com/3ds").provider.startNow("plus") { opened = it }
        assertTrue(asked is PurchaseResult.PendingExternalCheckout)
        assertEquals("https://hooks.stripe.com/3ds", opened)
        assertTrue(server("http://hooks.stripe.com/3ds").provider.startNow("plus", openPage = noPage) is PurchaseResult.Failure)
    }

    @Test
    fun `a trial that ended by itself counts as started`() = runTest {
        val server = StartServer(409 to """{"error":"NO_TRIAL"}""", plan = running)
        assertTrue(server.provider.startNow("plus", openPage = noPage) is PurchaseResult.Success)
    }

    @Test
    fun `waits while the payment is being checked`() = runTest {
        val slow = StartServer(200 to """{"result":"processing","entitlement":{$trial}}""")
        assertTrue(slow.provider.startNow("plus", openPage = noPage) is PurchaseResult.Pending)
        val done = StartServer(200 to """{"result":"processing","entitlement":{$trial}}""", plan = running)
        assertTrue(done.provider.startNow("plus", openPage = noPage) is PurchaseResult.Success)
    }
}
