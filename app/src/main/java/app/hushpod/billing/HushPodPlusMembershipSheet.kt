package app.hushpod.billing

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CreditCardOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreTime
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import java.util.Date

sealed interface MembershipDuration {
    data object Today : MembershipDuration
    data class Days(val days: Int) : MembershipDuration
    data class Months(val months: Int) : MembershipDuration
    data class Years(val years: Int, val extraMonths: Int) : MembershipDuration
}

/** Computes a human-friendly membership tenure from epoch seconds. */
fun computeMembershipDuration(
    memberSinceEpochSec: Long,
    nowEpochSec: Long = System.currentTimeMillis() / 1000L,
): MembershipDuration {
    val elapsedDays = ((nowEpochSec - memberSinceEpochSec).coerceAtLeast(0L) / 86_400L).toInt()
    return when {
        elapsedDays < 1 -> MembershipDuration.Today
        elapsedDays < 30 -> MembershipDuration.Days(elapsedDays)
        elapsedDays < 365 -> MembershipDuration.Months((elapsedDays / 30).coerceAtLeast(1))
        else -> {
            val years = elapsedDays / 365
            val extraMonths = (elapsedDays % 365) / 30
            MembershipDuration.Years(years, extraMonths)
        }
    }
}

fun formatMembershipDuration(
    context: Context,
    memberSinceEpochSec: Long,
    nowEpochSec: Long = System.currentTimeMillis() / 1000L,
): String = when (val d = computeMembershipDuration(memberSinceEpochSec, nowEpochSec)) {
    MembershipDuration.Today -> context.getString(R.string.billing_member_duration_today)
    is MembershipDuration.Days ->
        if (d.days == 1) context.getString(R.string.billing_member_duration_day_one)
        else context.getString(R.string.billing_member_duration_days, d.days)
    is MembershipDuration.Months ->
        if (d.months == 1) context.getString(R.string.billing_member_duration_month_one)
        else context.getString(R.string.billing_member_duration_months, d.months)
    is MembershipDuration.Years -> when {
        d.years == 1 && d.extraMonths == 0 -> context.getString(R.string.billing_member_duration_year_one)
        d.years == 1 && d.extraMonths == 1 -> context.getString(R.string.billing_member_duration_year_one_month_one)
        d.years == 1 -> context.getString(R.string.billing_member_duration_year_one_months, d.extraMonths)
        d.extraMonths == 0 -> context.getString(R.string.billing_member_duration_years, d.years)
        d.extraMonths == 1 -> context.getString(R.string.billing_member_duration_years_month_one, d.years)
        else -> context.getString(R.string.billing_member_duration_years_months, d.years, d.extraMonths)
    }
}

internal fun formatEpochDate(context: Context, epochSec: Long): String =
    DateFormat.getMediumDateFormat(context).format(Date(epochSec * 1000L))

private fun membershipTierName(planId: String): String = when (planId) {
    HushCastPlans.PLAN_LITE -> "HushPod Lite"
    HushCastPlans.PLAN_PLUS -> "HushPod Plus"
    HushCastPlans.PLAN_PRO -> "HushPod Pro"
    else -> "HushPod Plus"
}

/**
 * Slick membership summary card shown at the top of Settings when HushPod Cloud is enabled.
 * Celebrates active subscribers with a thank-you note and tenure; invites free users to explore Plus.
 */
@Composable
fun HushPodPlusSettingsCard(
    entitlement: CloudEntitlementState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onTopUp: () -> Unit = onClick,
) {
    val context = LocalContext.current
    val isMember = entitlement.hasPlan
    val cs = MaterialTheme.colorScheme

    val cardBorder = if (isMember) {
        BorderStroke(1.dp, cs.primary.copy(alpha = 0.28f))
    } else {
        BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.7f))
    }
    val gradient = if (isMember) {
        Brush.linearGradient(
            colors = listOf(
                cs.primaryContainer.copy(alpha = 0.92f),
                cs.tertiaryContainer.copy(alpha = 0.72f),
                cs.secondaryContainer.copy(alpha = 0.95f),
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                cs.surfaceContainerHigh,
                cs.surfaceContainerHighest.copy(alpha = 0.85f),
            )
        )
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        border = cardBorder,
        color = Color.Transparent,
        tonalElevation = if (isMember) 2.dp else 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
        ) {
            // Subtle celebratory glow behind the emblem
            if (isMember) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(cs.primary.copy(alpha = 0.16f), Color.Transparent),
                            center = Offset(size.width * 0.92f, size.height * 0.15f),
                            radius = size.minDimension * 1.15f,
                        ),
                        center = Offset(size.width * 0.92f, size.height * 0.15f),
                        radius = size.minDimension * 1.15f,
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(cs.tertiary.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(size.width * 0.08f, size.height * 0.95f),
                            radius = size.minDimension * 0.9f,
                        ),
                        center = Offset(size.width * 0.08f, size.height * 0.95f),
                        radius = size.minDimension * 0.9f,
                    )
                }
            }

            if (isMember) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = cs.surface.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.25f)),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    HushPodPlusMark(
                                        size = 20.dp,
                                        cutoutColor = cs.surface
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = cs.surface.copy(alpha = 0.72f),
                            ) {
                                Text(
                                    text = membershipTierName(entitlement.planId),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = cs.primary.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = if (entitlement.isQuotaExhausted) {
                                    stringResource(R.string.hours_none_left)
                                } else {
                                    stringResource(
                                        R.string.billing_hours_left,
                                        formatCloudDuration(entitlement.remainingSeconds)
                                    )
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.billing_member_thank_you_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onPrimaryContainer
                        )
                        val since = entitlement.memberSinceEpochSec
                        val subLine = if (entitlement.isLate) {
                            stringResource(R.string.billing_late)
                        } else if (since != null && since > 0L) {
                            val duration = remember(since, context) { formatMembershipDuration(context, since) }
                            val date = remember(since, context) { formatEpochDate(context, since) }
                            stringResource(R.string.billing_member_tenure_line, duration, date)
                        } else {
                            stringResource(R.string.billing_member_thank_you_short)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    entitlement.isLate -> Icons.Rounded.CreditCardOff
                                    since != null && since > 0L -> Icons.Rounded.CalendarMonth
                                    else -> Icons.Rounded.Favorite
                                },
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = cs.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Text(
                                text = subLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onPrimaryContainer.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (entitlement.isQuotaExhausted) {
                        Text(
                            text = listOfNotNull(
                                hoursRenewText(entitlement),
                                stringResource(R.string.hours_out_card),
                            ).joinToString(" "),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (entitlement.isQuotaExhausted) {
                            Button(onClick = onTopUp) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.hours_top_up))
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = stringResource(R.string.billing_member_view_benefits),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = cs.primary
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = cs.primaryContainer.copy(alpha = 0.85f),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HushPodPlusMark(size = 22.dp, cutoutColor = cs.primaryContainer)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.billing_cloud_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface
                        )
                        Text(
                            text = stringResource(if (entitlement.isLate) R.string.billing_late else R.string.billing_member_explore_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = cs.primary
                    ) {
                        Text(
                            text = stringResource(R.string.billing_member_explore_cta),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-screen-feel bottom sheet celebrating a HushPod Plus member, showing their thank-you message,
 * how long they've been subscribed, cloud usage, and every active benefit with quick links.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HushPodPlusMembershipSheet(
    visible: Boolean,
    entitlement: CloudEntitlementState,
    onDismiss: () -> Unit,
    onOpenPaywall: () -> Unit,
    onTopUp: () -> Unit,
    onOpenWebSync: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenSounds: () -> Unit,
) {
    if (!visible) return
    val context = LocalContext.current
    val startNow = rememberStartPlanNow(entitlement)
    val outside = rememberOutsidePlan(entitlement, onEnded = {
        onDismiss()
        onOpenPaywall()
    })
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) { runCatching { HushCastBillingGraph.entitlementRepository(context).refreshEntitlement() } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero celebration card
            Surface(
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.28f)),
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    cs.primaryContainer,
                                    cs.tertiaryContainer.copy(alpha = 0.85f),
                                    cs.secondaryContainer,
                                )
                            )
                        )
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(cs.primary.copy(alpha = 0.18f), Color.Transparent),
                                center = Offset(size.width * 0.5f, 0f),
                                radius = size.width * 0.65f,
                            ),
                            center = Offset(size.width * 0.5f, 0f),
                            radius = size.width * 0.65f,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = cs.surface.copy(alpha = 0.92f),
                            border = BorderStroke(1.5.dp, cs.primary.copy(alpha = 0.35f)),
                            shadowElevation = 4.dp,
                            modifier = Modifier.size(60.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                HushPodPlusMark(size = 34.dp, cutoutColor = cs.surface)
                            }
                        }

                        val statusLabel = when {
                            entitlement.isTrial -> stringResource(R.string.billing_member_status_trial)
                            entitlement.isLate -> stringResource(R.string.billing_member_status_grace)
                            else -> stringResource(R.string.billing_member_status_active)
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = cs.surface.copy(alpha = 0.78f),
                        ) {
                            Text(
                                text = "${membershipTierName(entitlement.planId)} · $statusLabel",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSurface,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }

                        Text(
                            text = stringResource(R.string.billing_member_thank_you_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = cs.onPrimaryContainer,
                            textAlign = TextAlign.Center
                        )

                        Text(
                            text = stringResource(R.string.billing_member_thank_you_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onPrimaryContainer.copy(alpha = 0.86f),
                            textAlign = TextAlign.Center
                        )

                        entitlement.memberSinceEpochSec?.takeIf { it > 0L }?.let { since ->
                            Spacer(Modifier.height(2.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = cs.surface.copy(alpha = 0.84f),
                                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.22f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Favorite,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = cs.primary
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = formatMembershipDuration(context, since),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = cs.onSurface
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.billing_member_since_date,
                                                formatEpochDate(context, since)
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Cloud usage meter + renewal date
            if (outside.paysTwice) OutsidePlanNotice(outside, onTopUp = null)
            if (!outside.blocksPlans) LatePaymentNotice(entitlement)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CloudUsageMeterCard(entitlement = entitlement)
                entitlement.periodEndEpochSec?.takeIf { it > 0L && !outside.blocksPlans && !entitlement.isLate }?.let { endSec ->
                    val trialText = if (entitlement.isTrial) hoursRenewText(entitlement) else null
                    val renewalText = if (trialText != null) {
                        trialText
                    } else if (entitlement.autoRenewing) {
                        stringResource(R.string.billing_member_renews_on, formatEpochDate(context, endSec))
                    } else {
                        stringResource(R.string.billing_member_active_through, formatEpochDate(context, endSec))
                    }
                    Text(
                        text = renewalText,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }

            if (outside.blocksPlans) {
                OutsidePlanNotice(outside, onTopUp = {
                    onDismiss()
                    onTopUp()
                })
            } else if (startNow.trialPlan != null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StartNowRows(startNow)
                    HoursOption(
                        icon = Icons.Rounded.MoreTime,
                        title = stringResource(R.string.hours_top_up),
                        description = stringResource(R.string.hours_out_top_up_desc),
                        onClick = {
                            onDismiss()
                            onTopUp()
                        }
                    )
                }
            }

            // Active benefits list
            Text(
                text = stringResource(R.string.billing_member_benefits_header),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MembershipBenefitRow(
                    icon = Icons.Rounded.Bolt,
                    title = stringResource(R.string.billing_member_benefit_cloud_title),
                    description = stringResource(R.string.billing_member_benefit_cloud_desc),
                    containerColor = cs.primaryContainer,
                    iconTint = cs.onPrimaryContainer,
                )
                MembershipBenefitRow(
                    icon = Icons.Rounded.Computer,
                    title = stringResource(R.string.billing_member_benefit_web_title),
                    description = stringResource(R.string.billing_member_benefit_web_desc),
                    containerColor = cs.tertiaryContainer,
                    iconTint = cs.onTertiaryContainer,
                    onClick = {
                        onDismiss()
                        onOpenWebSync()
                    }
                )
                MembershipBenefitRow(
                    icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    title = stringResource(R.string.billing_member_benefit_chapters_title),
                    description = stringResource(R.string.billing_member_benefit_chapters_desc),
                    containerColor = cs.secondaryContainer,
                    iconTint = cs.onSecondaryContainer,
                )
                MembershipBenefitRow(
                    icon = Icons.Rounded.Palette,
                    title = stringResource(R.string.billing_member_benefit_icons_title),
                    description = stringResource(R.string.billing_member_benefit_icons_desc),
                    containerColor = cs.primaryContainer.copy(alpha = 0.78f),
                    iconTint = cs.onPrimaryContainer,
                    onClick = {
                        onDismiss()
                        onOpenAppearance()
                    }
                )
                MembershipBenefitRow(
                    icon = Icons.Rounded.MusicNote,
                    title = stringResource(R.string.billing_member_benefit_sounds_title),
                    description = stringResource(R.string.billing_member_benefit_sounds_desc),
                    containerColor = cs.tertiaryContainer.copy(alpha = 0.78f),
                    iconTint = cs.onTertiaryContainer,
                    onClick = {
                        onDismiss()
                        onOpenSounds()
                    }
                )
            }

            // Actions
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!outside.blocksPlans && startNow.trialPlan == null && !entitlement.isLate) {
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenPaywall()
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text(stringResource(R.string.billing_member_change_plan))
                    }
                }
                rememberManageSubscription(entitlement)?.let { manageSubscription ->
                    OutlinedButton(
                        onClick = manageSubscription,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(stringResource(R.string.billing_manage_subscription))
                    }
                }
            }
        }
    }
}

@Composable
private fun MembershipBenefitRow(
    icon: ImageVector,
    title: String,
    description: String,
    containerColor: Color,
    iconTint: Color,
    onClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(containerColor)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = iconTint
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (onClick != null) Icons.AutoMirrored.Rounded.KeyboardArrowRight else Icons.Rounded.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (onClick != null) cs.onSurfaceVariant else cs.primary
            )
        }
    }
}
