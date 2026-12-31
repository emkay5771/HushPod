package app.hushpod.background.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.billing.renewalDate
import app.hushpod.ui.DeepLink
import app.hushpod.ui.asPendingIntent

/** The last cloud hours are now kept for what the user picks. Tapping it shows what used the others. */
class CloudHoursNotification(
    private val plan: CloudEntitlementState,
    private val phoneReady: Boolean
) : NotificationContainer() {

    override fun notificationId(): Int = 42100

    override fun channelId(): String = "cloud_hours"

    override fun createChannel(context: Context): NotificationChannel = NotificationChannel(
        channelId(),
        context.getString(R.string.hours_cloud_title),
        NotificationManager.IMPORTANCE_DEFAULT
    )

    override fun createNotification(context: Context): Notification {
        val date = renewalDate(context, plan)
        val text = when {
            date != null && phoneReady -> context.getString(R.string.hours_kept_notice_phone, date)
            date != null -> context.getString(R.string.hours_kept_notice_play, date)
            phoneReady -> context.getString(R.string.hours_kept_notice_phone_no_date)
            else -> context.getString(R.string.hours_kept_notice_play_no_date)
        }
        // A job can go a little past the mark, so this is rounded.
        val hours = ((plan.remainingSeconds + 1800) / 3600).coerceAtLeast(1)
        return NotificationCompat.Builder(context, channelId())
            .setSmallIcon(R.drawable.ic_notification_icon)
            .setContentTitle(context.resources.getQuantityString(R.plurals.hours_kept_notice_title, hours, hours))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(DeepLink.OpenCloudHours().asPendingIntent(context, notificationId()))
            .setAutoCancel(true)
            // Its own group: Android stacks the others together, and opening the stack would clear this one unread.
            .setGroup(channelId())
            .build()
    }
}
