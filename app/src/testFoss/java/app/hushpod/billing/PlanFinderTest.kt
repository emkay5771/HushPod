package app.hushpod.billing

import app.hushpod.automute.desktop.CloudAuthStore
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudHttpTransport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class PlanFinderTest {

    private class Store : CloudAuthStore {
        private var cached: String? = null
        override fun getBaseUrl() = "https://api.hushpod.app"
        override fun getDeviceId() = "dev-1"
        override fun getJwt() = "jwt-ok"
        override fun getJwtExpiresEpochSec() = 2_000_000_000L
        override fun setJwt(token: String, expiresAtEpochSec: Long) = Unit
        override fun getCachedEntitlementJson() = cached
        override fun setCachedEntitlementJson(json: String?) {
            cached = json
        }
        override fun clearAuth() = Unit
    }

    private val requests = mutableListOf<String>()

    private fun finder(code: Int, body: String = "{}"): PlanFinder {
        val transport = object : CloudHttpTransport {
            override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?): CloudHttpTransport.HttpResponse {
                requests += "$method ${url.substringAfter(".app")} $jsonBody"
                if (code == 0) throw IOException("offline")
                return CloudHttpTransport.HttpResponse(code, body)
            }
        }
        return PlanFinder(CloudEntitlementRepository(Store(), transport) { 1_700_000_000L })
    }

    @Test
    fun `asks for a code without saying whether there is a plan`() = runTest {
        assertNull(finder(200, """{"sent":true}""").sendCode(" ana@example.com "))
        assertEquals(listOf("""POST /v1/billing/stripe/find {"email":"ana@example.com"}"""), requests)
    }

    @Test
    fun `saves the plan that comes back`() = runTest {
        val body = """{"entitlement":{"userId":"u","planId":"plus","status":"ACTIVE","provider":"STRIPE","remainingSeconds":136800,"includedSeconds":180000}}"""
        val answer = finder(200, body).find("ana@example.com", "123456") as PlanFinder.Answer.Found
        assertEquals("plus", answer.entitlement.planId)
        assertEquals(136_800L, answer.entitlement.remainingSeconds.toLong())
        assertEquals(listOf("""POST /v1/billing/stripe/find/confirm {"email":"ana@example.com","code":"123456"}"""), requests)
    }

    @Test
    fun `says what went wrong`() = runTest {
        assertEquals(PlanFinder.Problem.WRONG_ADDRESS, finder(400).sendCode("ana"))
        assertEquals(PlanFinder.Problem.TOO_MANY, finder(429).sendCode("ana@example.com"))
        val expected = mapOf(
            400 to PlanFinder.Problem.WRONG_CODE,
            404 to PlanFinder.Problem.NO_PLAN,
            409 to PlanFinder.Problem.HAS_PLAN,
            429 to PlanFinder.Problem.TOO_MANY,
            502 to PlanFinder.Problem.NOT_DONE,
            0 to PlanFinder.Problem.NOT_DONE
        )
        for ((code, problem) in expected) {
            assertEquals(PlanFinder.Answer.NotFound(problem), finder(code).find("ana@example.com", "123456"))
        }
    }
}
