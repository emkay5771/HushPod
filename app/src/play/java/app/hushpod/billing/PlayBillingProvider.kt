package app.hushpod.billing

import android.app.Activity
import android.content.Context
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudEntitlementState
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams
import com.android.billingclient.api.BillingFlowParams.ProductDetailsParams.SubscriptionProductReplacementParams.ReplacementMode
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.consumePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Google Play Billing Library (9.1.0) [BillingProvider] implementation.
 *
 * - Fetches plan hours from `/v1/plans` (server is single source of truth) and merges localized
 *   Google Play [ProductDetails] prices.
 * - Sets `obfuscatedAccountId` to the server `userId` on every purchase flow.
 * - Handles Lite/Plus/Pro switches, and starting a plan before the free trial ends, by replacing the
 *   running purchase ([replacementFor]).
 * - Never sells a second plan while one from outside Google Play can still charge.
 * - Leaves subscription/product acknowledgement to `/v1/billing/play/verify` on the server;
 *   the newest extra-hours purchase stays open in Google Play until the next one is bought
 *   ([closeEarlierTopUps]), so those hours can come back after a reinstall.
 */
class PlayBillingProvider(
    context: Context,
    private val entitlementRepository: CloudEntitlementRepository
) : BillingProvider, PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    override val store = "PLAY"

    private val _availablePlans = MutableStateFlow(HushCastPlans.defaultPlans)
    override val availablePlans: StateFlow<List<SubscriptionPlan>> = _availablePlans.asStateFlow()

    private val _catalogState = MutableStateFlow(CatalogLoadState.LOADING)
    override val catalogState: StateFlow<CatalogLoadState> = _catalogState.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
    private val purchaseMutex = Mutex()
    private var pendingPurchase: CompletableDeferred<Pair<BillingResult, List<Purchase>?>>? = null
    private var cachedProducts: Map<String, ProductDetails> = emptyMap()

    private val billingClient: BillingClient by lazy {
        BillingClient.newBuilder(appContext)
            .setListener(this)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .build()
            )
            .build()
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        // Nobody is waiting when a pending payment clears later, so check it here.
        val waiting = pendingPurchase?.complete(billingResult to purchases?.toList()) == true
        if (!waiting && purchases?.any { it.purchaseState == Purchase.PurchaseState.PURCHASED } == true) {
            scope.launch { reconcilePendingPurchases() }
        }
    }

    override suspend fun refreshCatalog() {
        _catalogState.value = CatalogLoadState.LOADING
        val serverPlans = entitlementRepository.fetchPlans().getOrNull()
        val basePlans = if (serverPlans != null) {
            HushCastPlans.mergeServerPlans(serverPlans)
        } else {
            _availablePlans.value
        }

        val playOutcome = runCatching {
            ensureConnected()
            queryAllProductDetails()
        }
        if (playOutcome.isFailure) {
            _availablePlans.value = basePlans
            _catalogState.value = CatalogLoadState.ERROR
            return
        }

        val details = playOutcome.getOrThrow()
        cachedProducts = details.associateBy { it.productId }
        val merged = basePlans.map { plan ->
            if (plan.kind == BillingKind.FREE_LOCAL) return@map plan.copy(isPriceLoaded = true)
            val pd = plan.playProductId?.let { cachedProducts[it] } ?: return@map plan
            when (plan.kind) {
                BillingKind.SUBSCRIPTION -> {
                    val offers = pd.offers()
                    val offer = regularOffer(offers)
                    val phases = offer?.phases.orEmpty()
                    // Recurring price is always the last phase; an intro free-trial phase sits first.
                    val recurringPrice = offer?.monthlyPrice
                    val hasFreeTrial = offer?.startsFree == true
                    if (recurringPrice.isNullOrBlank()) {
                        plan
                    } else {
                        val trialDays = if (hasFreeTrial) {
                            parseIsoBillingPeriodDays(phases.firstOrNull()?.period)
                                ?: plan.trialDays
                                ?: 7
                        } else {
                            null
                        }
                        plan.copy(
                            priceLabel = "$recurringPrice/mo",
                            trialLabel = null,
                            trialDays = trialDays,
                            isPriceLoaded = true,
                            startNowPrice = startNowOffer(offers, plan.id)?.monthlyPrice?.let { "$it/mo" }
                        )
                    }
                }
                BillingKind.TOPUP -> {
                    val price = pd.oneTimePurchaseOfferDetails?.formattedPrice
                    if (price.isNullOrBlank()) plan else plan.copy(priceLabel = price, isPriceLoaded = true)
                }
                else -> plan
            }
        }
        _availablePlans.value = merged
        val hasPaidCatalog = merged.any { it.kind != BillingKind.FREE_LOCAL && it.isPriceLoaded }
        _catalogState.value = if (hasPaidCatalog) CatalogLoadState.READY else CatalogLoadState.ERROR
    }

    override suspend fun launchPurchase(activity: Activity, planId: String): PurchaseResult {
        return try {
            when (planId) {
                HushCastPlans.PLAN_FREE -> PurchaseResult.Success(entitlementRepository.entitlementState.value)
                else -> purchaseMutex.withLock {
                    launchPlayBillingFlow(activity, planId)
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            PurchaseResult.Failure(t.message ?: "Google Play purchase failed", t)
        }
    }

    override suspend fun startNow(activity: Activity, planId: String, shownText: String?): PurchaseResult {
        return try {
            purchaseMutex.withLock {
                // The trial may have ended since the screen was drawn. Then the plan has started by itself.
                val now = entitlementRepository.refreshEntitlement().getOrElse { err ->
                    return PurchaseResult.Failure(err.message ?: "Plan check failed", err, PurchaseProblem.NOT_STARTED)
                }
                if (!now.isTrial) return PurchaseResult.Success(now)
                launchPlayBillingFlow(activity, planId, startNow = true)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            PurchaseResult.Failure(t.message ?: "Google Play purchase failed", t, PurchaseProblem.NOT_STARTED)
        }
    }

    private suspend fun launchPlayBillingFlow(activity: Activity, planId: String, startNow: Boolean = false): PurchaseResult {
        val plan = _availablePlans.value.firstOrNull { it.id == planId }
            ?: HushCastPlans.defaultPlans.firstOrNull { it.id == planId }
            ?: return PurchaseResult.Failure("Unknown plan: $planId", problem = PurchaseProblem.NOT_AVAILABLE)
        val productId = plan.playProductId
            ?: return PurchaseResult.Failure("Plan $planId is not purchasable on Google Play", problem = PurchaseProblem.NOT_AVAILABLE)

        // Ensure anonymous userId exists before launching Play Billing so obfuscatedAccountId is set.
        entitlementRepository.ensureValidToken().getOrElse { err ->
            return PurchaseResult.Failure(err.message ?: "Cloud account initialization failed", err)
        }
        val userId = entitlementRepository.getUserId()
            ?: return PurchaseResult.Failure("Missing cloud account ID for purchase binding")

        ensureConnected()
        if (cachedProducts[productId] == null) {
            val details = queryAllProductDetails()
            cachedProducts = details.associateBy { it.productId }
        }
        val productDetails = cachedProducts[productId]
            ?: return PurchaseResult.Failure("Product $productId is not available in Play Store yet", problem = PurchaseProblem.NOT_AVAILABLE)

        val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)
        if (plan.kind == BillingKind.SUBSCRIPTION) {
            val offers = productDetails.offers()
            if (!startNow && regularOffer(offers)?.startsFree == true && entitlementRepository.trialIsNoLongerFree()) {
                return PurchaseResult.Failure("This phone had its trial", problem = PurchaseProblem.TRIAL_USED)
            }
            val offerToken = if (startNow) {
                startNowOffer(offers, plan.id)
            } else {
                regularOffer(offers, mayStartFree = !entitlementRepository.phoneHadTrial.value)
            }?.token
                ?: return PurchaseResult.Failure("No active subscription offer for $productId", problem = PurchaseProblem.NOT_AVAILABLE)
            productParamsBuilder.setOfferToken(offerToken)
        }

        val flowBuilder = BillingFlowParams.newBuilder()
            .setObfuscatedAccountId(userId)

        var replacement: Replacement? = null
        if (plan.kind == BillingKind.SUBSCRIPTION) {
            val existingSubs = defaultRestoreGateway.queryPurchases(BillingClient.ProductType.SUBS)
            if (existingSubs.responseCode == BillingClient.BillingResponseCode.OK) {
                replacement = replacementFor(existingSubs.purchases, productId, startNow)
            }
            if (replacement == null) {
                // The trial belongs to another Google account, so buying here would add a second plan.
                if (startNow) return PurchaseResult.Failure("No trial purchase to replace", problem = PurchaseProblem.NOT_AVAILABLE)
                newPlanProblem(entitlementRepository)?.let { return it }
            }
            replacement?.let {
                flowBuilder.setSubscriptionUpdateParams(
                    BillingFlowParams.SubscriptionUpdateParams.newBuilder().setOldPurchaseToken(it.oldToken).build()
                )
                productParamsBuilder.setSubscriptionProductReplacementParams(
                    SubscriptionProductReplacementParams.newBuilder()
                        .setOldProductId(it.oldProductId)
                        .setReplacementMode(it.mode)
                        .build()
                )
            }
        }
        if (plan.kind == BillingKind.TOPUP) closeEarlierTopUps(entitlementRepository, defaultRestoreGateway)?.let { return it }
        flowBuilder.setProductDetailsParamsList(listOf(productParamsBuilder.build()))
        val startsLater = replacement?.mode == ReplacementMode.DEFERRED

        val deferred = CompletableDeferred<Pair<BillingResult, List<Purchase>?>>()
        pendingPurchase = deferred
        val launchResult = withContext(Dispatchers.Main) {
            billingClient.launchBillingFlow(activity, flowBuilder.build())
        }
        if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
            pendingPurchase = null
            return when (launchResult.responseCode) {
                BillingClient.BillingResponseCode.USER_CANCELED -> PurchaseResult.Cancelled
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED ->
                    finishAlreadyOwned(entitlementRepository, defaultRestoreGateway, plan.kind)
                else -> PurchaseResult.Failure("Play Billing error (${launchResult.responseCode}): ${launchResult.debugMessage}")
            }
        }

        val (result, purchases) = try {
            deferred.await()
        } finally {
            pendingPurchase = null
        }

        return when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                // Until the new plan starts, Google may still name the old one here, or nothing at all.
                if (startsLater) return finishBookedChange(plan.id, entitlementRepository, defaultRestoreGateway)
                val purchase = purchases?.firstOrNull { productId in it.products && it.purchaseToken != replacement?.oldToken }
                    ?: return PurchaseResult.Failure("Purchase completed without matching product", problem = PurchaseProblem.NOT_CONFIRMED)
                handleVerifiedPurchase(purchase, productId)
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> PurchaseResult.Cancelled
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED ->
                finishAlreadyOwned(entitlementRepository, defaultRestoreGateway, plan.kind)
            else -> PurchaseResult.Failure("Play Billing error (${result.responseCode}): ${result.debugMessage}")
        }
    }

    private fun ProductDetails.offers(): List<Offer> = subscriptionOfferDetails.orEmpty().map { offer ->
        Offer(
            basePlanId = offer.basePlanId,
            token = offer.offerToken,
            phases = offer.pricingPhases.pricingPhaseList.map { Phase(it.priceAmountMicros, it.formattedPrice, it.billingPeriod) }
        )
    }

    internal data class Phase(val micros: Long, val price: String, val period: String)

    internal data class Offer(val basePlanId: String, val token: String, val phases: List<Phase>) {
        val startsFree: Boolean get() = phases.size > 1 && phases.first().micros == 0L
        val monthlyPrice: String? get() = phases.lastOrNull()?.price
    }

    /** The running purchase that the new one takes over from. */
    internal data class Replacement(val oldToken: String, val oldProductId: String, val mode: Int)

    private suspend fun handleVerifiedPurchase(
        purchase: Purchase,
        productId: String
    ): PurchaseResult {
        if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
            return PurchaseResult.Pending()
        }
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
            return PurchaseResult.Failure("Purchase could not be confirmed in Google Play")
        }
        val verified = entitlementRepository.verifyPlayPurchase(
            purchaseToken = purchase.purchaseToken,
            productId = productId
        ).getOrElse { err ->
            return PurchaseResult.Failure(err.message ?: "Server purchase verification failed", err, PurchaseProblem.NOT_CONFIRMED)
        }
        // The server has also acknowledged it with Google, so it isn't refunded after three days.
        return PurchaseResult.Success(verified)
    }

    internal data class RestorablePurchase(
        val purchaseToken: String,
        val products: List<String>,
        val isPurchased: Boolean,
        val isAcknowledged: Boolean
    )

    internal data class QueryPurchasesOutcome(
        val responseCode: Int,
        val debugMessage: String,
        val purchases: List<RestorablePurchase>
    )

    internal interface RestoreGateway {
        suspend fun ensureConnected()
        suspend fun queryPurchases(productType: String): QueryPurchasesOutcome
        /** False when Google didn't close the purchase. */
        suspend fun consumePurchase(purchaseToken: String): Boolean
    }

    private val defaultRestoreGateway = object : RestoreGateway {
        override suspend fun ensureConnected() = this@PlayBillingProvider.ensureConnected()

        override suspend fun queryPurchases(productType: String): QueryPurchasesOutcome {
            val res = billingClient.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder()
                    .setProductType(productType)
                    .build()
            )
            return QueryPurchasesOutcome(
                responseCode = res.billingResult.responseCode,
                debugMessage = res.billingResult.debugMessage,
                purchases = res.purchasesList.map {
                    RestorablePurchase(
                        purchaseToken = it.purchaseToken,
                        products = it.products,
                        isPurchased = it.purchaseState == Purchase.PurchaseState.PURCHASED,
                        isAcknowledged = it.isAcknowledged
                    )
                }
            )
        }

        override suspend fun consumePurchase(purchaseToken: String): Boolean =
            billingClient.consumePurchase(
                ConsumeParams.newBuilder().setPurchaseToken(purchaseToken).build()
            ).billingResult.responseCode == BillingClient.BillingResponseCode.OK
    }

    override suspend fun restorePurchases(): Result<CloudEntitlementState> =
        restoreVerifiedPurchases(entitlementRepository, defaultRestoreGateway)

    override suspend fun reconcilePendingPurchases() {
        runCatching {
            reconcileUnverifiedPurchases(entitlementRepository, defaultRestoreGateway)
        }
    }

    companion object {
        /**
         * The monthly plan without a free trial that sits next to the normal one in the Standard
         * subscription. Google can't end a trial early, so starting now means moving to this plan.
         */
        internal const val START_NOW_BASE_PLAN = "start-now"

        /** What people buy normally: with the free trial while Google offers it to them, and the phone hasn't had one. */
        internal fun regularOffer(offers: List<Offer>, mayStartFree: Boolean = true): Offer? {
            val regular = offers.filter { it.basePlanId != START_NOW_BASE_PLAN }
            return regular.firstOrNull { it.startsFree == mayStartFree } ?: regular.firstOrNull { mayStartFree || !it.startsFree }
        }

        /**
         * During the trial Google leaves the trial offer out, so both Standard plans look the same and
         * only the name tells them apart. The other subscriptions have no trial and need no second plan.
         */
        internal fun startNowOffer(offers: List<Offer>, planId: String): Offer? =
            offers.filter { (it.basePlanId == START_NOW_BASE_PLAN) == (planId == HushCastPlans.PLAN_PLUS) }
                .firstOrNull { !it.startsFree }

        internal fun replacementFor(purchases: List<RestorablePurchase>, productId: String, startNow: Boolean): Replacement? {
            val old = purchases.firstOrNull { p ->
                p.isPurchased && p.products.any { HushCastPlans.planIdForPlayProduct(it) != null } &&
                    (startNow || p.products.none { it == productId })
            } ?: return null
            val oldProductId = old.products.first { HushCastPlans.planIdForPlayProduct(it) != null }
            val mode = if (startNow) {
                ReplacementMode.CHARGE_FULL_PRICE
            } else {
                replacementModeForSwitch(
                    HushCastPlans.planIdForPlayProduct(oldProductId),
                    HushCastPlans.planIdForPlayProduct(productId).orEmpty()
                )
            }
            return Replacement(old.purchaseToken, oldProductId, mode)
        }

        /** Why a new plan can't be sold, or null. When the server can't say, nothing is sold either. */
        internal suspend fun newPlanProblem(entitlementRepository: CloudEntitlementRepository): PurchaseResult.Failure? {
            val outside = entitlementRepository.fetchStripePlan().getOrElse { err ->
                return PurchaseResult.Failure(err.message ?: "Plan check failed", err)
            } ?: return null
            return PurchaseResult.Failure("${outside.planId} from outside Google Play is ${outside.status}", problem = PurchaseProblem.OUTSIDE_PLAN)
        }

        /** [ReplacementMode] of a product and the older one of the whole purchase use different numbers. */
        internal fun replacementModeForSwitch(oldPlanId: String?, newPlanId: String): Int {
            val oldRank = planTierRank(oldPlanId)
            val newRank = planTierRank(newPlanId)
            return if (oldRank > 0 && newRank > 0 && newRank < oldRank) {
                ReplacementMode.DEFERRED
            } else {
                ReplacementMode.CHARGE_PRORATED_PRICE
            }
        }

        private fun planTierRank(planId: String?): Int = when (planId) {
            HushCastPlans.PLAN_LITE -> 1
            HushCastPlans.PLAN_PLUS -> 2
            HushCastPlans.PLAN_PRO -> 3
            else -> 0
        }

        internal fun parseIsoBillingPeriodDays(period: String?): Int? {
            if (period.isNullOrBlank()) return null
            val match = Regex("^P(\\d+)([DWMY])$", RegexOption.IGNORE_CASE).matchEntire(period.trim())
                ?: return null
            val amount = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
            return when (match.groupValues[2].uppercase()) {
                "D" -> amount
                "W" -> amount * 7
                "M" -> amount * 30
                "Y" -> amount * 365
                else -> null
            }
        }

        /** The server confirms the new purchase with Google; otherwise Google takes it back after a few days. */
        internal suspend fun finishBookedChange(
            planId: String,
            entitlementRepository: CloudEntitlementRepository,
            gateway: RestoreGateway
        ): PurchaseResult {
            // If this fails now, it runs again the next time the app starts.
            runCatchingCancellable { reconcileUnverifiedPurchases(entitlementRepository, gateway) }
            return PurchaseResult.Booked(planId, entitlementRepository.entitlementState.value.periodEndEpochSec)
        }

        /**
         * Google sells extra hours again only after the earlier purchase is closed. Until then that purchase
         * is what brings the hours back after a reinstall, so it's closed here and not when it's bought. The
         * server sees it once more first: its hours may still be on the account from before a reinstall.
         */
        internal suspend fun closeEarlierTopUps(
            entitlementRepository: CloudEntitlementRepository,
            gateway: RestoreGateway
        ): PurchaseResult.Failure? {
            val owned = gateway.queryPurchases(BillingClient.ProductType.INAPP)
            if (owned.responseCode != BillingClient.BillingResponseCode.OK) {
                return PurchaseResult.Failure("Play Billing queryPurchases(INAPP) failed (${owned.responseCode}): ${owned.debugMessage}")
            }
            for (purchase in owned.purchases.filter { it.isPurchased && HushCastPlans.PLAY_PRODUCT_TOPUP_10H in it.products }) {
                entitlementRepository.verifyPlayPurchase(purchase.purchaseToken, HushCastPlans.PLAY_PRODUCT_TOPUP_10H).onFailure {
                    return PurchaseResult.Failure(it.message ?: "Earlier top-up check failed", it)
                }
                if (!gateway.consumePurchase(purchase.purchaseToken)) return PurchaseResult.Failure("Google didn't close the earlier top-up")
            }
            return null
        }

        /**
         * This Google account already has the plan, such as after installing the app again. Bring it back.
         * Earlier extra hours were closed before the purchase, so for those it means a payment is still pending.
         */
        internal suspend fun finishAlreadyOwned(
            entitlementRepository: CloudEntitlementRepository,
            gateway: RestoreGateway,
            kind: BillingKind = BillingKind.SUBSCRIPTION
        ): PurchaseResult = if (kind == BillingKind.TOPUP) PurchaseResult.Pending() else restoreVerifiedPurchases(entitlementRepository, gateway).fold(
            onSuccess = { PurchaseResult.Success(it) },
            onFailure = { PurchaseResult.Failure(it.message ?: "Google Play purchase failed", it, PurchaseProblem.NOT_CONFIRMED) }
        )

        private inline fun runCatchingCancellable(block: () -> Unit) {
            try {
                block()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
            }
        }

        internal suspend fun reconcileUnverifiedPurchases(
            entitlementRepository: CloudEntitlementRepository,
            gateway: RestoreGateway
        ) {
            gateway.ensureConnected()
            val subs = gateway.queryPurchases(BillingClient.ProductType.SUBS)
            val inapp = gateway.queryPurchases(BillingClient.ProductType.INAPP)
            val pending = buildList {
                if (subs.responseCode == BillingClient.BillingResponseCode.OK) {
                    addAll(subs.purchases.filter { it.isPurchased && !it.isAcknowledged })
                }
                if (inapp.responseCode == BillingClient.BillingResponseCode.OK) {
                    addAll(inapp.purchases.filter { it.isPurchased && !it.isAcknowledged })
                }
            }
            for (purchase in pending) {
                val productId = purchase.products.firstOrNull() ?: continue
                entitlementRepository.verifyPlayPurchase(purchase.purchaseToken, productId)
            }
        }

        internal suspend fun restoreVerifiedPurchases(
            entitlementRepository: CloudEntitlementRepository,
            gateway: RestoreGateway
        ): Result<CloudEntitlementState> {
            return try {
                gateway.ensureConnected()
                val subs = gateway.queryPurchases(BillingClient.ProductType.SUBS)
                if (subs.responseCode != BillingClient.BillingResponseCode.OK) {
                    return Result.failure(
                        IllegalStateException("Play Billing queryPurchases(SUBS) failed (${subs.responseCode}): ${subs.debugMessage}")
                    )
                }
                val inapp = gateway.queryPurchases(BillingClient.ProductType.INAPP)
                if (inapp.responseCode != BillingClient.BillingResponseCode.OK) {
                    return Result.failure(
                        IllegalStateException("Play Billing queryPurchases(INAPP) failed (${inapp.responseCode}): ${inapp.debugMessage}")
                    )
                }
                val allPurchases = (subs.purchases + inapp.purchases).filter { it.isPurchased }

                var firstVerificationFailure: Throwable? = null
                for (purchase in allPurchases) {
                    val productId = purchase.products.firstOrNull() ?: continue
                    val verifyResult = entitlementRepository.verifyPlayPurchase(purchase.purchaseToken, productId)
                    if (verifyResult.isFailure) {
                        if (firstVerificationFailure == null) {
                            firstVerificationFailure = verifyResult.exceptionOrNull()
                                ?: IllegalStateException("Server verification failed for $productId")
                        }
                    }
                }
                if (firstVerificationFailure != null) {
                    return Result.failure(firstVerificationFailure)
                }
                entitlementRepository.refreshEntitlement()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    private suspend fun queryAllProductDetails(): List<ProductDetails> {
        val subsParams = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    HushCastPlans.PLAY_PRODUCT_LITE,
                    HushCastPlans.PLAY_PRODUCT_PLUS,
                    HushCastPlans.PLAY_PRODUCT_PRO
                ).map { id ->
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(id)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build()
                }
            )
            .build()
        val inappParams = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(HushCastPlans.PLAY_PRODUCT_TOPUP_10H)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()
        val subsRes = billingClient.queryProductDetails(subsParams)
        val inappRes = billingClient.queryProductDetails(inappParams)
        return (subsRes.productDetailsList.orEmpty() + inappRes.productDetailsList.orEmpty())
    }

    private suspend fun ensureConnected() = connectMutex.withLock {
        if (billingClient.isReady) return@withLock
        suspendCancellableCoroutine<Unit> { cont ->
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (!cont.isActive) return
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        cont.resume(Unit)
                    } else {
                        cont.resumeWith(
                            Result.failure(
                                IllegalStateException("Play Billing setup failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
                            )
                        )
                    }
                }

                override fun onBillingServiceDisconnected() {
                    if (cont.isActive) {
                        cont.resumeWith(Result.failure(IllegalStateException("Play Billing service disconnected")))
                    }
                }
            })
        }
    }
}
