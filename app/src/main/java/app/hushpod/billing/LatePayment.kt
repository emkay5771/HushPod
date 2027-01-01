package app.hushpod.billing

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState

/** Says that the last payment failed, with the way to the store's page for the card. Empty when nothing is wrong. */
@Composable
internal fun LatePaymentNotice(entitlement: CloudEntitlementState) {
    if (!entitlement.isLate) return
    val updateCard = rememberManageSubscription(entitlement, toAddCard = true) ?: return
    val plan = HushCastPlans.defaultPlans.firstOrNull { it.id == (entitlement.onHoldPlanId ?: entitlement.planId) } ?: return
    NoticeCard(
        title = stringResource(R.string.billing_late),
        text = if (entitlement.isGrace) {
            stringResource(R.string.billing_late_text, plan.titleText(LocalResources.current))
        } else {
            stringResource(R.string.outside_late_hold)
        }
    ) {
        Button(onClick = updateCard, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.billing_late_card))
        }
    }
}
