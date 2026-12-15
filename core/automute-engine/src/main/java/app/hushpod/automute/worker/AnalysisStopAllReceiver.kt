package app.hushpod.automute.worker

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.storage.AutoMuteDatabase
import java.util.concurrent.TimeUnit

/**
 * "Stop all" on the analysis notification (F1): cancels the running analysis and every one queued
 * behind it, and marks the queued episodes Cancelled so automatic analysis (play, tune, prewarm)
 * leaves them alone for [EpisodeAnalysisWorker.USER_CANCEL_HOLD_MS].
 */
class AnalysisStopAllReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STOP_ALL) return
        val appContext = context.applicationContext
        val pending = goAsync()
        Thread({
            try {
                val wm = WorkManager.getInstance(appContext)
                val episodeIds = runCatching {
                    wm.getWorkInfosByTag(EpisodeAnalysisWorker.ANALYSIS_QUEUE_NAME).get(3, TimeUnit.SECONDS)
                        .filter { !it.state.isFinished && EpisodeAnalysisWorker.REALIGN_TAG !in it.tags }
                        .flatMap { info -> info.tags.filter { it.startsWith("episode:") }.map { it.removePrefix("episode:") } }
                        .distinct()
                }.getOrDefault(emptyList())
                EpisodeAnalysisWorker.cancelAll(appContext)
                val dao = AutoMuteDatabase.getInstance(appContext).dao()
                kotlinx.coroutines.runBlocking {
                    for (episodeId in episodeIds) {
                        val existing = runCatching { dao.getStatus(episodeId) }.getOrNull() ?: continue
                        if (existing.badge == ReadinessBadge.READY.name) continue
                        val wordMuteReady = existing.badge == ReadinessBadge.WORD_MUTE_READY.name
                        dao.upsertStatus(
                            existing.copy(
                                badge = if (wordMuteReady) existing.badge else ReadinessBadge.NOT_PROCESSED.name,
                                progressPercent = if (wordMuteReady) 100 else existing.progressPercent,
                                stageLabel = if (wordMuteReady) "Cancelled (Word-Mute Ready)" else "Cancelled",
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                }
            } finally {
                pending.finish()
            }
        }, "HushCast-StopAll").start()
    }

    companion object {
        const val ACTION_STOP_ALL = "app.hushpod.automute.action.STOP_ALL_ANALYSIS"

        fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, AnalysisStopAllReceiver::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        private const val REQUEST_CODE = 41000
    }
}
