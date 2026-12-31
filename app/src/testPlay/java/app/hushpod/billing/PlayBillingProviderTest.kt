package app.hushpod.billing

import app.hushpod.automute.desktop.CloudAuthStore
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudHttpTransport
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
            override suspend fun consumePurchase(purchaseToken: String) {
                consumed += purchaseToken
            }
        }

        val result = PlayBillingProvider.restoreVerifiedPurchases(
            entitlementRepository = repoWithVerifyStatus(400),
            gateway = gateway
        )
        assertTrue(result.isFailure)
        assertTrue("Must not consume unverified topup", consumed.isEmpty())
    }

    @Test
    fun `restorePurchases consumes topup only after verifyPlayPurchase succeeds`() = runTest {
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
            override suspend fun consumePurchase(purchaseToken: String) {
                consumed += purchaseToken
            }
        }

        val result = PlayBillingProvider.restoreVerifiedPurchases(
            entitlementRepository = repoWithVerifyStatus(200),
            gateway = gateway
        )
        assertTrue(result.isSuccess)
        assertEquals(listOf("topup-tok"), consumed)
    }

    @Test
    fun `reconcileUnverifiedPurchases verifies unacknowledged subs and consumes topups`() = runTest {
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
            override suspend fun consumePurchase(purchaseToken: String) {
                consumed += purchaseToken
            }
        }

        PlayBillingProvider.reconcileUnverifiedPurchases(
            entitlementRepository = repoWithVerifyStatus(200),
            gateway = gateway
        )
        assertEquals(listOf("topup-pending"), consumed)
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
            override suspend fun consumePurchase(purchaseToken: String) {}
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

        assertEquals(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_PRORATED_PRICE, upgradeLiteToPlus)
        assertEquals(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_PRORATED_PRICE, upgradePlusToPro)
        assertEquals(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.DEFERRED, downgradeProToPlus)
        assertEquals(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.DEFERRED, downgradePlusToLite)
        assertEquals(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_PRORATED_PRICE, unknownOld)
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
            override suspend fun consumePurchase(purchaseToken: String) {}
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
}
