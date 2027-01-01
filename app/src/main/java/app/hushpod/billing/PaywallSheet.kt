package app.hushpod.billing

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Resources
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.websync.PlusOnPlaySheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PaywallSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    /** Opened to add hours: they come first, without the introduction to Plus. */
    topUp: Boolean = false,
    onPlanActivated: (CloudEntitlementState) -> Unit = {},
    onSelectLocalFree: () -> Unit = {}
) {
    if (!visible) return
    if (HushCastCloudFeature.plusOnlyOnPlay) {
        PlusOnPlaySheet(onDismiss)
        return
    }

    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val settings = LocalSettingsRepository.current.hushCast
    val entitlementRepo = remember(context) { HushCastBillingGraph.entitlementRepository(context) }
    val billingProvider = remember(context) { HushCastBillingGraph.billingProvider(context) }

    val entitlement by entitlementRepo.entitlementState.collectAsStateWithLifecycle()
    val storePlans by billingProvider.availablePlans.collectAsStateWithLifecycle()
    val phoneHadTrial by entitlementRepo.phoneHadTrial.collectAsStateWithLifecycle()
    val plans = remember(storePlans, entitlement.provider, phoneHadTrial) {
        storePlans.withoutUsedTrial(entitlement, HushCastBillingGraph.managesSubscriptionsInPlay, phoneHadTrial)
    }
    val catalogState by billingProvider.catalogState.collectAsStateWithLifecycle()

    // On the free trial, a plan chosen here starts today instead of being switched later.
    val startNow = rememberStartPlanNow(entitlement, loadPrices = false, onFinished = {
        onPlanActivated(it)
        onDismiss()
    })
    val outside = rememberOutsidePlan(entitlement)
    // A plan on hold starts again with a new card. Buying another one now could leave two.
    val plansBlocked = outside.blocksPlans || entitlement.onHoldPlanId != null
    val offered = plans
        .map { plan -> startNow.plans.firstOrNull { it.id == plan.id } ?: plan }
        .filter { !plansBlocked || it.kind != BillingKind.SUBSCRIPTION }

    var selectedPlanId by remember(entitlement.planId, entitlement.isQuotaExhausted) {
        mutableStateOf(
            when {
                topUp || entitlement.isQuotaExhausted -> HushCastPlans.PLAN_TOPUP_10H
                else -> HushCastPlans.PLAN_PLUS
            }
        )
    }
    var busy by remember { mutableStateOf(false) }
    var awaitingCheckout by remember { mutableStateOf<AwaitedPurchase?>(null) }
    val manageSubscription = rememberManageSubscription(entitlement)
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var findingPlan by rememberSaveable { mutableStateOf(false) }
    if (findingPlan) {
        HushCastBillingGraph.findPlanDialog?.invoke(
            { found ->
                findingPlan = false
                useCloudAfterPurchase(context)
                statusMessage = restoredText(resources, found)
                onPlanActivated(found)
            },
            { findingPlan = false }
        )
    }

    LaunchedEffect(Unit) {
        billingProvider.refreshCatalog()
        val now = entitlementRepo.refreshEntitlement().getOrNull()
        if (now?.provider == "NONE") entitlementRepo.checkPhoneTrial()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val awaited = awaitingCheckout ?: return@LifecycleEventEffect
        awaitingCheckout = null
        busy = true
        errorMessage = null
        statusMessage = resources.getString(R.string.billing_checking)
        scope.launch {
            val restored = waitForPurchase(awaited.before, awaited.topUp) { billingProvider.restorePurchases() }
            if (restored != null) {
                useCloudAfterPurchase(context)
                if (!awaited.topUp) settings.offerListening()
                statusMessage = resources.getString(R.string.billing_active)
                onPlanActivated(restored)
                onDismiss()
            } else {
                // The notice above the plans already says why a trial didn't start.
                statusMessage = resources.getString(R.string.billing_not_seen_yet)
                    .takeUnless { entitlementRepo.entitlementState.value.trialRefused }
            }
            busy = false
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HushPodPlusWordmark(
                    title = "HushPod",
                    cutoutColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    style = MaterialTheme.typography.headlineMedium,
                    markSize = 26.dp
                )
                Text(
                    text = stringResource(if (topUp) R.string.hours_top_up_subtitle else R.string.billing_cloud_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!topUp) {
                PlusComparisonCard()
                Text(
                    text = stringResource(R.string.billing_compare_self_hosted_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (entitlement.status == "ACTIVE" || entitlement.status == "GRACE" || entitlement.totalAvailableSeconds > 0) {
                CloudUsageMeterCard(entitlement = entitlement)
            }

            if (catalogState == CatalogLoadState.LOADING) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LoadingIndicator(modifier = Modifier.size(16.dp))
                    Text(
                        text = stringResource(R.string.billing_catalog_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (catalogState == CatalogLoadState.ERROR) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.billing_catalog_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { scope.launch { billingProvider.refreshCatalog() } }) {
                        Text(stringResource(R.string.billing_retry))
                    }
                }
            }

            if (!topUp) OutsidePlanNotice(outside, onTopUp = null)
            if (!outside.blocksPlans) LatePaymentNotice(entitlement)
            if (entitlement.trialRefused) {
                NoticeCard(
                    title = stringResource(R.string.trial_refused),
                    text = stringResource(R.string.trial_refused_text)
                )
            } else if (phoneHadTrial && entitlement.provider == "NONE" && !outside.blocksPlans) {
                NoticeCard(
                    title = stringResource(R.string.trial_phone_used),
                    text = stringResource(R.string.trial_phone_used_text)
                )
            }

            val selectedPlan = offered.firstOrNull { it.id == selectedPlanId }
                ?: offered.firstOrNull { it.kind == BillingKind.TOPUP }.takeIf { plansBlocked }
            PlanPicker(
                plans = offered,
                selectedPlanId = selectedPlan?.id ?: selectedPlanId,
                currentPlanId = entitlement.planId,
                currentLabel = stringResource(if (startNow.plans.isEmpty()) R.string.billing_current_badge else R.string.trial_your_trial),
                showTopUpSection = topUp || entitlement.hasActiveCloudAccess || entitlement.isQuotaExhausted,
                topUpFirst = topUp,
                enabled = !busy,
                onSelect = {
                    selectedPlanId = it
                    errorMessage = null
                    statusMessage = null
                }
            )

            errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            val canPurchaseSelected = selectedPlan != null &&
                (selectedPlan.kind == BillingKind.FREE_LOCAL ||
                    (catalogState == CatalogLoadState.READY && selectedPlan.isPriceLoaded))
            val startsNow = selectedPlan != null && startNow.plans.any { it.id == selectedPlan.id }
            // With a plan from the website, changing it happens on the page where it's managed.
            val switchPlan = manageSubscription?.takeIf {
                !startsNow && selectedPlan?.kind == BillingKind.SUBSCRIPTION && billingProvider.switchesOnManagePage(entitlement)
            }

            if (selectedPlan?.trialDays != null && selectedPlan.trialHours != null) {
                Text(
                    text = stringResource(R.string.billing_trial_hours, selectedPlan.trialDays, selectedPlan.trialHours),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (startsNow) {
                Text(
                    text = stringResource(R.string.trial_choose_text) + " " + startNowTerms(selectedPlan!!),
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            // A late plan is kept by updating the card, not by buying it again. The note above has that button.
            val alreadyTheirs = entitlement.isLate && selectedPlan?.id == entitlement.planId
            if (!alreadyTheirs) Button(
                enabled = !busy && !startNow.busy && canPurchaseSelected,
                onClick = {
                    val plan = selectedPlan ?: return@Button
                    errorMessage = null
                    statusMessage = null
                    if (plan.kind == BillingKind.FREE_LOCAL) {
                        onSelectLocalFree()
                        onDismiss()
                        return@Button
                    }
                    if (startsNow) {
                        startNow.start(plan)
                        return@Button
                    }
                    if (switchPlan != null) {
                        switchPlan()
                        return@Button
                    }
                    val hostActivity = activity
                    if (hostActivity == null) {
                        errorMessage = resources.getString(R.string.billing_no_activity)
                        return@Button
                    }
                    busy = true
                    scope.launch {
                        when (val result = billingProvider.launchPurchase(hostActivity, plan.id)) {
                            is PurchaseResult.Success -> {
                                useCloudAfterPurchase(context)
                                if (plan.kind != BillingKind.TOPUP) settings.offerListening()
                                statusMessage = resources.getString(R.string.billing_active)
                                onPlanActivated(result.entitlement)
                                onDismiss()
                            }
                            is PurchaseResult.Pending -> {
                                if (plan.kind != BillingKind.TOPUP && !entitlement.hasPlan) settings.waitForPlan()
                                statusMessage = result.message ?: resources.getString(R.string.billing_purchase_pending)
                            }
                            is PurchaseResult.PendingExternalCheckout -> {
                                awaitingCheckout = AwaitedPurchase(entitlement, topUp = plan.kind == BillingKind.TOPUP)
                                if (plan.kind != BillingKind.TOPUP && !entitlement.hasPlan) settings.waitForPlan()
                                statusMessage = resources.getString(R.string.billing_pending_external)
                            }
                            is PurchaseResult.Booked -> {
                                val start = result.startsEpochSec
                                statusMessage = if (start == null) {
                                    resources.getString(R.string.billing_downgrade_booked_no_date, plan.titleText(resources))
                                } else {
                                    resources.getString(R.string.billing_downgrade_booked, plan.titleText(resources), formatEpochDate(context, start))
                                }
                            }
                            PurchaseResult.Cancelled -> {
                                statusMessage = resources.getString(R.string.billing_cancelled)
                            }
                            PurchaseResult.Declined -> errorMessage = PurchaseProblem.NOT_FINISHED.text(resources)
                            is PurchaseResult.Failure -> {
                                Log.w("HushPodBilling", result.message, result.cause)
                                errorMessage = result.problem.text(resources)
                            }
                        }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                if (busy) {
                    LoadingIndicator(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    when {
                        selectedPlan == null -> stringResource(R.string.billing_cta_continue)
                        selectedPlan.kind == BillingKind.FREE_LOCAL -> stringResource(R.string.billing_cta_local_free)
                        selectedPlan.kind == BillingKind.TOPUP -> stringResource(
                            R.string.billing_cta_topup,
                            selectedPlan.priceText(resources)
                        )
                        startsNow -> stringResource(
                            R.string.trial_start_now_price,
                            selectedPlan.titleText(resources),
                            selectedPlan.priceToday
                        )
                        switchPlan != null -> stringResource(R.string.billing_change_plan)
                        selectedPlan.trialDays != null -> stringResource(
                            R.string.billing_cta_trial,
                            stringResource(R.string.billing_trial_days, selectedPlan.trialDays),
                            selectedPlan.priceText(resources)
                        )
                        !selectedPlan.trialLabel.isNullOrBlank() -> stringResource(
                            R.string.billing_cta_trial,
                            selectedPlan.trialLabel,
                            selectedPlan.priceText(resources)
                        )
                        else -> stringResource(
                            R.string.billing_cta_subscribe,
                            selectedPlan.titleText(resources),
                            selectedPlan.priceText(resources)
                        )
                    }
                )
            }

            Text(
                text = stringResource(
                    if (HushCastBillingGraph.managesSubscriptionsInPlay) {
                        R.string.billing_auto_renew_disclosure
                    } else {
                        R.string.billing_auto_renew_disclosure_web
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TextButton(
                enabled = !busy,
                onClick = {
                    onSelectLocalFree()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.billing_keep_free),
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (manageSubscription != null) Arrangement.SpaceBetween else Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        errorMessage = null
                        scope.launch {
                            billingProvider.restorePurchases().fold(
                                onSuccess = { restored ->
                                    // A restored plan can have all its hours used.
                                    if (restored.hasPlan) {
                                        statusMessage = restoredText(resources, restored)
                                        if (restored.hasActiveCloudAccess) onPlanActivated(restored)
                                    } else if (HushCastBillingGraph.findPlanDialog != null) {
                                        findingPlan = true
                                    } else {
                                        statusMessage = resources.getString(R.string.billing_no_active_sub)
                                    }
                                },
                                onFailure = {
                                    Log.w("HushPodBilling", "Restore failed", it)
                                    errorMessage = resources.getString(R.string.billing_restore_failed)
                                }
                            )
                            busy = false
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.billing_restore))
                }

                if (manageSubscription != null) {
                    TextButton(
                        enabled = !busy,
                        onClick = manageSubscription
                    ) {
                        Text(stringResource(R.string.billing_manage_subscription))
                    }
                }
            }

            val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { uriHandler.openUri(app.hushpod.PRIVACY_POLICY_URL) }
                ) {
                    Text(stringResource(R.string.billing_privacy_policy), style = MaterialTheme.typography.labelMedium)
                }
                Text(
                    "·",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = { uriHandler.openUri(app.hushpod.TERMS_OF_SERVICE_URL) }
                ) {
                    Text(stringResource(R.string.billing_terms_of_service), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** What the account had before the browser opened, to tell a new purchase from an old plan. */
private data class AwaitedPurchase(val before: CloudEntitlementState, val topUp: Boolean)

@Composable
private fun PlusComparisonCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.weight(1.3f))
                Text(
                    text = stringResource(R.string.billing_compare_free),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(0.9f)
                )
                Row(
                    modifier = Modifier.weight(1.0f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HushPodPlusMark(
                        size = 13.dp,
                        cutoutColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.billing_plus_badge),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_web_sync),
                freeValue = stringResource(R.string.billing_compare_web_sync_free),
                plusValue = stringResource(R.string.billing_compare_web_sync_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_hours),
                freeValue = stringResource(R.string.billing_compare_hours_free),
                plusValue = stringResource(R.string.billing_compare_hours_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_muting),
                freeValue = stringResource(R.string.billing_compare_muting_free),
                plusValue = stringResource(R.string.billing_compare_muting_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_chapters),
                freeValue = stringResource(R.string.billing_compare_chapters_free),
                plusValue = stringResource(R.string.billing_compare_chapters_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_books),
                freeValue = stringResource(R.string.billing_compare_books_free),
                plusValue = stringResource(R.string.billing_compare_books_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_battery),
                freeValue = stringResource(R.string.billing_compare_battery_free),
                plusValue = stringResource(R.string.billing_compare_battery_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_icons),
                freeValue = stringResource(R.string.billing_compare_icons_free),
                plusValue = stringResource(R.string.billing_compare_icons_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_themes),
                freeValue = stringResource(R.string.billing_compare_icons_free),
                plusValue = stringResource(R.string.billing_compare_themes_plus)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ComparisonRow(
                feature = stringResource(R.string.billing_compare_sounds),
                freeValue = stringResource(R.string.billing_compare_icons_free),
                plusValue = stringResource(R.string.billing_compare_sounds_plus)
            )
        }
    }
}

@Composable
private fun ComparisonRow(
    feature: String,
    freeValue: String,
    plusValue: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = feature,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = freeValue,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(0.9f)
        )
        Text(
            text = plusValue,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1.0f)
        )
    }
}

@Composable
fun PlanPicker(
    plans: List<SubscriptionPlan>,
    selectedPlanId: String,
    currentPlanId: String?,
    showTopUpSection: Boolean = true,
    topUpFirst: Boolean = false,
    enabled: Boolean = true,
    currentLabel: String = stringResource(R.string.billing_current_badge),
    onSelect: (String) -> Unit
) {
    val subscriptions = plans.filter { it.kind == BillingKind.SUBSCRIPTION || it.kind == BillingKind.TRIAL }
    val topUps = plans.filter { it.kind == BillingKind.TOPUP }

    @Composable
    fun TopUps() {
        PlanSectionLabel(stringResource(R.string.billing_section_topup))
        topUps.forEach { plan ->
            PlanOptionRow(
                plan = plan,
                selected = plan.id == selectedPlanId,
                isCurrent = false,
                currentLabel = currentLabel,
                enabled = enabled,
                onSelect = onSelect
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (topUpFirst && topUps.isNotEmpty()) {
            TopUps()
            Spacer(Modifier.height(2.dp))
            if (subscriptions.isNotEmpty()) PlanSectionLabel(stringResource(R.string.billing_section_monthly))
        }
        if (subscriptions.isNotEmpty()) {
            subscriptions.forEach { plan ->
                PlanOptionRow(
                    plan = plan,
                    selected = plan.id == selectedPlanId,
                    isCurrent = plan.id == currentPlanId,
                    currentLabel = currentLabel,
                    enabled = enabled,
                    onSelect = onSelect
                )
            }
        }
        if (!topUpFirst && topUps.isNotEmpty() && (showTopUpSection || subscriptions.isEmpty())) {
            Spacer(Modifier.height(2.dp))
            TopUps()
        }
    }
}

@Composable
private fun PlanSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
    )
}

@Composable
private fun PlanOptionRow(
    plan: SubscriptionPlan,
    selected: Boolean,
    isCurrent: Boolean,
    currentLabel: String,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    val resources = LocalResources.current
    Surface(
        onClick = { if (enabled) onSelect(plan.id) },
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RadioButton(
                selected = selected,
                onClick = if (enabled) ({ onSelect(plan.id) }) else null,
                enabled = enabled
            )
            Column(modifier = Modifier.weight(1f)) {
                // With a large font, the label moves below the name instead of breaking in two.
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = plan.titleText(resources),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    val tag = when {
                        isCurrent -> currentLabel
                        plan.trialDays != null -> stringResource(R.string.billing_trial_days, plan.trialDays)
                        !plan.trialLabel.isNullOrBlank() -> plan.trialLabel
                        else -> plan.badgeText(resources)
                    }
                    if (!tag.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (plan.isRecommended) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            }
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (plan.isRecommended) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = listOf(plan.hoursText(resources), plan.subtitleText(resources)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = plan.priceText(resources),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CloudUsageMeterCard(
    entitlement: CloudEntitlementState,
    modifier: Modifier = Modifier,
    onActionClick: (() -> Unit)? = null,
    actionLabel: String? = null
) {
    val hasQuota = entitlement.hasActiveCloudAccess || entitlement.totalAvailableSeconds > 0
    val total = entitlement.totalAvailableSeconds.coerceAtLeast(1)
    val remaining = entitlement.remainingSeconds.coerceAtLeast(0)
    val used = entitlement.usedSeconds.coerceAtLeast(0)
    val fraction = (remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    val suffix = if (entitlement.isStale) stringResource(R.string.billing_stale_suffix) else ""
                    Text(
                        text = listOf(planDisplayName(entitlement.planId), suffix.trim()).joinToString(" ").trim(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (hasQuota) {
                    Text(
                        text = stringResource(R.string.billing_hours_left, formatCloudDuration(remaining)),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (hasQuota) {
                LinearWavyProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        !hasQuota -> stringResource(R.string.billing_free_no_hours_summary)
                        entitlement.isQuotaExhausted -> stringResource(R.string.billing_quota_exhausted)
                        else -> stringResource(
                            R.string.billing_usage_summary,
                            formatCloudDuration(used),
                            formatCloudDuration(entitlement.totalAvailableSeconds)
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (onActionClick != null && !actionLabel.isNullOrBlank()) {
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onActionClick) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

fun formatCloudDuration(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    val mins = clamped / 60
    if (mins < 60) return "${mins}m"
    val hours = mins / 60
    val remMins = mins % 60
    return if (remMins == 0) "${hours}h" else "${hours}h ${remMins}m"
}

@Composable
private fun planDisplayName(planId: String): String = when (planId) {
    HushCastPlans.PLAN_LITE -> "HushPod Lite"
    HushCastPlans.PLAN_PLUS -> "HushPod Plus"
    HushCastPlans.PLAN_PRO -> "HushPod Pro"
    HushCastPlans.PLAN_FREE -> stringResource(R.string.plan_free)
    "topup" -> stringResource(R.string.plan_topup) // Only bought hours, without a plan.
    else -> planId.replaceFirstChar { it.uppercaseChar() }
}

internal fun restoredText(resources: Resources, restored: CloudEntitlementState): String {
    val id = if (restored.planId == "topup") HushCastPlans.PLAN_TOPUP_10H else restored.planId
    val name = HushCastPlans.defaultPlans.firstOrNull { it.id == id }?.titleText(resources) ?: "HushPod Plus"
    return resources.getString(R.string.billing_restored, name, formatCloudDuration(restored.remainingSeconds))
}

internal fun manageSubscriptionUrl(packageName: String, planId: String?): String {
    val product = HushCastPlans.defaultPlans.firstOrNull { it.id == planId && it.kind == BillingKind.SUBSCRIPTION }?.playProductId
    val list = "https://play.google.com/store/account/subscriptions"
    return if (product == null) "$list?package=$packageName" else "$list?sku=$product&package=$packageName"
}

/** Opens this plan's own page in Google Play. Without a plan it opens the list of all subscriptions. */
fun openManageSubscription(context: Context, planId: String? = null): Result<Unit> {
    val url = manageSubscriptionUrl(context.packageName, planId)
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching { context.startActivity(intent) }
}

internal fun useCloudAfterPurchase(context: Context) {
    if (HushCastPrefs.getWorkerMode(context) != WorkerMode.SELF_HOSTED) {
        HushCastPrefs.setWorkerMode(context, WorkerMode.HUSHCAST_CLOUD)
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
