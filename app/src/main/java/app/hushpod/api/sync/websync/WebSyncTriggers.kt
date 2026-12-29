package app.hushpod.api.sync.websync

import android.content.Context
import android.os.SystemClock
import app.hushpod.PodcastGridOrganization
import app.hushpod.SettingsRepository
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.manager.DatabaseManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** Decides when to sync: soon after a change on this phone, when the app opens, and every 15 minutes. */
object WebSyncTriggers {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val soon = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var started = false

    /** Starts watching for changes. Safe to call more than once. */
    @Synchronized
    fun start(context: Context) {
        val appContext = context.applicationContext
        val keyStore = WebSyncKeyStore(appContext)
        if (!keyStore.isOn) return
        WebSyncWorker.schedulePeriodic(appContext)
        if (started) return
        started = true

        val library = DatabaseManager.build(appContext).invalidationTracker
        val scans = AutoMuteDatabase.getInstance(appContext).invalidationTracker
        val settings = SettingsRepository(appContext)
        val syncNow: () -> Unit = { if (keyStore.isOn) WebSyncWorker.enqueueNow(appContext) }

        val changes = merge(
            soon,
            library.createFlow(
                "podcastSubscription", "playbackQueue", "episodeChapter",
                "station", "station_show", "station_dismissal", "station_detour",
                emitInitialState = false,
            ).unit(),
            PodcastGridOrganization.state.drop(1).unit(),
            scans.createFlow("mute_rules", "mute_segments", "podcast_ad_policy", emitInitialState = false).unit(),
            EpisodeAnalysisWorker.analysisCompletedEvents.unit(),
            HushCastPrefs.filterSettingsFlow(appContext).distinctUntilChanged().drop(1).unit(),
            combine(
                settings.hushCast.wordMutingEnabled,
                settings.hushCast.muteActionMode,
                settings.hushCast.wordSound,
                settings.hushCast.adPolicyMode,
                settings.hushCast.adAutoSkipScope,
                settings.hushCast.adAutoSkipClasses,
            ) { values -> values.toList() }.distinctUntilChanged().drop(1).unit(),
        )
        scope.launch { changes.catch { }.onceSettled(quietMs = 2_500, atMostMs = 15_000, action = syncNow) }
        // While listening, sync roughly every 20–60s so switching devices feels immediate.
        val listening = library.createFlow("podcastEpisodePlayState", emitInitialState = false).unit()
        scope.launch { listening.catch { }.onceSettled(quietMs = 20_000, atMostMs = 60_000, action = syncNow) }
    }

    /** Asks for a sync in a few seconds, for example after pausing. */
    fun later() {
        soon.tryEmit(Unit)
    }

    /** The app came to the front: get what changed in the browser. */
    fun onAppOpened(context: Context) {
        val keyStore = WebSyncKeyStore(context)
        if (!keyStore.isOn) return
        start(context)
        if (System.currentTimeMillis() - keyStore.lastSyncAtMs !in 0..5_000) WebSyncWorker.enqueueNow(context)
    }

    private fun Flow<*>.unit(): Flow<Unit> = map { }
}

/** Runs [action] when changes stop for [quietMs], or after [atMostMs] if they never do. */
internal suspend fun Flow<Unit>.onceSettled(
    quietMs: Long,
    atMostMs: Long,
    clock: () -> Long = SystemClock::elapsedRealtime,
    action: () -> Unit,
) {
    var firstChangeAt: Long? = null
    collectLatest {
        val now = clock()
        val since = firstChangeAt ?: now.also { firstChangeAt = it }
        delay(minOf(quietMs, since + atMostMs - now).coerceAtLeast(0))
        firstChangeAt = null
        action()
    }
}
