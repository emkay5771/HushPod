package app.hushpod.billing

import app.hushpod.automute.desktop.CloudAuthStore
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudHttpTransport
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayBillingProviderTest {

    private class FakeAuthStore : CloudAuthStore {
        private var jwt = "jwt-ok"
        private var exp = 2_000_000_000L
        private var cached: String? = null
        private var userId: String? = "user-123"
        override fun getBaseUrl(): String = "https://api.hushpod.app"
        override fun getDeviceId(): String = "dev-1"
        override fun getUserId(): String? = userId
        override fun setUserId(userId: String?) { this.userId = userId }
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
            userId = null
        }
    }

    private fun repoWithVerifyStatus(verifyCode: Int): CloudEntitlementRepository {
        val transport = object : CloudHttpTransport {
            override suspend fun request(
                method: String,
                url: String,
                bearerToken: String?,
                jsonBody: String?
            ): CloudHttpTransport.HttpResponse {
                return when {
                    url.endsWith("/v1/billing/play/verify") -> {
                        if (verifyCode in 200..299) {
                            CloudHttpTransport.HttpResponse(
                                code = verifyCode,
                                body = """{"planId":"plus","status":"ACTIVE","provider":"PLAY","includedSeconds":180000,"usedSeconds":0,"topupSeconds":36000,"remainingSeconds":216000}"""
                            )
                        } else {
                            CloudHttpTransport.HttpResponse(
                                code = verifyCode,
                                body = """{"error":"INVALID_PURCHASE"}"""
                            )
                        }
                    }
                    url.endsWith("/v1/me/entitlement") -> CloudHttpTransport.HttpResponse(
                        code = 200,
                        body = """{"planId":"plus","status":"ACTIVE","provider":"PLAY","includedSeconds":180000,"usedSeconds":0,"topupSeconds":36000,"remainingSeconds":216000}"""
                    )
                    else -> CloudHttpTransport.HttpResponse(code = 404, body = "")
                }
            }
        }
        return CloudEntitlementRepository(
            store = FakeAuthStore(),
            transport = transport,
            clockEpochSec = { 1_700_000_000L }
        )
    }

    @Test
    fun `restorePurchases does not consume when verifyPlayPurchase fails`() = runTest {
        val consumed = mutableListOf<String>()
        val gateway = object : PlayBillingProvider.RestoreGateway {
            override suspend fun ensureConnected() {}
            override suspend fun queryPurchases(productType: String): PlayBillingProvider.QueryPurchasesOutcome {
                return when (productType) {
                    BillingClient.ProductType.SUBS -> PlayBillingProvider.QueryPurchasesOutcome(
                        responseCode = BillingClient.BillingResponseCode.OK,
                        debugMessage = "",
                        purchases = listOf(
                            PlayBillingProvider.RestorablePurchase(
                                purchaseToken = "sub-tok",
                                products = listOf(HushCastPlans.PLAY_PRODUCT_PLUS),
                                isPurchased = true,
                                isAcknowledged = false
                            )
                        )
                    )
                    else -> PlayBillingProvider.QueryPurchasesOutcome(
                        responseCode = BillingClient.BillingResponseCode.OK,
                        debugMessage = "",
                        purchases = listOf(
                            PlayBillingProvider.RestorablePurchase(
                                purchaseToken = "topup-tok",
                                products = listOf(HushCastPlans.PLAY_PRODUCT_TOPUP_10H),
                                isPurchased = true,
                                isAcknowledged = false
                            )
                        )
                    )
                }
            }
            override suspend fun consumePurchase(purchaseToken: String): Boolean = consumed.add(purchaseToken)
        }

        val result = PlayBillingProvider.restoreVerifiedPurchases(
            entitlementRepository = repoWithVerifyStatus(400),
            gateway = gateway
        )
        assertTrue(result.isFailure)
        assertTrue("Must not consume unverified topup", consumed.isEmpty())
    }

    @Test
    fun `restoring keeps the top-up open, so it can be restored again`() = runTest {
        val consumed = mutableListOf<String>()
        val gateway = object : PlayBillingProvider.RestoreGateway {
            override suspend fun ensureConnected() {}
            override suspend fun queryPurchases(productType: String): PlayBillingProvider.QueryPurchasesOutcome {
                return when (productType) {
                    BillingClient.ProductType.SUBS -> PlayBillingProvider.QueryPurchasesOutcome(
                        responseCode = BillingClient.BillingResponseCode.OK,
                        debugMessage = "",
                        purchases = listOf(
                            PlayBillingProvider.RestorablePurchase(
                                purchaseToken = "sub-tok",
                                products = listOf(HushCastPlans.PLAY_PRODUCT_PLUS),
                                isPurchased = true,
                                isAcknowledged = false
                            )
                        )
                    )
                    else -> PlayBillingProvider.QueryPurchasesOutcome(
                        responseCode = BillingClient.BillingResponseCode.OK,
                        debugMessage = "",
                        purchases = listOf(
                            PlayBillingProvider.RestorablePurchase(
                                purchaseToken = "topup-tok",
                                products = listOf(HushCastPlans.PLAY_PRODUCT_TOPUP_10H),
                                isPurchased = true,
                                isAcknowledged = false
                            )
                        )
                    )
                }
            }
            override suspend fun consumePurchase(purchaseToken: String): Boolean = consumed.add(purchaseToken)
        }

        val result = PlayBillingProvider.restoreVerifiedPurchases(
            entitlementRepository = repoWithVerifyStatus(200),
            gateway = gateway
        )
        assertTrue(result.isSuccess)
        assertTrue(consumed.isEmpty())
    }

    @Test
    fun `starting the app keeps the top-up open`() = runTest {
        val consumed = mutableListOf<String>()
        val gateway = object : PlayBillingProvider.RestoreGateway {
            override suspend fun ensureConnected() {}
            override suspend fun queryPurchases(productType: String): PlayBillingProvider.QueryPurchasesOutcome {
                return when (productType) {
                    BillingClient.ProductType.SUBS -> PlayBillingProvider.QueryPurchasesOutcome(
                        responseCode = BillingClient.BillingResponseCode.OK,
                        debugMessage = "",
                        purchases = listOf(
                            PlayBillingProvider.RestorablePurchase(
                                purchaseToken = "sub-unack",
                                products = listOf(HushCastPlans.PLAY_PRODUCT_PLUS),
                                isPurchased = true,
                                isAcknowledged = false
                            ),
                            PlayBillingProvider.RestorablePurchase(
                                purchaseToken = "sub-ack",
                                products = listOf(HushCastPlans.PLAY_PRODUCT_PRO),
                                isPurchased = true,
                                isAcknowledged = true
                            )
                        )
                    )
                    else -> PlayBillingProvider.QueryPurchasesOutcome(
                        responseCode = BillingClient.BillingResponseCode.OK,
                        debugMessage = "",
                        purchases = listOf(
                            PlayBillingProvider.RestorablePurchase(
                                purchaseToken = "topup-pending",
                                products = listOf(HushCastPlans.PLAY_PRODUCT_TOPUP_10H),
                                isPurchased = true,
                                isAcknowledged = false
                            )
                        )
                    )
                }
            }
            override suspend fun consumePurchase(purchaseToken: String): Boolean = consumed.add(purchaseToken)
        }

        PlayBillingProvider.reconcileUnverifiedPurchases(
            entitlementRepository = repoWithVerifyStatus(200),
            gateway = gateway
        )
        assertTrue(consumed.isEmpty())
    }

    @Test
    fun `restorePurchases propagates queryPurchasesAsync failure instead of swallowing`() = runTest {
        val gateway = object : PlayBillingProvider.RestoreGateway {
            override suspend fun ensureConnected() {}
            override suspend fun queryPurchases(productType: String): PlayBillingProvider.QueryPurchasesOutcome {
                return PlayBillingProvider.QueryPurchasesOutcome(
                    responseCode = BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
                    debugMessage = "Billing unavailable",
                    purchases = emptyList()
                )
            }
            override suspend fun consumePurchase(purchaseToken: String) = true
        }

        val result = PlayBillingProvider.restoreVerifiedPurchases(
            entitlementRepository = repoWithVerifyStatus(200),
            gateway = gateway
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("queryPurchases") == true)
    }

    @Test
    fun `replacementModeForSwitch uses CHARGE_PRORATED_PRICE for upgrades and DEFERRED for downgrades`() {
        val upgradeLiteToPlus = PlayBillingProvider.replacementModeForSwitch(
            HushCastPlans.PLAN_LITE,
            HushCastPlans.PLAN_PLUS
        )
        val upgradePlusToPro = PlayBillingProvider.replacementModeForSwitch(
            HushCastPlans.PLAN_PLUS,
            HushCastPlans.PLAN_PRO
        )
        val downgradeProToPlus = PlayBillingProvider.replacementModeForSwitch(
            HushCastPlans.PLAN_PRO,
            HushCastPlans.PLAN_PLUS
        )
        val downgradePlusToLite = PlayBillingProvider.replacementModeForSwitch(
            HushCastPlans.PLAN_PLUS,
            HushCastPlans.PLAN_LITE
        )
        val unknownOld = PlayBillingProvider.replacementModeForSwitch(
            null,
            HushCastPlans.PLAN_PLUS
        )

        assertEquals(ReplacementMode.CHARGE_PRORATED_PRICE, upgradeLiteToPlus)
        assertEquals(ReplacementMode.CHARGE_PRORATED_PRICE, upgradePlusToPro)
        assertEquals(ReplacementMode.DEFERRED, downgradeProToPlus)
        assertEquals(ReplacementMode.DEFERRED, downgradePlusToLite)
        assertEquals(ReplacementMode.CHARGE_PRORATED_PRICE, unknownOld)
    }

    @Test
    fun `parseIsoBillingPeriodDays parses common ISO periods`() {
        assertEquals(7, PlayBillingProvider.parseIsoBillingPeriodDays("P7D"))
        assertEquals(7, PlayBillingProvider.parseIsoBillingPeriodDays("P1W"))
        assertEquals(14, PlayBillingProvider.parseIsoBillingPeriodDays("P2W"))
        assertEquals(30, PlayBillingProvider.parseIsoBillingPeriodDays("P1M"))
        assertEquals(365, PlayBillingProvider.parseIsoBillingPeriodDays("P1Y"))
        assertEquals(null, PlayBillingProvider.parseIsoBillingPeriodDays(null))
        assertEquals(null, PlayBillingProvider.parseIsoBillingPeriodDays(""))
        assertEquals(null, PlayBillingProvider.parseIsoBillingPeriodDays("invalid"))
    }

    /** One subscription on this Google account, and nothing else. */
    private fun gatewayWith(acknowledged: Boolean) =
        object : PlayBillingProvider.RestoreGateway {
            override suspend fun ensureConnected() {}
            override suspend fun queryPurchases(productType: String) = PlayBillingProvider.QueryPurchasesOutcome(
                responseCode = BillingClient.BillingResponseCode.OK,
                debugMessage = "",
                purchases = if (productType != BillingClient.ProductType.SUBS) emptyList() else listOf(
                    PlayBillingProvider.RestorablePurchase("sub-tok", listOf(HushCastPlans.PLAY_PRODUCT_PLUS), true, acknowledged)
                )
            )
            override suspend fun consumePurchase(purchaseToken: String) = true
        }

    @Test
    fun `a booked downgrade is a success, even when the server can't be reached yet`() = runTest {
        for (serverAnswer in listOf(200, 500)) {
            val result = PlayBillingProvider.finishBookedChange(
                HushCastPlans.PLAN_LITE, repoWithVerifyStatus(serverAnswer), gatewayWith(acknowledged = false)
            )
            assertEquals(PurchaseResult.Booked(HushCastPlans.PLAN_LITE, null), result)
        }
    }

    @Test
    fun `buying a plan this Google account already has brings it back`() = runTest {
        val back = PlayBillingProvider.finishAlreadyOwned(repoWithVerifyStatus(200), gatewayWith(acknowledged = true))
        assertEquals("plus", (back as PurchaseResult.Success).entitlement.planId)
        val refused = PlayBillingProvider.finishAlreadyOwned(repoWithVerifyStatus(409), gatewayWith(acknowledged = true))
        assertTrue(refused is PurchaseResult.Failure)
    }

    /** One top-up that is still open in Google Play. */
    private fun gatewayWithTopUp(closed: MutableList<String>, closes: Boolean = true, paid: Boolean = true) =
        object : PlayBillingProvider.RestoreGateway {
            override suspend fun ensureConnected() {}
            override suspend fun queryPurchases(productType: String) = PlayBillingProvider.QueryPurchasesOutcome(
                responseCode = BillingClient.BillingResponseCode.OK,
                debugMessage = "",
                purchases = listOf(PlayBillingProvider.RestorablePurchase("top-tok", listOf(HushCastPlans.PLAY_PRODUCT_TOPUP_10H), paid, true))
            )
            override suspend fun consumePurchase(purchaseToken: String): Boolean {
                if (closes) closed += purchaseToken
                return closes
            }
        }

    @Test
    fun `the earlier top-up is closed before the next one, but only once the server knows it`() = runTest {
        val closed = mutableListOf<String>()
        assertNull(PlayBillingProvider.closeEarlierTopUps(repoWithVerifyStatus(200), gatewayWithTopUp(closed)))
        assertEquals(listOf("top-tok"), closed)
        closed.clear()
        assertTrue(PlayBillingProvider.closeEarlierTopUps(repoWithVerifyStatus(500), gatewayWithTopUp(closed)) is PurchaseResult.Failure)
        assertTrue(PlayBillingProvider.closeEarlierTopUps(repoWithVerifyStatus(200), gatewayWithTopUp(closed, closes = false)) is PurchaseResult.Failure)
        assertNull("a pending payment stays", PlayBillingProvider.closeEarlierTopUps(repoWithVerifyStatus(200), gatewayWithTopUp(closed, paid = false)))
        assertTrue(closed.isEmpty())
    }

    @Test
    fun `a top-up that is still pending isn't called a success`() = runTest {
        val result = PlayBillingProvider.finishAlreadyOwned(
            repoWithVerifyStatus(200), gatewayWithTopUp(mutableListOf(), paid = false), BillingKind.TOPUP
        )
        assertTrue(result is PurchaseResult.Pending)
    }

    private fun offer(basePlan: String, token: String, free: Boolean = false) = PlayBillingProvider.Offer(
        basePlan, token,
        listOfNotNull(
            if (free) PlayBillingProvider.Phase(0, "Free", "P7D") else null,
            PlayBillingProvider.Phase(6_990_000, "$6.99", "P1M")
        )
    )

    @Test
    fun `the plan without a trial is only used to start early`() {
        val startNow = offer(PlayBillingProvider.START_NOW_BASE_PLAN, "now")
        val regular = offer("monthly", "regular")
        val trial = offer("monthly", "trial", free = true)

        // Before the trial, whatever order Google sends them in.
        for (offers in listOf(listOf(startNow, regular, trial), listOf(trial, regular, startNow))) {
            assertEquals("trial", PlayBillingProvider.regularOffer(offers)?.token)
            assertEquals("this phone had its trial", "regular", PlayBillingProvider.regularOffer(offers, mayStartFree = false)?.token)
            assertEquals("now", PlayBillingProvider.startNowOffer(offers, HushCastPlans.PLAN_PLUS)?.token)
        }
        // During it, Google leaves the trial out.
        val during = listOf(startNow, regular)
        assertEquals("regular", PlayBillingProvider.regularOffer(during)?.token)
        assertEquals("now", PlayBillingProvider.startNowOffer(during, HushCastPlans.PLAN_PLUS)?.token)
        // Not set up in the Play Console: starting early isn't offered.
        assertNull(PlayBillingProvider.startNowOffer(listOf(trial, regular), HushCastPlans.PLAN_PLUS))
        assertEquals("regular", PlayBillingProvider.startNowOffer(listOf(regular), HushCastPlans.PLAN_PRO)?.token)
        assertNull(PlayBillingProvider.regularOffer(emptyList()))
        assertNull(PlayBillingProvider.regularOffer(listOf(trial), mayStartFree = false))
    }

    @Test
    fun `starting early replaces the trial for the full price, also with the same plan`() {
        fun owned(product: String, paid: Boolean = true) = PlayBillingProvider.RestorablePurchase("old", listOf(product), paid, true)
        val trial = listOf(owned(HushCastPlans.PLAY_PRODUCT_PLUS))
        for (product in listOf(HushCastPlans.PLAY_PRODUCT_LITE, HushCastPlans.PLAY_PRODUCT_PLUS, HushCastPlans.PLAY_PRODUCT_PRO)) {
            assertEquals(
                PlayBillingProvider.Replacement("old", HushCastPlans.PLAY_PRODUCT_PLUS, ReplacementMode.CHARGE_FULL_PRICE),
                PlayBillingProvider.replacementFor(trial, product, startNow = true)
            )
        }
        assertNull("a plan isn't switched to itself", PlayBillingProvider.replacementFor(trial, HushCastPlans.PLAY_PRODUCT_PLUS, startNow = false))
        assertEquals(ReplacementMode.DEFERRED, PlayBillingProvider.replacementFor(trial, HushCastPlans.PLAY_PRODUCT_LITE, startNow = false)?.mode)
        assertNull("another Google account", PlayBillingProvider.replacementFor(emptyList(), HushCastPlans.PLAY_PRODUCT_PLUS, startNow = true))
        assertNull(PlayBillingProvider.replacementFor(listOf(owned(HushCastPlans.PLAY_PRODUCT_PLUS, paid = false)), HushCastPlans.PLAY_PRODUCT_PRO, startNow = true))
        assertNull(PlayBillingProvider.replacementFor(listOf(owned("something_else")), HushCastPlans.PLAY_PRODUCT_PRO, startNow = true))
    }

    @Test
    fun `no second plan while one from outside Google Play has not ended`() = runTest {
        fun repo(code: Int, body: String) = CloudEntitlementRepository(
            store = FakeAuthStore(),
            transport = object : CloudHttpTransport {
                override suspend fun request(method: String, url: String, bearerToken: String?, jsonBody: String?) =
                    CloudHttpTransport.HttpResponse(code, body)
            },
            clockEpochSec = { 1_700_000_000L }
        )
        assertNull(PlayBillingProvider.newPlanProblem(repo(200, """{"plan":null}""")))
        for (status in listOf("ACTIVE", "GRACE", "ON_HOLD", "PAUSED")) {
            val found = PlayBillingProvider.newPlanProblem(repo(200, """{"plan":{"planId":"plus","status":"$status","isTrial":false,"renews":false}}"""))
            assertEquals(status, PurchaseProblem.OUTSIDE_PLAN, found?.problem)
        }
        assertEquals("unknown is not a yes", PurchaseProblem.NOT_FINISHED, PlayBillingProvider.newPlanProblem(repo(502, "{}"))?.problem)
    }
}
