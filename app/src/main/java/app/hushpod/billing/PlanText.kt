package app.hushpod.billing

import android.content.res.Resources
import app.hushpod.R

/*
 * Plan names and descriptions in the phone's language. The server's own texts are English, and are only shown for a
 * plan this version doesn't know yet. Prices and hours always come from the store and the server.
 */

private val Digits = Regex("""\d+""")

fun SubscriptionPlan.titleText(resources: Resources): String = when (id) {
    HushCastPlans.PLAN_LITE -> resources.getString(R.string.plan_lite)
    HushCastPlans.PLAN_PLUS -> resources.getString(R.string.plan_standard)
    HushCastPlans.PLAN_PRO -> resources.getString(R.string.plan_pro)
    HushCastPlans.PLAN_TOPUP_10H -> resources.getString(R.string.plan_topup)
    HushCastPlans.PLAN_FREE -> resources.getString(R.string.plan_free)
    else -> title
}

fun SubscriptionPlan.subtitleText(resources: Resources): String = when (id) {
    HushCastPlans.PLAN_LITE -> resources.getString(R.string.plan_lite_desc)
    HushCastPlans.PLAN_PLUS -> resources.getString(R.string.plan_standard_desc)
    HushCastPlans.PLAN_PRO -> resources.getString(R.string.plan_pro_desc)
    HushCastPlans.PLAN_TOPUP_10H -> resources.getString(R.string.plan_topup_desc)
    HushCastPlans.PLAN_FREE -> resources.getString(R.string.plan_free_desc)
    else -> subtitle
}

fun SubscriptionPlan.hoursText(resources: Resources): String {
    if (kind == BillingKind.FREE_LOCAL) return resources.getString(R.string.plan_no_limit)
    val hours = Digits.find(hoursLabel)?.value?.toIntOrNull() ?: return hoursLabel
    return resources.getQuantityString(
        if (kind == BillingKind.TOPUP) R.plurals.plan_hours_once else R.plurals.plan_hours_monthly, hours, hours
    )
}

fun SubscriptionPlan.badgeText(resources: Resources): String? = when {
    badge == null -> null
    id == HushCastPlans.PLAN_PLUS -> resources.getString(R.string.plan_badge_popular)
    id == HushCastPlans.PLAN_PRO -> resources.getString(R.string.plan_badge_value)
    else -> badge
}

fun SubscriptionPlan.priceText(resources: Resources): String =
    if (priceLabel.endsWith(PER_MONTH)) {
        resources.getString(R.string.plan_price_monthly, priceLabel.removeSuffix(PER_MONTH))
    } else {
        priceLabel
    }

/** The price without "a month", for what is paid today. */
val SubscriptionPlan.priceToday: String get() = priceLabel.removeSuffix(PER_MONTH)

val SubscriptionPlan.monthlyHours: Int get() = Digits.find(hoursLabel)?.value?.toIntOrNull() ?: 0

private const val PER_MONTH = "/mo"

fun PurchaseProblem.text(resources: Resources): String = resources.getString(
    when (this) {
        PurchaseProblem.NOT_FINISHED -> R.string.purchase_not_finished
        PurchaseProblem.NOT_AVAILABLE -> R.string.purchase_not_available
        PurchaseProblem.NOT_CONFIRMED -> R.string.purchase_not_confirmed
        PurchaseProblem.OUTSIDE_PLAN -> R.string.outside_blocked
        PurchaseProblem.NOT_STARTED -> R.string.trial_not_started
        PurchaseProblem.TRIAL_USED -> R.string.trial_phone_used
    }
)
