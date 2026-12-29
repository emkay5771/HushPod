package app.hushpod.api.sync.websync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.hushpod.BuildConfig
import app.hushpod.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs one Web Sync. Does nothing when this build has no cloud or Web Sync is off. */
class WebSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val outcome = try {
            runOnce(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WebSync", "Sync stopped: ${e.javaClass.simpleName}: ${e.message}")
            WebSyncEngine.Outcome.RETRY
        }
        if (outcome != WebSyncEngine.Outcome.RETRY) return Result.success()
        // After a few quick tries, leave it to the regular run every 15 minutes.
        return if (runAttemptCount < QUICK_TRIES) Result.retry() else Result.failure()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "hushpod_web_sync_periodic"
        private const val IMMEDIATE_WORK_NAME = "hushpod_web_sync_now"
        private const val QUICK_TRIES = 3

        /** Two runs at once would both send the same changes. */
        private val oneAtATime = Mutex()

        fun stateStore(context: Context) =
            WebSyncStateStore(File(context.applicationContext.noBackupFilesDir, "web_sync_state.json"))

        private suspend fun runOnce(context: Context): WebSyncEngine.Outcome = oneAtATime.withLock {
            val keyStore = WebSyncKeyStore(context)
            if (!BuildConfig.HUSHCAST_CLOUD_ENABLED || !keyStore.isOn) return WebSyncEngine.Outcome.OK
            // One sync service at a time: gpodder or Nextcloud would undo what this one does.
            val syncPrefs = SettingsRepository(context).sync
            if (syncPrefs.enable.first() && syncPrefs.auth.first().isNotBlank()) {
                keyStore.lastSyncStatus = WebSyncStatus.OTHER_SYNC_ON
                return WebSyncEngine.Outcome.OK
            }
            val syncKey = WebSyncCrypto.deriveSyncKey(keyStore.loadAccountSecret() ?: return WebSyncEngine.Outcome.OK)
            keyStore.registerCloudAuthProvider()

            val session = WebSyncSession(context)
            val store = stateStore(context)
            val state = store.load(WebSyncEngine.accountTag(syncKey))
            val local = RoomWebSyncLocal(context, state)
            val outcome = WebSyncEngine(session, local, store, state, syncKey).sync()
            keyStore.lastSyncStatus = when (outcome) {
                WebSyncEngine.Outcome.OK -> WebSyncStatus.OK
                WebSyncEngine.Outcome.NOT_ALLOWED -> WebSyncStatus.NO_PLAN
                WebSyncEngine.Outcome.RETRY -> WebSyncStatus.FAILED
            }
            if (outcome != WebSyncEngine.Outcome.OK) return outcome
            keyStore.lastSyncAtMs = System.currentTimeMillis()

            // Files from before a recovery are locked with the lost phone's key.
            keyStore.purgeFilesBeforeMs.takeIf { it > 0 }?.let { before ->
                if (session.call { api, token -> api.purgeFilesBefore(token, before) }.isSuccess) keyStore.purgeFilesBeforeMs = 0
            }
            if (keyStore.purgeFilesBeforeMs == 0L) {
                val scansToUpload = local.scansToShare()
                val moreFingerprints = WebSyncFingerprints(context, session, store, state, syncKey).uploadMissing(scansToUpload)
                val moreTranscripts = WebSyncTranscripts(context, session, store, state, syncKey).uploadMissing(scansToUpload)
                if (moreFingerprints || moreTranscripts) WebSyncTriggers.later()
            }
            outcome
        }

        private fun network(): Constraints =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedulePeriodic(context: Context) {
            if (!BuildConfig.HUSHCAST_CLOUD_ENABLED) return
            val request = PeriodicWorkRequestBuilder<WebSyncWorker>(15, TimeUnit.MINUTES).setConstraints(network()).build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Syncs soon. A run that's already going finishes first, and one that's waiting is enough. */
        fun enqueueNow(context: Context) {
            if (!BuildConfig.HUSHCAST_CLOUD_ENABLED) return
            val workManager = WorkManager.getInstance(context.applicationContext)
            CoroutineScope(Dispatchers.IO).launch {
                val waiting = runCatching { workManager.getWorkInfosForUniqueWork(IMMEDIATE_WORK_NAME).get() }.getOrDefault(emptyList())
                    .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
                if (waiting) return@launch
                val request = OneTimeWorkRequestBuilder<WebSyncWorker>()
                    .setConstraints(network())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                workManager.enqueueUniqueWork(IMMEDIATE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            }
        }

        fun cancel(context: Context) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
        }
    }
}
