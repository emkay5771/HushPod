package app.hushpod.local

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.res.Resources
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.hushpod.R
import app.hushpod.api.db.model.LocalKind
import app.hushpod.background.worker.PodcastEpisodeDownloadWorker

/** Why a book stopped, for someone who isn't looking at the app. Opening it brings up the question. */
object HeldNotice {
    private const val ID = 57001

    fun show(context: Context, question: HeldQuestion, bookTitle: String) {
        if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        PodcastEpisodeDownloadWorker.ensureNotificationChannels(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, ID, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val why = heldWhy(context.resources, question)
        val notification = NotificationCompat.Builder(context, PodcastEpisodeDownloadWorker.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_icon)
            .setContentTitle(title(context, question))
            .setContentText(why)
            .setStyle(NotificationCompat.BigTextStyle().bigText(why))
            .setSubText(bookTitle)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(ID, notification)
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID)
    }

    fun title(context: Context, question: HeldQuestion): String = context.getString(heldTitle(question))
}

/** What the question and the notification are called. */
internal fun heldTitle(question: HeldQuestion): Int {
    val book = question.kind == LocalKind.AUDIOBOOK
    val onItsWay = question.why is HeldWhy.Minutes || question.why == HeldWhy.NotYet
    return when {
        question.why == HeldWhy.Failed -> failedTitle(question.kind, question.oneFile)
        question.skippedAhead && onItsWay -> R.string.local_filter_held_skipped
        !book -> R.string.local_filter_held_file
        question.oneFile -> R.string.local_filter_held_book
        else -> R.string.local_filter_held_part
    }
}

internal fun failedTitle(kind: LocalKind, oneFile: Boolean): Int = when {
    kind != LocalKind.AUDIOBOOK -> R.string.local_filter_held_failed_file
    oneFile -> R.string.local_filter_held_failed_book
    else -> R.string.local_filter_held_failed_part
}

internal fun heldWhy(resources: Resources, question: HeldQuestion): String = when (val why = question.why) {
    HeldWhy.FilesDownloading -> resources.getString(R.string.local_filter_why_downloading)
    HeldWhy.FilesMissing -> resources.getString(R.string.local_filter_files_text, LocalFilter.WORD_FILES_MB)
    HeldWhy.ShowWaits -> resources.getString(
        if (question.kind == LocalKind.AUDIOBOOK) R.string.local_filter_why_book_waits else R.string.local_filter_why_files_wait
    )
    HeldWhy.AppWaits -> resources.getString(R.string.local_filter_why_app_waits)
    HeldWhy.Stopped -> resources.getString(R.string.local_filter_why_stopped)
    HeldWhy.Failed -> resources.getString(R.string.local_filter_why_failed)
    is HeldWhy.Minutes -> resources.getQuantityString(R.plurals.local_filter_why_minutes, why.minutes, why.minutes)
    HeldWhy.NotYet -> resources.getString(R.string.local_filter_why_not_yet)
}
